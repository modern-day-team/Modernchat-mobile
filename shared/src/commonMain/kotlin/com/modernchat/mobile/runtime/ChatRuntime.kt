package com.modernchat.mobile.runtime

import com.modernchat.mobile.config.AppConfig
import com.modernchat.mobile.data.model.ChatFrame
import com.modernchat.mobile.data.model.ConversationDto
import com.modernchat.mobile.data.model.EditFrame
import com.modernchat.mobile.data.model.FriendItemDto
import com.modernchat.mobile.data.model.FriendRequestDto
import com.modernchat.mobile.data.model.MessagePage
import com.modernchat.mobile.data.model.ReactionFrame
import com.modernchat.mobile.data.model.ReadFrame
import com.modernchat.mobile.data.model.RecallFrame
import com.modernchat.mobile.data.model.SearchHitDto
import com.modernchat.mobile.data.model.TypingFrame
import com.modernchat.mobile.data.model.UploadDto
import com.modernchat.mobile.data.model.UserDto
import com.modernchat.mobile.storage.ChatCache
import com.modernchat.mobile.data.net.ApiClient
import com.modernchat.mobile.data.net.ChatSocket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.concurrent.Volatile

/**
 * 全局会话运行时：持有登录态、网络与 WebSocket 连接，页面只做渲染与状态订阅。
 */
object ChatRuntime {

    var baseUrl: String = AppConfig.DEFAULT_BASE_URL
    var token: String = ""
    var me: UserDto? = null
    /** 当前正在查看的会话 id（用于判断是否弹出新消息通知），由 ChatPage 维护 */
    @Volatile
    var activeConvId: Long = 0L

    val loggedIn: Boolean
        get() = token.isNotBlank()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val frameListeners = mutableListOf<(JsonObject) -> Unit>()
    private val connectionListeners = mutableListOf<(Boolean) -> Unit>()
    private val expiredListeners = mutableListOf<(String) -> Unit>()

    /** 好友在线快照（由 WS presence 帧增量维护，写时复制保证读取线程安全） */
    @Volatile
    private var onlineSnapshot: Set<Long> = emptySet()

    private val socket = ChatSocket(
        scope = scope,
        onFrame = { frame ->
            if (frame["type"]?.jsonPrimitive?.content == "presence") updatePresence(frame)
            frameListeners.toList().forEach { it(frame) }
        },
        onConnectionChanged = { connected -> connectionListeners.toList().forEach { it(connected) } },
        onTerminal = { reason -> handleSessionExpired(reason) },
    )

    /** 在 IO 协程里执行后台任务，回调里用 Pager.runOnKuikly 切回 Kuikly 线程再改状态 */
    fun io(block: suspend () -> Unit) {
        scope.launch { block() }
    }

    // ---- 登录态 ----

    suspend fun login(baseUrl: String, username: String, password: String): UserDto {
        val result = ApiClient.login(baseUrl, username, password)
        this.baseUrl = baseUrl.trimEnd('/')
        token = result.token
        me = result.user
        return result.user
    }

    suspend fun register(baseUrl: String, username: String, password: String, nickname: String): UserDto {
        val result = ApiClient.register(baseUrl, username, password, nickname)
        this.baseUrl = baseUrl.trimEnd('/')
        token = result.token
        me = result.user
        return result.user
    }

    // ---- 在线状态 ----

    fun isOnline(userId: Long): Boolean = onlineSnapshot.contains(userId)

    fun onlineUsers(): Set<Long> = onlineSnapshot

    private fun updatePresence(frame: JsonObject) {
        val uid = frame["userId"]?.jsonPrimitive?.content?.toLongOrNull() ?: return
        val online = frame["online"]?.jsonPrimitive?.content == "true"
        onlineSnapshot = if (online) onlineSnapshot + uid else onlineSnapshot - uid
    }

    private fun clearPresence() {
        onlineSnapshot = emptySet()
    }

    fun restore(baseUrl: String, token: String, user: UserDto?) {
        this.baseUrl = baseUrl.trimEnd('/')
        this.token = token
        me = user
    }

    /** 从本地存储恢复登录态（H5 整页跳转后内存会重置）；已登录时为空操作 */
    fun restoreFromPrefs() {
        if (loggedIn) return
        val savedToken = com.modernchat.mobile.storage.Prefs.get(AppConfig.PREF_TOKEN)
        if (savedToken.isBlank()) return
        val userJson = com.modernchat.mobile.storage.Prefs.get(AppConfig.PREF_USER)
        val user = if (userJson.isBlank()) {
            null
        } else {
            runCatching { ApiClient.json.decodeFromString(UserDto.serializer(), userJson) }.getOrNull()
        }
        restore(
            baseUrl = com.modernchat.mobile.storage.Prefs.get(AppConfig.PREF_BASE_URL)
                .ifBlank { com.modernchat.mobile.platform.defaultBaseUrl() },
            token = savedToken,
            user = user,
        )
    }

    fun connect() {
        if (!loggedIn) return
        socket.connect(baseUrl, token)
    }

    fun disconnect() {
        socket.disconnect()
        clearPresence()
    }

    fun clearSession() {
        disconnect()
        token = ""
        me = null
        activeConvId = 0L
    }

    /** 调用服务端 logout（免鉴权）后清本地登录态 */
    fun logout() {
        io { ApiClient.logout(baseUrl) }
        clearSession()
        runCatching { ChatCache.clear() }
    }

    private fun handleSessionExpired(reason: String) {
        // 这里跑在 WS 线程上，页面订阅者内部自行切回 Kuikly 线程
        clearSession()
        expiredListeners.toList().forEach { it(reason) }
    }

    // ---- REST ----

    suspend fun loadConversations(): List<ConversationDto> {
        return ApiClient.conversations(baseUrl, token)
    }

    suspend fun updateConversationPrefs(
        convId: Long,
        pinned: Boolean? = null,
        muted: Boolean? = null,
        archived: Boolean? = null,
    ) = ApiClient.updateConversationPrefs(baseUrl, token, convId, pinned, muted, archived)

    suspend fun deleteConversation(convId: Long) = ApiClient.deleteConversation(baseUrl, token, convId)

    suspend fun loadMembers(convId: Long) = ApiClient.members(baseUrl, token, convId)

    suspend fun loadMessages(convId: Long, beforeId: Long? = null): MessagePage {
        return ApiClient.messages(
            baseUrl = baseUrl,
            token = token,
            convId = convId,
            beforeId = beforeId,
            limit = AppConfig.MESSAGE_PAGE_SIZE,
        )
    }

    suspend fun markRead(convId: Long, upToId: Long) {
        if (upToId <= 0) return
        ApiClient.markRead(baseUrl, token, convId, upToId)
    }

    // ---- WS ----

    fun sendChat(
        convId: Long,
        content: String,
        clientMsgId: String,
        msgType: String = "text",
        replyToId: Long? = null,
        mentions: List<Long>? = null,
        forwarded: Boolean? = null,
    ): Boolean {
        val frame = ApiClient.json.encodeToString(
            ChatFrame.serializer(),
            ChatFrame(
                convId = convId,
                clientMsgId = clientMsgId,
                content = content,
                msgType = msgType,
                replyToId = replyToId,
                mentions = mentions,
                forwarded = forwarded,
            ),
        )
        if (!socket.send(frame)) return false
        // 本地先记录已读位置，服务端广播的 read 帧会再校正一次
        return true
    }

    fun sendRecall(messageId: Long) {
        socket.send(ApiClient.json.encodeToString(RecallFrame.serializer(), RecallFrame(messageId = messageId)))
    }

    fun sendEdit(messageId: Long, content: String) {
        socket.send(ApiClient.json.encodeToString(EditFrame.serializer(), EditFrame(messageId = messageId, content = content)))
    }

    fun sendReaction(messageId: Long, emoji: String, set: Boolean) {
        socket.send(
            ApiClient.json.encodeToString(
                ReactionFrame.serializer(),
                ReactionFrame(messageId = messageId, emoji = emoji, action = if (set) "set" else "remove"),
            ),
        )
    }

    fun sendTyping(convId: Long) {
        socket.send(ApiClient.json.encodeToString(TypingFrame.serializer(), TypingFrame(convId = convId)))
    }

    // ---- 账号 ----

    /** 从服务端刷新当前用户资料（修正本地缓存） */
    suspend fun refreshMe(): UserDto {
        val user = ApiClient.me(baseUrl, token)
        me = user
        return user
    }

    suspend fun updateMe(nickname: String? = null, avatar: String? = null): UserDto {
        val user = ApiClient.updateMe(baseUrl, token, nickname, avatar)
        me = user
        return user
    }

    suspend fun loadSessions() = ApiClient.sessions(baseUrl, token)

    suspend fun deleteSession(id: Long) = ApiClient.deleteSession(baseUrl, token, id)

    suspend fun loadTwofa() = ApiClient.twofaStatus(baseUrl, token)

    suspend fun startTotpSetup() = ApiClient.twofaTotpSetup(baseUrl, token)

    suspend fun enableTotp(code: String, password: String) = ApiClient.twofaTotpEnable(baseUrl, token, code, password)

    suspend fun sendEmailCode() = ApiClient.twofaEmailCode(baseUrl, token)

    suspend fun enableByEmail(code: String, password: String) = ApiClient.twofaEmailEnable(baseUrl, token, code, password)

    suspend fun disableTwofa(password: String) = ApiClient.twofaDisable(baseUrl, token, password)

    // ---- 好友 ----

    suspend fun loadFriends(): List<FriendItemDto> = ApiClient.friends(baseUrl, token)

    suspend fun loadFriendRequests(): List<FriendRequestDto> = ApiClient.friendRequests(baseUrl, token)

    suspend fun applyFriend(toUsername: String) = ApiClient.applyFriend(baseUrl, token, toUsername)

    suspend fun handleFriend(requestId: Long, accept: Boolean) =
        ApiClient.handleFriend(baseUrl, token, requestId, accept)

    suspend fun searchUsers(kw: String): List<UserDto> = ApiClient.searchUsers(baseUrl, token, kw)

    suspend fun searchMessages(kw: String, convId: Long? = null, limit: Int = 20): List<SearchHitDto> =
        ApiClient.searchMessages(baseUrl, token, kw, convId, limit)

    // ---- 功能补全：会话 / 群 / 消息管理 ----

    suspend fun startSingle(toUserId: Long) = ApiClient.startSingle(baseUrl, token, toUserId)

    suspend fun createGroup(name: String) = ApiClient.createGroup(baseUrl, token, name)

    suspend fun searchConversations(kw: String) = ApiClient.searchConversations(baseUrl, token, kw)

    suspend fun renameConversation(convId: Long, name: String) =
        ApiClient.patchConversationName(baseUrl, token, convId, name)

    suspend fun setMuteAll(convId: Long, muted: Boolean) =
        ApiClient.muteAll(baseUrl, token, convId, muted)

    suspend fun muteMember(convId: Long, userId: Long, minutes: Int) =
        ApiClient.muteMember(baseUrl, token, convId, userId, minutes)

    suspend fun setMemberAdmin(convId: Long, userId: Long, admin: Boolean) =
        ApiClient.setMemberAdmin(baseUrl, token, convId, userId, admin)

    suspend fun transferOwner(convId: Long, userId: Long) =
        ApiClient.transferOwner(baseUrl, token, convId, userId)

    suspend fun kickMember(convId: Long, userId: Long) =
        ApiClient.kickMember(baseUrl, token, convId, userId)

    suspend fun inviteMembers(convId: Long, userIds: List<Long>) =
        ApiClient.inviteMembers(baseUrl, token, convId, userIds)

    suspend fun deleteMessageForMe(convId: Long, messageId: Long) =
        ApiClient.deleteMessageForMe(baseUrl, token, convId, messageId)

    suspend fun clearMessages(convId: Long, upToId: Long? = null) =
        ApiClient.clearMessages(baseUrl, token, convId, upToId)

    suspend fun conversationFiles(convId: Long) = ApiClient.conversationFiles(baseUrl, token, convId)

    suspend fun loadFavorites(limit: Int = 100) = ApiClient.favorites(baseUrl, token, limit)

    suspend fun favoriteMessage(messageId: Long) = ApiClient.favorite(baseUrl, token, messageId)

    suspend fun unfavoriteMessage(messageId: Long) = ApiClient.unfavorite(baseUrl, token, messageId)

    suspend fun reportMessage(messageId: Long, reason: String) =
        ApiClient.report(baseUrl, token, messageId, reason)

    suspend fun isBlocked(userId: Long) = ApiClient.blockStatus(baseUrl, token, userId)

    suspend fun blockUser(userId: Long) = ApiClient.block(baseUrl, token, userId)

    suspend fun unblockUser(userId: Long) = ApiClient.unblock(baseUrl, token, userId)

    suspend fun deleteFriend(friendId: Long) = ApiClient.deleteFriend(baseUrl, token, friendId)

    suspend fun logoutOthers() = ApiClient.logoutOthers(baseUrl, token)

    // ---- 扫码登录（确认端）----

    suspend fun startQrSession(): com.modernchat.mobile.data.model.QrStartResponse =
        ApiClient.qrStart(baseUrl)

    suspend fun pollQrStatus(qrToken: String): com.modernchat.mobile.data.model.QrStatusResponse =
        ApiClient.qrStatus(baseUrl, qrToken)

    suspend fun confirmQr(qrToken: String) {
        ApiClient.qrConfirm(baseUrl, qrToken, token)
    }

    // ---- 群邀请链接 ----

    suspend fun inviteInfo(qrToken: String) = ApiClient.inviteInfo(baseUrl, qrToken)

    suspend fun inviteJoin(qrToken: String) = ApiClient.inviteJoin(baseUrl, qrToken)

    // ---- 媒体 ----

    /** 上传图片，返回本站存储 URL（App 显示时拼上 baseUrl）。 */
    suspend fun uploadImage(bytes: ByteArray, fileName: String, mime: String): UploadDto {
        return ApiClient.upload(baseUrl, token, "image", bytes, fileName, mime)
    }

    fun sendRead(convId: Long, upToId: Long) {
        if (upToId <= 0) return
        val frame = ApiClient.json.encodeToString(
            ReadFrame.serializer(),
            ReadFrame(convId = convId, upToId = upToId),
        )
        socket.send(frame)
    }

    // ---- 订阅 ----

    fun addFrameListener(listener: (JsonObject) -> Unit) {
        frameListeners.add(listener)
    }

    fun removeFrameListener(listener: (JsonObject) -> Unit) {
        frameListeners.remove(listener)
    }

    fun addConnectionListener(listener: (Boolean) -> Unit) {
        connectionListeners.add(listener)
    }

    fun removeConnectionListener(listener: (Boolean) -> Unit) {
        connectionListeners.remove(listener)
    }

    fun addSessionExpiredListener(listener: (String) -> Unit) {
        expiredListeners.add(listener)
    }

    fun removeSessionExpiredListener(listener: (String) -> Unit) {
        expiredListeners.remove(listener)
    }
}

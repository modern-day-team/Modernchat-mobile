package com.modernchat.mobile.runtime

import com.modernchat.mobile.config.AppConfig
import com.modernchat.mobile.data.crypto.E2eeCodec
import com.modernchat.mobile.data.crypto.E2eeCrypto
import com.modernchat.mobile.data.model.ChatFrame
import com.modernchat.mobile.data.model.ClientVersionDto
import com.modernchat.mobile.data.model.ConversationDto
import com.modernchat.mobile.data.model.EditFrame
import com.modernchat.mobile.data.model.FriendItemDto
import com.modernchat.mobile.data.model.FriendRequestDto
import com.modernchat.mobile.data.model.LoginOutcome
import com.modernchat.mobile.data.model.MessageDto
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.concurrent.Volatile

/** E2EE 解密结果（端侧 Agent 信封会标记 isAgent 并带上 Agent 身份字段）。 */
data class DecryptedContent(
    val text: String,
    val isAgent: Boolean = false,
    val agentId: Long = 0L,
    val agentName: String = "",
    val agentColor: String = "",
)

/**
 * 全局会话运行时：持有登录态、网络与 WebSocket 连接，页面只做渲染与状态订阅。
 */
object ChatRuntime {

    /** 瞬时解密失败的退避序列（与主仓库 DECRYPT_RETRY_DELAYS 及桌面端一致）。 */
    val e2eeDecryptBackoffMs: List<Long> = listOf(100L, 250L, 450L, 650L)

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

    // ---- E2EE 会话状态（内存态，不落盘；会话密钥由服务端托管下发）----
    private val e2eeMutex = Mutex()
    private val e2eeKeys = mutableMapOf<Long, ByteArray>()
    private val e2eeKnown = mutableMapOf<Long, Boolean>()
    private val protectedUrls = mutableSetOf<String>()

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

    /** 密码登录：成功直接落登录态；返回 TwofaRequired 时需继续第二因子校验。 */
    suspend fun login(baseUrl: String, username: String, password: String): LoginOutcome {
        val outcome = ApiClient.login(baseUrl, username, password)
        if (outcome is LoginOutcome.Success) {
            this.baseUrl = baseUrl.trimEnd('/')
            token = outcome.token
            me = outcome.user
        }
        return outcome
    }

    /** 登录第二因子校验成功：签发 token 并落登录态。 */
    suspend fun verifyTwofaLogin(baseUrl: String, ticket: String, code: String): UserDto {
        val result = ApiClient.twofaVerifyLogin(baseUrl, ticket, code)
        this.baseUrl = baseUrl.trimEnd('/')
        token = result.token
        me = result.user
        return result.user
    }

    /** 登录期邮箱验证码（method=email 时可用）。 */
    suspend fun sendTwofaLoginEmail(baseUrl: String, ticket: String) =
        ApiClient.twofaEmailCodeLogin(baseUrl, ticket)

    /** 扫码确认端：用当前已登录 JWT 授权桌面端登录（不轮询 status，桌面端自行取结果）。 */
    suspend fun qrConfirm(qrToken: String) {
        check(token.isNotBlank()) { "请先登录后再确认桌面端登录" }
        ApiClient.qrConfirm(baseUrl, token, qrToken)
    }

    /** 版本协商（免鉴权）：登录页/首页启动时调用，只提示升级不阻断。 */
    suspend fun checkClientVersion(baseUrl: String = this.baseUrl): ClientVersionDto =
        ApiClient.clientVersion(baseUrl)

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
        e2eeKeys.clear()
        e2eeKnown.clear()
        protectedUrls.clear()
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

    // ---- E2EE ----

    /** e2ee_state 帧 / 本地发现同步会话开关（保留已缓存密钥以便解密历史密文）。 */
    suspend fun applyE2eeState(convId: Long, enabled: Boolean) {
        e2eeMutex.withLock { e2eeKnown[convId] = enabled }
    }

    /** 确保已拿到会话托管密钥；明文会话返回 false。 */
    suspend fun ensureE2eeKey(convId: Long): Boolean {
        val cached: Boolean? = e2eeMutex.withLock {
            when {
                e2eeKeys.containsKey(convId) -> true
                e2eeKnown[convId] == false -> false
                else -> null
            }
        }
        if (cached != null) return cached
        val info = runCatching { ApiClient.convE2eeKey(baseUrl, token, convId) }.getOrNull() ?: return false
        return e2eeMutex.withLock {
            e2eeKnown[convId] = info.enabled
            if (info.enabled && info.key.isNotBlank()) {
                val key = runCatching { E2eeCodec.parseKey(info.key) }.getOrNull()
                if (key != null) e2eeKeys[convId] = key
            }
            e2eeKnown[convId] == true && e2eeKeys.containsKey(convId)
        }
    }

    /** 发送前封装：E2EE 会话必须取到密钥并加密；加密失败返回 null（调用方不得降级明文）。 */
    suspend fun wireContent(convId: Long, content: String, purpose: String): String? {
        if (E2eeCodec.isEncrypted(content)) return content
        val ok = ensureE2eeKey(convId)
        val (known, key) = e2eeMutex.withLock { e2eeKnown[convId] to e2eeKeys[convId] }
        if (ok && known != false && key != null) {
            return runCatching { E2eeCrypto.encrypt(content, key, convId, purpose) }.getOrNull()
        }
        if (known == true) return null
        return content
    }

    /**
     * 瞬时解密失败重试（与主仓库 web/src/stores/e2ee.ts #181-#184 同口径）。
     * 密钥拉取 / 账号解锁可能比消息到达晚几毫秒，首次失败不代表真失败：
     * 最多 5 次尝试，间隔 100/250/450/650ms（与主仓库当前 DECRYPT_RETRY_DELAYS 一致）；
     * 全部失败才返回 null，由页面显示「无法解密的加密消息」占位
     * （绝不把密文当明文/媒体地址）。
     */
    suspend fun decryptForDisplay(convId: Long, content: String, purpose: String = "msg"): DecryptedContent? {
        if (!E2eeCodec.isEncrypted(content)) return DecryptedContent(content)
        val backoff = e2eeDecryptBackoffMs
        for (attempt in 0..backoff.size) {
            val plain = runCatching {
                if (!ensureE2eeKey(convId)) return@runCatching null
                val key = e2eeMutex.withLock { e2eeKeys[convId] } ?: return@runCatching null
                E2eeCrypto.decrypt(content, key, convId, purpose)
            }.getOrNull()
            if (plain != null) {
                val env = E2eeCodec.decodeAgentEnvelope(plain)
                return if (env != null) {
                    DecryptedContent(
                        text = env.text,
                        isAgent = true,
                        agentId = env.agent.id,
                        agentName = env.agent.name,
                        agentColor = env.agent.color,
                    )
                } else {
                    DecryptedContent(plain)
                }
            }
            if (attempt < backoff.size) delay(backoff[attempt])
        }
        return null
    }

    /** 解密一页消息（历史/缓存）；失败标记占位，绝不把 enc1. 当明文或媒体地址。 */
    suspend fun decryptMessageList(convId: Long, list: List<MessageDto>): List<MessageDto> {
        if (list.none { E2eeCodec.isEncrypted(it.content) }) return list
        return list.map { m ->
            if (!E2eeCodec.isEncrypted(m.content)) {
                m
            } else {
                val plain = decryptForDisplay(convId, m.content, "msg")
                if (plain == null) {
                    m.copy(content = "", decrypting = false, decryptFailed = true)
                } else {
                    applyDecrypted(m, plain)
                }
            }
        }
    }

    private suspend fun applyDecrypted(msg: MessageDto, plain: DecryptedContent): MessageDto {
        val next = if (plain.isAgent) {
            msg.copy(
                content = plain.text,
                senderKind = "agent",
                senderId = 0L,
                senderAgentId = plain.agentId.takeIf { it > 0 },
                senderAgentName = plain.agentName,
                senderAgentAvatarColor = plain.agentColor,
                decrypting = false,
                decryptFailed = false,
            )
        } else {
            msg.copy(content = plain.text, decrypting = false, decryptFailed = false)
        }
        if (next.msgType != "text" && next.msgType != "chatcard") {
            protectUrl(msg.conversationId, next.content)
        }
        return next
    }

    /** 上报加密会话引用的媒体地址，防孤儿 GC 误删（去重，失败静默）。 */
    suspend fun protectUrl(convId: Long, url: String) {
        if (convId <= 0 || !url.startsWith("/uploads/")) return
        val key = "$convId:$url"
        val shouldReport = e2eeMutex.withLock {
            if (protectedUrls.contains(key)) {
                false
            } else {
                protectedUrls.add(key)
                true
            }
        }
        if (!shouldReport) return
        runCatching { ApiClient.protectE2eeUrls(baseUrl, token, convId, listOf(url)) }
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

    private fun sendChatWire(
        convId: Long,
        wireContent: String,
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
                content = wireContent,
                msgType = msgType,
                replyToId = replyToId,
                mentions = mentions,
                forwarded = forwarded,
            ),
        )
        return socket.send(frame)
    }

    /** 发送消息：E2EE 会话先加密再发；加密失败返回 false 且不发送明文。 */
    suspend fun sendChatAwait(
        convId: Long,
        content: String,
        clientMsgId: String,
        msgType: String = "text",
        replyToId: Long? = null,
        mentions: List<Long>? = null,
        forwarded: Boolean? = null,
    ): Boolean {
        val wire = wireContent(convId, content, "msg") ?: return false
        val sent = sendChatWire(convId, wire, clientMsgId, msgType, replyToId, mentions, forwarded)
        if (sent && E2eeCodec.isEncrypted(wire) && msgType != "text" && msgType != "chatcard") {
            protectUrl(convId, content)
        }
        return sent
    }

    fun sendRecall(messageId: Long) {
        socket.send(ApiClient.json.encodeToString(RecallFrame.serializer(), RecallFrame(messageId = messageId)))
    }

    /** 编辑消息：E2EE 会话按 purpose=edit 重新加密（AAD 隔离编辑帧）。 */
    suspend fun sendEditAwait(convId: Long, messageId: Long, content: String): Boolean {
        val wire = wireContent(convId, content, "edit") ?: return false
        return socket.send(ApiClient.json.encodeToString(EditFrame.serializer(), EditFrame(messageId = messageId, content = wire)))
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
        qrConfirm(qrToken)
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

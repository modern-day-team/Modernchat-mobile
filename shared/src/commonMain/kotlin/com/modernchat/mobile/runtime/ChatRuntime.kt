package com.modernchat.mobile.runtime

import com.modernchat.mobile.config.AppConfig
import com.modernchat.mobile.data.model.ChatFrame
import com.modernchat.mobile.data.model.ConversationDto
import com.modernchat.mobile.data.model.MessagePage
import com.modernchat.mobile.data.model.ReadFrame
import com.modernchat.mobile.data.model.UserDto
import com.modernchat.mobile.data.net.ApiClient
import com.modernchat.mobile.data.net.ChatSocket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * 全局会话运行时：持有登录态、网络与 WebSocket 连接，页面只做渲染与状态订阅。
 */
object ChatRuntime {

    var baseUrl: String = AppConfig.DEFAULT_BASE_URL
    var token: String = ""
    var me: UserDto? = null

    val loggedIn: Boolean
        get() = token.isNotBlank()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val frameListeners = mutableListOf<(JsonObject) -> Unit>()
    private val connectionListeners = mutableListOf<(Boolean) -> Unit>()
    private val expiredListeners = mutableListOf<(String) -> Unit>()

    private val socket = ChatSocket(
        scope = scope,
        onFrame = { frame -> frameListeners.toList().forEach { it(frame) } },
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

    fun restore(baseUrl: String, token: String, user: UserDto?) {
        this.baseUrl = baseUrl.trimEnd('/')
        this.token = token
        me = user
    }

    fun connect() {
        if (!loggedIn) return
        socket.connect(baseUrl, token)
    }

    fun disconnect() {
        socket.disconnect()
    }

    fun clearSession() {
        disconnect()
        token = ""
        me = null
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

    fun sendChat(convId: Long, content: String, clientMsgId: String): Boolean {
        val frame = ApiClient.json.encodeToString(
            ChatFrame.serializer(),
            ChatFrame(convId = convId, clientMsgId = clientMsgId, content = content),
        )
        if (!socket.send(frame)) return false
        // 本地先记录已读位置，服务端广播的 read 帧会再校正一次
        return true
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
package com.modernchat.mobile.data.net

import com.modernchat.mobile.config.AppConfig
import com.modernchat.mobile.util.McLog
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * WebSocket 客户端：/ws?token=JWT。
 *
 * 约定（docs/backend/后端需求规格.md §3.3 / docs/frontend/前端技术方案.md）：
 * - 25s 心跳 ping，服务端回 pong；
 * - 断线指数退避重连 1s → 30s；
 * - 收到 kicked / 鉴权类 error 必须停止重连并清 token。
 */
class ChatSocket(
    private val scope: CoroutineScope,
    private val onFrame: (JsonObject) -> Unit,
    private val onConnectionChanged: (Boolean) -> Unit,
    private val onTerminal: (String) -> Unit,
) {

    private val TAG = "MCSocket"

    private var loopJob: Job? = null
    private var session: DefaultClientWebSocketSession? = null
    private val sendMutex = Mutex()

    @Volatile
    private var closedByUser = false

    @Volatile
    private var terminal = false

    fun connect(baseUrl: String, token: String) {
        if (loopJob?.isActive == true) return
        closedByUser = false
        terminal = false
        McLog.i(TAG, "connect $baseUrl")
        loopJob = scope.launch { runLoop(baseUrl, token) }
    }

    fun disconnect() {
        closedByUser = true
        loopJob?.cancel()
        loopJob = null
        session = null
        onConnectionChanged(false)
    }

    /** 返回 false 表示当前没有连接，调用方应把消息标记失败 */
    fun send(text: String): Boolean {
        val current = session ?: return false
        scope.launch {
            sendMutex.withLock {
                runCatching { current.send(Frame.Text(text)) }
            }
        }
        return true
    }

    private suspend fun runLoop(baseUrl: String, token: String) {
        var attempt = 0
        while (currentCoroutineContext().isActive && !closedByUser && !terminal) {
            try {
                ApiClient.http.webSocket(urlString = wsUrl(baseUrl, token)) {
                    session = this
                    attempt = 0
                    onConnectionChanged(true)

                    val pinger = launch {
                        while (isActive) {
                            delay(AppConfig.HEARTBEAT_INTERVAL_MS)
                            runCatching { send(Frame.Text("""{"type":"ping"}""")) }
                        }
                    }
                    try {
                        for (frame in incoming) {
                            if (frame is Frame.Text) {
                                handleText(frame.readText())
                            }
                        }
                    } finally {
                        pinger.cancel()
                        session = null
                        onConnectionChanged(false)
                    }
                }
            } catch (e: Throwable) {
                McLog.e(TAG, "ws error: ${e::class.simpleName} ${e.message}")
                onConnectionChanged(false)
                val message = e.message.orEmpty()
                if (message.contains("401") || message.contains("Unauthorized", ignoreCase = true)) {
                    terminal = true
                    onTerminal("登录已失效，请重新登录")
                }
            }

            if (closedByUser || terminal) break

            attempt++
            val backoff = backoffMs(attempt)
            delay(backoff)
        }
    }

    private fun handleText(text: String) {
        val obj = runCatching {
            ApiClient.json.parseToJsonElement(text).jsonObject
        }.getOrNull() ?: return

        val type = obj["type"]?.jsonPrimitive?.content ?: return
        if (type == "kicked") {
            terminal = true
            val reason = obj["reason"]?.jsonPrimitive?.content ?: "账号已在其他设备登录"
            onTerminal(reason)
            return
        }
        if (type == "error") {
            val reason = obj["reason"]?.jsonPrimitive?.content ?: ""
            if (isAuthErrorReason(reason)) {
                terminal = true
                onTerminal(reason.ifBlank { "登录已失效，请重新登录" })
                return
            }
        }
        onFrame(obj)
    }

    private fun backoffMs(attempt: Int): Long {
        var value = AppConfig.RECONNECT_MIN_MS
        repeat((attempt - 1).coerceAtMost(5)) {
            value *= 2
        }
        return value.coerceAtMost(AppConfig.RECONNECT_MAX_MS)
    }

    private fun wsUrl(baseUrl: String, token: String): String {
        val base = baseUrl.trimEnd('/')
        val wsBase = when {
            base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
            base.startsWith("http://") -> "ws://" + base.removePrefix("http://")
            else -> base
        }
        return "$wsBase/ws?token=$token&platform=${AppConfig.CLIENT_PLATFORM}&clientType=${AppConfig.CLIENT_TYPE}"
    }
}

/**
 * 鉴权类 error 帧（连接复核失败/账号封禁/登录失效）必须停止重连并清登录态；
 * 普通业务错误（如未知帧类型、参数不合法）仍交给页面提示，不终止连接。
 */
internal fun isAuthErrorReason(reason: String): Boolean {
    val text = reason.trim()
    if (text.isEmpty()) return false
    val keywords = listOf("登录已失效", "请重新登录", "未登录", "鉴权", "账号已被封禁", "unauthorized", "token")
    return keywords.any { text.contains(it, ignoreCase = true) }
}
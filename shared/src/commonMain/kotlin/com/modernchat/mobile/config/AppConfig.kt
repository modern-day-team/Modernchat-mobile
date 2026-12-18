package com.modernchat.mobile.config

/**
 * 客户端运行配置。
 *
 * 后端没有 /api/v1 版本段：REST 前缀 `/api`，WebSocket `/ws`（见 docs/backend/后端需求规格.md §3）。
 */
object AppConfig {

    /** 模拟器访问宿主机后端；真机联调请在登录页改成局域网 IP */
    const val DEFAULT_BASE_URL = "http://10.0.2.2:8080"

    /** 客户端标识（客户端接入指南 §3），随请求头与 WS query 发送 */
    const val CLIENT_PLATFORM = "mobile"
    const val CLIENT_TYPE = "kuikly-android"
    const val CLIENT_VERSION = "1.0.0"

    const val PREF_TOKEN = "mc_token"
    const val PREF_BASE_URL = "mc_base_url"
    const val PREF_USER = "mc_user_json"

    /** 深色模式开关（"1" 开 / "0" 关），页面 created() 时读一次并应用 McColor.applyDark */
    const val PREF_DARK_MODE = "mc_dark_mode"

    /** 拉历史消息的页大小，服务端 beforeId 模式上限 50 */
    const val MESSAGE_PAGE_SIZE = 30

    /** WebSocket 心跳间隔，服务端 60s 读超时 */
    const val HEARTBEAT_INTERVAL_MS = 25_000L

    /** 重连退避：1s 起，30s 封顶 */
    const val RECONNECT_MIN_MS = 1_000L
    const val RECONNECT_MAX_MS = 30_000L
}
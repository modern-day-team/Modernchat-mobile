package com.modernchat.mobile.storage

/**
 * H5/JS 端的缓存兜底：暂无 SQLite，用内存保存（刷新后失效）。
 * 后续接入 h5App 宿主时可替换为 IndexedDB / localStorage。
 */
actual object ChatCache {

    private var conversations: String = ""
    private val messages: MutableMap<Long, List<String>> = mutableMapOf()

    actual fun saveConversations(json: String) {
        conversations = json
    }

    actual fun loadConversations(): String = conversations

    actual fun saveMessages(convId: Long, payloads: List<String>) {
        messages[convId] = payloads
    }

    actual fun loadMessages(convId: Long, limit: Int): String {
        val rows = messages[convId]?.takeLast(limit) ?: emptyList()
        return rows.joinToString(prefix = "[", postfix = "]", separator = ",")
    }

    actual fun clear() {
        conversations = ""
        messages.clear()
    }
}

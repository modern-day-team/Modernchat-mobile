package com.modernchat.mobile.storage

/**
 * 本地聊天缓存：Android 落 SQLite，H5 暂用内存兜底。
 *
 * - conversations：整表快照（单行 KV），用于冷启动/断网时先展示会话列表；
 * - messages：按会话分表存储，saveMessages 整体替换某个会话的最近 N 条（含本地待发消息）。
 *
 * 只缓存展示所需字段，不缓存 token 等敏感信息；退出登录时整体清空。
 */
expect object ChatCache {
    /** 保存会话列表快照（JSON 数组字符串） */
    fun saveConversations(json: String)

    /** 读取会话列表快照，没有则返回空串 */
    fun loadConversations(): String

    /** 整体替换某会话的消息缓存（每个元素是一条消息的 JSON） */
    fun saveMessages(convId: Long, payloads: List<String>)

    /** 读取某会话最近 limit 条消息，返回 JSON 数组字符串（时间升序） */
    fun loadMessages(convId: Long, limit: Int): String

    /** 清空全部缓存（退出登录/切换账号） */
    fun clear()
}

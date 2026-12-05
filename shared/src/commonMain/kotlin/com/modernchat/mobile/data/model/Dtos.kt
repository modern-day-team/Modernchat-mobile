package com.modernchat.mobile.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 接口模型，字段与 docs/backend/后端需求规格.md §3 及 web/src/types/proto.ts 对齐。
 * 服务端可能新增字段，解析时统一 ignoreUnknownKeys。
 */

@Serializable
data class UserDto(
    val id: Long,
    val username: String = "",
    val nickname: String = "",
    val avatarColor: String = "",
    val avatar: String = "",
    val avatarThumb: String = "",
    val role: String = "user",
)

@Serializable
data class LoginRequest(
    val username: String,
    val password: String,
)

@Serializable
data class LoginResponse(
    val token: String,
    val user: UserDto,
)

@Serializable
data class ConversationDto(
    val id: Long,
    /** 1=单聊 2=群聊 3=系统 */
    val type: Int = 1,
    val name: String? = null,
    val avatar: String = "",
    val peer: UserDto? = null,
    val ownerId: Long? = null,
    val memberCount: Int = 0,
    val lastMessageId: Long = 0,
    val lastMessageAt: String? = null,
    val lastMessagePreview: String = "",
    val lastMessageType: String = "text",
    val lastReadMessageId: Long = 0,
    val unreadCount: Int = 0,
    val pinned: Boolean = false,
    val muted: Boolean = false,
    val archived: Boolean = false,
) {
    /** 单聊取对方昵称，群聊取群名 */
    fun displayName(): String {
        return peer?.nickname?.takeIf { it.isNotBlank() }
            ?: name?.takeIf { it.isNotBlank() }
            ?: "会话"
    }

    fun displayColor(): String {
        return peer?.avatarColor?.takeIf { it.isNotBlank() } ?: "#3B7BF6"
    }

    fun previewText(): String {
        val text = when (lastMessageType) {
            "image" -> "[图片]"
            "audio" -> "[语音]"
            "video" -> "[视频]"
            "sticker" -> "[表情]"
            "recalled" -> "消息已撤回"
            else -> lastMessagePreview
        }
        return if (text.length > 30) text.take(30) + "…" else text
    }
}

@Serializable
data class MessageDto(
    val id: Long = 0,
    val conversationId: Long = 0,
    val senderId: Long = 0,
    val clientMsgId: String = "",
    val msgType: String = "text",
    val content: String = "",
    val isRecalled: Boolean = false,
    val replyToId: Long? = null,
    @SerialName("createdAt") val createdAt: String = "",
) {
    /** 本地乐观消息：还没有服务端 id */
    fun isPending(): Boolean = id <= 0L
}

@Serializable
data class MessagePage(
    val messages: List<MessageDto> = emptyList(),
    val hasMore: Boolean = false,
)

@Serializable
data class ReadRequest(
    val upToId: Long,
)

@Serializable
data class SimpleOk(
    val ok: Boolean = true,
)

/** WS 下行 message 帧（字段名与 MessageDto 不同：convId / from） */
@Serializable
data class WsFrom(
    val id: Long = 0,
    val nickname: String = "",
)

@Serializable
data class WsMessageFrame(
    val id: Long = 0,
    val convId: Long = 0,
    val from: WsFrom? = null,
    val content: String = "",
    val msgType: String = "text",
    val clientMsgId: String = "",
    val createdAt: String = "",
)

/** WS 上行 chat 帧 */
@Serializable
data class ChatFrame(
    val type: String = "chat",
    val convId: Long,
    val clientMsgId: String,
    val content: String,
    val msgType: String = "text",
    val replyToId: Long? = null,
)

@Serializable
data class PingFrame(
    val type: String = "ping",
)

@Serializable
data class ReadFrame(
    val type: String = "read",
    val convId: Long,
    val upToId: Long,
)
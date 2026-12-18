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
    val muteAll: Boolean = false,
    val e2eeEnabled: Boolean = false,
    /** 真实后端是布尔（@ 未读标记），不是计数 */
    val mentionUnread: Boolean = false,
    val announcement: String = "",
    val announcementAt: String? = null,
    /** 真实后端是字符串（发布者名或空串），不固定数值 */
    val announcementBy: String? = null,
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
            "file" -> "[文件]"
            "chatcard" -> "[聊天记录]"
            "encrypted" -> "[加密消息]"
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
    val recalledAt: String? = null,
    val editedAt: String? = null,
    val replyToId: Long? = null,
    val replyTo: ReplyToDto? = null,
    val mentions: List<Long> = emptyList(),
    val forwarded: Boolean = false,
    val reactions: List<ReactionViewDto> = emptyList(),
    val deliveredAt: String? = null,
    val adminDeletedAt: String? = null,
    /** Agent 消息（服务端 senderKind=agent / E2EE 端侧 Agent 信封解码后） */
    val senderKind: String = "user",
    val senderAgentId: Long? = null,
    val senderAgentName: String = "",
    val senderAgentAvatarColor: String = "",
    /** E2EE 密文异步解密中 / 解密失败（仅本地状态，不落缓存） */
    @kotlinx.serialization.Transient val decrypting: Boolean = false,
    @kotlinx.serialization.Transient val decryptFailed: Boolean = false,
    @SerialName("createdAt") val createdAt: String = "",
) {
    /** 本地乐观消息：还没有服务端 id */
    fun isPending(): Boolean = id <= 0L
}

/** 消息内联回复摘要（对齐 proto.ts ReplyBrief） */
@Serializable
data class ReplyToDto(
    val id: Long = 0,
    val senderId: Long = 0,
    val senderNickname: String = "",
    val msgType: String = "text",
    val content: String = "",
    val isRecalled: Boolean = false,
)

/** 单条消息上某个表情的聚合（对齐 proto.ts ReactionView） */
@Serializable
data class ReactionViewDto(
    val emoji: String = "",
    val count: Int = 0,
    val mine: Boolean = false,
)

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

/** POST /api/upload 响应 */
@Serializable
data class UploadDto(
    val kind: String = "image",
    val size: Long = 0,
    val url: String = "",
)

/** 已通过的好友（文档 §13 FriendItem） */
@Serializable
data class FriendItemDto(
    val id: Long = 0,
    val friend: UserDto = UserDto(id = 0),
    val status: Int = 1,
    val createdAt: String = "",
)

/** 待处理的好友申请 */
@Serializable
data class FriendRequestDto(
    val id: Long = 0,
    val from: UserDto = UserDto(id = 0),
    val status: Int = 0,
    val createdAt: String = "",
)

/** 好友申请请求体（Ktor+kotlinx 不支持序列化 Map<String, Any>，必须用具体 DTO） */
@Serializable
data class ApplyFriendRequest(
    val toUsername: String,
)

@Serializable
data class HandleFriendRequest(
    val requestId: Long,
    val accept: Boolean,
)

/** 会话个人设置（null 字段不序列化，只传要改的项） */
@Serializable
data class ConversationPrefsRequest(
    val pinned: Boolean? = null,
    val muted: Boolean? = null,
    val archived: Boolean? = null,
)

/** 消息搜索命中（GET /api/search/messages） */
@Serializable
data class SearchHitDto(
    val messageId: Long = 0,
    val conversationId: Long = 0,
    val convType: Int = 1,
    val convName: String = "",
    val senderId: Long = 0,
    val senderNickname: String = "",
    val msgType: String = "text",
    val content: String = "",
    val createdAt: String = "",
)

/** 登录设备（GET /api/me/sessions） */
@Serializable
data class SessionViewDto(
    val id: Long = 0,
    val platform: String = "",
    val clientType: String = "",
    val appVersion: String = "",
    val ip: String = "",
    val createdAt: String = "",
    val lastSeenAt: String = "",
    val current: Boolean = false,
)

@Serializable
data class SessionsResponse(
    val sessions: List<SessionViewDto> = emptyList(),
)

/** PATCH /api/me 请求体 */
@Serializable
data class MeUpdateRequest(
    val nickname: String? = null,
    val avatar: String? = null,
)

/** GET /api/me/2fa */
@Serializable
data class TwoFaStatus(
    val enabled: Boolean = false,
    val method: String = "",
    val email: Boolean = false,
)

/** TOTP 初始化结果（未启用，需用验证器录入后提交 6 位码） */
@Serializable
data class TwoFaSetup(
    val secret: String = "",
    val otpauthUrl: String = "",
)

@Serializable
data class TwoFaCodeRequest(
    val code: String,
    val password: String? = null,
)

@Serializable
data class TwoFaPasswordRequest(val password: String)

@Serializable
data class TwoFaEnableResult(
    val ok: Boolean = false,
    val recoveryCodes: List<String> = emptyList(),
)

@Serializable
data class TwoFaEmailCodeResult(
    val ok: Boolean = false,
    val cooldownSeconds: Int = 0,
)

/** 群成员（文档 §5.2） */
@Serializable
data class ConversationMemberDto(
    val userId: Long = 0,
    val role: String = "member",
    val mutedUntil: String? = null,
    val joinedAt: String = "",
    val user: UserDto = UserDto(id = 0),
)

/** WS 下行 message 帧（字段名与 MessageDto 不同：convId / from）；from.kind=agent 为 Agent 回复 */
@Serializable
data class WsFrom(
    val id: Long = 0,
    val nickname: String = "",
    val kind: String = "",
    val agentId: Long = 0,
    val avatarColor: String = "",
)

@Serializable
data class WsMessageFrame(
    val id: Long = 0,
    val convId: Long = 0,
    val from: WsFrom? = null,
    val content: String = "",
    val msgType: String = "text",
    val clientMsgId: String = "",
    val replyToId: Long? = null,
    val replyTo: ReplyToDto? = null,
    val mentions: List<Long> = emptyList(),
    val forwarded: Boolean = false,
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
    val mentions: List<Long>? = null,
    val forwarded: Boolean? = null,
)

/** WS 上行 recall 帧 */
@Serializable
data class RecallFrame(
    val type: String = "recall",
    val messageId: Long,
)

/** WS 上行 edit 帧 */
@Serializable
data class EditFrame(
    val type: String = "edit",
    val messageId: Long,
    val content: String,
)

/** WS 上行 reaction 帧 */
@Serializable
data class ReactionFrame(
    val type: String = "reaction",
    val messageId: Long,
    val emoji: String,
    val action: String,
)

/** WS 上行 typing 帧 */
@Serializable
data class TypingFrame(
    val type: String = "typing",
    val convId: Long,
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

/** 登录期 2FA 校验/发码请求（免鉴权，靠 ticket） */
@Serializable
data class TwofaLoginVerifyRequest(
    val ticket: String,
    val code: String,
)

@Serializable
data class TwofaLoginEmailRequest(
    val ticket: String,
)

/** GET /api/e2ee/conversations/:id/key（服务端托管会话密钥） */
@Serializable
data class E2eeKeyDto(
    val enabled: Boolean = false,
    /** base64url 32 字节会话密钥（enabled 时服务端解封/生成下发） */
    val key: String = "",
    val found: Boolean = false,
)

@Serializable
data class E2eeProtectedUrlsRequest(
    val urls: List<String>,
)

/** 扫码确认端：POST /api/auth/qr/confirm（需手机端已登录 JWT） */
@Serializable
data class QrConfirmRequest(
    val token: String,
)

/** 版本协商：GET /api/client/version（免鉴权，旧端只提示不硬阻断） */
@Serializable
data class ClientVersionDto(
    val version: String = "",
    val minVersion: String = "",
    val upgradeRequired: Boolean = false,
    val message: String? = null,
)
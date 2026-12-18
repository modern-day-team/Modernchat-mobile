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
data class RegisterRequest(
    val username: String,
    val password: String,
    val nickname: String,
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
        return peer?.avatarColor?.takeIf { it.isNotBlank() } ?: "#5B5BD6"
    }

    fun previewText(): String {
        val text = when (lastMessageType) {
            "image" -> "[图片]"
            "audio" -> "[语音]"
            "video" -> "[视频]"
            "file" -> "[文件]"
            "sticker" -> "[表情]"
            "chatcard" -> "[聊天记录]"
            "encrypted" -> "[加密消息]"
            "recalled" -> "消息已撤回"
            else -> lastMessagePreview
        }
        return if (text.length > 30) text.take(30) + "…" else text
    }
}

/**
 * 文件消息 content 约定（与 Web 端一致）：
 * `url` 或 `url?name=<URL 编码文件名>` 或 `url&name=...`。
 */
data class FileContent(val url: String, val name: String)

/** 解析文件消息 content，返回可下载的 URL 与展示文件名 */
fun parseFileContent(content: String): FileContent {
    val raw = content.trim()
    if (raw.isEmpty()) return FileContent("", "文件")
    val marker = "name="
    val idx = raw.lastIndexOf(marker)
    if (idx <= 0) {
        val base = raw.substringBefore('?').ifEmpty { raw }
        val name = base.substringAfterLast('/').ifEmpty { "文件" }
        return FileContent(raw, name)
    }
    val sep = raw[idx - 1]
    if (sep != '?' && sep != '&') {
        return FileContent(raw, raw.substringAfterLast('/').ifEmpty { "文件" })
    }
    val url = raw.substring(0, idx - 1)
    val name = decodePercent(raw.substring(idx + marker.length))
    return FileContent(url, name.ifEmpty { "文件" })
}

/** 按 encodeURIComponent 语义编码文件名，供文件消息 content 使用 */
fun encodeFileParam(name: String): String {
    val sb = StringBuilder()
    for (b in name.encodeToByteArray()) {
        val v = b.toInt() and 0xFF
        val c = v.toChar()
        if ((c.isLetterOrDigit() && v < 128) || c in "-_.~") {
            sb.append(c)
        } else {
            sb.append('%')
            sb.append("0123456789ABCDEF"[v shr 4])
            sb.append("0123456789ABCDEF"[v and 0x0F])
        }
    }
    return sb.toString()
}

private fun decodePercent(input: String): String {
    val sb = StringBuilder()
    val bytes = ArrayList<Byte>()
    fun flush() {
        if (bytes.isNotEmpty()) {
            sb.append(bytes.toByteArray().decodeToString())
            bytes.clear()
        }
    }
    var i = 0
    while (i < input.length) {
        val c = input[i]
        if (c == '%' && i + 2 < input.length) {
            val v = input.substring(i + 1, i + 3).toIntOrNull(16)
            if (v != null) {
                bytes.add(v.toByte())
                i += 3
                continue
            }
        }
        flush()
        sb.append(c)
        i++
    }
    flush()
    return sb.toString()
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

// ---- 功能补全新增模型（对齐后端需求规格 §3.2）----

/** 合并转发（chatcard）快照：{v:1,title,items:[{n,t,m,c}]}，1–20 条 */
@Serializable
data class ChatCardItemDto(
    val n: String = "",   // 发送者昵称
    val t: String = "text", // 消息类型
    val m: String = "",   // 时间
    val c: String = "",   // 内容摘要
)

@Serializable
data class ChatCardDto(
    val v: Int = 1,
    val title: String = "",
    val items: List<ChatCardItemDto> = emptyList(),
)

/** 收藏项（GET /api/favorites） */
@Serializable
data class FavoriteItemDto(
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

/** 群文件（GET /api/conversations/:id/files） */
@Serializable
data class ConversationFileDto(
    val id: Long = 0,
    val conversationId: Long = 0,
    val uploaderId: Long = 0,
    val uploaderName: String = "",
    val name: String = "",
    val url: String = "",
    val size: Long = 0,
    val createdAt: String = "",
)

/** 表情包（GET /api/stickers） */
@Serializable
data class StickerDto(
    val id: Long = 0,
    val url: String = "",
    val createdAt: String = "",
)

/** 拉黑状态（GET /api/users/:id/block） */
@Serializable
data class BlockStatusResponse(
    val blocked: Boolean = false,
)

/** 群邀请链接（POST /api/conversations/:id/invite-links） */
@Serializable
data class InviteLinkDto(
    val token: String = "",
    val path: String = "",
    val expiresAt: String? = null,
)

/** 建群请求 */
@Serializable
data class GroupCreateRequest(
    val name: String,
)

/** 邀请入群请求 */
@Serializable
data class InviteMembersRequest(
    val userIds: List<Long> = emptyList(),
)

/** 禁言请求（分钟，0-43200） */
@Serializable
data class MemberMuteRequest(
    val minutes: Int = 0,
)

/** 改角色请求 */
@Serializable
data class MemberAdminRequest(
    val admin: Boolean = false,
)

/** 转让群主请求 */
@Serializable
data class OwnerTransferRequest(
    val userId: Long,
)

/** 全员禁言请求 */
@Serializable
data class MuteAllRequest(
    val muted: Boolean = false,
)

/** 改群名请求 */
@Serializable
data class ConversationRenameRequest(
    val name: String,
)

/** 举报请求 */
@Serializable
data class ReportRequest(
    val reason: String,
)

/** 扫码登录会话（POST /api/auth/qr/start，免鉴权） */
@Serializable
data class QrStartResponse(
    val token: String = "",
    val expiresAt: String = "",
)

/** 扫码状态轮询（POST /api/auth/qr/status，免鉴权） */
@Serializable
data class QrStatusResponse(
    val token: String = "",
    val status: String = "pending", // pending | confirmed | expired
    val expiresAt: String = "",
    val user: UserDto? = null,
)

/** 邀请链接公开信息（GET /api/invite/:token，免登录） */
@Serializable
data class InviteInfoDto(
    val convId: Long = 0,
    val name: String = "",
    val avatar: String = "",
    val memberCount: Int = 0,
)

/** 邀请链接入群结果 */
@Serializable
data class InviteJoinResult(
    val ok: Boolean = true,
    val convId: Long = 0,
    val alreadyMember: Boolean = false,
)

/** WS 下行 presence 帧：好友上下线 */
@Serializable
data class PresenceFrame(
    val type: String = "presence",
    val userId: Long = 0,
    val online: Boolean = false,
)

/** WS 下行 delivered 帧 */
@Serializable
data class DeliveredFrame(
    val type: String = "message_delivered",
    val messageId: Long = 0,
    val convId: Long = 0,
    val userId: Long = 0,
)

/** WS 下行 user_change 帧 */
@Serializable
data class UserChangeFrame(
    val type: String = "user_change",
    val userId: Long = 0,
    val nickname: String = "",
    val avatar: String = "",
    val avatarColor: String = "",
)

/** WS 下行 message_admin_deleted 帧 */
@Serializable
data class AdminDeletedFrame(
    val type: String = "message_admin_deleted",
    val messageId: Long = 0,
    val convId: Long = 0,
)

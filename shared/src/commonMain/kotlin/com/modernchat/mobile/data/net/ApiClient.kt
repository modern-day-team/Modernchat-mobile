package com.modernchat.mobile.data.net

import com.modernchat.mobile.config.AppConfig
import com.modernchat.mobile.data.model.ApplyFriendRequest
import com.modernchat.mobile.data.model.ClientVersionDto
import com.modernchat.mobile.data.model.AdminDeletedFrame
import com.modernchat.mobile.data.model.BlockStatusResponse
import com.modernchat.mobile.data.model.ChatCardDto
import com.modernchat.mobile.data.model.ConversationDto
import com.modernchat.mobile.data.model.ConversationFileDto
import com.modernchat.mobile.data.model.ConversationMemberDto
import com.modernchat.mobile.data.model.ConversationPrefsRequest
import com.modernchat.mobile.data.model.E2eeKeyDto
import com.modernchat.mobile.data.model.E2eeProtectedUrlsRequest
import com.modernchat.mobile.data.model.ConversationRenameRequest
import com.modernchat.mobile.data.model.FriendItemDto
import com.modernchat.mobile.data.model.FriendRequestDto
import com.modernchat.mobile.data.model.GroupCreateRequest
import com.modernchat.mobile.data.model.HandleFriendRequest
import com.modernchat.mobile.data.model.LoginOutcome
import com.modernchat.mobile.data.model.LoginPayloadParser
import com.modernchat.mobile.data.model.InviteInfoDto
import com.modernchat.mobile.data.model.InviteJoinResult
import com.modernchat.mobile.data.model.InviteLinkDto
import com.modernchat.mobile.data.model.InviteMembersRequest
import com.modernchat.mobile.data.model.LoginRequest
import com.modernchat.mobile.data.model.LoginResponse
import com.modernchat.mobile.data.model.FavoriteItemDto
import com.modernchat.mobile.data.model.MeUpdateRequest
import com.modernchat.mobile.data.model.MessagePage
import com.modernchat.mobile.data.model.QrConfirmRequest
import com.modernchat.mobile.data.model.MemberAdminRequest
import com.modernchat.mobile.data.model.MemberMuteRequest
import com.modernchat.mobile.data.model.MuteAllRequest
import com.modernchat.mobile.data.model.ReadRequest
import com.modernchat.mobile.data.model.OwnerTransferRequest
import com.modernchat.mobile.data.model.QrStartResponse
import com.modernchat.mobile.data.model.QrStatusResponse
import com.modernchat.mobile.data.model.RegisterRequest
import com.modernchat.mobile.data.model.ReportRequest
import com.modernchat.mobile.data.model.SearchHitDto
import com.modernchat.mobile.data.model.SessionViewDto
import com.modernchat.mobile.data.model.SessionsResponse
import com.modernchat.mobile.data.model.SimpleOk
import com.modernchat.mobile.data.model.StickerDto
import com.modernchat.mobile.data.model.TwoFaCodeRequest
import com.modernchat.mobile.data.model.TwoFaEmailCodeResult
import com.modernchat.mobile.data.model.TwoFaEnableResult
import com.modernchat.mobile.data.model.TwofaLoginEmailRequest
import com.modernchat.mobile.data.model.TwofaLoginVerifyRequest
import com.modernchat.mobile.data.model.TwoFaPasswordRequest
import com.modernchat.mobile.data.model.TwoFaSetup
import com.modernchat.mobile.data.model.TwoFaStatus
import com.modernchat.mobile.data.model.UploadDto
import com.modernchat.mobile.data.model.UserDto
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.request.delete
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class ApiException(val status: Int, override val message: String) : Exception(message)

/**
 * REST 客户端。契约见 docs/backend/后端需求规格.md §3：
 * 前缀 /api，Bearer 鉴权，错误统一 {"error":"..."}，空列表返回 []。
 */
object ApiClient {

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        explicitNulls = false
    }

    val http: HttpClient by lazy {
        HttpClient {
            install(ContentNegotiation) {
                json(json)
            }
            install(WebSockets)
            // 真实部署站偶发慢响应，给足超时
            install(HttpTimeout) {
                requestTimeoutMillis = 30_000
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 30_000
            }
            expectSuccess = false
        }
    }

    private fun base(baseUrl: String): String = baseUrl.trimEnd('/')

    /** 密码登录：成功返回 token+user，账号开启 2FA 时返回一次性票据待第二因子校验。 */
    suspend fun login(baseUrl: String, username: String, password: String): LoginOutcome {
        val response = http.post("${base(baseUrl)}/api/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(username = username, password = password))
        }
        response.throwIfFailed()
        val text = response.bodyAsText()
        return try {
            LoginPayloadParser.parse(json, text)
        } catch (e: ApiException) {
            throw e
        } catch (_: Throwable) {
            throw ApiException(response.status.value, "登录响应解析失败")
        }
    }

    /** 登录第二因子校验：{ticket, code} → {token, user}（每票据 5 次校验额度） */
    suspend fun twofaVerifyLogin(baseUrl: String, ticket: String, code: String): LoginResponse {
        val response = http.post("${base(baseUrl)}/api/auth/2fa/verify") {
            contentType(ContentType.Application.Json)
            setBody(TwofaLoginVerifyRequest(ticket = ticket, code = code))
        }
        return response.decodeOrThrow()
    }

    /** 登录期邮箱验证码（method=email）：{ticket} → {ok, cooldownSeconds}；不消耗校验次数 */
    suspend fun twofaEmailCodeLogin(baseUrl: String, ticket: String): TwoFaEmailCodeResult {
        val response = http.post("${base(baseUrl)}/api/auth/2fa/email-code") {
            contentType(ContentType.Application.Json)
            setBody(TwofaLoginEmailRequest(ticket = ticket))
        }
        return response.decodeOrThrow()
    }

    /** 注册并自动登录（POST /api/auth/register，免鉴权） */
    suspend fun register(
        baseUrl: String,
        username: String,
        password: String,
        nickname: String,
    ): LoginResponse {
        val response = http.post("${base(baseUrl)}/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(RegisterRequest(username = username, password = password, nickname = nickname))
        }
        return response.decodeOrThrow()
    }

    /** 扫码确认端：授权桌面端登录（需手机端有效 JWT）；票据无效/过期返回 400。 */
    suspend fun qrConfirm(baseUrl: String, jwt: String, qrToken: String) {
        http.post("${base(baseUrl)}/api/auth/qr/confirm") {
            bearer(jwt)
            contentType(ContentType.Application.Json)
            setBody(QrConfirmRequest(token = qrToken))
        }.decodeOrThrow<SimpleOk>()
    }

    /** 版本协商（免鉴权）：返回 {version, minVersion, upgradeRequired, message?}，只提示不阻断。 */
    suspend fun clientVersion(baseUrl: String): ClientVersionDto {
        return http.get("${base(baseUrl)}/api/client/version") {
            parameter("platform", AppConfig.CLIENT_PLATFORM)
            parameter("clientType", AppConfig.CLIENT_TYPE)
            parameter("appVersion", AppConfig.CLIENT_VERSION)
        }.decodeOrThrow()
    }

    suspend fun me(baseUrl: String, token: String): UserDto {
        val response = http.get("${base(baseUrl)}/api/me") {
            bearer(token)
        }
        return response.decodeOrThrow()
    }

    suspend fun conversations(baseUrl: String, token: String): List<ConversationDto> {
        val response = http.get("${base(baseUrl)}/api/conversations") {
            bearer(token)
        }
        return response.decodeOrThrow()
    }

    /** 个人会话设置：置顶 / 免打扰 / 归档 */
    suspend fun updateConversationPrefs(
        baseUrl: String,
        token: String,
        convId: Long,
        pinned: Boolean? = null,
        muted: Boolean? = null,
        archived: Boolean? = null,
    ) {
        val response = http.patch("${base(baseUrl)}/api/conversations/$convId/prefs") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(ConversationPrefsRequest(pinned = pinned, muted = muted, archived = archived))
        }
        response.decodeOrThrow<SimpleOk>()
    }

    /** 删除会话（仅从自己列表移除） */
    suspend fun deleteConversation(baseUrl: String, token: String, convId: Long) {
        val response = http.delete("${base(baseUrl)}/api/conversations/$convId") {
            bearer(token)
        }
        response.decodeOrThrow<SimpleOk>()
    }

    /** 群成员列表 */
    suspend fun members(baseUrl: String, token: String, convId: Long): List<ConversationMemberDto> {
        return http.get("${base(baseUrl)}/api/conversations/$convId/members") {
            bearer(token)
        }.decodeOrThrow()
    }

    /** 更新本人资料（昵称/头像） */
    suspend fun updateMe(baseUrl: String, token: String, nickname: String? = null, avatar: String? = null): UserDto {
        val response = http.patch("${base(baseUrl)}/api/me") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(MeUpdateRequest(nickname = nickname, avatar = avatar))
        }
        return response.decodeOrThrow()
    }

    /** 登录设备列表 */
    suspend fun sessions(baseUrl: String, token: String): List<SessionViewDto> {
        val response = http.get("${base(baseUrl)}/api/me/sessions") {
            bearer(token)
        }
        return response.decodeOrThrow<SessionsResponse>().sessions
    }

    /** 撤销指定设备会话 */
    suspend fun deleteSession(baseUrl: String, token: String, id: Long) {
        val response = http.delete("${base(baseUrl)}/api/me/sessions/$id") {
            bearer(token)
        }
        response.decodeOrThrow<SimpleOk>()
    }

    /** 两步验证状态 */
    suspend fun twofaStatus(baseUrl: String, token: String): TwoFaStatus {
        return http.get("${base(baseUrl)}/api/me/2fa") {
            bearer(token)
        }.decodeOrThrow()
    }

    /** TOTP 初始化：返回密钥与 otpauth URL（尚未启用） */
    suspend fun twofaTotpSetup(baseUrl: String, token: String): TwoFaSetup {
        return http.post("${base(baseUrl)}/api/me/2fa/totp/setup") {
            bearer(token)
        }.decodeOrThrow()
    }

    /** 提交 6 位验证器码开启 TOTP，返回一次性恢复码 */
    suspend fun twofaTotpEnable(baseUrl: String, token: String, code: String, password: String? = null): TwoFaEnableResult {
        return http.post("${base(baseUrl)}/api/me/2fa/totp/enable") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(TwoFaCodeRequest(code, password))
        }.decodeOrThrow()
    }

    /** 向本人邮箱发送开启验证码 */
    suspend fun twofaEmailCode(baseUrl: String, token: String): TwoFaEmailCodeResult {
        return http.post("${base(baseUrl)}/api/me/2fa/email/code") {
            bearer(token)
        }.decodeOrThrow()
    }

    /** 提交邮箱验证码开启两步验证 */
    suspend fun twofaEmailEnable(baseUrl: String, token: String, code: String, password: String? = null): TwoFaEnableResult {
        return http.post("${base(baseUrl)}/api/me/2fa/email/enable") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(TwoFaCodeRequest(code, password))
        }.decodeOrThrow()
    }

    /** 关闭两步验证（需密码再认证） */
    suspend fun twofaDisable(baseUrl: String, token: String, password: String) {
        http.post("${base(baseUrl)}/api/me/2fa/disable") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(TwoFaPasswordRequest(password))
        }.decodeOrThrow<SimpleOk>()
    }

    /**
     * 拉历史消息：不带 beforeId 取最新一页（降序），带 beforeId 取更早一页。
     */
    suspend fun messages(
        baseUrl: String,
        token: String,
        convId: Long,
        beforeId: Long? = null,
        limit: Int = 30,
    ): MessagePage {
        val response = http.get("${base(baseUrl)}/api/conversations/$convId/messages") {
            bearer(token)
            parameter("limit", limit)
            if (beforeId != null) parameter("beforeId", beforeId)
        }
        return response.decodeOrThrow()
    }

    /**
     * 已读回执（规范端点 PUT /read-cursor，POST /read 已废弃）。
     */
    suspend fun markRead(baseUrl: String, token: String, convId: Long, upToId: Long) {
        val response = http.put("${base(baseUrl)}/api/conversations/$convId/read-cursor") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(ReadRequest(upToId = upToId))
        }
        response.decodeOrThrow<SimpleOk>()
    }

    // ---- E2EE（主仓库默认开启 + 服务端托管会话密钥）----

    /** 取会话 E2EE 开关与托管会话密钥（base64url 32 字节）。 */
    suspend fun convE2eeKey(baseUrl: String, token: String, convId: Long): E2eeKeyDto {
        return http.get("${base(baseUrl)}/api/e2ee/conversations/$convId/key") {
            bearer(token)
        }.decodeOrThrow()
    }

    /** 上报加密会话引用的 /uploads 附件地址，避免孤儿文件 GC 误删。 */
    suspend fun protectE2eeUrls(baseUrl: String, token: String, convId: Long, urls: List<String>) {
        http.put("${base(baseUrl)}/api/e2ee/conversations/$convId/protected-urls") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(E2eeProtectedUrlsRequest(urls))
        }.decodeOrThrow<SimpleOk>()
    }

    /** 媒体上传（multipart，字段名 file），返回本站存储 URL。 */
    suspend fun upload(
        baseUrl: String,
        token: String,
        kind: String,
        bytes: ByteArray,
        fileName: String,
        mime: String,
    ): UploadDto {
        val response = http.post("${base(baseUrl)}/api/upload?kind=$kind") {
            bearer(token)
            setBody(
                MultiPartFormDataContent(
                    formData {
                        append(
                            "file",
                            bytes,
                            Headers.build {
                                append(HttpHeaders.ContentType, mime)
                                append(HttpHeaders.ContentDisposition, "filename=\"$fileName\"")
                            },
                        )
                    },
                ),
            )
        }
        return response.decodeOrThrow()
    }

    /** 退出（免鉴权，只清服务端 cookie；移动端无 cookie，失败不影响本地清理） */
    suspend fun logout(baseUrl: String) {
        runCatching { http.post("${base(baseUrl)}/api/auth/logout") }
    }

    // ---- 好友（文档 §4）----

    suspend fun friends(baseUrl: String, token: String): List<FriendItemDto> {
        return http.get("${base(baseUrl)}/api/friends") { bearer(token) }.decodeOrThrow()
    }

    suspend fun friendRequests(baseUrl: String, token: String): List<FriendRequestDto> {
        return http.get("${base(baseUrl)}/api/friends/requests") { bearer(token) }.decodeOrThrow()
    }

    suspend fun applyFriend(baseUrl: String, token: String, toUsername: String) {
        val response = http.post("${base(baseUrl)}/api/friends/apply") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(ApplyFriendRequest(toUsername = toUsername))
        }
        response.decodeOrThrow<SimpleOk>()
    }

    suspend fun handleFriend(baseUrl: String, token: String, requestId: Long, accept: Boolean) {
        val response = http.post("${base(baseUrl)}/api/friends/handle") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(HandleFriendRequest(requestId = requestId, accept = accept))
        }
        response.decodeOrThrow<SimpleOk>()
    }

    suspend fun searchUsers(baseUrl: String, token: String, kw: String): List<UserDto> {
        return http.get("${base(baseUrl)}/api/users/search") {
            bearer(token)
            parameter("kw", kw)
        }.decodeOrThrow()
    }

    suspend fun searchMessages(
        baseUrl: String,
        token: String,
        kw: String,
        convId: Long? = null,
        limit: Int = 20,
    ): List<SearchHitDto> {
        return http.get("${base(baseUrl)}/api/search/messages") {
            bearer(token)
            parameter("kw", kw)
            convId?.let { parameter("convId", it) }
            parameter("limit", limit)
        }.decodeOrThrow()
    }

    // ---- 功能补全：会话 / 群 / 消息管理（对齐后端需求规格 §3.2）----

    /** 发起单聊（须为好友；已有会话则复用） */
    @Serializable
    data class StartSingleRequest(val toUserId: Long)

    suspend fun startSingle(baseUrl: String, token: String, toUserId: Long): ConversationDto {
        return http.post("${base(baseUrl)}/api/conversations/single") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(StartSingleRequest(toUserId))
        }.decodeOrThrow()
    }

    /** 创建群聊（创建者自动入群为 owner） */
    suspend fun createGroup(baseUrl: String, token: String, name: String): ConversationDto {
        return http.post("${base(baseUrl)}/api/conversations/group") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(GroupCreateRequest(name))
        }.decodeOrThrow()
    }

    /** 按群名模糊搜索会话 */
    suspend fun searchConversations(baseUrl: String, token: String, kw: String): List<ConversationDto> {
        return http.get("${base(baseUrl)}/api/conversations/search") {
            bearer(token)
            parameter("kw", kw)
        }.decodeOrThrow()
    }

    /** 改群名（仅群主） */
    suspend fun patchConversationName(baseUrl: String, token: String, convId: Long, name: String) {
        http.patch("${base(baseUrl)}/api/conversations/$convId") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(ConversationRenameRequest(name))
        }.decodeOrThrow<SimpleOk>()
    }

    /** 全员禁言（群主 / 管理员） */
    suspend fun muteAll(baseUrl: String, token: String, convId: Long, muted: Boolean) {
        http.put("${base(baseUrl)}/api/conversations/$convId/mute-all") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(MuteAllRequest(muted))
        }.decodeOrThrow<SimpleOk>()
    }

    /** 禁言成员（分钟，0 = 解除；群主 / 管理员） */
    suspend fun muteMember(baseUrl: String, token: String, convId: Long, userId: Long, minutes: Int) {
        http.patch("${base(baseUrl)}/api/conversations/$convId/members/$userId") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(MemberMuteRequest(minutes))
        }.decodeOrThrow<SimpleOk>()
    }

    /** 设置 / 取消管理员（仅群主） */
    suspend fun setMemberAdmin(baseUrl: String, token: String, convId: Long, userId: Long, admin: Boolean) {
        http.patch("${base(baseUrl)}/api/conversations/$convId/members/$userId") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(MemberAdminRequest(admin))
        }.decodeOrThrow<SimpleOk>()
    }

    /** 转让群主（双方 role 互换） */
    suspend fun transferOwner(baseUrl: String, token: String, convId: Long, userId: Long) {
        http.put("${base(baseUrl)}/api/conversations/$convId/owner") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(OwnerTransferRequest(userId))
        }.decodeOrThrow<SimpleOk>()
    }

    /** 踢人（不能踢群主） */
    suspend fun kickMember(baseUrl: String, token: String, convId: Long, userId: Long) {
        http.delete("${base(baseUrl)}/api/conversations/$convId/members/$userId") {
            bearer(token)
        }.decodeOrThrow<SimpleOk>()
    }

    /** 批量邀请入群（只能邀请自己的好友，最多 50 人） */
    suspend fun inviteMembers(baseUrl: String, token: String, convId: Long, userIds: List<Long>) {
        http.post("${base(baseUrl)}/api/conversations/$convId/members") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(InviteMembersRequest(userIds))
        }.decodeOrThrow<SimpleOk>()
    }

    /** 仅自己删除（写 message_deletions，对方仍可见） */
    suspend fun deleteMessageForMe(baseUrl: String, token: String, convId: Long, messageId: Long) {
        http.delete("${base(baseUrl)}/api/conversations/$convId/messages/$messageId") {
            bearer(token)
        }.decodeOrThrow<SimpleOk>()
    }

    /** 清空我的聊天记录（消息本体保留） */
    suspend fun clearMessages(baseUrl: String, token: String, convId: Long, upToId: Long?) {
        http.delete("${base(baseUrl)}/api/conversations/$convId/messages") {
            bearer(token)
            if (upToId != null) parameter("upToId", upToId)
        }.decodeOrThrow<SimpleOk>()
    }

    /** 群文件列表（新→旧） */
    suspend fun conversationFiles(baseUrl: String, token: String, convId: Long): List<ConversationFileDto> {
        return http.get("${base(baseUrl)}/api/conversations/$convId/files") {
            bearer(token)
        }.decodeOrThrow()
    }

    /** 收藏列表（按收藏时间倒序） */
    suspend fun favorites(baseUrl: String, token: String, limit: Int = 100): List<FavoriteItemDto> {
        return http.get("${base(baseUrl)}/api/favorites") {
            bearer(token)
            parameter("limit", limit)
        }.decodeOrThrow()
    }

    /** 收藏消息（幂等） */
    suspend fun favorite(baseUrl: String, token: String, messageId: Long) {
        http.put("${base(baseUrl)}/api/messages/$messageId/favorite") {
            bearer(token)
        }.decodeOrThrow<SimpleOk>()
    }

    /** 取消收藏 */
    suspend fun unfavorite(baseUrl: String, token: String, messageId: Long) {
        http.delete("${base(baseUrl)}/api/messages/$messageId/favorite") {
            bearer(token)
        }.decodeOrThrow<SimpleOk>()
    }

    /** 举报消息（理由 1-200 字） */
    suspend fun report(baseUrl: String, token: String, messageId: Long, reason: String) {
        http.post("${base(baseUrl)}/api/messages/$messageId/report") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(ReportRequest(reason))
        }.decodeOrThrow<SimpleOk>()
    }

    // ---- 拉黑 ----

    /** 我是否拉黑了对方 */
    suspend fun blockStatus(baseUrl: String, token: String, userId: Long): BlockStatusResponse {
        return http.get("${base(baseUrl)}/api/users/$userId/block") {
            bearer(token)
        }.decodeOrThrow()
    }

    /** 拉黑（幂等，不能拉黑自己） */
    suspend fun block(baseUrl: String, token: String, userId: Long) {
        http.post("${base(baseUrl)}/api/users/$userId/block") {
            bearer(token)
        }.decodeOrThrow<SimpleOk>()
    }

    /** 取消拉黑 */
    suspend fun unblock(baseUrl: String, token: String, userId: Long) {
        http.delete("${base(baseUrl)}/api/users/$userId/block") {
            bearer(token)
        }.decodeOrThrow<SimpleOk>()
    }

    /** 删除好友（双向，单聊会话保留） */
    suspend fun deleteFriend(baseUrl: String, token: String, friendId: Long) {
        http.delete("${base(baseUrl)}/api/friends/$friendId") {
            bearer(token)
        }.decodeOrThrow<SimpleOk>()
    }

    /** 退出其他设备（token_version+1，全端踢线） */
    suspend fun logoutOthers(baseUrl: String, token: String) {
        http.post("${base(baseUrl)}/api/me/logout-others") {
            bearer(token)
        }.decodeOrThrow<SimpleOk>()
    }

    // ---- 扫码登录（确认端）----

    /** 生成扫码会话（免鉴权；桌面端调用） */
    suspend fun qrStart(baseUrl: String): QrStartResponse {
        return http.post("${base(baseUrl)}/api/auth/qr/start") {
            contentType(ContentType.Application.Json)
        }.decodeOrThrow()
    }

    /** 轮询扫码状态（免鉴权；token 传 body 防进访问日志） */
    @Serializable
    data class QrStatusRequest(val token: String)

    suspend fun qrStatus(baseUrl: String, token: String): QrStatusResponse {
        return http.post("${base(baseUrl)}/api/auth/qr/status") {
            contentType(ContentType.Application.Json)
            setBody(QrStatusRequest(token))
        }.decodeOrThrow()
    }

    // ---- 群邀请链接 ----

    /** 邀请链接公开信息（免登录） */
    suspend fun inviteInfo(baseUrl: String, token: String): InviteInfoDto {
        return http.get("${base(baseUrl)}/api/invite/$token") {
        }.decodeOrThrow()
    }

    /** 通过邀请链接入群（免登录） */
    suspend fun inviteJoin(baseUrl: String, token: String): InviteJoinResult {
        return http.post("${base(baseUrl)}/api/invite/$token/join") {
        }.decodeOrThrow()
    }

    private fun io.ktor.client.request.HttpRequestBuilder.bearer(token: String) {
        header(HttpHeaders.Authorization, "Bearer $token")
        header("X-Client-Platform", AppConfig.CLIENT_PLATFORM)
        header("X-Client-Type", AppConfig.CLIENT_TYPE)
        header("X-Client-Version", AppConfig.CLIENT_VERSION)
    }

    private suspend inline fun <reified T> HttpResponse.decodeOrThrow(): T {
        throwIfFailed()
        return body()
    }

    private suspend fun HttpResponse.throwIfFailed() {
        if (status.isSuccess()) return
        val text = runCatching { bodyAsText() }.getOrElse { "" }
        val message = runCatching {
            json.parseToJsonElement(text).jsonObject["error"]?.jsonPrimitive?.content
        }.getOrNull()
        throw ApiException(status.value, message ?: "请求失败（${status.value}）")
    }
}

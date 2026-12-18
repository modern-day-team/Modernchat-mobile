package com.modernchat.mobile.data.net

import com.modernchat.mobile.config.AppConfig
import com.modernchat.mobile.data.model.ApplyFriendRequest
import com.modernchat.mobile.data.model.ClientVersionDto
import com.modernchat.mobile.data.model.ConversationDto
import com.modernchat.mobile.data.model.ConversationMemberDto
import com.modernchat.mobile.data.model.ConversationPrefsRequest
import com.modernchat.mobile.data.model.E2eeKeyDto
import com.modernchat.mobile.data.model.E2eeProtectedUrlsRequest
import com.modernchat.mobile.data.model.FriendItemDto
import com.modernchat.mobile.data.model.FriendRequestDto
import com.modernchat.mobile.data.model.HandleFriendRequest
import com.modernchat.mobile.data.model.LoginOutcome
import com.modernchat.mobile.data.model.LoginPayloadParser
import com.modernchat.mobile.data.model.LoginRequest
import com.modernchat.mobile.data.model.LoginResponse
import com.modernchat.mobile.data.model.MeUpdateRequest
import com.modernchat.mobile.data.model.MessagePage
import com.modernchat.mobile.data.model.QrConfirmRequest
import com.modernchat.mobile.data.model.ReadRequest
import com.modernchat.mobile.data.model.SearchHitDto
import com.modernchat.mobile.data.model.SessionViewDto
import com.modernchat.mobile.data.model.SessionsResponse
import com.modernchat.mobile.data.model.SimpleOk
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
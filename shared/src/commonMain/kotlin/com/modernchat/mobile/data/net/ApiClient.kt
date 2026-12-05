package com.modernchat.mobile.data.net

import com.modernchat.mobile.data.model.ConversationDto
import com.modernchat.mobile.data.model.LoginRequest
import com.modernchat.mobile.data.model.LoginResponse
import com.modernchat.mobile.data.model.MessagePage
import com.modernchat.mobile.data.model.ReadRequest
import com.modernchat.mobile.data.model.SimpleOk
import com.modernchat.mobile.data.model.UserDto
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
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
            expectSuccess = false
        }
    }

    private fun base(baseUrl: String): String = baseUrl.trimEnd('/')

    suspend fun login(baseUrl: String, username: String, password: String): LoginResponse {
        val response = http.post("${base(baseUrl)}/api/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(username = username, password = password))
        }
        return response.decodeOrThrow()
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

    suspend fun markRead(baseUrl: String, token: String, convId: Long, upToId: Long) {
        val response = http.post("${base(baseUrl)}/api/conversations/$convId/read") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(ReadRequest(upToId = upToId))
        }
        response.decodeOrThrow<SimpleOk>()
    }

    private fun io.ktor.client.request.HttpRequestBuilder.bearer(token: String) {
        header(HttpHeaders.Authorization, "Bearer $token")
        header("X-Client-Platform", "mobile")
        header("X-Client-Type", "kuikly-android")
    }

    private suspend inline fun <reified T> HttpResponse.decodeOrThrow(): T {
        if (status.isSuccess()) {
            return body()
        }
        val text = runCatching { bodyAsText() }.getOrElse { "" }
        val message = runCatching {
            json.parseToJsonElement(text).jsonObject["error"]?.jsonPrimitive?.content
        }.getOrNull()
        throw ApiException(status.value, message ?: "请求失败（${status.value}）")
    }
}
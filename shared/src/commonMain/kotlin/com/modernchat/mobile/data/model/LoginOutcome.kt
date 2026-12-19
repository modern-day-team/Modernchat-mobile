package com.modernchat.mobile.data.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 密码登录结果：主仓库 2026-12 起已开启 2FA 的账号只返回 `{twofa:true,ticket,method}`，
 * 需继续 `POST /api/auth/2fa/verify {ticket, code}` 才能拿到 token。
 */
sealed class LoginOutcome {
    data class Success(val token: String, val user: UserDto) : LoginOutcome()
    data class TwofaRequired(val ticket: String, val method: String) : LoginOutcome()
}

/** 登录响应解析（纯逻辑，便于 commonTest 覆盖两条分支）。 */
object LoginPayloadParser {
    fun parse(json: Json, text: String): LoginOutcome {
        val root = json.parseToJsonElement(text).jsonObject
        val twofa = root["twofa"]?.jsonPrimitive?.contentOrNull == "true"
        if (twofa) {
            val ticket = root["ticket"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val method = root["method"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: "app"
            if (ticket.isNotBlank()) return LoginOutcome.TwofaRequired(ticket, method)
        }
        val body = json.decodeFromString(LoginResponse.serializer(), text)
        return LoginOutcome.Success(body.token, body.user)
    }
}

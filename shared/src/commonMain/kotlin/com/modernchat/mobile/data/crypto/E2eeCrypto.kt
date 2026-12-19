package com.modernchat.mobile.data.crypto

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * E2EE 会话消息加解密（平台实现）：
 * 信封 = 'enc1.' + base64url([ver=1][nonce12][ciphertext+tag])；
 * AES-256-GCM，AAD = 'mc-e2ee|<convId>|<purpose>'，与主仓库 web/src/core/crypto/message.ts 同口径。
 * 会话密钥（32 字节）由服务端托管，经 GET /api/e2ee/conversations/:id/key 下发。
 */
expect object E2eeCrypto {
    suspend fun encrypt(plain: String, key: ByteArray, convId: Long, purpose: String): String
    suspend fun decrypt(envelope: String, key: ByteArray, convId: Long, purpose: String): String
}

data class ParsedEnvelope(val nonce: ByteArray, val ciphertext: ByteArray)

data class AgentInfo(val id: Long, val name: String, val color: String)

data class AgentEnvelope(val text: String, val agent: AgentInfo)

/** 纯 Kotlin 的编解码与校验工具（跨平台可测，不依赖平台加密库）。 */
object E2eeCodec {
    const val ENC_PREFIX = "enc1."
    private const val B64URL = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    private val agentJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun isEncrypted(content: String): Boolean = content.startsWith(ENC_PREFIX)

    /** AAD 绑定会话 id 与用途（msg/edit 隔离）。 */
    fun aad(convId: Long, purpose: String): ByteArray = "mc-e2ee|$convId|$purpose".encodeToByteArray()

    fun base64UrlEncode(bytes: ByteArray): String {
        val sb = StringBuilder()
        var i = 0
        while (i < bytes.size) {
            val a = bytes[i].toInt() and 0xFF
            val b = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else 0
            val c = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else 0
            sb.append(B64URL[a ushr 2])
            sb.append(B64URL[((a and 3) shl 4) or (b ushr 4)])
            if (i + 1 < bytes.size) sb.append(B64URL[((b and 15) shl 2) or (c ushr 6)])
            if (i + 2 < bytes.size) sb.append(B64URL[c and 63])
            i += 3
        }
        return sb.toString()
    }

    fun base64UrlDecode(text: String): ByteArray {
        if (text.length % 4 == 1) throw IllegalArgumentException("invalid base64url")
        val out = ArrayList<Byte>(text.length * 3 / 4 + 2)
        var i = 0
        while (i < text.length) {
            val c0 = B64URL.indexOf(text[i])
            val c1 = if (i + 1 < text.length) B64URL.indexOf(text[i + 1]) else -1
            val c2 = if (i + 2 < text.length) B64URL.indexOf(text[i + 2]) else -1
            val c3 = if (i + 3 < text.length) B64URL.indexOf(text[i + 3]) else -1
            if (c0 < 0 ||
                (i + 1 < text.length && c1 < 0) ||
                (i + 2 < text.length && c2 < 0) ||
                (i + 3 < text.length && c3 < 0)
            ) {
                throw IllegalArgumentException("invalid base64url")
            }
            out.add(((c0 shl 2) or (c1 ushr 4)).toByte())
            if (i + 2 < text.length) out.add((((c1 and 15) shl 4) or (c2 ushr 2)).toByte())
            if (i + 3 < text.length) out.add((((c2 and 3) shl 6) or c3).toByte())
            i += 4
        }
        return out.toByteArray()
    }

    fun parseKey(key: String): ByteArray {
        val raw = base64UrlDecode(key.trim())
        require(raw.size == 32) { "会话密钥长度无效" }
        return raw
    }

    fun buildEnvelope(nonce: ByteArray, ciphertext: ByteArray): String {
        require(nonce.size == 12) { "nonce 必须 12 字节" }
        val out = ByteArray(1 + nonce.size + ciphertext.size)
        out[0] = 1
        nonce.copyInto(out, 1)
        ciphertext.copyInto(out, 1 + nonce.size)
        return ENC_PREFIX + base64UrlEncode(out)
    }

    fun parseEnvelope(envelope: String): ParsedEnvelope {
        require(isEncrypted(envelope)) { "消息不是加密信封" }
        val raw = base64UrlDecode(envelope.substring(ENC_PREFIX.length))
        require(raw.size >= 1 + 12 + 16 && raw[0].toInt() == 1) { "加密信封格式无效" }
        return ParsedEnvelope(
            nonce = raw.copyOfRange(1, 13),
            ciphertext = raw.copyOfRange(13, raw.size),
        )
    }

    /** 端侧 Agent 信封：E2EE 会话本地解密后得到 `{v:1,kind:"agent",agent,text}`。 */
    fun decodeAgentEnvelope(plain: String): AgentEnvelope? {
        if (!plain.startsWith("{")) return null
        return try {
            val root = agentJson.parseToJsonElement(plain).jsonObject
            if (root["v"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() != 1) return null
            if (root["kind"]?.jsonPrimitive?.contentOrNull != "agent") return null
            val text = root["text"]?.jsonPrimitive?.contentOrNull ?: return null
            val agent = root["agent"]?.jsonObject ?: return null
            val name = agent["name"]?.jsonPrimitive?.contentOrNull ?: return null
            val id = agent["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
            val color = agent["color"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: "#0052D9"
            AgentEnvelope(text = text, agent = AgentInfo(id = id, name = name, color = color))
        } catch (_: Throwable) {
            null
        }
    }
}

package com.modernchat.mobile.data.model

import com.modernchat.mobile.data.crypto.E2eeCodec
import com.modernchat.mobile.data.net.isAuthErrorReason
import com.modernchat.mobile.pages.parseQrTokenInput
import com.modernchat.mobile.runtime.ChatRuntime
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/** 与主仓库 2FA / E2EE / Agent 帧兼容相关的纯逻辑测试。 */
class E2eeAndLoginCompatTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Test
    fun conversationPreviewShowsEncryptedAndFilePlaceholders() {
        assertEquals("[加密消息]", ConversationDto(id = 1, lastMessageType = "encrypted").previewText())
        assertEquals("[文件]", ConversationDto(id = 1, lastMessageType = "file").previewText())
    }

    @Test
    fun loginPayloadDetectsTwofaChallenge() {
        val email = LoginPayloadParser.parse(json, """{"twofa":true,"ticket":"t-1","method":"email"}""")
        assertTrue(email is LoginOutcome.TwofaRequired)
        assertEquals("t-1", email.ticket)
        assertEquals("email", email.method)

        val app = LoginPayloadParser.parse(json, """{"twofa":true,"ticket":"t-2","method":""}""")
        assertTrue(app is LoginOutcome.TwofaRequired)
        assertEquals("app", app.method)

        val ok = LoginPayloadParser.parse(
            json,
            """{"token":"jwt-1","user":{"id":7,"username":"u","nickname":"n"}}""",
        )
        assertTrue(ok is LoginOutcome.Success)
        assertEquals("jwt-1", ok.token)
        assertEquals(7L, ok.user.id)
    }

    @Test
    fun base64UrlAndEnvelopeRoundTrip() {
        val bytes = ByteArray(256) { it.toByte() }
        assertContentEquals(bytes, E2eeCodec.base64UrlDecode(E2eeCodec.base64UrlEncode(bytes)))
        assertFailsWith<IllegalArgumentException> { E2eeCodec.base64UrlDecode("abc+def/") }

        val envelope =
            "enc1.ARAREhMUFRYXGBkaG1pcEv8g1DzgeRXau4B_XYIiHzlpSKtl-TWrDKIv6WZecZnBTPD-Q1kKVlFG"
        assertTrue(E2eeCodec.isEncrypted(envelope))
        val parsed = E2eeCodec.parseEnvelope(envelope)
        assertEquals(12, parsed.nonce.size)
        assertTrue(parsed.ciphertext.size >= 16)
        assertFailsWith<IllegalArgumentException> { E2eeCodec.parseEnvelope("plain text") }
        assertEquals(32, E2eeCodec.parseKey(E2eeCodec.base64UrlEncode(ByteArray(32) { 7 })).size)
        assertFailsWith<IllegalArgumentException> { E2eeCodec.parseKey("short") }
    }

    @Test
    fun decodesAgentEnvelopeFromDecryptedPlaintext() {
        val env = E2eeCodec.decodeAgentEnvelope(
            """{"v":1,"kind":"agent","agent":{"id":3,"name":"小助手","color":"#0052D9"},"text":"你好"}""",
        )
        assertEquals("你好", env?.text)
        assertEquals(3L, env?.agent?.id)
        assertEquals("小助手", env?.agent?.name)
        assertEquals("#0052D9", env?.agent?.color)
        assertEquals(null, E2eeCodec.decodeAgentEnvelope("普通文本"))
        assertEquals(null, E2eeCodec.decodeAgentEnvelope("""{"v":1,"kind":"agent"}"""))
    }

    @Test
    fun wsMessageFrameParsesAgentAndMentions() {
        val raw =
            """{"type":"message","id":1026,"convId":1,"from":{"id":0,"kind":"agent","agentId":3,"nickname":"小助手","avatarColor":"#0052D9"},"content":"hi","msgType":"text","clientMsgId":"ar-9","mentions":[7],"forwarded":true,"replyToId":42,"createdAt":"2026-12-15T08:00:00Z"}"""
        val frame = json.decodeFromString(WsMessageFrame.serializer(), raw)
        assertEquals("agent", frame.from?.kind)
        assertEquals(3L, frame.from?.agentId)
        assertEquals("小助手", frame.from?.nickname)
        assertEquals(listOf(7L), frame.mentions)
        assertTrue(frame.forwarded)
        assertEquals(42L, frame.replyToId)
    }

    @Test
    fun wsAuthErrorFramesAreTerminalOnly() {
        assertTrue(isAuthErrorReason("登录已失效，请重新登录"))
        assertTrue(isAuthErrorReason("账号已被封禁"))
        assertTrue(isAuthErrorReason("Unauthorized token"))
        assertFalse(isAuthErrorReason("未知帧类型"))
        assertFalse(isAuthErrorReason(""))
    }

    @Test
    fun qrTokenInputParsesLinkAndRawTicket() {
        assertEquals("abc_DEF-123", parseQrTokenInput("https://chat.example.com/app/qr/abc_DEF-123"))
        assertEquals("abc_DEF-123", parseQrTokenInput("https://chat.example.com/app/qr/abc_DEF-123?x=1#frag"))
        assertEquals("abc_DEF-123", parseQrTokenInput("  abc_DEF-123  "))
        assertEquals("https://other/path", parseQrTokenInput("https://other/path"))
        assertEquals("", parseQrTokenInput("   "))
        assertEquals("", parseQrTokenInput("https://chat.example.com/app/qr/"))
    }

    @Test
    fun e2eeDecryptBackoffMatchesCore() {
        assertEquals(listOf(100L, 250L, 450L, 650L), ChatRuntime.e2eeDecryptBackoffMs)
    }

    @Test
    fun clientVersionResponseParsesUpgradeHint() {
        val upgrade = json.decodeFromString(
            ClientVersionDto.serializer(),
            """{"version":"0.14.0","minVersion":"0.12.0","upgradeRequired":true,"message":"当前客户端版本过低，请升级后再使用"}""",
        )
        assertTrue(upgrade.upgradeRequired)
        assertEquals("0.14.0", upgrade.version)
        assertEquals("0.12.0", upgrade.minVersion)
        assertEquals("当前客户端版本过低，请升级后再使用", upgrade.message)

        val ok = json.decodeFromString(
            ClientVersionDto.serializer(),
            """{"version":"0.14.0","minVersion":"0.10.0","upgradeRequired":false}""",
        )
        assertFalse(ok.upgradeRequired)
        assertEquals(null, ok.message)
    }
}

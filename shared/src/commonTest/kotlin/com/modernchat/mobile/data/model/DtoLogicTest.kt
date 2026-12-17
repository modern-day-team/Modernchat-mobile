package com.modernchat.mobile.data.model

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 纯逻辑与契约解析单测（不依赖 Kuikly 运行时 / 网络）。
 * 覆盖：会话展示名与预览、乐观消息判定、搜索命中与 2FA 状态解析、WS chat 帧序列化。
 */
class DtoLogicTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Test
    fun conversationDisplayNamePrefersPeerThenGroupName() {
        val direct = ConversationDto(id = 1, type = 1, peer = UserDto(id = 2, nickname = "小明"))
        val group = ConversationDto(id = 3, type = 2, name = "公共聊天室")
        val empty = ConversationDto(id = 4)

        assertEquals("小明", direct.displayName())
        assertEquals("公共聊天室", group.displayName())
        assertEquals("会话", empty.displayName())
    }

    @Test
    fun conversationPreviewMapsMediaTypesAndTruncates() {
        assertEquals("[图片]", ConversationDto(id = 1, lastMessageType = "image").previewText())
        assertEquals("[语音]", ConversationDto(id = 1, lastMessageType = "audio").previewText())
        assertEquals("[视频]", ConversationDto(id = 1, lastMessageType = "video").previewText())
        assertEquals("消息已撤回", ConversationDto(id = 1, lastMessageType = "recalled").previewText())

        val long = "a".repeat(40)
        val preview = ConversationDto(id = 1, lastMessagePreview = long).previewText()
        assertEquals(31, preview.length)
        assertTrue(preview.endsWith("…"))
    }

    @Test
    fun pendingMessageHasNoServerId() {
        assertTrue(MessageDto(id = 0, content = "hi").isPending())
        assertFalse(MessageDto(id = 9, content = "hi").isPending())
    }

    @Test
    fun searchHitParsesRealBackendPayload() {
        val raw = """
            [{"messageId":6,"conversationId":1,"convType":2,"convName":"公共聊天室",
              "senderId":4,"senderNickname":"ssc","msgType":"text",
              "content":"edit testv2","createdAt":"2026-12-17T23:50:56.716+08:00"}]
        """.trimIndent()
        val hits = json.decodeFromString<List<SearchHitDto>>(raw)
        assertEquals(1, hits.size)
        assertEquals(1L, hits[0].conversationId)
        assertEquals("公共聊天室", hits[0].convName)
        assertEquals(4L, hits[0].senderId)
    }

    @Test
    fun twoFaStatusParsesRealPayload() {
        val status = json.decodeFromString<TwoFaStatus>("""{"email":true,"enabled":true,"method":"app"}""")
        assertTrue(status.enabled)
        assertTrue(status.email)
        assertEquals("app", status.method)
    }

    @Test
    fun chatFrameSerializesOptionalFields() {
        val frame = ChatFrame(
            convId = 1,
            clientMsgId = "c-1",
            content = "mobile test",
            msgType = "text",
            forwarded = true,
            mentions = listOf(2L, 3L),
        )
        val text = json.encodeToString(ChatFrame.serializer(), frame)
        assertTrue(text.contains("\"forwarded\":true"))
        assertTrue(text.contains("\"mentions\":[2,3]"))
        assertTrue(text.contains("\"type\":\"chat\""))
        assertFalse(text.contains("replyToId"))
    }

    @Test
    fun twoFaCodeRequestCarriesPasswordForEnable() {
        val text = json.encodeToString(TwoFaCodeRequest.serializer(), TwoFaCodeRequest("123456", "pwd"))
        assertTrue(text.contains("\"code\":\"123456\""))
        assertTrue(text.contains("\"password\":\"pwd\""))
    }
}

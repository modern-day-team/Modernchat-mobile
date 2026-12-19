package com.modernchat.mobile

import java.io.File
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 消费 Modernchat-new 的 WS 帧金样本，防止移动端与主仓协议口径漂移。
 * 文件来自 contracts/README.md 规定的 test/fixtures/contracts/ 副本（2026-12-15 版）。
 */
class ContractFramesTest {

    private fun fixture(name: String): File {
        var dir = File(System.getProperty("user.dir") ?: ".")
        repeat(8) {
            val candidate = File(dir, "test/fixtures/contracts/$name")
            if (candidate.exists()) return candidate
            dir = dir.parentFile ?: return candidate
        }
        return File(dir, "test/fixtures/contracts/$name")
    }

    @Test
    fun goldenFramesMatchFingerprint() {
        val jsonFile = fixture("ws_frames.json")
        val shaFile = fixture("ws_frames.sha256")
        assertTrue(jsonFile.exists(), "缺少 ws_frames.json 金样本副本")
        assertTrue(shaFile.exists(), "缺少 ws_frames.sha256 指纹副本")

        val normalized = jsonFile.readText().replace("\r\n", "\n")
        val expected = shaFile.readText().trim().substringBefore(' ')
        val actual = MessageDigest.getInstance("SHA-256")
            .digest(normalized.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        assertEquals(expected, actual, "金样本内容与指纹不一致，请从 Modernchat-new/contracts 重新同步")
    }

    @Test
    fun goldenFramesCoverAgentAndE2eeFrames() {
        val root = Json.parseToJsonElement(fixture("ws_frames.json").readText()).jsonObject
        val c2s = root["clientToServer"]?.jsonObject ?: error("金样本缺少 clientToServer")
        val s2c = root["serverToClient"]?.jsonObject ?: error("金样本缺少 serverToClient")

        for (key in listOf("agent.invoke", "agent.cancel", "agent.approve")) {
            assertTrue(c2s.containsKey(key), "金样本缺少上行帧 $key")
        }
        for (key in listOf(
            "message_agent",
            "e2ee_state",
            "agent_start",
            "agent_delta",
            "agent_end",
            "agent_error",
            "agent_tool_call",
            "agent_approval",
        )) {
            assertTrue(s2c.containsKey(key), "金样本缺少下行帧 $key")
        }

        val e2ee = s2c["e2ee_state"]?.jsonObject ?: error("e2ee_state 结构异常")
        assertEquals("e2ee_state", e2ee["type"]?.jsonPrimitive?.content)
        assertEquals(1L, e2ee["convId"]?.jsonPrimitive?.content?.toLongOrNull())

        // message_agent 的键名是语义名，type 仍是 message（Agent 发出的普通消息帧）
        val agentMsg = s2c["message_agent"]?.jsonObject ?: error("message_agent 结构异常")
        assertEquals("message", agentMsg["type"]?.jsonPrimitive?.content)
        val from = agentMsg["from"]?.jsonObject ?: error("message_agent 缺少 from")
        assertEquals("agent", from["kind"]?.jsonPrimitive?.content)
        assertEquals(3L, from["agentId"]?.jsonPrimitive?.content?.toLongOrNull())
    }
}

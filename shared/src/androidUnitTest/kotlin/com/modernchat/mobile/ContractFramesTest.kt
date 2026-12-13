package com.modernchat.mobile

import java.io.File
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 消费 Modernchat-new 的 WS 帧金样本，防止移动端与主仓协议口径漂移。
 * 文件来自 contracts/README.md 规定的 test/fixtures/contracts/ 副本。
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
    fun goldenFramesIncludeE2eeState() {
        val text = fixture("ws_frames.json").readText()
        val state = Regex("\"e2ee_state\"\\s*:\\s*\\{([^}]*)\\}").find(text)?.groupValues?.get(1)
        assertNotNull(state, "金样本缺少 e2ee_state 下行帧")
        assertTrue(state.contains("\"type\": \"e2ee_state\""), "e2ee_state.type 不正确")
        assertTrue(state.contains("\"convId\": 1"), "e2ee_state.convId 不正确")
        assertTrue(state.contains("\"enabled\": false"), "e2ee_state.enabled 不正确")
        assertTrue(state.contains("\"byUserId\""), "e2ee_state 缺少 byUserId")
    }
}

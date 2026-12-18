package com.modernchat.mobile

import com.modernchat.mobile.data.crypto.E2eeCodec
import com.modernchat.mobile.data.crypto.E2eeCrypto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** E2EE 平台加解密测试：与主仓库 WebCrypto 同口径（AES-256-GCM + AAD 绑定）。 */
class E2eeCryptoAndroidTest {

    private val ck = ByteArray(32) { (it + 1).toByte() }

    @Test
    fun decryptsCoreWebVector() = runBlocking {
        // 固定向量由主仓库同口径 WebCrypto 生成：CK=1..32、convId=42、purpose=msg、nonce=0x10..0x1b
        val envelope =
            "enc1.ARAREhMUFRYXGBkaG1pcEv8g1DzgeRXau4B_XYIiHzlpSKtl-TWrDKIv6WZecZnBTPD-Q1kKVlFG"
        assertEquals("跨端 E2EE 测试 🔐 text", E2eeCrypto.decrypt(envelope, ck, 42, "msg"))
    }

    @Test
    fun encryptRoundTripAndAadBinding() = runBlocking {
        val enc = E2eeCrypto.encrypt("你好，安卓 E2EE", ck, 7, "msg")
        assertTrue(E2eeCodec.isEncrypted(enc))
        assertEquals("你好，安卓 E2EE", E2eeCrypto.decrypt(enc, ck, 7, "msg"))
        assertTrue(runCatching { E2eeCrypto.decrypt(enc, ck, 8, "msg") }.isFailure, "会话号不匹配应解密失败")
        assertTrue(runCatching { E2eeCrypto.decrypt(enc, ck, 7, "edit") }.isFailure, "用途不匹配应解密失败")
        assertTrue(runCatching { E2eeCrypto.decrypt(enc, ByteArray(32), 7, "msg") }.isFailure, "错误密钥应解密失败")
    }
}

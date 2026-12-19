package com.modernchat.mobile.data.crypto

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Android 平台的实际加解密实现（javax.crypto AES/GCM/NoPadding）。 */
actual object E2eeCrypto {
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private val random = SecureRandom()

    actual suspend fun encrypt(plain: String, key: ByteArray, convId: Long, purpose: String): String {
        require(key.size == 32) { "会话密钥必须 32 字节" }
        val nonce = ByteArray(12)
        random.nextBytes(nonce)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(E2eeCodec.aad(convId, purpose))
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return E2eeCodec.buildEnvelope(nonce, ct)
    }

    actual suspend fun decrypt(envelope: String, key: ByteArray, convId: Long, purpose: String): String {
        require(key.size == 32) { "会话密钥必须 32 字节" }
        val parsed = E2eeCodec.parseEnvelope(envelope)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, parsed.nonce))
        cipher.updateAAD(E2eeCodec.aad(convId, purpose))
        return String(cipher.doFinal(parsed.ciphertext), Charsets.UTF_8)
    }
}

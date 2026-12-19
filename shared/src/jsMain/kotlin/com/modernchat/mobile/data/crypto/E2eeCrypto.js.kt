package com.modernchat.mobile.data.crypto

import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * H5/JS 平台的实际加解密实现：调用浏览器 WebCrypto (crypto.subtle) 做 AES-256-GCM。
 * 信封格式与 AAD 由公共 E2eeCodec 处理，与 Android / Web / 桌面端完全同口径。
 */
private fun cryptoApi(): dynamic = js("globalThis.crypto")

private fun stringToUint8(value: String): dynamic = js("new TextEncoder().encode(value)")

private fun byteArrayToUint8(value: ByteArray): dynamic = js("new Uint8Array(value)")

private fun uint8ToByteArray(value: dynamic): ByteArray =
    js("new Int8Array(value.buffer.slice(value.byteOffset, value.byteOffset + value.byteLength))")
        .unsafeCast<ByteArray>()

private fun uint8DecodeUtf8(value: dynamic): String = js("new TextDecoder().decode(value)")

private fun gcmParams(iv: dynamic, aad: dynamic): dynamic =
    js("({ name: 'AES-GCM', iv: iv, additionalData: aad })")

private fun gcmAlgorithm(): dynamic = js("({ name: 'AES-GCM' })")

private suspend fun awaitPromise(promise: dynamic): dynamic = suspendCancellableCoroutine { cont ->
    promise.then(
        { value: dynamic -> cont.resume(value) },
        { error: dynamic ->
            val message = js("(error && error.message) ? error.message : String(error)") as String
            cont.resumeWithException(IllegalStateException(message.ifBlank { "WebCrypto 调用失败" }))
        },
    )
}

actual object E2eeCrypto {
    actual suspend fun encrypt(plain: String, key: ByteArray, convId: Long, purpose: String): String {
        require(key.size == 32) { "会话密钥必须 32 字节" }
        val api = cryptoApi()
        val subtle = api.subtle
        val cryptoKey = awaitPromise(
            subtle.importKey(
                "raw",
                byteArrayToUint8(key),
                gcmAlgorithm(),
                false,
                js("['encrypt']"),
            ),
        )
        val nonce = api.getRandomValues(js("new Uint8Array(12)"))
        val aad = byteArrayToUint8(E2eeCodec.aad(convId, purpose))
        val plainBytes = stringToUint8(plain)
        val ciphertext = awaitPromise(subtle.encrypt(gcmParams(nonce, aad), cryptoKey, plainBytes))
        return E2eeCodec.buildEnvelope(uint8ToByteArray(nonce), uint8ToByteArray(ciphertext))
    }

    actual suspend fun decrypt(envelope: String, key: ByteArray, convId: Long, purpose: String): String {
        require(key.size == 32) { "会话密钥必须 32 字节" }
        val parsed = E2eeCodec.parseEnvelope(envelope)
        val subtle = cryptoApi().subtle
        val cryptoKey = awaitPromise(
            subtle.importKey(
                "raw",
                byteArrayToUint8(key),
                gcmAlgorithm(),
                false,
                js("['decrypt']"),
            ),
        )
        val nonce = byteArrayToUint8(parsed.nonce)
        val aad = byteArrayToUint8(E2eeCodec.aad(convId, purpose))
        val ciphertext = byteArrayToUint8(parsed.ciphertext)
        val plain = awaitPromise(subtle.decrypt(gcmParams(nonce, aad), cryptoKey, ciphertext))
        return uint8DecodeUtf8(plain)
    }
}

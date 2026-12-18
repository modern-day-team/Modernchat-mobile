package com.modernchat.mobile.data.crypto

/**
 * H5/JS 目标的占位实现：移动端 main 当前未接入 h5App 宿主，E2EE 加解密仅 Android 落地。
 * 调用方（ChatRuntime）会捕获异常并降级为「无法解密的加密消息」占位，绝不把密文当明文展示或明文发送。
 */
actual object E2eeCrypto {
    actual suspend fun encrypt(plain: String, key: ByteArray, convId: Long, purpose: String): String {
        throw UnsupportedOperationException("H5 端暂不支持 E2EE 加解密")
    }

    actual suspend fun decrypt(envelope: String, key: ByteArray, convId: Long, purpose: String): String {
        throw UnsupportedOperationException("H5 端暂不支持 E2EE 加解密")
    }
}

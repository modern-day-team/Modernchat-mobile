package com.modernchat.mobile.util

/**
 * 轻量日志。
 *
 * 不用 Kuikly 的 KLog：KLog 走原生桥，在部分宿主/线程下会抛 AssertionError（JVM 渲染层未注册日志模块时），
 * 这里直接 println，Android 侧落到 logcat 的 System.out。
 */
object McLog {

    private const val PREFIX = "[ModernChat]"

    fun i(tag: String, message: String) {
        println("$PREFIX/$tag: $message")
    }

    fun e(tag: String, message: String) {
        println("$PREFIX/$tag E: $message")
    }
}
package com.modernchat.mobile.storage

/**
 * 轻量键值存储：Android 落 SharedPreferences，H5 先内存兜底。
 *
 * 不走 Kuikly 的 SharedPreferencesModule —— 该模块需要宿主额外注册原生实现，
 * 直接用平台 API 更可控。
 */
expect object Prefs {
    fun get(key: String): String
    fun set(key: String, value: String)
}
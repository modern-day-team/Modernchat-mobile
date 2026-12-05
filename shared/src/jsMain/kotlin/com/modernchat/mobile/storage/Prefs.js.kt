package com.modernchat.mobile.storage

actual object Prefs {

    // H5 侧先内存兜底，接入 h5App 宿主后再换成 localStorage
    private val memory = mutableMapOf<String, String>()

    actual fun get(key: String): String = memory[key] ?: ""

    actual fun set(key: String, value: String) {
        memory[key] = value
    }
}
package com.modernchat.mobile.storage

import kotlinx.browser.window

actual object Prefs {

    actual fun get(key: String): String {
        return runCatching { window.localStorage.getItem(key) ?: "" }.getOrDefault("")
    }

    actual fun set(key: String, value: String) {
        runCatching { window.localStorage.setItem(key, value) }
    }
}
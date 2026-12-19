package com.modernchat.mobile.platform

import kotlin.random.Random

actual fun nowMillis(): Long = kotlin.js.Date.now().toLong()

actual fun newClientMsgId(): String {
    val rnd = Random(nowMillis())
    return "m-${nowMillis()}-${rnd.nextInt(100000, 999999)}"
}

actual fun formatTimestamp(iso: String?): String {
    if (iso.isNullOrBlank() || iso.length < 16) return ""
    // ISO 形如 2026-12-06T08:30:00Z，直接取 UTC 的 HH:mm / MM-dd
    val time = iso.substring(11, 16)
    val day = iso.substring(5, 10)
    val todayPrefix = kotlin.js.Date().toISOString().substring(0, 10)
    return if (iso.startsWith(todayPrefix)) time else day
}

actual fun defaultBaseUrl(): String = "http://127.0.0.1:8080"

actual fun cameraScanSupported(): Boolean = false
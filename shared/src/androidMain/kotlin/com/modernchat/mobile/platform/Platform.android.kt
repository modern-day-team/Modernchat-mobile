package com.modernchat.mobile.platform

import com.modernchat.mobile.config.AppConfig
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

actual fun nowMillis(): Long = System.currentTimeMillis()

actual fun newClientMsgId(): String = UUID.randomUUID().toString()

actual fun formatTimestamp(iso: String?): String {
    if (iso.isNullOrBlank()) return ""
    return runCatching {
        val time = OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault())
        val today = ZonedDateTime.now()
        when {
            time.toLocalDate() == today.toLocalDate() ->
                "%02d:%02d".format(time.hour, time.minute)
            time.year == today.year ->
                "%02d-%02d".format(time.monthValue, time.dayOfMonth)
            else ->
                "%04d-%02d-%02d".format(time.year, time.monthValue, time.dayOfMonth)
        }
    }.getOrElse { "" }
}

actual fun defaultBaseUrl(): String = AppConfig.DEFAULT_BASE_URL

actual fun cameraScanSupported(): Boolean = true
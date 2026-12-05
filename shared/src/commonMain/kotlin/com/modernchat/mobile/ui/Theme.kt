package com.modernchat.mobile.ui

import com.tencent.kuikly.core.base.Color

object McColor {
    val primary = Color(0xFF3B7BF6)
    val primarySoft = Color(0xFFEAF1FE)
    val background = Color(0xFFF5F6F8)
    val card = Color(0xFFFFFFFF)
    val text = Color(0xFF1A1A1A)
    val textSub = Color(0xFF8A8A8E)
    val divider = Color(0xFFEDEDF0)
    val danger = Color(0xFFFF3B30)
    val online = Color(0xFF34C759)
}

/** 把 "#RRGGBB"/"#AARRGGBB" 解析成 Kuikly Color，失败回退主题色 */
fun colorFromHex(hex: String?, fallback: Color = McColor.primary): Color {
    if (hex.isNullOrBlank()) return fallback
    val clean = hex.removePrefix("#")
    val value = clean.toLongOrNull(16) ?: return fallback
    return when (clean.length) {
        8 -> Color(value)
        6 -> Color(0xFF000000L or value)
        else -> fallback
    }
}

/** 头像文案：中文取首字，英文取前两个字母大写 */
fun avatarText(name: String): String {
    if (name.isBlank()) return "?"
    return if (name.first().code > 127) name.take(1) else name.take(2).uppercase()
}
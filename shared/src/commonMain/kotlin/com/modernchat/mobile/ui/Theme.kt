package com.modernchat.mobile.ui

import com.tencent.kuikly.core.base.BoxShadow
import com.tencent.kuikly.core.base.Color
import com.tencent.kuikly.core.base.ColorStop
import com.tencent.kuikly.core.base.Direction

/** 品牌主渐变（自上而下），按钮 / 气泡 / Logo 共用 */
val primaryGradient = arrayOf(
    ColorStop(McColor.primary, 0f),
    ColorStop(McColor.primaryDark, 1f),
)

/**
 * 全局设计令牌：配色 / 阴影统一放这里，页面与组件只引用语义色。
 * 色值对齐项目跨端统一色板（docs/frontend/UI设计方案.md §3.0）：
 * 品牌主色 #0052D9、页面底色 #F7F8FA、主文字 #141821、危险 #D64949、成功 #2BA471。
 */
object McColor {
    // ---- 品牌色 ----
    val primary = Color(0xFF0052D9)
    val primaryDark = Color(0xFF0040BF)
    val primaryDeep = Color(0xFF0033A8)
    val primarySoft = Color(0xFFE8F0FE)

    // ---- 中性色 ----
    val background = Color(0xFFF7F8FA)
    val card = Color(0xFFFFFFFF)
    val text = Color(0xFF141821)
    val textSub = Color(0xFF5C5F66)
    val textHint = Color(0xFF96989C)
    val textField = Color(0xFFF2F3F5)
    val divider = Color(0xFFE4E6E9)

    // ---- 语义色 ----
    val danger = Color(0xFFD64949)
    val dangerSoft = Color(0xFFF4E7E8)
    val online = Color(0xFF2BA471)
    val warning = Color(0xFFFF9500)

    // ---- 常用阴影（对齐三级 elevation，elev-1 卡片 / elev-2 按钮与浮层）----
    val shadowTopBar = BoxShadow(0f, 1f, 2f, Color(0x0D0F172A))
    val shadowCard = BoxShadow(0f, 2f, 6f, Color(0x0F0F172A))
    val shadowButton = BoxShadow(0f, 4f, 10f, Color(0x330052D9))
    val shadowBubble = BoxShadow(0f, 2f, 6f, Color(0x1A0052D9))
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

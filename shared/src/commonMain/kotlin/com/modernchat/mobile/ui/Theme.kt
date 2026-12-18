package com.modernchat.mobile.ui

import com.tencent.kuikly.core.base.BoxShadow
import com.tencent.kuikly.core.base.Color
import com.tencent.kuikly.core.base.ColorStop
import com.tencent.kuikly.core.base.Direction

/**
 * 品牌主渐变（自上而下），按钮 / 气泡 / Logo 共用。
 * 顶层 var：Widgets.kt 的 *primaryGradient 在 attr 求值时读取最新值，
 * applyDark 切换主题后重建，不会固化旧色。
 */
var primaryGradient = arrayOf(
    ColorStop(McColor.primary, 0f),
    ColorStop(McColor.primaryDark, 1f),
)

/**
 * 全局设计令牌：配色 / 阴影统一放这里，页面与组件只引用语义色。
 * 色值对齐项目跨端统一色板（docs/frontend/UI设计方案.md §3.0）：
 * 品牌主色 #0052D9、页面底色 #F7F8FA、主文字 #141821、危险 #D64949、成功 #2BA471。
 *
 * 深色模式：页面在 created() 时调 McColor.applyDark(Prefs.get(PREF_DARK_MODE) == "1")，
 * 色板在 body/attr 构建前生效；页面内切换开关时也会即时重放令牌。
 */
object McColor {

    private data class Tokens(
        val primary: Color,
        val primaryDark: Color,
        val primaryDeep: Color,
        val primarySoft: Color,
        val background: Color,
        val card: Color,
        val text: Color,
        val textSub: Color,
        val textHint: Color,
        val textField: Color,
        val divider: Color,
        val danger: Color,
        val dangerSoft: Color,
        val warning: Color,
        val shadowTopBar: BoxShadow,
        val shadowCard: BoxShadow,
        val shadowButton: BoxShadow,
        val shadowBubble: BoxShadow,
    )

    private val light = Tokens(
        primary = Color(0xFF0052D9),
        primaryDark = Color(0xFF0040BF),
        primaryDeep = Color(0xFF0033A8),
        primarySoft = Color(0xFFE8F0FE),
        background = Color(0xFFF7F8FA),
        card = Color(0xFFFFFFFF),
        text = Color(0xFF141821),
        textSub = Color(0xFF5C5F66),
        textHint = Color(0xFF96989C),
        textField = Color(0xFFF2F3F5),
        divider = Color(0xFFE4E6E9),
        danger = Color(0xFFD64949),
        dangerSoft = Color(0xFFF4E7E8),
        warning = Color(0xFFFF9500),
        shadowTopBar = BoxShadow(0f, 1f, 2f, Color(0x0D0F172A)),
        shadowCard = BoxShadow(0f, 2f, 6f, Color(0x0F0F172A)),
        shadowButton = BoxShadow(0f, 4f, 10f, Color(0x330052D9)),
        shadowBubble = BoxShadow(0f, 2f, 6f, Color(0x1A0052D9)),
    )

    private val dark = Tokens(
        // 暗色下品牌色更亮（微信蓝紫）
        primary = Color(0xFF3B7BF6),
        primaryDark = Color(0xFF2F66CF),
        primaryDeep = Color(0xFF274F9E),
        primarySoft = Color(0xFF1E2A45),
        background = Color(0xFF121212),
        card = Color(0xFF1E1E1E),
        text = Color(0xFFE6E6E6),
        textSub = Color(0xFFA0A0A0),
        textHint = Color(0xFF707070),
        textField = Color(0xFF2A2A2A),
        divider = Color(0xFF333333),
        danger = Color(0xFFD64949),
        dangerSoft = Color(0xFF3A2226),
        warning = Color(0xFFFF9500),
        shadowTopBar = BoxShadow(0f, 1f, 2f, Color(0x33000000)),
        shadowCard = BoxShadow(0f, 2f, 6f, Color(0x40000000)),
        shadowButton = BoxShadow(0f, 4f, 10f, Color(0x66000000)),
        shadowBubble = BoxShadow(0f, 2f, 6f, Color(0x33000000)),
    )

    // ---- 品牌色 ----
    var primary = light.primary
    var primaryDark = light.primaryDark
    var primaryDeep = light.primaryDeep
    var primarySoft = light.primarySoft

    // ---- 中性色 ----
    var background = light.background
    var card = light.card
    var text = light.text
    var textSub = light.textSub
    var textHint = light.textHint
    var textField = light.textField
    var divider = light.divider

    // ---- 语义色 ----
    var danger = light.danger
    var dangerSoft = light.dangerSoft
    val online = Color(0xFF2BA471)
    var warning = light.warning

    // ---- 常用阴影（对齐三级 elevation，elev-1 卡片 / elev-2 按钮与浮层）；暗色转黑调加深 ----
    var shadowTopBar = light.shadowTopBar
    var shadowCard = light.shadowCard
    var shadowButton = light.shadowButton
    var shadowBubble = light.shadowBubble

    /** 切换浅色 / 深色令牌；页面在 created() 时调用一次（body 构建前生效） */
    fun applyDark(isDark: Boolean) {
        val t = if (isDark) dark else light
        primary = t.primary
        primaryDark = t.primaryDark
        primaryDeep = t.primaryDeep
        primarySoft = t.primarySoft
        background = t.background
        card = t.card
        text = t.text
        textSub = t.textSub
        textHint = t.textHint
        textField = t.textField
        divider = t.divider
        danger = t.danger
        dangerSoft = t.dangerSoft
        warning = t.warning
        shadowTopBar = t.shadowTopBar
        shadowCard = t.shadowCard
        shadowButton = t.shadowButton
        shadowBubble = t.shadowBubble
        // 顶层 var：attr 求值时读到最新渐变
        primaryGradient = arrayOf(
            ColorStop(primary, 0f),
            ColorStop(primaryDark, 1f),
        )
    }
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

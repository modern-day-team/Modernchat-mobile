package com.modernchat.mobile.ui

/** 宽屏断点：达到该宽度时切换桌面端布局（侧边导航 / 双栏登录 / 消息列限宽） */
const val WIDE_BREAKPOINT = 720f

/** 桌面端内容区推荐最大宽度 */
const val WIDE_CONTENT_MAX_WIDTH = 760f

fun isWide(width: Float): Boolean = width >= WIDE_BREAKPOINT

/** 居中内容区左右内边距（桌面端避免列表横跨整个宽屏） */
fun widePadding(width: Float): Float {
    if (!isWide(width)) return 12f
    return maxOf(12f, (width - WIDE_CONTENT_MAX_WIDTH - 88f) / 2f)
}

/** 无侧边栏页面的居中内容左右内边距（聊天页消息列 / 输入栏） */
fun centeredPadding(width: Float): Float {
    if (!isWide(width)) return 12f
    return maxOf(12f, (width - WIDE_CONTENT_MAX_WIDTH) / 2f)
}

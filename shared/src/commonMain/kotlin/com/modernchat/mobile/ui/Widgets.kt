package com.modernchat.mobile.ui

import com.tencent.kuikly.core.base.Color
import com.tencent.kuikly.core.base.Direction
import com.tencent.kuikly.core.base.ViewContainer
import com.modernchat.mobile.util.McLog
import com.tencent.kuikly.core.views.Text
import com.tencent.kuikly.core.views.View

/** 圆形头像（首字母 + 背景色） */
fun ViewContainer<*, *>.mcAvatar(color: Color, name: String, size: Float) {
    View {
        attr {
            width(size)
            height(size)
            borderRadius(size / 2f)
            backgroundColor(color)
            allCenter()
        }
        Text {
            attr {
                text(avatarText(name))
                fontSize(size / 2.7f)
                fontWeightMedium()
                color(Color.WHITE)
            }
        }
    }
}

/** 主按钮：品牌渐变 + 投影，disabled 时置灰 */
fun ViewContainer<*, *>.mcPrimaryButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    View {
        attr {
            height(48f)
            // 圆角对齐令牌 md=10（按钮）
            borderRadius(10f)
            if (enabled) {
                backgroundLinearGradient(Direction.TO_BOTTOM, *primaryGradient)
                boxShadow(McColor.shadowButton)
            } else {
                backgroundColor(McColor.divider)
            }
            allCenter()
        }
        Text {
            attr {
                text(text)
                fontSize(15f)
                fontWeightMedium()
                letterSpacing(0.5f)
                color(if (enabled) Color.WHITE else McColor.textSub)
            }
        }
        event {
            click {
                McLog.i("MC", "primary button click: $text enabled=$enabled")
                if (enabled) onClick()
            }
        }
    }
}

/** 顶部导航条；showBack 为 true 时左侧显示返回箭头；支持副标题与两个右侧操作按钮 */
fun ViewContainer<*, *>.mcTopBar(
    title: String,
    subtitle: (() -> String)? = null,
    showBack: Boolean = false,
    onBack: () -> Unit = {},
    rightText: String = "",
    onRight: (() -> Unit)? = null,
    rightText2: String = "",
    onRight2: (() -> Unit)? = null,
) {
    View {
        attr {
            height(56f)
            backgroundColor(McColor.card)
            flexDirectionRow()
            alignItemsCenter()
            paddingLeft(8f)
            paddingRight(16f)
            boxShadow(McColor.shadowTopBar)
        }
        if (showBack) {
            Text {
                attr {
                    text("←")
                    fontSize(22f)
                    fontWeightMedium()
                    color(McColor.text)
                    marginLeft(4f)
                    marginRight(6f)
                }
                event {
                    click { onBack() }
                }
            }
        }
        View {
            attr {
                flex(1f)
                flexDirectionRow()
                alignItemsCenter()
            }
            Text {
                attr {
                    text(title)
                    fontSize(17f)
                    fontWeightMedium()
                    color(McColor.text)
                }
            }
            if (subtitle != null) {
                Text {
                    attr {
                        val status = subtitle()
                        text(status)
                        fontSize(12f)
                        color(if (status == "在线") McColor.online else McColor.textHint)
                        marginLeft(8f)
                        visibility(status.isNotEmpty())
                    }
                }
            }
        }
        if (onRight2 != null) {
            Text {
                attr {
                    text(rightText2)
                    fontSize(14f)
                    color(McColor.textSub)
                    marginLeft(16f)
                }
                event {
                    click { onRight2() }
                }
            }
        }
        if (onRight != null) {
            Text {
                attr {
                    text(rightText)
                    fontSize(14f)
                    color(McColor.primary)
                    marginLeft(if (onRight2 != null) 20f else 0f)
                }
                event {
                    click { onRight() }
                }
            }
        }
    }
}

/** 未读数胶囊徽章（单/多位数自适应宽度，99+ 截断） */
fun ViewContainer<*, *>.mcBadge(count: Int, marginTop: Float = 6f) {
    View {
        attr {
            height(18f)
            minWidth(18f)
            borderRadius(9f)
            backgroundColor(McColor.danger)
            paddingLeft(5f)
            paddingRight(5f)
            allCenter()
            marginTop(marginTop)
        }
        Text {
            attr {
                text(if (count > 99) "99+" else "$count")
                fontSize(10f)
                color(Color.WHITE)
            }
        }
    }
}

/** 提示 / 空态 */
fun ViewContainer<*, *>.mcHint(text: String, color: Color = McColor.textSub) {
    View {
        attr {
            height(40f)
            allCenter()
        }
        Text {
            attr {
                text(text)
                fontSize(13f)
                color(color)
            }
        }
    }
}

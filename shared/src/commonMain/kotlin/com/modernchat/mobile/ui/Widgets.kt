package com.modernchat.mobile.ui

import com.tencent.kuikly.core.base.Color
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
                fontSize(size / 2.8f)
                color(Color.WHITE)
            }
        }
    }
}

/** 主按钮 */
fun ViewContainer<*, *>.mcPrimaryButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    View {
        attr {
            height(44f)
            borderRadius(10f)
            backgroundColor(if (enabled) McColor.primary else McColor.divider)
            allCenter()
        }
        Text {
            attr {
                text(text)
                fontSize(15f)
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

/** 顶部导航条；backText 非空时显示返回 */
fun ViewContainer<*, *>.mcTopBar(
    title: String,
    backText: String = "",
    onBack: () -> Unit = {},
    rightText: String = "",
    onRight: (() -> Unit)? = null,
) {
    View {
        attr {
            height(52f)
            backgroundColor(McColor.card)
            flexDirectionRow()
            alignItemsCenter()
            padding(12f)
        }
        if (backText.isNotEmpty()) {
            Text {
                attr {
                    text(backText)
                    fontSize(15f)
                    color(McColor.primary)
                    marginRight(8f)
                }
                event {
                    click { onBack() }
                }
            }
        }
        Text {
            attr {
                text(title)
                fontSize(17f)
                color(McColor.text)
                flex(1f)
            }
        }
        if (onRight != null) {
            Text {
                attr {
                    text(rightText)
                    fontSize(14f)
                    color(McColor.primary)
                }
                event {
                    click { onRight() }
                }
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
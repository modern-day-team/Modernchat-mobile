package com.modernchat.mobile.pages

import com.tencent.kuikly.core.annotations.Page
import com.tencent.kuikly.core.base.Color
import com.tencent.kuikly.core.base.ViewBuilder
import com.tencent.kuikly.core.pager.Pager
import com.tencent.kuikly.core.views.Text

/**
 * 最小示例页，用于验证 @Page 注册与路由跳转链路是否打通。
 */
@Page("HelloWorld")
internal class HelloWorldPage : Pager() {

    override fun body(): ViewBuilder {
        return {
            attr {
                backgroundColor(Color.WHITE)
                allCenter()
            }

            Text {
                attr {
                    text("Hello Kuikly")
                    fontSize(16f)
                    color(Color(0xFF1A1A1A))
                }
            }
        }
    }
}
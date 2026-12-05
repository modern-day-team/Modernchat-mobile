package com.modernchat.mobile.pages

import com.tencent.kuikly.core.annotations.Page
import com.tencent.kuikly.core.base.Color
import com.tencent.kuikly.core.base.ViewBuilder
import com.tencent.kuikly.core.module.RouterModule
import com.tencent.kuikly.core.nvi.serialization.json.JSONObject
import com.tencent.kuikly.core.pager.Pager
import com.tencent.kuikly.core.views.Text
import com.tencent.kuikly.core.views.View

/**
 * 默认入口页：宿主未指定 pageName 时 Kuikly 会加载 "router"。
 */
@Page("router")
internal class RouterPage : Pager() {

    override fun body(): ViewBuilder {
        val ctx = this
        return {
            attr {
                backgroundColor(Color(0xFFF5F6F8))
                allCenter()
            }

            View {
                attr {
                    backgroundColor(Color.WHITE)
                    borderRadius(16f)
                    padding(24f)
                    width(280f)
                    alignItemsCenter()
                }

                Text {
                    attr {
                        text("ModernChat")
                        fontSize(22f)
                        color(Color(0xFF1A1A1A))
                    }
                }

                Text {
                    attr {
                        text("Kuikly 跨端工程已初始化")
                        fontSize(13f)
                        color(Color(0xFF8A8A8E))
                        marginTop(8f)
                    }
                }

                Text {
                    attr {
                        text("进入 HelloWorld 示例页")
                        fontSize(13f)
                        color(Color(0xFF3B7BF6))
                        marginTop(20f)
                    }
                    event {
                        click {
                            ctx.openHelloWorld()
                        }
                    }
                }
            }
        }
    }

    private fun openHelloWorld() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("HelloWorld", JSONObject())
    }
}
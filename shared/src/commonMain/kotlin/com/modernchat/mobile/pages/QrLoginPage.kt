package com.modernchat.mobile.pages

import com.modernchat.mobile.data.net.ApiException
import com.modernchat.mobile.platform.ScanModule
import com.modernchat.mobile.platform.cameraScanSupported
import com.modernchat.mobile.runtime.ChatRuntime
import com.modernchat.mobile.ui.McColor
import com.modernchat.mobile.ui.mcPrimaryButton
import com.modernchat.mobile.util.McLog
import com.modernchat.mobile.util.runOnKuikly
import com.tencent.kuikly.core.annotations.Page
import com.tencent.kuikly.core.base.ViewBuilder
import com.tencent.kuikly.core.base.ViewContainer
import com.tencent.kuikly.core.module.RouterModule
import com.tencent.kuikly.core.pager.Pager
import com.tencent.kuikly.core.reactive.handler.observable
import com.tencent.kuikly.core.views.Input
import com.tencent.kuikly.core.views.Text
import com.tencent.kuikly.core.views.View

/**
 * 扫码登录确认端（手机端，已登录用户使用）。
 *
 * 桌面端登录页展示二维码，载荷为 `https://<站点>/app/qr/<token>`；
 * 把二维码链接或票据粘贴到下方并点「确认登录」→ `POST /api/auth/qr/confirm`（需手机端 JWT）。
 * 按核心《客户端接入指南》：手机端只调用 confirm，不轮询 `qr/status`（桌面端自行轮询，
 * 且 status 有发起方 bind 校验，手机端无该绑定串会被判过期）。
 *
 * Kuikly 约束：body() 只执行一次，动态内容全部写在 attr 块里由 observable 驱动。
 */
@Page("QrLogin")
internal class QrLoginPage : Pager() {

    internal var tokenInput by observable("")
    internal var busy by observable(false)
    internal var done by observable(false)
    internal var error by observable("")
    internal var notice by observable("")

    override fun body(): ViewBuilder {
        val ctx = this
        return {
            attr {
                backgroundColor(McColor.background)
                flexDirectionColumn()
            }

            View {
                attr {
                    padding(20f)
                    flexDirectionColumn()
                }
                Text {
                    attr {
                        text("扫码确认登录")
                        fontSize(22f)
                        fontWeightBold()
                        color(McColor.text)
                        marginTop(24f)
                        marginBottom(8f)
                    }
                }
                Text {
                    attr {
                        text("请将桌面端登录二维码的链接（https://…/app/qr/<票据>）或票据粘贴到下方并确认。确认后桌面端即可登录，本机保持已登录状态。")
                        fontSize(13f)
                        color(McColor.textSub)
                        marginBottom(16f)
                    }
                }
                if (cameraScanSupported()) {
                    View {
                        attr { marginBottom(12f) }
                        mcPrimaryButton(
                            text = "相机扫描二维码",
                            enabled = !ctx.busy && !ctx.done,
                            onClick = { ctx.scanQr() },
                        )
                    }
                }
                Input {
                    attr {
                        height(46f)
                        fontSize(15f)
                        color(McColor.text)
                        placeholderColor(McColor.textHint)
                        backgroundColor(McColor.textField)
                        borderRadius(10f)
                        marginBottom(12f)
                        placeholder("二维码链接或票据")
                    }
                    event {
                        textDidChange { ctx.tokenInput = it.text }
                    }
                }
                Text {
                    attr {
                        text(ctx.error.ifEmpty { " " })
                        fontSize(13f)
                        color(McColor.danger)
                        opacity(if (ctx.error.isEmpty()) 0f else 1f)
                        marginBottom(8f)
                    }
                }
                mcPrimaryButton(
                    text = when {
                        ctx.done -> "已确认"
                        ctx.busy -> "确认中…"
                        else -> "确认登录"
                    },
                    enabled = !ctx.busy && !ctx.done,
                    onClick = { ctx.doConfirm() },
                )
                Text {
                    attr {
                        text(ctx.notice.ifEmpty { " " })
                        fontSize(13f)
                        color(McColor.primary)
                        marginTop(12f)
                        opacity(if (ctx.notice.isEmpty()) 0f else 1f)
                    }
                }
                Text {
                    attr {
                        text("返回")
                        fontSize(14f)
                        color(McColor.primary)
                        marginTop(20f)
                    }
                    event {
                        click { ctx.close() }
                    }
                }
            }
        }
    }

    override fun createExternalModules(): Map<String, com.tencent.kuikly.core.module.Module> {
        registerModule(
            ScanModule.MODULE_NAME,
            object : com.tencent.kuikly.core.pager.IModuleCreator {
                override fun createModule(): com.tencent.kuikly.core.module.Module = ScanModule()
            },
        )
        return super.createExternalModules() ?: mutableMapOf()
    }

    /** 调用原生相机扫码页识别二维码，自动填入令牌输入框（用户仍需点「确认登录」）。 */
    internal fun scanQr() {
        if (!cameraScanSupported() || busy || done) return
        error = ""
        notice = ""
        runCatching {
            acquireModule<ScanModule>(ScanModule.MODULE_NAME).scanQr { raw ->
                runOnKuikly {
                    if (raw.isNullOrBlank()) {
                        error = "未扫描到二维码或已取消"
                    } else {
                        tokenInput = raw
                        error = ""
                        notice = "已识别二维码，请点击「确认登录」"
                    }
                }
            }
        }.onFailure { error = "当前端不支持相机扫描，请粘贴二维码链接" }
    }

    internal fun doConfirm() {
        if (busy || done) return
        val token = parseQrTokenInput(tokenInput)
        if (token.isEmpty()) {
            error = "请输入二维码链接或票据"
            return
        }
        busy = true
        error = ""
        notice = ""
        ChatRuntime.io {
            try {
                ChatRuntime.qrConfirm(token)
                runOnKuikly {
                    busy = false
                    done = true
                    notice = "已确认登录，请回到桌面端查看"
                }
            } catch (e: ApiException) {
                McLog.e("MC", "qr confirm error ${e.status} ${e.message}")
                runOnKuikly {
                    busy = false
                    error = e.message
                }
            } catch (e: Throwable) {
                McLog.e("MC", "qr confirm failed: ${e::class.simpleName} ${e.message}")
                runOnKuikly {
                    busy = false
                    error = e.message ?: "确认失败，请重试"
                }
            }
        }
    }

    internal fun close() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).closePage()
    }
}

/**
 * 解析用户粘贴的二维码链接或纯票据：
 * 链接形如 `https://site/app/qr/<token>`，取 `/app/qr/` 最后一段并去掉 query/hash/尾斜杠；
 * 直接粘贴票据时原样返回。空串返回空串（由页面提示输入）。
 */
internal fun parseQrTokenInput(raw: String): String {
    val text = raw.trim()
    if (text.isEmpty()) return ""
    val withoutQuery = text.substringBefore('?').substringBefore('#')
    val marker = "/app/qr/"
    val idx = withoutQuery.lastIndexOf(marker)
    val token = if (idx >= 0) withoutQuery.substring(idx + marker.length) else withoutQuery
    return token.trim().trim('/')
}

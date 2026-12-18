package com.modernchat.mobile.pages

import com.modernchat.mobile.data.model.QrStatusResponse
import com.modernchat.mobile.config.AppConfig
import com.modernchat.mobile.data.net.ApiException
import com.modernchat.mobile.runtime.ChatRuntime
import com.modernchat.mobile.ui.McColor
import com.modernchat.mobile.ui.mcPrimaryButton
import com.modernchat.mobile.util.McLog
import com.modernchat.mobile.util.runOnKuikly
import com.modernchat.mobile.storage.Prefs
import com.tencent.kuikly.core.annotations.Page
import com.tencent.kuikly.core.base.ViewBuilder
import com.tencent.kuikly.core.base.ViewContainer
import com.tencent.kuikly.core.module.RouterModule
import com.tencent.kuikly.core.pager.Pager
import com.tencent.kuikly.core.reactive.handler.observable
import com.tencent.kuikly.core.timer.setTimeout
import com.tencent.kuikly.core.views.Input
import com.tencent.kuikly.core.views.Text
import com.tencent.kuikly.core.views.View

/** 与桌面端一致的轮询间隔（规格 §3.2：桌面 2.5s 轮询；setTimeout 的 timeout 为 Int） */
private const val QR_POLL_INTERVAL_MS = 2500

/**
 * 扫码登录确认端（手机端）。
 *
 * 桌面端 ModernChat 客户端在登录页展示 /app/qr/<token>；把其中的 token 粘贴到本页输入框，
 * 已登录的手机端点「确认登录」→ POST /api/auth/qr/confirm（需手机端 JWT），桌面端即可完成登录。
 * 手机端不需要调 qr/start（那是桌面端生成票据用的）。
 *
 * Kuikly 约束：body() 只在页面创建时执行一次，动态内容全部写在 attr 块里由 observable 驱动；
 * 网络回调一律 runOnKuikly 切回业务线程再改状态；轮询用 setTimeout 循环，pageWillDestroy 置标志停止。
 */
@Page("QrLogin")
internal class QrLoginPage : Pager() {

    internal var qrToken by observable("")
    /** 状态行：等待桌面端确认 / 桌面端已确认 */
    internal var hint by observable("")
    /** 成功提示：桌面端登录已确认 */
    internal var notice by observable("")
    /** 失败 / 过期提示 */
    internal var error by observable("")
    internal var busy by observable(false)

    /** 轮询开关：页面销毁或流程结束时置 false，setTimeout 回调据此退出循环 */
    private var polling = false

    override fun created() {
        super.created()
        ChatRuntime.restoreFromPrefs()
        // 深色模式跟随
        McColor.applyDark(Prefs.get(AppConfig.PREF_DARK_MODE) == "1")
    }

    /** 正在跟踪的 token（轮询循环用） */
    private var trackingToken: String? = null

    companion object {
        /**
         * confirm 成功后置位：QrLogin 关闭后 LoginPage 回到前台，据此再关自己一跳，
         * 让已登录用户真正回到主界面（Home）。
         */
        var returnToMainAfterConfirm = false
    }

    override fun pageWillDestroy() {
        super.pageWillDestroy()
        // 停止 2.5s 轮询：之后到点的 setTimeout 回调看到 polling=false 直接退出
        polling = false
    }

    override fun body(): ViewBuilder {
        val ctx = this
        return {
            attr {
                backgroundColor(McColor.background)
                flexDirectionColumn()
            }

            // 顶栏（返回）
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
                        click { ctx.closePage() }
                    }
                }
                Text {
                    attr {
                        text("扫码登录")
                        fontSize(17f)
                        fontWeightMedium()
                        color(McColor.text)
                        flex(1f)
                    }
                }
            }

            // 主体
            View {
                attr {
                    flex(1f)
                    justifyContentCenter()
                    padding(24f)
                    flexDirectionColumn()
                }

                Text {
                    attr {
                        text("请先在手机端登录，再扫描电脑端 ModernChat 客户端的二维码")
                        fontSize(14f)
                        color(McColor.textSub)
                        marginBottom(6f)
                    }
                }
                Text {
                    attr {
                        text("电脑端登录页形如 /app/qr/<token>，请复制其中的 token 粘贴到下方输入框")
                        fontSize(12f)
                        color(McColor.textHint)
                        marginBottom(24f)
                    }
                }

                View {
                    attr {
                        backgroundColor(McColor.card)
                        borderRadius(20f)
                        boxShadow(McColor.shadowCard)
                        padding(24f)
                        flexDirectionColumn()
                    }
                    Text {
                        attr {
                            text("确认电脑端登录")
                            fontSize(18f)
                            fontWeightBold()
                            color(McColor.text)
                        }
                    }
                    Text {
                        attr {
                            text("输入二维码 token 后点击「确认登录」，桌面端即可用你的手机端账号登录")
                            fontSize(12f)
                            color(McColor.textSub)
                            marginTop(4f)
                            marginBottom(20f)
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
                            placeholder("粘贴二维码 token")
                        }
                        event {
                            textDidChange { ctx.qrToken = it.text }
                        }
                    }

                    // 未登录提示：未登录且已输入 token 时显示（opacity 显隐，不占额外布局）
                    Text {
                        attr {
                            text(if (ctx.needsLoginHint()) "请先登录手机端" else " ")
                            fontSize(13f)
                            color(McColor.warning)
                            marginBottom(8f)
                            opacity(if (ctx.needsLoginHint()) 1f else 0f)
                        }
                    }

                    // 状态行：等待桌面端确认 / 桌面端已确认 / 二维码已过期
                    Text {
                        attr {
                            text(
                                when {
                                    ctx.error.isNotEmpty() -> ctx.error
                                    ctx.notice.isNotEmpty() -> ctx.notice
                                    ctx.hint.isNotEmpty() -> ctx.hint
                                    else -> " "
                                },
                            )
                            fontSize(13f)
                            color(
                                when {
                                    ctx.error.isNotEmpty() -> McColor.danger
                                    ctx.notice.isNotEmpty() -> McColor.online
                                    else -> McColor.textSub
                                },
                            )
                            marginBottom(12f)
                            opacity(
                                if (ctx.error.isEmpty() && ctx.notice.isEmpty() && ctx.hint.isEmpty()) 0f else 1f,
                            )
                        }
                    }

                    mcPrimaryButton(
                        text = if (ctx.busy) "确认中…" else "确认登录",
                        enabled = ctx.canConfirm(),
                        onClick = { ctx.onConfirm() },
                    )
                }
            }
        }
    }

    /** 未登录且已输入 token：提示先登录手机端 */
    private fun needsLoginHint(): Boolean = !ChatRuntime.loggedIn && qrToken.isNotBlank()

    /** 已登录 + token 非空 + 不在操作中，才可确认 */
    private fun canConfirm(): Boolean = ChatRuntime.loggedIn && qrToken.isNotBlank() && !busy

    internal fun onConfirm() {
        val token = qrToken.trim()
        if (token.isEmpty()) {
            error = "请输入二维码 token"
            return
        }
        if (!ChatRuntime.loggedIn) {
            error = "请先登录手机端"
            return
        }
        if (busy) return
        busy = true
        error = ""
        notice = ""
        hint = ""
        // 先查一次状态（免鉴权）：过期直接提示；已确认则无需再确认；pending 才走确认 + 轮询
        ChatRuntime.io {
            try {
                val status = ChatRuntime.pollQrStatus(token)
                runOnKuikly { handleStatus(token, status) }
            } catch (e: ApiException) {
                McLog.e("MC", "qr status api error " + e.status + " " + e.message)
                runOnKuikly { busy = false; error = e.message ?: "状态查询失败" }
            } catch (e: Throwable) {
                McLog.e("MC", "qr status failed: " + e::class.simpleName + " " + e.message)
                runOnKuikly { busy = false; error = "无法连接服务器：" + (e.message ?: "") }
            }
        }
    }

    private fun handleStatus(token: String, status: QrStatusResponse) {
        when (status.status) {
            "expired" -> {
                busy = false
                error = "二维码已过期"
                stopPolling()
            }
            "confirmed" -> {
                busy = false
                notice = "桌面端已确认"
                stopPolling()
            }
            else -> {
                // pending：提示「等待桌面端确认」并启动 2.5s 轮询；已登录则同时发起确认
                hint = "等待桌面端确认"
                startPolling(token)
                doConfirm(token)
            }
        }
    }

    private fun doConfirm(token: String) {
        ChatRuntime.io {
            try {
                ChatRuntime.confirmQr(token)
                runOnKuikly {
                    busy = false
                    stopPolling()
                    notice = "桌面端登录已确认"
                    // 桌面端已拿到登录；手机端提示成功并返回主界面
                    returnToMainAfterConfirm = true
                    setTimeout(pagerId, 1200) { closePage() }
                }
            } catch (e: ApiException) {
                McLog.e("MC", "qr confirm api error " + e.status + " " + e.message)
                runOnKuikly { busy = false; stopPolling(); error = e.message ?: "确认失败" }
            } catch (e: Throwable) {
                McLog.e("MC", "qr confirm failed: " + e::class.simpleName + " " + e.message)
                runOnKuikly { busy = false; stopPolling(); error = "确认失败：" + (e.message ?: "") }
            }
        }
    }

    // ---- 2.5s 轮询 ----

    private fun startPolling(token: String) {
        trackingToken = token
        polling = true
        pollOnce()
    }

    private fun pollOnce() {
        if (!polling) return
        val token = trackingToken ?: return
        ChatRuntime.io {
            try {
                val status = ChatRuntime.pollQrStatus(token)
                runOnKuikly { if (polling) applyStatus(status) }
            } catch (e: Throwable) {
                // 网络抖动不打断轮询
                McLog.e("MC", "qr poll failed: " + e.message)
            }
        }
    }

    private fun applyStatus(status: QrStatusResponse) {
        when (status.status) {
            "confirmed" -> {
                hint = ""
                notice = "桌面端已确认"
                stopPolling()
            }
            "expired" -> {
                hint = ""
                error = "二维码已过期"
                stopPolling()
            }
            else -> {
                hint = "等待桌面端确认"
                setTimeout(pagerId, QR_POLL_INTERVAL_MS.toInt()) { pollOnce() }
            }
        }
    }

    private fun stopPolling() {
        polling = false
    }

    private fun closePage() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).closePage()
    }
}

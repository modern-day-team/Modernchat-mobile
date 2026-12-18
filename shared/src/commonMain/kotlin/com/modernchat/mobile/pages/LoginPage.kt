package com.modernchat.mobile.pages

import com.modernchat.mobile.config.AppConfig
import com.modernchat.mobile.data.model.LoginOutcome
import com.modernchat.mobile.data.model.UserDto
import com.modernchat.mobile.data.net.ApiClient
import com.modernchat.mobile.data.net.ApiException
import com.modernchat.mobile.platform.defaultBaseUrl
import com.modernchat.mobile.util.runOnKuikly
import com.modernchat.mobile.runtime.ChatRuntime
import com.modernchat.mobile.storage.Prefs
import com.modernchat.mobile.ui.McColor
import com.modernchat.mobile.ui.mcPrimaryButton
import com.modernchat.mobile.ui.primaryGradient
import com.tencent.kuikly.core.annotations.Page
import com.tencent.kuikly.core.base.Color
import com.tencent.kuikly.core.base.Direction
import com.tencent.kuikly.core.base.ViewBuilder
import com.tencent.kuikly.core.base.ViewContainer
import com.tencent.kuikly.core.base.event.layoutFrameDidChange
import com.tencent.kuikly.core.layout.FlexDirection
import com.modernchat.mobile.util.McLog
import com.tencent.kuikly.core.module.RouterModule
import com.tencent.kuikly.core.nvi.serialization.json.JSONObject
import com.tencent.kuikly.core.pager.Pager
import com.tencent.kuikly.core.reactive.handler.observable
import com.tencent.kuikly.core.timer.setTimeout
import com.tencent.kuikly.core.views.Input
import com.tencent.kuikly.core.views.Text
import com.tencent.kuikly.core.views.View

/**
 * 登录页：用户名密码 + 登录期两步验证（TOTP / 邮箱验证码 / 恢复码）+ 注册入口；
 * 宽屏左右分栏、窄屏单列。账号开启 2FA 时主仓库只返回 {twofa:true, ticket, method}，
 * 需第二步校验换 token；版本协商提示不阻断登录。
 *
 * 注意：Kuikly 的 body() 只在页面创建时执行一次，动态内容必须写在 attr{} 里，
 * 才能通过 observable 绑定触发局部更新。
 */
@Page("Login")
internal class LoginPage : Pager() {

    internal var baseUrl by observable(defaultBaseUrl())
    internal var username by observable("")
    internal var password by observable("")
    internal var loggingIn by observable(false)
    internal var error by observable("")
    internal var viewportWidth by observable(0f)

    // 第二因子登录态
    internal var twofaStep by observable(false)
    internal var twofaMethod by observable("app")
    internal var twofaCode by observable("")
    internal var verifying by observable(false)
    internal var sendingEmail by observable(false)
    internal var cooldown by observable(0)
    private var twofaTicket = ""
    /** 版本协商提示（不阻断登录） */
    internal var versionNotice by observable("")

    override fun created() {
        super.created()
        viewportWidth = pagerData.pageViewWidth
        baseUrl = Prefs.get(AppConfig.PREF_BASE_URL).ifBlank { defaultBaseUrl() }
        checkVersionNotice()
    }

    override fun pageDidAppear() {
        super.pageDidAppear()
        // 从注册页注册成功返回：直接回主界面
        if (RegisterPage.returnToMainAfterSuccess) {
            RegisterPage.returnToMainAfterSuccess = false
            acquireModule<RouterModule>(RouterModule.MODULE_NAME).closePage()
            return
        }
    }

    private fun checkVersionNotice() {
        val server = baseUrl
        ChatRuntime.io {
            runCatching { ChatRuntime.checkClientVersion(server) }
                .onSuccess { r ->
                    runOnKuikly {
                        versionNotice = if (r.upgradeRequired) {
                            r.message?.takeIf { it.isNotBlank() } ?: "当前客户端版本过低，请升级后再使用"
                        } else {
                            ""
                        }
                    }
                }
        }
    }

    override fun body(): ViewBuilder {
        val ctx = this
        return {
            attr {
                backgroundColor(McColor.background)
                flexDirection(if (ctx.viewportWidth >= 900f) FlexDirection.ROW else FlexDirection.COLUMN)
                justifyContentCenter()
                alignItemsCenter()
                padding(24f)
            }
            event {
                layoutFrameDidChange { frame ->
                    if (frame.width > 0f && frame.width != ctx.viewportWidth) {
                        ctx.viewportWidth = frame.width
                    }
                }
            }

            // 品牌区：渐变 Logo + 应用名 + 标语
            View {
                attr {
                    flexDirectionColumn()
                    alignItemsCenter()
                    if (ctx.viewportWidth >= 900f) {
                        marginRight(64f)
                    } else {
                        marginBottom(28f)
                    }
                }
                View {
                    attr {
                        width(72f)
                        height(72f)
                        borderRadius(20f)
                        backgroundLinearGradient(Direction.TO_BOTTOM, *primaryGradient)
                        boxShadow(McColor.shadowButton)
                        allCenter()
                    }
                    Text {
                        attr {
                            text("M")
                            fontSize(34f)
                            fontWeightBold()
                            color(Color.WHITE)
                        }
                    }
                }
                Text {
                    attr {
                        text("ModernChat")
                        fontSize(24f)
                        fontWeightBold()
                        color(McColor.text)
                        marginTop(16f)
                    }
                }
                Text {
                    attr {
                        text("随时随地，连接团队消息")
                        fontSize(13f)
                        color(McColor.textSub)
                        marginTop(6f)
                    }
                }
            }

            // 登录卡片
            View {
                attr {
                    width(if (ctx.viewportWidth >= 520f) 420f else (ctx.viewportWidth - 48f).coerceAtLeast(260f))
                    backgroundColor(McColor.card)
                    borderRadius(20f)
                    boxShadow(McColor.shadowCard)
                    padding(24f)
                }
                Text {
                    attr {
                        text(ctx.versionNotice)
                        fontSize(12f)
                        color(McColor.danger)
                        marginBottom(8f)
                        visibility(ctx.versionNotice.isNotEmpty())
                    }
                }

                // 账号密码表单（两步验证时隐藏，避免与第二因子表单同时可交互）
                View {
                    attr {
                        flexDirectionColumn()
                        visibility(!ctx.twofaStep)
                    }
                    Text {
                        attr {
                            text("欢迎回来")
                            fontSize(18f)
                            fontWeightBold()
                            color(McColor.text)
                        }
                    }
                    Text {
                        attr {
                            text("登录你的账号以继续")
                            fontSize(12f)
                            color(McColor.textSub)
                            marginTop(4f)
                            marginBottom(20f)
                        }
                    }
                    loginInput("服务器地址，默认 ${defaultBaseUrl()}") { ctx.updateServer(it) }
                    loginInput("账号") { ctx.username = it }
                    loginInput("密码", isPassword = true) { ctx.password = it }

                    Text {
                        attr {
                            text(ctx.error.ifEmpty { " " })
                            fontSize(13f)
                            color(McColor.danger)
                            marginBottom(8f)
                            opacity(if (ctx.error.isEmpty()) 0f else 1f)
                        }
                    }

                    mcPrimaryButton(
                        text = if (ctx.loggingIn) "登录中…" else "登录",
                        enabled = !ctx.loggingIn,
                        onClick = { ctx.doLogin() },
                    )
                    Text {
                        attr {
                            text("服务器 · ${ctx.baseUrl}")
                            fontSize(11f)
                            color(McColor.textHint)
                            marginTop(12f)
                        }
                    }

                    // 注册入口
                    Text {
                        attr {
                            text("还没有账号？立即注册")
                            fontSize(14f)
                            color(McColor.primary)
                            marginTop(16f)
                            textAlignCenter()
                        }
                        event {
                            click { ctx.openRegister() }
                        }
                    }
                }

                // 第二因子表单
                View {
                    attr {
                        flexDirectionColumn()
                        visibility(ctx.twofaStep)
                    }
                    Text {
                        attr {
                            text("两步验证")
                            fontSize(18f)
                            fontWeightBold()
                            color(McColor.text)
                        }
                    }
                    Text {
                        attr {
                            text(
                                if (ctx.twofaMethod == "email") {
                                    "请输入邮箱验证码，或点击下方发送验证码"
                                } else {
                                    "请输入验证器 6 位验证码或 8 位恢复码"
                                }
                            )
                            fontSize(12f)
                            color(McColor.textSub)
                            marginTop(4f)
                            marginBottom(16f)
                        }
                    }
                    loginInput("6 位验证码或 8 位恢复码") { ctx.twofaCode = it }

                    Text {
                        attr {
                            text(ctx.error.ifEmpty { " " })
                            fontSize(13f)
                            color(McColor.danger)
                            marginBottom(8f)
                            opacity(if (ctx.error.isEmpty()) 0f else 1f)
                        }
                    }

                    mcPrimaryButton(
                        text = if (ctx.verifying) "验证中…" else "验证",
                        enabled = !ctx.verifying,
                        onClick = { ctx.doVerifyTwofa() },
                    )

                    Text {
                        attr {
                            text(
                                when {
                                    ctx.sendingEmail -> "发送中…"
                                    ctx.cooldown > 0 -> "重新发送（${ctx.cooldown}s）"
                                    else -> "发送邮箱验证码"
                                }
                            )
                            fontSize(13f)
                            color(if (ctx.sendingEmail || ctx.cooldown > 0) McColor.textHint else McColor.primary)
                            marginTop(12f)
                            visibility(ctx.twofaMethod == "email")
                        }
                        event {
                            click { ctx.sendTwofaEmail() }
                        }
                    }
                    Text {
                        attr {
                            text("返回重新登录")
                            fontSize(13f)
                            color(McColor.primary)
                            marginTop(12f)
                        }
                        event {
                            click { ctx.backToLogin() }
                        }
                    }
                }
            }
        }
    }

    internal fun updateServer(value: String) {
        if (value.isBlank()) return
        baseUrl = value.trim()
    }

    internal fun doLogin() {
        val account = username.trim()
        if (account.isEmpty() || password.isEmpty()) {
            error = "请输入账号和密码"
            return
        }
        loggingIn = true
        error = ""
        val server = baseUrl
        checkVersionNotice()
        val pwd = password
        ChatRuntime.io {
            try {
                when (val outcome = ChatRuntime.login(server, account, pwd)) {
                    is LoginOutcome.Success -> {
                        val user = outcome.user
                        val userJson = ApiClient.json.encodeToString(UserDto.serializer(), user)
                        runOnKuikly { onSuccess(server, user, userJson) }
                    }
                    is LoginOutcome.TwofaRequired -> {
                        runOnKuikly {
                            loggingIn = false
                            twofaStep = true
                            twofaTicket = outcome.ticket
                            twofaMethod = outcome.method
                            twofaCode = ""
                            error = ""
                        }
                    }
                }
            } catch (e: ApiException) {
                McLog.e("MC", "login api error ${e.status} ${e.message}")
                runOnKuikly {
                    loggingIn = false
                    error = e.message
                }
            } catch (e: Throwable) {
                McLog.e("MC", "login failed: ${e::class.simpleName} ${e.message}")
                runOnKuikly {
                    loggingIn = false
                    error = "无法连接服务器：${e.message ?: server}"
                }
            }
        }
    }

    internal fun doVerifyTwofa() {
        val code = twofaCode.trim()
        if (code.isEmpty()) {
            error = "请输入验证码"
            return
        }
        if (verifying) return
        verifying = true
        error = ""
        val server = baseUrl
        val ticket = twofaTicket
        ChatRuntime.io {
            try {
                val user = ChatRuntime.verifyTwofaLogin(server, ticket, code)
                val userJson = ApiClient.json.encodeToString(UserDto.serializer(), user)
                runOnKuikly {
                    verifying = false
                    onSuccess(server, user, userJson)
                }
            } catch (e: ApiException) {
                McLog.e("MC", "2fa verify error ${e.status} ${e.message}")
                runOnKuikly {
                    verifying = false
                    if (e.message.contains("登录会话已失效")) {
                        twofaStep = false
                        twofaTicket = ""
                        twofaCode = ""
                        cooldown = 0
                        error = "登录会话已失效，请重新登录"
                    } else {
                        error = e.message
                    }
                }
            } catch (e: Throwable) {
                runOnKuikly {
                    verifying = false
                    error = "无法连接服务器：${e.message ?: server}"
                }
            }
        }
    }

    internal fun sendTwofaEmail() {
        if (sendingEmail || cooldown > 0) return
        val server = baseUrl
        val ticket = twofaTicket
        if (ticket.isEmpty()) return
        sendingEmail = true
        error = ""
        ChatRuntime.io {
            try {
                val result = ChatRuntime.sendTwofaLoginEmail(server, ticket)
                runOnKuikly {
                    sendingEmail = false
                    startCooldown(result.cooldownSeconds.takeIf { it > 0 } ?: 60)
                }
            } catch (e: ApiException) {
                runOnKuikly {
                    sendingEmail = false
                    if (e.message.contains("登录会话已失效")) {
                        twofaStep = false
                        twofaTicket = ""
                        twofaCode = ""
                        cooldown = 0
                        error = "登录会话已失效，请重新登录"
                    } else {
                        error = e.message
                    }
                }
            } catch (e: Throwable) {
                runOnKuikly {
                    sendingEmail = false
                    error = "验证码发送失败，请重试"
                }
            }
        }
    }

    private fun startCooldown(seconds: Int) {
        cooldown = seconds.coerceAtLeast(0)
        if (cooldown > 0) scheduleCooldownTick()
    }

    private fun scheduleCooldownTick() {
        setTimeout(pagerId, 1000) {
            if (cooldown > 0) {
                cooldown -= 1
                if (cooldown > 0) scheduleCooldownTick()
            }
        }
    }

    internal fun backToLogin() {
        twofaStep = false
        twofaTicket = ""
        twofaCode = ""
        verifying = false
        sendingEmail = false
        cooldown = 0
        error = ""
    }

    private fun onSuccess(server: String, user: UserDto, userJson: String) {
        Prefs.set(AppConfig.PREF_BASE_URL, server)
        Prefs.set(AppConfig.PREF_TOKEN, ChatRuntime.token)
        Prefs.set(AppConfig.PREF_USER, userJson)
        loggingIn = false
        verifying = false
        twofaStep = false
        twofaTicket = ""
        twofaCode = ""
        error = ""
        ChatRuntime.connect()
        if (pageData.params.optString("is_H5") == "1") {
            // 桌面浏览器：同标签页替换导航到首页，由首页从 localStorage 恢复会话
            acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("router", JSONObject())
        } else {
            // 回到会话列表页，由它的 pageDidAppear 拉取数据
            acquireModule<RouterModule>(RouterModule.MODULE_NAME).closePage()
        }
    }

    /** 打开注册页 */
    internal fun openRegister() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("Register", JSONObject())
    }
}

private fun ViewContainer<*, *>.loginInput(placeholder: String, isPassword: Boolean = false, onChanged: (String) -> Unit) {
    Input {
        attr {
            height(46f)
            fontSize(15f)
            color(McColor.text)
            placeholderColor(McColor.textHint)
            backgroundColor(McColor.textField)
            borderRadius(10f)
            marginBottom(12f)
            this.placeholder(placeholder)
            if (isPassword) keyboardTypePassword()
        }
        event {
            textDidChange { onChanged(it.text) }
        }
    }
}

package com.modernchat.mobile.pages

import com.modernchat.mobile.config.AppConfig
import com.modernchat.mobile.data.model.UserDto
import com.modernchat.mobile.data.net.ApiClient
import com.modernchat.mobile.data.net.ApiException
import com.modernchat.mobile.platform.defaultBaseUrl
import com.modernchat.mobile.runtime.ChatRuntime
import com.modernchat.mobile.storage.Prefs
import com.modernchat.mobile.ui.McColor
import com.modernchat.mobile.ui.mcPrimaryButton
import com.modernchat.mobile.ui.primaryGradient
import com.modernchat.mobile.util.McLog
import com.modernchat.mobile.util.runOnKuikly
import com.tencent.kuikly.core.annotations.Page
import com.tencent.kuikly.core.base.Color
import com.tencent.kuikly.core.base.Direction
import com.tencent.kuikly.core.base.ViewBuilder
import com.tencent.kuikly.core.base.ViewContainer
import com.tencent.kuikly.core.base.event.layoutFrameDidChange
import com.tencent.kuikly.core.layout.FlexDirection
import com.tencent.kuikly.core.module.RouterModule
import com.tencent.kuikly.core.nvi.serialization.json.JSONObject
import com.tencent.kuikly.core.pager.Pager
import com.tencent.kuikly.core.reactive.handler.observable
import com.tencent.kuikly.core.views.Input
import com.tencent.kuikly.core.views.Text
import com.tencent.kuikly.core.views.View

/**
 * 注册页：填写账号 / 昵称 / 密码，注册成功后自动登录并返回主界面。
 * 桌面端与登录页一致：宽屏左右分栏，窄屏单列。
 */
@Page("Register")
internal class RegisterPage : Pager() {

    internal var baseUrl by observable(defaultBaseUrl())
    internal var username by observable("")
    internal var nickname by observable("")
    internal var password by observable("")
    internal var confirm by observable("")
    internal var submitting by observable(false)
    internal var error by observable("")
    internal var viewportWidth by observable(0f)

    override fun created() {
        super.created()
        viewportWidth = pagerData.pageViewWidth
        baseUrl = Prefs.get(AppConfig.PREF_BASE_URL).ifBlank { defaultBaseUrl() }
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

            // 品牌区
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
                        text("创建账号，开始高效沟通")
                        fontSize(13f)
                        color(McColor.textSub)
                        marginTop(6f)
                    }
                }
            }

            // 注册卡片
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
                        text("注册账号")
                        fontSize(18f)
                        fontWeightBold()
                        color(McColor.text)
                    }
                }
                Text {
                    attr {
                        text("填写以下信息即可创建新账号")
                        fontSize(12f)
                        color(McColor.textSub)
                        marginTop(4f)
                        marginBottom(18f)
                    }
                }
                authField("服务器地址，默认 ${defaultBaseUrl()}") { ctx.updateServer(it) }
                authField("账号（登录用户名）") { ctx.username = it }
                authField("昵称") { ctx.nickname = it }
                authField("密码（至少 6 位）", isPassword = true) { ctx.password = it }
                authField("确认密码", isPassword = true) { ctx.confirm = it }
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
                    text = if (ctx.submitting) "注册中…" else "注册并登录",
                    enabled = !ctx.submitting,
                    onClick = { ctx.doRegister() },
                )
                Text {
                    attr {
                        text("已有账号？返回登录")
                        fontSize(14f)
                        color(McColor.primary)
                        marginTop(16f)
                        textAlignCenter()
                    }
                    event {
                        click { ctx.backToLogin() }
                    }
                }
            }
        }
    }

    internal fun updateServer(value: String) {
        if (value.isBlank()) return
        baseUrl = value.trim()
    }

    internal fun backToLogin() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).closePage()
    }

    internal fun doRegister() {
        val account = username.trim()
        val nick = nickname.trim().ifEmpty { account }
        if (account.isEmpty() || password.isEmpty()) {
            error = "请输入账号和密码"
            return
        }
        if (password.length < 6) {
            error = "密码至少 6 位"
            return
        }
        if (password != confirm) {
            error = "两次输入的密码不一致"
            return
        }
        submitting = true
        error = ""
        val server = baseUrl
        val pwd = password
        ChatRuntime.io {
            try {
                val user = ChatRuntime.register(server, account, pwd, nick)
                val userJson = ApiClient.json.encodeToString(UserDto.serializer(), user)
                runOnKuikly { onSuccess(server, userJson) }
            } catch (e: ApiException) {
                McLog.e("MC", "register api error ${e.status} ${e.message}")
                runOnKuikly {
                    submitting = false
                    error = e.message
                }
            } catch (e: Throwable) {
                McLog.e("MC", "register failed: ${e::class.simpleName} ${e.message}")
                runOnKuikly {
                    submitting = false
                    error = "无法连接服务器：${e.message ?: server}"
                }
            }
        }
    }

    private fun onSuccess(server: String, userJson: String) {
        Prefs.set(AppConfig.PREF_BASE_URL, server)
        Prefs.set(AppConfig.PREF_TOKEN, ChatRuntime.token)
        Prefs.set(AppConfig.PREF_USER, userJson)
        submitting = false
        error = ""
        ChatRuntime.connect()
        if (pageData.params.optString("is_H5") == "1") {
            // 桌面浏览器：同标签页替换导航到首页，由首页从 localStorage 恢复会话
            acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("router", JSONObject())
        } else {
            returnToMainAfterSuccess = true
            acquireModule<RouterModule>(RouterModule.MODULE_NAME).closePage()
        }
    }

    companion object {
        /** 注册成功后由 LoginPage.pageDidAppear 读取并关闭登录页 */
        var returnToMainAfterSuccess: Boolean = false
    }
}

private fun ViewContainer<*, *>.authField(placeholder: String, isPassword: Boolean = false, onChanged: (String) -> Unit) {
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

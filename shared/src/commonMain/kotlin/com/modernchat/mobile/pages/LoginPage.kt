package com.modernchat.mobile.pages

import com.modernchat.mobile.config.AppConfig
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
import com.tencent.kuikly.core.views.Input
import com.tencent.kuikly.core.views.Text
import com.tencent.kuikly.core.views.View

/**
 * 登录页（用户名密码 + 注册入口 + 扫码登录确认端）。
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

    override fun created() {
        super.created()
        viewportWidth = pagerData.pageViewWidth
        baseUrl = Prefs.get(AppConfig.PREF_BASE_URL).ifBlank { defaultBaseUrl() }
    }

    override fun pageDidAppear() {
        super.pageDidAppear()
        // 从「扫码登录」确认成功返回：已登录用户直接回主界面（Home）
        if (QrLoginPage.returnToMainAfterConfirm) {
            QrLoginPage.returnToMainAfterConfirm = false
            acquireModule<RouterModule>(RouterModule.MODULE_NAME).closePage()
            return
        }
        // 从注册页注册成功返回：同样直接回主界面
        if (RegisterPage.returnToMainAfterSuccess) {
            RegisterPage.returnToMainAfterSuccess = false
            acquireModule<RouterModule>(RouterModule.MODULE_NAME).closePage()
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

                // 错误提示：靠 attr 绑定空/非空来显隐，避免 body 级别的条件分支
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

                // 扫码登录入口（文字按钮）
                Text {
                    attr {
                        text("扫码登录（确认电脑端登录）")
                        fontSize(14f)
                        color(McColor.primary)
                        marginTop(12f)
                        textAlignCenter()
                    }
                    event {
                        click { ctx.openQrLogin() }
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
        val pwd = password
        ChatRuntime.io {
            try {
                val user = ChatRuntime.login(server, account, pwd)
                val userJson = ApiClient.json.encodeToString(UserDto.serializer(), user)
                runOnKuikly { onSuccess(server, user, userJson) }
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

    private fun onSuccess(server: String, user: UserDto, userJson: String) {
        Prefs.set(AppConfig.PREF_BASE_URL, server)
        Prefs.set(AppConfig.PREF_TOKEN, ChatRuntime.token)
        Prefs.set(AppConfig.PREF_USER, userJson)
        loggingIn = false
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

    /** 打开扫码登录确认页（手机端作为确认端） */
    internal fun openQrLogin() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("QrLogin", JSONObject())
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
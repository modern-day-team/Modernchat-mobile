package com.modernchat.mobile.pages

import com.modernchat.mobile.config.AppConfig
import com.modernchat.mobile.data.model.UserDto
import com.modernchat.mobile.data.net.ApiClient
import com.modernchat.mobile.data.net.ApiException
import com.modernchat.mobile.util.runOnKuikly
import com.modernchat.mobile.runtime.ChatRuntime
import com.modernchat.mobile.storage.Prefs
import com.modernchat.mobile.ui.McColor
import com.modernchat.mobile.ui.mcPrimaryButton
import com.modernchat.mobile.ui.mcTopBar
import com.tencent.kuikly.core.annotations.Page
import com.tencent.kuikly.core.base.ViewBuilder
import com.tencent.kuikly.core.base.ViewContainer
import com.modernchat.mobile.util.McLog
import com.tencent.kuikly.core.module.RouterModule
import com.tencent.kuikly.core.pager.Pager
import com.tencent.kuikly.core.reactive.handler.observable
import com.tencent.kuikly.core.views.Input
import com.tencent.kuikly.core.views.Text
import com.tencent.kuikly.core.views.View

/**
 * 登录页（用户名密码；二维码确认端与 2FA 后续补）。
 *
 * 注意：Kuikly 的 body() 只在页面创建时执行一次，动态内容必须写在 attr{} 里，
 * 才能通过 observable 绑定触发局部更新。
 */
@Page("Login")
internal class LoginPage : Pager() {

    internal var baseUrl by observable(AppConfig.DEFAULT_BASE_URL)
    internal var username by observable("")
    internal var password by observable("")
    internal var loggingIn by observable(false)
    internal var error by observable("")

    override fun created() {
        super.created()
        baseUrl = Prefs.get(AppConfig.PREF_BASE_URL).ifBlank { AppConfig.DEFAULT_BASE_URL }
    }

    override fun body(): ViewBuilder {
        val ctx = this
        return {
            attr {
                backgroundColor(McColor.background)
                flexDirectionColumn()
            }

            mcTopBar(title = "登录 ModernChat")

            View {
                attr {
                    flex(1f)
                    justifyContentCenter()
                    padding(20f)
                }
                View {
                    attr {
                        backgroundColor(McColor.card)
                        borderRadius(16f)
                        padding(20f)
                    }
                    Text {
                        attr {
                            text("登录 ModernChat")
                            fontSize(18f)
                            color(McColor.text)
                            marginBottom(16f)
                        }
                    }
                    loginInput("服务器地址，默认 ${AppConfig.DEFAULT_BASE_URL}") { ctx.updateServer(it) }
                    loginInput("账号") { ctx.username = it }
                    loginInput("密码") { ctx.password = it }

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
                            text("当前服务器：${ctx.baseUrl}")
                            fontSize(11f)
                            color(McColor.textSub)
                            marginTop(10f)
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
        // 回到会话列表页，由它的 pageDidAppear 拉取数据
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).closePage()
    }
}

private fun ViewContainer<*, *>.loginInput(placeholder: String, onChanged: (String) -> Unit) {
    Input {
        attr {
            height(44f)
            fontSize(15f)
            color(McColor.text)
            placeholderColor(McColor.textSub)
            backgroundColor(McColor.background)
            borderRadius(8f)
            marginBottom(10f)
            this.placeholder(placeholder)
        }
        event {
            textDidChange { onChanged(it.text) }
        }
    }
}
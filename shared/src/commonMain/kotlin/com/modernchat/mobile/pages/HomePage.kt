package com.modernchat.mobile.pages

import com.modernchat.mobile.config.AppConfig
import com.modernchat.mobile.data.model.ConversationDto
import com.modernchat.mobile.data.model.UserDto
import com.modernchat.mobile.data.net.ApiClient
import com.modernchat.mobile.data.net.ApiException
import com.modernchat.mobile.platform.formatTimestamp
import com.modernchat.mobile.util.runOnKuikly
import com.modernchat.mobile.runtime.ChatRuntime
import com.modernchat.mobile.storage.Prefs
import com.modernchat.mobile.ui.McColor
import com.modernchat.mobile.ui.colorFromHex
import com.modernchat.mobile.ui.mcAvatar
import com.modernchat.mobile.ui.mcTopBar
import com.tencent.kuikly.core.annotations.Page
import com.tencent.kuikly.core.base.Color
import com.tencent.kuikly.core.base.ViewBuilder
import com.tencent.kuikly.core.base.ViewContainer
import com.tencent.kuikly.core.directives.vfor
import com.modernchat.mobile.util.McLog
import com.tencent.kuikly.core.module.RouterModule
import com.tencent.kuikly.core.nvi.serialization.json.JSONObject
import com.tencent.kuikly.core.pager.Pager
import com.tencent.kuikly.core.reactive.handler.observableList
import com.tencent.kuikly.core.timer.setTimeout
import com.tencent.kuikly.core.views.List
import com.tencent.kuikly.core.views.Text
import com.tencent.kuikly.core.views.View
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 默认入口页（pageName = "router"）：会话列表。
 * 未登录时自动打开 Login 页；登录成功后回退到本页并重新拉取会话。
 */
@Page("router")
internal class HomePage : Pager() {

    internal val conversations by observableList<ConversationDto>()

    private val frameListener: (JsonObject) -> Unit = { frame ->
        when (frame["type"]?.jsonPrimitive?.content) {
            "message", "conv_change", "read" -> runOnKuikly { refreshConversations() }
            else -> Unit
        }
    }

    private val sessionExpiredListener: (String) -> Unit = {
        runOnKuikly {
            ChatRuntime.clearSession()
            conversations.clear()
            openLogin()
        }
    }

    override fun created() {
        super.created()
        ChatRuntime.addSessionExpiredListener(sessionExpiredListener)
        restoreSession()
    }

    override fun viewDidLoad() {
        super.viewDidLoad()
        ChatRuntime.addFrameListener(frameListener)
        if (!ChatRuntime.loggedIn) {
            // 等页面挂载完成再开新页，避免 created 阶段跳页
            setTimeout(pagerId, 80) { openLogin() }
        }
    }

    override fun pageDidAppear() {
        super.pageDidAppear()
        if (ChatRuntime.loggedIn) {
            ChatRuntime.connect()
            refreshConversations()
        }
    }

    override fun pageWillDestroy() {
        super.pageWillDestroy()
        ChatRuntime.removeFrameListener(frameListener)
        ChatRuntime.removeSessionExpiredListener(sessionExpiredListener)
    }

    override fun body(): ViewBuilder {
        val ctx = this
        return {
            attr {
                backgroundColor(McColor.background)
                flexDirectionColumn()
            }

            mcTopBar(title = "ModernChat", rightText = "退出", onRight = { ctx.doLogout() })

            List {
                attr {
                    flex(1f)
                }
                vfor({ ctx.conversations }) { conv ->
                    conversationRow(conv) { ctx.openChat(conv) }
                }
            }
        }
    }

    // ---- 行为 ----

    internal fun doLogout() {
        ChatRuntime.clearSession()
        Prefs.set(AppConfig.PREF_TOKEN, "")
        Prefs.set(AppConfig.PREF_USER, "")
        conversations.clear()
        openLogin()
    }

    private fun restoreSession() {
        val token = Prefs.get(AppConfig.PREF_TOKEN)
        val userJson = Prefs.get(AppConfig.PREF_USER)
        val user = if (userJson.isBlank()) {
            null
        } else {
            runCatching { ApiClient.json.decodeFromString(UserDto.serializer(), userJson) }.getOrNull()
        }
        if (token.isBlank()) return
        ChatRuntime.restore(
            baseUrl = Prefs.get(AppConfig.PREF_BASE_URL).ifBlank { AppConfig.DEFAULT_BASE_URL },
            token = token,
            user = user,
        )
    }

    private fun refreshConversations() {
        if (!ChatRuntime.loggedIn) return
        ChatRuntime.io {
            runCatching { ChatRuntime.loadConversations() }
                .onSuccess { list ->
                    runOnKuikly { conversations.diffUpdate(list) }
                }
                .onFailure { e ->
                    McLog.e("MC", "load conversations failed: ${e.message}")
                    if (e is ApiException && e.status == 401) {
                        runOnKuikly { sessionExpiredListener("登录已失效，请重新登录") }
                    }
                }
        }
    }

    private fun openChat(conv: ConversationDto) {
        val data = JSONObject()
        data.put("convId", conv.id.toInt())
        data.put("title", conv.displayName())
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("Chat", data)
    }

    private fun openLogin() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("Login", JSONObject())
    }
}

private fun ViewContainer<*, *>.conversationRow(conv: ConversationDto, onClick: () -> Unit) {
    View {
        attr {
            height(72f)
            flexDirectionRow()
            alignItemsCenter()
            backgroundColor(McColor.card)
            padding(12f)
            marginBottom(0.5f)
        }
        mcAvatar(colorFromHex(conv.displayColor()), conv.displayName(), 44f)
        View {
            attr {
                flex(1f)
                flexDirectionColumn()
                marginLeft(12f)
            }
            Text {
                attr {
                    text(conv.displayName())
                    fontSize(16f)
                    color(McColor.text)
                }
            }
            Text {
                attr {
                    text(conv.previewText())
                    fontSize(13f)
                    color(McColor.textSub)
                    marginTop(4f)
                }
            }
        }
        View {
            attr {
                flexDirectionColumn()
                alignItemsFlexEnd()
            }
            Text {
                attr {
                    text(formatTimestamp(conv.lastMessageAt))
                    fontSize(11f)
                    color(McColor.textSub)
                }
            }
            if (conv.unreadCount > 0) {
                View {
                    attr {
                        width(18f)
                        height(18f)
                        borderRadius(9f)
                        backgroundColor(McColor.danger)
                        allCenter()
                        marginTop(6f)
                    }
                    Text {
                        attr {
                            text(if (conv.unreadCount > 99) "99+" else "${conv.unreadCount}")
                            fontSize(10f)
                            color(Color.WHITE)
                        }
                    }
                }
            }
        }
        event {
            click { onClick() }
        }
    }
}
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
import com.modernchat.mobile.ui.mcBadge
import com.modernchat.mobile.ui.mcTopBar
import com.tencent.kuikly.core.annotations.Page
import com.tencent.kuikly.core.base.Color
import com.tencent.kuikly.core.base.ViewBuilder
import com.tencent.kuikly.core.base.ViewContainer
import com.tencent.kuikly.core.directives.vfor
import com.tencent.kuikly.core.layout.FlexPositionType
import com.modernchat.mobile.util.McLog
import com.tencent.kuikly.core.module.RouterModule
import com.tencent.kuikly.core.nvi.serialization.json.JSONObject
import com.tencent.kuikly.core.pager.Pager
import com.tencent.kuikly.core.reactive.handler.observable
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
    /** 排序 + 归档过滤后的展示列表（vfor 需要 ObservableList） */
    private val displayed by observableList<ConversationDto>()

    internal var actionTarget by observable<ConversationDto?>(null)
    internal var showArchived by observable(false)
    internal var error by observable("")

    internal fun rebuildDisplayed() {
        displayed.diffUpdate(
            conversations
                .filter { it.archived == showArchived }
                .sortedWith(
                    compareByDescending<ConversationDto> { it.pinned }
                        .thenByDescending { it.lastMessageAt ?: "" },
                ),
        )
    }

    internal fun archivedCount(): Int = conversations.count { it.archived }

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
            rebuildDisplayed()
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

            mcTopBar(
                title = "ModernChat",
                rightText = "我",
                onRight = { ctx.openProfile() },
                rightText2 = "通讯录",
                onRight2 = { ctx.openFriends() },
            )

            // 错误提示条（空时高度归零，避免占位留下空白）
            View {
                attr {
                    height(if (ctx.error.isEmpty()) 0f else 42f)
                    visibility(ctx.error.isNotEmpty())
                    marginLeft(if (ctx.error.isEmpty()) 0f else 12f)
                    marginRight(if (ctx.error.isEmpty()) 0f else 12f)
                    marginTop(if (ctx.error.isEmpty()) 0f else 8f)
                    backgroundColor(McColor.dangerSoft)
                    borderRadius(8f)
                    paddingLeft(if (ctx.error.isEmpty()) 0f else 10f)
                    flexDirectionRow()
                    alignItemsCenter()
                }
                Text {
                    attr {
                        text(ctx.error)
                        fontSize(12f)
                        color(McColor.danger)
                        lines(1)
                    }
                }
            }

            // 搜索入口
            View {
                attr {
                    height(38f)
                    marginLeft(12f)
                    marginRight(12f)
                    marginTop(8f)
                    backgroundColor(McColor.card)
                    borderRadius(19f)
                    flexDirectionRow()
                    alignItemsCenter()
                    paddingLeft(14f)
                    boxShadow(McColor.shadowCard)
                }
                Text {
                    attr {
                        text("搜索消息")
                        fontSize(14f)
                        color(McColor.textHint)
                        marginLeft(14f)
                    }
                }
                event {
                    click { ctx.openSearch() }
                }
            }

            // 归档切换（有归档会话或正在查看归档时显示）
            Text {
                attr {
                    text(
                        when {
                            ctx.showArchived -> "← 返回全部会话"
                            ctx.archivedCount() > 0 -> "已归档会话 (${ctx.archivedCount()}) ›"
                            else -> " "
                        }
                    )
                    fontSize(12f)
                    color(McColor.primary)
                    marginLeft(16f)
                    height(if (ctx.showArchived || ctx.archivedCount() > 0) 26f else 0f)
                    visibility(ctx.showArchived || ctx.archivedCount() > 0)
                }
                event {
                    click {
                        ctx.showArchived = !ctx.showArchived
                        ctx.rebuildDisplayed()
                    }
                }
            }

            List {
                attr {
                    flex(1f)
                    paddingLeft(12f)
                    paddingRight(12f)
                    paddingTop(4f)
                }
                // 空态提示
                View {
                    attr {
                        height(if (ctx.displayed.isEmpty()) 120f else 0f)
                        allCenter()
                        flexDirectionColumn()
                    }
                    Text {
                        attr {
                            text("暂无会话")
                            fontSize(15f)
                            fontWeightMedium()
                            color(McColor.textSub)
                        }
                    }
                    Text {
                        attr {
                            text("点右上角「通讯录」添加好友开始聊天")
                            fontSize(12f)
                            color(McColor.textHint)
                            marginTop(8f)
                        }
                    }
                }
                vfor({ ctx.displayed }) { conv ->
                    conversationRow(
                        conv = conv,
                        onClick = { ctx.openChat(conv) },
                        onLongPress = { ctx.actionTarget = conv },
                    )
                }
            }

            // 长按会话操作层
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(0f)
                    right(0f)
                    top(0f)
                    bottom(0f)
                    backgroundColor(Color(0x66000000))
                    justifyContentFlexEnd()
                    visibility(ctx.actionTarget != null)
                }
                event {
                    click { ctx.actionTarget = null }
                }
                View {
                    attr {
                        backgroundColor(McColor.card)
                        borderRadius(20f, 20f, 0f, 0f)
                        padding(16f)
                        flexDirectionColumn()
                    }
                    Text {
                        attr {
                            text(ctx.actionTarget?.displayName() ?: "")
                            fontSize(14f)
                            fontWeightMedium()
                            color(McColor.textSub)
                            marginBottom(12f)
                        }
                    }
                    convMenuItem({ if (ctx.actionTarget?.pinned == true) "取消置顶" else "置顶" }) {
                        ctx.setPrefs(pinned = !(ctx.actionTarget?.pinned ?: false))
                    }
                    convMenuItem({ if (ctx.actionTarget?.muted == true) "取消免打扰" else "消息免打扰" }) {
                        ctx.setPrefs(muted = !(ctx.actionTarget?.muted ?: false))
                    }
                    // 有未读时才显示“标记已读”（高度归零隐藏，避免菜单出现空行）
                    View {
                        attr {
                            height(if ((ctx.actionTarget?.unreadCount ?: 0) > 0) 54f else 0f)
                            flexDirectionColumn()
                        }
                        convMenuItem({ "标记已读" }) { ctx.markReadConv() }
                    }
                    convMenuItem({ if (ctx.actionTarget?.archived == true) "取消归档" else "归档会话" }) {
                        ctx.setPrefs(archived = !(ctx.actionTarget?.archived ?: false))
                    }
                    convMenuItem({ "删除会话" }, danger = true) {
                        ctx.deleteConv()
                    }
                    convMenuItem({ "取消" }) { ctx.actionTarget = null }
                }
            }
        }
    }

    // ---- 行为 ----

    internal fun doLogout() {
        ChatRuntime.logout()
        Prefs.set(AppConfig.PREF_TOKEN, "")
        Prefs.set(AppConfig.PREF_USER, "")
        conversations.clear()
        rebuildDisplayed()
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
                    runOnKuikly {
                        conversations.diffUpdate(list)
                        rebuildDisplayed()
                    }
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
        data.put("convType", conv.type)
        data.put("memberCount", conv.memberCount)
        data.put("announcement", conv.announcement)
        if (conv.peer != null) data.put("peerName", conv.peer.nickname)
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("Chat", data)
    }

    internal fun setPrefs(pinned: Boolean? = null, muted: Boolean? = null, archived: Boolean? = null) {
        val target = actionTarget ?: return
        actionTarget = null
        // 本地乐观更新，UI 立即响应（网络慢也不卡）
        conversations.diffUpdate(
            conversations.toList().map {
                if (it.id == target.id) it.copy(
                    pinned = pinned ?: it.pinned,
                    muted = muted ?: it.muted,
                    archived = archived ?: it.archived,
                ) else it
            },
        )
        rebuildDisplayed()

        ChatRuntime.io {
            runCatching { ChatRuntime.updateConversationPrefs(target.id, pinned, muted, archived) }
                .onSuccess { runOnKuikly { refreshConversations() } }
                .onFailure { e ->
                    McLog.e("MC", "set prefs failed: ${e.message}")
                    // 失败时以服务端状态为准恢复
                    runOnKuikly {
                        showError((e as? ApiException)?.message ?: "操作失败")
                        refreshConversations()
                    }
                }
        }
    }

    /** 会话长按「标记已读」：先更新本地未读，再同步服务端 read-cursor */
    /** 显示错误提示并 4 秒后自动消失 */
    internal fun showError(message: String) {
        error = message
        setTimeout(pagerId, 4000) { if (error == message) error = "" }
    }

    internal fun markReadConv() {
        val target = actionTarget ?: return
        actionTarget = null
        conversations.diffUpdate(
            conversations.toList().map {
                if (it.id == target.id) it.copy(unreadCount = 0, mentionUnread = false) else it
            },
        )
        rebuildDisplayed()
        ChatRuntime.io {
            runCatching {
                ChatRuntime.markRead(target.id, target.lastMessageId)
                ChatRuntime.sendRead(target.id, target.lastMessageId)
            }.onFailure { e ->
                McLog.e("MC", "mark read conv failed: ${e.message}")
                runOnKuikly { refreshConversations() }
            }
        }
    }

    internal fun deleteConv() {
        val target = actionTarget ?: return
        actionTarget = null
        ChatRuntime.io {
            runCatching { ChatRuntime.deleteConversation(target.id) }
                .onSuccess {
                    runOnKuikly {
                        conversations.diffUpdate(conversations.toList().filterNot { it.id == target.id })
                        rebuildDisplayed()
                    }
                }
                .onFailure { e ->
                    runOnKuikly { showError((e as? ApiException)?.message ?: "删除失败") }
                }
        }
    }

    private fun openProfile() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("Profile", JSONObject())
    }

    private fun openSearch() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("Search", JSONObject())
    }

    private fun openFriends() {        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("Friends", JSONObject())
    }

    private fun openLogin() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("Login", JSONObject())
    }
}

private fun ViewContainer<*, *>.conversationRow(
    conv: ConversationDto,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    View {
        attr {
            height(76f)
            flexDirectionRow()
            alignItemsCenter()
            backgroundColor(McColor.card)
            borderRadius(14f)
            boxShadow(McColor.shadowCard)
            padding(12f)
            marginBottom(8f)
        }
        mcAvatar(colorFromHex(conv.displayColor()), conv.displayName(), 46f)
        View {
            attr {
                flex(1f)
                flexDirectionColumn()
                marginLeft(12f)
            }
            View {
                attr {
                    flexDirectionRow()
                    alignItemsCenter()
                }
                Text {
                    attr {
                        text(conv.displayName())
                        fontSize(16f)
                        fontWeightMedium()
                        color(McColor.text)
                        lines(1)
                    }
                }
                // 置顶 / 免打扰 / @我 标记
                if (conv.pinned) convTag("置顶")
                else if (conv.muted) convTag("免打扰")
                if (conv.mentionUnread) convTag("@我", danger = true)
            }
            Text {
                attr {
                    text(conv.previewText())
                    fontSize(13f)
                    color(McColor.textSub)
                    marginTop(4f)
                    lines(1)
                    textOverFlowTail()
                }
            }
        }
        View {
            attr {
                flexDirectionColumn()
                alignItemsFlexEnd()
                marginLeft(8f)
            }
            Text {
                attr {
                    text(formatTimestamp(conv.lastMessageAt))
                    fontSize(11f)
                    color(McColor.textHint)
                }
            }
            if (conv.unreadCount > 0) {
                mcBadge(conv.unreadCount)
            }
        }
        event {
            click { onClick() }
            longPress { onLongPress() }
        }
    }
}

/** 会话行小标签（置顶 / 免打扰 / @我） */
private fun ViewContainer<*, *>.convTag(text: String, danger: Boolean = false) {
    View {
        attr {
            borderRadius(4f)
            backgroundColor(if (danger) McColor.dangerSoft else McColor.textField)
            paddingLeft(5f)
            paddingRight(5f)
            paddingTop(1f)
            paddingBottom(1f)
            marginLeft(5f)
        }
        Text {
            attr {
                text(text)
                fontSize(10f)
                color(if (danger) McColor.danger else McColor.textSub)
            }
        }
    }
}

/** 会话长按菜单项 */
private fun ViewContainer<*, *>.convMenuItem(text: () -> String, danger: Boolean = false, onClick: () -> Unit) {
    View {
        attr {
            height(46f)
            borderRadius(10f)
            backgroundColor(McColor.textField)
            allCenter()
            marginBottom(8f)
        }
        Text {
            attr {
                text(text())
                fontSize(15f)
                color(if (danger) McColor.danger else McColor.text)
            }
        }
        event {
            click { onClick() }
        }
    }
}
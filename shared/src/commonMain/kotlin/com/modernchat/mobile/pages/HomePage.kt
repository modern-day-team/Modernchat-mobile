package com.modernchat.mobile.pages

import com.modernchat.mobile.config.AppConfig
import com.modernchat.mobile.data.model.ConversationDto
import com.modernchat.mobile.data.model.FriendItemDto
import com.modernchat.mobile.data.model.FriendRequestDto
import com.modernchat.mobile.data.model.InviteInfoDto
import com.modernchat.mobile.data.model.UserDto
import com.modernchat.mobile.data.model.WsMessageFrame
import com.modernchat.mobile.data.net.ApiClient
import com.modernchat.mobile.data.net.ApiException
import com.modernchat.mobile.platform.defaultBaseUrl
import com.modernchat.mobile.platform.formatTimestamp
import com.modernchat.mobile.platform.NotificationModule
import com.modernchat.mobile.util.runOnKuikly
import com.modernchat.mobile.runtime.ChatRuntime
import com.modernchat.mobile.storage.ChatCache
import com.modernchat.mobile.storage.Prefs
import com.modernchat.mobile.ui.McColor
import com.modernchat.mobile.ui.avatarText
import com.modernchat.mobile.ui.colorFromHex
import com.modernchat.mobile.ui.isWide
import com.modernchat.mobile.ui.mcAvatar
import com.modernchat.mobile.ui.mcBadge
import com.modernchat.mobile.ui.mcTopBar
import com.modernchat.mobile.ui.widePadding
import com.tencent.kuikly.core.annotations.Page
import com.tencent.kuikly.core.base.Color
import com.tencent.kuikly.core.base.ViewBuilder
import com.tencent.kuikly.core.base.ViewContainer
import com.tencent.kuikly.core.base.event.layoutFrameDidChange
import com.tencent.kuikly.core.directives.vfor
import com.tencent.kuikly.core.layout.FlexDirection
import com.tencent.kuikly.core.layout.FlexPositionType
import com.modernchat.mobile.util.McLog
import com.tencent.kuikly.core.module.RouterModule
import com.tencent.kuikly.core.nvi.serialization.json.JSONObject
import com.tencent.kuikly.core.pager.Pager
import com.tencent.kuikly.core.reactive.handler.observable
import com.tencent.kuikly.core.reactive.handler.observableList
import com.tencent.kuikly.core.timer.setTimeout
import com.tencent.kuikly.core.views.List
import com.tencent.kuikly.core.views.Image
import com.tencent.kuikly.core.views.Input
import com.tencent.kuikly.core.views.Text
import com.tencent.kuikly.core.views.View
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 默认入口页（pageName = "router"）：会话列表。
 * 未登录时自动打开 Login 页；登录成功后回退到本页并重新拉取会话。
 */
@Page("router")
internal class HomePage : Pager() {

    internal val conversations by observableList<ConversationDto>()
    /** 底部 / 侧边 Tab：0 消息 1 联系人 2 我的 */
    internal var tab by observable(0)
    /** 页面宽度（由根视图 layoutFrameDidChange 驱动，用于桌面 / 移动端响应式布局） */
    internal var viewportWidth by observable(0f)
    /** 当前在线的好友 id（来自 WS presence 帧）；onlineVersion 递增触发 attr 重新求值 */
    internal val onlineIds = mutableSetOf<Long>()
    internal var onlineVersion by observable(0)
    /** 新消息应用内通知条 */
    internal var notifTitle by observable("")
    internal var notifBody by observable("")
    internal var notifConvId by observable(0L)
    internal var showNotif by observable(false)
    internal val groupConvs by observableList<ConversationDto>()
    internal val filteredGroups by observableList<ConversationDto>()
    internal val friends by observableList<FriendItemDto>()
    internal val filteredFriends by observableList<FriendItemDto>()
    internal val friendRequests by observableList<FriendRequestDto>()
    internal var contactKeyword by observable("")
    internal var me by observable<UserDto?>(null)
    /** 轻提示，3 秒自动消失 */
    internal var toast by observable("")
    /** 版本协商提示（旧版客户端只提示不阻断） */
    internal var versionNotice by observable("")
    private var versionChecked = false
    /** 排序 + 归档过滤后的展示列表（vfor 需要 ObservableList） */
    private val displayed by observableList<ConversationDto>()

    internal var actionTarget by observable<ConversationDto?>(null)
    internal var showArchived by observable(false)
    internal var error by observable("")
    /** 深色模式开关（meTab 直接可达，与 ProfilePage 共用 Prefs） */
    internal var darkMode by observable(false)
    /** 消息 Tab 右上角「+」菜单（发起单聊 / 创建群聊） */
    internal var plusMenu by observable(false)
    /** 发起单聊弹层：搜索用户 → startSingle → openChat */
    internal var showSingleSheet by observable(false)
    internal var singleKeyword by observable("")
    internal val singleResults by observableList<UserDto>()
    internal var singleSearching by observable(false)
    /** 加入群聊弹层：邀请 token → inviteInfo → inviteJoin → openChat */
    internal var showInviteSheet by observable(false)
    internal var inviteToken by observable("")
    internal var inviteInfoText by observable("")
    internal var inviteBusy by observable(false)

    internal fun rebuildDisplayed() {
        groupConvs.diffUpdate(conversations.filter { it.type == 2 && !it.archived })
        applyContactFilter()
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

    internal fun totalUnread(): Int = conversations.sumOf { it.unreadCount }

    /** 联系人本地搜索：按昵称/用户名过滤好友，按群名过滤群聊 */
    internal fun applyContactFilter() {
        val kw = contactKeyword.trim()
        filteredFriends.diffUpdate(
            if (kw.isEmpty()) friends.toList()
            else friends.filter {
                it.friend.nickname.contains(kw, ignoreCase = true) ||
                    it.friend.username.contains(kw, ignoreCase = true)
            },
        )
        filteredGroups.diffUpdate(
            if (kw.isEmpty()) groupConvs.toList()
            else groupConvs.filter { it.displayName().contains(kw, ignoreCase = true) },
        )
    }

    internal fun pendingFriendCount(): Int = friendRequests.size

    private val frameListener: (JsonObject) -> Unit = { frame ->
        runOnKuikly {
            when (frame["type"]?.jsonPrimitive?.content) {
                "message" -> {
                    handleNotifyFrame(frame)
                    refreshConversations()
                }
                "conv_change", "read" -> refreshConversations()
                "presence" -> handlePresenceFrame(frame)
                else -> Unit
            }
        }
    }

    private fun handlePresenceFrame(frame: JsonObject) {
        val uid = frame["userId"]?.jsonPrimitive?.content?.toLongOrNull() ?: return
        val online = frame["online"]?.jsonPrimitive?.content == "true"
        if (online) onlineIds.add(uid) else onlineIds.remove(uid)
        onlineVersion++
    }

    /** 新消息到达：非当前会话且未免打扰时弹应用内通知条 + 系统通知 */
    private fun handleNotifyFrame(frame: JsonObject) {
        val parsed = runCatching {
            ApiClient.json.decodeFromJsonElement(WsMessageFrame.serializer(), frame)
        }.getOrNull() ?: return
        if (parsed.from?.id == ChatRuntime.me?.id) return
        val conv = conversations.firstOrNull { it.id == parsed.convId }
        if (conv?.muted == true) return
        if (ChatRuntime.activeConvId == parsed.convId) return
        val title = conv?.displayName() ?: parsed.from?.nickname ?: "新消息"
        val body = when (parsed.msgType) {
            "image" -> "[图片]"
            "audio" -> "[语音]"
            "video" -> "[视频]"
            "file" -> "[文件]"
            "sticker" -> "[表情]"
            else -> parsed.content
        }.take(60)
        notifTitle = title
        notifBody = body
        notifConvId = parsed.convId
        showNotif = true
        setTimeout(pagerId, 4500) {
            if (notifConvId == parsed.convId) showNotif = false
        }
        runCatching {
            acquireModule<NotificationModule>(NotificationModule.MODULE_NAME).notify(title, body)
        }
    }

    internal fun openNotifChat() {
        val conv = conversations.firstOrNull { it.id == notifConvId }
        showNotif = false
        if (conv != null) openChat(conv)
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
        viewportWidth = pagerData.pageViewWidth
        darkMode = Prefs.get(AppConfig.PREF_DARK_MODE) == "1"
        // 深色模式跟随（Theme.applyDark 重建色板）
        McColor.applyDark(Prefs.get(AppConfig.PREF_DARK_MODE) == "1")
        ChatRuntime.addSessionExpiredListener(sessionExpiredListener)
        me = ChatRuntime.me
        restoreSession()
    }

    override fun createExternalModules(): Map<String, com.tencent.kuikly.core.module.Module> {
        registerModule(
            NotificationModule.MODULE_NAME,
            object : com.tencent.kuikly.core.pager.IModuleCreator {
                override fun createModule(): com.tencent.kuikly.core.module.Module = NotificationModule()
            },
        )
        return super.createExternalModules() ?: mutableMapOf()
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
            loadCachedConversations()
            refreshConversations()
            loadContacts()
            refreshMe()
            checkVersionNotice()
        }
    }

    private fun checkVersionNotice() {
        if (versionChecked) return
        versionChecked = true
        ChatRuntime.io {
            runCatching { ChatRuntime.checkClientVersion() }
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
                // 宽屏：左侧导航栏 + 右侧内容；窄屏：内容在上、底部导航
                flexDirection(if (isWide(ctx.viewportWidth)) FlexDirection.ROW else FlexDirection.COLUMN_REVERSE)
            }
            event {
                layoutFrameDidChange { frame ->
                    if (frame.width > 0f && frame.width != ctx.viewportWidth) {
                        ctx.viewportWidth = frame.width
                    }
                }
            }

            // 版本协商提示条（不阻断使用；无提示时高度为 0）
            View {
                attr {
                    height(if (ctx.versionNotice.isEmpty()) 0f else 34f)
                    visibility(ctx.versionNotice.isNotEmpty())
                    backgroundColor(McColor.primarySoft)
                    allCenter()
                    paddingLeft(12f)
                    paddingRight(12f)
                }
                Text {
                    attr {
                        text(ctx.versionNotice)
                        fontSize(12f)
                        color(McColor.primary)
                        lines(1)
                    }
                }
            }

            // 导航栏（放在内容前：宽屏为左侧栏，窄屏 column-reverse 后落到底部）
            bottomBar(ctx)

            // 内容区：三个 Tab 绝对叠放（只切 visibility，不占布局）
            View {
                attr { flex(1f) }

                // ===== 消息 =====
                View {
                    attr {
                        positionType(FlexPositionType.ABSOLUTE)
                        left(0f)
                        right(0f)
                        top(0f)
                        bottom(0f)
                        flexDirectionColumn()
                        backgroundColor(McColor.background)
                        visibility(ctx.tab == 0)
                    }
                    mcTopBar(
                        title = if (ctx.totalUnread() > 0) "消息 (${ctx.totalUnread()})" else "消息",
                        rightText = "+",
                        onRight = { ctx.showPlusMenu() },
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
                    marginLeft(if (isWide(ctx.viewportWidth)) widePadding(ctx.viewportWidth) else 12f)
                    marginRight(if (isWide(ctx.viewportWidth)) widePadding(ctx.viewportWidth) else 12f)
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
                    paddingLeft(widePadding(ctx.viewportWidth))
                    paddingRight(widePadding(ctx.viewportWidth))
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
                            text("点右上角「+」发起单聊或创建群聊")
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
                        online = { ctx.onlineVersion; conv.type == 1 && conv.peer != null && ctx.onlineIds.contains(conv.peer.id) },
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

            // 右上角「+」菜单（绝对定位叠放，visibility 切换不占布局）
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(0f)
                    right(0f)
                    top(0f)
                    bottom(0f)
                    backgroundColor(Color(0x66000000))
                    justifyContentFlexEnd()
                    visibility(ctx.plusMenu)
                }
                event {
                    click { ctx.plusMenu = false }
                }
                View {
                    attr {
                        backgroundColor(McColor.card)
                        borderRadius(20f, 20f, 0f, 0f)
                        padding(16f)
                        flexDirectionColumn()
                    }
                    sheetItem("发起单聊") {
                        ctx.plusMenu = false
                        ctx.showSingleSheet = true
                    }
                    sheetItem("创建群聊") { ctx.openGroupCreate() }
                    sheetItem("取消") { ctx.plusMenu = false }
                }
            }

            // 发起单聊弹层：搜索用户 → startSingle → openChat
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(0f)
                    right(0f)
                    top(0f)
                    bottom(0f)
                    backgroundColor(Color(0x66000000))
                    justifyContentFlexEnd()
                    visibility(ctx.showSingleSheet)
                }
                event {
                    click { ctx.showSingleSheet = false }
                }
                View {
                    attr {
                        backgroundColor(McColor.card)
                        borderRadius(20f, 20f, 0f, 0f)
                        padding(16f)
                        flexDirectionColumn()
                        height(560f)
                    }
                    Text {
                        attr {
                            text("发起单聊")
                            fontSize(15f)
                            fontWeightMedium()
                            color(McColor.textSub)
                            marginBottom(12f)
                        }
                    }
                    Input {
                        attr {
                            height(44f)
                            fontSize(15f)
                            color(McColor.text)
                            placeholderColor(McColor.textHint)
                            backgroundColor(McColor.textField)
                            borderRadius(10f)
                            marginBottom(8f)
                            placeholder("按用户名或昵称搜索…")
                        }
                        event {
                            textDidChange { input ->
                                ctx.singleKeyword = input.text
                                ctx.searchSingle()
                            }
                        }
                    }
                    Text {
                        attr {
                            text(if (ctx.singleSearching) "搜索中…" else " ")
                            fontSize(12f)
                            color(McColor.textSub)
                            marginBottom(4f)
                        }
                    }
                    List {
                        attr { flex(1f) }
                        View {
                            attr {
                                height(if (ctx.singleResults.isEmpty() && !ctx.singleSearching) 60f else 0f)
                                visibility(ctx.singleResults.isEmpty() && !ctx.singleSearching)
                                allCenter()
                            }
                            Text {
                                attr {
                                    text("输入关键词搜索用户")
                                    fontSize(12f)
                                    color(McColor.textHint)
                                }
                            }
                        }
                        vfor({ ctx.singleResults }) { user ->
                            singleChatRow(user) { ctx.startSingleChat(user) }
                        }
                    }
                }
            }
                }

                contactsTab(ctx)
                meTab(ctx)
            }

            // 新消息应用内通知条（顶部悬浮，点击进入对应会话，4.5 秒自动消失）
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(12f)
                    right(12f)
                    top(12f)
                    backgroundColor(McColor.card)
                    borderRadius(14f)
                    boxShadow(McColor.shadowCard)
                    padding(12f)
                    flexDirectionRow()
                    alignItemsCenter()
                    visibility(ctx.showNotif)
                }
                event { click { ctx.openNotifChat() } }
                View {
                    attr {
                        width(36f)
                        height(36f)
                        borderRadius(18f)
                        backgroundColor(McColor.primary)
                        allCenter()
                    }
                    Text {
                        attr {
                            text(avatarText(ctx.notifTitle.ifBlank { "M" }))
                            fontSize(15f)
                            fontWeightMedium()
                            color(Color.WHITE)
                        }
                    }
                }
                View {
                    attr {
                        flex(1f)
                        flexDirectionColumn()
                        marginLeft(10f)
                    }
                    Text {
                        attr {
                            text(ctx.notifTitle)
                            fontSize(14f)
                            fontWeightMedium()
                            color(McColor.text)
                            lines(1)
                            textOverFlowTail()
                        }
                    }
                    Text {
                        attr {
                            text(ctx.notifBody)
                            fontSize(12f)
                            color(McColor.textSub)
                            marginTop(2f)
                            lines(1)
                            textOverFlowTail()
                        }
                    }
                }
                Text {
                    attr {
                        text("查看")
                        fontSize(12f)
                        color(McColor.primary)
                        marginLeft(8f)
                    }
                }
            }
        }
    }

    // ---- 行为 ----

    internal fun switchTab(index: Int) {
        tab = index
        if (index == 1) loadContacts()
        if (index == 2) refreshMe()
    }

    internal fun showToast(message: String) {
        toast = message
        setTimeout(pagerId, 3000) { if (toast == message) toast = "" }
    }

    /** 深色模式开关：写 Prefs + 重放令牌（与 ProfilePage 共用同一开关） */
    internal fun toggleDark() {
        val next = !darkMode
        darkMode = next
        Prefs.set(AppConfig.PREF_DARK_MODE, if (next) "1" else "0")
        McColor.applyDark(next)
        showToast(if (next) "已切换到深色模式" else "已切换到浅色模式")
    }

    private fun refreshMe() {
        ChatRuntime.io {
            runCatching { ChatRuntime.refreshMe() }
                .onSuccess { u -> runOnKuikly { me = u } }
        }
    }

    /** 联系人：好友 + 待处理申请 */
    internal fun loadContacts() {
        ChatRuntime.io {
            runCatching { ChatRuntime.loadFriends() }
                .onSuccess { list ->
                    runOnKuikly {
                        friends.diffUpdate(list)
                        applyContactFilter()
                    }
                }
                .onFailure { e -> McLog.e("MC", "load friends failed: ${e.message}") }
        }
        ChatRuntime.io {
            runCatching { ChatRuntime.loadFriendRequests() }
                .onSuccess { list -> runOnKuikly { friendRequests.diffUpdate(list) } }
                .onFailure { e -> McLog.e("MC", "load requests failed: ${e.message}") }
        }
    }

    /** 点好友：有单聊会话就直接进入，没有则提示 */
    internal fun openFriendChat(friend: FriendItemDto) {
        val conv = conversations.firstOrNull { it.type == 1 && it.peer?.id == friend.friend.id }
        if (conv != null) {
            openChat(conv)
        } else {
            showToast("还没有与 ${friend.friend.nickname} 的会话")
        }
    }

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
            baseUrl = Prefs.get(AppConfig.PREF_BASE_URL).ifBlank { defaultBaseUrl() },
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
                    runCatching {
                        ChatCache.saveConversations(
                            ApiClient.json.encodeToString(
                                ListSerializer(ConversationDto.serializer()),
                                list,
                            ),
                        )
                    }
                }
                .onFailure { e ->
                    McLog.e("MC", "load conversations failed: ${e.message}")
                    if (e is ApiException && e.status == 401) {
                        runOnKuikly { sessionExpiredListener("登录已失效，请重新登录") }
                    } else {
                        runOnKuikly { if (conversations.isEmpty()) loadCachedConversations() }
                    }
                }
        }
    }

    /** 从 SQLite 读取会话快照，网络返回前先展示 */
    private fun loadCachedConversations() {
        if (conversations.isNotEmpty()) return
        ChatRuntime.io {
            val raw = runCatching { ChatCache.loadConversations() }.getOrDefault("")
            if (raw.isBlank()) return@io
            runCatching {
                ApiClient.json.decodeFromString(
                    ListSerializer(ConversationDto.serializer()),
                    raw,
                )
            }.onSuccess { list ->
                McLog.i("MC", "cache hit: ${list.size} conversations")
                runOnKuikly {
                    if (conversations.isEmpty()) {
                        conversations.diffUpdate(list)
                        rebuildDisplayed()
                    }
                }
            }
        }
    }

    internal fun openChat(conv: ConversationDto) {
        val data = JSONObject()
        data.put("convId", conv.id.toInt())
        data.put("title", conv.displayName())
        data.put("convType", conv.type)
        data.put("memberCount", conv.memberCount)
        data.put("announcement", conv.announcement)
        // 未读分割线：服务端已读位置（第一条未读消息前画分割条）
        data.put("lastReadId", conv.lastReadMessageId.toInt())
        if (conv.peer != null) {
            data.put("peerName", conv.peer.nickname)
            data.put("peerId", conv.peer.id)
        }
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

    internal fun openProfile() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("Profile", JSONObject())
    }

    private fun openSearch() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("Search", JSONObject())
    }

    internal fun openFriends() {        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("Friends", JSONObject())
    }

    internal fun openQrConfirm() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("QrLogin", JSONObject())
    }

    internal fun openGroupCreate() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("GroupCreate", JSONObject())
    }

    internal fun showPlusMenu() {
        plusMenu = true
    }

    /** 发起单聊弹层：searchUsers 搜索用户 */
    internal fun searchSingle() {
        val kw = singleKeyword.trim()
        if (kw.isEmpty()) {
            singleSearching = false
            runOnKuikly { singleResults.clear() }
            return
        }
        singleSearching = true
        ChatRuntime.io {
            runCatching { ChatRuntime.searchUsers(kw) }
                .onSuccess { list ->
                    runOnKuikly {
                        singleSearching = false
                        singleResults.diffUpdate(list)
                    }
                }
                .onFailure { e ->
                    runOnKuikly {
                        singleSearching = false
                        showError((e as? ApiException)?.message ?: "搜索失败")
                    }
                }
        }
    }

    /** 发起单聊：startSingle(toUserId) 成功后 openChat 跳聊天页 */
    internal fun startSingleChat(user: UserDto) {
        ChatRuntime.io {
            runCatching { ChatRuntime.startSingle(user.id) }
                .onSuccess { conv ->
                    runOnKuikly {
                        showSingleSheet = false
                        openChat(conv)
                    }
                }
                .onFailure { e ->
                    runOnKuikly { showError((e as? ApiException)?.message ?: "发起单聊失败") }
                }
        }
    }

    /** 加入群聊：inviteInfo(token) 显示群名 → inviteJoin(token) 成功后 openChat 跳群 */
    internal fun joinInvite() {
        val token = inviteToken.trim()
        if (token.isEmpty()) {
            inviteInfoText = "请输入邀请链接或 token"
            return
        }
        if (inviteBusy) return
        inviteBusy = true
        ChatRuntime.io {
            runCatching { ChatRuntime.inviteInfo(token) }
                .onSuccess { info ->
                    runOnKuikly {
                        inviteInfoText = "群聊「${info.name.ifBlank { "未命名群" }}」· 当前成员 ${info.memberCount} 人"
                    }
                    runCatching { ChatRuntime.inviteJoin(token) }
                        .onSuccess {
                            runOnKuikly {
                                inviteBusy = false
                                showInviteSheet = false
                                openInviteChat(info)
                            }
                        }
                        .onFailure { e ->
                            runOnKuikly {
                                inviteBusy = false
                                inviteInfoText = "加入失败：${(e as? ApiException)?.message ?: e.message}"
                            }
                        }
                }
                .onFailure { e ->
                    runOnKuikly {
                        inviteBusy = false
                        inviteInfoText = "邀请链接无效：${(e as? ApiException)?.message ?: e.message}"
                    }
                }
        }
    }

    /** 邀请入群后打开群聊天页（pageData 与 openChat 一致，convType=2 群聊） */
    private fun openInviteChat(info: InviteInfoDto) {
        val data = JSONObject()
        data.put("convId", info.convId.toInt())
        data.put("title", info.name.ifBlank { "群聊" })
        data.put("convType", 2)
        data.put("memberCount", info.memberCount)
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("Chat", data)
    }

    internal fun openInviteSheet() {
        showInviteSheet = true
        inviteInfoText = ""
    }

    private fun openLogin() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("Login", JSONObject())
    }
}

private fun ViewContainer<*, *>.sheetItem(text: String, danger: Boolean = false, onClick: () -> Unit) {
    View {
        attr {
            height(48f)
            borderRadius(10f)
            backgroundColor(McColor.textField)
            allCenter()
            marginBottom(8f)
        }
        Text {
            attr {
                text(text)
                fontSize(15f)
                color(if (danger) McColor.danger else McColor.text)
            }
        }
        event {
            click { onClick() }
        }
    }
}

/** 发起单聊弹层用户行：头像 + 昵称 + 「发起聊天」按钮 */
private fun ViewContainer<*, *>.singleChatRow(user: UserDto, onClick: () -> Unit) {
    View {
        attr {
            height(60f)
            flexDirectionRow()
            alignItemsCenter()
            backgroundColor(McColor.card)
            borderRadius(12f)
            padding(12f)
            marginBottom(6f)
        }
        mcAvatar(colorFromHex(user.avatarColor), user.nickname, 40f)
        View {
            attr {
                flex(1f)
                flexDirectionColumn()
                marginLeft(12f)
            }
            Text {
                attr {
                    text(user.nickname)
                    fontSize(15f)
                    color(McColor.text)
                }
            }
            Text {
                attr {
                    text("@${user.username}")
                    fontSize(11f)
                    color(McColor.textSub)
                    marginTop(3f)
                }
            }
        }
        View {
            attr {
                width(76f)
                height(34f)
                borderRadius(8f)
                backgroundColor(McColor.primary)
                allCenter()
            }
            Text {
                attr {
                    text("发起聊天")
                    fontSize(13f)
                    fontWeightMedium()
                    color(Color.WHITE)
                }
            }
            event {
                click { onClick() }
            }
        }
    }
}

/** 加入群聊弹层：输入邀请 token → inviteInfo 显示群名 → inviteJoin 成功后 openChat */
private fun ViewContainer<*, *>.inviteJoinSheet(page: HomePage) {
    View {
        attr {
            positionType(FlexPositionType.ABSOLUTE)
            left(0f)
            right(0f)
            top(0f)
            bottom(0f)
            backgroundColor(Color(0x66000000))
            justifyContentFlexEnd()
            visibility(page.showInviteSheet)
        }
        event {
            click { page.showInviteSheet = false }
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
                    text("加入群聊")
                    fontSize(15f)
                    fontWeightMedium()
                    color(McColor.textSub)
                    marginBottom(12f)
                }
            }
            Text {
                attr {
                    text(page.inviteInfoText.ifEmpty { "输入邀请链接或 token 加入群聊" })
                    fontSize(12f)
                    color(if (page.inviteInfoText.isEmpty()) McColor.textHint else McColor.textSub)
                    marginBottom(8f)
                    lines(2)
                }
            }
            Input {
                attr {
                    height(44f)
                    fontSize(15f)
                    color(McColor.text)
                    placeholderColor(McColor.textHint)
                    backgroundColor(McColor.textField)
                    borderRadius(10f)
                    marginBottom(12f)
                    placeholder("邀请链接 / token")
                }
                event {
                    textDidChange { input ->
                        page.inviteToken = input.text
                        page.inviteInfoText = ""
                    }
                }
            }
            View {
                attr {
                    height(48f)
                    borderRadius(10f)
                    backgroundColor(if (page.inviteBusy) McColor.textField else McColor.primary)
                    allCenter()
                }
                Text {
                    attr {
                        text(if (page.inviteBusy) "加入中…" else "加入群聊")
                        fontSize(15f)
                        fontWeightMedium()
                        color(if (page.inviteBusy) McColor.textHint else Color.WHITE)
                    }
                }
                event {
                    click { page.joinInvite() }
                }
            }
        }
    }
}

private fun ViewContainer<*, *>.conversationRow(
    conv: ConversationDto,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    online: (() -> Boolean)? = null,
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
        // 头像 + 单聊在线圆点
        View {
            attr {
                width(46f)
                height(46f)
            }
            mcAvatar(colorFromHex(conv.displayColor()), conv.displayName(), 46f)
            if (online != null) {
                View {
                    attr {
                        positionType(FlexPositionType.ABSOLUTE)
                        right(0f)
                        bottom(0f)
                        width(14f)
                        height(14f)
                        borderRadius(7f)
                        backgroundColor(McColor.card)
                        allCenter()
                        visibility(online())
                    }
                    View {
                        attr {
                            width(10f)
                            height(10f)
                            borderRadius(5f)
                            backgroundColor(McColor.online)
                        }
                    }
                }
            }
        }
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
// ===== 底部 Tab：联系人 / 发现 / 我 / 底栏 =====

/** 联系人 Tab：新的朋友 + 群聊 + 好友 */
private fun ViewContainer<*, *>.contactsTab(page: HomePage) {
    View {
        attr {
            positionType(FlexPositionType.ABSOLUTE)
            left(0f)
            right(0f)
            top(0f)
            bottom(0f)
            flexDirectionColumn()
            backgroundColor(McColor.background)
            visibility(page.tab == 1)
        }
        mcTopBar(
            title = "联系人",
            rightText = "添加",
            onRight = { page.openFriends() },
        )
        // 本地搜索框
        View {
            attr {
                height(40f)
                marginLeft(12f)
                marginRight(12f)
                marginTop(8f)
                backgroundColor(McColor.card)
                borderRadius(20f)
                flexDirectionRow()
                alignItemsCenter()
                paddingLeft(14f)
            }
            Input {
                attr {
                    flex(1f)
                    height(40f)
                    fontSize(14f)
                    color(McColor.text)
                    placeholderColor(McColor.textHint)
                    placeholder("搜索好友 / 群聊")
                }
                event {
                    textDidChange {
                        page.contactKeyword = it.text
                        page.applyContactFilter()
                    }
                }
            }
        }
        List {
            attr {
                flex(1f)
                paddingLeft(widePadding(page.viewportWidth))
                paddingRight(widePadding(page.viewportWidth))
                paddingTop(8f)
            }
            contactsEntry(
                title = "新的朋友",
                value = if (page.pendingFriendCount() > 0) "${page.pendingFriendCount()} 条申请" else "",
            ) { page.openFriends() }

            contactsHeader("群聊")
            View {
                attr {
                    height(if (page.filteredGroups.isEmpty()) 40f else 0f)
                    visibility(page.filteredGroups.isEmpty())
                    allCenter()
                }
                Text {
                    attr {
                        text("暂无群聊")
                        fontSize(12f)
                        color(McColor.textHint)
                    }
                }
            }
            vfor({ page.filteredGroups }) { conv ->
                conversationRow(
                    conv = conv,
                    onClick = { page.openChat(conv) },
                    onLongPress = {},
                )
            }
            infoRow("加入群聊", "邀请链接") { page.openInviteSheet() }

            contactsHeader("好友")
            View {
                attr {
                    height(if (page.filteredFriends.isEmpty()) 40f else 0f)
                    visibility(page.filteredFriends.isEmpty())
                    allCenter()
                }
                Text {
                    attr {
                        text("还没有好友，点右上角「添加」搜索用户")
                        fontSize(12f)
                        color(McColor.textHint)
                    }
                }
            }
            vfor({ page.filteredFriends }) { item ->
                friendListRow(
                    name = item.friend.nickname,
                    username = item.friend.username,
                    color = item.friend.avatarColor,
                    online = { page.onlineVersion; page.onlineIds.contains(item.friend.id) },
                ) {
                    page.openFriendChat(item)
                }
            }
        }
        // 加入群聊弹层（绝对定位叠放，visibility 切换）
        inviteJoinSheet(page)
    }
}

/** 我 Tab：个人资料卡 + 账号入口 + 退出 */
private fun ViewContainer<*, *>.meTab(page: HomePage) {
    View {
        attr {
            positionType(FlexPositionType.ABSOLUTE)
            left(0f)
            right(0f)
            top(0f)
            bottom(0f)
            flexDirectionColumn()
            backgroundColor(McColor.background)
            visibility(page.tab == 2)
        }
        mcTopBar(title = "我的")
        List {
            attr {
                flex(1f)
                paddingLeft(widePadding(page.viewportWidth))
                paddingRight(widePadding(page.viewportWidth))
                paddingTop(8f)
            }
            // 资料卡
            View {
                attr {
                    backgroundColor(McColor.card)
                    borderRadius(14f)
                    boxShadow(McColor.shadowCard)
                    padding(16f)
                    flexDirectionRow()
                    alignItemsCenter()
                    marginBottom(12f)
                }
                View {
                    attr {
                        width(56f)
                        height(56f)
                        borderRadius(28f)
                        backgroundColor(colorFromHex(page.me?.avatarColor))
                        allCenter()
                    }
                    Text {
                        attr {
                            text(avatarText(page.me?.nickname ?: "?"))
                            fontSize(20f)
                            fontWeightMedium()
                            color(Color.WHITE)
                        }
                    }
                    Image {
                        attr {
                            positionType(FlexPositionType.ABSOLUTE)
                            left(0f)
                            top(0f)
                            src(
                                page.me?.avatar?.takeIf { it.isNotBlank() }?.let {
                                    if (it.startsWith("http")) it else "${ChatRuntime.baseUrl}$it"
                                } ?: ""
                            )
                            width(56f)
                            height(56f)
                            borderRadius(28f)
                            resizeCover()
                            visibility(!page.me?.avatar.isNullOrBlank())
                        }
                    }
                }
                View {
                    attr {
                        flex(1f)
                        flexDirectionColumn()
                        marginLeft(14f)
                    }
                    Text {
                        attr {
                            text(page.me?.nickname ?: "未登录")
                            fontSize(18f)
                            fontWeightBold()
                            color(McColor.text)
                        }
                    }
                    Text {
                        attr {
                            text("@${page.me?.username ?: ""}")
                            fontSize(12f)
                            color(McColor.textSub)
                            marginTop(4f)
                        }
                    }
                }
                event {
                    click { page.openProfile() }
                }
            }
            infoRow("个人信息", "") { page.openProfile() }
            infoRow("登录设备", "") { page.openProfile() }
            infoRow("两步验证", "") { page.openProfile() }
            darkModeRow(page)
            infoRow("关于 ModernChat", "1.0.0") { page.showToast("ModernChat Mobile · Kuikly 多端") }
            View {
                attr {
                    height(48f)
                    borderRadius(10f)
                    backgroundColor(McColor.dangerSoft)
                    allCenter()
                    marginTop(16f)
                }
                Text {
                    attr {
                        text("退出登录")
                        fontSize(15f)
                        fontWeightMedium()
                        color(McColor.danger)
                    }
                }
                event { click { page.doLogout() } }
            }
        }
    }
}

    /** 导航栏：窄屏为底部三栏，宽屏为左侧竖向导航 */
    private fun ViewContainer<*, *>.bottomBar(page: HomePage) {
    View {
        attr {
            if (isWide(page.viewportWidth)) {
                width(88f)
                flexDirection(FlexDirection.COLUMN)
                paddingTop(12f)
            } else {
                height(58f)
                flexDirectionRow()
            }
            backgroundColor(McColor.card)
            boxShadow(McColor.shadowTopBar)
        }
        tabButton("消息", 0, page) { page.totalUnread() }
        tabButton("联系人", 1, page) { page.pendingFriendCount() }
        tabButton("我的", 2, page)
    }
}

private fun ViewContainer<*, *>.tabButton(
    label: String,
    index: Int,
    page: HomePage,
    badge: () -> Int = { 0 },
) {
    View {
        attr {
            if (isWide(page.viewportWidth)) {
                width(88f)
                height(64f)
                marginBottom(6f)
            } else {
                flex(1f)
                height(58f)
            }
            allCenter()
            flexDirectionColumn()
        }
        View {
            attr {
                width(if (isWide(page.viewportWidth)) 3f else 22f)
                height(if (isWide(page.viewportWidth)) 16f else 3f)
                borderRadius(2f)
                backgroundColor(if (page.tab == index) McColor.primary else Color(0x00000000))
            }
        }
        View {
            attr {
                flexDirectionRow()
                alignItemsCenter()
                marginTop(if (isWide(page.viewportWidth)) 6f else 5f)
            }
            Text {
                attr {
                    text(label)
                    fontSize(13f)
                    fontWeightMedium()
                    color(if (page.tab == index) McColor.primary else McColor.textSub)
                }
            }
            // 未读/待办角标
            View {
                attr {
                    height(14f)
                    minWidth(14f)
                    borderRadius(7f)
                    backgroundColor(McColor.danger)
                    paddingLeft(4f)
                    paddingRight(4f)
                    allCenter()
                    marginLeft(3f)
                    visibility(badge() > 0)
                }
                Text {
                    attr {
                        text(if (badge() > 99) "99+" else "${badge()}")
                        fontSize(9f)
                        color(Color.WHITE)
                    }
                }
            }
        }
        event { click { page.switchTab(index) } }
    }
}

/** 联系人条目：左侧标题 + 右侧说明 */
private fun ViewContainer<*, *>.contactsEntry(title: String, value: String, onClick: () -> Unit) {
    View {
        attr {
            height(52f)
            flexDirectionRow()
            alignItemsCenter()
            backgroundColor(McColor.card)
            borderRadius(12f)
            paddingLeft(14f)
            paddingRight(14f)
            marginBottom(8f)
        }
        Text {
            attr {
                text(title)
                fontSize(15f)
                color(McColor.text)
                flex(1f)
            }
        }
        Text {
            attr {
                text(value)
                fontSize(12f)
                color(McColor.textSub)
            }
        }
        event { click { onClick() } }
    }
}

/** 深色模式开关行（meTab 直接可达；Kuikly 无 Switch，两个 View 模拟开关） */
private fun ViewContainer<*, *>.darkModeRow(page: HomePage) {
    View {
        attr {
            height(52f)
            flexDirectionRow()
            alignItemsCenter()
            backgroundColor(McColor.card)
            borderRadius(12f)
            paddingLeft(16f)
            paddingRight(16f)
            marginBottom(8f)
        }
        Text {
            attr {
                text("深色模式")
                fontSize(15f)
                color(McColor.text)
                flex(1f)
            }
        }
        View {
            attr {
                width(48f)
                height(28f)
                borderRadius(14f)
                backgroundColor(if (page.darkMode) McColor.primary else McColor.divider)
                allCenter()
            }
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(if (page.darkMode) 24f else 4f)
                    top(3f)
                    width(22f)
                    height(22f)
                    borderRadius(11f)
                    backgroundColor(Color.WHITE)
                }
            }
            event {
                click { page.toggleDark() }
            }
        }
    }
}

private fun ViewContainer<*, *>.contactsHeader(title: String) {
    Text {
        attr {
            text(title)
            fontSize(12f)
            color(McColor.textHint)
            marginLeft(4f)
            marginTop(10f)
            marginBottom(6f)
        }
    }
}

/** 好友行（昵称 + 用户名 + 在线状态） */
private fun ViewContainer<*, *>.friendListRow(
    name: String,
    username: String,
    color: String,
    online: () -> Boolean,
    onClick: () -> Unit,
) {
    View {
        attr {
            height(60f)
            flexDirectionRow()
            alignItemsCenter()
            backgroundColor(McColor.card)
            borderRadius(12f)
            paddingLeft(12f)
            paddingRight(12f)
            marginBottom(6f)
        }
        View {
            attr {
                width(40f)
                height(40f)
            }
            mcAvatar(colorFromHex(color), name, 40f)
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    right(0f)
                    bottom(0f)
                    width(12f)
                    height(12f)
                    borderRadius(6f)
                    backgroundColor(McColor.card)
                    allCenter()
                    visibility(online())
                }
                View {
                    attr {
                        width(8f)
                        height(8f)
                        borderRadius(4f)
                        backgroundColor(McColor.online)
                    }
                }
            }
        }
        View {
            attr {
                flex(1f)
                flexDirectionColumn()
                marginLeft(12f)
            }
            Text {
                attr {
                    text(name)
                    fontSize(15f)
                    color(McColor.text)
                }
            }
            Text {
                attr {
                    val isOnline = online()
                    text("@$username · ${if (isOnline) "在线" else "离线"}")
                    fontSize(11f)
                    color(if (isOnline) McColor.online else McColor.textSub)
                    marginTop(3f)
                }
            }
        }
        event { click { onClick() } }
    }
}

/** 「我」页条目 */
private fun ViewContainer<*, *>.infoRow(title: String, value: String, onClick: () -> Unit) {
    View {
        attr {
            height(52f)
            flexDirectionRow()
            alignItemsCenter()
            backgroundColor(McColor.card)
            borderRadius(12f)
            paddingLeft(16f)
            paddingRight(16f)
            marginBottom(8f)
        }
        Text {
            attr {
                text(title)
                fontSize(15f)
                color(McColor.text)
                flex(1f)
            }
        }
        Text {
            attr {
                text(value)
                fontSize(12f)
                color(McColor.textHint)
                marginRight(6f)
            }
        }
        Text {
            attr {
                text("›")
                fontSize(16f)
                color(McColor.textHint)
            }
        }
        event { click { onClick() } }
    }
}

package com.modernchat.mobile.pages

import com.modernchat.mobile.data.model.ConversationDto
import com.modernchat.mobile.data.model.FriendItemDto
import com.modernchat.mobile.data.model.FriendRequestDto
import com.modernchat.mobile.data.model.UserDto
import com.modernchat.mobile.config.AppConfig
import com.modernchat.mobile.data.net.ApiException
import com.modernchat.mobile.util.runOnKuikly
import com.modernchat.mobile.runtime.ChatRuntime
import com.modernchat.mobile.storage.Prefs
import com.modernchat.mobile.ui.McColor
import com.modernchat.mobile.ui.colorFromHex
import com.modernchat.mobile.ui.mcAvatar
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
import com.tencent.kuikly.core.views.Input
import com.tencent.kuikly.core.views.List
import com.tencent.kuikly.core.views.Text
import com.tencent.kuikly.core.views.View

/**
 * 通讯录：好友列表 + 待处理申请 + 搜索添加 + 建群入口。
 * 接口与 docs/backend/API文档.md §4 对齐。
 *
 * 注意：body() 只执行一次，列表/申请/搜索区之间用 attr 级 visibility 显隐切换，
 * 顶栏标题与右侧按钮的文本也写在 attr 块里由 observable 驱动。
 */
@Page("Friends")
internal class FriendsPage : Pager() {

    internal val friends by observableList<FriendItemDto>()
    internal val requests by observableList<FriendRequestDto>()
    internal val results by observableList<UserDto>()

    internal var isAdding by observable(false)
    internal var keyword by observable("")
    internal var searching by observable(false)
    internal var error by observable("")
    internal var notice by observable("")
    /** 长按好友行弹出的操作面板目标 */
    internal var actionFriend by observable<UserDto?>(null)

    override fun created() {
        super.created()
        ChatRuntime.restoreFromPrefs()
        // 深色模式跟随（Theme.applyDark 重建色板）
        McColor.applyDark(Prefs.get(AppConfig.PREF_DARK_MODE) == "1")
        refresh()
    }

    override fun pageDidAppear() {
        super.pageDidAppear()
        refresh()
    }

    override fun body(): ViewBuilder {
        val ctx = this
        return {
            attr {
                backgroundColor(McColor.background)
                flexDirectionColumn()
            }

            // 顶栏：标题/右侧按钮文本放 attr 块内，由 isAdding 驱动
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
                        click {
                            if (ctx.isAdding) ctx.isAdding = false else ctx.close()
                        }
                    }
                }
                Text {
                    attr {
                        text(if (ctx.isAdding) "添加好友" else "通讯录")
                        fontSize(17f)
                        fontWeightMedium()
                        color(McColor.text)
                        flex(1f)
                    }
                }
                // 建群入口（文字按钮）
                Text {
                    attr {
                        text("群聊")
                        fontSize(14f)
                        color(McColor.primary)
                        marginLeft(14f)
                    }
                    event {
                        click { ctx.openGroupCreate() }
                    }
                }
                Text {
                    attr {
                        text(if (ctx.isAdding) "完成" else "添加")
                        fontSize(14f)
                        color(McColor.primary)
                    }
                    event {
                        click { ctx.isAdding = !ctx.isAdding }
                    }
                }
            }

            // 提示 / 错误条（attr 绑定显隐）
            View {
                attr {
                    marginLeft(12f)
                    marginRight(12f)
                    marginTop(8f)
                    height(if (ctx.error.isEmpty() && ctx.notice.isEmpty()) 0f else 40f)
                    visibility(ctx.error.isNotEmpty() || ctx.notice.isNotEmpty())
                    backgroundColor(if (ctx.error.isEmpty()) McColor.primarySoft else McColor.dangerSoft)
                    borderRadius(8f)
                    paddingLeft(if (ctx.error.isEmpty() && ctx.notice.isEmpty()) 0f else 10f)
                    flexDirectionRow()
                    alignItemsCenter()
                }
                Text {
                    attr {
                        text(
                            when {
                                ctx.error.isNotEmpty() -> ctx.error
                                ctx.notice.isNotEmpty() -> ctx.notice
                                else -> " "
                            }
                        )
                        fontSize(12f)
                        color(if (ctx.error.isEmpty()) McColor.primary else McColor.danger)
                    }
                }
            }

            // 添加模式：搜索 + 结果（visibility 切换，避免隐藏层拦截触摸）
            View {
                attr {
                    flex(1f)
                    flexDirectionColumn()
                    padding(12f)
                    visibility(ctx.isAdding)
                }
                Input {
                    attr {
                        height(44f)
                        fontSize(15f)
                        color(McColor.text)
                        placeholderColor(McColor.textHint)
                        backgroundColor(McColor.textField)
                        borderRadius(10f)
                        placeholder("按用户名或昵称搜索…")
                        marginBottom(12f)
                    }
                    event {
                        textDidChange { input ->
                            ctx.keyword = input.text
                            ctx.search()
                        }
                    }
                }
                Text {
                    attr {
                        text(if (ctx.searching) "搜索中…" else " ")
                        fontSize(12f)
                        color(McColor.textSub)
                        marginBottom(4f)
                    }
                }
                List {
                    attr { flex(1f) }
                    vfor({ ctx.results }) { user ->
                        searchResultRow(user, onAdd = { ctx.applyFriend(user) }, onBlock = { ctx.blockSearchResult(user) })
                    }
                }
            }

            // 列表模式：申请区块 + 群聊建群入口 + 好友列表（vfor 必须放在 List 容器里，事件才生效）
            List {
                attr {
                    flex(1f)
                    visibility(!ctx.isAdding)
                }
                // 待处理申请
                View {
                    attr {
                        height(36f)
                        paddingLeft(16f)
                        paddingTop(12f)
                        opacity(if (ctx.requests.isEmpty()) 0f else 1f)
                    }
                    Text {
                        attr {
                            text("待处理申请")
                            fontSize(13f)
                            fontWeightMedium()
                            color(McColor.textSub)
                        }
                    }
                }
                vfor({ ctx.requests }) { req ->
                    requestRow(req) { accept ->
                        ctx.handle(req, accept)
                    }
                }
                // 建群入口
                listEntryRow("群聊", "创建新群聊") { ctx.openGroupCreate() }
                // 好友列表
                View {
                    attr {
                        height(36f)
                        paddingLeft(16f)
                        paddingTop(12f)
                        opacity(if (ctx.friends.isEmpty()) 0f else 1f)
                    }
                    Text {
                        attr {
                            text("好友 · ${ctx.friends.size}")
                            fontSize(13f)
                            fontWeightMedium()
                            color(McColor.textSub)
                        }
                    }
                }
                vfor({ ctx.friends }) { item ->
                    friendRow(item.friend, onClick = { ctx.openFriendChat(item.friend) }, onLongPress = { ctx.actionFriend = item.friend })
                }
            }

            // 空态提示（列表为空时居中显示）
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(0f)
                    right(0f)
                    top(150f)
                    height(160f)
                    allCenter()
                    visibility(ctx.friends.isEmpty() && ctx.requests.isEmpty() && !ctx.isAdding)
                }
                Text {
                    attr {
                        text("还没有好友，点右上角「添加」搜索用户")
                        fontSize(13f)
                        color(McColor.textHint)
                    }
                }
            }

            // 长按好友行操作面板（绝对定位底部弹层，visibility 切换不占布局）
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(0f)
                    right(0f)
                    top(0f)
                    bottom(0f)
                    backgroundColor(Color(0x66000000))
                    justifyContentFlexEnd()
                    visibility(ctx.actionFriend != null)
                }
                event {
                    click { ctx.actionFriend = null }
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
                            text(ctx.actionFriend?.nickname ?: "")
                            fontSize(14f)
                            fontWeightMedium()
                            color(McColor.textSub)
                            marginBottom(12f)
                        }
                    }
                    sheetItem("发起单聊") { ctx.startSingleFromFriend(ctx.actionFriend!!) }
                    sheetItem("拉黑") { ctx.blockFriend(ctx.actionFriend!!) }
                    sheetItem("删除好友", danger = true) { ctx.deleteFriend(ctx.actionFriend!!) }
                    sheetItem("取消") { ctx.actionFriend = null }
                }
            }
        }
    }

    // ---- 行为 ----

    private fun refresh() {
        ChatRuntime.io {
            runCatching { ChatRuntime.loadFriends() }
                .onSuccess { list -> runOnKuikly { friends.diffUpdate(list) } }
                .onFailure { e -> runOnKuikly { showError(e) } }
        }
        ChatRuntime.io {
            runCatching { ChatRuntime.loadFriendRequests() }
                .onSuccess { list -> runOnKuikly { requests.diffUpdate(list) } }
                .onFailure { e -> runOnKuikly { showError(e) } }
        }
    }

    internal fun search() {
        val kw = keyword.trim()
        if (kw.isEmpty()) {
            searching = false
            runOnKuikly { results.clear() }
            return
        }
        searching = true
        ChatRuntime.io {
            runCatching { ChatRuntime.searchUsers(kw) }
                .onSuccess { list ->
                    runOnKuikly {
                        searching = false
                        results.diffUpdate(list)
                    }
                }
                .onFailure { e ->
                    runOnKuikly {
                        searching = false
                        showError(e)
                    }
                }
        }
    }

    internal fun applyFriend(user: UserDto) {
        ChatRuntime.io {
            runCatching { ChatRuntime.applyFriend(user.username) }
                .onSuccess {
                    runOnKuikly {
                        notice = "已向 ${user.nickname} 发送好友申请"
                        results.diffUpdate(results.toList().filterNot { it.id == user.id })
                    }
                }
                .onFailure { e -> runOnKuikly { showError(e) } }
        }
    }

    /** 搜索结果行「拉黑」：拉黑后从结果移除 */
    internal fun blockSearchResult(user: UserDto) {
        ChatRuntime.io {
            runCatching { ChatRuntime.blockUser(user.id) }
                .onSuccess {
                    runOnKuikly {
                        notice = "已拉黑 ${user.nickname}"
                        results.diffUpdate(results.toList().filterNot { it.id == user.id })
                    }
                }
                .onFailure { e -> runOnKuikly { showError(e) } }
        }
    }

    internal fun handle(req: FriendRequestDto, accept: Boolean) {
        McLog.i("FR", "handle request id=${req.id} accept=$accept")
        ChatRuntime.io {
            runCatching { ChatRuntime.handleFriend(req.id, accept) }
                .onSuccess {
                    runOnKuikly {
                        notice = if (accept) "已同意 ${req.from.nickname} 的好友申请" else "已拒绝"
                        requests.diffUpdate(requests.toList().filterNot { it.id == req.id })
                        ChatRuntime.io {
                            runCatching { ChatRuntime.loadFriends() }
                                .onSuccess { list -> runOnKuikly { friends.diffUpdate(list) } }
                        }
                    }
                }
                .onFailure { e ->
                    McLog.e("FR", "handle failed: ${e.message}")
                    runOnKuikly { showError(e) }
                }
        }
    }

    /** 点好友：已有单聊会话直接进聊天，否则提示（可长按发起单聊） */
    internal fun openFriendChat(friend: UserDto) {
        ChatRuntime.io {
            runCatching { ChatRuntime.loadConversations() }
                .onSuccess { list ->
                    runOnKuikly {
                        val conv = list.firstOrNull { it.type == 1 && it.peer?.id == friend.id }
                        if (conv != null) {
                            openChat(conv)
                        } else {
                            notice = "还没有与 ${friend.nickname} 的会话，可长按发起单聊"
                        }
                    }
                }
                .onFailure { e -> runOnKuikly { showError(e) } }
        }
    }

    /** 长按面板「发起单聊」：startSingle 成功后跳聊天页 */
    internal fun startSingleFromFriend(friend: UserDto) {
        actionFriend = null
        ChatRuntime.io {
            runCatching { ChatRuntime.startSingle(friend.id) }
                .onSuccess { conv -> runOnKuikly { openChat(conv) } }
                .onFailure { e -> runOnKuikly { showError(e) } }
        }
    }

    /** 长按面板「拉黑」：blockUser + 从好友列表移除 */
    internal fun blockFriend(friend: UserDto) {
        actionFriend = null
        ChatRuntime.io {
            runCatching { ChatRuntime.blockUser(friend.id) }
                .onSuccess {
                    runOnKuikly {
                        removeFriend(friend)
                        notice = "已拉黑 ${friend.nickname}"
                    }
                }
                .onFailure { e -> runOnKuikly { showError(e) } }
        }
    }

    /** 长按面板「删除好友」：deleteFriend + 移除 */
    internal fun deleteFriend(friend: UserDto) {
        actionFriend = null
        ChatRuntime.io {
            runCatching { ChatRuntime.deleteFriend(friend.id) }
                .onSuccess {
                    runOnKuikly {
                        removeFriend(friend)
                        notice = "已删除好友 ${friend.nickname}"
                    }
                }
                .onFailure { e -> runOnKuikly { showError(e) } }
        }
    }

    /** 从好友列表移除（本地乐观更新） */
    private fun removeFriend(friend: UserDto) {
        friends.diffUpdate(friends.toList().filterNot { it.friend.id == friend.id })
    }

    /** 打开聊天页（与 HomePage.openChat 相同的 pageData 参数） */
    private fun openChat(conv: ConversationDto) {
        val data = JSONObject()
        data.put("convId", conv.id.toInt())
        data.put("title", conv.displayName())
        data.put("convType", conv.type)
        data.put("memberCount", conv.memberCount)
        data.put("announcement", conv.announcement)
        // 未读分割线：服务端已读位置
        data.put("lastReadId", conv.lastReadMessageId.toInt())
        if (conv.peer != null) data.put("peerName", conv.peer.nickname)
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("Chat", data)
    }

    /** 建群入口：打开 GroupCreate 页 */
    internal fun openGroupCreate() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("GroupCreate", JSONObject())
    }

    private fun showError(e: Throwable) {
        error = (e as? ApiException)?.message ?: e.message ?: "操作失败"
    }

    private fun close() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).closePage()
    }
}

private fun ViewContainer<*, *>.friendRow(friend: UserDto, onClick: () -> Unit, onLongPress: () -> Unit) {
    View {
        attr {
            height(64f)
            flexDirectionRow()
            alignItemsCenter()
            backgroundColor(McColor.card)
            borderRadius(14f)
            boxShadow(McColor.shadowCard)
            padding(12f)
            marginLeft(12f)
            marginRight(12f)
            marginBottom(8f)
        }
        mcAvatar(colorFromHex(friend.avatarColor), friend.nickname, 44f)
        View {
            attr {
                flex(1f)
                flexDirectionColumn()
                marginLeft(12f)
            }
            Text {
                attr {
                    text(friend.nickname)
                    fontSize(16f)
                    fontWeightMedium()
                    color(McColor.text)
                }
            }
            Text {
                attr {
                    text("@${friend.username}")
                    fontSize(12f)
                    color(McColor.textSub)
                    marginTop(2f)
                }
            }
        }
        event {
            click { onClick() }
            longPress { onLongPress() }
        }
    }
}

private fun ViewContainer<*, *>.requestRow(req: FriendRequestDto, onHandle: (Boolean) -> Unit) {
    View {
        attr {
            height(64f)
            flexDirectionRow()
            alignItemsCenter()
            backgroundColor(McColor.card)
            borderRadius(14f)
            boxShadow(McColor.shadowCard)
            padding(12f)
            marginLeft(12f)
            marginRight(12f)
            marginBottom(8f)
        }
        mcAvatar(colorFromHex(req.from.avatarColor), req.from.nickname, 44f)
        View {
            attr {
                flex(1f)
                flexDirectionColumn()
                marginLeft(12f)
            }
            Text {
                attr {
                    text(req.from.nickname)
                    fontSize(16f)
                    fontWeightMedium()
                    color(McColor.text)
                }
            }
            Text {
                attr {
                    text("请求添加你为好友")
                    fontSize(12f)
                    color(McColor.textSub)
                    marginTop(2f)
                }
            }
        }
        View {
            attr {
                width(64f)
                height(34f)
                borderRadius(8f)
                backgroundColor(McColor.primary)
                allCenter()
            }
            Text {
                attr {
                    text("同意")
                    fontSize(13f)
                    fontWeightMedium()
                    color(Color.WHITE)
                }
            }
            event {
                click { onHandle(true) }
            }
        }
        View {
            attr {
                width(56f)
                height(34f)
                borderRadius(8f)
                backgroundColor(McColor.textField)
                allCenter()
                marginLeft(8f)
            }
            Text {
                attr {
                    text("拒绝")
                    fontSize(13f)
                    color(McColor.textSub)
                }
            }
            event {
                click { onHandle(false) }
            }
        }
    }
}

private fun ViewContainer<*, *>.searchResultRow(user: UserDto, onAdd: () -> Unit, onBlock: () -> Unit) {
    View {
        attr {
            height(64f)
            flexDirectionRow()
            alignItemsCenter()
            backgroundColor(McColor.card)
            borderRadius(14f)
            boxShadow(McColor.shadowCard)
            padding(12f)
            marginBottom(8f)
        }
        mcAvatar(colorFromHex(user.avatarColor), user.nickname, 44f)
        View {
            attr {
                flex(1f)
                flexDirectionColumn()
                marginLeft(12f)
            }
            Text {
                attr {
                    text(user.nickname)
                    fontSize(16f)
                    fontWeightMedium()
                    color(McColor.text)
                }
            }
            Text {
                attr {
                    text("@${user.username}")
                    fontSize(12f)
                    color(McColor.textSub)
                    marginTop(2f)
                }
            }
        }
        View {
            attr {
                width(64f)
                height(34f)
                borderRadius(8f)
                backgroundColor(McColor.primarySoft)
                allCenter()
            }
            Text {
                attr {
                    text("添加")
                    fontSize(13f)
                    fontWeightMedium()
                    color(McColor.primary)
                }
            }
            event {
                click { onAdd() }
            }
        }
        View {
            attr {
                width(56f)
                height(34f)
                borderRadius(8f)
                backgroundColor(McColor.dangerSoft)
                allCenter()
                marginLeft(8f)
            }
            Text {
                attr {
                    text("拉黑")
                    fontSize(13f)
                    fontWeightMedium()
                    color(McColor.danger)
                }
            }
            event {
                click { onBlock() }
            }
        }
    }
}

/** 列表条目行（建群入口等） */
private fun ViewContainer<*, *>.listEntryRow(title: String, value: String, onClick: () -> Unit) {
    View {
        attr {
            height(52f)
            flexDirectionRow()
            alignItemsCenter()
            backgroundColor(McColor.card)
            borderRadius(12f)
            paddingLeft(14f)
            paddingRight(14f)
            marginTop(10f)
            marginBottom(6f)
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

/** 底部弹层菜单项 */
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
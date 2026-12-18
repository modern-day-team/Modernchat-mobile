package com.modernchat.mobile.pages

import com.modernchat.mobile.data.crypto.E2eeCodec
import com.modernchat.mobile.data.model.ConversationDto
import com.modernchat.mobile.data.model.MessageDto
import com.modernchat.mobile.data.model.WsMessageFrame
import com.modernchat.mobile.data.model.ChatCardDto
import com.modernchat.mobile.data.model.ChatCardItemDto
import com.modernchat.mobile.data.model.SearchHitDto
import com.modernchat.mobile.data.model.encodeFileParam
import com.modernchat.mobile.data.model.parseFileContent
import com.modernchat.mobile.data.net.ApiClient
import com.modernchat.mobile.config.AppConfig
import com.modernchat.mobile.platform.FilePickerModule
import com.modernchat.mobile.platform.formatTimestamp
import com.modernchat.mobile.platform.newClientMsgId
import com.modernchat.mobile.util.runOnKuikly
import com.modernchat.mobile.runtime.ChatRuntime
import com.modernchat.mobile.storage.ChatCache
import com.modernchat.mobile.storage.Prefs
import com.modernchat.mobile.ui.McColor
import com.modernchat.mobile.ui.colorFromHex
import com.modernchat.mobile.ui.isWide
import com.modernchat.mobile.ui.mcAvatar
import com.modernchat.mobile.ui.mcTopBar
import com.modernchat.mobile.ui.primaryGradient
import com.modernchat.mobile.ui.centeredPadding
import com.tencent.kuikly.core.annotations.Page
import com.tencent.kuikly.core.base.Color
import com.tencent.kuikly.core.base.ColorStop
import com.tencent.kuikly.core.base.Direction
import com.tencent.kuikly.core.base.ViewBuilder
import com.tencent.kuikly.core.base.ViewContainer
import com.tencent.kuikly.core.base.ViewRef
import com.tencent.kuikly.core.base.event.layoutFrameDidChange
import com.tencent.kuikly.core.directives.vfor
import com.tencent.kuikly.core.layout.FlexDirection
import com.tencent.kuikly.core.layout.FlexPositionType
import com.modernchat.mobile.util.McLog
import com.tencent.kuikly.core.module.RouterModule
import com.tencent.kuikly.core.pager.Pager
import com.tencent.kuikly.core.reactive.handler.observable
import com.tencent.kuikly.core.reactive.handler.observableList
import com.tencent.kuikly.core.timer.setTimeout
import com.tencent.kuikly.core.views.Input
import com.tencent.kuikly.core.views.InputView
import com.tencent.kuikly.core.views.Image
import com.tencent.kuikly.core.views.List
import com.tencent.kuikly.core.views.ListView
import com.tencent.kuikly.core.views.Text
import com.tencent.kuikly.core.views.View
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/** 表情面板常用 emoji 网格 */
private val EMOJIS = listOf(
    "😀", "😁", "😂", "🤣", "😊", "😍", "😘", "😎",
    "🤔", "😴", "😭", "😡", "👍", "👏", "🙏", "💪",
    "🎉", "❤️", "💔", "🌹", "🔥", "✨", "⭐", "🐶",
    "🐱", "🍔", "☕", "🍺", "🎮", "💰",
)

/**
 * 聊天页：REST 拉历史 + WS 收发（文本 MVP）。
 *
 * pageData: convId(Int)、title(String)
 */
@Page("Chat")
internal class ChatPage : Pager() {

    internal var convId by observable(0L)
    internal var title by observable("")
    internal var myId by observable(0L)
    /** 单聊对端 id 与在线状态（来自 WS presence 帧） */
    internal var peerId by observable(0L)
    internal var peerOnline by observable(false)
    /** 页面宽度（响应式布局）与附件面板开关 */
    internal var viewportWidth by observable(0f)
    internal var showAttachSheet by observable(false)
    internal var input by observable("")
    internal var hasMore by observable(false)
    internal var loadingMore by observable(false)
    internal var error by observable("")
    internal var notice by observable("")
    internal var typingText by observable("")
    internal var replyTarget by observable<MessageDto?>(null)
    internal var editing by observable<MessageDto?>(null)
    internal var actionTarget by observable<MessageDto?>(null)

    // 群能力
    internal var convType by observable(1)
    internal var memberCount by observable(0)
    internal var announcement by observable("")
    internal var announcementExpanded by observable(false)
    internal var showMembers by observable(false)
    internal var showMentionPicker by observable(false)
    internal var recording by observable(false)
    /** 是否跟随最新消息（用户上滑后置 false，发送/收到新消息时置 true） */
    internal var stickBottom by observable(true)

    /** 待转发的消息 + 转发目标会话选择器 */
    internal var forwardTarget by observable<MessageDto?>(null)
    internal var showForwardPicker by observable(false)
    internal val forwardConvs by observableList<ConversationDto>()
    private val atUserIds = mutableListOf<Long>()
    /** E2EE 密文原文备份（key=id:/cid:），缓存落盘时还原成密文，避免明文写 SQLite */
    private val cipherBackup = mutableMapOf<String, String>()

    internal val messages by observableList<MessageDto>()
    internal val failedIds by observableList<String>()
    internal val members by observableList<com.modernchat.mobile.data.model.ConversationMemberDto>()
    internal val favoriteIds by observableList<Long>()
    internal val selectedIds by observableList<Long>()

    // 未读分割线
    internal var lastReadId by observable(0L)
    internal var firstUnreadId by observable(0L)

    // 群管理
    internal var convOwnerId by observable(0L)
    internal var muteAll by observable(false)

    // 表情面板 / 会话内搜索 / 多选
    internal var showEmojiPanel by observable(false)
    internal var showSearchPanel by observable(false)
    internal var searchKw by observable("")
    internal var searching by observable(false)
    internal val searchResults by observableList<SearchHitDto>()
    internal var multiSelect by observable(false)

    // 成员操作 / 输入弹层
    internal var memberActionTarget by observable<com.modernchat.mobile.data.model.ConversationMemberDto?>(null)
    internal var showRenameInput by observable(false)
    internal var renameValue by observable("")
    internal var showMuteInput by observable(false)
    internal var muteMinutes by observable("")
    internal var muteTargetUserId by observable(0L)
    internal var showReportInput by observable(false)
    internal var reportReason by observable("")
    internal var reportTargetId by observable(0L)
    internal var showConfirm by observable(false)
    internal var confirmText by observable("")
    internal var confirmAction by observable<(() -> Unit)?>(null)

    private var lastTypingAt = 0L

    internal var inputRef: ViewRef<InputView>? = null
    internal var listRef: ViewRef<ListView<*, *>>? = null

    private val frameListener: (JsonObject) -> Unit = { frame ->
        runOnKuikly {
            when (frame["type"]?.jsonPrimitive?.content) {
                "message" -> onIncomingMessage(frame)
                "error" -> onErrorFrame(frame)
                "recall" -> onRecallFrame(frame)
                "message_update" -> onUpdateFrame(frame)
                "reaction" -> onReactionFrame(frame)
                "typing" -> onTypingFrame(frame)
                "e2ee_state" -> onE2eeStateFrame(frame)
                "user_change" -> onUserChangeFrame(frame)
                "message_admin_deleted" -> onAdminDeletedFrame(frame)
                "presence" -> onPresenceFrame(frame)
                else -> Unit
            }
        }
    }

    private fun onPresenceFrame(frame: JsonObject) {
        val uid = frame["userId"]?.jsonPrimitive?.content?.toLongOrNull() ?: return
        if (uid != peerId) return
        peerOnline = frame["online"]?.jsonPrimitive?.content == "true"
    }

    override fun created() {
        super.created()
        viewportWidth = pagerData.pageViewWidth
        // H5 整页跳转后内存状态会重置，这里从 Prefs 恢复会话；Android 已登录时为空操作
        ChatRuntime.restoreFromPrefs()
        if (ChatRuntime.loggedIn) ChatRuntime.connect()
        // 深色模式跟随（Theme.applyDark 重建色板）
        McColor.applyDark(Prefs.get(AppConfig.PREF_DARK_MODE) == "1")
        convId = pageData.params.optInt("convId", 0).toLong()
        title = pageData.params.optString("title", "会话")
        convType = pageData.params.optInt("convType", 1)
        memberCount = pageData.params.optInt("memberCount", 0)
        announcement = pageData.params.optString("announcement", "")
        lastReadId = pageData.params.optInt("lastReadId", 0).toLong()
        myId = ChatRuntime.me?.id ?: 0L
        peerId = pageData.params.optInt("peerId", 0).toLong()
        if (peerId > 0) peerOnline = ChatRuntime.isOnline(peerId)
        // 记录当前会话，主界面据此判断是否弹新消息通知
        ChatRuntime.activeConvId = convId
        ChatRuntime.addFrameListener(frameListener)
        // 拉会话详情（群主 / 全员禁言状态 / 单聊对端在线状态）
        ChatRuntime.io {
            runCatching { ChatRuntime.loadConversations() }
                .onSuccess { list ->
                    runOnKuikly {
                        list.firstOrNull { it.id == convId }?.let {
                            convOwnerId = it.ownerId ?: 0L
                            muteAll = it.muteAll
                            if (peerId <= 0 && it.peer != null) {
                                peerId = it.peer.id
                                peerOnline = ChatRuntime.isOnline(it.peer.id)
                            }
                        }
                    }
                }
                .onFailure { e -> McLog.e("MC", "load conversation detail failed: ${e.message}") }
        }
    }

    override fun createExternalModules(): Map<String, com.tencent.kuikly.core.module.Module> {
        registerModule(
            com.modernchat.mobile.platform.ImagePickerModule.MODULE_NAME,
            object : com.tencent.kuikly.core.pager.IModuleCreator {
                override fun createModule(): com.tencent.kuikly.core.module.Module =
                    com.modernchat.mobile.platform.ImagePickerModule()
            },
        )
        registerModule(
            com.modernchat.mobile.platform.MediaModule.MODULE_NAME,
            object : com.tencent.kuikly.core.pager.IModuleCreator {
                override fun createModule(): com.tencent.kuikly.core.module.Module =
                    com.modernchat.mobile.platform.MediaModule()
            },
        )
        registerModule(
            FilePickerModule.MODULE_NAME,
            object : com.tencent.kuikly.core.pager.IModuleCreator {
                override fun createModule(): com.tencent.kuikly.core.module.Module = FilePickerModule()
            },
        )
        return super.createExternalModules() ?: mutableMapOf()
    }

    override fun viewDidLoad() {
        super.viewDidLoad()
        // 恢复草稿（body 已构建，inputRef 可用，同步到 Input 视图）
        val draft = Prefs.get("mc_draft_${convId}")
        if (draft.isNotEmpty()) {
            input = draft
            inputRef?.view?.setText(draft)
        }
        loadCachedMessages()
        loadLatest()
        loadFavorites()
    }

    override fun pageWillDestroy() {
        super.pageWillDestroy()
        ChatRuntime.removeFrameListener(frameListener)
        if (ChatRuntime.activeConvId == convId) ChatRuntime.activeConvId = 0L
        persistMessages()
        saveDraft()
    }

    override fun body(): ViewBuilder {
        val ctx = this
        return {
            attr {
                backgroundColor(McColor.background)
                flexDirectionColumn()
            }
            event {
                layoutFrameDidChange { frame ->
                    if (frame.width > 0f && frame.width != ctx.viewportWidth) {
                        ctx.viewportWidth = frame.width
                    }
                }
            }

            val memberAction: (() -> Unit)? = if (ctx.convType == 2) {
                { ctx.openMembers() }
            } else {
                null
            }
            mcTopBar(
                title = ctx.title,
                subtitle = {
                    when {
                        ctx.convType != 1 -> ""
                        ctx.peerOnline -> "在线"
                        else -> "离线"
                    }
                },
                showBack = true,
                onBack = { ctx.close() },
                rightText = if (ctx.convType == 2) "成员" else "",
                onRight = memberAction,
                rightText2 = "查找",
                onRight2 = { ctx.openSearchPanel() },
            )

            // 群公告条（点击展开/收起；无公告时高度归零）
            View {
                attr {
                    height(if (ctx.announcement.isEmpty()) 0f else 34f)
                    visibility(ctx.announcement.isNotEmpty())
                    marginLeft(if (ctx.announcement.isEmpty()) 0f else 12f)
                    marginRight(if (ctx.announcement.isEmpty()) 0f else 12f)
                    marginTop(if (ctx.announcement.isEmpty()) 0f else 8f)
                    backgroundColor(McColor.primarySoft)
                    borderRadius(8f)
                    paddingLeft(10f)
                    paddingRight(10f)
                    flexDirectionRow()
                    alignItemsCenter()
                }
                event {
                    click { ctx.announcementExpanded = !ctx.announcementExpanded }
                }
                Text {
                    attr {
                        text("公告")
                        fontSize(11f)
                        fontWeightMedium()
                        color(McColor.primary)
                        marginRight(6f)
                    }
                }
                Text {
                    attr {
                        text(ctx.announcement)
                        fontSize(12f)
                        color(McColor.primary)
                        flex(1f)
                        lines(if (ctx.announcementExpanded) 10 else 1)
                        textOverFlowTail()
                    }
                }
            }

            // 错误提示条：空时高度归零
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

            List {
                ref { ctx.listRef = it }
                event {
                    // 用户手动上滑后不再强制吸底
                    dragBegin { ctx.stickBottom = false }
                    // 懒布局下内容高度晚于数据更新，高度变化时再贴到底部
                    contentSizeChanged { _, _ ->
                        if (ctx.stickBottom) ctx.scrollToBottomNow()
                    }
                }
                attr {
                    flex(1f)
                    paddingLeft(centeredPadding(ctx.viewportWidth))
                    paddingRight(centeredPadding(ctx.viewportWidth))
                    paddingTop(4f)
                    paddingBottom(20f)
                }

                // 加载更早消息：没有更多时用透明度隐藏，保留 attr 级绑定
                View {
                    attr {
                        height(if (ctx.hasMore) 32f else 0f)
                        visibility(ctx.hasMore)
                        allCenter()
                    }
                    Text {
                        attr {
                            text(if (ctx.loadingMore) "加载中…" else "加载更早消息")
                            fontSize(12f)
                            color(McColor.primary)
                        }
                    }
                    event {
                        click { ctx.loadMore() }
                    }
                }

                vfor({ ctx.messages }) { msg ->
                    chatMessageRow(
                        msg = msg,
                        mine = msg.senderKind != "agent" && (msg.senderId == ctx.myId || msg.isPending()),
                        failed = { ctx.failedIds.contains(msg.clientMsgId) },
                        favorited = { ctx.favoriteIds.contains(msg.id) },
                        showUnreadDivider = msg.id == ctx.firstUnreadId && msg.id > 0,
                        multiSelect = ctx.multiSelect,
                        selected = { ctx.selectedIds.contains(msg.id) },
                        onLongPress = {
                            if (ctx.multiSelect) ctx.toggleSelect(msg.id) else ctx.actionTarget = msg
                        },
                        onToggleSelect = { ctx.toggleSelect(msg.id) },
                        onMedia = { ctx.handleMediaTap(msg) },
                        onRetry = { ctx.retrySend(msg) },
                    )
                }
            }

            // 回到底部（用户上滑查看历史时显示）
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    right(16f)
                    bottom(84f)
                    width(42f)
                    height(42f)
                    borderRadius(21f)
                    backgroundColor(McColor.card)
                    boxShadow(McColor.shadowCard)
                    allCenter()
                    visibility(!ctx.stickBottom)
                }
                Text {
                    attr {
                        text("↓")
                        fontSize(18f)
                        fontWeightMedium()
                        color(McColor.primary)
                    }
                }
                event {
                    click { ctx.scrollToBottom() }
                }
            }

            // 对方正在输入
            Text {
                attr {
                    text(ctx.typingText)
                    fontSize(11f)
                    color(McColor.textHint)
                    marginLeft(16f)
                    height(if (ctx.typingText.isEmpty()) 0f else 18f)
                }
            }

            chatInputBar(ctx)

            // 附件面板（图片 / 文件 / 语音 / 表情）
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(0f)
                    right(0f)
                    top(0f)
                    bottom(0f)
                    backgroundColor(Color(0x66000000))
                    justifyContentFlexEnd()
                    visibility(ctx.showAttachSheet)
                }
                event { click { ctx.showAttachSheet = false } }
                View {
                    attr {
                        backgroundColor(McColor.card)
                        borderRadius(20f, 20f, 0f, 0f)
                        padding(16f)
                        flexDirectionColumn()
                    }
                    Text {
                        attr {
                            text("发送内容")
                            fontSize(14f)
                            fontWeightMedium()
                            color(McColor.textSub)
                            marginBottom(12f)
                        }
                    }
                    View {
                        attr {
                            flexDirectionRow()
                            justifyContentSpaceBetween()
                            marginBottom(12f)
                        }
                        attachOption("图片", "选择相册图片") {
                            ctx.showAttachSheet = false
                            ctx.sendImage()
                        }
                        attachOption("文件", "发送任意文件") {
                            ctx.showAttachSheet = false
                            ctx.sendFile()
                        }
                        attachOption("语音", "录制语音") {
                            ctx.showAttachSheet = false
                            ctx.toggleRecord()
                        }
                        attachOption("表情", "常用表情") {
                            ctx.showAttachSheet = false
                            ctx.showEmojiPanel = true
                        }
                    }
                    actionMenuItem("取消") { ctx.showAttachSheet = false }
                }
            }

            // 长按消息操作层（遮罩 + 底部卡片）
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
                    // 表情回应行
                    View {
                        attr {
                            flexDirectionRow()
                            justifyContentSpaceBetween()
                            marginBottom(16f)
                        }
                        for (emoji in listOf("👍", "❤️", "😂", "😮", "😢", "🎉")) {
                            View {
                                attr {
                                    padding(8f)
                                }
                                Text {
                                    attr {
                                        text(emoji)
                                        fontSize(26f)
                                    }
                                }
                                event {
                                    click { ctx.actionTarget?.let { ctx.doReaction(it, emoji) } }
                                }
                            }
                        }
                    }
                    // 操作按钮
                    actionMenuItem("收藏") { ctx.toggleFavorite() }
                    actionMenuItem("多选") { ctx.enterMultiSelect() }
                    actionMenuItem("回复") { ctx.replyTarget = ctx.actionTarget; ctx.actionTarget = null }
                    actionMenuItem("转发") { ctx.openForwardPicker() }
                    actionMenuItem("编辑") {
                        val target = ctx.actionTarget
                        if (target != null && !target.isPending() && target.msgType == "text" && target.senderId == ctx.myId) {
                            ctx.editing = target
                            ctx.input = target.content
                            ctx.inputRef?.view?.setText(target.content)
                        }
                        ctx.actionTarget = null
                    }
                    actionMenuItem("撤回", danger = true) {
                        val target = ctx.actionTarget
                        if (target != null && !target.isPending() && target.senderId == ctx.myId) {
                            ctx.doRecall(target)
                        }
                        ctx.actionTarget = null
                    }
                    actionMenuItem("举报") { ctx.openReportInput() }
                    actionMenuItem("仅自己删除", danger = true) { ctx.deleteForMe() }
                    actionMenuItem("清空聊天记录", danger = true) { ctx.confirmClearHistory() }
                    actionMenuItem("取消", danger = false) { ctx.actionTarget = null }
                }
            }

            // 转发目标会话选择器
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(0f)
                    right(0f)
                    top(0f)
                    bottom(0f)
                    backgroundColor(Color(0x66000000))
                    justifyContentFlexEnd()
                    visibility(ctx.showForwardPicker)
                }
                event {
                    click { ctx.showForwardPicker = false; ctx.forwardTarget = null }
                }
                View {
                    attr {
                        height(460f)
                        backgroundColor(McColor.card)
                        borderRadius(20f, 20f, 0f, 0f)
                        padding(16f)
                        flexDirectionColumn()
                    }
                    View {
                        attr {
                            flexDirectionRow()
                            alignItemsCenter()
                            marginBottom(12f)
                        }
                        Text {
                            attr {
                                text("转发到")
                                fontSize(16f)
                                fontWeightBold()
                                color(McColor.text)
                                flex(1f)
                            }
                        }
                        Text {
                            attr {
                                text("关闭")
                                fontSize(14f)
                                color(McColor.primary)
                            }
                            event {
                                click { ctx.showForwardPicker = false; ctx.forwardTarget = null }
                            }
                        }
                    }
                    List {
                        attr {
                            flex(1f)
                        }
                        vfor({ ctx.forwardConvs }) { conv ->
                            View {
                                attr {
                                    height(60f)
                                    flexDirectionRow()
                                    alignItemsCenter()
                                    borderRadius(12f)
                                    marginBottom(6f)
                                    paddingLeft(4f)
                                }
                                mcAvatar(colorFromHex(conv.displayColor()), conv.displayName(), 40f)
                                View {
                                    attr {
                                        flex(1f)
                                        flexDirectionColumn()
                                        marginLeft(12f)
                                    }
                                    Text {
                                        attr {
                                            text(conv.displayName())
                                            fontSize(15f)
                                            color(McColor.text)
                                            lines(1)
                                            textOverFlowTail()
                                        }
                                    }
                                    Text {
                                        attr {
                                            text(conv.previewText())
                                            fontSize(12f)
                                            color(McColor.textHint)
                                            marginTop(3f)
                                            lines(1)
                                            textOverFlowTail()
                                        }
                                    }
                                }
                                event {
                                    click { ctx.doForward(conv) }
                                }
                            }
                        }
                    }
                }
            }

            // 群成员弹层
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(0f)
                    right(0f)
                    top(0f)
                    bottom(0f)
                    backgroundColor(Color(0x66000000))
                    justifyContentFlexEnd()
                    visibility(ctx.showMembers)
                }
                event {
                    click { ctx.showMembers = false }
                }
                View {
                    attr {
                        height(460f)
                        backgroundColor(McColor.card)
                        borderRadius(20f, 20f, 0f, 0f)
                        padding(16f)
                        flexDirectionColumn()
                    }
                    View {
                        attr {
                            flexDirectionRow()
                            alignItemsCenter()
                            marginBottom(12f)
                        }
                        Text {
                            attr {
                                text("群成员 (${ctx.memberCount})")
                                fontSize(16f)
                                fontWeightBold()
                                color(McColor.text)
                                flex(1f)
                            }
                        }
                        Text {
                            attr {
                                text("关闭")
                                fontSize(14f)
                                color(McColor.primary)
                            }
                            event {
                                click { ctx.showMembers = false }
                            }
                        }
                    }
                    List {
                        attr { flex(1f) }
                        vfor({ ctx.members }) { m ->
                            memberRow(m, onLongPress = { ctx.memberActionTarget = m })
                        }
                    }
                }
            }

            // @ 提醒成员选择器
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(0f)
                    right(0f)
                    top(0f)
                    bottom(0f)
                    backgroundColor(Color(0x66000000))
                    justifyContentFlexEnd()
                    visibility(ctx.showMentionPicker)
                }
                event {
                    click { ctx.showMentionPicker = false }
                }
                View {
                    attr {
                        height(420f)
                        backgroundColor(McColor.card)
                        borderRadius(20f, 20f, 0f, 0f)
                        padding(16f)
                        flexDirectionColumn()
                    }
                    View {
                        attr {
                            flexDirectionRow()
                            alignItemsCenter()
                            marginBottom(12f)
                        }
                        Text {
                            attr {
                                text("选择要 @ 的成员")
                                fontSize(16f)
                                fontWeightBold()
                                color(McColor.text)
                                flex(1f)
                            }
                        }
                        Text {
                            attr {
                                text("关闭")
                                fontSize(14f)
                                color(McColor.primary)
                            }
                            event {
                                click { ctx.showMentionPicker = false }
                            }
                        }
                    }
                    List {
                        attr { flex(1f) }
                        vfor({ ctx.members }) { m ->
                            memberRow(m) { ctx.pickMention(m) }
                        }
                    }
                }
            }

            // 表情面板（底部弹层）
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(0f)
                    right(0f)
                    top(0f)
                    bottom(0f)
                    backgroundColor(Color(0x66000000))
                    visibility(ctx.showEmojiPanel)
                }
                event {
                    click { ctx.showEmojiPanel = false }
                }
                View {
                    attr {
                        positionType(FlexPositionType.ABSOLUTE)
                        left(0f)
                        right(0f)
                        bottom(0f)
                        height(380f)
                        backgroundColor(McColor.card)
                        borderRadius(20f, 20f, 0f, 0f)
                        padding(16f)
                        flexDirectionColumn()
                    }
                    View {
                        attr {
                            flexDirectionRow()
                            alignItemsCenter()
                            marginBottom(12f)
                        }
                        Text {
                            attr {
                                text("表情")
                                fontSize(16f)
                                fontWeightBold()
                                color(McColor.text)
                                flex(1f)
                            }
                        }
                        Text {
                            attr {
                                text("关闭")
                                fontSize(14f)
                                color(McColor.primary)
                            }
                            event {
                                click { ctx.showEmojiPanel = false }
                            }
                        }
                    }
                    for (row in EMOJIS.chunked(7)) {
                        View {
                            attr {
                                flexDirectionRow()
                                marginBottom(8f)
                            }
                            for (e in row) {
                                View {
                                    attr {
                                        flex(1f)
                                        allCenter()
                                        padding(6f)
                                    }
                                    Text {
                                        attr {
                                            text(e)
                                            fontSize(24f)
                                        }
                                    }
                                    event {
                                        click { ctx.appendEmoji(e) }
                                    }
                                }
                            }
                        }
                    }
                    View {
                        attr {
                            height(44f)
                            marginTop(8f)
                            borderRadius(10f)
                            backgroundColor(McColor.primarySoft)
                            allCenter()
                        }
                        Text {
                            attr {
                                text("表情消息（选图发送）")
                                fontSize(14f)
                                color(McColor.primary)
                            }
                        }
                        event {
                            click { ctx.showEmojiPanel = false; ctx.sendSticker() }
                        }
                    }
                }
            }

            // 会话内搜索面板（底部弹层）
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(0f)
                    right(0f)
                    top(0f)
                    bottom(0f)
                    backgroundColor(Color(0x66000000))
                    visibility(ctx.showSearchPanel)
                }
                event {
                    click { ctx.showSearchPanel = false }
                }
                View {
                    attr {
                        positionType(FlexPositionType.ABSOLUTE)
                        left(0f)
                        right(0f)
                        bottom(0f)
                        height(440f)
                        backgroundColor(McColor.card)
                        borderRadius(20f, 20f, 0f, 0f)
                        padding(16f)
                        flexDirectionColumn()
                    }
                    View {
                        attr {
                            flexDirectionRow()
                            alignItemsCenter()
                            marginBottom(12f)
                        }
                        Text {
                            attr {
                                text("查找消息")
                                fontSize(16f)
                                fontWeightBold()
                                color(McColor.text)
                                flex(1f)
                            }
                        }
                        Text {
                            attr {
                                text("关闭")
                                fontSize(14f)
                                color(McColor.primary)
                            }
                            event {
                                click { ctx.showSearchPanel = false }
                            }
                        }
                    }
                    View {
                        attr {
                            flexDirectionRow()
                            marginBottom(8f)
                        }
                        Input {
                            attr {
                                flex(1f)
                                height(40f)
                                fontSize(15f)
                                color(McColor.text)
                                placeholderColor(McColor.textHint)
                                backgroundColor(McColor.textField)
                                borderRadius(20f)
                                placeholder("输入关键词")
                            }
                            event {
                                textDidChange { ctx.onSearchInput(it.text) }
                            }
                        }
                        View {
                            attr {
                                width(64f)
                                height(40f)
                                borderRadius(20f)
                                backgroundLinearGradient(Direction.TO_BOTTOM, *primaryGradient)
                                allCenter()
                                marginLeft(8f)
                            }
                            Text {
                                attr {
                                    text("搜索")
                                    fontSize(14f)
                                    color(Color.WHITE)
                                }
                            }
                            event {
                                click { ctx.doSearch() }
                            }
                        }
                    }
                    Text {
                        attr {
                            text(if (ctx.searching) "搜索中…" else "")
                            fontSize(12f)
                            color(McColor.textHint)
                            height(if (ctx.searching) 20f else 0f)
                        }
                    }
                    List {
                        attr {
                            flex(1f)
                        }
                        vfor({ ctx.searchResults }) { hit ->
                            View {
                                attr {
                                    height(64f)
                                    flexDirectionRow()
                                    alignItemsCenter()
                                    borderRadius(12f)
                                    marginBottom(6f)
                                    paddingLeft(8f)
                                }
                                mcAvatar(colorFromHex("#3B7BF6"), hit.senderNickname.ifEmpty { "?" }, 36f)
                                View {
                                    attr {
                                        flex(1f)
                                        flexDirectionColumn()
                                        marginLeft(10f)
                                    }
                                    Text {
                                        attr {
                                            text(hit.senderNickname)
                                            fontSize(13f)
                                            color(McColor.text)
                                            lines(1)
                                        }
                            }
                                    Text {
                                        attr {
                                            text(hit.content.take(40))
                                            fontSize(12f)
                                            color(McColor.textSub)
                                            lines(1)
                                        }
                                    }
                                }
                                Text {
                                    attr {
                                        text(formatTimestamp(hit.createdAt))
                                        fontSize(10f)
                                        color(McColor.textHint)
                                    }
                                }
                                event {
                                    click { ctx.locateSearchHit(hit) }
                                }
                            }
                        }
                    }
                }
            }

            // 多选：顶部条
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(0f)
                    right(0f)
                    top(0f)
                    height(56f)
                    backgroundColor(McColor.card)
                    flexDirectionRow()
                    alignItemsCenter()
                    paddingLeft(16f)
                    paddingRight(16f)
                    visibility(ctx.multiSelect)
                }
                Text {
                    attr {
                        text("已选 ${ctx.selectedIds.size} 项")
                        fontSize(16f)
                        fontWeightBold()
                        color(McColor.text)
                        flex(1f)
                    }
                }
                Text {
                    attr {
                        text("取消")
                        fontSize(14f)
                        color(McColor.primary)
                    }
                    event {
                        click { ctx.exitMultiSelect() }
                    }
                }
            }

            // 多选：底部合并转发条
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(0f)
                    right(0f)
                    bottom(0f)
                    height(56f)
                    backgroundColor(McColor.card)
                    flexDirectionRow()
                    alignItemsCenter()
                    padding(8f)
                    visibility(ctx.multiSelect)
                }
                View {
                    attr {
                        flex(1f)
                        height(40f)
                        borderRadius(20f)
                        backgroundLinearGradient(Direction.TO_BOTTOM, *primaryGradient)
                        allCenter()
                    }
                    Text {
                        attr {
                            text("合并转发")
                            fontSize(14f)
                            color(Color.WHITE)
                        }
                    }
                    event {
                        click { ctx.doMergeForward() }
                    }
                }
            }

            // 成员操作弹层
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(0f)
                    right(0f)
                    top(0f)
                    bottom(0f)
                    backgroundColor(Color(0x66000000))
                    justifyContentFlexEnd()
                    visibility(ctx.memberActionTarget != null)
                }
                event {
                    click { ctx.memberActionTarget = null }
                }
                View {
                    attr {
                        height(320f)
                        backgroundColor(McColor.card)
                        borderRadius(20f, 20f, 0f, 0f)
                        padding(16f)
                        flexDirectionColumn()
                    }
                    Text {
                        attr {
                            text(ctx.memberActionTarget?.user?.nickname?.ifEmpty { "成员" } ?: "成员")
                            fontSize(15f)
                            fontWeightBold()
                            color(McColor.text)
                            marginBottom(12f)
                        }
                    }
                    View {
                        attr {
                            height(46f)
                            borderRadius(10f)
                            backgroundColor(McColor.textField)
                            allCenter()
                            marginBottom(8f)
                            visibility(ctx.memberActionTarget?.role == "member" && ctx.canManage())
                        }
                        Text {
                            attr {
                                text("设为管理员")
                                fontSize(15f)
                                color(McColor.text)
                            }
                        }
                        event {
                            click { ctx.setMemberAdmin(true) }
                        }
                    }
                    View {
                        attr {
                            height(46f)
                            borderRadius(10f)
                            backgroundColor(McColor.textField)
                            allCenter()
                            marginBottom(8f)
                            visibility(ctx.memberActionTarget?.role == "admin" && ctx.canManage())
                        }
                        Text {
                            attr {
                                text("取消管理员")
                                fontSize(15f)
                                color(McColor.text)
                            }
                        }
                        event {
                            click { ctx.setMemberAdmin(false) }
                        }
                    }
                    View {
                        attr {
                            height(46f)
                            borderRadius(10f)
                            backgroundColor(McColor.textField)
                            allCenter()
                            marginBottom(8f)
                            visibility(ctx.memberActionTarget?.mutedUntil != null && ctx.canManage())
                        }
                        Text {
                            attr {
                                text("解除禁言")
                                fontSize(15f)
                                color(McColor.text)
                            }
                        }
                        event {
                            click { ctx.unmuteMember() }
                        }
                    }
                    View {
                        attr {
                            height(46f)
                            borderRadius(10f)
                            backgroundColor(McColor.textField)
                            allCenter()
                            marginBottom(8f)
                            visibility(ctx.memberActionTarget?.role != "owner" && ctx.canManage())
                        }
                        Text {
                            attr {
                                text("禁言")
                                fontSize(15f)
                                color(McColor.text)
                            }
                        }
                        event {
                            click { ctx.openMuteInput() }
                        }
                    }
                    View {
                attr {
                            height(46f)
                            borderRadius(10f)
                            backgroundColor(McColor.textField)
                            allCenter()
                            marginBottom(8f)
                            visibility(ctx.memberActionTarget?.role != "owner" && ctx.myId == ctx.convOwnerId && ctx.canManage())
                        }
                        Text {
                            attr {
                                text("转让群主")
                                fontSize(15f)
                                color(McColor.primary)
                            }
                        }
                        event {
                            click { ctx.transferOwner() }
                        }
                    }
                    View {
                        attr {
                            height(46f)
                            borderRadius(10f)
                            backgroundColor(McColor.dangerSoft)
                            allCenter()
                            marginBottom(8f)
                            visibility(ctx.memberActionTarget?.role != "owner" && ctx.canManage())
                        }
                        Text {
                            attr {
                                text("踢出群聊")
                                fontSize(15f)
                                color(McColor.danger)
                            }
                        }
                        event {
                            click { ctx.kickMember() }
                        }
                    }
                    View {
                        attr {
                            height(46f)
                            borderRadius(10f)
                            backgroundColor(McColor.textField)
                            allCenter()
                            visibility(ctx.convType == 2 && ctx.canManage())
                        }
                        Text {
                            attr {
                                text("改群名")
                                fontSize(15f)
                                color(McColor.text)
                            }
                        }
                        event {
                            click { ctx.openRenameInput() }
                        }
                    }
                    View {
                        attr {
                            height(46f)
                            borderRadius(10f)
                            backgroundColor(McColor.textField)
                            allCenter()
                            visibility(ctx.convType == 2 && ctx.canManage())
                        }
                        Text {
                            attr {
                                text(if (ctx.muteAll) "解除全员禁言" else "全员禁言")
                                fontSize(15f)
                                color(McColor.text)
                            }
                        }
                        event {
                            click { ctx.toggleMuteAll() }
                        }
                    }
                    View {
                attr {
                            height(46f)
                            borderRadius(10f)
                            backgroundColor(McColor.textField)
                            allCenter()
                        }
                        Text {
                            attr {
                                text("关闭")
                                fontSize(15f)
                                color(McColor.textHint)
                            }
                        }
                        event {
                            click { ctx.memberActionTarget = null }
                        }
                    }
                }
            }

            // 改群名输入弹层
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(0f)
                    right(0f)
                    top(0f)
                    bottom(0f)
                    backgroundColor(Color(0x66000000))
                    justifyContentFlexEnd()
                    visibility(ctx.showRenameInput)
                }
                event {
                    click { ctx.showRenameInput = false }
                }
                View {
                    attr {
                        height(220f)
                        backgroundColor(McColor.card)
                        borderRadius(20f, 20f, 0f, 0f)
                        padding(16f)
                        flexDirectionColumn()
                    }
                    Text {
                        attr {
                            text("修改群名")
                            fontSize(16f)
                            fontWeightBold()
                            color(McColor.text)
                            marginBottom(12f)
                        }
                    }
                    Input {
                        attr {
                            flex(1f)
                            fontSize(15f)
                            color(McColor.text)
                            backgroundColor(McColor.textField)
                            borderRadius(10f)
                            placeholder("输入新的群名")
                        }
                        event {
                            textDidChange { ctx.renameValue = it.text }
                        }
                    }
                    View {
                        attr {
                            height(44f)
                            flexDirectionRow()
                            marginTop(12f)
                        }
                        View {
                            attr {
                                flex(1f)
                                height(44f)
                                borderRadius(10f)
                                backgroundColor(McColor.textField)
                                allCenter()
                            }
                            Text {
                                attr {
                                    text("取消")
                                    fontSize(15f)
                                    color(McColor.textSub)
                                }
                            }
                            event {
                                click { ctx.showRenameInput = false }
                            }
                        }
                        View {
                            attr {
                                flex(1f)
                                height(44f)
                                marginLeft(12f)
                                borderRadius(10f)
                                backgroundLinearGradient(Direction.TO_BOTTOM, *primaryGradient)
                                allCenter()
                            }
                            Text {
                                attr {
                                    text("确定")
                                    fontSize(15f)
                                    color(Color.WHITE)
                                }
                            }
                            event {
                                click { ctx.doRename() }
                            }
                        }
                    }
                }
            }

            // 禁言分钟数输入弹层
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(0f)
                    right(0f)
                    top(0f)
                    bottom(0f)
                    backgroundColor(Color(0x66000000))
                    justifyContentFlexEnd()
                    visibility(ctx.showMuteInput)
                }
                event {
                    click { ctx.showMuteInput = false }
                }
                View {
                    attr {
                        height(220f)
                        backgroundColor(McColor.card)
                        borderRadius(20f, 20f, 0f, 0f)
                        padding(16f)
                        flexDirectionColumn()
                    }
                    Text {
                        attr {
                            text("禁言分钟数")
                            fontSize(16f)
                            fontWeightBold()
                            color(McColor.text)
                            marginBottom(12f)
                        }
                    }
                    Input {
                        attr {
                            flex(1f)
                            fontSize(15f)
                            color(McColor.text)
                            backgroundColor(McColor.textField)
                            borderRadius(10f)
                            placeholder("分钟数，0 解除")
                        }
                        event {
                            textDidChange { ctx.muteMinutes = it.text }
                        }
                    }
                    View {
                        attr {
                            height(44f)
                            flexDirectionRow()
                            marginTop(12f)
                        }
                        View {
                            attr {
                                flex(1f)
                                height(44f)
                                borderRadius(10f)
                                backgroundColor(McColor.textField)
                                allCenter()
                            }
                            Text {
                                attr {
                                    text("取消")
                                    fontSize(15f)
                                    color(McColor.textSub)
                                }
                            }
                            event {
                                click { ctx.showMuteInput = false }
                            }
                        }
                        View {
                            attr {
                                flex(1f)
                                height(44f)
                                marginLeft(12f)
                                borderRadius(10f)
                                backgroundLinearGradient(Direction.TO_BOTTOM, *primaryGradient)
                                allCenter()
                            }
                            Text {
                                attr {
                                    text("确定")
                                    fontSize(15f)
                                    color(Color.WHITE)
                                }
                            }
                            event {
                                click { ctx.doMute() }
                            }
                        }
                    }
                }
            }

            // 举报理由输入弹层
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(0f)
                    right(0f)
                    top(0f)
                    bottom(0f)
                    backgroundColor(Color(0x66000000))
                    justifyContentFlexEnd()
                    visibility(ctx.showReportInput)
                }
                event {
                    click { ctx.showReportInput = false }
                }
                View {
                    attr {
                        height(240f)
                        backgroundColor(McColor.card)
                        borderRadius(20f, 20f, 0f, 0f)
                        padding(16f)
                        flexDirectionColumn()
                    }
                    Text {
                        attr {
                            text("举报消息")
                            fontSize(16f)
                            fontWeightBold()
                            color(McColor.text)
                            marginBottom(12f)
                        }
                    }
                    Input {
                        attr {
                            flex(1f)
                            fontSize(15f)
                            color(McColor.text)
                            backgroundColor(McColor.textField)
                            borderRadius(10f)
                            placeholder("输入举报理由")
                        }
                        event {
                            textDidChange { ctx.reportReason = it.text }
                        }
                    }
                    View {
                        attr {
                            height(44f)
                            flexDirectionRow()
                            marginTop(12f)
                        }
                        View {
                            attr {
                                flex(1f)
                                height(44f)
                                borderRadius(10f)
                                backgroundColor(McColor.textField)
                                allCenter()
                            }
                            Text {
                                attr {
                                    text("取消")
                                    fontSize(15f)
                                    color(McColor.textSub)
                                }
                            }
                            event {
                                click { ctx.showReportInput = false }
                            }
                        }
                        View {
                            attr {
                                flex(1f)
                                height(44f)
                                marginLeft(12f)
                                borderRadius(10f)
                                backgroundLinearGradient(Direction.TO_BOTTOM, *primaryGradient)
                                allCenter()
                            }
                            Text {
                                attr {
                                    text("提交")
                                    fontSize(15f)
                                    color(Color.WHITE)
                                }
                            }
                            event {
                                click { ctx.doReport() }
                            }
                        }
                    }
                }
            }

            // 通用确认弹层
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(0f)
                    right(0f)
                    top(0f)
                    bottom(0f)
                    backgroundColor(Color(0x66000000))
                    justifyContentFlexEnd()
                    visibility(ctx.showConfirm)
                }
                event {
                    click { ctx.showConfirm = false }
                }
                View {
                    attr {
                        height(200f)
                        backgroundColor(McColor.card)
                        borderRadius(20f, 20f, 0f, 0f)
                        padding(16f)
                        flexDirectionColumn()
                    }
                    Text {
                        attr {
                            text(ctx.confirmText)
                            fontSize(15f)
                            color(McColor.text)
                            flex(1f)
                            textAlignCenter()
                        }
                    }
                    View {
                        attr {
                            height(44f)
                            flexDirectionRow()
                        }
                        View {
                            attr {
                                flex(1f)
                                height(44f)
                                borderRadius(10f)
                                backgroundColor(McColor.textField)
                                allCenter()
                            }
                            Text {
                                attr {
                                    text("取消")
                                    fontSize(15f)
                                    color(McColor.textSub)
                                }
                            }
                            event {
                                click { ctx.showConfirm = false }
                            }
                        }
                        View {
                            attr {
                                flex(1f)
                                height(44f)
                                marginLeft(12f)
                                borderRadius(10f)
                                backgroundColor(McColor.danger)
                                allCenter()
                            }
                            Text {
                                attr {
                                    text("确定")
                                    fontSize(15f)
                                    color(Color.WHITE)
                                }
                            }
                            event {
                                click { ctx.confirmAction?.invoke(); ctx.showConfirm = false }
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- 数据 ----

    private fun cacheKeyOf(msg: MessageDto): String =
        if (msg.id > 0) "id:${msg.id}" else "cid:${msg.clientMsgId}"

    /** 先展示 SQLite 里的历史消息（缓存保存密文原文），解密后再上屏 */
    private fun loadCachedMessages() {
        if (convId <= 0) return
        ChatRuntime.io {
            val raw = runCatching { ChatCache.loadMessages(convId, 100) }.getOrDefault("[]")
            if (raw.isBlank() || raw == "[]") return@io
            val decoded = runCatching {
                ApiClient.json.decodeFromString(ListSerializer(MessageDto.serializer()), raw)
            }.getOrNull() ?: return@io
            if (decoded.isEmpty()) return@io
            decoded.forEach { m -> if (E2eeCodec.isEncrypted(m.content)) cipherBackup[cacheKeyOf(m)] = m.content }
            val list = ChatRuntime.decryptMessageList(convId, decoded)
            McLog.i("MC", "cache hit: ${list.size} messages for $convId")
            runOnKuikly {
                if (messages.isEmpty()) {
                    messages.diffUpdate(list)
                    scrollToBottom()
                }
            }
        }
    }

    /** 写入最近 200 条消息到 SQLite（含本地待发消息）；E2EE 密文用原始密文备份，避免明文落盘 */
    private fun cacheMessages(list: List<MessageDto>? = null) {
        if (convId <= 0) return
        ChatRuntime.io {
            runCatching {
                val source = (list ?: messages.toList()).filterNot { it.isPending() }
                val payloads = source.takeLast(200).map { msg ->
                    val raw = cipherBackup[cacheKeyOf(msg)]?.let { msg.copy(content = it) } ?: msg
                    ApiClient.json.encodeToString(MessageDto.serializer(), raw)
                }
                ChatCache.saveMessages(convId, payloads)
            }.onFailure { e -> McLog.e("MC", "cache messages failed: ${e.message}") }
        }
    }

    /** 页面销毁时持久化当前消息 */
    private fun persistMessages() {
        cacheMessages()
    }

    private fun loadLatest() {
        ChatRuntime.io {
            try {
                val page = ChatRuntime.loadMessages(convId)
                val raw = page.messages.reversed()
                raw.forEach { m -> if (E2eeCodec.isEncrypted(m.content)) cipherBackup[cacheKeyOf(m)] = m.content }
                val view = ChatRuntime.decryptMessageList(convId, raw)
                runOnKuikly {
                    // 服务端历史（已解密上屏）+ 本地待发送消息
                    val pending = messages.filter { it.isPending() }
                    messages.diffUpdate(view + pending)
                    hasMore = page.hasMore
                    error = ""
                    // 未读分割线：最新一页里第一条 id > lastReadId 的消息
                    firstUnreadId = view.firstOrNull { it.id > lastReadId && it.id > 0 }?.id ?: 0L
                    scrollToBottom()
                    markReadLatest()
                }
                cacheMessages(raw)
            } catch (e: Throwable) {
                McLog.e("MC", "load messages failed: ${e.message}")
                runOnKuikly { error = e.message ?: "加载消息失败" }
            }
        }
    }

    internal fun loadMore() {
        if (loadingMore) return
        val oldest = messages.firstOrNull { it.id > 0 } ?: return
        stickBottom = false
        loadingMore = true
        ChatRuntime.io {
            try {
                val page = ChatRuntime.loadMessages(convId, beforeId = oldest.id)
                val rawOlder = page.messages.reversed()
                rawOlder.forEach { m -> if (E2eeCodec.isEncrypted(m.content)) cipherBackup[cacheKeyOf(m)] = m.content }
                val olderView = ChatRuntime.decryptMessageList(convId, rawOlder)
                runOnKuikly {
                    val older = olderView.filter { olderMsg ->
                        messages.none { it.id > 0 && it.id == olderMsg.id }
                    }
                    messages.diffUpdate(older + messages.toList())
                    hasMore = page.hasMore
                    loadingMore = false
                }
            } catch (e: Throwable) {
                McLog.e("MC", "load older messages failed: ${e.message}")
                runOnKuikly {
                    loadingMore = false
                    error = e.message ?: "加载更早消息失败"
                }
            }
        }
    }

    internal fun send() {
        val text = input.trim()
        if (text.isEmpty() || convId <= 0) return

        // 编辑模式：发 edit 帧而不是新消息（E2EE 会话按 purpose=edit 重新加密）
        val editTarget = editing
        if (editTarget != null) {
            editing = null
            input = ""
            inputRef?.view?.setText("")
            val targetConv = convId
            ChatRuntime.io {
                val ok = ChatRuntime.sendEditAwait(targetConv, editTarget.id, text)
                if (!ok) runOnKuikly { error = "消息发送失败，请重试" }
            }
            return
        }

        val clientMsgId = newClientMsgId()
        val optimistic = MessageDto(
            id = 0,
            conversationId = convId,
            senderId = myId,
            clientMsgId = clientMsgId,
            content = text,
            replyToId = replyTarget?.id,
            replyTo = replyTarget?.let { r ->
                com.modernchat.mobile.data.model.ReplyToDto(
                    id = r.id,
                    senderId = r.senderId,
                    senderNickname = if (r.senderId == myId) "我" else "",
                    msgType = r.msgType,
                    content = r.content,
                    isRecalled = r.isRecalled,
                )
            },
            createdAt = "",
        )
        messages.diffUpdate(messages.toList() + optimistic)
        input = ""
        inputRef?.view?.setText("")
        val replyId = replyTarget?.id
        replyTarget = null
        val mentions = atUserIds.toList().ifEmpty { null }
        atUserIds.clear()
        val targetConv = convId
        scrollToBottom()
        ChatRuntime.io {
            val ok = ChatRuntime.sendChatAwait(targetConv, text, clientMsgId, replyToId = replyId, mentions = mentions)
            if (!ok) runOnKuikly { if (!failedIds.contains(clientMsgId)) failedIds.add(clientMsgId) }
        }
    }

    /** 发送失败后点击气泡重试（复用 clientMsgId，服务端幂等；E2EE 会话重新加密） */
    internal fun retrySend(msg: MessageDto) {
        val cid = msg.clientMsgId
        if (cid.isEmpty() || !failedIds.contains(cid)) return
        failedIds.diffUpdate(failedIds.toList().filterNot { it == cid })
        val targetConv = convId
        ChatRuntime.io {
            val ok = ChatRuntime.sendChatAwait(targetConv, msg.content, cid, msgType = msg.msgType, replyToId = msg.replyToId)
            if (!ok) runOnKuikly { if (!failedIds.contains(cid)) failedIds.add(cid) }
        }
    }

    internal fun doRecall(msg: MessageDto) {
        // 不本地乐观标记：等 recall 帧确认（超过时限等失败场景由服务端 error 帧提示）
        ChatRuntime.sendRecall(msg.id)
    }

    /** 打开转发目标选择器，并拉取可选会话列表 */
    internal fun openForwardPicker() {
        val target = actionTarget ?: return
        actionTarget = null
        if (target.isRecalled) {
            notice = "已撤回的消息无法转发"
            return
        }
        forwardTarget = target
        showForwardPicker = true
        ChatRuntime.io {
            runCatching { ChatRuntime.loadConversations() }
                .onSuccess { list ->
                    runOnKuikly {
                        forwardConvs.diffUpdate(list)
                    }
                }
                .onFailure { e ->
                    McLog.e("MC", "load forward targets failed: ${e.message}")
                    runOnKuikly { notice = "加载会话列表失败" }
                }
        }
    }

    /** 转发当前选中的消息到目标会话（保留原消息类型与内容；按目标会话重加密，不照搬源会话密文） */
    internal fun doForward(conv: ConversationDto) {
        val msg = forwardTarget
        showForwardPicker = false
        forwardTarget = null
        if (msg == null) return
        if (msg.content.isBlank() || msg.decrypting || msg.decryptFailed) {
            notice = "该消息暂无法转发"
            return
        }
        val clientMsgId = newClientMsgId()
        // 转发到当前会话时本地立即回显，避免等服务端帧
        if (conv.id == convId) {
            messages.diffUpdate(
                messages.toList() + MessageDto(
                    id = 0,
                    conversationId = convId,
                    senderId = myId,
                    clientMsgId = clientMsgId,
                    msgType = msg.msgType,
                    content = msg.content,
                    forwarded = true,
                ),
            )
            scrollToBottom()
        }
        val targetConv = conv.id
        val currentConv = convId
        ChatRuntime.io {
            val ok = ChatRuntime.sendChatAwait(
                convId = targetConv,
                content = msg.content,
                clientMsgId = clientMsgId,
                msgType = msg.msgType,
                forwarded = true,
            )
            runOnKuikly {
                notice = if (ok) {
                    if (targetConv == currentConv) {
                        // 转发到当前会话：服务端 message 帧会回显
                        "已转发到本会话"
                    } else {
                        "已转发到「${conv.displayName()}」"
                    }
                } else {
                    "转发失败，请重试"
                }
            }
        }
    }

    internal fun doReaction(msg: MessageDto, emoji: String) {
        if (msg.isPending()) return
        val mine = msg.reactions.any { it.emoji == emoji && it.mine }
        ChatRuntime.sendReaction(msg.id, emoji, set = !mine)
        actionTarget = null
        // 本地即时反馈（服务端 reaction 帧会再校正）
        replaceMessage(msg.id) { m ->
            val existing = m.reactions.firstOrNull { it.emoji == emoji }
            val next = m.reactions.toMutableList()
            if (mine) {
                if (existing != null) {
                    if (existing.count <= 1) next.remove(existing)
                    else next[next.indexOf(existing)] = existing.copy(count = existing.count - 1, mine = false)
                }
            } else {
                if (existing == null) next.add(com.modernchat.mobile.data.model.ReactionViewDto(emoji, 1, true))
                else next[next.indexOf(existing)] = existing.copy(count = existing.count + 1, mine = true)
            }
            m.copy(reactions = next)
        }
    }

    private fun replaceMessage(id: Long, transform: (MessageDto) -> MessageDto) {
        val current = messages.toList()
        val idx = current.indexOfFirst { it.id == id }
        if (idx < 0) return
        val next = current.toMutableList()
        next[idx] = transform(current[idx])
        messages.diffUpdate(next)
    }

    internal fun onInputChanged(text: String) {
        input = text
        // typing 节流：2 秒内最多发一次
        val now = com.modernchat.mobile.platform.nowMillis()
        if (text.isNotBlank() && now - lastTypingAt > 2000) {
            lastTypingAt = now
            ChatRuntime.sendTyping(convId)
        }
    }

    /**
     * 发送图片消息：原生相册选图 → 宿主压缩上传 /api/upload?kind=image → WS 发 image 帧。
     */
    internal fun sendImage() {
        if (convId <= 0) return
        acquireModule<com.modernchat.mobile.platform.ImagePickerModule>(
            com.modernchat.mobile.platform.ImagePickerModule.MODULE_NAME,
        ).pickImage { url ->
            if (url == null) {
                runOnKuikly { error = "未选择图片" }
                return@pickImage
            }
            runOnKuikly { sendImageUrl(url) }
        }
    }

    private fun sendImageUrl(url: String) {
        val clientMsgId = newClientMsgId()
        val optimistic = MessageDto(
            id = 0,
            conversationId = convId,
            senderId = myId,
            clientMsgId = clientMsgId,
            msgType = "image",
            content = url,
            createdAt = "",
        )
        messages.diffUpdate(messages.toList() + optimistic)
        val targetConv = convId
        scrollToBottom()
        ChatRuntime.io {
            val ok = ChatRuntime.sendChatAwait(targetConv, url, clientMsgId, msgType = "image")
            if (!ok) runOnKuikly { if (!failedIds.contains(clientMsgId)) failedIds.add(clientMsgId) }
        }
    }

    /** 选择并发送文件：content = url + (?|&) + name=编码文件名（与 Web 端一致） */
    internal fun sendFile() {
        if (convId <= 0) return
        acquireModule<FilePickerModule>(FilePickerModule.MODULE_NAME).pickFile { url, name, size ->
            if (url == null) {
                runOnKuikly { error = "未选择文件" }
                return@pickFile
            }
            runOnKuikly { sendFileUrl(url, name, size) }
        }
    }

    private fun sendFileUrl(url: String, name: String, size: Long) {
        val fileName = name.ifBlank { "文件" }
        McLog.i("MC", "file picked: $fileName ($size B)")
        val sep = if (url.contains('?')) "&" else "?"
        val content = "$url$sep" + "name=" + encodeFileParam(fileName)
        val clientMsgId = newClientMsgId()
        val optimistic = MessageDto(
            id = 0,
            conversationId = convId,
            senderId = myId,
            clientMsgId = clientMsgId,
            msgType = "file",
            content = content,
            createdAt = "",
        )
        messages.diffUpdate(messages.toList() + optimistic)
        val targetConv = convId
        scrollToBottom()
        ChatRuntime.io {
            val ok = ChatRuntime.sendChatAwait(targetConv, content, clientMsgId, msgType = "file")
            if (!ok) runOnKuikly { if (!failedIds.contains(clientMsgId)) failedIds.add(clientMsgId) }
        }
    }

    private fun onIncomingMessage(frame: JsonObject) {
        val parsed = runCatching {
            ApiClient.json.decodeFromJsonElement(WsMessageFrame.serializer(), frame)
        }.getOrNull() ?: return
        if (parsed.convId != convId) return

        val from = parsed.from
        val isAgent = from?.kind == "agent"
        var dto = MessageDto(
            id = parsed.id,
            conversationId = parsed.convId,
            senderId = from?.id ?: 0L,
            clientMsgId = parsed.clientMsgId,
            msgType = parsed.msgType,
            content = parsed.content,
            replyToId = parsed.replyToId,
            replyTo = parsed.replyTo,
            mentions = parsed.mentions,
            forwarded = parsed.forwarded,
            senderKind = if (isAgent) "agent" else "user",
            senderAgentId = from?.agentId?.takeIf { it > 0 },
            senderAgentName = if (isAgent) from?.nickname.orEmpty() else "",
            senderAgentAvatarColor = if (isAgent) from?.avatarColor.orEmpty() else "",
            createdAt = parsed.createdAt,
        )

        val current = messages.toList()
        val pendingIndex = current.indexOfFirst { it.isPending() && it.clientMsgId == dto.clientMsgId }
        if (pendingIndex >= 0) {
            // 自己发出的消息回显：保留本地明文与引用/类型，避免再次解密或闪现密文
            val local = current[pendingIndex]
            dto = dto.copy(
                content = local.content,
                msgType = local.msgType,
                replyToId = local.replyToId ?: dto.replyToId,
                replyTo = local.replyTo ?: dto.replyTo,
                decrypting = false,
                decryptFailed = false,
            )
            if (E2eeCodec.isEncrypted(parsed.content)) cipherBackup[cacheKeyOf(dto)] = parsed.content
            messages.diffUpdate(current.toMutableList().also { it[pendingIndex] = dto })
            failedIds.remove(dto.clientMsgId)
            scrollToBottom()
            markReadLatest()
            return
        }

        if (dto.id > 0 && current.any { it.id == dto.id }) return
        if (E2eeCodec.isEncrypted(dto.content)) {
            cipherBackup[cacheKeyOf(dto)] = dto.content
            messages.diffUpdate(current + dto.copy(content = "", decrypting = true))
            decryptIncoming(dto)
        } else {
            messages.diffUpdate(current + dto)
        }
        failedIds.remove(dto.clientMsgId)
        scrollToBottom()
        markReadLatest()
    }

    /** 入站密文异步解密（按需拉取托管会话密钥；失败显示占位，密文绝不直接上屏） */
    private fun decryptIncoming(raw: MessageDto) {
        val rawContent = raw.content
        val targetId = raw.id
        val targetClientId = raw.clientMsgId
        val targetConv = raw.conversationId
        ChatRuntime.io {
            val plain = ChatRuntime.decryptForDisplay(targetConv, rawContent, "msg")
            runOnKuikly {
                if (targetConv != convId) return@runOnKuikly
                val current = messages.toList()
                val idx = current.indexOfFirst {
                    (targetId > 0 && it.id == targetId) ||
                        (targetClientId.isNotEmpty() && it.clientMsgId == targetClientId)
                }
                if (idx < 0) return@runOnKuikly
                val old = current[idx]
                val updated = if (plain == null) {
                    old.copy(content = "", decrypting = false, decryptFailed = true)
                } else if (plain.isAgent) {
                    old.copy(
                        content = plain.text,
                        senderKind = "agent",
                        senderId = 0L,
                        senderAgentId = plain.agentId.takeIf { it > 0 },
                        senderAgentName = plain.agentName,
                        senderAgentAvatarColor = plain.agentColor,
                        decrypting = false,
                        decryptFailed = false,
                    )
                } else {
                    old.copy(content = plain.text, decrypting = false, decryptFailed = false)
                }
                messages.diffUpdate(current.toMutableList().also { it[idx] = updated })
                if (plain != null && updated.msgType != "text" && updated.msgType != "chatcard") {
                    ChatRuntime.io { ChatRuntime.protectUrl(targetConv, updated.content) }
                }
            }
        }
    }

    private fun onE2eeStateFrame(frame: JsonObject) {
        val id = frame["convId"]?.jsonPrimitive?.content?.toLongOrNull() ?: return
        val enabled = frame["enabled"]?.jsonPrimitive?.content == "true"
        ChatRuntime.io { ChatRuntime.applyE2eeState(id, enabled) }
    }

    private fun onErrorFrame(frame: JsonObject) {
        val clientMsgId = frame["clientMsgId"]?.jsonPrimitive?.content
        if (clientMsgId.isNullOrEmpty()) {
            // 非发送类错误（撤回超时等）：直接提示
            error = frame["reason"]?.jsonPrimitive?.content ?: "操作失败"
            return
        }
        if (!failedIds.contains(clientMsgId)) {
            failedIds.add(clientMsgId)
        }
    }

    private fun onRecallFrame(frame: JsonObject) {
        val messageId = frame["messageId"]?.jsonPrimitive?.content?.toLongOrNull() ?: return
        replaceMessage(messageId) { it.copy(isRecalled = true) }
    }

    private fun onUpdateFrame(frame: JsonObject) {
        val id = frame["id"]?.jsonPrimitive?.content?.toLongOrNull() ?: return
        val content = frame["content"]?.jsonPrimitive?.content ?: return
        val editedAt = frame["editedAt"]?.jsonPrimitive?.content ?: ""
        if (!E2eeCodec.isEncrypted(content)) {
            replaceMessage(id) { it.copy(content = content, editedAt = editedAt, decrypting = false, decryptFailed = false) }
            return
        }
        replaceMessage(id) { it.copy(decrypting = true, decryptFailed = false, editedAt = editedAt) }
        val targetConv = convId
        ChatRuntime.io {
            val plain = ChatRuntime.decryptForDisplay(targetConv, content, "edit")
            runOnKuikly {
                if (targetConv != convId) return@runOnKuikly
                replaceMessage(id) { m ->
                    if (plain == null) {
                        m.copy(decrypting = false, decryptFailed = true)
                    } else {
                        m.copy(
                            content = plain.text,
                            senderKind = if (plain.isAgent) "agent" else m.senderKind,
                            senderAgentName = if (plain.isAgent) plain.agentName else m.senderAgentName,
                            senderAgentAvatarColor = if (plain.isAgent) plain.agentColor else m.senderAgentAvatarColor,
                            decrypting = false,
                            decryptFailed = false,
                        )
                    }
                }
                if (plain == null) error = "无法解密编辑后的消息"
            }
        }
    }

    private fun onReactionFrame(frame: JsonObject) {
        val messageId = frame["messageId"]?.jsonPrimitive?.content?.toLongOrNull() ?: return
        val emoji = frame["emoji"]?.jsonPrimitive?.content ?: return
        val action = frame["action"]?.jsonPrimitive?.content ?: return
        val userId = frame["userId"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
        // 本地乐观更新已经生效时跳过自己触发的回显
        if (userId == myId) return
        replaceMessage(messageId) { m ->
            val existing = m.reactions.firstOrNull { it.emoji == emoji }
            val next = m.reactions.toMutableList()
            if (action == "remove") {
                if (existing != null) {
                    if (existing.count <= 1) next.remove(existing)
                    else next[next.indexOf(existing)] = existing.copy(count = existing.count - 1)
                }
            } else {
                if (existing == null) next.add(com.modernchat.mobile.data.model.ReactionViewDto(emoji, 1, false))
                else next[next.indexOf(existing)] = existing.copy(count = existing.count + 1)
            }
            m.copy(reactions = next)
        }
    }

    private fun onTypingFrame(frame: JsonObject) {
        val userId = frame["userId"]?.jsonPrimitive?.content?.toLongOrNull() ?: return
        if (userId == myId) return
        typingText = "对方正在输入…"
        setTimeout(pagerId, 3000) {
            if (typingText.isNotEmpty()) typingText = ""
        }
    }

    private fun markReadLatest() {
        val last = messages.lastOrNull { it.id > 0 } ?: return
        ChatRuntime.sendRead(convId, last.id)
        // 真实后端以 read-cursor 为准（未读数清零），WS read 只是实时通知
        ChatRuntime.io {
            runCatching { ChatRuntime.markRead(convId, last.id) }
                .onFailure { e -> McLog.e("MC", "mark read failed: ${e.message}") }
        }
    }

    internal fun scrollToBottom() {
        // 列表按需布局（尤其图片消息），内容高度要过一会儿才稳定：多次校正到最新消息
        stickBottom = true
        for (delay in intArrayOf(60, 350, 800, 1400)) {
            setTimeout(pagerId, delay) { scrollToBottomNow() }
        }
    }

    /** 滚到列表底部：offset = 内容高度 - 可视高度（直接给超大值会滚出内容区变空白） */
    internal fun scrollToBottomNow() {
        val list = listRef?.view ?: return
        val contentHeight = list.contentView?.frame?.height ?: return
        val viewport = list.frame.height
        val offset = (contentHeight - viewport).coerceAtLeast(0f)
        list.setContentOffset(0f, offset, false)
    }

    internal fun openMembers() {
        showMembers = true
        ChatRuntime.io {
            runCatching { ChatRuntime.loadMembers(convId) }
                .onSuccess { list -> runOnKuikly { members.diffUpdate(list) } }
                .onFailure { e ->
                    McLog.e("MC", "load members failed: ${e.message}")
                    runOnKuikly {
                        showMembers = false
                        error = (e as? com.modernchat.mobile.data.net.ApiException)?.message ?: "加载成员失败"
                    }
                }
        }
    }

    internal fun toggleRecord() {
        val media = acquireModule<com.modernchat.mobile.platform.MediaModule>(
            com.modernchat.mobile.platform.MediaModule.MODULE_NAME,
        )
        if (!recording) {
            media.startAudioRecord { started ->
                runOnKuikly {
                    if (started) {
                        recording = true
                        notice = "录音中，点「停止」结束"
                    } else {
                        error = "无法录音（请检查麦克风权限）"
                    }
                }
            }
        } else {
            recording = false
            media.stopAudioRecord { url, durationMs ->
                runOnKuikly {
                    if (url == null) {
                        error = "语音发送失败"
                        return@runOnKuikly
                    }
                    sendAudioUrl(url, durationMs)
                }
            }
        }
    }

    internal fun handleMediaTap(msg: MessageDto) {
        if (msg.decrypting || msg.decryptFailed) {
            notice = "该消息暂无法解密"
            return
        }
        if (msg.content.isBlank()) return
        val media = acquireModule<com.modernchat.mobile.platform.MediaModule>(
            com.modernchat.mobile.platform.MediaModule.MODULE_NAME,
        )
        when (msg.msgType) {
            // 图片/视频用应用内原生查看器，不跳系统 UI
            "image" -> media.openViewer(msg.content, "image")
            "audio" -> media.playAudio(msg.content)
            "video" -> media.openViewer(msg.content, "video")
            "file" -> media.openMedia(parseFileContent(msg.content).url, "file")
        }
    }

    private fun sendAudioUrl(url: String, durationMs: Long) {
        val clientMsgId = newClientMsgId()
        val optimistic = MessageDto(
            id = 0,
            conversationId = convId,
            senderId = myId,
            clientMsgId = clientMsgId,
            msgType = "audio",
            content = url,
            createdAt = "",
        )
        messages.diffUpdate(messages.toList() + optimistic)
        val targetConv = convId
        scrollToBottom()
        ChatRuntime.io {
            val ok = ChatRuntime.sendChatAwait(targetConv, url, clientMsgId, msgType = "audio")
            if (!ok) runOnKuikly { if (!failedIds.contains(clientMsgId)) failedIds.add(clientMsgId) }
        }
    }

    internal fun openMentionPicker() {
        showMentionPicker = true
        if (members.isEmpty()) {
            ChatRuntime.io {
                runCatching { ChatRuntime.loadMembers(convId) }
                    .onSuccess { list -> runOnKuikly { members.diffUpdate(list) } }
                    .onFailure { e ->
                        runOnKuikly {
                            error = (e as? com.modernchat.mobile.data.net.ApiException)?.message ?: "加载成员失败"
                        }
                    }
            }
        }
    }

    internal fun pickMention(m: com.modernchat.mobile.data.model.ConversationMemberDto) {
        showMentionPicker = false
        if (!atUserIds.contains(m.userId)) atUserIds.add(m.userId)
        val newText = input + "@${m.user.nickname} "
        input = newText
        inputRef?.view?.setText(newText)
    }

    // ---- 草稿 ----
    private fun saveDraft() {
        if (convId <= 0) return
        Prefs.set("mc_draft_${convId}", input)
    }

    // ---- 表情面板 ----
    internal fun appendEmoji(emoji: String) {
        val next = input + emoji
        input = next
        inputRef?.view?.setText(next)
    }

    /** 表情消息：选图 → 上传 sticker → WS 发 sticker 帧 */
    internal fun sendSticker() {
        if (convId <= 0) return
        acquireModule<com.modernchat.mobile.platform.ImagePickerModule>(
            com.modernchat.mobile.platform.ImagePickerModule.MODULE_NAME,
        ).pickImage { url ->
            if (url == null) {
                runOnKuikly { error = "未选择图片" }
                return@pickImage
            }
            runOnKuikly { sendStickerUrl(url) }
        }
    }

    private fun sendStickerUrl(url: String) {
        val clientMsgId = newClientMsgId()
        val optimistic = MessageDto(
            id = 0,
            conversationId = convId,
            senderId = myId,
            clientMsgId = clientMsgId,
            msgType = "sticker",
            content = url,
            createdAt = "",
        )
        messages.diffUpdate(messages.toList() + optimistic)
        val targetConv = convId
        scrollToBottom()
        ChatRuntime.io {
            val ok = ChatRuntime.sendChatAwait(targetConv, url, clientMsgId, msgType = "sticker")
            if (!ok) runOnKuikly { if (!failedIds.contains(clientMsgId)) failedIds.add(clientMsgId) }
        }
    }

    // ---- 会话内搜索 ----
    internal fun openSearchPanel() {
        showSearchPanel = true
        searchResults.diffUpdate(emptyList())
    }

    internal fun onSearchInput(text: String) {
        searchKw = text
    }

    internal fun doSearch() {
        val kw = searchKw.trim()
        if (kw.isEmpty()) return
        searching = true
        ChatRuntime.io {
            runCatching { ChatRuntime.searchMessages(kw, convId) }
                .onSuccess { list ->
                    runOnKuikly {
                        searchResults.diffUpdate(list)
                        searching = false
                    }
                }
                .onFailure { e ->
                    McLog.e("MC", "search messages failed: ${e.message}")
                    runOnKuikly {
                        searching = false
                        error = e.message ?: "搜索失败"
                    }
                }
        }
    }

    internal fun locateSearchHit(hit: SearchHitDto) {
        showSearchPanel = false
        val idx = messages.indexOfFirst { it.id == hit.messageId }
        if (idx >= 0) {
            scrollToMessage(idx)
            notice = "已定位到该消息"
        } else {
            notice = "该消息不在当前已加载的消息中"
        }
    }

    /** 滚动到指定 index 的消息（估算偏移） */
    internal fun scrollToMessage(index: Int) {
        val list = listRef?.view ?: return
        val contentHeight = list.contentView?.frame?.height ?: return
        val viewport = list.frame.height
        val rowHeight = 70f
        val offset = (index * rowHeight).coerceIn(0f, (contentHeight - viewport).coerceAtLeast(0f))
        list.setContentOffset(0f, offset, false)
    }

    // ---- 多选 / 合并转发 ----
    internal fun enterMultiSelect() {
        actionTarget = null
        multiSelect = true
        selectedIds.diffUpdate(emptyList())
    }

    internal fun exitMultiSelect() {
        multiSelect = false
        selectedIds.diffUpdate(emptyList())
    }

    internal fun toggleSelect(id: Long) {
        val cur = selectedIds.toList()
        val next = if (cur.contains(id)) cur.filterNot { it == id } else cur + id
        selectedIds.diffUpdate(next)
    }

    internal fun doMergeForward() {
        val picked = messages.filter { selectedIds.contains(it.id) && it.id > 0 }
        if (picked.isEmpty()) {
            notice = "请先选择消息"
            return
        }
        val items = picked.map { m ->
            ChatCardItemDto(
                n = senderName(m.senderId),
                t = m.msgType,
                m = m.createdAt,
                c = summaryOf(m),
            )
        }
        val card = ChatCardDto(v = 1, title = "合并聊天记录", items = items)
        val json = ApiClient.json.encodeToString(ChatCardDto.serializer(), card)
        val clientMsgId = newClientMsgId()
        messages.diffUpdate(messages.toList() + MessageDto(
            id = 0,
            conversationId = convId,
            senderId = myId,
            clientMsgId = clientMsgId,
            msgType = "chatcard",
            content = json,
            createdAt = "",
        ))
        exitMultiSelect()
        val targetConv = convId
        scrollToBottom()
        ChatRuntime.io {
            val ok = ChatRuntime.sendChatAwait(targetConv, json, clientMsgId, msgType = "chatcard")
            if (!ok) runOnKuikly { if (!failedIds.contains(clientMsgId)) failedIds.add(clientMsgId) }
        }
        notice = "已合并转发"
    }

    private fun senderName(senderId: Long): String {
        if (senderId == myId) return "我"
        val m = members.firstOrNull { it.userId == senderId }
        return m?.user?.nickname?.ifEmpty { "" } ?: ""
    }

    private fun summaryOf(m: MessageDto): String = when (m.msgType) {
        "image" -> "[图片]"
        "video" -> "[视频]"
        "audio" -> "[语音]"
        "file" -> "[文件]"
        "sticker" -> "[表情]"
        "chatcard" -> "[聊天记录]"
        else -> m.content.take(60)
    }

    // ---- 群管理 ----
    internal fun canManage(): Boolean = convType == 2 && (myId == convOwnerId || members.any { it.userId == myId && it.role == "admin" })

    internal fun openRenameInput() {
        memberActionTarget = null
        renameValue = title
        showRenameInput = true
    }

    internal fun doRename() {
        val name = renameValue.trim()
        if (name.isEmpty()) return
        showRenameInput = false
        ChatRuntime.io {
            runCatching { ChatRuntime.renameConversation(convId, name) }
                .onSuccess {
                    runOnKuikly {
                        title = name
                        notice = "已修改群名"
                    }
                }
                .onFailure { e ->
                    McLog.e("MC", "rename failed: ${e.message}")
                    runOnKuikly { error = e.message ?: "修改群名失败" }
                }
        }
    }

    internal fun openMuteInput() {
        muteTargetUserId = memberActionTarget?.userId ?: 0L
        muteMinutes = "30"
        showMuteInput = true
    }

    internal fun doMute() {
        val minutes = muteMinutes.trim().toIntOrNull() ?: 0
        val userId = muteTargetUserId
        showMuteInput = false
        if (userId <= 0) return
        ChatRuntime.io {
            runCatching { ChatRuntime.muteMember(convId, userId, minutes) }
                .onSuccess {
                    runOnKuikly {
                        replaceMember(userId) { it.copy(mutedUntil = if (minutes > 0) "muted" else null) }
                        notice = if (minutes > 0) "已禁言" else "已解除禁言"
                    }
                }
                .onFailure { e ->
                    McLog.e("MC", "mute failed: ${e.message}")
                    runOnKuikly { error = e.message ?: "禁言失败" }
                }
        }
    }

    internal fun unmuteMember() {
        val userId = memberActionTarget?.userId ?: return
        memberActionTarget = null
        ChatRuntime.io {
            runCatching { ChatRuntime.muteMember(convId, userId, 0) }
                .onSuccess {
                    runOnKuikly {
                        replaceMember(userId) { it.copy(mutedUntil = null) }
                        notice = "已解除禁言"
                    }
                }
                .onFailure { e ->
                    McLog.e("MC", "unmute failed: ${e.message}")
                    runOnKuikly { error = e.message ?: "解除禁言失败" }
                }
        }
    }

    internal fun setMemberAdmin(admin: Boolean) {
        val userId = memberActionTarget?.userId ?: return
        memberActionTarget = null
        ChatRuntime.io {
            runCatching { ChatRuntime.setMemberAdmin(convId, userId, admin) }
                .onSuccess {
                    runOnKuikly {
                        replaceMember(userId) { it.copy(role = if (admin) "admin" else "member") }
                        notice = if (admin) "已设为管理员" else "已取消管理员"
                    }
                }
                .onFailure { e ->
                    McLog.e("MC", "set admin failed: ${e.message}")
                    runOnKuikly { error = e.message ?: "操作失败" }
                }
        }
    }

    internal fun transferOwner() {
        val userId = memberActionTarget?.userId ?: return
        memberActionTarget = null
        showConfirm = true
        confirmText = "确认将群主转让给该成员？"
        confirmAction = {
            ChatRuntime.io {
                runCatching { ChatRuntime.transferOwner(convId, userId) }
                    .onSuccess {
                        runOnKuikly {
                            convOwnerId = userId
                            replaceMember(userId) { it.copy(role = "owner") }
                            notice = "已转让群主"
                        }
                    }
                    .onFailure { e ->
                        McLog.e("MC", "transfer owner failed: ${e.message}")
                        runOnKuikly { error = e.message ?: "转让失败" }
                    }
            }
        }
    }

    internal fun kickMember() {
        val userId = memberActionTarget?.userId ?: return
        memberActionTarget = null
        showConfirm = true
        confirmText = "确认将该成员移出群聊？"
        confirmAction = {
            ChatRuntime.io {
                runCatching { ChatRuntime.kickMember(convId, userId) }
                    .onSuccess {
                        runOnKuikly {
                            members.diffUpdate(members.toList().filterNot { it.userId == userId })
                            notice = "已移出群聊"
                        }
                    }
                    .onFailure { e ->
                        McLog.e("MC", "kick failed: ${e.message}")
                        runOnKuikly { error = e.message ?: "踢人失败" }
                    }
            }
        }
    }

    internal fun toggleMuteAll() {
        val next = !muteAll
        ChatRuntime.io {
            runCatching { ChatRuntime.setMuteAll(convId, next) }
                .onSuccess {
                    runOnKuikly {
                        muteAll = next
                        notice = if (next) "已开启全员禁言" else "已解除全员禁言"
                    }
                }
                .onFailure { e ->
                    McLog.e("MC", "mute all failed: ${e.message}")
                    runOnKuikly { error = e.message ?: "操作失败" }
                }
        }
    }

    private fun replaceMember(userId: Long, transform: (com.modernchat.mobile.data.model.ConversationMemberDto) -> com.modernchat.mobile.data.model.ConversationMemberDto) {
        val cur = members.toList()
        val idx = cur.indexOfFirst { it.userId == userId }
        if (idx < 0) return
        val next = cur.toMutableList()
        next[idx] = transform(cur[idx])
        members.diffUpdate(next)
    }

    // ---- 长按菜单补齐 ----
    internal fun loadFavorites() {
        ChatRuntime.io {
            runCatching { ChatRuntime.loadFavorites() }
                .onSuccess { list ->
                    runOnKuikly {
                        favoriteIds.diffUpdate(list.map { it.messageId })
                    }
                }
                .onFailure { e -> McLog.e("MC", "load favorites failed: ${e.message}") }
        }
    }

    internal fun toggleFavorite() {
        val msg = actionTarget ?: return
        actionTarget = null
        if (msg.isPending()) return
        val fav = favoriteIds.contains(msg.id)
        ChatRuntime.io {
            runCatching {
                if (fav) ChatRuntime.unfavoriteMessage(msg.id) else ChatRuntime.favoriteMessage(msg.id)
            }.onSuccess {
                runOnKuikly {
                    val cur = favoriteIds.toList()
                    favoriteIds.diffUpdate(if (fav) cur.filterNot { it == msg.id } else cur + msg.id)
                    notice = if (fav) "已取消收藏" else "已收藏"
                }
            }.onFailure { e ->
                McLog.e("MC", "favorite failed: ${e.message}")
                runOnKuikly { error = e.message ?: "收藏失败" }
            }
        }
    }

    internal fun openReportInput() {
        val msg = actionTarget ?: return
        actionTarget = null
        if (msg.isPending()) return
        reportTargetId = msg.id
        reportReason = ""
        showReportInput = true
    }

    internal fun doReport() {
        val reason = reportReason.trim()
        val id = reportTargetId
        showReportInput = false
        if (id <= 0 || reason.isEmpty()) return
        ChatRuntime.io {
            runCatching { ChatRuntime.reportMessage(id, reason) }
                .onSuccess {
                    runOnKuikly { notice = "已提交举报" }
                }
                .onFailure { e ->
                    McLog.e("MC", "report failed: ${e.message}")
                    runOnKuikly { error = e.message ?: "举报失败" }
                }
        }
    }

    internal fun deleteForMe() {
        val msg = actionTarget ?: return
        actionTarget = null
        if (msg.isPending()) return
        ChatRuntime.io {
            runCatching { ChatRuntime.deleteMessageForMe(convId, msg.id) }
                .onSuccess {
                    runOnKuikly {
                        messages.diffUpdate(messages.toList().filterNot { it.id == msg.id })
                        notice = "已从你的记录中删除"
                    }
                }
                .onFailure { e ->
                    McLog.e("MC", "delete for me failed: ${e.message}")
                    runOnKuikly { error = e.message ?: "删除失败" }
                }
        }
    }

    internal fun confirmClearHistory() {
        actionTarget = null
        showConfirm = true
        confirmText = "确认清空聊天记录？"
        confirmAction = {
            ChatRuntime.io {
                runCatching { ChatRuntime.clearMessages(convId) }
                    .onSuccess {
                        runOnKuikly {
                            messages.diffUpdate(emptyList())
                            notice = "已清空聊天记录"
                        }
                    }
                    .onFailure { e ->
                        McLog.e("MC", "clear failed: ${e.message}")
                        runOnKuikly { error = e.message ?: "清空失败" }
                    }
            }
        }
    }

    // ---- WS 帧 ----
    private fun onUserChangeFrame(frame: JsonObject) {
        val userId = frame["userId"]?.jsonPrimitive?.content?.toLongOrNull() ?: return
        val nickname = frame["nickname"]?.jsonPrimitive?.content ?: ""
        val avatar = frame["avatar"]?.jsonPrimitive?.content ?: ""
        val avatarColor = frame["avatarColor"]?.jsonPrimitive?.content ?: ""
        val cur = members.toList()
        val idx = cur.indexOfFirst { it.userId == userId }
        if (idx >= 0) {
            val next = cur.toMutableList()
            val m = next[idx]
            next[idx] = m.copy(user = m.user.copy(nickname = nickname, avatar = avatar, avatarColor = avatarColor))
            members.diffUpdate(next)
        }
    }

    private fun onAdminDeletedFrame(frame: JsonObject) {
        val messageId = frame["messageId"]?.jsonPrimitive?.content?.toLongOrNull() ?: return
        messages.diffUpdate(messages.toList().filterNot { it.id == messageId })
    }

    private fun close() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).closePage()
    }
}

private fun ViewContainer<*, *>.chatMessageRow(
    msg: MessageDto,
    mine: Boolean,
    failed: () -> Boolean,
    favorited: () -> Boolean,
    showUnreadDivider: Boolean,
    multiSelect: Boolean,
    selected: () -> Boolean,
    onLongPress: () -> Unit,
    onToggleSelect: () -> Unit,
    onMedia: () -> Unit,
    onRetry: () -> Unit,
) {
    // 未读分割线
    if (showUnreadDivider) {
        View {
            attr {
                flex(1f)
                allCenter()
                marginTop(12f)
                marginBottom(12f)
            }
            View {
                attr {
                    backgroundColor(McColor.card)
                    borderRadius(8f)
                    padding(10f, 2f)
                    allCenter()
                }
                Text {
                    attr {
                        text("以下为未读消息")
                        fontSize(11f)
                        color(McColor.textHint)
                    }
                }
            }
        }
    }
    View {
        attr {
            flexDirectionRow()
            if (mine) justifyContentFlexEnd() else justifyContentFlexStart()
            marginBottom(10f)
        }
        event {
            longPress { onLongPress() }
            click { if (multiSelect) onToggleSelect() else if (failed()) onRetry() }
        }

        // 多选勾选框
        if (multiSelect) {
                    View {
                        attr {
                            width(22f)
                            height(22f)
                            borderRadius(11f)
                            backgroundColor(if (selected()) McColor.primary else McColor.card)
                            allCenter()
                            marginRight(8f)
                        }
                        Text {
                            attr {
                                text("✓")
                                fontSize(13f)
                                color(Color.WHITE)
                                visibility(selected())
                            }
                        }
                    }
        }

        // 已撤回：居中系统提示条
        if (msg.isRecalled) {
            View {
                attr {
                    flex(1f)
                    allCenter()
                }
                Text {
                    attr {
                        text(if (mine) "你撤回了一条消息" else "对方撤回了一条消息")
                        fontSize(11f)
                        color(McColor.textHint)
                    }
                }
            }
        } else {
            View {
                attr {
                    flexDirectionColumn()
                    if (mine) alignItemsFlexEnd() else alignItemsFlexStart()
                    maxWidth(280f)
                }
            View {
                attr {
                    if (mine) {
                        // 自己的气泡：品牌渐变，尖角指向右下（发送方）
                        backgroundLinearGradient(Direction.TO_BOTTOM, *primaryGradient)
                        boxShadow(McColor.shadowBubble)
                        borderRadius(14f, 14f, 14f, 4f)
                    } else {
                        // 对方气泡：白底，尖角指向左下
                        backgroundColor(McColor.card)
                        boxShadow(McColor.shadowCard)
                        borderRadius(14f, 14f, 4f, 14f)
                    }
                    padding(12f)
                }
                // Agent 消息标识（服务端 message_agent / E2EE 端侧 Agent 信封）
                if (msg.senderKind == "agent" && msg.senderAgentName.isNotEmpty()) {
                    Text {
                        attr {
                            text("Agent · ${msg.senderAgentName}")
                            fontSize(11f)
                            fontWeightMedium()
                            color(if (mine) Color(0xCCFFFFFF) else McColor.primary)
                            marginBottom(4f)
                        }
                    }
                }
                // 引用摘要
                if (msg.replyTo != null) {
                    View {
                        attr {
                            backgroundColor(if (mine) Color(0x33FFFFFF) else McColor.textField)
                            borderRadius(8f)
                            padding(8f)
                            marginBottom(8f)
                        }
                        Text {
                            attr {
                                text(
                                    when {
                                        E2eeCodec.isEncrypted(msg.replyTo.content) -> "[加密消息]"
                                        msg.replyTo.msgType == "image" -> "[图片]"
                                        msg.replyTo.msgType == "video" -> "[视频]"
                                        msg.replyTo.msgType == "file" -> "[文件]"
                                        else -> msg.replyTo.content.take(40)
                                    }
                                )
                                fontSize(12f)
                                color(if (mine) Color(0xCCFFFFFF) else McColor.textSub)
                                lines(1)
                            }
                        }
                    }
                }
                if (msg.decrypting) {
                    Text {
                        attr {
                            text("正在解密…")
                            fontSize(14f)
                            color(if (mine) Color.WHITE else McColor.textSub)
                        }
                    }
                } else if (msg.decryptFailed) {
                    Text {
                        attr {
                            text("[无法解密的加密消息]")
                            fontSize(14f)
                            color(if (mine) Color.WHITE else McColor.textSub)
                        }
                    }
                } else if (msg.msgType == "image") {
                    View {
                        event {
                            click { onMedia() }
                        }
                        Image {
                            attr {
                                src(resolveImageUrl(msg.content))
                                width(220f)
                                height(148f)
                                resizeCover()
                                borderRadius(10f)
                            }
                        }
                    }
                } else if (msg.msgType == "text") {
                    Text {
                        attr {
                            text(msg.content)
                            fontSize(15f)
                            lineHeight(21f)
                            color(if (mine) Color.WHITE else McColor.text)
                        }
                    }
                } else if (msg.msgType == "chatcard") {
                    // 合并转发聊天记录卡片
                    chatCardView(msg, mine)
                } else if (msg.msgType == "file") {
                    fileBubble(msg, mine, onMedia)
                } else {
                    // video/audio：点击播放/打开；表情仍占位
                    val clickable = msg.msgType == "video" || msg.msgType == "audio"
                    View {
                        attr {
                            flexDirectionRow()
                            alignItemsCenter()
                        }
                        Text {
                            attr {
                                text(mediaPlaceholder(msg.msgType))
                                fontSize(15f)
                                fontWeightMedium()
                                color(if (mine) Color.WHITE else McColor.text)
                            }
                        }
                        if (clickable) {
                            event {
                                click { onMedia() }
                            }
                        }
                    }
                }
            }
            // 表情回应
            if (msg.reactions.isNotEmpty()) {
                View {
                    attr {
                        flexDirectionRow()
                        marginTop(4f)
                    }
                    for (r in msg.reactions) {
                        View {
                            attr {
                                backgroundColor(if (r.mine) McColor.primarySoft else McColor.card)
                                borderRadius(10f)
                                paddingLeft(6f)
                                paddingRight(6f)
                                paddingTop(2f)
                                paddingBottom(2f)
                                marginRight(4f)
                                flexDirectionRow()
                                alignItemsCenter()
                            }
                            Text {
                                attr {
                                    text("${r.emoji} ${r.count}")
                                    fontSize(11f)
                                    color(if (r.mine) McColor.primary else McColor.textSub)
                                }
                            }
                        }
                    }
                }
            }
            View {
                attr {
                    flexDirectionRow()
                    alignItemsCenter()
                }
                if (favorited()) {
                    Text {
                        attr {
                            text("★")
                            fontSize(11f)
                            color(McColor.warning)
                            marginRight(4f)
                        }
                    }
                }
                Text {
                    attr {
                        text(
                            buildString {
                                when {
                                    failed() -> append("发送失败，点此重试")
                                    msg.isPending() -> append("发送中…")
                                    else -> append(formatTimestamp(msg.createdAt))
                                }
                                if (msg.forwarded) append(" · 转发")
                                if (msg.editedAt != null) append(" · 已编辑")
                            }
                        )
                        fontSize(10f)
                        color(if (failed()) McColor.danger else McColor.textHint)
                        marginTop(4f)
                    }
                }
            }
            }
        }
    }
}

private fun ViewContainer<*, *>.chatInputBar(page: ChatPage) {
    View {
        attr {
            backgroundColor(McColor.card)
            flexDirectionColumn()
            boxShadow(McColor.shadowTopBar)
            // 桌面端输入区居中限宽
            if (isWide(page.viewportWidth)) {
                val inset = maxOf(0f, (page.viewportWidth - 760f) / 2f)
                paddingLeft(inset)
                paddingRight(inset)
            }
        }
        // 引用 / 编辑提示条
        View {
            attr {
                height(if (page.replyTarget == null && page.editing == null) 0f else 34f)
                visibility(page.replyTarget != null || page.editing != null)
                flexDirectionRow()
                alignItemsCenter()
                paddingLeft(if (page.replyTarget == null && page.editing == null) 0f else 16f)
                paddingRight(if (page.replyTarget == null && page.editing == null) 0f else 16f)
            }
            Text {
                attr {
                    text(
                        when {
                            page.editing != null -> "正在编辑消息…"
                            page.replyTarget != null -> "回复：${page.replyTarget?.content?.take(30) ?: ""}"
                            else -> " "
                        }
                    )
                    fontSize(12f)
                    color(McColor.textSub)
                    flex(1f)
                    lines(1)
                }
            }
            Text {
                attr {
                    text("✕")
                    fontSize(14f)
                    color(McColor.textHint)
                    marginLeft(8f)
                }
                event {
                    click {
                        page.replyTarget = null
                        if (page.editing != null) {
                            page.editing = null
                            page.input = ""
                            page.inputRef?.view?.setText("")
                        }
                    }
                }
            }
        }
        View {
            attr {
                height(56f)
                flexDirectionRow()
                alignItemsCenter()
                padding(8f)
            }
            // @ 提醒按钮（仅群聊）
            if (page.convType == 2) {
                View {
                    attr {
                        width(40f)
                        height(40f)
                        borderRadius(20f)
                        backgroundColor(McColor.textField)
                        allCenter()
                        marginRight(8f)
                    }
                    Text {
                        attr {
                            text("@")
                            fontSize(18f)
                            fontWeightBold()
                            color(McColor.primary)
                        }
                    }
                    event {
                        click { page.openMentionPicker() }
                    }
                }
            }
            // 附件按钮（展开图片 / 文件 / 语音 / 表情面板）
            View {
                attr {
                    width(40f)
                    height(40f)
                    borderRadius(20f)
                    backgroundColor(if (page.recording) McColor.danger else McColor.textField)
                    allCenter()
                    marginRight(8f)
                }
                Text {
                    attr {
                        text(if (page.recording) "停" else "＋")
                        fontSize(if (page.recording) 14f else 22f)
                        fontWeightMedium()
                        color(if (page.recording) Color.WHITE else McColor.primary)
                    }
                }
                event {
                    click { page.showAttachSheet = true }
                }
            }
            Input {
                ref { page.inputRef = it }
                attr {
                    flex(1f)
                    height(40f)
                    fontSize(15f)
                    color(McColor.text)
                    placeholderColor(McColor.textHint)
                    backgroundColor(McColor.textField)
                    borderRadius(20f)
                    placeholder(if (page.editing != null) "编辑消息…" else "发消息…")
                }
                event {
                    textDidChange { page.onInputChanged(it.text) }
                }
            }
            View {
                attr {
                    width(64f)
                    height(40f)
                    borderRadius(20f)
                    if (page.input.isBlank()) {
                        backgroundLinearGradient(
                            Direction.TO_BOTTOM,
                            ColorStop(McColor.divider, 0f),
                            ColorStop(McColor.divider, 1f),
                        )
                    } else {
                        backgroundLinearGradient(Direction.TO_BOTTOM, *primaryGradient)
                    }
                    allCenter()
                    marginLeft(8f)
                }
                Text {
                    attr {
                        text(if (page.editing != null) "保存" else "发送")
                        fontSize(14f)
                        fontWeightMedium()
                        color(if (page.input.isBlank()) McColor.textHint else Color.WHITE)
                    }
                }
                event {
                    click { page.send() }
                }
            }
        }
    }
}

/** 群成员行 */
private fun ViewContainer<*, *>.memberRow(
    m: com.modernchat.mobile.data.model.ConversationMemberDto,
    onPick: () -> Unit = {},
    onLongPress: () -> Unit = {},
) {
    View {
        attr {
            height(56f)
            flexDirectionRow()
            alignItemsCenter()
            marginBottom(4f)
        }
        event {
            click { onPick() }
            longPress { onLongPress() }
        }
        mcAvatar(colorFromHex(m.user.avatarColor), m.user.nickname, 40f)
        View {
            attr {
                flex(1f)
                flexDirectionColumn()
                marginLeft(12f)
            }
            Text {
                attr {
                    text(m.user.nickname)
                    fontSize(15f)
                    fontWeightMedium()
                    color(McColor.text)
                }
            }
            Text {
                attr {
                    text("@${m.user.username}")
                    fontSize(11f)
                    color(McColor.textSub)
                    marginTop(2f)
                }
            }
        }
        Text {
            attr {
                text(
                    when (m.role) {
                        "owner" -> "群主"
                        "admin" -> "管理员"
                        else -> ""
                    }
                )
                fontSize(11f)
                color(McColor.primary)
            }
        }
    }
}

/** 长按菜单项 */
private fun ViewContainer<*, *>.actionMenuItem(text: String, danger: Boolean = false, onClick: () -> Unit) {    View {
        attr {
            height(46f)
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

/** 附件面板选项 */
private fun ViewContainer<*, *>.attachOption(title: String, desc: String, onClick: () -> Unit) {
    View {
        attr {
            flex(1f)
            height(84f)
            borderRadius(12f)
            backgroundColor(McColor.textField)
            allCenter()
            flexDirectionColumn()
            marginRight(8f)
        }
        Text {
            attr {
                text(title)
                fontSize(15f)
                fontWeightMedium()
                color(McColor.text)
            }
        }
        Text {
            attr {
                text(desc)
                fontSize(10f)
                color(McColor.textHint)
                marginTop(4f)
            }
        }
        event { click { onClick() } }
    }
}

/** 文件消息气泡：文件标签 + 文件名，点击下载 / 打开 */
private fun ViewContainer<*, *>.fileBubble(msg: MessageDto, mine: Boolean, onOpen: () -> Unit) {
    val file = parseFileContent(msg.content)
    View {
        attr {
            flexDirectionRow()
            alignItemsCenter()
        }
        event { click { onOpen() } }
        View {
            attr {
                width(40f)
                height(40f)
                borderRadius(10f)
                backgroundColor(if (mine) Color(0x33FFFFFF) else McColor.primarySoft)
                allCenter()
            }
            Text {
                attr {
                    text("文")
                    fontSize(15f)
                    fontWeightBold()
                    color(if (mine) Color.WHITE else McColor.primary)
                }
            }
        }
        View {
            attr {
                flexDirectionColumn()
                marginLeft(10f)
                maxWidth(170f)
            }
            Text {
                attr {
                    text(file.name)
                    fontSize(14f)
                    fontWeightMedium()
                    color(if (mine) Color.WHITE else McColor.text)
                    lines(2)
                    textOverFlowTail()
                }
            }
            Text {
                attr {
                    text("点击打开")
                    fontSize(11f)
                    color(if (mine) Color(0xCCFFFFFF) else McColor.textHint)
                    marginTop(2f)
                }
            }
        }
    }
}

/** 图片消息的 content 是存储路径（/uploads/...），渲染前拼上服务端地址 */
private fun resolveImageUrl(content: String): String {
    if (content.isBlank()) return ""
    return if (content.startsWith("http")) content else "${ChatRuntime.baseUrl}$content"
}

/** 非 text/image 消息的占位文案 */
private fun mediaPlaceholder(msgType: String): String = when (msgType) {
    "video" -> "[视频]"
    "audio" -> "[语音]"
    "file" -> "[文件]"
    "sticker" -> "[表情]"
    "chatcard" -> "[聊天记录]"
    else -> "[$msgType]"
}

/** 合并转发聊天记录卡片：解析 JSON，展示标题 + 摘要列表 */
private fun ViewContainer<*, *>.chatCardView(msg: MessageDto, mine: Boolean) {
    val card = runCatching {
        ApiClient.json.decodeFromString(ChatCardDto.serializer(), msg.content)
    }.getOrNull()
    View {
        attr {
            backgroundColor(if (mine) Color(0x33FFFFFF) else McColor.textField)
            borderRadius(10f)
            padding(10f)
        }
        Text {
            attr {
                text(card?.title?.ifEmpty { "聊天记录" } ?: "聊天记录")
                fontSize(13f)
                fontWeightBold()
                color(if (mine) Color.WHITE else McColor.text)
                marginBottom(6f)
            }
        }
        if (card != null && card.items.isNotEmpty()) {
            View {
                attr {
                    flexDirectionColumn()
                }
                for (item in card.items) {
                    Text {
                        attr {
                            text("${item.n}：${item.c}")
                            fontSize(12f)
                            color(if (mine) Color.WHITE else McColor.textSub)
                            marginBottom(3f)
                        }
                    }
                }
            }
        }
    }
}

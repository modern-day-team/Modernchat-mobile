package com.modernchat.mobile.pages

import com.modernchat.mobile.data.crypto.E2eeCodec
import com.modernchat.mobile.data.model.ConversationDto
import com.modernchat.mobile.data.model.MessageDto
import com.modernchat.mobile.data.model.WsMessageFrame
import com.modernchat.mobile.data.net.ApiClient
import com.modernchat.mobile.platform.formatTimestamp
import com.modernchat.mobile.platform.newClientMsgId
import com.modernchat.mobile.util.runOnKuikly
import com.modernchat.mobile.runtime.ChatRuntime
import com.modernchat.mobile.storage.ChatCache
import com.modernchat.mobile.ui.McColor
import com.modernchat.mobile.ui.colorFromHex
import com.modernchat.mobile.ui.mcAvatar
import com.modernchat.mobile.ui.mcTopBar
import com.modernchat.mobile.ui.primaryGradient
import com.tencent.kuikly.core.annotations.Page
import com.tencent.kuikly.core.base.Color
import com.tencent.kuikly.core.base.ColorStop
import com.tencent.kuikly.core.base.Direction
import com.tencent.kuikly.core.base.ViewBuilder
import com.tencent.kuikly.core.base.ViewContainer
import com.tencent.kuikly.core.base.ViewRef
import com.tencent.kuikly.core.directives.vfor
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
                else -> Unit
            }
        }
    }

    override fun created() {
        super.created()
        convId = pageData.params.optInt("convId", 0).toLong()
        title = pageData.params.optString("title", "会话")
        convType = pageData.params.optInt("convType", 1)
        memberCount = pageData.params.optInt("memberCount", 0)
        announcement = pageData.params.optString("announcement", "")
        myId = ChatRuntime.me?.id ?: 0L
        ChatRuntime.addFrameListener(frameListener)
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
        return super.createExternalModules() ?: mutableMapOf()
    }

    override fun viewDidLoad() {
        super.viewDidLoad()
        loadCachedMessages()
        loadLatest()
    }

    override fun pageWillDestroy() {
        super.pageWillDestroy()
        ChatRuntime.removeFrameListener(frameListener)
        persistMessages()
    }

    override fun body(): ViewBuilder {
        val ctx = this
        return {
            attr {
                backgroundColor(McColor.background)
                flexDirectionColumn()
            }

            val memberAction: (() -> Unit)? = if (ctx.convType == 2) {
                { ctx.openMembers() }
            } else {
                null
            }
            mcTopBar(
                title = ctx.title,
                showBack = true,
                onBack = { ctx.close() },
                rightText = if (ctx.convType == 2) "成员" else "",
                onRight = memberAction,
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
                    paddingLeft(12f)
                    paddingRight(12f)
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
                        onLongPress = { ctx.actionTarget = msg },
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
                            memberRow(m)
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
     * 发送图片消息：上传占位字节 → mock 返回示例图 URL → WS 发 image 帧。
     * 占位字节仅用于打通"上传 → 传输 → 渲染"链路，真实相册选图后续接原生桥。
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
            "file" -> media.openMedia(msg.content, "file")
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

    private fun close() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).closePage()
    }
}

private fun ViewContainer<*, *>.chatMessageRow(
    msg: MessageDto,
    mine: Boolean,
    failed: () -> Boolean,
    onLongPress: () -> Unit,
    onMedia: () -> Unit,
    onRetry: () -> Unit,
) {
    View {
        attr {
            flexDirectionRow()
            if (mine) justifyContentFlexEnd() else justifyContentFlexStart()
            marginBottom(10f)
        }
        event {
            longPress { onLongPress() }
            click { if (failed()) onRetry() }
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
                } else {
                    // video/audio/file：点击播放/打开；表情/卡片仍占位
                    val clickable = msg.msgType == "video" || msg.msgType == "audio" || msg.msgType == "file"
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

private fun ViewContainer<*, *>.chatInputBar(page: ChatPage) {
    View {
        attr {
            backgroundColor(McColor.card)
            flexDirectionColumn()
            boxShadow(McColor.shadowTopBar)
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
            // 图片按钮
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
                        text("图片")
                        fontSize(12f)
                        color(McColor.text)
                    }
                }
                event {
                    click { page.sendImage() }
                }
            }
            // 语音按钮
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
                        text(if (page.recording) "停止" else "语音")
                        fontSize(12f)
                        color(if (page.recording) Color.WHITE else McColor.text)
                    }
                }
                event {
                    click { page.toggleRecord() }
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
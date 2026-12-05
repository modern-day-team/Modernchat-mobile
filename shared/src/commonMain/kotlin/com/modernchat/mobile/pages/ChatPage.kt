package com.modernchat.mobile.pages

import com.modernchat.mobile.data.model.MessageDto
import com.modernchat.mobile.data.model.WsMessageFrame
import com.modernchat.mobile.data.net.ApiClient
import com.modernchat.mobile.platform.formatTimestamp
import com.modernchat.mobile.platform.newClientMsgId
import com.modernchat.mobile.util.runOnKuikly
import com.modernchat.mobile.runtime.ChatRuntime
import com.modernchat.mobile.ui.McColor
import com.modernchat.mobile.ui.mcTopBar
import com.tencent.kuikly.core.annotations.Page
import com.tencent.kuikly.core.base.Color
import com.tencent.kuikly.core.base.ViewBuilder
import com.tencent.kuikly.core.base.ViewContainer
import com.tencent.kuikly.core.base.ViewRef
import com.tencent.kuikly.core.directives.vfor
import com.modernchat.mobile.util.McLog
import com.tencent.kuikly.core.module.RouterModule
import com.tencent.kuikly.core.pager.Pager
import com.tencent.kuikly.core.reactive.handler.observable
import com.tencent.kuikly.core.reactive.handler.observableList
import com.tencent.kuikly.core.timer.setTimeout
import com.tencent.kuikly.core.views.Input
import com.tencent.kuikly.core.views.InputView
import com.tencent.kuikly.core.views.List
import com.tencent.kuikly.core.views.ListView
import com.tencent.kuikly.core.views.Text
import com.tencent.kuikly.core.views.View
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

    internal val messages by observableList<MessageDto>()
    internal val failedIds by observableList<String>()

    internal var inputRef: ViewRef<InputView>? = null
    internal var listRef: ViewRef<ListView<*, *>>? = null

    private val frameListener: (JsonObject) -> Unit = { frame ->
        runOnKuikly {
            when (frame["type"]?.jsonPrimitive?.content) {
                "message" -> onIncomingMessage(frame)
                "error" -> onErrorFrame(frame)
                else -> Unit
            }
        }
    }

    override fun created() {
        super.created()
        convId = pageData.params.optInt("convId", 0).toLong()
        title = pageData.params.optString("title", "会话")
        myId = ChatRuntime.me?.id ?: 0L
        ChatRuntime.addFrameListener(frameListener)
    }

    override fun viewDidLoad() {
        super.viewDidLoad()
        loadLatest()
    }

    override fun pageWillDestroy() {
        super.pageWillDestroy()
        ChatRuntime.removeFrameListener(frameListener)
    }

    override fun body(): ViewBuilder {
        val ctx = this
        return {
            attr {
                backgroundColor(McColor.background)
                flexDirectionColumn()
            }

            mcTopBar(title = ctx.title, backText = "返回", onBack = { ctx.close() })

            Text {
                attr {
                    text(ctx.error.ifEmpty { " " })
                    fontSize(12f)
                    color(McColor.danger)
                    marginLeft(12f)
                    opacity(if (ctx.error.isEmpty()) 0f else 1f)
                }
            }

            List {
                ref { ctx.listRef = it }
                attr {
                    flex(1f)
                    padding(12f)
                }

                // 加载更早消息：没有更多时用透明度隐藏，保留 attr 级绑定
                View {
                    attr {
                        height(32f)
                        allCenter()
                        opacity(if (ctx.hasMore) 1f else 0f)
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
                        mine = msg.senderId == ctx.myId || msg.isPending(),
                        failed = ctx.failedIds.contains(msg.clientMsgId),
                    )
                }
            }

            chatInputBar(ctx)
        }
    }

    // ---- 数据 ----

    private fun loadLatest() {
        ChatRuntime.io {
            runCatching { ChatRuntime.loadMessages(convId) }
                .onSuccess { page ->
                    runOnKuikly {
                        messages.diffUpdate(page.messages.reversed())
                        hasMore = page.hasMore
                        error = ""
                        scrollToBottom()
                        markReadLatest()
                    }
                }
                .onFailure { e ->
                    McLog.e("MC", "load messages failed: ${e.message}")
                    runOnKuikly { error = e.message ?: "加载消息失败" }
                }
        }
    }

    internal fun loadMore() {
        if (loadingMore) return
        val oldest = messages.firstOrNull { it.id > 0 } ?: return
        loadingMore = true
        ChatRuntime.io {
            runCatching { ChatRuntime.loadMessages(convId, beforeId = oldest.id) }
                .onSuccess { page ->
                    runOnKuikly {
                        val older = page.messages.reversed().filter { olderMsg ->
                            messages.none { it.id > 0 && it.id == olderMsg.id }
                        }
                        messages.diffUpdate(older + messages.toList())
                        hasMore = page.hasMore
                        loadingMore = false
                    }
                }
                .onFailure { e ->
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

        val clientMsgId = newClientMsgId()
        val optimistic = MessageDto(
            id = 0,
            conversationId = convId,
            senderId = myId,
            clientMsgId = clientMsgId,
            content = text,
            createdAt = "",
        )
        messages.diffUpdate(messages.toList() + optimistic)
        input = ""
        inputRef?.view?.setText("")

        if (!ChatRuntime.sendChat(convId, text, clientMsgId)) {
            failedIds.add(clientMsgId)
        }
        scrollToBottom()
    }

    private fun onIncomingMessage(frame: JsonObject) {
        val parsed = runCatching {
            ApiClient.json.decodeFromJsonElement(WsMessageFrame.serializer(), frame)
        }.getOrNull() ?: return
        if (parsed.convId != convId) return

        val dto = MessageDto(
            id = parsed.id,
            conversationId = parsed.convId,
            senderId = parsed.from?.id ?: 0L,
            clientMsgId = parsed.clientMsgId,
            msgType = parsed.msgType,
            content = parsed.content,
            createdAt = parsed.createdAt,
        )

        val current = messages.toList()
        val pendingIndex = current.indexOfFirst { it.isPending() && it.clientMsgId == dto.clientMsgId }
        val next = when {
            pendingIndex >= 0 -> current.toMutableList().also { it[pendingIndex] = dto }
            dto.id > 0 && current.any { it.id == dto.id } -> current
            else -> current + dto
        }
        messages.diffUpdate(next)
        failedIds.remove(dto.clientMsgId)
        scrollToBottom()
        markReadLatest()
    }

    private fun onErrorFrame(frame: JsonObject) {
        val clientMsgId = frame["clientMsgId"]?.jsonPrimitive?.content ?: return
        if (!failedIds.contains(clientMsgId)) {
            failedIds.add(clientMsgId)
        }
    }

    private fun markReadLatest() {
        val last = messages.lastOrNull { it.id > 0 } ?: return
        ChatRuntime.sendRead(convId, last.id)
    }

    private fun scrollToBottom() {
        setTimeout(pagerId, 60) {
            listRef?.view?.setContentOffset(0f, 99999f, true)
        }
    }

    private fun close() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).closePage()
    }
}

private fun ViewContainer<*, *>.chatMessageRow(msg: MessageDto, mine: Boolean, failed: Boolean) {
    View {
        attr {
            flexDirectionRow()
            if (mine) justifyContentFlexEnd() else justifyContentFlexStart()
            marginBottom(8f)
        }
        View {
            attr {
                flexDirectionColumn()
                if (mine) alignItemsFlexEnd() else alignItemsFlexStart()
            }
            View {
                attr {
                    backgroundColor(if (mine) McColor.primary else McColor.card)
                    borderRadius(12f)
                    padding(10f)
                }
                Text {
                    attr {
                        text(msg.content)
                        fontSize(15f)
                        color(if (mine) Color.WHITE else McColor.text)
                    }
                }
            }
            Text {
                attr {
                    text(
                        when {
                            failed -> "发送失败"
                            msg.isPending() -> "发送中…"
                            else -> formatTimestamp(msg.createdAt)
                        }
                    )
                    fontSize(10f)
                    color(if (failed) McColor.danger else McColor.textSub)
                    marginTop(3f)
                }
            }
        }
    }
}

private fun ViewContainer<*, *>.chatInputBar(page: ChatPage) {
    View {
        attr {
            height(56f)
            backgroundColor(McColor.card)
            flexDirectionRow()
            alignItemsCenter()
            padding(8f)
        }
        Input {
            ref { page.inputRef = it }
            attr {
                flex(1f)
                height(40f)
                fontSize(15f)
                color(McColor.text)
                placeholderColor(McColor.textSub)
                backgroundColor(McColor.background)
                borderRadius(18f)
                placeholder("发消息…")
            }
            event {
                textDidChange { page.input = it.text }
            }
        }
        View {
            attr {
                width(60f)
                height(38f)
                borderRadius(8f)
                backgroundColor(if (page.input.isBlank()) McColor.divider else McColor.primary)
                allCenter()
                marginLeft(8f)
            }
            Text {
                attr {
                    text("发送")
                    fontSize(14f)
                    color(if (page.input.isBlank()) McColor.textSub else Color.WHITE)
                }
            }
            event {
                click { page.send() }
            }
        }
    }
}
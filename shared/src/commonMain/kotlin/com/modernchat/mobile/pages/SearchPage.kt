package com.modernchat.mobile.pages

import com.modernchat.mobile.data.model.SearchHitDto
import com.modernchat.mobile.config.AppConfig
import com.modernchat.mobile.platform.formatTimestamp
import com.modernchat.mobile.runtime.ChatRuntime
import com.modernchat.mobile.ui.McColor
import com.modernchat.mobile.ui.mcTopBar
import com.modernchat.mobile.util.McLog
import com.modernchat.mobile.util.runOnKuikly
import com.modernchat.mobile.storage.Prefs
import com.tencent.kuikly.core.annotations.Page
import com.tencent.kuikly.core.base.ViewBuilder
import com.tencent.kuikly.core.base.ViewContainer
import com.tencent.kuikly.core.directives.vfor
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
 * 消息搜索页：全局按关键词搜索历史消息，点结果跳到对应会话。
 * 对应后端 GET /api/search/messages?kw=&limit=
 */
@Page("Search")
internal class SearchPage : Pager() {

    private val hits by observableList<SearchHitDto>()
    private var kw by observable("")
    private var loading by observable(false)
    private var hint by observable("输入关键词搜索历史消息")

    override fun created() {
        super.created()
        ChatRuntime.restoreFromPrefs()
        // 深色模式跟随（Theme.applyDark 重建色板）
        McColor.applyDark(Prefs.get(AppConfig.PREF_DARK_MODE) == "1")
    }

    override fun body(): ViewBuilder {
        val ctx = this
        return {
            attr {
                backgroundColor(McColor.background)
                flexDirectionColumn()
            }

            mcTopBar(
                title = "搜索消息",
                showBack = true,
                onBack = { ctx.close() },
            )

            // 搜索输入行
            View {
                attr {
                    flexDirectionRow()
                    alignItemsCenter()
                    padding(12f)
                    backgroundColor(McColor.card)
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
                        placeholder("搜索消息内容…")
                    }
                    event {
                        textDidChange { ctx.kw = it.text }
                    }
                }
                View {
                    attr {
                        width(64f)
                        height(40f)
                        borderRadius(20f)
                        backgroundColor(McColor.primary)
                        allCenter()
                        marginLeft(10f)
                    }
                    Text {
                        attr {
                            text(if (ctx.loading) "…" else "搜索")
                            fontSize(15f)
                            fontWeightMedium()
                            color(McColor.card)
                        }
                    }
                    event {
                        click { ctx.doSearch() }
                    }
                }
            }

            // 结果统计 / 空态提示
            Text {
                attr {
                    text(
                        when {
                            ctx.loading -> "搜索中…"
                            ctx.hint.isNotEmpty() -> ctx.hint
                            else -> "找到 ${ctx.hits.size} 条结果"
                        }
                    )
                    fontSize(12f)
                    color(McColor.textHint)
                    marginLeft(16f)
                    marginTop(10f)
                    marginBottom(2f)
                }
            }

            List {
                attr {
                    flex(1f)
                    paddingLeft(12f)
                    paddingRight(12f)
                    paddingTop(4f)
                }
                vfor({ ctx.hits }) { hit ->
                    searchHitRow(hit) { ctx.openHit(hit) }
                }
            }
        }
    }

    // ---- 行为 ----

    private fun doSearch() {
        val keyword = kw.trim()
        if (keyword.isEmpty()) {
            hint = "请输入关键词"
            return
        }
        // 防重复请求：请求中再点搜索直接忽略
        if (loading) return
        loading = true
        hint = ""
        ChatRuntime.io {
            runCatching { ChatRuntime.searchMessages(keyword, limit = 30) }
                .onSuccess { list ->
                    runOnKuikly {
                        hits.diffUpdate(list)
                        loading = false
                        hint = if (list.isEmpty()) "没有找到匹配的消息" else ""
                    }
                }
                .onFailure { e ->
                    McLog.e("MC", "search failed: ${e.message}")
                    runOnKuikly {
                        loading = false
                        hint = e.message ?: "搜索失败"
                    }
                }
        }
    }

    private fun openHit(hit: SearchHitDto) {
        val data = JSONObject()
        data.put("convId", hit.conversationId.toInt())
        data.put("title", hit.convName)
        data.put("convType", hit.convType)
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("Chat", data)
    }

    private fun close() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).closePage()
    }
}

private fun ViewContainer<*, *>.searchHitRow(hit: SearchHitDto, onClick: () -> Unit) {
    View {
        attr {
            flexDirectionColumn()
            backgroundColor(McColor.card)
            borderRadius(14f)
            boxShadow(McColor.shadowCard)
            padding(12f)
            marginBottom(8f)
        }
        View {
            attr {
                flexDirectionRow()
                alignItemsCenter()
            }
            Text {
                attr {
                    text(hit.convName.ifBlank { "会话 #${hit.conversationId}" })
                    fontSize(14f)
                    fontWeightMedium()
                    color(McColor.primary)
                    flex(1f)
                    lines(1)
                    textOverFlowTail()
                }
            }
            Text {
                attr {
                    text(formatTimestamp(hit.createdAt))
                    fontSize(11f)
                    color(McColor.textHint)
                }
            }
        }
        Text {
            attr {
                text("${hit.senderNickname.ifBlank { "用户${hit.senderId}" }}：${hit.content}")
                fontSize(14f)
                color(McColor.text)
                marginTop(6f)
                lines(2)
                textOverFlowTail()
            }
        }
        event {
            click { onClick() }
        }
    }
}

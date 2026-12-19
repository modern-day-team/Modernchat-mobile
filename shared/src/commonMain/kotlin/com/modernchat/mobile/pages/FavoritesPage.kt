package com.modernchat.mobile.pages

import com.modernchat.mobile.config.AppConfig
import com.modernchat.mobile.data.model.FavoriteItemDto
import com.modernchat.mobile.platform.formatTimestamp
import com.modernchat.mobile.runtime.ChatRuntime
import com.modernchat.mobile.storage.Prefs
import com.modernchat.mobile.ui.McColor
import com.modernchat.mobile.util.McLog
import com.modernchat.mobile.util.runOnKuikly
import com.tencent.kuikly.core.annotations.Page
import com.tencent.kuikly.core.base.ViewBuilder
import com.tencent.kuikly.core.base.ViewContainer
import com.tencent.kuikly.core.directives.vfor
import com.tencent.kuikly.core.module.RouterModule
import com.tencent.kuikly.core.nvi.serialization.json.JSONObject
import com.tencent.kuikly.core.pager.Pager
import com.tencent.kuikly.core.reactive.handler.observable
import com.tencent.kuikly.core.reactive.handler.observableList
import com.tencent.kuikly.core.views.List
import com.tencent.kuikly.core.views.Text
import com.tencent.kuikly.core.views.View

/**
 * 我的收藏：pageDidAppear 拉 GET /api/favorites（上限 100）。
 * 行 = 会话名 + 消息摘要 + 收藏时间；点击 openPage 跳 Chat（convId/title/convType）。
 */
@Page("Favorites")
internal class FavoritesPage : Pager() {

    internal val favorites by observableList<FavoriteItemDto>()
    internal var notice by observable("")
    internal var loading by observable(true)
    internal var darkMode by observable(false)

    override fun created() {
        super.created()
        ChatRuntime.restoreFromPrefs()
        darkMode = Prefs.get(AppConfig.PREF_DARK_MODE) == "1"
        McColor.applyDark(darkMode)
    }

    override fun pageDidAppear() {
        super.pageDidAppear()
        loadFavorites()
    }

    private fun loadFavorites() {
        loading = true
        ChatRuntime.io {
            runCatching { ChatRuntime.loadFavorites(100) }
                .onSuccess { list ->
                    runOnKuikly {
                        favorites.diffUpdate(list)
                        loading = false
                    }
                }
                .onFailure { e ->
                    McLog.e("MC", "load favorites failed: ${e.message}")
                    runOnKuikly {
                        loading = false
                        notice = (e as? com.modernchat.mobile.data.net.ApiException)?.message ?: "加载失败"
                    }
                }
        }
    }

    internal fun openChat(item: FavoriteItemDto) {
        val data = JSONObject()
        data.put("convId", item.conversationId.toInt())
        data.put("title", item.convName.ifEmpty { "会话" })
        data.put("convType", item.convType)
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("Chat", data)
    }

    private fun close() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).closePage()
    }

    override fun body(): ViewBuilder {
        val ctx = this
        return {
            attr {
                backgroundColor(McColor.background)
                flexDirectionColumn()
            }

            // 顶栏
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
                        click { ctx.close() }
                    }
                }
                Text {
                    attr {
                        text("我的收藏")
                        fontSize(17f)
                        fontWeightMedium()
                        color(McColor.text)
                        flex(1f)
                    }
                }
            }

            // 提示条（空时高度归零，避免占位）
            View {
                attr {
                    height(if (ctx.notice.isEmpty()) 0f else 42f)
                    visibility(ctx.notice.isNotEmpty())
                    marginLeft(if (ctx.notice.isEmpty()) 0f else 12f)
                    marginRight(if (ctx.notice.isEmpty()) 0f else 12f)
                    marginTop(if (ctx.notice.isEmpty()) 0f else 8f)
                    backgroundColor(McColor.dangerSoft)
                    borderRadius(8f)
                    paddingLeft(if (ctx.notice.isEmpty()) 0f else 10f)
                    flexDirectionRow()
                    alignItemsCenter()
                }
                Text {
                    attr {
                        text(ctx.notice)
                        fontSize(12f)
                        color(McColor.danger)
                        lines(1)
                    }
                }
            }

            List {
                attr {
                    flex(1f)
                    paddingLeft(12f)
                    paddingRight(12f)
                    paddingTop(8f)
                }
                // 加载中 / 空态提示（高度归零隐藏，避免占位空白）
                View {
                    attr {
                        height(if (ctx.loading || ctx.favorites.isEmpty()) 120f else 0f)
                        visibility(ctx.loading || ctx.favorites.isEmpty())
                        allCenter()
                        flexDirectionColumn()
                    }
                    Text {
                        attr {
                            text(if (ctx.loading) "加载中…" else "暂无收藏")
                            fontSize(15f)
                            fontWeightMedium()
                            color(McColor.textSub)
                        }
                    }
                    Text {
                        attr {
                            text(if (ctx.loading) "" else "在聊天页长按消息即可收藏")
                            fontSize(12f)
                            color(McColor.textHint)
                            marginTop(8f)
                        }
                    }
                }
                vfor({ ctx.favorites }) { item ->
                    favoriteRow(item) { ctx.openChat(item) }
                }
            }
        }
    }
}

/** 收藏行：星标 + 会话名 + 消息摘要 + 收藏时间 */
private fun ViewContainer<*, *>.favoriteRow(item: FavoriteItemDto, onClick: () -> Unit) {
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
        Text {
            attr {
                text("★")
                fontSize(18f)
                color(McColor.warning)
                marginRight(10f)
            }
        }
        View {
            attr {
                flex(1f)
                flexDirectionColumn()
            }
            Text {
                attr {
                    text(item.convName.ifEmpty { "会话" })
                    fontSize(15f)
                    fontWeightMedium()
                    color(McColor.text)
                    lines(1)
                }
            }
            Text {
                attr {
                    text(item.content)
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
                    text(formatTimestamp(item.createdAt))
                    fontSize(11f)
                    color(McColor.textHint)
                }
            }
        }
        event {
            click { onClick() }
        }
    }
}

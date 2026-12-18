package com.modernchat.mobile.pages

import com.modernchat.mobile.data.model.ConversationDto
import com.modernchat.mobile.data.model.FriendItemDto
import com.modernchat.mobile.data.net.ApiException
import com.modernchat.mobile.config.AppConfig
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
import com.modernchat.mobile.util.McLog
import com.tencent.kuikly.core.module.RouterModule
import com.tencent.kuikly.core.nvi.serialization.json.JSONObject
import com.tencent.kuikly.core.pager.Pager
import com.tencent.kuikly.core.reactive.handler.observable
import com.tencent.kuikly.core.reactive.handler.observableList
import com.tencent.kuikly.core.reactive.handler.observableSet
import com.tencent.kuikly.core.views.Input
import com.tencent.kuikly.core.views.List
import com.tencent.kuikly.core.views.Text
import com.tencent.kuikly.core.views.View

/**
 * 建群弹层页（FriendsPage / HomePage 通过 openPage 打开）。
 * 输入群名 + 好友多选（observableSet 记录选中 id）→ createGroup(name)，
 * 群创建成功后对新群 inviteMembers 邀请所选好友，再 openChat 跳群聊天页。
 */
@Page("GroupCreate")
internal class GroupCreateSheet : Pager() {

    internal val candidates by observableList<FriendItemDto>()
    /** 选中的好友 id（observableSet 驱动选中态） */
    internal val selectedIds by observableSet<Long>()
    internal var groupName by observable("")
    internal var creating by observable(false)
    internal var error by observable("")
    internal var notice by observable("")

    override fun created() {
        super.created()
        ChatRuntime.restoreFromPrefs()
        // 深色模式跟随（Theme.applyDark 重建色板）
        McColor.applyDark(Prefs.get(AppConfig.PREF_DARK_MODE) == "1")
        loadFriends()
    }

    override fun pageDidAppear() {
        super.pageDidAppear()
        loadFriends()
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
                        text("创建群聊")
                        fontSize(17f)
                        fontWeightMedium()
                        color(McColor.text)
                        flex(1f)
                    }
                }
            }

            // 提示 / 错误条（attr 绑定显隐，空时高度归零）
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

            // 群名输入
            View {
                attr {
                    marginLeft(12f)
                    marginRight(12f)
                    marginTop(8f)
                }
                Input {
                    attr {
                        height(44f)
                        fontSize(15f)
                        color(McColor.text)
                        placeholderColor(McColor.textHint)
                        backgroundColor(McColor.textField)
                        borderRadius(10f)
                        placeholder("输入群名称")
                    }
                    event {
                        textDidChange { input ->
                            ctx.groupName = input.text
                            ctx.error = ""
                        }
                    }
                }
            }

            // 好友多选（vfor 需要 ObservableList；选中态由 observableSet 驱动）
            Text {
                attr {
                    text("选择成员（可选，创建后可邀请）")
                    fontSize(12f)
                    color(McColor.textHint)
                    marginLeft(16f)
                    marginTop(12f)
                    marginBottom(6f)
                }
            }
            List {
                attr {
                    flex(1f)
                    paddingLeft(12f)
                    paddingRight(12f)
                }
                View {
                    attr {
                        height(if (ctx.candidates.isEmpty()) 60f else 0f)
                        visibility(ctx.candidates.isEmpty())
                        allCenter()
                    }
                    Text {
                        attr {
                            text("暂无好友可邀请")
                            fontSize(12f)
                            color(McColor.textHint)
                        }
                    }
                }
                vfor({ ctx.candidates }) { item ->
                    groupMemberRow(item, isSelected = { ctx.selectedIds.contains(item.friend.id) }) {
                        ctx.toggleFriend(item)
                    }
                }
            }

            // 创建按钮
            View {
                attr {
                    marginLeft(12f)
                    marginRight(12f)
                    marginTop(12f)
                    marginBottom(12f)
                    height(48f)
                    borderRadius(10f)
                    backgroundColor(if (ctx.creating) McColor.textField else McColor.primary)
                    allCenter()
                }
                Text {
                    attr {
                        text(if (ctx.creating) "创建中…" else "创建群聊")
                        fontSize(15f)
                        fontWeightMedium()
                        color(if (ctx.creating) McColor.textHint else Color.WHITE)
                    }
                }
                event {
                    click { ctx.createGroup() }
                }
            }
        }
    }

    // ---- 行为 ----

    private fun loadFriends() {
        ChatRuntime.io {
            runCatching { ChatRuntime.loadFriends() }
                .onSuccess { list -> runOnKuikly { candidates.diffUpdate(list) } }
                .onFailure { e -> runOnKuikly { error = (e as? ApiException)?.message ?: "加载好友失败" } }
        }
    }

    /** 点击好友行切换选中态（observableSet add/remove 驱动 UI） */
    internal fun toggleFriend(item: FriendItemDto) {
        val id = item.friend.id
        if (!selectedIds.add(id)) selectedIds.remove(id)
    }

    /** 创建：createGroup(name) → inviteMembers(convId, 所选好友) → openChat */
    internal fun createGroup() {
        val name = groupName.trim()
        if (name.isEmpty()) {
            error = "请输入群名称"
            return
        }
        if (creating) return
        // 在业务线程快照选中id，避免跨线程读 ObservableSet
        val ids = selectedIds.toList()
        creating = true
        error = ""
        ChatRuntime.io {
            runCatching { ChatRuntime.createGroup(name) }
                .onSuccess { conv ->
                    // 成员自动含创建者；所选好友通过 inviteMembers 拉进群
                    runCatching { ChatRuntime.inviteMembers(conv.id, ids) }
                        .onSuccess {
                            runOnKuikly {
                                notice = if (ids.isEmpty()) "群聊已创建" else "群聊已创建，已邀请 ${ids.size} 位好友"
                                openChat(conv)
                                close()
                            }
                        }
                        .onFailure { e ->
                            McLog.e("GR", "invite members failed: ${e.message}")
                            runOnKuikly {
                                notice = "群已创建，但邀请成员失败：${(e as? ApiException)?.message ?: e.message}"
                                openChat(conv)
                                close()
                            }
                        }
                }
                .onFailure { e ->
                    runOnKuikly {
                        creating = false
                        error = (e as? ApiException)?.message ?: "创建失败"
                    }
                }
        }
    }

    /** 打开新群聊天页（与 HomePage.openChat 相同的 pageData 参数） */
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

    private fun close() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).closePage()
    }
}

/** 建群面板好友行：头像 + 昵称 + 选中圈（checkbox 样式） */
private fun ViewContainer<*, *>.groupMemberRow(item: FriendItemDto, isSelected: () -> Boolean, onClick: () -> Unit) {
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
        mcAvatar(colorFromHex(item.friend.avatarColor), item.friend.nickname, 40f)
        View {
            attr {
                flex(1f)
                flexDirectionColumn()
                marginLeft(12f)
            }
            Text {
                attr {
                    text(item.friend.nickname)
                    fontSize(15f)
                    color(McColor.text)
                }
            }
            Text {
                attr {
                    text("@${item.friend.username}")
                    fontSize(11f)
                    color(McColor.textSub)
                    marginTop(3f)
                }
            }
        }
        // 选中圈：选中时实心 + ✓（visibility attr 驱动选中态，body 只执行一次）
        View {
            attr {
                width(22f)
                height(22f)
                borderRadius(11f)
                backgroundColor(if (isSelected()) McColor.primary else Color(0x00000000))
            }
            Text {
                attr {
                    text("✓")
                    fontSize(13f)
                    color(Color.WHITE)
                    visibility(isSelected())
                }
            }
        }
        event {
            click { onClick() }
        }
    }
}

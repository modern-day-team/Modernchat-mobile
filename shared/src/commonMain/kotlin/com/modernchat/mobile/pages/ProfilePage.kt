package com.modernchat.mobile.pages

import com.modernchat.mobile.data.model.SessionViewDto
import com.modernchat.mobile.data.model.TwoFaStatus
import com.modernchat.mobile.data.model.UserDto
import com.modernchat.mobile.platform.formatTimestamp
import com.modernchat.mobile.util.runOnKuikly
import com.modernchat.mobile.runtime.ChatRuntime
import com.modernchat.mobile.storage.Prefs
import com.modernchat.mobile.config.AppConfig
import com.modernchat.mobile.ui.McColor
import com.modernchat.mobile.ui.colorFromHex
import com.modernchat.mobile.ui.avatarText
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
import com.tencent.kuikly.core.views.Image
import com.tencent.kuikly.core.views.Input
import com.tencent.kuikly.core.views.List
import com.tencent.kuikly.core.views.Text
import com.tencent.kuikly.core.views.View

/**
 * 个人中心：资料（昵称/头像）、登录设备管理、两步验证状态、退出登录。
 * 接口对齐 API 文档 §3 / §4。
 */
@Page("Profile")
internal class ProfilePage : Pager() {

    internal var user by observable<UserDto?>(null)
    internal var error by observable("")
    internal var notice by observable("")

    internal var editingNick by observable(false)
    internal var nickInput by observable("")
    internal var showSessions by observable(false)
    /** 深色模式开关（本地持久化，切换时重放 McColor 令牌） */
    internal var darkMode by observable(false)

    internal val sessions by observableList<SessionViewDto>()
    internal var twofa by observable<TwoFaStatus?>(null)

    // 两步验证弹层
    internal var showTwofa by observable(false)
    /** menu / totp / email / disable / recovery */
    internal var twofaMode by observable("menu")
    internal var totpSecret by observable("")
    internal var otpauthUrl by observable("")
    internal var codeInput by observable("")
    internal var passwordInput by observable("")
    internal val recoveryCodes by observableList<String>()

    private var nickRef: com.tencent.kuikly.core.base.ViewRef<com.tencent.kuikly.core.views.InputView>? = null

    override fun created() {
        super.created()
        ChatRuntime.restoreFromPrefs()
        darkMode = Prefs.get(AppConfig.PREF_DARK_MODE) == "1"
        McColor.applyDark(darkMode)
        user = ChatRuntime.me
        nickInput = ChatRuntime.me?.nickname ?: ""
    }

    override fun pageDidAppear() {
        super.pageDidAppear()
        loadSessions()
        ChatRuntime.io {
            runCatching { ChatRuntime.refreshMe() }
                .onSuccess { u ->
                    runOnKuikly {
                        user = u
                        nickInput = u.nickname
                        Prefs.set(
                            AppConfig.PREF_USER,
                            com.modernchat.mobile.data.net.ApiClient.json.encodeToString(UserDto.serializer(), u),
                        )
                    }
                }
            runCatching { ChatRuntime.loadTwofa() }
                .onSuccess { t -> runOnKuikly { twofa = t } }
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
        return super.createExternalModules() ?: mutableMapOf()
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
                        text("我")
                        fontSize(17f)
                        fontWeightMedium()
                        color(McColor.text)
                        flex(1f)
                    }
                }
            }

            // 提示条
            View {
                attr {
                    marginLeft(12f)
                    marginRight(12f)
                    marginTop(8f)
                    backgroundColor(if (ctx.error.isEmpty()) McColor.primarySoft else McColor.dangerSoft)
                    borderRadius(8f)
                    padding(8f)
                    opacity(if (ctx.error.isEmpty() && ctx.notice.isEmpty()) 0f else 1f)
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

            List {
                attr {
                    flex(1f)
                    paddingLeft(12f)
                    paddingRight(12f)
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
                    // 头像（有 avatar 用图，否则首字）
                    // 字母头像做底，真实头像绝对定位覆盖（避免隐藏元素占布局）
                    View {
                        attr {
                            width(64f)
                            height(64f)
                            borderRadius(32f)
                            backgroundColor(colorFromHex(ctx.user?.avatarColor))
                            allCenter()
                        }
                        Text {
                            attr {
                                text(avatarText(ctx.user?.nickname ?: "?"))
                                fontSize(24f)
                                fontWeightMedium()
                                color(Color.WHITE)
                            }
                        }
                        Image {
                            attr {
                                positionType(FlexPositionType.ABSOLUTE)
                                left(0f)
                                top(0f)
                                src(ctx.user?.avatar?.let { ctx.resolveUrl(it) } ?: "")
                                width(64f)
                                height(64f)
                                borderRadius(32f)
                                resizeCover()
                                visibility(!ctx.user?.avatar.isNullOrEmpty())
                            }
                        }
                    }
                    View {
                        attr {
                            flex(1f)
                            flexDirectionColumn()
                            marginLeft(16f)
                        }
                        Text {
                            attr {
                                text(ctx.user?.nickname ?: "")
                                fontSize(18f)
                                fontWeightBold()
                                color(McColor.text)
                            }
                        }
                        Text {
                            attr {
                                text("@${ctx.user?.username ?: ""}")
                                fontSize(12f)
                                color(McColor.textSub)
                                marginTop(4f)
                            }
                        }
                    }
                }

                profileRow("修改昵称", { ctx.user?.nickname ?: "" }) {
                    ctx.nickInput = ctx.user?.nickname ?: ""
                    ctx.editingNick = true
                }
                profileRow("更换头像", { "点击选择图片" }) { ctx.pickAvatar() }
                profileRow("登录设备", { "${ctx.sessions.size} 台" }) { ctx.showSessions = true }
                profileRow(
                    "两步验证",
                    {
                        when {
                            ctx.twofa?.enabled == true -> "已开启"
                            ctx.twofa?.email == true -> "未开启（可用邮箱验证）"
                            else -> "未开启"
                        }
                    },
                ) { ctx.openTwofa() }

                profileRow("我的收藏", { "查看" }) { ctx.openFavorites() }
                profileRow("扫码确认电脑端登录", { "打开" }) { ctx.openQrConfirm() }
                darkModeRow(ctx)

                // 退出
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
                    event {
                        click { ctx.doLogout() }
                    }
                }
            }

            // 修改昵称弹层（遮罩不绑点击：避免打开弹层的那次 tap 把弹层立即关掉）
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(0f)
                    right(0f)
                    top(0f)
                    bottom(0f)
                    backgroundColor(Color(0x66000000))
                    justifyContentFlexEnd()
                    visibility(ctx.editingNick)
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
                            text("修改昵称")
                            fontSize(16f)
                            fontWeightBold()
                            color(McColor.text)
                            marginBottom(12f)
                        }
                    }
                    Input {
                        ref { ctx.nickRef = it }
                        attr {
                            height(44f)
                            fontSize(15f)
                            color(McColor.text)
                            placeholderColor(McColor.textHint)
                            backgroundColor(McColor.textField)
                            borderRadius(10f)
                            placeholder("输入新昵称")
                            marginBottom(12f)
                        }
                        event {
                            textDidChange { ctx.nickInput = it.text }
                        }
                    }
                    View {
                        attr {
                            height(44f)
                            borderRadius(10f)
                            backgroundColor(McColor.primary)
                            allCenter()
                            marginBottom(8f)
                        }
                        Text {
                            attr {
                                text("保存")
                                fontSize(15f)
                                fontWeightMedium()
                                color(Color.WHITE)
                            }
                        }
                        event {
                            click { ctx.saveNick() }
                        }
                    }
                    View {
                        attr {
                            height(40f)
                            borderRadius(10f)
                            backgroundColor(McColor.textField)
                            allCenter()
                        }
                        Text {
                            attr {
                                text("取消")
                                fontSize(14f)
                                color(McColor.textSub)
                            }
                        }
                        event {
                            click { ctx.editingNick = false }
                        }
                    }
                }
            }

            // 登录设备弹层
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(0f)
                    right(0f)
                    top(0f)
                    bottom(0f)
                    backgroundColor(Color(0x66000000))
                    justifyContentFlexEnd()
                    visibility(ctx.showSessions)
                }
                event {
                    click { ctx.showSessions = false }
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
                            marginBottom(8f)
                        }
                        Text {
                            attr {
                                text("登录设备")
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
                                click { ctx.showSessions = false }
                            }
                        }
                    }
                    List {
                        attr { flex(1f) }
                        vfor({ ctx.sessions }) { s ->
                            sessionRow(s) { ctx.revokeSession(s) }
                        }
                    }
                    // 退出其他设备（当前设备会话保留）
                    View {
                        attr {
                            height(44f)
                            borderRadius(10f)
                            backgroundColor(McColor.dangerSoft)
                            allCenter()
                            marginTop(8f)
                        }
                        Text {
                            attr {
                                text("退出其他设备")
                                fontSize(15f)
                                color(McColor.danger)
                            }
                        }
                        event {
                            click { ctx.doLogoutOthers() }
                        }
                    }
                }
            }

            // 两步验证弹层（遮罩不绑点击，避免与输入/按钮点击冲突）
            View {
                attr {
                    positionType(FlexPositionType.ABSOLUTE)
                    left(0f)
                    right(0f)
                    top(0f)
                    bottom(0f)
                    backgroundColor(Color(0x66000000))
                    justifyContentFlexEnd()
                    visibility(ctx.showTwofa)
                }
                View {
                    attr {
                        height(560f)
                        backgroundColor(McColor.card)
                        borderRadius(20f, 20f, 0f, 0f)
                        padding(16f)
                        flexDirectionColumn()
                    }
                    View {
                        attr {
                            flexDirectionRow()
                            alignItemsCenter()
                            marginBottom(8f)
                        }
                        Text {
                            attr {
                                text("两步验证")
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
                                click { ctx.showTwofa = false }
                            }
                        }
                    }

                    // 主菜单（各模式分支绝对定位叠放，避免隐藏分支仍占高度）
                    View {
                        attr {
                            positionType(FlexPositionType.ABSOLUTE)
                            left(16f)
                            right(16f)
                            top(64f)
                            flexDirectionColumn()
                            visibility(ctx.twofaMode == "menu")
                        }
                        Text {
                            attr {
                                text(
                                    when {
                                        ctx.twofa?.enabled == true ->
                                            "已开启（${if (ctx.twofa?.method == "email") "邮箱验证码" else "验证器 App"}）"
                                        ctx.twofa?.email == true ->
                                            "未开启。推荐使用验证器 App；也可用绑定邮箱接收验证码。"
                                        else -> "未开启（当前账号未绑定邮箱，请使用验证器 App）"
                                    }
                                )
                                fontSize(13f)
                                color(McColor.textSub)
                                marginBottom(14f)
                            }
                        }
                        // 已开启：关闭入口
                        View {
                            attr {
                                height(44f)
                                borderRadius(10f)
                                backgroundColor(McColor.dangerSoft)
                                allCenter()
                                visibility(ctx.twofa?.enabled == true)
                            }
                            Text {
                                attr {
                                    text("关闭两步验证")
                                    fontSize(15f)
                                    color(McColor.danger)
                                }
                            }
                            event {
                                click {
                                    ctx.passwordInput = ""
                                    ctx.twofaMode = "disable"
                                }
                            }
                        }
                        // 未开启：开启入口
                        View {
                            attr {
                                flexDirectionColumn()
                                visibility(ctx.twofa?.enabled != true)
                            }
                            twofaAction("使用验证器 App 开启") { ctx.startTotp() }
                            twofaAction("使用邮箱验证码开启") {
                                ctx.sendEmailCode()
                            }
                        }
                    }

                    // TOTP 录入
                    View {
                        attr {
                            positionType(FlexPositionType.ABSOLUTE)
                            left(16f)
                            right(16f)
                            top(64f)
                            flexDirectionColumn()
                            visibility(ctx.twofaMode == "totp")
                        }
                        Text {
                            attr {
                                text("1. 在验证器 App（如 Google Authenticator）中添加以下密钥：")
                                fontSize(13f)
                                color(McColor.textSub)
                            }
                        }
                        View {
                            attr {
                                backgroundColor(McColor.textField)
                                borderRadius(8f)
                                padding(10f)
                                marginTop(8f)
                                marginBottom(10f)
                            }
                            Text {
                                attr {
                                    text(ctx.totpSecret)
                                    fontSize(16f)
                                    fontWeightMedium()
                                    color(McColor.primary)
                                }
                            }
                        }
                        Text {
                            attr {
                                text("2. 输入验证器显示的 6 位数字")
                                fontSize(13f)
                                color(McColor.textSub)
                            }
                        }
                        codeInputView(ctx) { ctx.twofaMode = "menu" }
                    }

                    // 邮箱验证码
                    View {
                        attr {
                            positionType(FlexPositionType.ABSOLUTE)
                            left(16f)
                            right(16f)
                            top(64f)
                            flexDirectionColumn()
                            visibility(ctx.twofaMode == "email")
                        }
                        Text {
                            attr {
                                text("验证码已发送到账号绑定邮箱，请输入邮件中的 6 位数字")
                                fontSize(13f)
                                color(McColor.textSub)
                            }
                        }
                        codeInputView(ctx) { ctx.twofaMode = "menu" }
                    }

                    // 关闭确认（需密码）
                    View {
                        attr {
                            positionType(FlexPositionType.ABSOLUTE)
                            left(16f)
                            right(16f)
                            top(64f)
                            flexDirectionColumn()
                            visibility(ctx.twofaMode == "disable")
                        }
                        Text {
                            attr {
                                text("关闭两步验证会清除密钥与恢复码，请再次输入登录密码确认。")
                                fontSize(13f)
                                color(McColor.textSub)
                                marginBottom(10f)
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
                                placeholder("登录密码")
                                keyboardTypePassword()
                                marginBottom(10f)
                            }
                            event {
                                textDidChange { ctx.passwordInput = it.text }
                            }
                        }
                        twofaPrimary("确认关闭", danger = true) { ctx.doDisableTwofa() }
                        twofaAction("返回") { ctx.twofaMode = "menu" }
                    }

                    // 恢复码展示
                    View {
                        attr {
                            positionType(FlexPositionType.ABSOLUTE)
                            left(16f)
                            right(16f)
                            top(64f)
                            flexDirectionColumn()
                            visibility(ctx.twofaMode == "recovery")
                        }
                        Text {
                            attr {
                                text("已开启。请妥善保存以下一次性恢复码（仅显示一次）：")
                                fontSize(13f)
                                color(McColor.danger)
                                marginBottom(8f)
                            }
                        }
                        View {
                            attr {
                                backgroundColor(McColor.textField)
                                borderRadius(8f)
                                padding(10f)
                                height(150f)
                            }
                            List {
                                attr { flex(1f) }
                                vfor({ ctx.recoveryCodes }) { code ->
                                    Text {
                                        attr {
                                            text(code)
                                            fontSize(13f)
                                            color(McColor.text)
                                            marginBottom(4f)
                                        }
                                    }
                                }
                            }
                        }
                        View {
                            attr { height(10f) }
                        }
                        twofaPrimary("我已保存") {
                            ctx.twofaMode = "menu"
                            ctx.recoveryCodes.clear()
                        }
                    }
                }
            }
        }
    }

    // ---- 行为 ----

    private fun resolveUrl(url: String): String =
        if (url.startsWith("http")) url else "${ChatRuntime.baseUrl}$url"

    private fun loadSessions() {
        ChatRuntime.io {
            runCatching { ChatRuntime.loadSessions() }
                .onSuccess { list -> runOnKuikly { sessions.diffUpdate(list) } }
                .onFailure { e -> McLog.e("MC", "load sessions failed: ${e.message}") }
        }
    }

    internal fun saveNick() {
        val nick = nickInput.trim()
        if (nick.isEmpty()) {
            error = "昵称不能为空"
            return
        }
        ChatRuntime.io {
            runCatching { ChatRuntime.updateMe(nickname = nick) }
                .onSuccess {
                    runOnKuikly {
                        user = ChatRuntime.me
                        Prefs.set(
                            AppConfig.PREF_USER,
                            com.modernchat.mobile.data.net.ApiClient.json.encodeToString(UserDto.serializer(), it),
                        )
                        editingNick = false
                        notice = "昵称已更新"
                        error = ""
                    }
                }
                .onFailure { e ->
                    runOnKuikly { error = (e as? com.modernchat.mobile.data.net.ApiException)?.message ?: "保存失败" }
                }
        }
    }

    internal fun pickAvatar() {
        acquireModule<com.modernchat.mobile.platform.ImagePickerModule>(
            com.modernchat.mobile.platform.ImagePickerModule.MODULE_NAME,
        ).pickImage { url ->
            if (url == null) return@pickImage
            ChatRuntime.io {
                runCatching { ChatRuntime.updateMe(avatar = url) }
                    .onSuccess {
                        runOnKuikly {
                            user = ChatRuntime.me
                            Prefs.set(
                                AppConfig.PREF_USER,
                                com.modernchat.mobile.data.net.ApiClient.json.encodeToString(UserDto.serializer(), it),
                            )
                            notice = "头像已更新"
                            error = ""
                        }
                    }
                    .onFailure { e ->
                        runOnKuikly { error = (e as? com.modernchat.mobile.data.net.ApiException)?.message ?: "头像更新失败" }
                    }
            }
        }
    }

    internal fun revokeSession(s: SessionViewDto) {
        if (s.current) {
            notice = "当前设备请用退出登录"
            return
        }
        ChatRuntime.io {
            runCatching { ChatRuntime.deleteSession(s.id) }
                .onSuccess {
                    runOnKuikly {
                        sessions.diffUpdate(sessions.toList().filterNot { it.id == s.id })
                        notice = "已退出该设备"
                    }
                }
                .onFailure { e ->
                    runOnKuikly { error = (e as? com.modernchat.mobile.data.net.ApiException)?.message ?: "操作失败" }
                }
        }
    }

    internal fun doLogout() {
        ChatRuntime.logout()
        Prefs.set(AppConfig.PREF_TOKEN, "")
        Prefs.set(AppConfig.PREF_USER, "")
        close()
    }

    /** 深色模式开关：写 Prefs + 重放令牌 + notice（View 模拟开关由 darkModeRow 驱动） */
    internal fun toggleDark() {
        val next = !darkMode
        darkMode = next
        Prefs.set(AppConfig.PREF_DARK_MODE, if (next) "1" else "0")
        McColor.applyDark(next)
        error = ""
        notice = if (next) "已切换到深色模式" else "已切换到浅色模式"
    }

    internal fun openFavorites() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("Favorites", JSONObject())
    }

    internal fun openQrConfirm() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("QrLogin", JSONObject())
    }

    internal fun doLogoutOthers() {
        ChatRuntime.io {
            runCatching { ChatRuntime.logoutOthers() }
                .onSuccess {
                    runOnKuikly {
                        notice = "已退出其他设备"
                        error = ""
                        loadSessions()
                    }
                }
                .onFailure { e ->
                    runOnKuikly { error = (e as? com.modernchat.mobile.data.net.ApiException)?.message ?: "操作失败" }
                }
        }
    }

    // ---- 两步验证 ----

    internal fun openTwofa() {
        twofaMode = "menu"
        codeInput = ""
        totpSecret = ""
        passwordInput = ""
        recoveryCodes.clear()
        showTwofa = true
        reloadTwofa()
    }

    internal fun startTotp() {
        ChatRuntime.io {
            runCatching { ChatRuntime.startTotpSetup() }
                .onSuccess { s ->
                    runOnKuikly {
                        totpSecret = s.secret
                        otpauthUrl = s.otpauthUrl
                        codeInput = ""
                        error = ""
                        twofaMode = "totp"
                    }
                }
                .onFailure { e ->
                    runOnKuikly { error = (e as? com.modernchat.mobile.data.net.ApiException)?.message ?: "获取密钥失败" }
                }
        }
    }

    internal fun sendEmailCode() {
        ChatRuntime.io {
            runCatching { ChatRuntime.sendEmailCode() }
                .onSuccess {
                    runOnKuikly {
                        codeInput = ""
                        error = ""
                        notice = "验证码已发送，请查收邮箱"
                        twofaMode = "email"
                    }
                }
                .onFailure { e ->
                    runOnKuikly { error = (e as? com.modernchat.mobile.data.net.ApiException)?.message ?: "发送验证码失败" }
                }
        }
    }

    /** totp / email 两种模式的确认开启 */
    internal fun confirmTwofaCode() {
        val code = codeInput.trim()
        if (code.length != 6) {
            error = "请输入 6 位验证码"
            return
        }
        val pwd = passwordInput.trim()
        if (pwd.isEmpty()) {
            error = "请输入当前登录密码"
            return
        }
        val mode = twofaMode
        ChatRuntime.io {
            runCatching {
                if (mode == "email") ChatRuntime.enableByEmail(code, pwd) else ChatRuntime.enableTotp(code, pwd)
            }
                .onSuccess { result ->
                    runOnKuikly {
                        recoveryCodes.diffUpdate(result.recoveryCodes)
                        error = ""
                        twofaMode = "recovery"
                        reloadTwofa()
                    }
                }
                .onFailure { e ->
                    runOnKuikly { error = (e as? com.modernchat.mobile.data.net.ApiException)?.message ?: "验证失败" }
                }
        }
    }

    internal fun doDisableTwofa() {
        val pwd = passwordInput.trim()
        if (pwd.isEmpty()) {
            error = "请输入登录密码"
            return
        }
        ChatRuntime.io {
            runCatching { ChatRuntime.disableTwofa(pwd) }
                .onSuccess {
                    runOnKuikly {
                        passwordInput = ""
                        error = ""
                        notice = "已关闭两步验证"
                        twofaMode = "menu"
                        reloadTwofa()
                    }
                }
                .onFailure { e ->
                    runOnKuikly { error = (e as? com.modernchat.mobile.data.net.ApiException)?.message ?: "关闭失败" }
                }
        }
    }

    private fun reloadTwofa() {
        ChatRuntime.io {
            runCatching { ChatRuntime.refreshMe() }
                .onSuccess { u ->
                    runOnKuikly {
                        user = u
                        nickInput = u.nickname
                        Prefs.set(
                            AppConfig.PREF_USER,
                            com.modernchat.mobile.data.net.ApiClient.json.encodeToString(UserDto.serializer(), u),
                        )
                    }
                }
            runCatching { ChatRuntime.loadTwofa() }
                .onSuccess { t -> runOnKuikly { twofa = t } }
        }
    }

    private fun close() {
        acquireModule<RouterModule>(RouterModule.MODULE_NAME).closePage()
    }
}

private fun ViewContainer<*, *>.profileRow(title: String, value: () -> String, onClick: () -> Unit) {
    View {
        attr {
            height(56f)
            flexDirectionRow()
            alignItemsCenter()
            backgroundColor(McColor.card)
            borderRadius(14f)
            boxShadow(McColor.shadowCard)
            padding(16f)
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
                text(value())
                fontSize(13f)
                color(McColor.textSub)
                lines(1)
            }
        }
        event {
            click { onClick() }
        }
    }
}

/** 深色模式开关行（Kuikly 无 Switch：两个 View 模拟开关，选中 primary 底 + 圆形滑块） */
private fun ViewContainer<*, *>.darkModeRow(page: ProfilePage) {
    View {
        attr {
            height(56f)
            flexDirectionRow()
            alignItemsCenter()
            backgroundColor(McColor.card)
            borderRadius(14f)
            boxShadow(McColor.shadowCard)
            padding(16f)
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

private fun ViewContainer<*, *>.sessionRow(s: SessionViewDto, onRevoke: () -> Unit) {
    View {
        attr {
            height(72f)
            flexDirectionRow()
            alignItemsCenter()
            backgroundColor(McColor.textField)
            borderRadius(10f)
            padding(12f)
            marginBottom(8f)
        }
        View {
            attr {
                flex(1f)
                flexDirectionColumn()
            }
            Text {
                attr {
                    text(
                        "${s.platform.ifEmpty { "未知端" }} · ${s.clientType.ifEmpty { "-" }}${if (s.current) "（当前）" else ""}"
                    )
                    fontSize(14f)
                    fontWeightMedium()
                    color(McColor.text)
                }
            }
            Text {
                attr {
                    text("${s.appVersion.ifEmpty { "-" }} · ${s.ip} · ${formatTimestamp(s.lastSeenAt)}")
                    fontSize(11f)
                    color(McColor.textSub)
                    marginTop(4f)
                    lines(1)
                }
            }
        }
        if (!s.current) {
            Text {
                attr {
                    text("退出")
                    fontSize(13f)
                    color(McColor.danger)
                    marginLeft(8f)
                }
                event {
                    click { onRevoke() }
                }
            }
        }
    }
}

/** 两步验证弹层的次要按钮 */
private fun ViewContainer<*, *>.twofaAction(text: String, onClick: () -> Unit) {
    View {
        attr {
            height(44f)
            borderRadius(10f)
            backgroundColor(McColor.textField)
            allCenter()
            marginTop(8f)
        }
        Text {
            attr {
                text(text)
                fontSize(15f)
                color(McColor.text)
            }
        }
        event {
            click { onClick() }
        }
    }
}

/** 两步验证弹层的主按钮 */
private fun ViewContainer<*, *>.twofaPrimary(text: String, danger: Boolean = false, onClick: () -> Unit) {
    View {
        attr {
            height(44f)
            borderRadius(10f)
            backgroundColor(if (danger) McColor.danger else McColor.primary)
            allCenter()
            marginTop(8f)
        }
        Text {
            attr {
                text(text)
                fontSize(15f)
                fontWeightMedium()
                color(Color.WHITE)
            }
        }
        event {
            click { onClick() }
        }
    }
}

/** 验证码输入 + 确认/返回（totp 与 email 复用） */
private fun ViewContainer<*, *>.codeInputView(page: ProfilePage, onBack: () -> Unit) {
    Input {
        attr {
            height(44f)
            fontSize(16f)
            color(McColor.text)
            placeholderColor(McColor.textHint)
            backgroundColor(McColor.textField)
            borderRadius(10f)
            placeholder("6 位验证码")
            keyboardTypeNumber()
            marginTop(10f)
            marginBottom(4f)
        }
        event {
            textDidChange { page.codeInput = it.text }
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
            placeholder("当前登录密码（安全确认）")
            keyboardTypePassword()
            marginTop(8f)
        }
        event {
            textDidChange { page.passwordInput = it.text }
        }
    }
    twofaPrimary("确认开启") { page.confirmTwofaCode() }
    twofaAction("返回") { onBack() }
}

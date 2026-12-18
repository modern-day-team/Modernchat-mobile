# ModernChat Mobile（Kuikly）

ModernChat 移动端，基于腾讯 [Kuikly](https://github.com/Tencent-TDS/KuiklyUI)（Kotlin Multiplatform + 原生渲染）构建，一码多端。

当前状态：**基础功能已跑通**（登录、会话列表、聊天收发），已在 MuMu 模拟器上端到端验证。

## 已实现的基础功能

| 功能 | 说明 |
| --- | --- |
| 登录 / 退出 | `POST /api/auth/login`，Bearer JWT；token + 用户信息落 SharedPreferences，重启免登录；401 / `kicked` 自动回登录页 |
| 主界面（微信式） | 底部四 Tab：**微信 / 通讯录 / 发现 / 我**，内容区绝对叠放切换；微信 Tab 标题与角标显示总未读，通讯录 Tab 角标显示待处理好友申请，Tab 带选中指示条 |
| 本地缓存（SQLite） | 会话快照 + 每个会话最近 200 条消息落 SQLite（`modernchat_cache.db`）：冷启动先展示缓存再拉网络，断网仍可翻历史；退出登录清空。Android 用 `SQLiteOpenHelper`，H5 目前内存兜底 |
| 会话列表 | `GET /api/conversations`，头像/昵称/最后消息预览/时间/未读数；WS 收到 `message`、`conv_change`、`read` 自动刷新 |
| 通讯录 Tab | 顶栏本地搜索（按昵称/用户名/群名过滤）；新的朋友（待处理申请数）→ 好友申请页；群聊列表直接进群；好友列表（昵称/用户名），有单聊会话时直接进聊天 |
| 发现 Tab | 朋友圈 / 扫一扫入口（后端暂无朋友圈接口，入口为占位提示） |
| 我 Tab | 资料卡（服务端刷新）、个人信息 / 登录设备 / 两步验证入口、关于、退出登录 |
| 聊天页 | `GET /api/conversations/:id/messages` 拉最新一页并支持 `beforeId` 加载更早；上滑查看历史时右下角出现「回到底部」，新消息不再强制打断阅读；文本消息经 WS `chat` 帧发送（`clientMsgId` 幂等 + 乐观消息对账 + 失败标记）；收到 `message` 实时追加 |
| 图片消息 | 输入栏 🖼 按钮 → **原生相册选图**（Kuikly 原生模块桥：选图 + 压缩 1600px + 上传在宿主完成）→ WS `chat` 帧 `msgType=image` → 气泡 `Image` 渲染（附件带 Bearer 加载） |
| 语音消息 | 输入栏 🎤 按钮 → MediaRecorder 录制（m4a）→ `POST /api/upload?kind=audio` → WS `msgType=audio`；点击语音气泡用 MediaPlayer 播放（附件带 Bearer 先下载缓存） |
| 图片/视频（应用内） | 点击图片/视频 → **原生全屏查看器**：图片支持双指缩放/拖动/双击放大、点击或「关闭」退出；视频用 **ExoPlayer 边下边播**（带 Bearer 请求头），原生控制器支持播放/暂停、±15s、进度条与时间、缓冲百分比提示，均不跳系统应用 |
| 文件 | 点击文件消息 → 原生模块带 Bearer 下载到缓存 → FileProvider + 系统查看器打开 |
| 消息交互 | 长按消息弹操作层：**表情回应**（WS `reaction`）、**撤回**（WS `recall`，2 分钟时限由服务端校验）、**编辑**（WS `edit`，5 分钟内，显示「已编辑」）、**引用回复**（`chat` 帧带 `replyToId`，气泡内渲染引用摘要）、**转发**；`typing` 帧节流上报、撤回/编辑/reaction 帧实时局部更新；发送失败的气泡显示「发送失败，点此重试」 |
| 会话管理 | 长按会话：置顶 / 免打扰 / 归档（主列表过滤 + 归档入口切换）/ 删除会话；置顶排序、📌/🔕 标记、乐观更新 |
| 群功能 | 群公告折叠条（点击展开）、群成员列表弹层、**@提醒**（输入栏 @ 按钮选人 → `chat` 帧带 `mentions`） |
| 搜索 | 首页搜索入口 → 搜索页（`GET /api/search/messages?kw=&limit=`），结果含会话名/发送者/时间，点击直接进入对应会话 |
| 图片消息 | 点击气泡调用原生模块打开大图（带 Bearer 下载后交给系统查看器） |
| 未读管理 | 聊天页进入/收到新消息时同时上报 WS `read` 与 `PUT /:id/read-cursor`；会话长按「标记已读」一键清零 |
| 转发 | 长按消息 → 转发 → 会话选择器（含归档会话）；`chat` 帧带 `forwarded:true`，保留原消息类型与内容，同会话转发本地即时回显 |
| 合并转发（聊天记录） | 长按消息 → 多选模式勾选多条 → 合并转发 → 组装 `{v:1,title,items}` 快照 JSON 作 text 消息发送；气泡渲染「聊天记录」卡片（标题 + 条数 + 摘要列表） |
| 表情面板 | 输入栏 😀 按钮展开表情面板：常用 emoji 网格点击插入输入框；可发送表情消息（sticker，原生相册选图 → 上传 → WS `msgType=sticker`） |
| 消息草稿 | 输入内容按会话自动保存（Prefs），离开页面再进入自动恢复 |
| 未读分割线 | 进入会话按服务端 `lastReadMessageId` 在消息流插入「以下为未读消息」分割条 |
| 会话内搜索 | 聊天页顶栏「查找」入口 → 会话内消息搜索，结果点击定位到消息；首页另有全局消息搜索页 |
| 收藏 | 长按消息 → 收藏（PUT /api/messages/:id/favorite）；「我」页「我的收藏」列表，点击跳回对应会话 |
| 举报 | 长按消息 → 举报 → 理由输入（1-200 字，POST /api/messages/:id/report） |
| 仅自己删除 / 清空记录 | 长按消息 → 仅自己删除（DELETE messages/:id，对方仍可见）；长按菜单 → 清空聊天记录（DELETE messages?upToId=） |
| 群管理 | 成员弹层内按角色操作：设管理员 / 禁言（分钟）/ 转让群主 / 踢人；群信息处改群名、全员禁言开关（群主/管理员） |
| 建群 / 邀请入群 | 通讯录页「群聊」入口 → 输入群名 + 好友多选建群（POST /api/conversations/group）；搜索结果可邀请入群；支持邀请链接 token 入群 |
| 拉黑 / 删除好友 | 好友行长按：发起单聊 / 拉黑（POST /api/users/:id/block）/ 删除好友（DELETE /api/friends/:id） |
| 深色模式 | 「我」页深色开关（McColor 双令牌色板 + Prefs 持久化，重启保持），全站页面跟随 |
| 扫码登录（确认端） | 登录页「扫码登录」入口 → 粘贴电脑端二维码 token → 2.5s 轮询 qr/status → 已登录手机端确认桌面登录（POST /api/auth/qr/confirm） |
| 账号 | 昵称修改、**头像上传**（原生相册选图 → 上传 → `PATCH /api/me`）、登录设备列表与撤销、**两步验证**（验证器 App TOTP 开启/校验 6 位码/展示一次性恢复码 / 邮箱验证码开启 / 密码再认证关闭） |
| 退出其他设备 | 「我」页登录设备弹层「退出其他设备」→ POST /api/me/logout-others（token_version+1 全端踢线） |
| 已读上报 | WS `read` 帧 + **`PUT /api/conversations/:id/read-cursor`**（文档规范端点，POST /read 已废弃） |
| WebSocket | `/ws?token=JWT`，25s 心跳、指数退避重连（1s→30s）、`kicked` 停止重连并清登录态 |

未做（后续迭代）：语音/视频通话（WebRTC 信令中继）、Agent 助手、端到端加密（E2EE）、群文件完整管理、iOS / H5 / 鸿蒙宿主。

## 技术栈与版本

| 组件 | 版本 | 说明 |
| --- | --- | --- |
| Kuikly | 2.32.0-2.0.21 | `core` / `core-ksp` / `core-annotations` / `core-render-android` / `core-gradle-plugin` 版本必须一致 |
| Kotlin | 2.0.21 | Kuikly 版本号后缀即 Kotlin 版本 |
| KSP | 2.0.21-1.0.28 | 生成页面路由注册代码 |
| AGP / Gradle | 7.4.2 / 7.6.3 | wrapper 指向腾讯云镜像 |
| JDK | 17 | 必须 17，21 与当前 AGP/KGP 组合不兼容 |
| Ktor | 3.0.3 | REST + WebSocket（OkHttp 引擎） |
| Media3 / ExoPlayer | 1.4.1 | 应用内视频流式播放（media3-exoplayer + media3-ui） |
| compileSdk / minSdk | 34 / 24 | |

版本集中在 `buildSrc/src/main/java/Version.kt` 与根 `build.gradle.kts`。

## 目录结构

```
shared/src/commonMain/kotlin/com/modernchat/mobile/
├── config/AppConfig.kt          服务地址、接口前缀、心跳与重连参数
├── data/
│   ├── model/Dtos.kt            接口模型（对齐后端需求规格 §3 与 proto.ts）
│   └── net/ApiClient.kt         Ktor REST 客户端（Bearer、错误 {error} 解析）
│   └── net/ChatSocket.kt        WS 连接、心跳、重连、帧解析
├── runtime/ChatRuntime.kt       全局登录态 / 网络 / WS 单例
├── platform/Platform.kt         expect：时间戳、消息 id、时间格式化
├── storage/Prefs.kt             expect：键值存储（Android SharedPreferences）
├── storage/ChatCache.kt         expect：会话/消息缓存（Android SQLite，H5 内存兜底）
├── ui/Theme.kt  ui/Widgets.kt   主题色、头像、按钮、顶栏等基础组件
└── pages/
    ├── HomePage.kt              @Page("router") 会话列表
    ├── LoginPage.kt             @Page("Login") 登录
    └── ChatPage.kt              @Page("Chat") 聊天

androidApp/                      宿主壳：Kuikly 渲染容器 + 各适配器
tools/mock-server/               本地联调用最小后端（Node + ws）
```

## 发布（Release）

```bash
# 1) 首次准备签名（密钥只放本地，已 gitignore）
keytool -genkeypair -v -keystore androidApp/modernchat-release.jks -alias modernchat   -keyalg RSA -keysize 2048 -validity 3650

# 2) 在仓库根目录创建 keystore.properties（已 gitignore）
#    storeFile=androidApp/modernchat-release.jks
#    storePassword=...
#    keyAlias=modernchat
#    keyPassword=...

# 3) 构建正式包
./gradlew :androidApp:assembleRelease
# 产物：androidApp/build/outputs/apk/release/androidApp-release.apk

# 4) 校验签名
apksigner verify --print-certs androidApp/build/outputs/apk/release/androidApp-release.apk
```

没有 `keystore.properties` 时 release 会退回 debug 签名，仅用于内部验证，不要对外分发。
当前版本：`versionName 1.0.0 / versionCode 1`（`androidApp/build.gradle.kts`）。

## 环境要求

- JDK 17（`JAVA_HOME` 指向它），Android SDK platform 34
- 模拟器：MuMu 默认已开 adb，端口 `127.0.0.1:16384`

## 构建与运行

```powershell
# 编译 Debug APK
.\gradlew.bat :androidApp:assembleDebug

# 连接 MuMu 并安装
& "D:\Android\sdk\platform-tools\adb.exe" connect 127.0.0.1:16384
& "D:\Android\sdk\platform-tools\adb.exe" install -r androidApp\build\outputs\apk\debug\androidApp-debug.apk
& "D:\Android\sdk\platform-tools\adb.exe" shell am start -n com.modernchat.mobile/.KuiklyRenderActivity
```

## 本地联调

后端没起来时可用自带的模拟后端（实现了登录、会话、消息分页、WS 收发、自动回复、好友接口与媒体上传）：

```powershell
cd tools\mock-server
npm install
npm start                 # 监听 0.0.0.0:8080，token=mock-token
```

mock 接口与 `docs/backend/API文档.md` 对齐：已读走规范端点 `PUT /:id/read-cursor`；`POST /api/upload`（任意图片字节都返回示例图 `/uploads/mock/sample.png`，本地免鉴权）；好友 `friends/apply/handle/requests` + `users/search`。

### 连真实部署后端

登录页把服务器地址改为 `https://newchat.modern-chat.top` 即可（已实测：登录/会话/消息/WS 收发/图片 Bearer 加载全链路通过）。真实后端与 mock 的字段差异已适配：`mentionUnread` 为布尔、`announcementBy` 为字符串、消息含 `video/image/file` 等类型（非 text/image 先占位展示）。

App 默认服务器地址 `http://10.0.2.2:8080`（模拟器访问宿主机的标准地址），登录页可改成局域网 IP 联调真机。
若宿主机地址不可达，可用端口反向映射并填 `http://127.0.0.1:8080`：

```powershell
adb -s 127.0.0.1:16384 reverse tcp:8080 tcp:8080
```

对接真实后端时改登录页的服务器地址即可，接口路径与字段严格按 `Modernchat-new/docs/backend/后端需求规格.md` §3。

## Kuikly 两个硬约束（踩过坑）

1. **`body()` 只在页面创建时执行一次**：状态变化不会重建整棵视图树，动态内容必须写在 `attr { }` 里（由 observable 绑定驱动局部更新），列表用 `observableList` + `vfor` + `diffUpdate`；页面级状态切换（登录态）用**页面跳转**而不是条件分支。
2. **`visibility(false)` 仍占布局**：隐藏两个并列分支时要么用绝对定位叠放，要么 `height(0)` + `visibility(false)` 组合，否则隐藏内容会把可见内容顶出屏幕（弹层 / 空态条）。
3. **聊天列表吸底**：List 懒布局，`setContentOffset(0, 99999)` 会滚出内容区变空白；正确做法是 `contentSizeChanged` 里用 `内容高度 - 可视高度` 计算 offset，并用 `stickBottom` 标记区分用户上滑。
4. **Kuikly API 不能跑在 Android 主线程**：`KuiklyRenderJvmContextHandler.callNative` 里有 `assert(!isMainThread())`。网络回调跑在 `Dispatchers.Default` 上，必须用 `Pager.runOnKuikly {}`（内部走 `setTimeout`）切回 Kuikly 业务线程再改状态或跳页，否则崩溃。

## 已知坑（本仓库已规避）

- **中文路径**：工程位于中文目录，AGP 默认拒绝构建 → `android.overridePathCheck=true`。
- **Gradle 发行版下载**：官方 `services.gradle.org` 在本机 JDK 下证书链校验失败（PKIX），wrapper 改指腾讯云镜像。
- **R8 版本**：AGP 7.4.2 自带 R8 无法解析 Kotlin 2.x metadata，根 `build.gradle.kts` 覆盖 `com.android.tools:r8:8.6.17`。
- **KLog 崩溃**：`KLog` 走原生桥，在主线程调用会断言失败；统一用 `util/McLog`（println）。
- **Kuikly 内置 `SharedPreferencesModule`**：宿主未注册原生实现时调用会断言失败，改用 `storage/Prefs`（平台 API 实现）。

## 后续扩展

- **媒体消息**：`POST /api/upload`（multipart，字段名 `file`）+ WS `msgType=image`，需在 `KRImageAdapter` 之上补上传与预览。
- **iOS**：在 macOS 上补 `iosX64()/iosArm64()/iosSimulatorArm64()` + `kotlin("native.cocoapods")` 与 `iosApp/Podfile`。
- **H5**：`shared` 已配置 `js(IR)` target，补齐 `h5App` 宿主与 npm 依赖后可跑 `jsBrowserDevelopmentRun`；`Prefs`、`Platform` 的 js actual 已就位。
- **鸿蒙**：需 DevEco Studio + 鸿蒙版 Kotlin 工具链。

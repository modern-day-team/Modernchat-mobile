# ModernChat（Kuikly 多端）

ModernChat 聊天客户端，基于 [Kuikly](https://github.com/Tencent-TDS/KuiklyUI)（Kotlin Multiplatform + 原生渲染）构建，一套业务代码同时运行在 Android 移动端与桌面浏览器（H5）。

当前状态：**核心聊天功能已跑通**，已在 Android 模拟器（MuMu）与桌面浏览器（H5）端到端验证。产品界面与视觉为独立原创设计：原创靛蓝品牌色板（`#5B5BD6`）、三栏导航（消息 / 联系人 / 我的）与自绘标识。

## 已实现功能

| 功能 | 说明 |
| --- | --- |
| 注册 / 登录 / 退出 | `POST /api/auth/register` 注册并自动登录；`POST /api/auth/login` 登录，Bearer JWT；**开启 2FA 的账号进入第二因子表单**（TOTP / 邮箱验证码 / 恢复码，`POST /api/auth/2fa/verify`，邮箱发码冷却与票据失效回退）；token + 用户信息持久化，重启免登录；401 / `kicked` / 鉴权类 error 自动回登录页 |
| 端到端加密（E2EE） | 主仓库默认开启并由服务端托管会话密钥：`GET /api/e2ee/conversations/:id/key` 取 `key`，Android（javax.crypto）/ H5（WebCrypto）AES-256-GCM 加解密 `enc1.` 信封；密文异步解密、失败占位、加密失败不发明文、加密媒体上报 `protected-urls`、`e2ee_state` 同步；SQLite 缓存只存密文原文 |
| 扫码确认端（手机） | 已登录用户在「我的 → 扫码确认电脑端登录」打开 `QrLoginPage`：Android 支持 **相机扫描二维码**（CameraX + MLKit 原生扫码页）或粘贴桌面端二维码链接/票据，H5 采用粘贴输入；识别后调用 `POST /api/auth/qr/confirm`（只确认不轮询 `qr/status`） |
| 版本协商 | 登录页/首页调用 `GET /api/client/version?platform=mobile&clientType=kuikly-android&appVersion=`，`upgradeRequired=true` 显示顶部提示条（不阻断使用） |
| 跨端契约自检 | `test/fixtures/contracts/ws_frames.json` + 指纹（2026-12-15，`726df610…`）、`ContractFramesTest`、`E2eeCryptoAndroidTest`（主仓库 WebCrypto 向量）、`E2eeAndLoginCompatTest`；CI 跑 `:shared:testDebugUnitTest` 与 `sha256sum -c` |
| 主导航 | 三栏：**消息 / 联系人 / 我的**；窄屏为底部导航，宽屏（≥720px）自动切换为左侧竖向导航；带未读与待办角标 |
| 联系人管理 | 新的朋友（好友申请）、群聊、好友列表；按昵称/用户名/群名本地搜索；发起单聊、建群、邀请链接入群；搜索用户、拉黑 / 取消拉黑、删除好友 |
| 即时消息 | 单聊与群聊实时收发；历史游标分页（`beforeId`）与 SQLite 缓存（每会话最近 200 条）；`clientMsgId` 幂等 + 乐观消息对账 + 失败重试 |
| 在线状态 | 处理 WS `presence` 帧（`{userId, online}`）：联系人头像在线圆点与「在线/离线」文案、单聊会话头像圆点、聊天页标题在线/离线状态 |
| 已读 / 未读 | 未读角标、进入会话按 `lastReadMessageId` 插入未读分割线、`read` 帧 + `PUT /api/conversations/:id/read-cursor` 上报、长按会话标记已读 |
| 消息历史 | 上滑加载更早消息；会话内搜索与全局消息搜索；冷启动先展示 SQLite 快照再刷新；退出登录清空缓存 |
| 图片消息 | 原生相册选图（Android）或浏览器文件选择（H5）→ 上传 `/api/upload?kind=image` → WS `msgType=image`；支持应用内全屏查看（双指缩放/拖动/双击） |
| 文件消息 | 附件面板「文件」→ Android `ACTION_OPEN_DOCUMENT` / H5 `<input type=file>` → 上传 `/api/upload?kind=file` → WS `msgType=file`；文件气泡展示文件名，点击带 Bearer 下载后打开 |
| 消息通知 | 新消息到达且非当前会话、未免打扰时：应用内顶部通知条（4.5 秒自动消失，点击进入会话）+ 系统通知（Android `NotificationManager` / H5 浏览器 `Notification`）；当前会话与免打扰会话不打扰 |
| 消息交互 | 表情回应、撤回、编辑、引用回复、转发、合并转发（聊天记录卡片）、@提醒、typing 节流上报、收藏、举报、仅自己删除、清空聊天记录 |
| 会话管理 | 置顶 / 免打扰 / 归档 / 删除会话；置顶排序与 📌/🔕 标记；乐观更新 |
| 群功能 | 群公告折叠条、群成员弹层、设管理员、禁言、转让群主、踢人、改群名、全员禁言、邀请入群 |
| 媒体能力 | 语音录制/播放、视频 ExoPlayer 边下边播（Android）；H5 端语音降级提示，图片/视频/文件带 Bearer 下载后打开 |
| 账号与安全 | 资料修改、头像上传、登录设备管理与退出其他设备、两步验证（TOTP / 邮箱码 / 恢复码）、扫码登录确认端、登录设备踢线 |
| 响应式布局 | 宽度断点：登录 / 注册宽屏左右分栏、窄屏单列；消息 / 联系人 / 我的列表桌面端居中限宽；聊天页消息列与输入区限宽；窗口缩放实时重排 |
| 深色模式 | 「我的」页开关，`McColor` 双色板 + Prefs 持久化，全站页面跟随 |

未做（后续迭代）：语音/视频通话（WebRTC 信令中继）、Agent 助手 UI（仅消费消息帧）、群文件完整管理、iOS / 鸿蒙宿主。

## 技术栈与版本

| 组件 | 版本 | 说明 |
| --- | --- | --- |
| Kuikly | 2.32.0-2.0.21 | `core` / `core-ksp` / `core-annotations` / `core-render-android` / `core-gradle-plugin` 版本必须一致 |
| Kuikly Web Render | 2.32.0-2.0.21 | `com.tencent.kuikly-open.core-render-web:base/h5`，H5 桌面端宿主 |
| Kotlin | 2.0.21 | Kuikly 版本号后缀即 Kotlin 版本 |
| KSP | 2.0.21-1.0.28 | 生成页面路由注册代码 |
| AGP / Gradle | 7.4.2 / 7.6.3 | wrapper 指向腾讯云镜像 |
| JDK | 17 | 必须 17，21 与当前 AGP/KGP 组合不兼容 |
| Ktor | 3.0.3 | REST + WebSocket（Android 用 OkHttp 引擎，H5 用 JS 引擎） |
| Media3 / ExoPlayer | 1.4.1 | 应用内视频流式播放（media3-exoplayer + media3-ui） |
| CameraX / MLKit | 1.3.4 / barcode-scanning 17.3.0 | Android 相机扫码确认桌面登录（ScanActivity） |
| Node.js | 18+ | 仅 H5 构建与本地联调需要（Gradle 配置为使用本机 Node，不自动下载） |
| compileSdk / minSdk | 34 / 24 | |

版本集中在 `buildSrc/src/main/java/Version.kt` 与根 `build.gradle.kts`。

## 目录结构

```
shared/src/commonMain/kotlin/com/modernchat/mobile/
├── config/AppConfig.kt          服务地址、接口前缀、分页/心跳/重连参数
├── data/model/Dtos.kt           接口模型、WS 帧、文件消息 content 解析
├── data/net/ApiClient.kt        Ktor REST 客户端（Bearer、{error} 解析、注册/上传）
├── data/net/ChatSocket.kt       WS 连接、25s 心跳、指数退避重连、帧解析
├── runtime/ChatRuntime.kt       全局登录态 / 在线状态 / 网络 / WS 单例
├── platform/                    expect 平台能力与原生模块包装
│   ├── Platform.kt / ImagePickerModule / FilePickerModule
│   ├── MediaModule / NotificationModule
├── storage/                     Prefs、ChatCache（Android SharedPreferences/SQLite，H5 localStorage/内存）
├── ui/                          Theme（原创靛蓝双色板）、Widgets、Responsive（宽屏断点与内边距）
├── util/                        McLog、KuiklyThread
└── pages/                       11 个 @Page：router(HomePage)、Login、Register、Chat、Friends、
                                 Profile、Search、Favorites、GroupCreate、QrLogin
androidApp/                       Android 宿主：KuiklyRenderActivity + 适配器 + 原生桥
├── adapter/KRImageAdapter.kt        带 Bearer 的图片加载（Glide/OkHttp）
├── adapter/ImagePickerModule.kt     相册选图 + 压缩 + 上传
├── adapter/FilePickerModule.kt      文件选择 + 上传
├── adapter/MediaModule.kt           语音录制/播放、附件下载、文件打开
├── adapter/NotificationModule.kt    系统消息通知
└── MediaViewerActivity.kt           应用内图片缩放 /ExoPlayer 视频播放
h5App/                            H5 桌面端宿主（Kotlin/JS + Kuikly Web Render）
├── src/jsMain/kotlin/Main.kt            窗口自适应初始化
├── src/jsMain/kotlin/module/H5Modules.kt 路由、选图、选文件、通知、媒体降级模块
└── src/jsMain/resources/index.html      页面外壳与渲染层兼容补丁
tools/mock-server/                本地联调用最小后端（Node + ws）
docs/                             协作规范
buildSrc/                         版本定义
```

## 构建与运行

### Android（移动端）

```powershell
# 编译 Debug APK（需 JDK 17 + Android SDK platform 34）
.\gradlew.bat :androidApp:assembleDebug

# 连接 MuMu 并安装运行
& "D:\Android\sdk\platform-tools\adb.exe" connect 127.0.0.1:16384
& "D:\Android\sdk\platform-tools\adb.exe" install -r androidApp\build\outputs\apk\debug\androidApp-debug.apk
& "D:\Android\sdk\platform-tools\adb.exe" shell am start -n com.modernchat.mobile/.KuiklyRenderActivity
```

Android 端默认服务器地址为 `http://10.0.2.2:8080`（模拟器访问宿主机），真机联调可在登录页改为局域网 IP。

### H5 桌面端

```powershell
# 1) 组装 H5 静态站点（构建 shared JS 业务包 + h5App 宿主 + index.html）
.\gradlew.bat :h5App:buildH5Dist

# 2) 启动静态站点（任选其一，示例端口 8081）
python -m http.server 8081 --directory h5App\dist
```

浏览器打开 `http://127.0.0.1:8081/` 即可；桌面端默认服务器为 `http://127.0.0.1:8080`，登录页可改。浏览器窗口宽度跨过 720px / 900px 断点会自动切换宽屏 / 紧凑布局。H5 端登录态存于 `localStorage`，整页跳转与刷新后可自动恢复会话。

### 本地联调（mock 后端）

```powershell
cd tools\mock-server
npm install
npm start                 # 监听 0.0.0.0:8080，token=mock-token
```

mock 已对齐契约：注册 `POST /api/auth/register`、登录、会话、消息分页、已读 `PUT /:id/read-cursor`、好友、上传（`image`/`file` 返回示例地址）、收藏、2FA/扫码；WS 连接后推送好友 `presence` 在线帧、断开推送离线帧，并自动模拟对方回复。已开启 CORS，支持 H5 桌面端跨端口访问。

真实部署后端地址填 `https://newchat.modern-chat.top` 或自部署实例；后端契约以核心仓库 `Modernchat-new/docs/backend/后端需求规格.md` §3 为准。

### 测试

```powershell
.\gradlew.bat :shared:testDebugUnitTest
```

覆盖纯逻辑与契约解析：会话展示名/预览、文件消息 content 编解码、注册请求、presence 帧、搜索命中、2FA 状态等（`shared/src/commonTest/.../DtoLogicTest.kt`）。

## 设计约束与已知坑

1. **`body()` 只在页面创建时执行一次**：状态变化不会重建整棵视图树，动态内容必须写在 `attr { }` 里（由 observable 绑定驱动局部更新），列表用 `observableList` + `vfor` + `diffUpdate`；页面级状态切换（登录态）用**页面跳转**而不是条件分支。
2. **`visibility(false)` 仍占布局**：隐藏两个并列分支时要么用绝对定位叠放，要么 `height(0)` + `visibility(false)` 组合，否则隐藏内容会把可见内容顶出屏幕。
3. **聊天列表吸底**：List 懒布局，`setContentOffset(0, 99999)` 会滚出内容区变空白；正确做法是 `contentSizeChanged` 里用 `内容高度 - 可视高度` 计算 offset，并用 `stickBottom` 标记区分用户上滑。
4. **Kuikly API 不能跑在 Android 主线程**：网络回调跑在 `Dispatchers.Default` 上，必须用 `Pager.runOnKuikly {}` 切回 Kuikly 业务线程再改状态或跳页。
5. **不要在属性初始化阶段读 `pagerData`**：Pager 尚未注册完成会抛 `PagerNotFoundException`，应在 `created()` 中读取（H5 与 Android 一致）。
6. **H5 渲染层兼容补丁**：`h5App/src/jsMain/resources/index.html` 为 Kuikly Web 2.32.0 渲染产物补齐缺失的 `outlinedJsCode` 辅助函数，升级 Kuikly 版本并确认产物已修复后可移除。
7. **中文路径**：工程位于中文目录，AGP 默认拒绝构建 → `android.overridePathCheck=true`。
8. **Gradle 发行版下载**：官方 `services.gradle.org` 在本机 JDK 下证书链校验失败（PKIX），wrapper 改指腾讯云镜像。
9. **R8 版本**：AGP 7.4.2 自带 R8 无法解析 Kotlin 2.x metadata，根 `build.gradle.kts` 覆盖 `com.android.tools:r8:8.6.17`。
10. **KLog 崩溃**：`KLog` 走原生桥，在主线程调用会断言失败；统一用 `util/McLog`（println）。
11. **Kuikly 内置 `SharedPreferencesModule`**：宿主未注册原生实现时调用会断言失败，改用 `storage/Prefs`（Android SharedPreferences / H5 localStorage）。

## 发布（Android Release）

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

没有 `keystore.properties` 时 release 会退回 debug 签名，仅用于内部验证，不要对外分发。当前版本：`versionName 1.0.0 / versionCode 1`。

## 工程治理与自动合并

本仓库与核心项目 `Modernchat-new` 采用同一套门禁：`CI`（版本一致性 + 契约指纹 + Android 构建）、`AI PR Review`（Gatekeeper 0.9.2 / sensenova-6.9-flash，仅 critical 阻断）、`Merge Authorization`（仅同仓库项目成员 PR）与审查通过后的 `Auto Merge`（Squash）。`main` 受保护，改动走短生命周期分支 + PR；AI 只做到推分支 + 开 PR + 贴自检结果，不手动 approve / merge。

当前阻塞项是**仓库 secret 缺失，不是代码问题**。管理员需在 **Settings → Secrets and variables → Actions** 配置（值与核心仓库一致，密钥不进仓库文件）：

| 类型 | 名称 | 状态 / 用途 |
|---|---|---|
| Variable | `DEVELOPERS` | ✅ 已配置：`Sun-Si-Cheng,Philia093-Cyrene`（逗号分隔的项目成员 GitHub 用户名） |
| Secret | `GATEKEEPER_ACCESS_KEY` | ❌ 待配置：Gatekeeper CLI 访问 Key，缺失时 `Gatekeeper` 直接失败（fail-closed） |
| Secret | `SENSENOVA_API_KEY` | ❌ 待配置：SenseNova 模型 Key，用于 PR 差异审查 |

审查规则在 `docs/collaboration/代码审查技能.md`，门禁策略在 `.gatekeeper.yml`。PR #4 的 `版本一致性`、`Android`、`CodeQL`、`Analyze (actions)` 与 `Merge Authorization` 已全绿，只有 `Gatekeeper` 因缺上述 secret 失败；补齐后重跑失败 job 即可进入自动审查/自动合并流程。secret 值不能通过 GitHub API 读取，需由管理员从核心仓库的对应 secret 复制。

## 环境要求

- JDK 17（`JAVA_HOME` 指向它），Android SDK platform 34
- Node.js 18+（H5 构建与 mock 后端需要）
- 模拟器：MuMu 默认已开 adb，端口 `127.0.0.1:16384`

## 后续扩展

- **iOS / 鸿蒙宿主**：在 macOS / DevEco Studio 上补齐对应 target 与宿主工程。
- **语音/视频通话**：接入后端 `call.*` 信令帧与 WebRTC。
- **端到端加密、Agent 与通话**：E2EE 已按核心协议接入（Android/H5 同口径）；Agent 仅消费消息帧；语音/视频通话待接入。

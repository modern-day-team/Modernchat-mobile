# ModernChat Mobile（Kuikly）

ModernChat 移动端，基于腾讯 [Kuikly](https://github.com/Tencent-TDS/KuiklyUI)（Kotlin Multiplatform + 原生渲染）构建，一码多端。

当前状态：**基础功能已跑通**（登录、会话列表、聊天收发），已在 MuMu 模拟器上端到端验证。

## 已实现的基础功能

| 功能 | 说明 |
| --- | --- |
| 登录 / 退出 | `POST /api/auth/login`，Bearer JWT；token + 用户信息落 SharedPreferences，重启免登录；401 / `kicked` 自动回登录页 |
| 会话列表 | `GET /api/conversations`，头像/昵称/最后消息预览/时间/未读数；WS 收到 `message`、`conv_change`、`read` 自动刷新 |
| 聊天页 | `GET /api/conversations/:id/messages` 拉最新一页并支持 `beforeId` 加载更早；文本消息经 WS `chat` 帧发送（`clientMsgId` 幂等 + 乐观消息对账 + 失败标记）；收到 `message` 实时追加 |
| 已读上报 | WS `read` 帧 + `POST /api/conversations/:id/read` |
| WebSocket | `/ws?token=JWT`，25s 心跳、指数退避重连（1s→30s）、`kicked` 停止重连并清登录态 |

未做（后续迭代）：图片/语音等媒体消息与上传、群管理、通讯录、消息搜索、二维码登录（扫码确认端）、2FA、消息撤回/编辑/表情回应、iOS / H5 / 鸿蒙宿主。

## 技术栈与版本

| 组件 | 版本 | 说明 |
| --- | --- | --- |
| Kuikly | 2.32.0-2.0.21 | `core` / `core-ksp` / `core-annotations` / `core-render-android` / `core-gradle-plugin` 版本必须一致 |
| Kotlin | 2.0.21 | Kuikly 版本号后缀即 Kotlin 版本 |
| KSP | 2.0.21-1.0.28 | 生成页面路由注册代码 |
| AGP / Gradle | 7.4.2 / 7.6.3 | wrapper 指向腾讯云镜像 |
| JDK | 17 | 必须 17，21 与当前 AGP/KGP 组合不兼容 |
| Ktor | 3.0.3 | REST + WebSocket（OkHttp 引擎） |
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
├── ui/Theme.kt  ui/Widgets.kt   主题色、头像、按钮、顶栏等基础组件
└── pages/
    ├── HomePage.kt              @Page("router") 会话列表
    ├── LoginPage.kt             @Page("Login") 登录
    └── ChatPage.kt              @Page("Chat") 聊天

androidApp/                      宿主壳：Kuikly 渲染容器 + 各适配器
tools/mock-server/               本地联调用最小后端（Node + ws）
```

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

后端没起来时可用自带的模拟后端（实现了登录、会话、消息分页、WS 收发与自动回复）：

```powershell
cd tools\mock-server
npm install
npm start                 # 监听 0.0.0.0:8080，token=mock-token
```

App 默认服务器地址 `http://10.0.2.2:8080`（模拟器访问宿主机的标准地址），登录页可改成局域网 IP 联调真机。
若宿主机地址不可达，可用端口反向映射并填 `http://127.0.0.1:8080`：

```powershell
adb -s 127.0.0.1:16384 reverse tcp:8080 tcp:8080
```

对接真实后端时改登录页的服务器地址即可，接口路径与字段严格按 `Modernchat-new/docs/backend/后端需求规格.md` §3。

## Kuikly 两个硬约束（踩过坑）

1. **`body()` 只在页面创建时执行一次**：状态变化不会重建整棵视图树，动态内容必须写在 `attr { }` 里（由 observable 绑定驱动局部更新），列表用 `observableList` + `vfor` + `diffUpdate`；页面级状态切换（登录态）用**页面跳转**而不是条件分支。
2. **Kuikly API 不能跑在 Android 主线程**：`KuiklyRenderJvmContextHandler.callNative` 里有 `assert(!isMainThread())`。网络回调跑在 `Dispatchers.Default` 上，必须用 `Pager.runOnKuikly {}`（内部走 `setTimeout`）切回 Kuikly 业务线程再改状态或跳页，否则崩溃。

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
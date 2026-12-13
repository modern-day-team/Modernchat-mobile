# ModernChat Mobile（Kuikly）

ModernChat 移动端，基于腾讯 [Kuikly](https://github.com/Tencent-TDS/KuiklyUI)（Kotlin Multiplatform + 原生渲染）构建，一码多端。

当前已完成 Kuikly 工程初始化：`shared` 业务模块 + `androidApp` 宿主壳 + Gradle 构建链路全绿，并已在 MuMu 模拟器上验证首页渲染与 `@Page` 路由跳转。

## 技术栈与版本

| 组件 | 版本 | 说明 |
| --- | --- | --- |
| Kuikly | 2.32.0-2.0.21 | `core` / `core-ksp` / `core-annotations` / `core-render-android` / `core-gradle-plugin` 版本必须一致 |
| Kotlin | 2.0.21 | Kuikly 版本号后缀即 Kotlin 版本 |
| KSP | 2.0.21-1.0.28 | 生成页面路由注册代码 |
| AGP | 7.4.2 | Kuikly 官方适配版本 |
| Gradle | 7.6.3 | wrapper 指向腾讯云镜像（见下方「已知坑」） |
| JDK | 17 | 必须 17，21 与当前 AGP/KGP 组合不兼容 |
| compileSdk / minSdk | 34 / 24 | Android SDK 平台 34 |

版本集中在 `buildSrc/src/main/java/Version.kt` 与根 `build.gradle.kts`，改版本时两处一起改。

## 目录结构

```
.
├── buildSrc/                       # 构建常量（Kuikly / Kotlin 版本、插件坐标）
├── shared/                         # KMP 业务模块（页面、组件、状态、网络等）
│   └── src/commonMain/kotlin/com/modernchat/mobile/pages/
│       ├── RouterPage.kt           # @Page("router") 默认入口页
│       └── HelloWorldPage.kt       # @Page("HelloWorld") 示例页
├── androidApp/                     # Android 宿主壳（Kuikly 渲染容器 + 各适配器）
│   └── src/main/java/com/modernchat/mobile/
│       ├── KRApplication.kt
│       ├── KuiklyRenderActivity.kt # 整页承载 Kuikly 页面
│       └── adapter/                # 图片 / 日志 / 路由 / 线程 / 异常适配器
├── gradle/wrapper/                 # Gradle 7.6.3 wrapper
└── local.properties                # 本机 SDK 路径（不入库）
```

- 页面写在 `shared/src/commonMain`，用 `@Page("名字")` 注册；KSP 自动生成 `KuiklyCoreEntry.kt`，**不要手写页面注册表**。
- 原生能力（图片加载、日志、路由、线程）由宿主 `androidApp` 的适配器实现，`shared` 侧只依赖接口。

## 环境要求

- JDK 17（`JAVA_HOME` 指向它）
- Android SDK：platform 34、build-tools 34+
- 模拟器或真机：MuMu 模拟器默认已开 adb，端口 `127.0.0.1:16384`

## 常用命令

```powershell
# 编译 Debug APK
.\gradlew.bat :androidApp:assembleDebug

# 安装到 MuMu（先确认 adb 已连接）
& "D:\Android\sdk\platform-tools\adb.exe" connect 127.0.0.1:16384
& "D:\Android\sdk\platform-tools\adb.exe" install -r androidApp\build\outputs\apk\debug\androidApp-debug.apk

# 启动应用
& "D:\Android\sdk\platform-tools\adb.exe" shell am start -n com.modernchat.mobile/.KuiklyRenderActivity

# 清理重建
.\gradlew.bat clean :androidApp:assembleDebug
```

构建前需保证 `JAVA_HOME` 为 JDK 17、`ANDROID_HOME`/`ANDROID_SDK_ROOT` 指向 SDK。

## 新增页面

1. 在 `shared/src/commonMain/kotlin/com/modernchat/mobile/pages/` 新建 `XxxPage.kt`，继承 `Pager()` 并标注 `@Page("Xxx")`。
2. 重新构建即可，KSP 会自动把页面注册进 `KuiklyCoreEntry`。
3. 跳转：`acquireModule<RouterModule>(RouterModule.MODULE_NAME).openPage("Xxx", pageData)`。

## 跨端契约自检

`test/fixtures/contracts/ws_frames.json` 与 `ws_frames.sha256` 来自 `Modernchat-new/contracts`，按该目录 `README.md` 的流程与主仓金样本同步。`shared/src/androidUnitTest/kotlin/com/modernchat/mobile/ContractFramesTest.kt` 会校验指纹、JSON 结构与新增帧口径（含 `e2ee_state`），防止移动端与主仓协议漂移。

```powershell
.\gradlew.bat :shared:testDebugUnitTest
```

## 已知坑（本仓库已规避）

- **中文路径**：工程位于中文目录，AGP 默认拒绝构建，`gradle.properties` 已加 `android.overridePathCheck=true`。
- **Gradle 发行版下载**：官方 `services.gradle.org` 在本机 JDK 下证书链校验失败（PKIX），wrapper 改指向腾讯云镜像。
- **R8 版本**：AGP 7.4.2 自带 R8 无法解析 Kotlin 2.x metadata，根 `build.gradle.kts` 已覆盖 `com.android.tools:r8:8.6.17`。
- **JDK 版本**：不要用 JDK 21 运行 Gradle 构建。

## 后续扩展

- **iOS**：需在 macOS 上补 `iosX64()/iosArm64()/iosSimulatorArm64()` + `kotlin("native.cocoapods")` 与 `iosApp/Podfile`（Windows 下不声明，避免 CocoaPods 配置失败）。
- **H5**：`shared` 已配置 `js(IR)` target，补齐 `h5App` 宿主与 npm 依赖后可跑 `jsBrowserDevelopmentRun`。
- **鸿蒙**：需 DevEco Studio + 鸿蒙版 Kotlin 工具链。
- **动态化**：Kuikly 支持产物动态下发，后续接入 `static_server` 与灰度发布链路。
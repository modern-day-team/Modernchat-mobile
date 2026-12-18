# 贡献指南

感谢你愿意为 ModernChat Mobile 贡献代码、文档或反馈。本指南说明本地开发、分支与提交约定、代码规范、测试要求与 PR 流程，适用于仓库中的 `shared/`、`androidApp/`、`tools/mock-server/`、`docs/` 与 `.github/`。

参与前请先阅读 [`CODE_OF_CONDUCT.md`](CODE_OF_CONDUCT.md)。安全问题请按 [`SECURITY.md`](SECURITY.md) 私密报告，**不要**开公开 Issue。

ModernChat Mobile 是 Kuikly（Kotlin Multiplatform + 原生渲染）移动端，可作为核心项目 `Modernchat-new` 的组件联合运行，也可独立对接任何实现同一 REST / WS 契约的后端。接口与协议以核心仓库的 `docs/backend/后端需求规格.md` 与 `web/src/types/proto.ts` 为真源。

## 可以贡献什么

- 缺陷修复、性能优化、兼容性与可访问性改进；
- 新功能与原生能力（先开 Issue 讨论设计，避免大改后返工）；
- 文档与中文文案修正；
- 本地 mock server 与测试补强、CI / 构建脚本改进。

## 环境准备

| 依赖 | 版本 / 说明 |
| --- | --- |
| JDK | **17**（21 与当前 AGP / KGP 组合不兼容） |
| Android SDK | platform 34、build-tools 34.0.0；minSdk 24 |
| Gradle | 7.6.3（wrapper 指向腾讯云镜像） |
| Kuikly | 2.32.0-2.0.21（`core` / `core-ksp` / `core-annotations` / `core-render-android` / `core-gradle-plugin` 版本必须一致） |
| Kotlin / KSP | 2.0.21 / 2.0.21-1.0.28 |
| Node.js | 可选，仅 `tools/mock-server/` 本地联调需要 |
| 模拟器 | MuMu 默认已开 adb，端口 `127.0.0.1:16384` |

版本集中在 `buildSrc/src/main/java/Version.kt` 与根 `build.gradle.kts`，不要在各模块写死。

首次开发先看这些文档：

- 功能与构建说明：[`README.md`](README.md)
- 接口与字段真源：核心仓库 `Modernchat-new/docs/backend/后端需求规格.md` §3
- 开发 / 提交规范：[`docs/collaboration/Git开发与提交规范.md`](docs/collaboration/Git开发与提交规范.md)

## 本地启动

```powershell
# 编译 Debug APK
.\gradlew.bat :androidApp:assembleDebug

# 连接 MuMu 并安装
& "D:\Android\sdk\platform-tools\adb.exe" connect 127.0.0.1:16384
& "D:\Android\sdk\platform-tools\adb.exe" install -r androidApp\build\outputs\apk\debug\androidApp-debug.apk
& "D:\Android\sdk\platform-tools\adb.exe" shell am start -n com.modernchat.mobile/.KuiklyRenderActivity
```

后端未就绪时可用自带的模拟后端：

```powershell
cd tools\mock-server
npm install
npm start          # 0.0.0.0:8080，token=mock-token
```

App 默认服务器地址 `http://10.0.2.2:8080`（模拟器访问宿主机）；真机联调在登录页改成局域网 IP。也可 `adb -s 127.0.0.1:16384 reverse tcp:8080 tcp:8080` 后用 `http://127.0.0.1:8080`。

## 分支与提交

`main` 为受保护分支，**不要直接向 `main` 推送**。每项改动使用短生命周期分支：

- 外部贡献者：先 Fork，再在 Fork 中建分支并提交 PR；
- 组织成员：从最新 `origin/main` 建分支，直接推送到 `origin`。

分支命名使用 `<type>/<scope>-<slug>`，全小写 kebab-case：

```text
feat/chat-message-react
fix/net-reconnect-backoff
docs/git-workflow-rules
ci/sync-main-governance
```

开工前与提交前保持同步：

```bash
git fetch origin
git rebase origin/main
```

提交信息使用 [Conventional Commits](https://www.conventionalcommits.org/zh-hans/)，**描述用中文**：

```text
feat(chat): 聊天页支持加载更早消息
fix(net): 修正 WS 重连后退避未重置
docs(ops): 补充 MuMu 联调步骤
```

常用 scope：`shared`、`android`、`chat`、`net`、`storage`、`docs`、`ci`、`tools`。破坏性变更在类型后加 `!`，并在正文写清迁移方式。一次提交只做一件事；不要把无关重构、格式化、依赖升级混进同一个 PR。

**禁止提交**：`keystore.properties`、`*.jks`、`*.keystore`、`local.properties`、任何密码 / 令牌 / 服务器地址、`build/`、`dist-release/`、`node_modules/` 与个人 IDE 配置。

## 代码约定

### 业务层（`shared/`）

- 页面是 Kuikly `@Page`，路由注册由 KSP 生成；`body()` 只在页面创建时执行一次，动态内容必须写在 `attr {}` 里，列表用 `observableList` + `vfor` + `diffUpdate`。
- `visibility(false)` 仍占布局；隐藏并列分支用绝对定位叠放或 `height(0)`，否则会把可见内容顶出屏幕。
- 列表吸底用 `contentSizeChanged` 里计算的 `内容高度 - 可视高度`，不要用 `setContentOffset(0, 99999)`。
- Kuikly 原生桥不能在主线程调用；网络回调在 `Dispatchers.Default` 上，必须用 `Pager.runOnKuikly {}` 切回业务线程再改状态或跳页。日志统一走 `util/McLog`（KLog 走原生桥，主线程会崩）。
- 存储通过 `storage/Prefs` 与 `storage/ChatCache` 的 expect/actual 访问：Android 用 SharedPreferences / SQLite，H5 / JS 用内存兜底；退出登录必须清空登录态与缓存。
- 接口模型放 `data/model/Dtos.kt`，与核心仓库 `proto.ts` 字段级一一对应；REST 走 `data/net/ApiClient.kt`（Bearer + `{"error": "<中文>"}` 解析），WS 走 `data/net/ChatSocket.kt`（25s 心跳、指数退避、`kicked` 停止重连）。
- 图片 / 视频 / 文件消息禁用 `loading="lazy"`；附件请求带 Bearer，媒体下载先落本地缓存再交原生查看器。

### 宿主层（`androidApp/`）

- 原生能力（选图 / 压缩 / 上传、媒体播放 / 下载、文件打开）放 `adapter/`，通过 Kuikly 原生模块桥暴露，业务层不直接依赖 Android SDK。
- `KRImageAdapter` / `MediaModule` / `ImagePickerModule` 的回调注意线程切换与生命周期释放（ExoPlayer、MediaRecorder）。
- FileProvider 的 `file_paths.xml` 只开放必要目录；签名密钥与口令只放本地 `keystore.properties`，不入库。

### 文档与变更记录

- 接口变化先对齐核心仓库文档与契约金样本，再改 `Dtos.kt` / `ChatSocket.kt`；功能 / 架构变化更新 `README.md`；流程约定更新 `docs/collaboration/`。
- 用户可见的新增 / 修复写入 [`CHANGELOG.md`](CHANGELOG.md) 的 `[未发布]` 段。
- 文档与代码放在**同一次提交 / 同一个 PR**。

## 测试与自检

提交 PR 前请在本地跑完对应检查。CI 会重复这些检查，未通过不会合并。

```bash
sh scripts/check-version.sh              # 版本一致性（Kotlin / Kuikly / wrapper / 应用版本 / CHANGELOG）
./gradlew :androidApp:assembleDebug      # 编译 Debug APK（同时编译 shared 与 KSP 页面注册）
```

UI / 交互改动请在 MuMu（端口 16384）或真机验证并附截图；涉及 WS / 重连 / 媒体播放的改动请覆盖断网、401、`kicked`、上滑阅读等路径。

> Windows 下 `npm ci` 可能触发批量删除保护；`tools/mock-server/` 增量补齐依赖请用 `npm install`。

## Pull Request 流程

1. 开 PR 前先 rebase 到最新 `origin/main`，确保 CI 基于最新代码运行。
2. PR 标题使用 Conventional Commits 格式；描述写清：改了什么与为什么、如何验证（命令 / 截图 / 录屏）、关联 Issue（`Closes #123`）、是否破坏契约。
3. 一个 PR 聚焦一个主题；改动较大时先开 Draft PR 或 Issue 对齐设计。
4. 仓库启用了自动审查与自动合并：审查门禁（Gatekeeper）、CI（版本一致性 + Gradle 编译）、CodeQL、`Merge Authorization` 全绿后由机器人 Squash 合并。维护者通常不会手动改写你的提交，PR 标题会成为最终提交信息。
5. 审查中的修改请追加提交，合并前无需强行压成一个（Squash 会处理）。不要对已被审查的共享分支强推。
6. 若 CI 失败，先本地复现并修复；确实与改动无关的环境问题，在 PR 中说明。

## 许可证

ModernChat 项目组使用 Apache License 2.0。你提交的贡献将按同一许可证授权；请在提交前确认你有权提交相关代码与素材。

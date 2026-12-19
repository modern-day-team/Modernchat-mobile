# 更新日志

本文件记录 ModernChat 移动端面向用户的增量变化。格式参考 Keep a Changelog，未发布版本在 `[未发布]` 段累积。

## [未发布]

### 新增
- 三端同步：E2EE 解密对齐核心 #181–#184 口径——`ChatRuntime.decryptForDisplay` 先由页面显示「正在解密…」，再对取钥+解密做短退避重试（`e2eeDecryptBackoffMs=[100,250,450,650]`，即最多 5 次），全部失败才落「无法解密」占位；审查工作流升级到 Gatekeeper 0.9.2 / sensenova-6.9-flash，README 记录管理员需配置的 `DEVELOPERS` 与 `GATEKEEPER_ACCESS_KEY` / `SENSENOVA_API_KEY`。
- 登录期两步验证（2FA）：密码登录返回 `{twofa:true,ticket,method}` 时进入第二因子表单（TOTP/邮箱验证码/恢复码），支持邮箱发码冷却、在途保护与票据失效回退。
- 端到端加密（E2EE）：接入主仓库默认开启 + 服务端托管会话密钥（`GET /api/e2ee/conversations/:id/key`）；Android 用 `javax.crypto`、H5 用 WebCrypto 以 AES-256-GCM 加解密 `enc1.` 信封；密文异步解密并占位、加密失败不降级明文、加密媒体上报 `protected-urls`、`e2ee_state` 同步；SQLite 缓存只落密文原文。
- 扫码确认端（桌面登录）：「我的 → 扫码确认电脑端登录」调用 `POST /api/auth/qr/confirm`（不轮询 `qr/status`）；Android 支持原生相机扫描（CameraX 1.3.4 + MLKit 17.3.0 `ScanActivity`，CAMERA 权限按需申请），H5/不支持扫描时仍可粘贴二维码链接或票据。
- 版本协商：登录页/首页调用 `GET /api/client/version`，`upgradeRequired=true` 顶部提示条（不阻断）；客户端标识常量收敛到 `AppConfig`。
- 跨端契约自检：`test/fixtures/contracts/ws_frames.json` + 指纹（2026-12-15 版，`726df610…`）、`ContractFramesTest`、`E2eeCryptoAndroidTest`（主仓库固定向量）、`E2eeAndLoginCompatTest`；CI 增加 `:shared:testDebugUnitTest` 与 `sha256sum -c`，并复用 runner 预装 Android SDK。
- 工程治理：合入 CI/门禁/Issue/PR 模板/CHANGELOG/`check-version.sh` 等治理文件；CodeQL 暂只分析 `actions`（KMP/Kotlin 2.0 提取暂不可用）。
- 注册页与注册流程：`POST /api/auth/register` 注册后自动登录并进入主界面；登录页新增「立即注册」入口。
- 在线状态：处理 WS `presence` 帧，联系人列表显示在线圆点与「在线/离线」，单聊会话头像显示在线圆点，聊天页标题显示对端在线状态。
- 消息通知：新消息到达且非当前会话时显示应用内顶部通知条，并接入 Android 系统通知与 H5 浏览器通知；免打扰会话与当前会话不打扰。
- 文件发送：新增文件选择/上传能力（Android `ACTION_OPEN_DOCUMENT`、H5 文件选择），文件消息气泡展示文件名并支持带鉴权下载打开。
- 桌面端 H5 宿主：新增 `h5App` 模块与 `:h5App:buildH5Dist` 产物组装任务，支持在桌面浏览器运行同一套业务代码。
- 响应式布局：宽屏（≥720px）主导航切换为左侧竖栏、列表居中限宽；登录/注册页宽屏左右分栏；聊天页消息列与输入区限宽；窗口缩放实时重排。
- 原创品牌标识：全新靛蓝品牌色板与自绘应用图标，导航调整为「消息 / 联系人 / 我的」三栏，移除旧品牌相关文案与占位入口。

### 修复
- Agent 消息（`senderKind=agent`）不再因 `senderId=0` 被误判为本人气泡；E2EE 会话缓存跳过未回显的待发送消息。
- WS 鉴权类 `error` 帧/握手 401 停止重连并清登录态；`e2ee_state` 同步加锁写入。

### 改进
- mock server 支持注册接口、CORS 预检与好友 presence 上下线广播。
- 聊天输入区整合为「＋」附件面板（图片 / 文件 / 语音 / 表情），移动端输入框更宽裕。
- WS 鉴权类 `error` 帧按终止会话处理，避免无效重连。
- H5 端 Prefs 改用 `localStorage`，跳转与刷新后可恢复登录态；各页面进入时自动恢复会话。

### 测试
- 单测补充文件消息内容编解码、注册请求与 presence 帧序列化、文件消息预览占位。

## [1.0.0] - 2026-12-18

### 新增
- 首个可用版本：登录 / 退出、微信式四 Tab、会话列表、聊天收发、本地 SQLite 缓存、WebSocket 心跳与重连。
- 图片 / 语音 / 视频 / 文件消息与应用内预览播放；消息回应 / 撤回 / 编辑 / 引用 / 转发；会话管理与群功能入口。
- 正式签名与 Release 构建流程。

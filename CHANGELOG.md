# 更新日志

本文件记录 ModernChat Mobile 的用户可见变更与版本发布。
格式遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本号遵循语义化版本。

## [未发布]

### 新增
- 同步核心仓库工程治理模式：CI（版本一致性 + Gradle 编译）、AI PR 审查门禁与自动合并、合并授权、Issue / PR 模板、贡献指南与安全政策。
- **登录期两步验证（2FA）**：密码登录返回 `{twofa:true,ticket,method}` 时进入第二因子表单（TOTP 6 位码 / 邮箱验证码 / 8 位恢复码），`POST /api/auth/2fa/verify` 换登录态；邮箱方式可点「发送邮箱验证码」（60s 冷却、在途防重入、票据失效自动返回重登），修复开启 2FA 的账号在移动端无法重新登录（自锁）的问题。
- **E2EE 兼容（主仓库默认开启 + 服务端托管会话密钥）**：经 `GET /api/e2ee/conversations/:id/key` 取托管密钥，Android 端用 AES-256-GCM（`javax.crypto`，`enc1.` 信封 + AAD `mc-e2ee|<convId>|<purpose>`）、H5/JS 端用浏览器 WebCrypto `crypto.subtle` 同口径加解密，与主仓库互通；历史/缓存/入站/编辑密文全部异步解密，解密中与失败显示占位（不把 `enc1.` 当明文或媒体地址）；发送前加密，加密失败不降级明文；加密媒体地址上报 `protected-urls` 防 GC；`e2ee_state` 帧同步开关；会话列表 `encrypted` 预览显示「[加密消息]」；本地 SQLite 缓存只落密文原文（明文不落盘）
- **Agent 消息兼容**：`message` 帧 `from.kind=agent` 与历史 `senderKind/senderAgent*` 字段保留并在气泡标注 `Agent · 昵称`；E2EE 端侧 Agent 信封（`{v:1,kind:"agent",agent,text}`）解密后还原为 Agent 气泡；`agent_*` 流式帧安全忽略
- **跨端契约自检**：新增 `test/fixtures/contracts/ws_frames.json` 与 `ws_frames.sha256`（同步主仓库 2026-12-15 版金样本，指纹 `726df610…`）、`shared/src/androidUnitTest/.../ContractFramesTest.kt`（校验指纹与 `agent.*`/`e2ee_state`/`message_agent` 帧）；CI 增加 `:shared:testDebugUnitTest` 与 `sha256sum -c` 契约校验
- **版本协商**：启动（登录页/首页）调用 `GET /api/client/version?platform=mobile&clientType=kuikly-android&appVersion=`，`upgradeRequired=true` 时在页面顶部显示提示条（不阻断使用）；客户端标识常量收敛到 `AppConfig`（REST 头与 WS query 共用）
- **扫码确认端（桌面登录）**：发现 → 扫一扫新增 `QrLoginPage`——粘贴桌面端二维码链接（`…/app/qr/<票据>`）或纯票据后调用 `POST /api/auth/qr/confirm`（需本机已登录 JWT），不轮询 `qr/status`；输入解析兼容完整链接/query/hash/纯票据

### 修复
- **WS 鉴权错误不再无限重连**：`ChatSocket` 识别鉴权类 `error` 帧（登录失效 / 账号封禁 / 未登录等）与握手 401，停止重连并清登录态回登录页；普通业务错误仍透传页面提示。
- **消息发送异步化**：文本/图片/语音/转发/重试/编辑统一经 `sendChatAwait` / `sendEditAwait` 先封装再发；自己消息回显保留本地明文，避免闪现密文。

## [1.0.0] - 2026-12-18

### 新增
- 首个可用版本：登录 / 退出、微信式四 Tab、会话列表、聊天收发、本地 SQLite 缓存、WebSocket 心跳与重连。
- 图片 / 语音 / 视频 / 文件消息与应用内预览播放；消息回应 / 撤回 / 编辑 / 引用 / 转发；会话管理与群功能入口。
- 正式签名与 Release 构建流程。

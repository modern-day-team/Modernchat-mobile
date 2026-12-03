# 更新日志

## [未发布-管理后台]

- feat(admin)：新增站长后台（设置页入口，仅 admin 角色可见）——概览统计（用户/会话/消息/插件/在线/运行时长，按主仓库 §3.2 分组口径解析）、用户管理（按用户名/昵称搜索 + 正常/封禁筛选 + 上拉分页，封禁 1 天/永久、解封、强制下线、随机重置密码并一次性展示明文）、插件全局下架（按 name 聚合列表 + 开关）
- feat(admin)：新增 admin feature 四层结构（domain 实体与仓储抽象 / data 数据源与实现 / presentation provider 与页面），并在 `di/repository_providers.dart` 注册 `adminRepositoryProvider`（唯一组装点）
- test：新增 `admin_models_test.dart`——统计分组解析、缺字段兜底、角色与封禁态判定（16/16 绿）

## [未发布]

- feat(media)：补齐图片 / 语音 / 视频消息全链路——`image_picker` 选图选视频、`record` 语音录制（m4a/AAC，服务端 audio kind 按 ftyp 容器接受）、`audioplayers` 语音播放（进度条）、`video_player` 视频内联播放；上传走 `POST /upload?kind=`（`ApiClient.upload` multipart 首次启用），消息正文只存站内 URL；气泡按 msgType 分支渲染，图片/表情/视频/语音各有专属视图
- feat(chat)：消息操作菜单补齐——长按气泡弹出引用回复 / 转发 / 收藏 / 表情回应（快捷表情行）/ 复制 / 编辑 / 撤回 / 仅自己删除；失败消息保留气泡标记可点击重发（与主仓库/桌面端口径一致，不再静默移除）；发送带 `replyToId`；WS 消费 `reaction`（聚合计数增量维护）/ `message_admin_deleted` / `typing`（头部「正在输入…」）帧；收到消息自动上送 `delivered` + 已读（300ms 去抖，WS read 帧 + REST 兜底）；进入房间即标记已读
- feat(group)：新增群管理页（群聊头部进入）——成员列表（owner→admin→member 排序、禁言态）、设/撤管理员、禁言 10 分钟/解除、移出群聊、转让群主、邀请好友入群（多选面板）、群公告发布/撤销、全员禁言开关、退群（群主提示先转让）；新增群文件页——列表 / 上传（≤20MB，upload kind=file + 记账）/ 删除（上传者或群主）
- feat(search)：新增全局消息搜索页（会话列表顶部入口）——FULLTEXT 关键词搜索本人已加入会话，结果点击跳转对应会话
- fix(conv)：会话列表最后一条消息按 lastMessageType 显示占位（[图片]/[语音]/撤回等），不再露出媒体 URL；被 @ 的消息列表 `mentionUnread` 置位
- deps：新增 image_picker / record / audioplayers / video_player / file_picker(13.x，FilePicker.pickFile 新 API) / path_provider；Android 补 RECORD_AUDIO 与 READ_MEDIA_* 权限，iOS Info.plist 补麦克风/相册/相机用途声明
- test：错误帧用例改为「标记失败可重发」新契约，并补重发幂等断言（11/11 绿）；`_FakeChatRepository` 补齐新增仓储方法
- feat(契约)：接入主仓库跨端契约金样本——`test/fixtures/contracts/ws_frames.json` 为 Modernchat-new `contracts/` 的同步副本，新增 `test/contract_frames_test.dart` 金样本驱动回归测试（服务端全帧解析为 `WsEvent` 且类型保持、message/reaction/error/kicked 字段逐一核对、上行帧契约键齐全）；CI verify 任务新增指纹校验（LF 归一化 SHA-256），副本被手改而指纹未更新会挂 CI。同步流程见 `test/fixtures/contracts/README.md`，契约总览见主仓库 `docs/项目组架构与集成.md`
- fix(android)：移除 Flutter 脚手架 TODO 与 debug key 签名兜底；release 默认未签名，提供本地 `android/key.properties` 时才使用正式签名，避免 release 包携带 debug 签名
- docs(审计整改)：补 `.gitattributes`（仓库强制 LF，与项目组其余仓库一致）；新增本 CHANGELOG，补齐版本变更记录

## 1.0.0+1

- Feature-First 三层架构骨架（auth / chat / contacts / settings），DI 组合根隔离 data 实现
- 认证：登录 / 注册分段式品牌页，token 存 `flutter_secure_storage`（Android Keystore / iOS Keychain），旧明文令牌一次性迁移并删除
- 扫码确认桌面端登录（票据扫描 + 确认接口 + 设置入口）
- 适配主仓库多端能力：客户端标识、WS query、`kicked` 帧、版本协商
- 设计令牌与移动端交互：品牌蓝、7 档字号、分段控件、吸顶分组、底部导航
- CI：`flutter analyze` + `flutter test` + Android/iOS 构建工作流

<!--
PR 标题请使用 Conventional Commits（中文描述），例如：
  feat(chat): 聊天页支持加载更早消息
  fix(net): 修正 WS 重连后退避未重置的问题
它会成为 Squash 合并后的最终提交信息。
-->

## 改了什么 / 为什么

<!-- 具体改动、背景与动机；一个 PR 只做一件事。 -->

## 关联 Issue

<!-- 例：Closes #123；没有则写「无」。 -->

## 改动类型

- [ ] 缺陷修复
- [ ] 新功能
- [ ] 重构 / 性能优化
- [ ] 文档
- [ ] 构建 / CI / 部署

## 影响范围

- [ ] `shared/`（Kuikly 页面 / 网络 / 缓存）
- [ ] `androidApp/`（宿主 / 原生适配器）
- [ ] `tools/mock-server/`
- [ ] `docs/` / `CHANGELOG.md`
- [ ] `.github/` / `scripts/`

## 验证方式

<!-- 贴出实际执行的命令与结果；UI 改动请附 MuMu / 真机截图。 -->

```bash
# 例：
# sh scripts/check-version.sh
# ./gradlew :androidApp:assembleDebug
# adb install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk
```

## 接口 / 缓存 / 契约

<!--
无则写「无」。
有接口 / WS 帧变更请说明已对齐核心仓库 docs/backend/后端需求规格.md 与 web/src/types/proto.ts，
并同步 shared/src/commonMain/kotlin/com/modernchat/mobile/data/model/Dtos.kt、
ChatSocket.kt 及 contracts 金样本；有缓存字段变更请说明 ChatCache 的迁移处理。
-->

## 自检清单

- [ ] `sh scripts/check-version.sh` 通过（版本一致性）
- [ ] `./gradlew :androidApp:assembleDebug` 编译通过
- [ ] 涉及 UI / 交互时已在 MuMu（127.0.0.1:16384）或真机验证并附截图
- [ ] 文档与代码同一次提交；用户可见变更已写入 `CHANGELOG.md` 的 `[未发布]`
- [ ] 未提交 keystore、签名口令、token、服务器地址、真实用户数据等敏感信息
- [ ] 已阅读并遵守 `CONTRIBUTING.md` 与 `CODE_OF_CONDUCT.md`
- [ ] 涉及安全问题时，已通过 `SECURITY.md` 的私密渠道与维护者沟通

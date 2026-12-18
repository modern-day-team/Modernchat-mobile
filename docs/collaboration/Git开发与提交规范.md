# Git 开发与提交规范

本规范是 ModernChat 项目组所有仓库的开发与提交基线。核心仓库 `Modernchat-new` 以 `main` 为唯一交付分支；SSO / Hub / mobile / desktop 等组件仓库可独立部署，也可与核心联合，联合时以核心仓库的接口、协议与文档为真源。

本仓库（mobile）的唯一远端：`origin` → `https://github.com/modern-day-team/Modernchat-mobile.git`，本地 `main` 跟踪 `origin/main`。

> 历史文档中的 Gitee 引用仅作背景。Gitee 旧仓库已全部关闭，**唯一权威远端是 GitHub**。

## 1. 远端、分支与 Pull Request

- **`main` 是受保护的交付分支：任何改动都不直接 push 到 `main`，必须先开短生命周期分支，经 Pull Request 评审、CI 全绿后合并。**
- 每次开工前先同步主干：`git fetch origin` 后 `git rebase origin/main`（或 `git pull --rebase`），再从最新 `main` 建分支，不在过期基线上开发。
- 禁止向 `main` 强推（`git push --force`）、禁止 `reset --hard` 改写已推送历史。回滚用 `git revert` 并走 PR，不绕过评审。

### 分支命名

统一 `<type>/<scope>-<简短英文描述>`，全小写 kebab-case，不用中文或空格；一个分支只做一件事，生命周期尽量短（一个模块 / 一个修复）。

| 类型 | 格式 | 示例 |
|---|---|---|
| 新功能 | `feat/<scope>-<slug>` | `feat/chat-message-react` |
| 修复 | `fix/<scope>-<slug>` | `fix/net-reconnect-backoff` |
| 文档 | `docs/<slug>` | `docs/git-workflow-rules` |
| 重构 | `refactor/<scope>-<slug>` | `refactor/storage-cache-layer` |
| 测试 / 杂项 | `test/<slug>` / `chore/<slug>` | `test/contract-samples` |
| CI / 构建 | `ci/<slug>` / `build/<slug>` | `ci/sync-main-governance` |
| 紧急修复 | `hotfix/<slug>` | `hotfix/login-401-loop` |

`scope` 与提交信息一致：`shared`、`android`、`chat`、`net`、`storage`、`docs`、`ci`、`tools`；跨模块可省略。有外部议题号时把编号放进 slug（如 `fix/chat-123-typing-loop`）。

### Pull Request

- base 分支固定为 `main`，compare 为功能分支；PR 标题即合并后的提交信息，遵循 §3 的 Conventional Commits + 中文描述。
- 正文至少写清：**动机 / 影响面**、验证命令与结果、关联文档或 issue、是否破坏契约。文档与代码必须已在同一个分支里提交完成（§4）。
- 合并前必须满足：CI 全绿（`repo` / `build` 两组 job）、CodeQL 通过、`Merge Authorization` 通过、Gatekeeper 门禁通过（AI 未发现 critical 问题）、分支已 rebase 到最新 `main`。
  - 只有当 PR **来自本仓库、且作者在仓库变量 `DEVELOPERS` 项目成员白名单中**时才进入 AI 审查与自动合并；`Merge Authorization` 会校验 `head.repo == 本仓库` 和作者白名单。
  - fork / 外部作者 PR：Gatekeeper 跳过、`Merge Authorization` 直接失败，不审查也不自动合并；即使手动合并也会被必过检查挡住。
  - 原生 required approvals 为 0；项目成员 PR 在 CI + Gatekeeper + CodeQL + Merge Authorization 全绿后由 Auto Merge job 自动 Squash。仓库管理员保留 bypass 作为紧急维护口子。
- 合并方式默认 **Squash Merge**：一个 PR 在 `main` 上留一条干净的提交，PR 标题就是最终提交信息。确需保留多提交语义时用 Rebase Merge，并在 PR 中说明原因。
- **AI 只负责开发、推送分支、创建 PR、贴自检结果，然后停下；不得手动 approve 或 merge。** 合并由仓库自动合并策略执行：Gatekeeper 门禁 + CI 全绿后自动 Squash；需要人工干预时由用户操作。
- 紧急修复也走 `hotfix/*` 分支 + 加急 PR，不直接 push `main`。
- 仓库工作流会在合并后清理远端 head 分支；本地执行 `git switch main && git pull --rebase && git branch -d <branch>`。

### 改动规模与拆分

- 一个 PR 只解决一个可独立验收的问题；目标控制在 **20 个文件、800 行有效改动**以内（有效改动不含 `*.sha256` 指纹与构建产物）。
- 超过 **30 个文件或 1000 行有效改动**时必须拆分成可独立合并的小 PR；确因契约 / 缓存 / 前后端联动无法拆分时，在 PR 正文写明不能拆分的理由、审查重点与建议阅读顺序。
- 按可独立合并的阶段或垂直切片拆分（如契约与文档、业务层、宿主适配、测试补强）；每个 PR 自身必须可编译、测试通过、文档与 `CHANGELOG.md` 同步更新，不把半成品接口或不可运行状态合入 `main`。
- 机械性大改动（批量重命名、格式化、依赖升级、生成物刷新）单独开 PR，不与功能或修复混在一起。

组件仓库若另有 PR 约定，以各自约定为准，但未合入其交付分支的改动不算交付。

## 2. 开发循环

1. 明确任务与验收口径，先读对应文档真源（见 §4）。
2. 从最新 `main` 建分支（命名见 §1），小步实现：一个提交只做一件事，不把无关重构塞进功能提交。
3. 按 §5 自检，确保提交后代码可直接运行。
4. 按 §4 在同一次提交内更新文档与 `CHANGELOG.md`。
5. 显式 `git add <路径>` → `git commit` → `git push -u origin <分支名>` → 创建 PR 到 `main`。**每完成一个模块自动做到 PR 就绪，无需等用户提醒；合并由仓库自动合并策略执行（Gatekeeper 门禁 + CI 全绿），AI 不手动 merge。**
6. PR 创建后贴出自检结果与文档链接；自动合并完成后同步本地 `main` 并删除分支。

若工作区存在非本次任务产生的改动，必须按路径显式 `git add`，不要 `git add -A` 一把梭。

## 3. 提交信息

采用 Conventional Commits + 中文描述：

```
<type>(<scope>): <中文描述>
```

| type | 用途 |
|---|---|
| `feat` | 新功能 |
| `fix` | 修复缺陷 |
| `docs` | 仅文档变更 |
| `refactor` | 不改变行为的重构 |
| `perf` | 性能优化 |
| `test` | 测试增补或调整 |
| `build` | 构建 / 依赖变更 |
| `ci` | CI 配置变更 |
| `chore` | 杂项维护 |
| `revert` | 回滚先前提交 |

- `scope` 用模块名：`shared`、`android`、`chat`、`net`、`storage`、`docs`、`ci`、`tools`；跨模块改动可省略。
- 破坏性变更用 `!` 标记，例如 `feat(api)!: 调整 WS 鉴权帧格式`，并在正文写明迁移方式。
- 描述用中文、祈使语气，说清「做了什么」，不写 `update`、`fix bug` 这类空话。
- 需要解释动机或影响面时写正文；正文与标题空一行。

示例：

```
feat(chat): 消息图片支持应用内缩放查看
fix(net): 修复令牌重置链接写入日志
docs(ops): 补充 MuMu 端口反向映射步骤
refactor(storage): 缓存读写归位 ChatCache 抽象
```

## 4. 文档与代码同提交

用户不看提交记录，**文档是了解功能变更的唯一窗口**。涉及下列变化时，必须在同一次提交内同步文档：

| 变化 | 必须更新的文档 |
|---|---|
| 架构 / 取舍 / 功能清单 | `README.md` |
| 接口字段 / 校验 / 错误码 / WS 帧 | 核心仓库 `docs/backend/后端需求规格.md`（**先改文档，再改代码**），并同步 `shared/.../data/model/Dtos.kt`、`ChatSocket.kt` 与 `contracts/` 金样本 |
| Kuikly 页面结构 / 交互 / 信息架构 | `README.md`（功能表）与对应页面源码 |
| 环境 / 构建 / 联调 / 排障 | `README.md` 与 `CONTRIBUTING.md` |
| 用户可见功能增量 | `CHANGELOG.md` 的 `[未发布]` 段 |
| 开发流程 / 提交规范 / 协同约定 | `docs/collaboration/Git开发与提交规范.md` |

补充约定：

- 改接口时先在核心仓库改文档与 `web/src/types/proto.ts`，再同步 `contracts/` 金样本与指纹，最后更新本仓库的 `Dtos.kt` / `ChatSocket.kt` 副本（见核心仓库 `contracts/README.md`）。
- `CHANGELOG.md` 基准版本与 `androidApp/build.gradle.kts` 的 `versionName` / `versionCode` 必须一致，`scripts/check-version.sh` 会校验。

## 5. 提交前自检

通用：

- `git diff --check` 无空白错误；确认无 `keystore.properties`、`*.jks`、token、日志、构建产物入库。
- `AGENTS.md`、`.agent/`、`CODEBUDDY.md` 等 AI 本地规则文件只留在本地，**永不进远端**。
- 涉及接口时确认 REST 形状、WS 帧、状态码与文案已按 §4 同步。

业务层 / 宿主层（`shared/`、`androidApp/`）：

```bash
sh scripts/check-version.sh
./gradlew :androidApp:assembleDebug
```

UI / 交互 / 媒体 / WS 改动请在 MuMu（127.0.0.1:16384）或真机验证，覆盖断网、401、`kicked`、上滑阅读、发送失败重试等路径，并在 PR 中附截图或录屏。

## 6. 禁止事项

- 不提交凭据、私钥、`keystore.properties`、`*.jks`、`.env`、`*.log`、`build/`、`dist-release/`。
- 不把 Kuikly 依赖版本写死在模块里；统一用 `Version.getKuiklyVersion()`。
- 不在主线程调用 Kuikly 原生桥；消息图片不加 `loading="lazy"`；动态内容不写在 `body()` 里而依赖重建。
- 不直接向 `main` push 提交，不在 `main` 上强推、改历史或提交未自检的代码；不绕过 PR 合并。
- 不把 AI 本地规则文件提交到远端。
- 不新增无依据的占位版本号。

## 7. 协同与发版

- 核心项目的接口 / 协议 / 文档是真源；组件项目改造应服务于核心，但必须保留独立部署能力：标准 REST / WS / JWT 口径、凭据与配置数据化、特化逻辑放 `androidApp/adapter/`，不引入硬耦合。
- 跨仓库契约变更：先改核心 `contracts/` 金样本与 `web/src/types/proto.ts`，再同步各组件副本与指纹，最后各仓库分别按本规范提交。
- 版本号基准是 `CHANGELOG.md` 最新正式版本，需同步 `androidApp/build.gradle.kts` 的 `versionName` / `versionCode`，`scripts/check-version.sh` 校验。
- 发版顺序：打 `v<versionName>` tag → CI 构建正式签名 APK + sha256 → 上传 GitHub Release 附件（需登录操作）。签名密钥只放本地或 GitHub Secrets，不入库。

## 8. AI 协作约定

- AI 完成一个模块后自动从最新 `main` 建分支 → `git add` → `commit` → `push -u origin <分支>` → 创建 PR 到 `main`，无需用户提醒。
- 文档与代码必须在同一次提交内更新；用户可见增量必须写入 `CHANGELOG.md [未发布]`。
- PR 正文贴自检命令与结果、文档链接；**AI 到此停下，不手动 approve、不 merge**；仓库在 Gatekeeper 门禁与 CI 全绿后自动 Squash 合并。
- 非本次任务的未提交改动不碰，按路径显式 `git add`。
- AI 本地规则文件只留本地，不提交、不推送。
- 回滚同样走 `revert` 分支 + PR；需要合并或回滚时先说明方案，由用户确认后再执行。

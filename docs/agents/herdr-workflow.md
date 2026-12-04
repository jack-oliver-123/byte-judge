# Byte Judge 的 Herdr 开发流程

Herdr 看板管理任务和会话，Git worktree 隔离任务文件，Magpie 维持现有 Claude Code 模型路由。任务结果由 Git 提交和验收记录确认。看板改为手动开卡，确保会话启动前先绑定工作目录。

## 从卡片开始

1. 建卡时写清任务、涉及的模块、依赖和可观察的验收结果。一个卡片对应一个可审查的改动。依赖别的卡时，等依赖分支合入或明确指定其提交作为开发基线。
2. 在主工作区用 `git worktree add -b herdr/<任务名> .local/herdr-worktrees/<任务名> main` 建立分支和目录。任务名使用小写字母、数字和连字符。用 `alma board show <看板号>` 核对当前卡号，再用 `alma board edit <卡片号> --cwd <任务绝对目录>` 绑定，检查 `alma board card <卡片号>` 显示的目录。
3. 卡片绑定后用 `alma board run <卡片号>` 启动。如果 Claude Code 初始化较慢，先用 `alma herdr chats` 核对是否已有该任务目录下的空会话；需要时用 `alma herdr new --cwd <任务目录> --agent claude --title <任务标题>` 打开空会话，再用 `alma board run <卡片号> --pane <会话ID>` 派单。开始修改前，核对 `git rev-parse --show-toplevel` 和 `git branch --show-current`。
4. 中断后打开同一张卡和同一目录，先查看 `git status --short --branch`、已提交的改动和上次验收结果。会话停下后卡片会进入 Review，仍有未完成事项时继续用原卡跟进。

worktree 只提供文件和 Git 索引隔离。需要数据库、容器或本地服务的任务使用独立的名称、数据和端口。整套后端容器测试与浏览器联调尽量错开，轻量检查可以并行。从共享主工作区启动的旧任务应先结束写入，再按变更归属单独整理。

## 按变更核对文档与测试

| 变更影响 | 先读 | 验收入口 |
| --- | --- | --- |
| 管理员认证、会话、权限 | [认证规格](../specs/001-admin-auth-backend.md) · [认证接口](../backend/auth-api.md) | 后端按受影响入口选用真实 HTTP 或会话测试，检查既有调用兼容性 |
| 题目草稿、测试数据 | [草稿规格](../specs/002-problem-draft-management.md) · [草稿接口](../backend/problem-draft-api.md) | 题目服务定向测试，必要时通过 `ProblemDraftFlowTest` 验证网关链路 |
| B 端草稿编辑 | [编辑规格](../specs/003-admin-problem-draft-edit.md) · [验证记录](../frontend-B/problem-draft-edit-verification.md) | B 端类型检查、构建和涉及行为的浏览器验证 |
| 判题或跨服务边界 | [架构设计](../04.系统架构设计.md) · [需求规格](../02.需求规格说明书.md) | 运行与改动相符的定向验证，说明原型与集成环境的差别 |

改动对外接口、状态、兼容性或异常行为时，同步更新对应规格或接口文档。审查沿实际入口查看完整链路。修复容易复发的缺陷时，验证旧行为失败、新行为通过。有需要时把可复现的问题、原因和预防方式记到所属模块的验证文档，并附提交或证据链接。

## 验收并合入本地 main

- Agent 只提交任务范围内的文件，回卡说明改动、提交号、实际运行的检查和未验证项。测试失败或卡住时注明原因及下一步。测试日志按仓库约定放在 `logs/`，链接使用实际路径。
- 协调者核对 `git log main..<任务分支>` 和 `git diff main...<任务分支>`，复核变更范围与测试证据。需要修复时继续用该卡。可先用 `git merge-tree --write-tree main <任务分支>` 检查已提交版本间的冲突；这一步看不到主工作区的未提交改动。
- 在主工作区确认当前分支与未提交改动的归属，再逐个合入已通过验收的任务分支。若有重叠，先在任务分支整合或解决冲突，保留用户现有文件。合入后核对 `git merge-base --is-ancestor <任务分支> main`，并检查受影响路径。确认后收尾卡片；只有工作区干净且提交已合入时，才可清理该任务的 worktree。

## 与 Magpie 的关系

Magpie 的路由会在候选服务在产生可见输出前失败时尝试后续候选，并尽量维持会话关联。Byte Judge 复用本机已配置的路由。Git worktree 与看板状态由本项目管理。仓库流程采用 Magpie 的子系统文档与验收做法，把触发条件、外部行为、实际验证和缺口记在对应模块。项目运行不依赖改动 Magpie 账号、供应商、路由组或全局配置。

参考 Magpie 上游版本 `b614dfff4257c6a46737e90f85baedb967e74abc`。[子系统设计与审查](https://github.com/yetone/magpie/blob/b614dfff4257c6a46737e90f85baedb967e74abc/docs/subsystems/README.md) · [代码与验收标准](https://github.com/yetone/magpie/blob/b614dfff4257c6a46737e90f85baedb967e74abc/docs/code-standards.md) · [复盘记录](https://github.com/yetone/magpie/blob/b614dfff4257c6a46737e90f85baedb967e74abc/LESSONS.md) · [网关路由](https://github.com/yetone/magpie/blob/b614dfff4257c6a46737e90f85baedb967e74abc/docs/subsystems/gateway-routing.md)

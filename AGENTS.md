# Notes for coding agents

## 改代码之前先读

- [LESSONS.md](LESSONS.md) — 本项目已经踩过的坑，以及本该提前拦住它的规则。
- [代码与验收标准](docs/code-standards.md) — 改动内容、测试、验收、提交与合并的逐条检查项。

## 子系统与文档

改一个已有文档描述的子系统前，先读对应的设计文档并核对它链接的源码。
准备或审查一次改动时，按 [Herdr 开发流程](docs/agents/herdr-workflow.md) 的
"按变更核对文档与测试"表找到该读什么、验收走哪个入口。

改动接口、状态、兼容性或异常行为时，**在同一个提交里**更新对应规格或接口文档，
并检查相对链接和章节锚点仍然有效。

## 任务与规格

任务和规格使用 GitHub Issues，读写前读 [issue tracker](docs/agents/issue-tracker.md)。
领域术语和架构决策见 [domain docs](docs/agents/domain.md)，词汇表在 [GLOSSARY.md](GLOSSARY.md)。

## 多会话并行

一个任务一个 worktree。用 `scripts/herdr-prepare.sh <任务名> <卡片号>` 从本地 `main`
建分支和目录并绑定看板卡片。不检出、不提交、不清理别的会话的工作树。
重资源的后端容器测试和浏览器联调在机器上串行执行。

## 提交

一个提交一个目标。标题写改了什么、用户看到什么变化；正文写怎么验证的、
哪个测试没有它就会失败、哪些没跑。未运行的检查写成"未运行"，不许省略。
未经要求不推送远端。

作者与署名沿用仓库现有配置，不额外添加任务编号。

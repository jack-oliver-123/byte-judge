# Notes for coding agents

- 本目录为 B 端前端，仓库结构、共享约定与当前阶段见 [根目录 AGENTS.md](../AGENTS.md)。
- 技术栈为 Vue 3、TypeScript、Vite、Vue Router、Pinia、shadcn/vue（Reka UI）、Tailwind CSS 4；工程由官方脚手架 `create-vue` 初始化。用户已确认 B 端由 Element Plus 迁移至 shadcn/vue，C 端选型不变。
- 构建基址为 `/admin/`（`vite.config.ts` 的 `base`），部署约定见 [系统架构设计](../docs/04.系统架构设计.md) §2.3。
- 业务请求统一走 `/api/v1/**` 网关路径，前端不直连业务服务；本地开发经 Vite 代理到 `http://127.0.0.1:8080`，正式部署使用同源 HTTPS。
- 基础组件通过 shadcn/vue CLI 安装在 `src/components/ui/`，业务页面与全局设计令牌分别位于 `src/views/`、`src/styles/theme.css`；组件使用 Lucide 图标、Sonner 通知，新增组件继续用 shadcn/vue。
- 功能接入了哪些、验收到哪一层，以 [编辑页验证记录](../docs/frontend-B/problem-draft-edit-verification.md) 和 `../docs/specs/` 里的对应规格为准，不在本文件维护「已接入/未接入」清单。

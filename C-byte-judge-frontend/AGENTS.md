# Notes for coding agents

- 本目录为 C 端前端，仓库结构、共享约定与当前阶段见 [根目录 AGENTS.md](../AGENTS.md)。
- 技术栈沿用 [技术选型调研](../docs/03.技术选型调研.md)：Vue 3、TypeScript、Vite、Vue Router、Pinia、Element Plus、Monaco；工程由官方脚手架 `create-vue` 初始化。
- 部署在站点根路径 `/`，部署约定见 [系统架构设计](../docs/04.系统架构设计.md) §2.3。
- 业务请求统一走 `/api/v1/**` 网关路径，前端不直连业务服务；请求层在 `src/api/http.ts`，错误码映射在 `src/lib/error-action.ts`。
- 页面按 `src/views/` 组织，草稿隔离规则在 `src/lib/draft-cache.ts`；进度以对应规格和验证记录为准。

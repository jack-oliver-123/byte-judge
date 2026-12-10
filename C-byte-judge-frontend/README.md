# Byte Judge 用户端（C 端）

面向用户的前端工程，使用 Vue 官方脚手架 `create-vue`（`npm create vue@latest`）初始化。

## 技术栈

- Vue 3 + TypeScript + Vite
- Vue Router（`createWebHistory`）
- Pinia
- Element Plus（组件库）
- Monaco Editor（Java 21 在线编辑）
- Vitest + Vue Test Utils + jsdom（单元测试）
- ESLint（含 oxlint）+ Prettier

## 环境要求

- Node.js `^22.18.0 || >=24.12.0`（见 `package.json` 的 `engines`）

## 常用命令

```sh
npm install        # 安装依赖
npm run dev        # 启动开发服务器
npm test           # 运行单元测试
npm run build      # 类型检查并构建生产包
npm run preview    # 预览构建产物
npm run lint       # 代码检查（带 --fix，会改文件；推送前用 npx oxlint . + npx eslint . 只查不改）
npm run format     # 代码格式化
```

## 部署约定

- 部署在站点根路径 `/`，与 `../docs/04.系统架构设计.md` §2.3 的 `/`、`/assets/**` 静态资源路径一致。
- 业务请求统一走 `/api/v1/**`，由网关转发；前端不直连业务服务。

## 当前状态

已完成用户侧页面闭环：登录/注册/退出、个人资料与密码、题库检索、题目详情与 Java 21 编辑器、
自定义运行与正式提交、提交历史/详情与状态轮询、学习统计。请求层与 B 端采用同一 envelope、
CSRF 与 `ApiError` 设计；草稿按账户/场景/题目版本/语言隔离存放在会话存储。
用户侧后端接口由并行任务实现，尚未与真实网关联调；类型检查、单元测试与生产构建已在本目录通过，
验收层次以对应规格和验证记录为准。

# C 端用户侧闭环验收记录

| 日期 | 2026-12-31 |
| --- | --- |
| 对应卡 | `c_27e4kj`、`c_s4wc33`、`c_mhi1ku`、`c_66y6h1`、`c_yiznx0` |
| 基线 | `add-consumer-facing-features`（含本轮全部修复） |
| 结论 | 29/29 验收用例通过；发现并修复 11 处只有真实联调暴露的集成缺陷 |

本地无头 Chromium 经 Vite → 真实网关 → user / problem / submission / contest / judge → 本机 go-judge（Linux Temurin 21.0.11）跑通注册、登录、资料、题库、独立 RUN、正式提交 AC、提交历史与题面、我的消息、竞赛报名/正式提交 AC/榜单与报名通知。

## 环境与边界

- Windows 11、Docker Desktop / WSL2；一次性 Compose 项目 `bj-cside-verify`（MySQL 8.4.13、Redis 7.4.12、RabbitMQ、Nacos 3.3.0），`bj-cside-gojudge` 容器使用 `criyle/go-judge:v1.14.2` 与 `mount-combined.yaml`。
- 六服务以 `java -Xmx256m` 启动在 8080～8085（网关、user、problem、submission、contest、judge），Vite 在 `127.0.0.1:15175` 代理 `/api/v1` 至网关。`BYTE_JUDGE_VALIDATION_EXECUTOR=remote`、`BYTE_JUDGE_CONTEST_FIXTURE_ENABLED=true` 仅用于本轮一次性环境。
- 题目与私有赛由真实管理端接口（草稿、四份测试数据、Java 21 校验程序、校验、发布）和受控夹具准备；账号、密码和内部凭据只存在于本地忽略文件，不随记录提交。
- 浏览器为 1366×768 无头 Chromium，经真实接口操作，未注入成功回执。

## 实测结果（29/29）

| 环节 | 结果与证据 |
| --- | --- |
| 管理端准备与真实校验 | 创建题号 1000 草稿 r6，上传 4 份测试数据与 Java 21 回显程序；校验轮次 `PASSED`（go-judge 实跑），发布得到 V1 `PUBLISHED` |
| 公开注册与登录 | 页面注册新用户 `cside_uy6n10w`，登录后进入题库 |
| 个人资料 | 保存昵称与可选手机号并回读一致 |
| 题库 | 已发布题目可见；游客响应不含 `practiceStatus`，登录用户返回本人状态 |
| 题目详情、独立 RUN | Monaco 输入回显程序，自定义输入 `hello`；RUN 终态 `FINISHED / RUN_COMPLETED` |
| 正式提交 | 受理编号返回，提交详情第 1 轮 `FINISHED`、答案正确（AC） |
| 提交历史 | 表格可见本人记录 |
| 我的消息 | 页面加载，未读数与列表显示；报名后出现「报名成功」通知 |
| 竞赛 | 夹具发布私有赛 `C端验收正式赛-mybdvl9u`；列表可见、报名成功、开赛后显示「开始答题」；赛中独立运行 `2138573902463377410 / RUN_COMPLETED`，正式提交 `2138573915172118529 / FINISHED / AC / CONTEST`；榜单显示本人成绩 |
| 页面稳定性 | 全程无未捕获 JS 异常 |

## 本轮联调发现并修复的缺陷

| # | 缺陷 | 修复 |
| --- | --- | --- |
| 1 | 消息模块 `MessageConfiguration` 与 `@Repository` 重复注册 `MessageRepository` Bean，用户服务启动失败 | 移除重复 `@Bean` |
| 2 | `MessageRepositoryTest` 夹具账户 `bob` 违反 4～32 位 CHECK 约束；裸 MyBatis 抛出的重复键异常未被去重守卫识别 | 夹具改为 `bobby`；投递守卫兼容底层重复键异常 |
| 3 | 提交服务 V2 迁移重复添加 V1 已有的 `contestId` 列 | 移除重复列 |
| 4 | 竞赛 `MybatisContestRepository` 为 `final` 类，被 `@Transactional` CGLIB 代理时启动失败 | 改为非 final |
| 5 | `.env.example` 缺少无默认值的 `BYTE_JUDGE_INTERNAL_JUDGE_CREDENTIAL` | 补齐模板并由 `init-local.ps1` 生成 |
| 6 | 竞赛两个 `InternalCallGuard` Bean 未加限定符；提交服务内部接口占位符前缀错误 | 加 `@Qualifier`；改为 `byte-judge.internal.contest-fixture-credential` |
| 7 | 提交与竞赛服务未导入共享 `byte-judge-session.yml`，读不到共享会话/CSRF，C 端 RUN 返回 40301；题目服务个人状态调用默认服务名与提交服务守卫不一致 | 两服务导入共享会话配置；调用方默认身份改为 `problem` |
| 8 | 十进制字符串编号序列化把分页总数与统计计数也输出为字符串，C 端守卫拒绝题库列表 | 计数类型改 `int`，编号保持字符串 |
| 9 | 公开题库摘要缺少 `versionId`、游客响应仍带 `practiceStatus: null`；`findVisible` SQL 缺 SELECT 列；历史题面守卫复用了摘要守卫 | 补真实 `versionId` 与 NON_NULL 省略；修正 SQL 与前端历史题面守卫 |
| 10 | C 端题目提交硬编码 `environmentId=java21`，与判题材料环境不符导致 40910；竞赛夹具把 `samplesJson` 写入 `tagsJson` 列 | 改为 `java21-temurin-21.0.11`；写入正确 `tagsJson` |
| 11 | 竞赛正式提交内部请求未传 `position`；公开列表 `registered` 写死为 false；成绩投影插入漏写 `scenario` 列导致榜单 500 | 补 `position`；列表按会话用户标记报名；投影写入 `'CONTEST'` |

## 自动化复核

- 后端：`./mvnw.cmd -B clean package`（JDK 21，最终复核日志 `logs/backend/gateway/final-full-package.log`）；题目 202、提交 34、竞赛 23、判题 81（5 个沙箱集成按开关跳过）、用户 199 项定向测试均通过。
- C 端：`npm test` 37/37、`npm run type-check`、`npm run build`、`npx oxlint .`、`npx eslint .` 均通过。
- 真实浏览器脚本与日志保留在 `logs/fontend-C/`（不提交）。

## 未运行项与原因

- 有头窗口人工操作、窄屏与纯键盘可达性未运行：本轮只覆盖 1366×768 无头 Chromium 的桌面闭环。
- 原生 Linux 沙箱隔离、cgroup/io/网络隔离未运行：本机为 WSL2 / Docker Desktop，`go-judge` 使用原型合并挂载配置。
- 多实例、跨实例时钟、凭据轮换、真实 MySQL 大规模数据与性能压测未运行。
- 未推送远端；本地提交以 `add-consumer-facing-features` 分支为准。

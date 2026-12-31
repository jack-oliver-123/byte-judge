# C 端用户侧接口（用户服务 / 题目服务 / 提交服务）

本文件记录本轮新增的 C 端闭环接口。所有路由相对 `/api/v1`；错误码沿用
[`ApiError`](../../byte-judge-backend/byte-judge-commons/common-core/src/main/java/com/jack/bytejudge/common/core/response/ApiError.java)。

## 用户本人资料（用户服务）

| 方法 | 路由 | 说明 |
| --- | --- | --- |
| GET | `/users/me/profile` | 返回 `nickname`、`bio`、`phone`；不含角色、状态、认证版本 |
| POST | `/users/me/profile` | 严格 JSON，仅接受 `nickname`、`bio`、`phone`；昵称 1～30 码点，简介 ≤500 码点 |
| POST | `/users/me/password` | 严格 JSON，仅接受 `oldPassword`、`newPassword`、`confirmation` |

旧密码不匹配返回 `40003`（`CURRENT_PASSWORD_MISMATCH`），不修改任何数据；两次新密码不一致或非
8～64 码点返回 `40000`。成功改密在一条 CAS 语句内更新摘要并递增 `auth_epoch`，所有旧会话在下次
受保护请求被拒绝；当前会话同时失效。丢失的 CAS 返回 `40900`。三条路由都在 `ProtectedPaths`
内，经网关与用户服务双重身份复核，POST 需要 CSRF。

## 公开题库（题目服务）

| 方法 | 路由 | 说明 |
| --- | --- | --- |
| GET | `/problems` | `keyword`、`difficulty`、`tags`、`pageNum`（默认 1）、`pageSize`（10/20/50，默认 20） |
| GET | `/problems/{id}` | 详情；`id` 仅接受数字，公开不可访问一律 `40400` |
| GET | `/problems/{id}/navigation` | 同一已发布集合内按题号的上/下一题，边界为 `null` |

列表与详情只读发布时冻结的 `problem_version_snapshot`，不读取当前草稿。详情只返回
`SAMPLE_INPUT`/`SAMPLE_OUTPUT` 样例，隐藏数据、校验程序、摘要与存储路径都不进入响应；
旧版本（无快照）与已下架题目返回统一的 `40400`。关键词按空白分词、词间 AND、字段间 OR，
检索范围为题号、标题、题面、输入输出说明。

## 提交、运行与统计（提交服务）

| 方法 | 路由 | 说明 |
| --- | --- | --- |
| POST | `/submissions` | 严格 JSON；身份只来自会话，`userId` 字段被拒绝 |
| GET | `/submissions` | 本人历史；`problemId`、`verdict`、`pageNum`、`pageSize` |
| GET | `/submissions/{id}` | 本人详情；他人/不存在同为 `40400` |
| GET | `/submissions/{id}/rounds` | 本人轮次，先做归属校验 |
| GET | `/me/statistics` | 本人受理数、有效 AC 数、去重通过题数与列表 |
| POST | `/runs` | 独立 RUN；自定义输入 ≤64 KiB，不含期望输出 |
| GET | `/runs/{id}` | 本人 RUN 结果；24 小时过期后为 `40400` |

`requestKey` 与精确载荷绑定：同 key 同载荷返回原编号，同 key 异载荷返回 `40910`。
RUN 与正式提交使用各自的记录与 id，统计只计入有效 AC 的正式提交。

**执行链路（已接入）**：
- RUN：提交服务以专用身份 `POST /internal/v1/user-runs` 调用判题服务。该独立契约请求源码与
  自定义输入（各 ≤64 KiB）及服务端限频/环境，不含期望输出；判题服务编译后运行一次，返回
  `RUN_COMPLETED`/`COMPILE_ERROR`/`RUNTIME_ERROR`/`RESOURCE_LIMIT`/`SYSTEM_ERROR` 与按 UTF-8
  边界截断至 16 KiB 的 stdout/stderr。提交服务在返回 runId 前把终态写回，轮询首次即结束；
  判题不可达时写 `SYSTEM_ERROR`，不会停留在 `WAITING`。
- 正式提交：提交服务先从题目服务 `GET /internal/v1/problems/{id}/execution-material` 读取
  发布时冻结的输入/期望输出配对、校验程序与限制，再以 `problem` 身份调用判题服务既有的
  冻结契约 `POST /internal/v1/executions`，把有效判定与首个轮次写回。该端点及 DTO 未改动。
  判题不可达时保持非终态供重试，不会伪造判定。

新增部署密钥（均无默认值，缺失即启动失败）：`BYTE_JUDGE_INTERNAL_USER_RUN_CREDENTIAL`、
`BYTE_JUDGE_INTERNAL_EXECUTION_MATERIAL_CREDENTIAL`；正式提交复用 `BYTE_JUDGE_INTERNAL_JUDGE_CREDENTIAL`
与 `BYTE_JUDGE_INTERNAL_JUDGE_SERVICE_NAME`。雪花编号 `BYTE_JUDGE_SUBMISSION_WORKER_ID` /
`BYTE_JUDGE_SUBMISSION_DATACENTER_ID` 仍需部署配置。

**仍未完成**：网关 `ProtectedPaths` 尚未覆盖 `/submissions/**` 与 `/runs/**`，因此没有经过
用户服务的实时身份复核（提交服务自身按会话鉴权并强制归属）。真实 MySQL/Redis/Nacos 下的
全链路联调与 go-judge 沙箱实跑未在本会话验证（Docker 不可用）。不要把这一点表述为已验收
的生产可用性。

## 本人练习状态、提交检索与历史题面（规格 007）

详见 [规格 007](../specs/007-practice-history.md)。以下变更覆盖本节原有公开题库与提交历史口径。

所有 Java long 编号（`problemId`、`problem.id`、`problem.versionId`、
`submission.id`、`round.id`、`contestId`、`verifiedVersionId`、`passedProblemIds` 等）在 JSON 响应中
一律为十进制字符串。`problemNo` 与 `versionNo` 只是展示序号，不是内部版本 ID；`readVersionId`
必须传当前 serving 版本的 `problem.versionId`，版本不符返回 `40910`。

| 方法 | 路由 | 说明 |
| --- | --- | --- |
| GET | `/problems` | 游客公开列表不带个人字段；登录会话附加 `practiceStatus`（`UNTRIED`/`ATTEMPTED`/`PASSED`），并接受同名筛选。查询仍限定当前可见快照集合，个人状态与关键词、难度、标签取交集；个人状态读取失败返回 `50300`，不按“未尝试”降级 |
| GET | `/problems/{id}` | 登录会话附加本人 `practiceStatus`；`versionId` 是真实版本编号 |
| GET | `/problems/{id}/navigation` | 同上；所有含身份或参数的响应 `Cache-Control: no-store` |
| GET | `/submissions` | 新增 `language`、`status`、`scenario`、`contestId`、`from`、`to`；`from` 含、`to` 不含，UTC 时间要求 `Instant.parse` 格式且 `from < to`；`scenario=POST_CONTEST` 映射内部 `AFTER_CONTEST`；`language=JAVA_21` 固定，非法枚举或非正编号返回 `40000` |
| GET | `/submissions/{id}/historical-problem` | 仅本人且 `verifiedVersionId` 非空可读；从绑定版本不可变快照返回题面、说明、限制、样例，下架后依旧可读，隐藏内容与摘要不出响应；旧记录无绑定、他人或不存在统一 `40400` |

实践状态由提交服务按 `problemId` 跨版本、跨场景汇总：有任一有效 AC 为 `PASSED`；有受理记录但无 AC 为
`ATTEMPTED`（含等待、运行、SE）；无受理为 `UNTRIED`。RUN、拒绝请求和发布校验不计。

**竞赛接入契约（尚未接入）**：普通练习提交不得自行指定 `contestId` 或赛事场景。后续竞赛服务应在提交
服务受理事务内写入可信 `contestId`、已报名引用、冻结版本与 `verifiedVersionId`；本次仅提供字段与
迁移，不伪造竞赛数据，也不回填旧提交版本。

**部署凭据（无默认值，缺失即启动失败）**：`BYTE_JUDGE_INTERNAL_PRACTICE_STATUS_CREDENTIAL`
（题目服务调用提交服务）与 `BYTE_JUDGE_INTERNAL_HISTORICAL_PROBLEM_CREDENTIAL`（提交服务调用
题目服务）；内部路径分别为 `POST /internal/v1/practice-status` 与
`GET /internal/v1/problems/{id}/versions/{versionId}`。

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

**网关与实时身份复核**：`ProtectedPaths` 按完整路径段覆盖 `/submissions` 根及全部子路径、
`/runs` 根及全部子路径（含 `/api/v1/submissions-old/**` 等近似前缀的排除），网关在进入提交服务
前读取会话并调用用户服务内部身份接口复核权威账户状态、`authEpoch` 与角色；账号禁用或会话失效后
下一次请求由网关拒绝（401/40100），不会下发到提交服务。提交服务仍按会话鉴权、执行 CSRF 校验并
强制归属，直连服务不能绕过。公开题库 `/api/v1/problems/**` 与 `/api/v1/users/me` 等路径规则不变。

真实 MySQL/Redis/Nacos 下的完整 go-judge 沙箱实跑未在本会话验证。不要把这一点表述为已验收
的生产可用性。

## 我的消息（用户服务）

本人接口均在 `ProtectedPaths` 内，网关与用户服务双重复核身份；写请求需要 CSRF。路由与
`/internal/v1/contest-messages` 契约见 [008 我的消息](specs/008-my-messages.md)。

| 方法 | 路由 | data |
| --- | --- | --- |
| GET | `/me/messages` | `status` 可省略或 `READ`/`UNREAD`；`pageNum≥1`、`pageSize∈{10,20,50}`（默认 20）；返回 `{items,total,pageNum,pageSize}`，按创建时间/编号倒序 |
| GET | `/me/messages/unread-count` | `{unreadCount}`，仅本人可见未读消息 |
| GET | `/me/messages/{id}` | 消息详情 |
| POST | `/me/messages/{id}/read` | 首次记录已读时间并返回详情，重复读取保留首次时间 |
| DELETE | `/me/messages/{id}` | 单条软删除，保留去重墓碑；报名与成绩不受影响 |

`id`/`contestId`/`eventType`/`title`/`summary`/`createdAt`/`readAt`/`targetPath` 中 `readAt` 与
`targetPath` 可空；数字编号以字符串输出。不存在、他人与已删除消息同为 `40400`，分页或编号
非法为 `40000`。竞赛服务使用 `BYTE_JUDGE_INTERNAL_CONTEST_CREDENTIAL` 投递冻结的五类事件，
重复投递按 `(recipientId,eventType,contestId,objectRevision)` 无操作。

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

**竞赛接入约束**：普通练习入口 `POST /api/v1/submissions` 严格只接受 `PRACTICE`，自指定 `contestId`、
`CONTEST`/`AFTER_CONTEST` 场景或额外字段一律 `40000`。可信赛事受理由下方竞赛服务的内部契约完成，
在同一条提交写入中记录 `contestId`、`verifiedVersionId` 与场景；旧提交不回填。

**部署凭据（无默认值，缺失即启动失败）**：`BYTE_JUDGE_INTERNAL_PRACTICE_STATUS_CREDENTIAL`
（题目服务调用提交服务）与 `BYTE_JUDGE_INTERNAL_HISTORICAL_PROBLEM_CREDENTIAL`（提交服务调用
题目服务）；内部路径分别为 `POST /internal/v1/practice-status` 与
`GET /internal/v1/problems/{id}/versions/{versionId}`。

## 竞赛全链路（竞赛服务，规格 009）

详见 [规格 009](specs/009-contests.md)。所有路由相对 `/api/v1`，网关已配置 `/api/v1/contests/**`、
`/api/v1/me/contests/**`、`/api/v1/admin/contests/**` 到 `byte-judge-contest-model`；
`ProtectedPaths` 对 `/api/v1/contests/{id}/(register|problems|runs|submissions|my-result)` 做网关实时
身份复核，列表/详情/榜单允许游客。竞赛服务所有响应带 `Cache-Control: no-store`，全部 Java long 编号输出为
十进制字符串。拒绝响应在 `data` 中给出 `reason` 与 `detail`，调用方应断言拒绝原因而不只看状态码。

| 方法 | 路由 | 语义与 data |
| --- | --- | --- |
| GET | `/contests` | `keyword`、`from`/`to`（ISO 8601，`[from,to)`）、`status`（UPCOMING/RUNNING/ENDED）、`category`（ALL/RECOMMENDED/HISTORY）、`pageNum`、`pageSize`（10/20/50，默认 20）。仅已发布赛事；推荐按开始时间/ID 升序，历史按结束时间/ID 降序；概要仅含名称、赛程、简介、报名数、本人报名状态与统一文案，不含赛前题号/题面/样例/快照引用 |
| GET | `/contests/{id}` | 概要；仅已结束的已发布赛事附 `problemCount`，已撤销赛事仅已报名者可概览并见撤销说明 |
| POST | `/contests/{id}/register` | 需登录与 CSRF；仅 `PUBLISHED` 且服务器时间 `< startAt` 成功，重复报名幂等且不新增通知；`startAt` 等值、赛中、撤销、禁用拒绝并给出 `REGISTRATION_CLOSED`/`WITHDRAWN` 原因 |
| GET | `/me/contests` | 需登录；本人已报名赛事，`status`/`from`/`to` 同列表语义，默认开始时间/ID 倒序；含 `actionLabel`、`participation`（未参赛）、`rank`、`cancellationNotice` |
| GET | `/contests/{id}/problems`、`/contests/{id}/problems/{position}` | 固定题序与冻结题面快照；仅 `PUBLISHED` 且（`start ≤ now < end` 且已报名，或 `now ≥ end`）可读；隐藏测试点、校验程序、环境标识与摘要永不进入响应 |
| POST | `/contests/{id}/runs` | 需登录与 CSRF；仅上述题面访问上下文允许；自定义输入 ≤64 KiB，结果经 `/runs/{runId}` 取本人运行详情；不加载隐藏数据、不产生 AC、不入榜 |
| POST | `/contests/{id}/submissions` | 需登录与 CSRF；严格 JSON `{position,problemId,versionId,language,environmentId,sourceCode,requestKey,scenario}`，`scenario` 仅 `CONTEST`（已报名且 `[start,end)`）或 `POST_CONTEST`（已结束、发布中、无需报名）；服务端核验冻结版本与环境，返回 `{submissionId}` |
| GET | `/contests/{id}/standings` | 开赛后公开实时榜，不封榜；结算中显示 `SETTLING`/`CORRECTING`，终态显示 `SETTLED`；仅含名次、用户编号、昵称、通过数、罚时与各题 `SOLVED/FAILED/UNSOLVED`，不含源码与手机号 |
| GET | `/contests/{id}/my-result` | 需登录；本人名次、通过数、罚时、参赛标记与结算状态 |

状态文案与 [BR-10/11/12](../02.需求规格说明书.md) 一致：未开赛、已报名、开始答题、未报名（报名已截止）、
结算中、竞赛练习、竞赛排名、已撤销发布。前端倒计时只作展示，授权完全由数据库服务器时间决定。

**受控发布来源**：FR-24 全套后台不在本切片内。赛事与私有赛题由受控内部夹具
`POST /internal/v1/contests/fixture/publish`、`/{id}/reschedule`、`/{id}/cancel`、`POST /internal/v1/contests/{id}/rejudge`
创建与变更，仅在 `BYTE_JUDGE_CONTEST_FIXTURE_ENABLED=true` 且 `X-Internal-Service: contest-fixture` +
`BYTE_JUDGE_INTERNAL_CONTEST_FIXTURE_CREDENTIAL` 匹配时可用，使用 `contest_fixture_audit` 留痕。私有赛题
版本与题序快照写入 `contest_problem` 且无 UPDATE/DELETE 路径，不进入公共题库。

**内部契约与可靠通知**：
- 竞赛服务 `POST /internal/v1/contest-messages` 使用 `X-Internal-Service: contest` 与
  `BYTE_JUDGE_INTERNAL_CONTEST_CREDENTIAL`，按 008 契约投递 `REGISTERED`/`RESCHEDULED`/`CANCELLED`/
  `SETTLED`/`REJUDGED`；`contest_outbox` 以 `(recipientId,eventType,contestId,objectRevision)` 唯一，
  业务事务内入队、失败退避补偿，用户服务删除墓碑避免重投复活。
- 竞赛服务 `POST /internal/v1/contest-display-names` 使用同一内部身份，仅返回公开昵称。
- 提交服务 `POST /internal/v1/contest-submissions`、`/internal/v1/contest-runs`、
  `GET /internal/v1/contests/{id}/submissions`、`POST /internal/v1/contests/{id}/submissions/{submissionId}/rejudge`
  使用 `X-Internal-Service: contest` + `BYTE_JUDGE_INTERNAL_CONTEST_SUBMISSION_CREDENTIAL`；
  提交服务以 `X-Internal-Service: submission` + `BYTE_JUDGE_INTERNAL_SUBMISSION_MATERIAL_CREDENTIAL`
  读取竞赛服务 `GET /internal/v1/contests/{id}/problems/{position}/material` 的冻结隐藏材料。
- 提交服务以 `createdAt` 为权威 `acceptedAt`、以 `resultRevision` 标记有效结果修订；竞赛服务按权威快照
  重建 ACM 榜（`AcmRanking`），活动轮次归零后结算并发布 `SETTLED`，之后重判导致结果修订变化时发布
  `REJUDGED` 更正榜。

新增无默认值的部署密钥（缺失即启动失败）：`BYTE_JUDGE_INTERNAL_CONTEST_FIXTURE_CREDENTIAL`、
`BYTE_JUDGE_INTERNAL_CONTEST_SUBMISSION_CREDENTIAL`、`BYTE_JUDGE_INTERNAL_SUBMISSION_MATERIAL_CREDENTIAL`；
`BYTE_JUDGE_CONTEST_WORKER_ID` / `BYTE_JUDGE_CONTEST_DATACENTER_ID` 为竞赛服务雪花编号对。
Flyway：`bj_contest` V1 建竞赛表；`bj_submission` V3 增加 `resultRevision` 与正式赛索引。

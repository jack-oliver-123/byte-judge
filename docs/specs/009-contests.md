# 009 竞赛全链路（报名、答题、正式榜、结算与消息）

依据 [需求规格](../02.需求规格说明书.md) FR-17/18/20/21/22/23、BR-10/11/12/13/14、UX-12/13、
DR-08/09、IR-03/09/11、AR-07、AT-28/31～35/40，以及 [架构设计](../04.系统架构设计.md) §5、§8、§9 和
[项目结构](../05.项目结构.md)。接口见 [C 端契约](../backend/c-side-user-loop-api.md)。
依赖 007（练习状态/历史筛选/历史题面）与 008（我的消息与内部投递契约）。

## 范围与边界

本规格交付可真实开展的**个人 ACM 竞赛**闭环：受控创建私有赛题与赛事、报名与通知、赛时固定题序答题与
独立 RUN、正式提交与判题、实时榜与结算正式榜、赛后练习与重判更正。FR-24 后台竞赛 CRUD/发布闸门与
FR-25 定时任务管理不在本切片内；赛事来源限定为下文的受控发布夹具，接口与环境变量均独立，不开放给
浏览器普通用户。

本切片不做：组队、封榜、 Rating、用户自行退赛、报名费、人数上限、多语言、站内私信、管理端竞赛页面。

## 数据所有权与持久化

竞赛服务独享 `bj_contest` 库，Flyway `V1__create_contest.sql` 建表；所有对外 long 编号使用十进制字符串。

| 表 | 内容与约束 |
| --- | --- |
| `contest` | `id`、`name`、`description`、`startAt`、`endAt`、`publishStatus`（DRAFT/PUBLISHED/WITHDRAWN/DELETED）、`configRevision`、`registrationCount`、`settlementStatus`（UNSETTLED/SETTLING/SETTLED/CORRECTING）、`settlementRevision`、`rankRevision`、`settledAt`、`createdAt`、`updatedAt`；`startAt < endAt` |
| `contest_problem` | 私有且不可变的赛题版本与题序快照：`id`、`contestId`、`position`（1～20，唯一）、`problemId`、`versionId`（唯一）、`problemNo`、`versionNo`、`title`、`difficulty`、`tags`、`statement`、`inputDescription`、`outputDescription`、`timeLimitCpuMs`、`timeLimitWallMs`、`memoryLimitMiB`、`language`、`environmentId`、`samplesJson`、`materialJson`（隐藏测试点与校验程序，仅内部提交链路可读）、`contentDigest`。写入后无 UPDATE/DELETE 路径 |
| `registration` | `id`、`contestId`、`userId`、`revision`、`status=CONFIRMED`、`createdAt`；唯一 `(contestId,userId)`；撤销/结算/重判不删除已有报名 |
| `contest_submission_projection` | 提交服务权威快照的幂等投影：`contestId`、`submissionId`、`userId`、`problemId`、`position`、`acceptedAt`、`scenario`、`status`、`effectiveVerdict`、`verifiedVersionId`、`resultRevision`；唯一 `(contestId,submissionId)` |
| `contest_standing` | 按有效正式记录重算的榜单行：`contestId`、`userId`、`solved`、`penalty`、`lastAcMs`、`perProblemJson`、`revision`、`updatedAt`；唯一 `(contestId,userId)` |
| `contest_outbox` | 通知可靠投递：`id`、`eventType`（五类）、`recipientId`、`contestId`、`objectRevision`、`status`（PENDING/SENT/FAILED）、`attempts`、`nextAttemptAt`、`createdAt`、`sentAt`、`lastError`；唯一 `(recipientId,eventType,contestId,objectRevision)`。发送成功即保留去重行，永不删除；重复投递不生成新事件 |

发布状态与真实时间状态严格区分：`publishStatus` 由受控发布/撤销操作写入；`timeStatus` 由数据库 UTC 时间与
`[startAt,endAt)` 实时计算（`UPCOMING/RUNNING/ENDED`），定时器不授权任何业务操作。撤销后即便时间推进，
所有新报名/题面/RUN/提交仍被拒绝；已报名者的「我的竞赛」保留撤销说明，题面保持受限。

## 受控发布来源与赛题保密

`POST /internal/v1/contests/fixture/publish` 使用 `X-Internal-Service: contest-fixture` 与
`BYTE_JUDGE_INTERNAL_CONTEST_FIXTURE_CREDENTIAL`（≥32 字符、无默认值），且仅在
`byte-judge.contest.fixture-enabled=true`（默认 false）时启用。请求携带赛事名称、简介、UTC 起止时间、
有序赛题列表及每题的冻结题面、公开样例、隐藏测试点与 Java 21 校验程序。服务端在同一事务中：
1. 校验未来开赛、1～20 道有序赛题、隐藏数据与程序非空、环境一致；
2. 写入 `contest` 与不可变 `contest_problem` 快照，标记 `PUBLISHED`；
3. 不向题目服务公共题库写任何行，赛题不获得公共 `problemNo`/搜索投影/附件入口。

另有 `POST /internal/v1/contests/fixture/reschedule`、`/cancel` 支持改期与撤销通知测试；开赛后一律拒绝。
赛前概要、公开列表、我的竞赛、消息、搜索与缓存均不得输出题名/题号/标签/题面/样例/隐藏存储引用；
已报名者开赛前同样不可读题面。结束后已发布赛事向游客开放题面与正式榜。

## 时间、报名与通知

- 报名：`POST /api/v1/contests/{id}/register` 仅 `PUBLISHED` 且数据库时间严格 `< startAt` 成功；
  同一 `(contestId,userId)` 重复请求返回原报名且无副作用、不再发通知；`startAt` 等值、赛中、已结束、
  撤销、禁用账户均拒绝且说明原因。报名成功在同一事务写 `registration` 与 `REGISTERED` Outbox
  （`objectRevision=registration.revision`）；通知异步补偿，业务成功不以即时投递成功为前提。
- 改期/撤销：分别写 `RESCHEDULED`（`objectRevision=configRevision`）、`CANCELLED`
  （`objectRevision=configRevision`）给冻结的当时已报名者；撤销不删除报名与成绩。
- 结算/重判：结算完成写 `SETTLED`（`objectRevision=settlementRevision`）；重判生效写 `REJUDGED`
  （`objectRevision=settlementRevision+1`）给名次变化者。
- 投递：竞赛服务以 `X-Internal-Service: contest` 和 `BYTE_JUDGE_INTERNAL_CONTEST_CREDENTIAL` 直调
  用户服务 `POST /internal/v1/contest-messages`，严格按 008 的四字段契约；仅 HTTP 2xx 且业务码 0 才标记
  `SENT`；超时/暂时故障保留 `PENDING` 并按退避重试（Outbox 补偿）。用户库唯一键与删除墓碑保证重复投递
  不产生重复消息、不复活已删除消息。

## 答题、RUN 与正式提交

- 赛题访问：`GET /api/v1/contests/{id}/problems` 与 `/{position}` 返回固定题序和冻结题面快照；仅
  `PUBLISHED` 且（`start ≤ now < end` 且已报名，或 `now ≥ end`）可读；隐藏测试点、校验程序与
  `materialJson` 永不进入响应。
- 独立 RUN：`POST /api/v1/contests/{id}/runs` 经相同访问校验后调用提交服务内部
  `POST /internal/v1/contest-runs`，只传自定义输入（≤64 KiB），按 existing `/api/v1/runs/{id}` 取本人结果；
  RUN 不加载隐藏数据、不产生 AC、不改正式榜。
- 正式提交：`POST /api/v1/contests/{id}/submissions` 由竞赛服务校验报名/时间/冻结题序与版本，再以
  `X-Internal-Service: contest` 与 `BYTE_JUDGE_INTERNAL_CONTEST_SUBMISSION_CREDENTIAL` 调用提交服务
  `POST /internal/v1/contest-submissions`。提交服务在自身数据库事务中取权威 `acceptedAt`：
  - `CONTEST`：`start ≤ acceptedAt < end` 且已报名，记录可信 `contestId`、`verifiedVersionId`，
    场景库值 `CONTEST`；等于 `end` 拒绝新请求，但此前已受理请求的同载荷重试仍返回原编号。
  - `POST_CONTEST`：`now ≥ end` 且赛事仍发布，无需报名；场景库值 `AFTER_CONTEST`，
    对外映射 `POST_CONTEST`，只影响个人练习记录。
  - 提交服务从竞赛服务 `GET /internal/v1/contests/{id}/problems/{position}/material` 读取冻结的
    隐藏测试点与校验程序（独立凭据 `BYTE_JUDGE_INTERNAL_SUBMISSION_MATERIAL_CREDENTIAL`），
    核对 `versionId`/语言/环境后调用判题服务并写回有效判定。普通练习入口
    `POST /api/v1/submissions` 严格只接受 `PRACTICE`，任何自指定 `contestId`、赛事场景或额外字段均拒绝。

## 计分、实时榜、结算与更正

计分纯规则（BR-12）：单题取该参赛者所有 `CONTEST` 提交中按 `(acceptedAt, submissionId)` 最早的有效 AC；
单题罚时 = `floor((首AC.acceptedAt - start)/60000ms) + 20 × 首AC之前有效 WA/TLE/MLE/RE/OLE 数`；
CE/SE、未解出题、首 AC 之后提交、RUN、`POST_CONTEST` 不计罚时。排序为通过数降序、总罚时升序、
最后一题首 AC 相对开赛毫秒升序；三项相同为并列名次 `1,1,3`，用户 ID 仅决定展示顺序。已报名且至少一条
`CONTEST` 提交者进入正式榜（0AC 亦入榜），无正式提交者显示未参赛/无名次。

榜单读取时竞赛服务调用提交服务权威快照 `GET /internal/v1/contests/{id}/submissions`（含全部正式受理行、
有效判定、活动轮次数与单调 `resultRevision`），以 `submissionId + resultRevision` 幂等更新投影并重算榜：
- 开始后实时榜不封榜，5 秒内收敛；仅公开昵称、用户编号、解题数、罚时与各题 `SOLVED/FAILED/UNSOLVED`
  状态，不含源码、手机号或隐藏数据。昵称通过用户服务受保护内部接口 `POST /internal/v1/contest-display-names`
  查询，失败时以空昵称降级，不泄漏联系方式。
- `end` 后不再受理新 `CONTEST` 提交；活动正式轮次 >0 显示「结算中」，收敛为 0 后 CAS 标记 `SETTLED`
  并发布正式榜与 `SETTLED` Outbox。
- 结算后若权威 `resultRevision` 变化（迟到有效结果或受控重判），榜单进入 `CORRECTING` 并重算，
  以 `settlementRevision` 递增发布更正榜与 `REJUDGED` Outbox；赛后练习与 RUN 永不触发榜单变化。

## C 端与状态文案

导航新增「竞赛」「我的竞赛」。页面：竞赛列表（推荐/历史/筛选/分页）、我的竞赛、比赛答题页（固定题序、
倒计时、独立「运行」与「正式提交」按钮、结果区、截止保留代码并提示赛后练习）、实时榜与赛后练习入口。
状态文案全端一致：未开赛、已报名、开始答题、未报名（报名已截止）、结算中、竞赛练习、竞赛排名、
已撤销发布；前端倒计时仅作展示，授权完全由服务端时间决定。草稿按 `账户/赛事/场景/题目版本/语言` 隔离
（复用 `draft-cache.ts` 的 `context` 段编码 `contest:<contestId>:<scenario>`）。

## 验收计划

先写红测试再实现并转绿；断言拒绝原因而不只看状态码。覆盖：报名截止边界与幂等、未报名越权、
冻结版本不可变、赛前泄题、正式/赛后/RUN 分离、ACM 同分并列与 20 分钟罚时、结算/重判更正、
消息去重与删除不复活、私有数据不进响应。后端用 JDK21 `-am` 定向非容器测试；C 端用
`npm test`、`npm run type-check`、`npm run build`、`npx oxlint .`、`npx eslint .` 与改动文件 Prettier。
全套容器、真实网关与浏览器联调由协调者串行执行，本规格不宣称已通过真实环境端到端验收。

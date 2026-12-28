# 规格 004：测试数据发布校验（状态模型与失效规则）

| 属性 | 值 |
| --- | --- |
| 规格版本 / 日期 | V1.0（已实现）/ 2026-12-07 |
| 对应需求 | FR-11（部分：发布前置条件）、FR-12（测试数据与发布校验）、UX-07（校验状态）、AT-10、AT-19（权限部分） |
| 前置能力 | 规格 001 管理员认证、规格 002 草稿管理、规格 003 B 端草稿编辑 |
| 状态 | 状态模型、失效规则与校验接口已实现，并接入判题服务 `remote` 真实执行；版本创建、发布/下架由[规格 006](006-problem-publication.md) 实现，B 端校验与发布入口已接入，见[判题执行接口](../backend/judge-execution-api.md) |
| 明确不做 | 本片本身不实现不可变版本创建与发布/下架/删除（见规格 006）、C 端检索/详情与公开投影、赛事占用、批量发布、ZIP 导入与第三方题包；见「范围与明确不做」 |

## 现状说明（2026-12-28 核对）

本文件「第一步：事实核查」「Solution」「Testing Decisions」「风险与未决」记录的是 2026-12-07 规格定稿时的代码状态与 A/B/C 待选方案，保留作决策依据。当前代码已越过该时点：

- 题目服务已实现 V6 校验轮次/测试点结果迁移、输入快照与修订号/指纹双重绑定、失效规则、状态机与受保护接口；
- 判题服务已实现 `ValidationExecutionService` 与 go-judge 客户端，题目服务在 `BYTE_JUDGE_VALIDATION_EXECUTOR=remote`（且非 `result-endpoint-enabled`）时通过 `HttpValidationExecutor` 同步调用判题服务执行真实校验；默认 `unavailable` 或测试夹具的 `manual` 仍保留；
- 版本快照、发布闸门与下架已由[规格 006](006-problem-publication.md) 实现；B 端编辑页已接入校验发起/状态展示与发布/下架入口，后端契约见[判题执行接口](../backend/judge-execution-api.md)。

## Problem Statement

规格 002 与 003 分别把「发布校验执行」「版本创建、发布/下架/删除」列入明确不做；需求 FR-12 要求发布前用草稿绑定的数据与环境验证全部测试点，且草稿任何变更使旧验证失效。当前代码无法支撑一次真实校验的端到端运行：判题服务和提交服务都只有 Spring Boot 启动类与配置，没有领取任务、执行、回写或消息消费的代码；go-judge 沙箱只存在于一次性 Node.js 原型中，未接入任何生产服务。因此本片先冻结**发布校验的状态模型、内容摘要与失效规则、接口及发布闸门契约**，把执行器留成明确接口；真实执行何时接入，由用户在本文件的 A/B/C 选项中决定。

## 第一步：事实核查（本规格的事实基础）

以下结论均于 2026-12-07 在分支 `herdr/publish-validation-spec`（基于 `main` 提交 `6a8fdd7`）的已跟踪文件中核实，路径相对仓库根。

### F1 判题服务 `byte-judge-judge-model`：仅启动骨架

- 唯一 Java 类 `byte-judge-backend/byte-judge-models/byte-judge-judge-model/src/main/java/com/jack/bytejudge/judge/JudgeApplication.java`：只有 `@SpringBootApplication` 与 `main()` 调用 `SpringApplication.run`，无字段、无 `@Bean`、无注入协作者。
- 同模块另有 `pom.xml`、`src/main/resources/application.yml`、`application-local.yml`。`pom.xml` 有 `spring-boot-starter-amqp`、`restclient`、`nacos-discovery` 等，但**没有** MySQL、MyBatis、Flyway、Redis、Session 依赖；`application-local.yml` 只配了 RabbitMQ 连接与 Tomcat 访问日志，没有队列、交换机或监听器配置。
- 全后端 grep `@RabbitListener|@KafkaListener|@Scheduled|@FeignClient|@EnableRabbit|@EnableScheduling` 无命中；judge 模块无 `src/test`。
- `byte-judge-backend/README.md` 明确写「judge 当前没有消费者或执行器，保持不接任务」。
- 结论：**没有真实的领取任务、执行、回写**。网关也没有指向 judge 的路由。

### F2 提交服务 `byte-judge-submission-model`：仅启动骨架

- 唯一 Java 类 `byte-judge-backend/byte-judge-models/byte-judge-submission-model/src/main/java/com/jack/bytejudge/submission/SubmissionApplication.java`：同样是裸 `@SpringBootApplication` + `main()`。
- `pom.xml` 声明了 MyBatis-Plus、MySQL、Flyway、Redis、AMQP starter，但 `application-local.yml` 中 `spring.flyway.enabled: false`，且模块内**没有** `db/migration` 目录或任何 SQL；没有 `@FeignClient`、AMQP 生产者/消费者、控制器、实体或 Mapper。
- 网关 `byte-judge-backend/byte-judge-gateway/src/main/resources/application.yml` 把 `/api/v1/submissions/**`、`/api/v1/runs/**`、`/api/v1/admin/executions/**` 等路由到 `lb://byte-judge-submission-model`，但下游没有任何控制器，这些路径只能 404。
- 结论：架构 04 §7.1 描述的「提交服务协调 ValidationExecution → 判题沙箱 → 回写」在当前代码中**不存在**。

### F3 go-judge 沙箱：只在一次性原型中

- 生产代码、配置与 `compose.yaml` 中均无 go-judge 客户端或容器：`compose.yaml` 只有 mysql/nacos/redis/rabbitmq；全后端 grep `go-judge|gojudge|criyle|sandbox` 在生产 Java/YAML 中无有效命中，仅 `byte-judge-backend/scripts/smoke-test.ps1` 输出一句「sandbox remain unverified」。
- 真实 HTTP 调用只在 `byte-judge-backend/prototype/java21-judge/run-prototype.mjs`（Node.js，固定镜像 `criyle/go-judge@sha256:f364e329…`，`POST /run`、`GET/DELETE /file/{fid}`、`GET /version`），文件头明确标注「PROTOTYPE / THROWAWAY」「does not touch user submissions, queues, databases, or shared Compose」。
- **已证明的能力**（`docs/backend/java21-judge-prototype.md` §4）：BR-03 原始字节比较器自检 7/7；Java 21 编译运行端到端 12/12（fresh 与 pooled 各一轮，cgroup retries=0），覆盖 AC、WA、CE、CPU/WALL TLE、MLE、RE、OLE 边界与超限、OLE 压过 TLE 的恢复、合并可写目录、SE；BR-04 证据优先级重判（MLE > OLE > TLE > RE > WA）在原型中可行；子进程 CPU 经 `cpu.stat` 累计。
- **已知限制**（同文档 §5–§7）：
  - Windows 11 无原生 Linux 隔离，只能经 Docker Desktop / WSL2，`sendmsg` 有兼容差异，不能代表生产 Linux 内核；
  - WSL2 cgroup v2 偶发 `memory.swap.max: no such file or directory` 与 `cgroup.builder: random mkdir … no such file or directory`，观察到 69 个残留空 cgroup 目录；原型对 cgroup 错误重试至多 4 次，生产必须保留 `-no-fallback` 且不得静默降级；
  - `io` cgroup 控制器不可用，磁盘 IO 限制无法在本机验证；
  - 沙箱管理容器以 `--privileged` 启动，非特权最小能力集未验证（架构 10.3 要求业务服务不得特权）；
  - go-judge 原始状态优先级与 BR-04 冲突（TLE 可盖住 OLE），适配器必须按独立证据重判；
  - 单实例只有一份 mount 配置且覆盖 `-tmp-fs-param`，编译（256MiB/4096）与运行（64MiB/1024）分离仍需独立池验证；`initCmd` 只在 Build 执行一次，`pool.Put → Reset` 会清空 tmpfs；
  - `-Xmx`/GC 不固定时峰值 RSS 在 18.8–49.1 MiB 间波动；父子进程合并内存峰值、procLimit=128 的最终 RE/TLE 映射、跨任务残留、10s/60s 孤儿清理、双 worker 故障转移、只读 rootfs 与完整网络隔离均未验证。
- `docs/03.技术选型调研.md` §8 仍写「go-judge 是用户接受的优先验证候选，尚未通过原型，也未最终冻结」——原型 12/12 不等于选型冻结。

### F4 题目服务数据模型：可支撑修订绑定，摘要需新增

Flyway 迁移位于 `byte-judge-backend/byte-judge-models/byte-judge-problem-model/src/main/resources/db/migration/`，`application-local.yml` 中 `spring.flyway.enabled: true`：

| 迁移 | 表 | 与本片相关的列 / 约束 |
| --- | --- | --- |
| V1 | `problem`、`problem_no_sequence` | `problem.id`、`currentDraftId`、`status CHECK IN ('DRAFT','DELETED')`、`everPublished TINYINT(1) DEFAULT 0`；题号从 1000 单调递增、不复用。无 `PUBLISHED` 状态。 |
| V2 | `problem_draft` | `revision BIGINT NOT NULL DEFAULT 0` 是 CAS token，每次接受的保存与每次测试数据变更都递增（含内容未变的保存）；`UNIQUE KEY uk_problem_draft_problem(problemId)`，每题仅一行草稿、无历史。无校验状态列、无聚合内容摘要列。 |
| V3 | `problem_artifact` | `contentDigest CHAR(64)`（单文件 SHA-256）、`kind CHECK IN (SAMPLE_INPUT,SAMPLE_OUTPUT,HIDDEN_INPUT,HIDDEN_OUTPUT)`、`caseOrder 1..20`、`displayOrder 0..10000`、`UNIQUE KEY (draftId,kind,caseOrder)`。按摘要寻址文件本体。 |
| V4 | `problem_audit` | 闭集 `event CHECK IN ('PROBLEM_CREATE','PROBLEM_UPDATE','PROBLEM_DELETE','ADMIN_ACCESS','ARTIFACT_UPLOAD')`，`outcome CHECK IN ('SUCCESS','REJECTED','DENIED')`，`reason VARCHAR(48)`。 |
| V5 | 同表 | 放宽 event 为 8 个（增加 `ARTIFACT_REPLACE/DELETE/ORDER`），仍无发布或校验事件。 |

Java 侧为注解式 MyBatis（无 mapper XML）：`ProblemDraftMapper.updateContent` 与 `advanceRevision` 用 `WHERE revision=#{expectedRevision}` 原子 CAS；`ArtifactRegistrationService` 与 `ArtifactMaintenanceService` 在同一事务内调用 `advanceRevision`，因此**修订号已覆盖字段与测试数据变更**，但内容相同的保存也会换修订号。`ProblemStatus` 枚举只有 `DRAFT/DELETED`，Javadoc 写明「Publication states arrive in a later slice」。

可结论：
- `revision` 可直接作为「校验绑定草稿修订号」；
- 单文件 `contentDigest` 可逐文件核对，但**没有**整草稿/整校验输入的聚合指纹，双重比对需要新增列或表（V6 级迁移）；
- `problem_audit` 的闭集需要 V6 级迁移才能加入校验事件，可参照 `src/test/java/com/jack/bytejudge/problem/audit/ProblemAuditMigrationTest.java` 的「旧库+旧数据 → 增量升级」测试模式。

### F5 版本/发布相关代码：不存在

- 全仓 grep `problem_version|ProblemVersion|validation_round|ValidationSpec|ValidationExecution|ValidationStatus|validationRecord` 在代码中无命中；只有文档 `docs/04.系统架构设计.md` §7.1、§11.2 的概念表与链路设计，以及 `docs/specs/002`、`003` 的排除声明。
- `AdminProblemController.java` 端点全集：`POST/GET /api/v1/admin/problems`、`GET /{id}`、`PATCH /{id}/draft`、`DELETE /{id}`；`ArtifactController.java`：`POST/PUT/DELETE/PATCH …/draft/artifacts`。没有 `publish`、`withdraw`、`version`、`validation` 端点。
- 前端 `B-byte-judge-frontend/src/api/problems.ts` 与 `ProblemsView.vue` 同样没有发布/校验请求或入口，页面明示「测试数据上传、校验与发布入口尚未开放」。
- 结论：**没有**版本表、发布接口或校验状态模型。

## 范围与明确不做

**本片做**：校验轮次与测试点结果的数据模型；草稿内容/环境/数据摘要与修订号绑定；未验证/验证中/通过/失败状态机；内容或修订变更触发失效的规则；发起校验、查询状态、查询测试点结果、查询失效状态的接口契约；管理员权限与审计事件；下一片发布接口必须遵守的发布闸门契约；用测试用假执行器验证状态机与失效规则（若采用方案 A）。

**本片明确不做**（见「范围与明确不做」，已由后续切片承接）：

- 不可变版本创建、发布、下架、删除已发布版本、赛事占用与阅读版本竞争——由[规格 006](006-problem-publication.md) 实现；
- 真实沙箱执行：提交服务、判题服务、go-judge 客户端、消息队列与回写链路——已通过判题服务的 `ValidationExecutionService` + 题目服务 `remote` 执行器接入，不引入消息队列；
- C 端展示、竞赛相关校验使用、批量发布、ZIP 导入与第三方题包；
- 修改 `byte-judge-submission-model`（判题服务 `byte-judge-judge-model` 已为执行链路补齐）。

## Solution

在题目服务内新增**校验轮次**与**测试点结果**两张表，以「草稿修订号 + 内容指纹」双键绑定一次校验。草稿任何可发布相关内容变化都会产生新修订号与新指纹，旧轮次被标记为失效，不可用于发布。状态机只由题目服务依据输入快照与执行回写推进；执行器通过明确的端口接口注入，本片可提供测试用假执行器，但不把假执行器接入生产配置。

发布闸门本片只定契约：下一片实现发布接口时，必须原子地核对「当前草稿修订号 == 通过轮次的修订号」且「当前内容指纹 == 通过轮次的指纹」且「语言环境标识匹配」，否则返回 409/40910 并提示刷新。

## User Stories

1. As an 管理员, I want 对当前草稿发起 Java 21 校验, so that 知道它是否满足发布前置条件。
2. As an 管理员, I want 看到每道题当前是未验证/验证中/通过/失败, so that 不必翻日志判断能否继续。
3. As an 管理员, I want 看到每个测试点的判定与失败原因, so that 能定位是哪一组数据没通过。
4. As an 管理员, I want 在我或他人修改草稿后旧校验自动失效, so that 不会拿过期结果发布。
5. As an 管理员, I want 校验运行中仍有变更时该结果被作废, so that 发布不会基于运行中变更过的输入。
6. As an 管理员, I want 查询历史轮次并按内容摘要寻址, so that 能追溯同一份内容曾通过或失败。
7. As an 管理员, I want 发起与查询都要求管理员会话且实时核验, so that 校验程序与结果不外泄。
8. As an 管理员, I want 冲突时拿到当前修订号与指纹, so that 能基于最新内容重新校验。
9. As a 平台维护者, I want 每次发起、完成、失效都有审计, so that 状态变化可追溯。
10. As a 普通用户或未登录者, I want 接口拒绝我的请求, so that 测试数据与验证记录不可读。

## Implementation Decisions

### D1 范围切分与执行接入点

- 依据 F1–F3，生产执行链路当前不可用；本片按「状态模型 + 失效规则 + 接口契约」实现，**不假定**提交/判题链路存在。
- 题目服务定义校验执行端口（例如 `ValidationExecutor`）：入参为冻结的输入快照（草稿字段、全部测试点引用、语言环境标识、资源限制），出参为逐测试点结果与环境证据；生产实现留空，测试用假执行器仅在测试装配中启用。
- 架构 04 §7.1 的目标链路（提交服务协调 VALIDATION 任务 → 判题服务 → go-judge）作为后续接入点，本片不提前修改其服务边界；A/B/C 的选择见「风险与未决」。

### D2 数据模型（V6 级迁移，落在题目服务库）

1. `problemValidationRound`（校验轮次）：
   - `id BIGINT` 雪花主键；`problemId BIGINT`、`draftId BIGINT`；
   - `draftRevision BIGINT NOT NULL`：发起时 `problem_draft.revision` 的快照；
   - `contentDigest CHAR(64) NOT NULL`：SHA-256，覆盖冻结输入的全部字段（见 D2 摘要口径）；
   - `language VARCHAR(16) NOT NULL`：首期只允许 `JAVA_21`；
   - `environmentId VARCHAR(64) NOT NULL`：语言环境/沙箱镜像标识，参与摘要；
   - `status VARCHAR(16) NOT NULL CHECK IN ('RUNNING','PASSED','FAILED','INVALIDATED')`：轮次自身四态；需求中的「未验证」不是轮次状态，而是当前草稿没有匹配轮次时对外计算的值（见 D3）；
   - `startedAt DATETIME(3) NULL`、`finishedAt DATETIME(3) NULL`；
   - `resultSummary VARCHAR(512) NULL`：终态摘要；
   - `failureReason VARCHAR(256) NULL`；
   - 审计字段 `createdById/createdAt/updatedById/updatedAt`；
   - 索引 `(problemId, status, startedAt)` 与唯一键 `(draftId, draftRevision, contentDigest, language, environmentId, roundNo)` 中 `roundNo` 为同键自增序号，保证同一摘要可重复校验且历史可寻址。
2. `problemValidationCaseResult`（每个测试点结果）：
   - `id BIGINT` 雪花主键；`roundId BIGINT NOT NULL`；`caseNo INT NOT NULL`；
   - `kind VARCHAR(16) CHECK IN (SAMPLE_INPUT,SAMPLE_OUTPUT,HIDDEN_INPUT,HIDDEN_OUTPUT)`、`caseOrder INT`、`displayOrder INT`：从冻结的手稿清单复制，不实时关联 `problem_artifact` 的可变行；
   - `artifactDigest CHAR(64) NOT NULL`：该测试点输入与期望输出文件的摘要；
   - `verdict VARCHAR(16) NULL CHECK IN ('AC','WA','CE','TLE','MLE','OLE','RE','SE')`：沿用 BR-04 八类判定；轮次创建时复制清单行为 NULL，执行回写时填值；
   - `evidenceSummary VARCHAR(512) NULL`、`failureReason VARCHAR(256) NULL`；
   - 唯一键 `(roundId, caseNo)`。
3. **摘要口径（冻结）**：`contentDigest = SHA-256( canonicalJson(草稿全部可编辑字段 + 按 (kind,caseOrder,displayOrder) 排序的 artifactId/contentDigest/byteSize 清单 + language + environmentId + 时限内存限制) )`。字符串以 UTF-8 编码，数字用十进制规范形式，null 与缺失必须区分；任一步骤读取或规范化失败即视为「未知」，不得当成空清单或相等。
4. 现有 `problem_draft` 与 `problem_artifact` 结构不变；`revision` 已由每次保存与每次测试数据变更递增（F4），无需额外触发器。

### D3 状态机与失效规则

- 状态：`UNVERIFIED → RUNNING → PASSED | FAILED`；`PASSED/FAILED/RUNNING` 均可被转移到 `INVALIDATED`。`INVALIDATED` 不再回到通过；要重新通过必须发起新轮次。
- 发起校验时：
  1. 读取并锁定当前草稿与清单（`FOR UPDATE`，复用 `ProblemMapper.lockLiveDraft` 与清单读取路径）；
  2. 计算冻结快照与 `contentDigest`，记录 `draftRevision`、语言、环境；
  3. 原子插入 `RUNNING` 轮次并复制测试点清单到 `problemValidationCaseResult`（初始 `verdict` 为 NULL）；
  4. 事务提交后才调用执行端口，不在事务中等待执行。
- 回写时：按轮次 id 更新；**先比对**当前草稿 `revision` 与轮次 `draftRevision`、当前重算 `contentDigest` 与轮次 `contentDigest`、语言环境标识；三者全等才允许写 `PASSED/FAILED`，任一不等则写 `INVALIDATED`。
- 变更触发失效（草稿侧所有写路径统一调用同一失效函数）：`PATCH /draft` 保存、`POST/PUT/DELETE/PATCH …/draft/artifacts` 上传/替换/删除/排序、启用语言变化、环境变化、资源限制变化。失效函数把该草稿 `RUNNING/PASSED/FAILED` 轮次批量置 `INVALIDATED`；已 `INVALIDATED` 的轮次不再重复更新。
- **并发下「运行中被编辑」判定**：双重比对 `revision + contentDigest`。修订号覆盖所有变更（含内容未变的保存），指纹防止哈希碰撞以外的语义漂移并作为发布闸门的第二道锁；运行中发生任何变更都会换修订号，回写时比对不等即作废，旧结果不能用于发布。执行期间的执行器回写可能迟到，题目服务不信任执行器自带的版本信息，只信数据库中冻结的轮次快照。
- 失效是状态字段更新，不删除历史；`INVALIDATED` 轮次及其测试点结果保留供查询。

### D3 补充：真实执行接入后的回写形状（执行切片追加，2026-12-09）

执行端口接到真实沙箱后，下列三点需要按 BR-04 明确，均已实现并记在
[判题执行接口](../backend/judge-execution-api.md)：

1. **只回写已执行的测试点**。BR-04 规定首个非 AC 即终止、后续点「不记为通过或失败」，因此回写允许只报告已执行的点：
   提交的 `caseNo` 必须是冻结行的子集、无重复、无未知号、无 `null` 判定；未提交的行 `verdict` 保持 `NULL`，B 端显示「未执行」。
   一条判定都没有时，必须同时给出轮次级失败原因（编译失败、环境缺失等），否则拒绝回写。
2. **`PASSED` 的口径更严**：只有「全部冻结行都有判定且全为 AC」才置 `PASSED`；只报告部分 AC 的轮次仍是 `FAILED`。
3. **测试点成组**：上传仍允许先登记一组的一侧（规格 002），但**发起校验**要求每个 `(family, caseOrder)` 组都有输入与期望输出，
   否则 400 / `40000`，不创建 `RUNNING` 轮次。

### D4 接口契约

全部相对 `/api/v1`，经网关，要求管理员会话与实时账户核验；写操作要求 CSRF 头；统一响应 `{code,data,message,requestId,serverTime}`。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/admin/problems/{id}/validation` | 发起校验。请求体含 `language`（首期仅 `JAVA_21`）、`environmentId`、`expectedRevision`。冻结快照并创建 `RUNNING` 轮次，返回 `roundId`、`draftRevision`、`contentDigest`、状态。 |
| GET | `/admin/problems/{id}/validation/latest` | 查询该草稿最新轮次状态：状态、修订号、指纹、语言、环境、起止时间、结果摘要、失败原因；无轮次返回 `UNVERIFIED`。 |
| GET | `/admin/problems/{id}/validation/rounds/{roundId}` | 查询指定轮次（含 `INVALIDATED`），用于历史追溯。 |
| GET | `/admin/problems/{id}/validation/rounds/{roundId}/cases` | 查询测试点结果清单：caseNo、kind、caseOrder、displayOrder、artifactDigest、verdict、evidenceSummary、failureReason。 |
| GET | `/admin/problems/{id}/validation/invalidation` | 查询当前草稿是否已失效及最近一次失效原因/时间；供 UI 显示「修改后旧验证已失效」。 |
| PUT | `/admin/problems/{id}/validation/rounds/{roundId}/result` | **内部/测试接口**：执行器回写逐测试点结果与终态；生产环境不对外暴露（由后续执行链路内部调用）。 |

- `roundId` 是雪花 long，JSON 响应用十进制字符串表示（与题目 id 一致），避免 JavaScript 超过 `Number.MAX_SAFE_INTEGER` 后丢精度；路径变量仍按 long 解析，字符串只是传输层表示。
- 执行器派发异常属于校验失败结论，不是请求错误：服务侧把已落库的 `RUNNING` 轮次写为 `FAILED` 并记 `VALIDATION_FAIL`/SUCCESS，POST 仍返回成功响应，data 中状态为 `FAILED`；不向 HTTP 层抛 500，也不把异常堆栈或内部地址写进失败原因。
- 路由归属：以上接口均落在题目服务既有 `/api/v1/admin/problems/**` 前缀，网关无需新增路由。
- 权限：管理员角色 + 用户服务实时核验；直连题目服务同样鉴权；测试点结果、校验程序与验证记录不得出现在任何 C 端响应。
- 错误码沿用既有编号规则（见 `common-core/.../ApiError.java` 与规格 002 D5）：
  - `40910 VERSION_CONFLICT`（HTTP 409）：`expectedRevision` 与当前草稿修订不符；响应带当前修订号与指纹，不产生可见修改；
  - `41300 PAYLOAD_TOO_LARGE`（HTTP 413）：与校验输入相关的单文件超限（沿用既有文件上限语义）；
  - `40001 ARTIFACT_GROUP_LIMIT_EXCEEDED`（HTTP 400）：样例/隐藏数据组数超 20；
  - `40000 INVALID_REQUEST`：语言非 Java 21、环境未知、缺失必需字段等；
  - `40400 NOT_FOUND`：题目、草稿或轮次不存在/不属于该题目；
  - `401/403`：沿用既有认证与权限错误码，不新增。
- 状态查询与失效查询均为只读，不带写侧效应；`Cache-Control: no-store`。

### D5 发布闸门契约（下一片实现，本片只冻结）

下一片发布接口必须在同一数据库事务内完成：

1. 锁定题目与草稿，读取当前 `revision` 与重算 `contentDigest`；
2. 找到该草稿 `status=PASSED` 且 `draftRevision == 当前 revision` 且 `contentDigest == 当前指纹` 且 `language/environmentId` 匹配的最新轮次；
3. 全部通过才创建不可变版本；否则返回 `40910` 并提示「草稿已修改或校验已失效，请重新校验」；
4. 发布等待校验时不持有数据库事务（架构 04 §7.1）。

本片不实现上述接口，但 `GET .../validation/latest` 必须返回发布闸门所需的全部字段，使 UI 与下一片发布逻辑使用同一份判定口径。

### D6 审计事件（V6 级迁移，与 V5 同模式）

`problem_audit.event` 闭集需新增：

| 事件 | 时机 | outcome |
| --- | --- | --- |
| `VALIDATION_START` | 发起校验、轮次落库成功 | SUCCESS / REJECTED |
| `VALIDATION_PASS` | 回写判定全部测试点 AC 且双重比对一致 | SUCCESS |
| `VALIDATION_FAIL` | 回写存在非 AC 或执行失败且双重比对一致 | SUCCESS / REJECTED |
| `VALIDATION_INVALIDATE` | 草稿/数据/语言/环境/限制变更使旧轮次失效 | SUCCESS |
| `VALIDATION_RESULT_REJECTED` | 回写时双重比对不一致，旧结果作废 | REJECTED |

`reason` 沿用 `VARCHAR(48)`，写不下时摘要化；不得记录文件内容、题面全文或判定证据全文。`ProblemAuditEvent` 枚举与迁移 CHECK 必须同步更新，并补「旧库 + 旧数据 → V6 增量升级」测试（参照 `ProblemAuditMigrationTest.java`）。

### D7 UI 衔接（本片只定数据契约）

B 端编辑页通过 `.../validation/latest` 与 `.../validation/invalidation` 展示：当前发布版本（下一片提供）、新草稿修订号、Java 21 校验状态、各测试点状态；修改后把旧校验标记为失效并提示重新校验。本片不在前端实现发布按钮。

B 端无法确认发起结果时只回读最新状态，不自动重发 POST。无法解析的状态或测试点响应按读取失败处理，不显示为未验证或空清单。

## Testing Decisions

### 测试边界

- 后端行为测试经真实网关发起 HTTP，联通真实题目服务、MySQL、Redis、Nacos；不改动其他会话的共享服务。
- 数据库结构变更按 [code-standards.md](../code-standards.md) 要求做增量升级测试：先建 V1–V5 旧库并写入旧审计行与旧草稿，再应用 V6，验证旧数据保留、旧事件可写、新事件可写、非法事件被拒。
- 执行验证使用测试用假执行器：可编排逐测试点 verdict、可延迟回写、可在回写前触发草稿变更，以验证状态机与失效规则；该执行器不进入生产装配。

### 验收场景（对应 FR-12 与 AT-10）

1. **AT-10 未验证**：新建草稿、录入测试数据后未发起校验，`.../validation/latest` 返回 `UNVERIFIED`；发布闸门契约判定不可发布。
2. **AT-10 语言**：`POST .../validation` 传非 `JAVA_21`（或缺失 language）返回 400/40000；只支持且必须提供 Java 21，不提供语言子集。
3. **AT-10 缺样例/隐藏数据**：草稿缺少任一组样例或隐藏数据时发起校验返回 400/40000，不创建 `RUNNING` 轮次。
4. **FR-12 全部测试点**：假执行器返回全部测试点 AC 时轮次为 `PASSED`；任意一点非 AC 或执行异常时为 `FAILED`，并逐点保留 verdict 与失败原因。
5. **AT-10 校验失败不可发布**：`FAILED` 轮次不满足发布闸门。
6. **FR-12 草稿变更失效**：保存草稿字段、上传/替换/删除/排序测试数据任一操作后，原 `PASSED` 轮次变为 `INVALIDATED`，`.../validation/invalidation` 报告已失效；发布闸门拒绝。
7. **FR-12 运行中被编辑**：发起校验后、执行器回写前修改草稿；回写时双重比对不等，结果写为 `INVALIDATED` 而非 `PASSED`，旧结果不可发布。
8. **FR-12 历史可追溯**：同一内容指纹重复校验生成不同 `roundId`，可分别查询测试点结果；`INVALIDATED` 轮次历史仍可查。
9. **并发修订冲突**：`expectedRevision` 过期时返回 409/40910 且不产生可见修改，响应带当前修订号与指纹。
10. **权限**：游客 401、普通用户 403、伪造身份头无效、直连题目服务仍鉴权；测试点结果不出现在 C 端响应。
11. **审计**：发起、通过、失败、失效、结果作废各产生对应事件；事件在 V6 CHECK 内，非法事件被数据库拒绝。
12. **迁移**：V1–V5 旧库+旧数据应用 V6 后旧审计行与草稿可读写，新事件可写，非法事件报约束错误。

## Out of Scope

- 不可变版本、发布/下架/删除、赛事占用；
- 提交服务、判题服务、go-judge 生产客户端、消息队列；
- 真实沙箱执行与 BR-04 判定的生产实现；
- C 端检索/详情与公开投影；
- ZIP 导入与第三方题包兼容。

## 风险与未决（定稿时记录，现状见文首「现状说明」）

> 以下 R1/R2 是 2026-12-07 的待拍板记录；执行方案已落地为「题目服务 `remote` 执行器同步调用判题服务的 go-judge 执行入口」，不再需要就 A/B/C 拍板。R3/R4 中的环境标识与环境验收约束仍然适用。

### R1 执行链路当前不可用（阻塞真实端到端校验）

F1–F3 已证明：判题/提交是骨架，go-judge 只在原型中。按当前代码状态，**这一片不能端到端跑通一次真实校验**；本片只能验证状态机与失效规则，除非用户选择 B（在题目服务内直接调沙箱）或 C（先补判题服务）。

### R2 三个执行方案（需用户拍板）

| 选项 | 内容 | 工作量 | 风险 |
| --- | --- | --- | --- |
| A（推荐） | 本片只做状态模型 + 失效规则 + UI 数据契约 + 测试用假执行器；执行接口留空，生产执行后续接入 | 小：V6 迁移、题目服务状态机与接口、假执行器测试、B 端状态展示 | 不能验证真实沙箱判定与 BR-04；真实执行何时接入未定，发布仍不可用 |
| B | 本片在题目服务内直接调用 go-judge 沙箱做校验执行，绕过 judge/submission 链路 | 中到偏大：生产级 Java HTTP 客户端、沙箱部署与特权容器、逐点比较与证据重判、绕过架构 04 服务边界的代价 | 与架构 04 §7.1 的服务边界冲突，后续补提交/判题时需迁移或重复实现；Windows/WSL2 限制使本机无法完整验收 |
| C | 先补判题服务（及提交服务），再在其上做校验 | 大得多：提交与判题两端的数据模型、消息、任务领取/续租/回写、沙箱接入、幂等与配额 | 周期最长；go-judge 选型未冻结且 WSL2 限制仍未解，可能返工 |

推荐 **A**：它把 FR-12 最容易被绕过且最难事后补的「输入快照 + 修订/指纹双重失效 + 发布闸门契约」先冻结下来，用假执行器即可验证所有状态转换与并发作废规则；执行链路是独立且更大的工程，不应阻塞本片。B 会绕过既定服务边界并制造后续迁移成本；C 范围远超本片且依赖未冻结的沙箱选型。若用户要求本片必须产出一次真实校验通过的记录，则应选择 B 或 C 并相应扩大本片范围。

### R3 Windows/WSL2 对验收的影响

- 本片的状态机与失效规则可在 Windows 本机经真实网关验证；
- 任何真实沙箱执行（B/C）的**生产验收只能在原生 Linux 进行**：WSL2 cgroup v2 不稳定、`io` 控制器缺失、`--privileged` 边界未验证、sendmsg 差异；
- 即使采用 A，原型 12/12 的结果也只是 `docs/backend/java21-judge-prototype.md` 中记录的既有结论，本片未重新执行，不能当作本片验收结果。

### R4 其他未决

- 执行器回写接口的鉴权与内部身份：架构 04 要求内部服务身份，本片只定义内部/测试端口，生产接入时确定；
- `environmentId` 的具体取值与不可变环境标识由沙箱选型决定，当前未冻结（F3）；
- 聚合摘要的规范化格式需在实现评审时冻结为可复现算法（含 JSON 键序、数字与 null 表示），避免同内容算不同摘要；
- `docs/README.md` 的「功能规格索引」原只列 003；本片合入后已补齐 001、002、004、005、006；
- 本片未创建 GitHub Issue；如需按 [issue-tracker.md](../agents/issue-tracker.md) 追踪，由协调会话另行创建。

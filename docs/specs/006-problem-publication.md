# 006 题目发布、不可变版本与下架

| 项目 | 内容 |
| --- | --- |
| 状态 | 已实现（本地分支 `herdr/validation-program-publish`） |
| 依据 | 需求 FR-11、BR-08、AT-10、AT-11、AT-20；规格 004 D5 的发布闸门契约 |
| 迁移 | `V8__create_problem_version.sql`（本切片独占序号） |
| 明确不做 | 真实执行链路、C 端公开投影、赛事占用、批量发布、ZIP 导入、前端发布按钮 |

## 1. 范围

规格 004 只冻结了发布闸门契约、没有实现发布；`ProblemStatus` 当时只有 `DRAFT/DELETED`。本切片补上：
发布接口、不可变版本表、发布指针、下架接口与 `PUBLISHED` 状态，并把「逻辑删除前必须先下架」真正接上。
发布闸门的三方核对按 004 D5 实现：**当前草稿修订号 == 通过轮次的修订号**、**当前内容指纹 == 通过轮次的指纹**、
**语言环境标识匹配**，任一不满足即拒绝。

## 2. 数据模型（V8）

### 2.1 `problem_version`（不可变发布版本）

| 列 | 说明 |
| --- | --- |
| `id` | 雪花主键 |
| `problemId` | 题目身份 |
| `versionNo` | 每题从 1 单调递增，不因下架复用；唯一键 `(problemId, versionNo)` |
| `draftId` / `draftRevision` | 发布时冻结的草稿与修订号 |
| `contentDigest` | 发布时重算的 SHA-256 指纹（口径同 004 D2.3） |
| `language` / `environmentId` | 通过校验的语言与沙箱标识，CHECK 限定 `language='JAVA_21'` |
| `validationRoundId` | 提供证明的 `PASSED` 轮次；**不加唯一键**：下架后原样重发会复用同一轮次 |
| `status` | `PUBLISHED` / `WITHDRAWN`，两态闭集 |
| `publishedProblemId` | 生成列 `IF(status='PUBLISHED', problemId, NULL)` + 唯一键，保证每题至多一个在服版本 |
| `publishedById` / `publishedAt` | 发布人与时间 |
| `withdrawnById` / `withdrawnAt` | 下架人与时间；CHECK 要求 `WITHDRAWN` 必填、`PUBLISHED` 必须为空 |

下架是状态变更而不是删除：行永远保留，`problem_version` 因此同时是发布历史与下架历史。

### 2.2 `problem` 表

- 新增 `currentVersionId BIGINT NULL`：当前发布指针。
- `ck_problem_status` 放宽为 `('DRAFT','PUBLISHED','DELETED')`。
- 新增 `ck_problem_current_version`：`status <> 'PUBLISHED' OR currentVersionId IS NOT NULL`，
  使「在服但没有版本」这种状态在数据库层不可表示。
- `everPublished` 仍在首次发布时置 1，仅作历史标记；它**不再**阻止删除。

### 2.3 审计闭集

`problem_audit.event` 新增 `PROBLEM_PUBLISH`、`PROBLEM_WITHDRAW`（V8 放宽 CHECK）。
成功与拒绝都记录：拒绝时 `outcome=REJECTED`，`reason` 为闸门失败子句（见 §4）。

## 3. 状态与生命周期

```
DRAFT --发布--> PUBLISHED --下架--> DRAFT --逻辑删除--> DELETED
```

- 只有 `DRAFT` 可发布；`PUBLISHED` 重复发布只在「同一修订号 + 同一指纹 + 同一语言环境」时幂等返回在服版本，
  其他情况一律 409，提示先下架。
- 只有 `PUBLISHED` 可下架；从未发布或已下架时下架返回 400，同一修订号重放视为幂等成功。
- **逻辑删除要求 `status='DRAFT'`**（FR-11「需先下架」）：本切片把 002 中「仅删除无发布历史的草稿」
  收紧为「删除未被服务的草稿」。下架后的题目重新回到 `DRAFT`，因此可以删除；已发布版本行与历史保留。
  删除后 `status='DELETED'`，发布接口要求 live 草稿，故「逻辑删除后不得重新发布」自然成立。

## 4. 接口契约

全部相对 `/api/v1`，要求管理员会话、实时账户核验与 CSRF 头；统一响应 `{code,data,message,requestId,serverTime}`。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/admin/problems/{id}/publication` | 发布。body `{expectedRevision,language,environmentId}` |
| POST | `/admin/problems/{id}/publication/withdrawal` | 下架。body `{expectedRevision}` |
| GET | `/admin/problems/{id}/publication` | 当前发布状态；未发布时 `version` 为 null |

发布/下架成功 data：

```json
{
  "id": "123", "problemNo": 1000, "problemStatus": "PUBLISHED", "repeated": false,
  "version": {
    "versionId": "456", "versionNo": 1, "draftRevision": 3,
    "contentDigest": "…64 hex…", "language": "JAVA_21", "environmentId": "java-21-local",
    "validationRoundId": "789", "status": "PUBLISHED",
    "publishedAt": "2026-12-09T10:00:00Z", "withdrawnAt": null
  }
}
```

`versionId`、`validationRoundId` 用十进制字符串传输（雪花 long 超出 JavaScript 安全整数范围）。
下架响应形状相同：`problemStatus` 为 `DRAFT`，`version.status` 为 `WITHDRAWN` 且带 `withdrawnAt`。

错误：

| HTTP / code | 含义 |
| --- | --- |
| 409 / 40910 | 闸门拒绝，data 为 `{reason,currentRevision,currentContentDigest}` |
| 400 / 40000 | 缺少 expectedRevision、语言不是 Java 21、environmentId 无效、下架未发布的题目 |
| 404 / 40400 | 题目不存在或已逻辑删除 |

`reason` 取值：

| reason | 触发 |
| --- | --- |
| `REVISION_CHANGED` | `expectedRevision` 与当前草稿修订号不符（含下架时的同一检查） |
| `ENVIRONMENT_MISMATCH` | 该修订号有通过轮次，但语言或环境标识不同 |
| `CONTENT_CHANGED` | 该修订号、该环境下有通过轮次，但内容指纹不同 |
| `VALIDATION_NOT_PASSED` | 当前修订号没有任何通过轮次（未验证/失败/已失效） |
| `ALREADY_PUBLISHED` | 题目已在服且与本次请求内容不一致，需先下架 |

环境先于内容比较：指纹本身包含语言与环境，用另一环境校验必然也换指纹，报 `ENVIRONMENT_MISMATCH`
才是可执行的提示（「在你发布的环境重新校验」）。

## 5. 闸门实现位置

`problem/publication/application/ProblemPublicationService#publishOrThrow` 在**一个事务内**：

1. `drafts.lockDetail(problemId)` 锁题目与草稿（`FOR UPDATE`），已删除视为 404；
2. 读 live 清单与程序，用 `ValidationContentDigest.compute` 重算当前指纹；
3. 比对 `expectedRevision`；
4. `rounds.findPassedRound(problemId, revision, digest, language, environmentId)` 取证明，
   缺失时用 `findLatestPassedRound` 判定具体失败子句；
5. 插入版本行（`versionNo = MAX+1`，持锁计算），再 CAS 更新 `problem`（`WHERE status='DRAFT'`）；
6. 写 `PROBLEM_PUBLISH/SUCCESS` 审计。

拒绝路径的审计在事务回滚**之后**写（与 `ValidationService` 的缺程序拒绝同模式），否则拒绝记录会随事务一起回滚。

## 6. 明确未做与风险

- ~~**版本不含内容快照**~~：已由 §7 的 V9 补齐（2026-12-09）。版本行现在带不可变内容快照，
  旧版本可按摘要独立读出；但读取目前只有服务层入口，没有 HTTP 接口，C 端与判题读取固定版本仍属下一片。
- 草稿字段保存（`PATCH /draft`）目前不检查 `status='PUBLISHED'`，而测试数据与程序写入走 `lockLiveDraft`（要求 DRAFT），
  两者不一致。FR-11 的「编辑已发布版本应生成新草稿」需要独立切片处理。
- 赛事占用（BR-08 的「未结束赛事占用时禁止破坏性操作」）不在本切片，发布/下架目前不检查占用。
- 容器测试（V1→V8 增量升级、闸门真实 SQL）本切片只写不跑，清单见交付报告。

## 7. V9：版本内容快照（2026-12-09 增补）

FR-11 要求「旧发布版本继续服务」。V8 只冻结了**发布的是哪一份内容**（`draftRevision` + `contentDigest` +
`language` + `environmentId` + `validationRoundId`），草稿一经继续编辑，这些信息就重建不出当时的题面与数据。
V9 补上缺失的物料。

### 7.1 三张不可变表

| 表 | 主键 | 内容 |
| --- | --- | --- |
| `problem_version_snapshot` | `versionId` | 标题、题面、输入/输出说明、难度、标签（JSON）、CPU/墙钟时限、内存限制、语言、环境标识、必须能被重算复现的 `contentDigest` |
| `problem_version_artifact` | `(versionId, kind, caseOrder)` | `artifactId`、`displayOrder`、`contentDigest`、`byteSize`、`fileName` |
| `problem_version_program` | `(versionId, language)` | `programId`、`contentDigest`、`byteSize`、`fileName` |

**不复制字节**：测试数据与校验程序本来就在内容寻址卷上按摘要寻址（`objects/<ab>/<cd>/<digest>`），
快照只存摘要、大小与展示名。同一份文件被多个版本共享时只存一份，快照大小不随文件大小增长。
`artifactId` / `programId` 不是内容，但冻结指纹（§D2.3）包含它，所以快照必须保留，否则重算不出它本该证明的指纹。

### 7.2 存量版本标记为不可读

`problem_version` 增加 `snapshotState`（`CAPTURED` / `UNRECOVERABLE`）。V9 之前发布的版本没有快照，
而用当前草稿「补」一份只有草稿确实未变时才正确——唯一的证明方式是重算指纹，而重算恰恰需要缺失的那些行。
伪造快照会服务从未被校验过的内容，比报错更糟，因此存量行一律标记 `UNRECOVERABLE`，默认值随后切回 `CAPTURED`。

### 7.3 读取与不可变守卫

`ProblemVersionSnapshotService` 提供 `readServed(problemId)`、`read(problemId, versionNo)`、
`readProgram(versionId, language)`，返回 `PublishedContent`（快照 + 已解析的测试点与程序字节 + 重算摘要）。

三道闸，任一失败都抛 `UnreadableVersionException`（`LEGACY_UNRECOVERABLE` / `SNAPSHOT_MISSING` / `DIGEST_MISMATCH`）
或 `ArtifactStorageException`，**绝不回退当前草稿**：

1. `snapshotState == CAPTURED`；
2. 用快照重算的摘要等于版本行上的 `contentDigest`；
3. `ArtifactStore.read(digest, byteSize)` 如实校验摘要与大小。

不可变性不加数据库触发器（触发器分不清应用写入与运维修复，静默回滚比测试变红更糟），
改由 `ProblemVersionSnapshotImmutabilityTest` 读 mapper 注解守卫：快照表只允许 INSERT 与 SELECT。

### 7.4 仍未闭环

- **没有 HTTP 读接口**：读取只在服务层，C 端与判题按版本取内容仍需一片。
- **字节保留策略未变**：逻辑删除不动字节对象；若将来引入清理，被旧版本引用的对象不能被回收。
- **版本清理路径不存在**：快照随版本数线性增长（仅元数据，不含字节）。

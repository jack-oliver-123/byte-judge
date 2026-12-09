# 校验程序作为独立草稿资产（V7）

FR-12 要求每份草稿的每个启用语言都有一份校验程序，用它验证全部测试点。当前草稿模型、测试数据
`problem_artifact` 与规格 004 都没有这个概念，因此本决策先回答一个问题：这份程序**存在哪里**。
结论是独立草稿资产 `problem_draft_program`，每个 `(draftId, language)` 一行，文件按内容摘要寻址，
内容摘要纳入发布校验的内容指纹。

## 复核结果：三种候选的实际代价

| 候选 | 为什么不可用 |
| --- | --- |
| 复用 `problem_artifact` 的 `kind` | `kind` 是闭集 `SAMPLE_INPUT/SAMPLE_OUTPUT/HIDDEN_INPUT/HIDDEN_OUTPUT`，语义是「测试点输入/输出」；加一个 `PROGRAM` 会让程序占用 `(draftId, kind, caseOrder)` 槽位，而 `caseOrder` 1..20 与 20 组上限都是按测试点计的。程序是「每个语言一份」，没有 `caseOrder`，与这个唯一键的维度直接冲突；放宽键就要动测试数据的槽位语义与既有 20 组规则 |
| 加草稿文本列 | 程序是文件：有 1 MiB 上限、有摘要、有原始文件名，与测试数据同一条流式边界和同一个按摘要寻址的卷。放进 `problem_draft` 的 `MEDIUMTEXT` 会让摘要与体积校验从流式退化为「先整段读进内存再判断」，并让每个读草稿的查询都带上程序正文 |
| 独立表 + 复用存储端口 | 唯一键 `(draftId, language)` 直接表达 FR-12 的「每个语言一份」；行只存 `contentDigest/byteSize/fileName`，正文落在既有的受保护卷上，与测试数据共用同一个 `ArtifactStore` 实现，不复制第二套存储 |

## 决策

1. **表 `problem_draft_program`（V7）**：`id`、`draftId`、`language`（`CHECK language = 'JAVA_21'`）、
   `contentDigest CHAR(64) ascii_bin`（正则约束）、`byteSize`、`fileName`、`createdById/At`、
   `updatedById/At`；`UNIQUE KEY (draftId, language)`；`byteSize BETWEEN 1 AND 1048576`。
   不建外键，与 V1–V6 一致：draftId 由所有写路径先取的草稿行锁保证，题目归属经草稿间接到达。
   没有 `isDelete` 列：槽位只有「占用」与「空」两态，删除即删行并释放槽位，与 `problem_artifact` 相同。
2. **写入协议**：注册、替换、删除三个用例全部走既有 `RevisionCheckedDraftMutation`（CAS on
   `expectedRevision`）：锁草稿 → 改行 → 推进修订 → 按 `PROGRAM_UPLOAD/REPLACE/DELETE` 失效旧校验
   → 写成功审计，六步同一事务。每次成功修订号 +1，回执带 `language/contentDigest/byteSize/fileName/revision`。
   字节仍在事务外先落盘；失败时行与修订一起回滚，只留下一个无引用对象，沿用既有清理边界。
3. **拒绝审计**：失败在事务回滚之后另写一条 `REJECTED` 审计，原因沿用测试数据的分类
   （`SIZE/INVALID/SLOT/NOT_FOUND/REVISION/STORAGE`）。写入日志会随事务一起回滚，所以拒绝事实必须
   落在回滚之外，否则「为什么被拒」不可追溯。
4. **摘要口径**：`ValidationContentDigest` 的规范文档新增 `programs` 数组（按语言排序，只含
   `language/contentDigest/byteSize`，不含行 id 与文件名），因此程序的替换或删除与测试数据变更一样
   改变指纹，旧轮次在回写时被判定失效。这是一次**有意的口径变更**：既有轮次的指纹与重算值不再相等，
   下次比对即作废——与「没有程序就没有有效校验」一致。
5. **开始校验的前置条件**：`StartValidation` 在冻结事务内要求该语言存在程序，缺失则抛
   `ValidationProgramMissingException`，由统一错误出口返回 HTTP 400 / `40002 VALIDATION_PROGRAM_REQUIRED`
   （文案直接点出缺 `JAVA_21` 程序），事务内不写 `RUNNING` 轮次，并在事务外记
   `VALIDATION_START / REJECTED / PROGRAM_MISSING`。冻结快照 `ValidationExecution` 也带上程序元数据，
   因为程序就是验证测试点的输入。

## 后果

- 程序与测试数据共享一个内容寻址卷与一个 `ArtifactStore` 端口；端口留在 `artifact` 包（它只描述
  「按摘要存字节」，不含测试数据语义），因此没有第二套存储实现，也不需要搬动既有调用点。
- 程序的语言直接复用 `ValidationLanguage`：程序语言与校验语言是同一个闭集，两套词汇会让
  「该语言的程序是否存在」变成不可判定。
- 语言集合仍只有 `JAVA_21`，所以 `DELETE .../draft/program?expectedRevision=N` 不需要 `language`
  参数就指向唯一槽位；未来启用新语言时，该端点必须同步扩展为按语言定位。
- 三个写端点都返回同一份回执形状（语言、摘要、大小、文件名、新修订号），删除也返回被删程序的元数据。
- 未做：程序正文的读取端口（`ArtifactStore` 只有写入），执行器接入时再定；B 端界面；删除后的对象清理。
- 已知缺口：`fileName` 只是展示元数据，可能与 Java 公共类型名不一致，编译期的文件名由执行器按冻结
  快照决定；`40002` 是规格 004 错误表之外新增的业务码，B 端若要区分「缺程序」需单独识别它。

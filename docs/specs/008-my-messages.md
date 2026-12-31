# 008 我的消息

依据 [02](../02.需求规格说明书.md) FR-17、UX-11、BR-14、DR-09、IR-09、AT-27/40 和 [04](../04.系统架构设计.md) §9.1、§12。用户服务拥有消息。管理员以个人身份访问，游客先登录并保留返回位置。仅提供系统通知。

## 本人接口与页面

C 端 `/messages` 走网关 `/api/v1/me/messages`。沿用五字段响应、共享会话及网关和用户服务实时复核。所有查询和修改从会话取收件人，写请求必须携带 CSRF。不存在、他人的和已删除的消息统一 40400，非法参数 40000，未登录 401，CSRF 错误 40301。

| 方法和相对路径 | 语义与 data |
| --- | --- |
| GET 根路径 | `status` 省略为全部，或 `READ`、`UNREAD`。`pageNum` 从 1 起，`pageSize` 可选 10、20、50，默认 20。按创建时间、编号倒序，返回 `{items,total,pageNum,pageSize}`，过末页为空 |
| GET `/unread-count` | `{unreadCount}`，导航只统计本人可见未读消息 |
| GET `/{id}` | 只读详情，不自动标记已读 |
| POST `/{id}/read` | 打开详情时调用，无请求体，首次记录已读时间并返回详情，重复查看保留首次时间 |
| DELETE `/{id}` | 确认后单条软删除，返回 null，报名和成绩不变 |

消息返回字符串 `id`、`contestId`、`eventType`、`title`、`summary`、`createdAt`、可空 `readAt` 和 `targetPath`。时间为 ISO 8601。用户服务用固定文案及正整数生成 `/contests/{contestId}`。撤销通知不带链接。C 端只允许精确匹配的已注册站内竞赛路由，目标撤销或入口未接入时解释原因。目标服务独立检查当前可见性。查看和删除后重新查询列表和计数，区分无消息、加载失败和写结果未知，不自动重放写请求。

## 竞赛通知接收契约

竞赛服务按事件发生时冻结的收件人逐个直调用户服务 `POST /internal/v1/contest-messages`，不经公网网关。必须带 `X-Internal-Service: contest` 和 `X-Internal-Credential`，对应独立环境变量 `BYTE_JUDGE_INTERNAL_CONTEST_CREDENTIAL`（至少 32 字符）。会话、其他服务凭据均无权投递。严格 JSON 示例

```json
{"recipientId":"42","eventType":"REGISTERED","contestId":"7","objectRevision":"1"}
```

三个编号均为正十进制 long 字符串。类型限定 `REGISTERED` 报名确认、`RESCHEDULED` 改期、`CANCELLED` 撤销发布、`SETTLED` 结算完成、`REJUDGED` 正式成绩重判更正。修订分别取稳定的报名、配置、结算或成绩更正事件修订，同一赛事同类的不同事件必须有不同修订。禁止传入自由文本、URL、题目和成绩载荷。

用户库 V9 以 `(recipient_id,event_type,contest_id,object_revision)` 唯一。消息行兼作投递成功记录，首次插入和重复无操作均在本地事务提交后返回 `code=0,data=null`。删除仅写删除时间，永久保留唯一键和墓碑（至少 180 天）。重复投递不能重置已读或删除。收件人不存在返回 40400，凭据拒绝 403。发送方只在 HTTP 成功且业务码为 0 后确认，超时或暂时故障按原键补偿，非法请求需纠正。

## 验收计划

- 用非容器 HTTP/应用测试验证受控投递、会话归属、分页和错误原因，用 Vitest 验证界面操作与响应契约。先跑旧行为，回退核心保护确认测试真实变红，再恢复复跑。按 CI 执行无修复 lint，新增凭据同步配置和启动夹具。
- 协调者串行运行 MySQL 增量测试（V8 旧数据升级 V9、重投、隔离、排序、删除）及真实网关、浏览器检查（取消/确认、空态、失效、窄屏、键盘）。分别记录实现与验收状态。
- 本卡交付接收端。竞赛业务事件、Outbox 与补偿由后续卡接入。正常 10 秒和恢复后 60 秒需在发送链路接通后实测。

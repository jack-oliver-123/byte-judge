# 校验程序上传接口

| 项目 | 内容 |
| --- | --- |
| 服务 | `byte-judge-problem-service`（经网关，管理员会话 + 实时核验 + CSRF） |
| 迁移 | `V7__create_problem_draft_program.sql`（一草稿一语言一程序） |
| 规格 | 需求 FR-12、规格 004 D1/D3 |

## 接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/v1/admin/problems/{id}/draft/program?language=JAVA_21&expectedRevision=N` | 首次上传，占用该语言槽位 |
| PUT | `/api/v1/admin/problems/{id}/draft/program?language=JAVA_21&expectedRevision=N` | 替换字节，槽位不变 |
| DELETE | `/api/v1/admin/problems/{id}/draft/program?language=JAVA_21&expectedRevision=N` | 删除并释放槽位 |

请求为 multipart，只有 `file` 一个部件；`language` 与 `expectedRevision` 走查询参数（不接受在正文里覆盖）。
成功 data 统一为 `{language,contentDigest,byteSize,fileName,revision}`，`revision = expectedRevision + 1`。

## 规则

- 单文件上限 1 MiB（与单个测试数据文件相同），**空文件不是程序**，直接 400；
- 同一草稿同一语言只有一个槽位：第二次 `POST` 显式拒绝（400），不会静默覆盖，替换必须走 `PUT`；
- 三个写操作都要求 `expectedRevision` 等于当前草稿 `revision`，过期返回 409 / 40910 且无可见修改；
- 上传、替换、删除都会使该草稿的旧校验轮次失效，并写 `PROGRAM_UPLOAD` / `PROGRAM_REPLACE` / `PROGRAM_DELETE` 审计；
- 文件按内容摘要存受保护卷，删除程序**不**删除摘要对象（可能仍被其他清单或题目引用）；
- 详情与保存冲突回显里的 `programs` 只含 `{language,contentDigest,byteSize,fileName,updatedAt}`，
  没有标识符、路径与正文；`updatedAt` 仅供界面显示最后变更时间。

## 错误

| HTTP / code | 含义 |
| --- | --- |
| 400 / 40000 | 语言不是 Java 21、缺少参数、槽位已占用、空文件、槽位没有程序可删 |
| 401 / 40100 | 未登录或会话失效 |
| 403 / 40300 / 40301 | 无管理员权限 / CSRF 缺失或无效 |
| 404 / 40400 | 题目或草稿不存在、已删除 |
| 409 / 40910 | 草稿 revision 冲突 |
| 413 / 41300 | 单个文件超过 1 MiB |
| 503 / 50300 | 受保护卷或业务存储无法完成必需操作 |

缺少程序时发起校验返回 400 / 40002 `VALIDATION_PROGRAM_REQUIRED`；校验与发布的完整契约见
[规格 004](../specs/004-publish-validation.md) 与 [规格 006](../specs/006-problem-publication.md)。

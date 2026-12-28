# B 端题目发布与下架验收记录

| 日期 | 2026-12-28 |
| --- | --- |
| 对应规格 | [004 测试数据发布校验](../specs/004-publish-validation.md)、[006 题目发布与下架](../specs/006-problem-publication.md) |
| 看板卡 | `c_zcz4ls` |
| 验收基线 | `herdr/publication-check` 的 `be569cc` |

本地无头 Chromium 跑通了 Java 21 校验、发布、下架和两种幂等操作。五种发布冲突均由真实服务返回，拒绝原因与审计一致。发布和下架回执丢失后，页面各自动读取一次状态，未观察到自动重放。独立的 Prettier 检查有 4 个基线文件未通过。

## 环境与边界

- Windows 11、Docker Desktop / WSL2、Playwright 驱动 Chromium `149.0.7827.55`，主页面视口 1360 × 960。浏览器访问 `http://127.0.0.1:15173/admin/`，Vite 将 `/api/v1/**` 转发至真实网关 `127.0.0.1:61970`。默认端口 8080 已占用，本次只在启动时覆盖代理目标。
- 隔离启动 gateway、user、problem、judge，使用一次性 MySQL 8.4.13、Redis 7.4.12、Nacos 3.3.0。前端 `VITE_VALIDATION_ENVIRONMENT_ID=java21-temurin-21.0.11` 与校验回执一致。problem 调用 judge，由本机 go-judge 容器使用 Linux Temurin 21.0.11 执行 `Main.java`。
- 专用管理员在页面登录。通过浏览器上下文经同一代理准备题号 1000 的专用草稿，保存题面、上传一组样例和一组隐藏数据的输入与期望输出、上传 Java 21 回显程序，得到 r6。另用专用普通用户验证权限。账号、密码及会话凭据不随记录提交。
- 校验、发布和下架均从编辑页操作。下表标明了构造数据、修改出站请求和丢弃响应的位置。未伪造成功回执、冲突原因或鉴权响应。

## 实测结果

### 校验、发布与下架

两页先读到相同状态，再依次确认同一操作。每次确认框均显示题号 1000 和 r6，确认前没有发布或下架写请求，确认后各发一次 POST。

| 操作 | 真实回执与页面结果 | 持久化核对 |
| --- | --- | --- |
| 发起校验 | HTTP 200、`code=0`，第 1 轮 `2137456816378875906` 返回 `PASSED / ALL_AC`，发布按钮可用 | 两组数据对应的隐藏输入、隐藏输出、样例输入、样例输出共 4 条结果均为 `AC` |
| 发布，再从另一页重复发布 | 两次均为 `200 / 0`，`repeated` 依次为 `false`、`true`，均返回 V1、`PUBLISHED`，第二页提示没有产生新版本 | 两次 `versionId` 同为 `2137457065411481601`，此时仅 1 条版本记录、1 条发布成功审计 |
| 下架，再从另一页重复下架 | 两次均为 `200 / 0`，`repeated` 依次为 `false`、`true`，题目回到 `DRAFT`，第二页提示本次没有新的变更 | 同一 V1 变为 `WITHDRAWN`，此时仅 1 条下架成功审计 |

首次写入回执的 `publishedAt`、`withdrawnAt` 含毫秒以下精度，重复操作回读到毫秒。逐字段比较时仅对应时间精度不同。幂等性按版本 ID、状态、版本行数和成功审计数核对。

### 发布闸门

五次发布均收到 HTTP 409、`code=40910`。逐次核对 `data.reason`、`currentRevision`、64 位十六进制 `currentContentDigest`、页面提示和操作入口。每次只有 1 次发布 POST，随后 1 次 `GET /publication`。`problem_audit` 中每个原因各有 1 条 `PROBLEM_PUBLISH / REJECTED`。

| `data.reason` | 触发条件 | 页面提示与入口 |
| --- | --- | --- |
| `ENVIRONMENT_MISMATCH` | V1 下架后，在浏览器将 r6 发布请求的 `environmentId` 改为 `java21-another` | 校验环境与发布环境不一致，前往校验区块 |
| `CONTENT_CHANGED` | 仅在一次性库临时改动 r6 题面，保持修订号不变。拒绝后恢复原题面 | 内容与通过校验时不一致，重新读取草稿 |
| `ALREADY_PUBLISHED` | V2 已在服，从仍显示草稿的另一页发起发布，在浏览器将环境改为 `java21-another` | 该题已在服务中，前往下架 |
| `REVISION_CHANGED` | V3 下架后经真实草稿 PATCH 将 r6 保存为 r7，原页按 r6 确认发布，服务端返回当前修订号 7 | 草稿已有新修订，提示 r6 与 r7 的差异，重新读取草稿 |
| `VALIDATION_NOT_PASSED` | 新开 r7 页面显示校验失效，发布按钮禁用。为验证服务端拒绝及页面处理，从旧页确认发布，仅在浏览器将 `expectedRevision` 改为 7 | 当前修订号没有校验通过的轮次，前往校验区块 |

### 会话、权限和响应丢失

| 场景 | 操作和结果 |
| --- | --- |
| `403 / 40301` | 保留旧页，退出后重新登录管理员。旧页发布被拒，随后仅 `GET /auth/csrf` 一次，返回 `200 / 0`。页面提示“安全凭据已更新，请手动再次发布”。再次手动确认才发出下一次 POST，创建 V2，仍关联 r6 的同一通过轮次。 |
| `401 / 40100` | 退出会话后在原页发布，页面提示本次未生效。点击“重新登录并返回本页”，登录页带 `relogin=1` 和原编辑页 `redirect`。登录成功后回到同一题目编辑地址，发布按钮可用，含首次失败在内共 1 次发布 POST。 |
| `403 / 40300` | 在单独的浏览器上下文保留管理员已打开的编辑页，清除该上下文 Cookie 后登录专用普通用户。发布返回无权限，页面提示“当前账号没有管理员权限，已停止发布”，发布按钮禁用。1 次 POST，0 次发布状态读取。 |
| 下架 V2、发布 V3，分别丢弃写回执 | 浏览器在真实上游写入返回 `200 / 0`、`repeated=false` 后丢弃响应。每次均为 1 次写入、1 次自动 `GET /publication`。页面分别确认回到草稿、V3 正在服务。每次确认点击后观察约 3.75 秒，未见重发。 |
| 下架 V3，写回执和首次状态读取均丢失 | 上游下架成功后丢弃回执，再中断自动 GET。页面提供“重新读取发布状态”。手动点击一次后确认 `DRAFT`，累计 1 次写入、2 次读取，写入次数不变。 |

收尾查询确认 V1、V2、V3 均为 `WITHDRAWN`，快照均为 `CAPTURED`，都关联 r6 的同一轮次。每个版本各有 1 条发布成功审计，下架成功审计共 3 条。保存 r7 后，该轮次状态变为 `INVALIDATED`，保留 `ALL_AC` 结果摘要。

## 自动化复核

前端命令在 `B-byte-judge-frontend/` 执行，Maven 命令在 `byte-judge-backend/` 执行。

| 检查 | 实际结果 |
| --- | --- |
| B 端 `npm run test` | 20 个测试文件、280 个测试全部通过 |
| `npm run type-check`、`npm run build`、`npx oxlint .`、`npx eslint .` | 均通过，lint 未使用 `--fix` |
| B 端 `npx prettier --check src/components/ProblemPublication.vue src/components/ProblemValidation.vue src/features/draft/use-draft-publication.ts src/lib/publication.ts src/api/publication.ts` | 退出码 1，`Code style issues found in 4 files`。除 `use-draft-publication.ts` 外其余 4 个文件均有格式告警。已核对源码与 `be569cc` 无差异，未改写文件 |
| JDK 21 下 `./mvnw.cmd -B -ntp -pl :byte-judge-gateway,:byte-judge-user-model,:byte-judge-problem-model,:byte-judge-judge-model -am package -DskipTests` | `BUILD SUCCESS`，仅构建联调所需服务 |
| 临时 `PublicationBrowserTest` 启停夹具 | `Tests run: 1, Failures: 0, Errors: 0, Skipped: 0`。浏览器分步结果另按请求、页面和数据库核对。运行后临时 Java 源文件已移除，本轮 5 个容器已回收，10 个服务及管理端口均无监听 |

本地证据保存在本工作树的 `logs/frontend-B/browser.log`、`logs/frontend-B/vite.log`、`logs/frontend-B/check.log`、`logs/backend/judge/package.log` 和 `logs/backend/user/launch.log`。日志不入库。浏览器日志包含准备及调试时的失败尝试，步骤结束标记只表示脚本已退出。复核时以具体响应、断言及审计为准。

## 未运行项与原因

- 有头窗口人工操作、窄屏和纯键盘操作未运行。本次覆盖桌面尺寸无头 Chromium 的发布行为，未做多设备或可访问性验收。
- 原生 Linux 沙箱隔离、生产 HTTPS 和物理断网未运行。本机使用 WSL2，丢包由浏览器在指定请求处注入。
- 后端全量 `./mvnw.cmd -B clean package`、增量迁移、旧实现回退和远端 CI 未运行。本次只新增验收记录，无业务实现、迁移或接口契约变更，也未推送远端。

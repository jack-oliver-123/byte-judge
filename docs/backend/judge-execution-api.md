# 判题执行接口（发布校验临时链路）

本文冻结题目服务与判题服务之间「执行一次发布校验」的内部接口契约，以及判题服务内部的编译/运行/判定口径。
它把规格 [004](../specs/004-publish-validation.md) 里留空的执行端口 `ValidationExecutor` 接到真实沙箱上，
是 [Java 21 判题执行最小原型验证记录](java21-judge-prototype.md) 结论的生产化落地。

## 1. 定位、链路与替换点

当前链路（本片实现，**临时**）：

```text
题目服务 ValidationService
  → HttpValidationExecutor（题目服务侧适配器，dispatch + 回写）
  → POST /internal/v1/executions（判题服务 byte-judge-judge-model）
  → GoJudgeClient（编译池 / 运行池）→ criyle/go-judge
```

架构 [04 §7.1](../04.系统架构设计.md#71-不可变链路) 的目标链路是「提交服务协调 `VALIDATION` 任务 → 判题服务 →
go-judge」，即校验任务应经提交服务的任务持久化、领取、租约与重试再到达判题服务。本片**不实现提交服务**，
因此题目服务直接同步调用判题服务的执行接口：

- **替换点**：题目服务只依赖 `ValidationExecutor` 端口与本文的 HTTP 契约；接入提交服务时，把
  `HttpValidationExecutor` 换成一个「投递任务」的实现即可，判题服务侧的 `POST /internal/v1/executions`
  改为由提交服务的 worker 调用（同一条 HTTP 契约），判定口径与回写语义不变。
- **同步语义的代价**：`POST /admin/problems/{id}/validation` 在派发期间同步等待执行结果（最长见 §8），
  期间占用一个管理端请求线程，且进程重启会丢失进行中的执行（轮次停在 `RUNNING`，只能重新发起）。
  这是本片已知限制，由提交服务 + 队列取代。
- 本接口**不经过网关**：网关没有 `/internal/**` 路由，直连题目服务也无法凭浏览器会话调用（见 §3）。

## 2. 判定口径（BR-03 / BR-04）

### 2.1 BR-03 原始字节比较

只有 ASCII `0x09`–`0x0D` 与 `0x20` 是 token 分隔符；忽略首尾与连续分隔符，按顺序逐 token 比较**原始字节**。
区分大小写，不做浮点容差、数值等价或 Unicode 空白归一化（`U+00A0` 不是分隔符）。空 token 序列只与另一个
空 token 序列匹配。只有程序正常退出、未超限时才做比较。

比较在判题服务内完成：实际输出经 `copyOutCached` + `GET /file/{fid}` 取原始字节，期望输出由请求体 base64
解出，两侧都是字节数组，不经过任何字符解码。

### 2.2 BR-04 八类判定与证据优先级

先区分真实基础设施故障（SE），再按 **MLE > OLE > TLE > RE > WA** 选择。go-judge 原始 `status` 的优先级
与 BR-04 冲突（输出超限同时触及墙钟时原始状态是 `Time Limit Exceeded`），因此**不透明透传**，而是按独立证据重判：

| 判定 | 判据（任一条成立即命中，按上表顺序取第一个命中的） |
| --- | --- |
| SE | `status=Internal Error`；`File Error` 指向缺失的编译器/解释器（`execve: no such file or directory`）；沙箱报告数据不可读。**沙箱 HTTP 调用本身失败不是 SE，而是整次执行的 503**（见 §8） |
| MLE | `status=Memory Limit Exceeded`，或 `memory > memoryLimit`（go-judge 的 cgroup 上限为 `memoryLimit + ExtraMemoryLimit`，触顶即超过请求的限额） |
| OLE | `status=Output Limit Exceeded`，或 `fileError[].type = CollectSizeExceeded`（stdout 与 stderr 任一路超过各自的 1 MiB 限额） |
| TLE | `status=Time Limit Exceeded`，或 `time > cpuLimit`，或 `runTime > clockLimit` |
| RE | `status != Accepted`，或 `exitStatus != 0`，或 `procPeak >= procLimit` |
| WA | 正常退出且未超限，BR-03 不匹配 |
| AC | 正常退出、未超限、BR-03 匹配 |

编译阶段（一次编译，所有测试点共用）：

| 沙箱证据 | 结论 |
| --- | --- |
| `status=Internal Error` | 轮次级 `SE` |
| `File Error` 且 `error` 指向编译器路径 | 轮次级 `SE`（**缺失编译器不是 CE**） |
| `Accepted` 且拿到 `Main.class` | 继续运行测试点 |
| 其余（含编译阶段触发 CPU/墙钟/内存限额） | 轮次级 `CE`，附编译诊断摘要 |

### 2.3 串行执行与未执行测试点

测试点按请求中的顺序**串行**执行，首个非 AC 即终止；其后的测试点不执行、不产生判定（BR-04：不记为通过或失败）。
响应里只报告已执行测试点的判定，未执行的行在题目服务侧保持 `verdict = NULL`（B 端显示「未执行」）。

## 3. 调用与鉴权

```http
POST /internal/v1/executions
Content-Type: application/json
X-Internal-Service: problem
X-Internal-Credential: <至少 32 字符的服务间凭据>
X-Request-ID: <可选，1~64 位 [A-Za-z0-9_-]>
```

鉴权沿用用户服务 `/internal/v1/identity/verify` 的内部身份协议（`X-Internal-Service` + `X-Internal-Credential`，
凭据逐字节常量时间比较）。浏览器会话、`X-User-*` 头、管理员角色都不能满足这个检查；凭据未配置或短于 32 字符
时判题服务**启动失败**，而不是接受无凭据调用。响应统一为 `{code,data,message,requestId,serverTime}`，
并带 `Cache-Control: no-store`。

两侧配置的是**同一个共享密钥**：判题服务用 `byte-judge.execution.internal-credential` 校验，题目服务用
`byte-judge.judge.credential` 出示，两边都由 `BYTE_JUDGE_INTERNAL_JUDGE_CREDENTIAL` 提供；取值不一致时调用
直接 401，不会被当成执行失败悄悄吞掉。

## 4. 请求体

```json
{
  "roundId": "1844674407370955161",
  "problemId": "1000",
  "draftRevision": 7,
  "contentDigest": "9f2c…（64 位小写十六进制）",
  "language": "JAVA_21",
  "environmentId": "java21-temurin-21.0.11",
  "limits": { "cpuTimeMs": 2000, "wallTimeMs": 5000, "memoryMiB": 512 },
  "program": {
    "contentDigest": "5a1b…",
    "byteSize": 412,
    "sourceBase64": "Y2xhc3MgTWFpbiB7…"
  },
  "points": [
    {
      "pointNo": 1,
      "family": "SAMPLE",
      "caseOrder": 1,
      "inputCaseNo": 3,
      "expectedOutputCaseNo": 4,
      "inputBase64": "MSAyCg==",
      "expectedOutputBase64": "Mwo="
    }
  ]
}
```

| 字段 | 语义 |
| --- | --- |
| `roundId` / `problemId` | 十进制字符串（与题目 id 一致，避免 JS 精度问题）。**只用于关联与日志**，判题服务不用它做任何判定 |
| `draftRevision` / `contentDigest` | 冻结快照的修订号与内容指纹。同样**只回显与记日志**；三方比对由题目服务在自己的库上做，判题服务不信任、也不参与版本判断 |
| `language` | 必填，只允许 `JAVA_21`（首期唯一语言） |
| `environmentId` | 必填，必须与判题服务配置的**某个环境标识完全相等**；没有默认环境、没有近似替代（找不到即 400，见 §6） |
| `limits` | 必填，本题单测试点限额。`cpuTimeMs` 100~10000、`wallTimeMs` 100~30000 且不小于 `cpuTimeMs`、`memoryMiB` 64~2048；越界即 400 |
| `program.sourceBase64` | 校验程序源码（base64）。解码后必须非空、≤ 1 MiB、且是合法 UTF-8，否则 400 |
| `program.byteSize` / `contentDigest` | 可选。给了就必须与解码后的字节一致，不一致即 400（不执行无法自证的正文） |
| `points[]` | 必填，1~20 组（FR-12 上限）。顺序即执行顺序 |
| `points[].pointNo` | 从 1 连续递增，唯一 |
| `points[].family` / `caseOrder` | `SAMPLE` 或 `HIDDEN`，`caseOrder` 1~20，仅用于日志与证据 |
| `points[].inputCaseNo` / `expectedOutputCaseNo` | 题目服务冻结的测试点行号（`problemValidationCaseResult.caseNo`）。两者都必须在 1~2147483647 内、全局唯一；判定按这两个行号回报 |
| `points[].inputBase64` | 标准输入原始字节。**必须是合法 UTF-8**（go-judge 的 stdin 只能以 JSON 字符串下发），否则 400 |
| `points[].expectedOutputBase64` | 期望输出原始字节，可为空、可为任意字节 |

为什么用 base64：测试数据是按字节存储的任意内容（允许零字节、允许非 UTF-8 的期望输出），JSON 字符串
无法无损承载任意字节；base64 让「原始字节」在契约里显式可见，而不是依赖某个字符集恰好可逆。

**为什么输入必须可解码为 UTF-8**：go-judge 1.14.2 只有 `GET/DELETE /file/{fid}`，没有文件上传入口，
stdin 只能通过 `files[0].content`（JSON 字符串）下发；Go 的 JSON 解码会把非法 UTF-8 静默替换为 `U+FFFD`，
那等于篡改测试数据。宁可明确 400，也不把近似数据当作等价数据。

**配对与顺序**：题目服务按 `(family, caseOrder)` 把输入行与期望输出行配成一组，缺少任一侧的草稿不能发起校验
（规格 004 AT-10）。执行顺序为 `SAMPLE` 在前、`HIDDEN` 在后，各自按 `caseOrder` 升序。

## 5. 响应体

成功为 HTTP 200 / `code=0`：

```json
{
  "code": 0,
  "data": {
    "roundId": "1844674407370955161",
    "status": "FAILED",
    "executionFailureReason": null,
    "compile": {
      "status": "Accepted",
      "exitStatus": 0,
      "cpuMs": 4483,
      "wallMs": 3162,
      "memoryBytes": 87162880,
      "diagnostic": null
    },
    "cases": [
      {
        "caseNo": 3,
        "verdict": "AC",
        "evidenceSummary": "cpu=92ms wall=361ms mem=48.0MiB proc=13",
        "failureReason": null
      },
      {
        "caseNo": 4,
        "verdict": "WA",
        "evidenceSummary": "cpu=115ms wall=425ms mem=47.0MiB proc=13",
        "failureReason": "BR-03 token mismatch"
      }
    ]
  },
  "message": "OK",
  "requestId": "9d1f…",
  "serverTime": "2026-12-08T03:11:20.145Z"
}
```

| 字段 | 语义 |
| --- | --- |
| `status` | `PASSED`（每个已执行测试点都 AC **且** 全部请求测试点都执行过）/ `FAILED` |
| `executionFailureReason` | 轮次级失败原因；`null` 表示失败可归因到具体测试点。取值是固定标记 + 有界摘要：`CE: <编译诊断>`、`SE: <原因>`、`ENVIRONMENT_MISSING: <原因>`。不含堆栈、内部地址或源码正文 |
| `compile` | 编译阶段证据；编译未发生时整段为 `null`。`diagnostic` 最多 512 字符，只保留 javac 的 `文件:行: error: 消息` 行（最多 3 行），**丢弃被回显的源码行与 `^` 标记行**，并把沙箱内部路径替换为 `javac`/`source` |
| `cases[]` | **只包含已执行**的测试点行，按执行顺序；`caseNo` 是请求里的行号，同一组的输入行与期望输出行得到相同判定 |
| `cases[].evidenceSummary` | 有界证据摘要（≤512 字符）：CPU/墙钟毫秒、峰值内存、进程峰值等实测值 |
| `cases[].failureReason` | 有界失败原因（≤256 字符），如 `BR-03 token mismatch`、`CollectSizeExceeded (recovered over raw Time Limit Exceeded)` |

判题服务不返回、也不记录源码正文、隐藏数据内容或完整输出；证据只保留计量值与有界原因。

## 6. 错误码

| HTTP / code | 含义 |
| --- | --- |
| 400 / 40000 `INVALID_REQUEST` | 请求体无法解析、字段缺失/越界、`language != JAVA_21`、`environmentId` 未知、base64 非法、摘要/长度自证不符、`points` 为空或重复、输入不是合法 UTF-8 |
| 401 / 40100 `NOT_AUTHENTICATED` | 缺少或错误的内部服务凭据 |
| 413 / 41300 `PAYLOAD_TOO_LARGE` | 请求体超过配置上限（默认 64 MiB），或单字段解码后超过 1 MiB |
| 503 / 50300 `SYSTEM_UNAVAILABLE` | 沙箱不可达、拒绝连接或返回非 2xx；**整个执行没有任何可用结果**，不返回部分结果 |
| 500 / 50000 `INTERNAL_ERROR` | 未预期错误（不返回内部细节） |

`environmentId` 未知按 400 处理（规格 004 D4 的「环境未知 → 40000」），但**判定发生在判题服务**：环境注册表
属于拥有沙箱的一方，题目服务不复制一份可能漂移的清单，因此这个 400 在题目服务侧表现为该轮次 `FAILED`
（原因 `EXECUTION_REJECTED`），而不是 `POST /validation` 的 400。这是与规格 004 D4 的一处有意差异，见 §9。

## 7. 资源、限额与隔离

| 阶段 | 沙箱命令 | 限额 |
| --- | --- | --- |
| 编译 | `<javac> -encoding UTF-8 -d /w Main.java` | CPU 30 s、墙钟 30 s、内存 1024 MiB、进程 128、stdout/stderr 各 1 MiB（BR-05，固定不可配） |
| 运行 | `<java> -Xmx<75%×内存>m <环境附加参数> Main` | CPU/墙钟/内存取请求 `limits`，进程 128、stdout/stderr 各 1 MiB |

- **编译池与运行池分离**：BR-05 要求编译期可写配额 256 MiB / 4096 文件、单测试点运行期 64 MiB / 1024 文件，
  而单个 go-judge 实例只有一份挂载配置（`/opt/mount.yaml` 会覆盖 `-tmp-fs-param`）。因此判题服务配置
  **两个**沙箱端点：`byte-judge.sandbox.compile-base-url` 与 `run-base-url`，分别指向挂载 256 MiB/4096 与
  64 MiB/1024 tmpfs 的实例。两者都缺省指向 `base-url`，只够本机单实例验证；**生产必须配置两个独立池**，
  否则「编译与运行可写配额分离」这条 BR-05 约束没有落实。
- 沙箱以 `-no-fallback` 启动；判题服务**不重试、不降级、不把近似环境当等价环境**。沙箱报 `Internal Error`
  就是 SE，找不到 `environmentId` 就是 400，找不到编译器就是 SE，都不回退到默认环境或默认池。
- JVM 堆固定为限额的 75%（`512 MiB → -Xmx384m`），与环境配置的附加参数（默认 `-XX:+UseSerialGC`）一起显式下发；
  不显式固定时峰值 RSS 会在 18.8–49.1 MiB 之间波动，判定不可复现。
- 环境注册表（`byte-judge.execution.environments[]`）在判题服务启动时校验：`id` 非空且 ≤64、编译器与解释器
  路径为绝对路径、主类名非空；**没有环境或环境不合法即启动失败**（「环境拿不到就明确失败」）。

## 8. 超时与失败语义

| 位置 | 默认 | 说明 |
| --- | --- | --- |
| 判题服务 → 沙箱 | 连接 2 s，读 60 s | 必须大于最大的 `clockLimit`（编译 30 s，运行 ≤30 s） |
| 题目服务 → 判题服务 | 连接 2 s，读 300 s | 默认 20 组、默认 5 s 墙钟时最坏 `T_exec ≈ 140 s`（BR-05）；全 20 组都取 30 s 墙钟上限时最坏约 640 s，部署需按实际上限调大 |
| 题目服务 → 判题服务 | 不重试 | 重复派发可能重复执行；业务判定不重试（BR-05） |

失败语义：

- **判题服务侧**：沙箱不可达/非 2xx → 503，题目服务把该轮次写成 `FAILED`（原因 `EXECUTOR_UNAVAILABLE`），
  不产生任何测试点判定；沙箱有答复但报错 → 200 + 轮次级 `SE`/`CE`。
- **题目服务侧**：连接失败、读超时、响应无法解析、`caseNo` 未知、`verdict` 不在八类闭集内 → 一律视为「执行失败」，
  轮次 `FAILED`，`failureReason = EXECUTOR_UNAVAILABLE`，不写入任何测试点判定（「读取/解析失败表示未知，不是空」）。
- **题目服务侧**：判题服务返回 4xx（契约被拒绝，如环境未知） → 轮次 `FAILED`，原因 `EXECUTION_REJECTED`。
- 回写仍走规格 004 的三方比对（当前 `revision` == 轮次 `draftRevision`、重算 `contentDigest` == 轮次指纹、
  `language`/`environmentId` 匹配）；任一不等即写 `INVALIDATED`，**执行器的结论不能覆盖题目服务的判定**。

## 9. 与规格 004 的差异、未验证项

1. **未执行测试点的回写**：规格 004 的 `PUT .../result` 契约原先要求「每个冻结测试点都必须有判定」。BR-04 要求
   首个非 AC 之后的测试点不记为通过或失败，数据库 `verdict` 列本来就允许 `NULL`，B 端也已把 `NULL` 显示为「未执行」。
   本片据此把回写规则改为：**提交的判定必须是冻结测试点号的子集、无重复、无未知号、无 `null` 判定**；
   只报告已执行的点，其余保持 `NULL`。轮次一条判定都没有时，必须同时给出轮次级失败原因（编译失败等）。
2. **环境未知的时机**：见 §6，判定从 `POST /validation` 的 400 改为该轮次的 `FAILED`（`EXECUTION_REJECTED`），
   因为环境注册表只有判题服务拥有。
3. **未验证项**（本片不宣称可用，见 §10 的验证记录）：
   - cgroup v2 长稳、`io` 控制器、内存峰值父子进程合并、进程上限最终归类、`--privileged` 最小权限集、
     只读 rootfs、完整网络隔离、孤儿清理与双 worker 故障转移——与原型记录 §7 同一张清单，仍未验证；
   - 编译池/运行池「两实例双挂载」只在配置与代码层落实，本机用单实例（两个端点指向同一容器）验证，写满
     256 MiB/4096 与 64 MiB/1024 的真实超限行为未验证；
   - 本机为 Windows 11 + Docker Desktop/WSL2，不是原生 Linux 生产内核。

## 10. 启用方式与验证记录

### 10.1 配置

题目服务（`byte-judge-problem-model`）：

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `byte-judge.validation.executor` | `unavailable` | `remote` 启用本链路；`unavailable` 让 dispatch 明确失败；`result-endpoint-enabled=true` 时仍优先装配测试用 `ManualValidationExecutor` |
| `byte-judge.judge.service-id` | `byte-judge-judge-model` | 注册中心里的判题服务名 |
| `byte-judge.judge.caller` | `problem` | `X-Internal-Service` 取值 |
| `byte-judge.judge.credential` | 空 | 与判题服务共享的凭据；`remote` 下缺失或短于 32 字符即启动失败 |
| `byte-judge.judge.connect-timeout` / `read-timeout` | `2s` / `300s` | 读超时必须覆盖整次执行 |

判题服务（`byte-judge-judge-model`）：

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `byte-judge.execution.internal-service-name` / `internal-credential` | `problem` / 无默认 | 无凭据或占位符未解析即启动失败 |
| `byte-judge.execution.environments[]` | 无默认 | `id`、`javac-path`、`java-path`、`source-file-name`、`main-class`、`extra-jvm-flags`、`heap-percent-of-limit`；为空即启动失败 |
| `byte-judge.sandbox.compile-base-url` / `run-base-url` | 取 `base-url` | 编译池与运行池；生产必须指向两个不同实例 |
| `byte-judge.sandbox.read-timeout` | `60s` | 必须大于最大 `clockLimit`（30 s） |
| `byte-judge.execution.max-request-bytes` | `64 MiB` | 超过即 413 |

### 10.2 本片实际跑过的验证

- 单元测试（JDK `HttpServer` 桩，照 PR #30 写法）：`byte-judge-judge-model` 77 项（72 通过 + 5 项需真实沙箱的集成测试默认跳过）、
  `byte-judge-problem-model` 148 项，全部 0 failure / 0 error；覆盖 BR-03 比较、BR-04 重判（含 OLE 压过 TLE 的恢复）、
  请求严格校验、编译/运行编排、HTTP 鉴权与错误码，以及题目侧适配器的正常回执、judge 不可达、结果超时、4xx 拒绝、越界判定。
- 真实沙箱：`criyle/go-judge:v1.14.2`（摘要 `sha256:f364e329…`，`-no-fallback`）+ Temurin 21.0.11 Linux JDK，
  `SandboxIntegrationTest` 5/5 通过：两点 AC、WA 首错终止、CE 带诊断、OLE、缺失编译器判 SE。
- 真实 HTTP 链路（判题服务以真实 Spring Boot 进程运行 + 真实沙箱）：401（无/错凭据）、400（未知环境）、
  200（两点 AC、`PASSED`、`requestId` 回显、`Cache-Control: no-store`）、200（语法错误 → 轮次 `CE` 且诊断不含源码正文）。
- 未跑：题目服务与判题服务之间的**真实网关/注册中心链路**（题目服务需要 MySQL、Redis、Nacos 配置，本工作区按隔离要求未起共享设施），
  题目侧适配器只在 `HttpServer` 桩上验证；也没有在原生 Linux 上验证（见 §9 第 3 条）。

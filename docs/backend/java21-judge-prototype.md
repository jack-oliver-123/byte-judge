# Java 21 判题执行最小原型验证记录

> **当前结论与状态**：本记录为 Java 21 判题执行第一步技术验证原型的实测结果。`go-judge` 仍处于“用户接受的优先验证候选，尚未通过完整原型验收，也未最终冻结”阶段（见 [技术选型调研](../03.技术选型调研.md) 第 8 节）。本原型独立于题目服务、提交链路、消息队列、数据库与共享 Compose，仅使用固定样例验证真实编译、运行、BR-03 输出比较、BR-04 判定优先级与基础隔离限额；原型目录 [byte-judge-backend/prototype/java21-judge/](../../byte-judge-backend/prototype/java21-judge/README.md) 属于一次性验证代码，不得直接用于生产。

## 1. 验证范围与依据

- 需求依据：[需求规格说明书](../02.需求规格说明书.md) `BR-02`（Java 21 单语言与 `Main.java` 无 package 约定）、`BR-03`（原始字节 Token 比较规则）、`BR-04`（八类判定与 `MLE > OLE > TLE > RE > WA` 证据优先级、串行首错终止）、`BR-05`（编译/运行限额与可写面约束）。
- 选型与架构依据：[技术选型调研](../03.技术选型调研.md) 第 8 节（8.1 必验项与 8.2 最小证据集）、[系统架构设计](../04.系统架构设计.md) 第 10 节（10.1–10.3 隔离、计量与不静默降级要求）。
- 日志落盘位置：按仓库日志约定写入 `logs/backend/judge/java21-prototype-latest.log`。

## 2. 环境、JDK、候选版本与制品标识

| 项目 | 实测值 / 制品标识 | 说明 |
| --- | --- | --- |
| 宿主机 OS | Windows 11 Pro for Workstations `10.0.26300` | 本地开发机；通过 Docker Desktop Linux 容器后端运行沙箱 |
| 容器引擎 | Docker `29.6.1` (`build 8900f1d`) | WSL2 Linux 内核后端，不能替代原生 Linux 生产验收 |
| 原型运行器运行时 | Node.js `v24.16.0` | 零外部依赖，使用内置 `fetch` 与 `node:child_process` |
| 宿主机 Windows JDK | Oracle JDK `21.0.11+9-LTS-211`（`C:\Develop\JDK\jdk21`） | 仅用于宿主机本地开发，不挂载进 Linux 沙箱 |
| **沙箱内 Linux JDK 21** | **Eclipse Adoptium Temurin `21.0.11+10-LTS`** | `IMPLEMENTOR_VERSION="Temurin-21.0.11+10"`，`JAVA_VERSION_DATE="2026-04-21"`，`LIBC="gnu"`，`OS_ARCH="x86_64"`，构建于 `Linux 6.8.0-1051-azure` |
| **Linux JDK 归档与摘要** | `OpenJDK21U-jdk_x64_linux_hotspot_21.0.11_10.tar.gz`<br>SHA-256: `4b2220e232a97997b436ca6ab15cbf70171ecff52958a46159dfa5a8c44ca4de` | 实测解压于 `byte-judge-backend/.local/java21-prototype/jdk21/` 并只读挂载至容器 `/usr/lib/jvm:ro` |
| **沙箱候选镜像与摘要** | `criyle/go-judge:v1.14.2`（Debian 13 trixie，`linux/amd64`）<br>Digest: `criyle/go-judge@sha256:f364e32903a4ed8fb8cfb7cc365a8513ac5e7edafa864c34eff94e0ff9e26874` | PID 1：`/opt/go-judge -http-addr=:5050 -no-fallback`；编译自 `go1.27.4` |
| 底层沙箱库依赖 | `github.com/criyle/go-sandbox v0.14.7` | 来源于 `go-judge v1.14.2` 的 `go.mod` |
| 沙箱 `/version` 能力声明 | `addressSpaceLimit`, `copyOutOptional`, `copyOutTruncate`, `exitOrder`, `fixSymlinkEscape`, `pipeProxy`, `pipeProxyZeroCopy`, `procPeak`, `stream`, `symlink` 均为 `true` | 启动后通过 `GET /version` 实时校验 |
| 沙箱关键运行参数 | `-no-fallback`、`Parallelism=20`、`ShmSize=256MiB`、`ExtraMemoryLimit=16KiB`、`OutputLimit=256MiB`、`OpenFileLimit=256` | 自定义挂载文件 `byte-judge-backend/prototype/java21-judge/mount-combined.yaml` |

> **制品漂移提示**：验证期间观察到 Adoptium 21 上游已发布更高补丁（如 `21.0.13.1+2`，SHA-256 `bb8a93f9ae6e7a693b2b721e85dbeff26ae1a77447985a8d7afcdd9c7cf6222e`），且仓库现有 Maven 构建镜像使用 Temurin `21.0.9+10`。后续生产接入必须锁定具体发行版、完整版本号与制品摘要，并写入不可变环境标识与用户侧语言说明（`BR-02` / 架构 10.1）。

## 3. 复现命令与挂载配置

### 3.1 前置准备与一键运行

```bash
# 1. 拉取固定摘要的候选镜像
docker pull criyle/go-judge@sha256:f364e32903a4ed8fb8cfb7cc365a8513ac5e7edafa864c34eff94e0ff9e26874

# 2. 将 Temurin 21.0.11+10 Linux x64 JDK 解压至 byte-judge-backend/.local/java21-prototype/jdk21/
#    （或通过环境变量 JDK_DIR 指向已解压的 Linux JDK 目录）

# 3. 首次使用全新容器执行全部 12 个端到端样例 + 7 项 BR-03 自检
node byte-judge-backend/prototype/java21-judge/run-prototype.mjs --fresh

# 4. 在不重建容器的前提下复跑（验证池化容器复用稳定性），跑完后自动停止并移除容器
node byte-judge-backend/prototype/java21-judge/run-prototype.mjs --stop
```

### 3.2 原型启动的沙箱容器命令形态

`run-prototype.mjs` 通过宿主机 Docker CLI 启动独立临时容器（不触碰共享 Compose）：

```bash
docker run -d \
  --name bj-java21-proto \
  --privileged \
  --shm-size=256m \
  -p 127.0.0.1:15059:5050 \
  -v "<JDK_DIR>:/usr/lib/jvm:ro" \
  -v "<REPO>/byte-judge-backend/prototype/java21-judge/mount-combined.yaml:/opt/mount.yaml:ro" \
  --entrypoint /opt/go-judge \
  criyle/go-judge@sha256:f364e32903a4ed8fb8cfb7cc365a8513ac5e7edafa864c34eff94e0ff9e26874 \
  -http-addr=:5050 -no-fallback
```

### 3.3 挂载与参数约定

- `mount-combined.yaml` 只读绑定 `/bin`、`/lib`、`/lib64`、`/usr`（含 `/usr/lib/jvm:ro`）等系统与语言目录；用户程序以 `uid: 1536` / `gid: 1536` 运行，屏蔽 `/sys/firmware`、`/proc/kcore`、`/usr/lib/wsl/*` 等敏感路径。
- 全部可写面合并为单一 tmpfs 挂载 `/w`（`size=64m,nr_inodes=1024`），并设置符号链接 `/tmp -> /w`，使工作目录与 `/tmp` 共享同一份 64 MiB / 1024 inode 上限（`BR-05` 运行期单点口径）。
- 编译参数：`/usr/lib/jvm/bin/javac -encoding UTF-8 -d /w Main.java`，限额 CPU 30s / 墙钟 30s / 内存 1024 MiB / 进程数 128 / stdout & stderr 各 1 MiB。
- 默认运行参数：`/usr/lib/jvm/bin/java -Xmx384m -XX:+UseSerialGC Main`，限额 CPU 2s / 墙钟 5s / 内存 512 MiB / 进程数 128 / stdout & stderr 各 1 MiB（`mle-heap` 样例显式放宽 `-Xmx2g` 以直接触发 cgroup 512 MiB 峰值 OOM）。

## 4. 实测结果

### 4.1 BR-03 原始字节 Token 比较器自检（7/7 通过）

所有检查仅将 ASCII `0x09`–`0x0D` 与 `0x20` 视作分隔符，按原始字节逐 Token 比较：

- 空白归一化（`1  2\n` vs `1\t2`）：匹配（`true`）
- `CR/LF/VT/FF` 分隔符（`a\r\nb\x0bc\x0cd` vs `a b c d`）：匹配（`true`）
- 数值格式严格区分（`1.0\n` vs `1\n`）：不匹配（`false`）
- 大小写敏感（`A\n` vs `a\n`）：不匹配（`false`）
- Unicode 不换行空格 `U+00A0` 不作分隔符：不匹配（`false`）
- 空输出与纯空白输出：匹配（`true`）
- 空输出与非空输出（`0`）：不匹配（`false`）

### 4.2 端到端固定 Java 21 样例实测（12/12 通过）

2026-12-03 连续两轮实测（全新容器首跑 `04:28:01Z` 与池化容器复用复跑 `04:29:28Z`）均获得 `12/12 PASS`、`cgroup retries=0`。下表记录最新落盘日志（`logs/backend/judge/java21-prototype-latest.log`）的实测指标：

| 样例 ID | 预期 | 实测判定 | 沙箱原始状态 | Exit | CPU | 墙钟 | 峰值内存 | 进程峰值 | 关键实测说明 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `ac` | AC | **AC** | `Accepted` | `0` | 92 ms | 361 ms | 48.0 MiB | 13 | 双测试点全部通过；第 2 点验证 `long` 大数与空白归一化 |
| `wa-serial-stop` | WA | **WA** | `Accepted` | `0` | 115 ms | 425 ms | 47.0 MiB | 13 | 第 1 点 BR-03 不匹配后立即终止，第 2 点标记 `NOT_RUN` |
| `ce` | CE | **CE** | `Nonzero Exit Status` | `1` | 4483 ms | 3162 ms | 83.1 MiB | 29 | 捕获 `javac` 诊断：`Main.java:4: error: ';' expected` |
| `tle-cpu` | TLE | **TLE** | `Time Limit Exceeded` | `9` | 2106 ms | 2832 ms | 47.7 MiB | 13 | 死循环触发 2s CPU 上限（`SIGKILL`） |
| `tle-wall` | TLE | **TLE** | `Time Limit Exceeded` | `9` | 225 ms | 5016 ms | 47.0 MiB | 13 | `Thread.sleep(10000)` 触发 5s 墙钟上限（CPU 仅 225 ms） |
| `mle-heap` | MLE | **MLE** | `Memory Limit Exceeded` | `9` | 925 ms | 1086 ms | 512.0 MiB | 13 | cgroup 峰值精确触顶 `536887296` 字节（`512 MiB + 16 KiB`） |
| `re-exception` | RE | **RE** | `Nonzero Exit Status` | `1` | 118 ms | 460 ms | 47.3 MiB | 13 | 未捕获 `RuntimeException` 归类为 RE |
| `ole-exact-1mib` | AC | **AC** | `Accepted` | `0` | 118 ms | 413 ms | 50.2 MiB | 13 | 恰好输出 1,048,576 字节（1 MiB）边界合法并匹配期望输出 |
| `ole-over-1mib` | OLE | **OLE** | `Output Limit Exceeded` | `0` | 133 ms | 520 ms | 50.8 MiB | 13 | 输出 1 MiB + 1 字节触发 `CollectSizeExceeded` |
| `ole-under-tle` | OLE | **OLE** | `Time Limit Exceeded` | `9` | 116 ms | 5018 ms | 49.1 MiB | 13 | 超输出同时触及 5s 墙钟；凭 `fileError` 按 BR-04 恢复为 OLE |
| `tmp-write-combined` | AC | **AC** | `Accepted` | `0` | 183 ms | 539 ms | 51.4 MiB | 14 | 池化容器复用后经 `/tmp -> /w` 写入并读回临时文件成功 |
| `se-missing-compiler` | SE | **SE** | `Internal Error` | `0` | 1 ms | 0 ms | 0.3 MiB | 1 | `execve: no such file or directory` 正确归类为 SE 而非 CE |

### 4.3 独立专项探针实测结论（`.local/java21-prototype/`）

除上述 12 个主套件样例外，前期在 `.local/java21-prototype/` 对单项行为进行了专项探针验证：

- **后代进程 CPU 累计**：拉起 3 个子进程并行忙等，实测触发 CPU TLE；对照 `go-judge` 源码（`envprocess_linux.go`），CPU 来自 cgroup `cpu.stat`（进程组含后代累计），内存来自 `memory.peak`，进程数来自 `pids.peak`。
- **线程数上限行为**：创建 200 个线程时 `procPeak` 被硬封顶在 `128`，但沙箱原始状态表现为墙钟 `Time Limit Exceeded`（因线程创建受阻后阻塞或超时），并非独立状态码；判题适配层需显式读取 `procPeak >= procLimit` 作为补充证据。
- **堆外直接内存循环**：未触及 cgroup 512 MiB 硬上限前，JVM 先以 `exit=1` 抛出 `OutOfMemoryError` 退出（峰值约 507 MiB），沙箱返回 `Nonzero Exit Status`（表现为 RE）。说明 Java 内存计量虽以 cgroup 峰值为准，仍必须固定 `-Xmx` 与堆外参数配比。
- **网络隔离（外网探测）**：用户代码发起外部 Socket 连接时在容器内直接抛出 `java.net.SocketException: Network is unreachable`。
- **编译阶段超时**：将 `javac` 的 `cpuLimit` 压低至 1 ms 时沙箱返回 `Time Limit Exceeded`，判题层按 `BR-04` 归类为 `CE`（区别于缺失编译器的 `SE`）。

## 5. 关键发现与沙箱适配要点

1. **`initCmd` 仅执行一次，池化复位会清空 tmpfs（实测踩坑与源码核实）**
   - 初版原型在 `mount-combined.yaml` 中使用 `symLink: /tmp -> /w/tmp` 搭配 `initCmd: /bin/mkdir -p -m 0777 /w/tmp`。首轮完整套件实测中，`tmp-write` 样例在复用池容器上失败并抛出 `java.nio.file.NoSuchFileException: /tmp/bj-...tmp`。
   - 核对 `github.com/criyle/go-sandbox@v0.14.7` 源码（`container/container_init_linux.go`、`container/container_cmd_linux.go`、`container/utils.go`）及 `go-judge` `env/pool/interface.go` 后确认：`InitCommand` 仅在容器首次 `Build` 时执行一次；每次 `/run` 结束归还容器池（`pool.Put`）会调用 `handleReset`，遍历所有 tmpfs 挂载点并递归删除其全部子项（`removeContents`）。因此 `initCmd` 在 `/w` 下创建的 `/w/tmp` 在第一次运行结束后即被删除，后续所有复用请求均面对悬空符号链接。
   - **适配结论**：原型改为 `/tmp -> /w` 并移除 `initCmd` 后，全新容器与复用容器均 12/12 通过。生产若需隔离 `/tmp` 与工作目录文件命名空间，不得依赖 `initCmd`，需改为单次执行入口显式建目录或调整挂载设计。
2. **`-tmp-fs-param` 会被 `/opt/mount.yaml` 覆盖，且单实例只有一份挂载配置**
   - 实测容器内存在 `/opt/mount.yaml` 时，命令行 `-tmp-fs-param` 不再生效，tmpfs 大小与 inode 配额完全以 `mount.yaml` 为准。
   - `BR-05` 要求编译期可写配额为 `256 MiB / 4096 文件`，单测试点运行期为 `64 MiB / 1024 文件`。若继续采用 `go-judge`，生产部署需拆分编译沙箱池与运行沙箱池（分别挂载不同 `mount.yaml`），或改造容器挂载策略。
3. **沙箱原始状态优先级与 `BR-04` 不一致，必须按独立证据二次定判**
   - `go-judge` 在发生墙钟/CPU 超时时，原始 `status` 会覆盖 `Output Limit Exceeded`（返回 `Time Limit Exceeded`），但 `fileError` 中的 `CollectSizeExceeded` 仍会保留；因此判题适配层不得直接透传 `status`，而必须基于 `memory`、`fileError`、`time`、`runTime`、`procPeak`、`exitStatus` 按 `BR-04` 严格顺序 `MLE > OLE > TLE > RE > WA` 二次分类（`ole-under-tle` 已实测验证）。
   - 同时需注意 `ExtraMemoryLimit = 16 KiB` 机制：实测 512 MiB 内存超限时 `memory` 报告为 `536887296` 字节（恰好超出 `536870912` 字节 16 KiB），判断 `memory > memoryLimit` 时可准确捕获。
4. **Java 内存参数必须显式固定**
   - 实测同一样例（两数相加）在不同 `-Xmx` 设置下峰值 RSS 在 `18.8 MiB` 至 `49.1 MiB` 之间波动；若不显式指定 `-Xmx` 与 GC 策略，JVM 默认堆比例会随宿主机可用内存变化，破坏判题结果可复现性。

## 6. 当前 Windows 环境阻塞与限制（含可复现证据）

1. **Windows 宿主机不具备原生 Linux 隔离内核**：当前只能经由 Docker Desktop / WSL2 Linux 虚拟机运行容器，不能直接代表生产 Linux 节点内核行为（且 WSL2 环境下存在 `sendmsg` 等兼容性差异，无法用于最终隔离与性能冻结）。
2. **WSL2 cgroup v2 下偶发容器池异常与空目录残留（可复现风险）**
   - 多轮探针期间，在 `go-judge v1.14.2`（`-no-fallback`）上间歇观测到如下原始错误：
     - `Internal Error`: `cgroup: failed to set memory swap limit ... memory.swap.max: no such file or directory`
     - `Internal Error`: `cgroup.builder: random mkdir /sys/fs/cgroup/gojudge/containers/<id>: no such file or directory`
   - 同期检查容器内 `/sys/fs/cgroup/gojudge/containers/` 观测到 69 个未自动清理的空 cgroup 子目录。
   - **缓解与边界**：执行 `docker restart` 可恢复；原型客户端对匹配 `/cgroup/i` 的 `Internal Error` 做了最多 4 次退避重试（本轮 12/12 全新与复用双跑均为 `0` 次重试）。按架构 10.3 要求，生产环境必须保持 `-no-fallback`、不得静默降级，且需在原生 Linux 节点上复测是否仍存在 `memory.swap.max` 与空 cgroup 目录泄漏问题。
3. **`io` cgroup 控制器不可用**：当前 Docker Desktop / WSL2 容器环境未暴露完整 `io` 控制器，磁盘 IO 限制无法在本机验证。
4. **特权容器边界尚未收敛**：本原型启动沙箱管理器容器使用了 `--privileged`（用户代码本身运行在 `uid/gid 1536` 非特权子命名空间中）。按 [系统架构设计](../04.系统架构设计.md) 第 10.3 节，必须区分沙箱管理器权限与业务服务/用户代码权限，严禁业务服务特权化，且沙箱管理器仍需在原生 Linux 上验证最小受控能力集（非全量 `--privileged`）。

## 7. 尚待验证的资源计量、隔离与生产门槛清单

对照 [技术选型调研](../03.技术选型调研.md) 8.1–8.2 与 [系统架构设计](../04.系统架构设计.md) 10.3，以下事项仍为未决项，须在原生 Linux 目标环境完成验证后方可评估是否冻结候选方案：

| 类别 | 待验证项 | 当前状态 | 缺失内容与目标验收标准 |
| --- | --- | --- | --- |
| 资源配额 | 编译期与运行期双套可写配额分离及写满超限 | 部分验证 | 已验证 `/tmp -> /w` 共享 64 MiB/1024 inode 挂载可写；尚需验证编译 256 MiB/4096 文件与运行 64 MiB/1024 文件分离池，以及真实写满字节/inode 触发“编译→CE、运行→RE 附原因” |
| 资源计量 | 父子多进程联合内存峰值与短时内存尖峰 | 未验证 | 需验证父进程+子进程合计超限被 cgroup `memory.peak` 准确判 MLE，以及短时尖峰分配不漏检 |
| 资源计量 | 进程/线程暴涨（`procLimit=128`）最终归类口径 | 部分验证 | 已观测到 `pids.peak` 封顶 128 且原始状态为墙钟 TLE；需明确“达到进程上限”在判题服务中映射为 RE 还是 TLE（当前 BR-04 需对齐确认） |
| 隔离安全 | 完整网络与控制面隔离 | 部分验证 | 已验证外网不可达；尚需在原生 Linux 验证阻断宿主机内网、业务服务端口、云元数据地址与容器控制套接字，以及只读根文件系统写拒绝 |
| 隔离安全 | 跨任务与跨测试点文件/IPC 残留校验 | 部分验证 | 已验证容器池复位清空 `/w`；尚需系统性验证共享内存、临时文件、遗留后台进程在跨任务/跨测试点间零可见 |
| 隔离安全 | 沙箱管理器非 `--privileged` 最小权限集 | 未验证 | 在原生 Linux 验证去除全量 `--privileged` 后改用受控 capabilities + cgroup 委托的可行性，并独立评估沙箱管理器与业务服务隔离边界 |
| 稳定性 | 原生 Linux cgroup v2 长稳压测与目录回收 | 受 Windows 阻塞 | 在目标 Linux 发行版与内核下连续压测，确认无 `memory.swap.max` / `containers/<id>` ENOENT 报错与空 cgroup 目录堆积，验证自检失败拒绝接单（不静默降级） |
| 运维恢复 | 残留进程清理（10s 常规 / 60s 失控） | 未验证 | 构造僵死/脱离进程组子进程，验证 10 秒常规清理与 60 秒失控清理及主机告警 |
| 高可用 | 双判题工作节点故障转移（60s / 120s） | 未验证 | 纳入后续判题服务原型：验证单节点宕机后 60 秒租约回收、120 秒内由另一节点幂等完成重判 |
| 制品治理 | 不可变环境标识与固定根文件系统 | 部分记录 | 已锁定本轮 JDK 与镜像摘要；生产需构建并固定完整 rootfs 镜像摘要，将 JDK 补丁、沙箱版本、JVM 参数与 BR-03 规则版本固化进不可变环境标识 |

# Java 21 判题执行最小原型（Throwaway Verification Prototype）

> **非生产代码声明**：本目录为一次性技术验证原型，仅用于验证 Java 21 真实编译、运行、BR-03 输出比较、BR-04 判定优先级及基础隔离限额；不接入用户提交、不启动业务服务、不修改共享 Compose，也不代表最终沙箱选型已冻结。详细实测记录与尚待验证项见 [docs/backend/java21-judge-prototype.md](../../../docs/backend/java21-judge-prototype.md)。

## 前置条件

1. 本机运行 Docker（Windows 下使用 Docker Desktop Linux 容器后端）且已拉取固定摘要的候选镜像：
   ```bash
   docker pull criyle/go-judge@sha256:f364e32903a4ed8fb8cfb7cc365a8513ac5e7edafa864c34eff94e0ff9e26874
   ```
2. 已准备 Linux x64 Temurin 21 JDK（实测版本 `21.0.11+10-LTS`，归档 `OpenJDK21U-jdk_x64_linux_hotspot_21.0.11_10.tar.gz`，SHA-256 `4b2220e232a97997b436ca6ab15cbf70171ecff52958a46159dfa5a8c44ca4de`），默认解压在 `byte-judge-backend/.local/java21-prototype/jdk21/`（也可通过环境变量 `JDK_DIR` 指定）。
3. Node.js 18+（内置 `fetch`，零外部依赖；实测为 `v24.16.0`）。

## 运行方式

在仓库根目录或本目录执行：

```bash
node byte-judge-backend/prototype/java21-judge/run-prototype.mjs --fresh
```

常用参数：
- `--fresh`：每次启动前重建全新沙箱容器 `bj-java21-proto`（监听 `127.0.0.1:15059`）。
- `--stop`：全部样例跑完后自动停止并移除原型容器。
- `JDK_DIR=/path/to/linux-jdk21`：覆盖默认 Linux JDK 路径。
- `SANDBOX_PORT=15059`：覆盖宿主机映射端口。

运行日志按项目日志约定自动落盘到仓库根 `logs/backend/judge/java21-prototype-latest.log`。

## 固定样例清单

| 样例 | 目录 | 验证内容 | 预期判定 |
| --- | --- | --- | --- |
| `ac` | `samples/ac/Main.java` | 双测试点真实编译运行、stdin 传入、BR-03 空白归一化 | AC |
| `wa-serial-stop` | `samples/wa/Main.java` | 输出不匹配与首错终止（第 2 点 `NOT_RUN`） | WA |
| `ce` | `samples/ce/Main.java` | 语法错误编译失败与诊断提取 | CE |
| `tle-cpu` | `samples/tle-cpu/Main.java` | 死循环触发 2 秒 CPU 上限 | TLE |
| `tle-wall` | `samples/tle-wall/Main.java` | `Thread.sleep(10000)` 触发 5 秒墙钟上限 | TLE |
| `mle-heap` | `samples/mle-heap/Main.java` | 堆持续分配触发 512 MiB cgroup 峰值上限 | MLE |
| `re-exception` | `samples/re-exception/Main.java` | 未捕获运行时异常 | RE |
| `ole-exact-1mib` | `samples/ole-exact/Main.java` | 恰好输出 1 MiB 边界合法 | AC |
| `ole-over-1mib` | `samples/ole-over/Main.java` | 输出 1 MiB + 1 字节触发输出超限 | OLE |
| `ole-under-tle` | `samples/ole-under-tle/Main.java` | 慢速超输出触发墙钟 TLE，但凭 `fileError` 按 BR-04 恢复为 OLE | OLE |
| `tmp-write-combined` | `samples/tmp-write/Main.java` | 合并可写面配置（`/tmp -> /w`）在池化容器复用后 `/tmp` 仍可写且共享 64 MiB / 1024 inode 上限 | AC |
| `se-missing-compiler` | `samples/ac/Main.java` | 缺失编译器时归类为 SE 而非 CE | SE |

## 清理

```bash
docker rm -f bj-java21-proto
```

# B 端用户管理验收记录

| 日期 | 2026-12-09 |
| --- | --- |
| 对应规格 | [005 B 端普通用户管理](../specs/005-admin-user-management.md) |
| 看板卡 | c_mrpa0l / c_eezo5h / c_48twjr / c_dbgmhx / c_7x0tvx |

## 实际运行

| 检查 | 命令 | 结果 |
| --- | --- | --- |
| 后端用户管理定向测试（JDK 21） | `./mvnw.cmd -B -pl byte-judge-models/byte-judge-user-model -am -Dtest=PhoneRulesTest,UserProfileRulesTest,UserSearchCriteriaTest,AdminUserServiceTest,AdminUserJsonTest,AdminUserManagementMigrationTest,AdminUserManagementRepositoryTest -Dsurefire.failIfNoSpecifiedTests=false test` | Tests run: 29, Failures: 0, Errors: 0；BUILD SUCCESS，用时 2:34 |
| Spring 上下文启动 | 既有 `AdminInitializationTest` 定向用例 | 1/1 通过，新增 bean 可装配 |
| 反证检查 | 临时把幂等早退改为不可达后跑 `AdminUserServiceTest` | 2 个用例失败（`alreadySatisfied…`、`realDisable…`）；恢复后全绿 |
| B 端完整测试 | `npm test` | 12 文件 / 143 用例全通过 |
| B 端类型检查 | `npm run type-check` | 通过 |
| B 端构建 | `npm run build` | 通过，生成 `UsersView` 独立 chunk |
| 代码规范 | `npx oxlint`（仅改动文件）、prettier --check | 0 error / 0 warning，格式一致 |

后端 MySQL 依赖测试使用 Testcontainers MySQL 8.4，覆盖 V1～V3 旧库升级到 V4/V5、多条件 AND、分页与并列排序、管理员目标 404、并发重复禁用只写一次审计和一次认证版本推进、受控揭示写审计、列表不含完整手机号。

一次早期 `npm test` 出现既有 `draft-state.test.ts` 穷举用例 5 秒超时；在机器负载恢复后重跑 143/143 通过，未改测试超时配置。

## 未验证

- 完整网关 → 用户服务 → 浏览器的真实链路未跑。机器上已有六个旧 jar 服务进程在运行，按约定未停止或替换；禁用的「下一请求即拒」和恢复后旧会话需重登目前由单测与身份重核验实现保证，未做真实 HTTP 复验。
- 浏览器人工走查（Sheet 二次揭示、AlertDialog 文案、响应式布局）未做。
- `mvn package` 的 `spring-boot:repackage` 因运行中的进程占用 jar 未完成；`compile` 与全部定向测试不受影响。
- 未在 Linux/macOS 运行。

## 结论

规格 005 的后端数据模型、四个接口、审计与状态幂等已实现并有测试覆盖；B 端页面已实现并通过测试与构建。可作为后续真实网关联调的基线；上述未验证项不写成通过。

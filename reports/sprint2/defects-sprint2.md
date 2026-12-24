# Sprint 2（4.4.3）全属性缺陷单台账

> 模板依据：`templates/交付与度量模板集.md` 第 3 节（全属性缺陷单模板）。
> 统计周期：Sprint 2（`4.4.2` → `4.4.3`，2026-12-23 ~ 2026-12-24）。
> 统计口径：所有缺陷均来自真实执行命令、退出码与归档日志；严禁遗漏、涂改或伪造复测结论。无人工签表栏位。

## 缺陷总览

| Bug ID | 标题 | 模块 | Severity | Priority | Detection Stage | Status | Resolution | 关联 PBI / TC | 修复提交 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `BUG-SIM-0009` | N-1 预想故障 `NON_CONVERGED` 时 `iterationCount` 未置为 `null` | `simulation-service` | Major | P1 | 回归（轨道 C Round 1） | `VERIFIED` | `FIXED` | PBI-09 / TC-REGB-046..055 | `51b07d7`（Merge `4971308`） |
| `BUG-SIM-0010` | `handleTaskResult` 先置 `SUCCEEDED` 后写告警导致终态查询与告警可见性竞态 | `core` | Critical | P0 | EC1（Round 1 `E-9`） | `VERIFIED` | `FIXED` | PBI-11 / TC-EC1-043, TC-REGA-057 | `51b07d7`（Merge `4971308`） |
| `BUG-SIM-0011` | `sconnect-edge-1` 因独立库 `sconnect_edge` 未初始化表结构启动退出（承接 Sprint 1 挂账 #2） | `edgeruntime` / `deploy` | Major | P1 | EC1 / 回归（Round 1 `E-1` / `B-S2-5`） | `VERIFIED` | `FIXED` | Sprint 1 挂账 #2 / TC-REGA-052..055 | 官方 DDL 初始化（95 表含 `public.queue`） |
| `BUG-SIM-0012` | `core` `PayloadSizeFilter` 默认 16 MB 上限拦截 `/api/simulation/models` 17–20 MB 上传及 20 MB+1 / 25 MB 边界返回 `413` | `core` / `deploy` | Major | P1 | 集成（轨道 A Round 2 `A-S2-3`） | `VERIFIED` | `FIXED` | PBI-07 / TC-SIMINT-255..265 | `8f800c8`、`7c8b32f`（Merge `d9de352`、`36ddfa7`） |
| `BUG-SIM-0013` | N-1 `contingencies` 缺失/为空/重复 `contingencyId` 返回 `400 SIM-400-001` 而非 `400 SIM-400-005` | `core` | Minor | P2 | 集成（轨道 A Round 2 `A-S2-5`） | `NEW` | `LATER` | PBI-09 / TC-SIMINT-312..325 | 挂账至 Sprint 3（`4.4.4`）首个缺陷切片 |

> **汇总统计**：本 Sprint 共登记产品与部署缺陷 **5 条**；已修复并实测复验关闭（`VERIFIED / FIXED`）**4 条**（含 1 条 `Critical/P0` 与 3 条 `Major/P1`）；遗留 **1 条** `Minor/P2`（`BUG-SIM-0013`）。**遗留 Blocker = 0、遗留 Critical = 0**，满足 EC2 缺陷清零门禁。
> 另注：测试脚本与过程门禁缺陷（非产品代码）共发现并修复 3 处——Stage 2 审计缺陷 `SM-S2-STAGE2-001`（轨道 B 矩阵漏链 `TC-EC1-024`，修复提交 `2e00f50`）、轨道 A `upload_file()` 漏传 URL（修复提交 `7a1bdcf`）、以及轨道 A `GridModelResponse.id` / 空令牌参数 / `/api/alarms?pageSize` / `sample-valid.cdf` 对齐（修复提交 `3a9efcc`）——均已在 Stage 2 / Stage 4 当轮闭环。

---

## BUG-SIM-0009

| 属性 | 填写内容 | 属性 | 填写内容 |
| --- | --- | --- | --- |
| Bug ID | `BUG-SIM-0009` | 标题 | N-1 预想故障不收敛（`NON_CONVERGED`）时 `iterationCount` 返回非空整数而非 `null` |
| 产品 / 版本 | SConnect `4.4.3`（Sprint 2） | 组件 / 模块 | `simulation-service`（`deliverable/productservices/src`） |
| 环境 | Windows 11 Docker Desktop、JDK 25、`sconnect/simulation:4.4.3` | 关联 PBI / UC / TC | PBI-09 / UC-05 AF2 / `TC-REGB-046..055` |
| 提交人 / 指派人 | `tester-reg-b` / `dev` | 提交时间 | 2026-12-24 14:15 |
| **Severity** | `Major` | **Priority** | `P1` |
| **Detection Stage** | `回归` | **Status** | `VERIFIED` |
| Resolution | `FIXED` | Fix Time | `2026-12-24 14:26 → 2026-12-24 14:40`（0.23 h） |
| **Depends on** | `None` | **Blocks** | `None` |

| 复现与证据 | 内容 |
| --- | --- |
| 前置条件 | `4.4.3` 单机栈就绪，`SC_SIM_N1_ENABLED=true`，已实例化 `IEEE_30` 模型 |
| 复现步骤 | 1) 以 `SIMULATION_ENGINEER` 向 `POST /api/simulation/tasks` 提交 `N1_SECURITY_ANALYSIS`（`tests/qa-suite/regression-powsybl/n1-sprint2/ieee30-n1-40-contingencies.json`，40 条支路故障）；2) 轮询至 `SUCCEEDED` 后拉取 `/result`；3) 运行 `verify_sprint2.py --check-n1-result` |
| 预期结果 | 预想故障 `C-001`（`L1-2-1`）不收敛，状态为 `NON_CONVERGED` 且 `iterationCount == null`、`violationCount == 0` |
| 实际结果 | Round 1 `track-c-round1.log` 中 `verify_sprint2.py` 报错：`('C-001', 'NON_CONVERGED must have iterationCount=null')` |
| 证据附件 | Round 1 失败日志：`reports/sprint2/stage4-logs/track-c-round1.log`；修复后复验日志：`reports/sprint2/stage4-logs/track-c-final.log`（`GROUP C-S2-1`: `PASS=9 FAIL=0`，`GROUP_RC C-S2-1=0`） |
| 根因与修复 | `PowSyBlSecurityAnalysisSolver.java` 在预想故障 `NON_CONVERGED` 分支仍透传了求解器迭代数。修复提交 `51b07d7`（Merge `4971308`）在 `NON_CONVERGED` 分支将 `iterationCount` 显式置 `null` 并新增 `PowSyBlSecurityAnalysisSolverTest` 断言；宿主机 `productservices` 单元测试 `108/108 PASS` |
| 回归验证 | 重建 `sconnect/simulation:4.4.3`（`sha256:6e12316ef272...`）并重启栈后重跑轨道 C `C-S2-1`：`PASS=9 FAIL=0`（`GROUP_RC=0`），`C-S2-3`：`PASS=10 FAIL=0`（`GROUP_RC=0`），结论 **`VERIFIED`** |

---

## BUG-SIM-0010

| 属性 | 填写内容 | 属性 | 填写内容 |
| --- | --- | --- | --- |
| Bug ID | `BUG-SIM-0010` | 标题 | 越限任务终态更新早于平台告警入库，导致客户端在 `SUCCEEDED` 瞬间仅观测到部分告警（6/10） |
| 产品 / 版本 | SConnect `4.4.3`（Sprint 2） | 组件 / 模块 | `core`（`SimulationOrchestrationService`） |
| 环境 | Windows 11 Docker Desktop、JDK 25、`sconnect/app:4.4.3` | 关联 PBI / UC / TC | PBI-11 / UC-07 MF / `TC-EC1-043`, `TC-REGA-057` |
| 提交人 / 指派人 | `tester-reg-a` / `dev` | 提交时间 | 2026-12-24 14:12 |
| **Severity** | `Critical` | **Priority** | `P0` |
| **Detection Stage** | `EC1` | **Status** | `VERIFIED` |
| Resolution | `FIXED` | Fix Time | `2026-12-24 14:26 → 2026-12-24 14:40`（0.23 h） |
| **Depends on** | `None` | **Blocks** | EC1 `E-9` 门禁 |

| 复现与证据 | 内容 |
| --- | --- |
| 前置条件 | `4.4.3` 单机栈就绪，`SC_SIM_ALERT_STUB=false` |
| 复现步骤 | 1) 记录 `GET /api/alarms?pageSize=100&page=0` 基线数；2) 提交 `IEEE_14` AC 潮流并设 `branchLoadingLimitPercent=50.0`（产生 10 条越限）；3) 轮询 `/status` 首次观测到 `SUCCEEDED` 后立即查询 `/api/alarms` |
| 预期结果 | 新增真实平台告警数与 `result.violations.length` 严格 `1:1` 一致（10 == 10），零竞态窗口 |
| 实际结果 | Round 1 `ec1-smoke-round1.log` `E-9` 报错：越限 10 条但首次查询仅返回 6 条新增告警（后 4 条尚在入库中） |
| 证据附件 | Round 1 失败日志：`reports/sprint2/stage4-logs/ec1-smoke-round1.log`；复验日志：`reports/sprint2/stage4-logs/ec1-smoke-final-1.log`、`ec1-smoke-final-2.log`、`ec1-smoke-final-3.log` |
| 根因与修复 | `SimulationOrchestrationService.handleTaskResult` 先将任务状态写为 `SUCCEEDED` 并推 WS，随后再循环调用 `violationStubService.recordViolations(...)` 写入 `Alarm`。修复提交 `51b07d7`（Merge `4971308`）将 `recordViolations(...)` 调整至状态置 `SUCCEEDED` 与 WS 推送之前执行，并补充终态保护与 `SimulationOrchestrationServiceTest` 顺序断言；宿主机 `core` 单元测试 `200/200 PASS` |
| 回归验证 | 重建 `sconnect/app:4.4.3`（`sha256:4b681eeee88b...`）并重启栈后连续 3 次执行 EC1：`E-9 new platform alarms=10 equals violations length=10`、`existing alarms unchanged (removed=0)` 连续 3/3 通过（`RC=0`），结论 **`VERIFIED`** |

---

## BUG-SIM-0011

| 属性 | 填写内容 | 属性 | 填写内容 |
| --- | --- | --- | --- |
| Bug ID | `BUG-SIM-0011` | 标题 | `sconnect-edge-1` 因独立数据库 `sconnect_edge` 为空库（缺 `public.queue` 等表）启动崩溃退出 |
| 产品 / 版本 | SConnect `4.4.3`（承接 Sprint 0/1 挂账 #2） | 组件 / 模块 | `edgeruntime` / `deploy`（PostgreSQL `sconnect_edge`） |
| 环境 | Windows 11 Docker Desktop、`postgres:16-alpine`、`sconnect/app:4.4.3` | 关联 PBI / UC / TC | Sprint 1 挂账 #2 / `TC-EC1-021`, `TC-REGA-052..055` |
| 提交人 / 指派人 | `tester-reg-a` / `dev` | 提交时间 | 2026-12-24 14:12 |
| **Severity** | `Major` | **Priority** | `P1` |
| **Detection Stage** | `EC1` | **Status** | `VERIFIED` |
| Resolution | `FIXED` | Fix Time | `2026-12-24 14:55 → 2026-12-24 15:00`（0.08 h） |
| **Depends on** | `None` | **Blocks** | EC1 `E-1` 门禁 |

| 复现与证据 | 内容 |
| --- | --- |
| 前置条件 | `script/xinfra.sh up` 与 `script/xcontainers.sh up` 拉起容器栈 |
| 复现步骤 | 1) 执行 `docker ps -a --filter name=sconnect-edge-1`；2) 执行 `curl http://localhost:28290/actuator/health`；3) 检查 `sconnect-edge-1` 日志 |
| 预期结果 | `sconnect-edge-1` 处于 `Up` 状态，`GET /actuator/health` 返回 `200 {"status":"UP"}`，`sconnect_edge` 含 `public.queue` 等边缘表 |
| 实际结果 | Round 1 `sconnect-edge-1` 以 `Exited (1)` 退出，日志报 `ERROR: relation "queue" does not exist`，`sconnect_edge` 公开表数为 `0` |
| 证据附件 | Round 1 失败日志：`reports/sprint2/stage4-logs/ec1-smoke-round1.log`；复验日志：`reports/sprint2/stage4-logs/edge-verify-final.log`、`reports/sprint2/stage4-logs/ec1-smoke-final-1..3.log` |
| 根因与修复 | `script/xinfra.sh seed` 仅初始化了主库 `sconnect`，未对独立库 `sconnect_edge` 执行 `deliverable/edgeruntime/src/dao/src/main/resources/sql/` 下的官方 DDL（`schema-entities.sql`、`schema-entities-idx.sql`、`schema-ts-psql.sql`、`schema-ts-latest-psql.sql`）。在未修改 `deliverable/edgeruntime/` 任何代码前提下，按官方 DDL 完成 `sconnect_edge` 建表（95 张表，含 `public.queue`）并重启栈 |
| 回归验证 | `edge-verify-final.log` 实测 `http://localhost:28290/actuator/health` 返回 `{"status":"UP"}`，`public_tables=95, has_queue=t`；EC1 连续 3 次 `E-1 edge health 200 UP`、`sconnect-edge-1 state=running` 全通过，结论 **`VERIFIED`**（建议 Sprint 3 将 `sconnect_edge` 建表步骤纳入 `script/xinfra.sh seed` 以支持干净卷一键复现） |

---

## BUG-SIM-0012

| 属性 | 填写内容 | 属性 | 填写内容 |
| --- | --- | --- | --- |
| Bug ID | `BUG-SIM-0012` | 标题 | `PayloadSizeFilter` 默认 16 MB 限流阻断 `/api/simulation/models` 合法大文件上传及 P4 边界错误码 |
| 产品 / 版本 | SConnect `4.4.3`（Sprint 2） | 组件 / 模块 | `core`（`sconnect.yml`） / `deploy`（`script/deploy/env/core.env`） |
| 环境 | Windows 11 Docker Desktop、JDK 25、`sconnect/app:4.4.3` | 关联 PBI / UC / TC | PBI-07 / UC-03 AF1 / `TC-SIMINT-255..265` |
| 提交人 / 指派人 | `tester-int` / `dev` | 提交时间 | 2026-12-24 15:04 |
| **Severity** | `Major` | **Priority** | `P1` |
| **Detection Stage** | `集成` | **Status** | `VERIFIED` |
| Resolution | `FIXED` | Fix Time | `2026-12-24 15:06 → 2026-12-24 15:12`（0.10 h） |
| **Depends on** | `None` | **Blocks** | Track A `A-S2-3` |

| 复现与证据 | 内容 |
| --- | --- |
| 前置条件 | `4.4.3` 单机栈就绪，`SC_SIM_CUSTOM_MODEL_ENABLED=true` |
| 复现步骤 | 1) 上传 `20971521 B`（20 MB + 1 B）`.xiidm` 至 `POST /api/simulation/models`；2) 上传 `26214401 B`（25 MB）`.cgmes` 验证 P4“格式先于大小”顺序 |
| 预期结果 | 1) 返回 `400 SIM-400-004`；2) 返回 `400 SIM-400-002`（且 17–20 MB 合法模型可正常上传） |
| 实际结果 | `sconnect-core-1` `PayloadSizeFilter` 拦截请求并记录 `Payload size 20971864 exceeds the limit of 16777216 bytes`，两请求均提前返回 `HTTP 413` |
| 证据附件 | Round 2 复验日志：`reports/sprint2/stage4-logs/track-a-final.log`（`组 A-S2-3 结果: ok=4 fail=0`） |
| 根因与修复 | `deliverable/core/src/application/src/main/resources/sconnect.yml:47` 中 `HTTP_MAX_PAYLOAD_SIZE_LIMIT_CONFIGURATION` 仅给 `/api/image*/**` 与 `/api/resource/**` 放宽到 `52428800`（50 MB），`/api/simulation/models` 落入 `/api/**=16777216`（16 MB）。修复提交 `8f800c8`、`7c8b32f`（Merge `d9de352`、`36ddfa7`）在 `sconnect.yml` 与 `script/deploy/env/core.env` 前置加入 `/api/simulation/models=52428800;` 并重编 `sconnect/app:4.4.3` |
| 回归验证 | 重启栈后重跑轨道 A `A-S2-3`：`20MB+1 -> 400 SIM-400-004`、`25MB .cgmes -> 400 SIM-400-002`、`ok=4 fail=0`，结论 **`VERIFIED`** |

---

## BUG-SIM-0013

| 属性 | 填写内容 | 属性 | 填写内容 |
| --- | --- | --- | --- |
| Bug ID | `BUG-SIM-0013` | 标题 | N-1 任务缺失 `contingencies`、空数组 `[]` 或重复 `contingencyId` 返回 `400 SIM-400-001` 而非细化错误码 `SIM-400-005` |
| 产品 / 版本 | SConnect `4.4.3`（Sprint 2） | 组件 / 模块 | `core`（`SimulationParameterValidator`） |
| 环境 | Windows 11 Docker Desktop、JDK 25、`sconnect/app:4.4.3` | 关联 PBI / UC / TC | PBI-09 / UC-05 AF1 / `TC-SIMINT-312..325` |
| 提交人 / 指派人 | `tester-int` / `dev` | 提交时间 | 2026-12-24 15:20 |
| **Severity** | `Minor` | **Priority** | `P2` |
| **Detection Stage** | `集成` | **Status** | `NEW` |
| Resolution | `LATER` | Fix Time | 未修复（挂账至 Sprint 3 `4.4.4`） |
| **Depends on** | `None` | **Blocks** | `None` |

| 复现与证据 | 内容 |
| --- | --- |
| 前置条件 | `4.4.3` 单机栈就绪，`SC_SIM_N1_ENABLED=true` |
| 复现步骤 | 向 `POST /api/simulation/tasks` 提交 `N1_SECURITY_ANALYSIS` 请求，分别携带：① 缺失 `contingencies`；② `contingencies=[]`；③ 重复 `contingencyId` |
| 预期结果 | 均返回 `HTTP 400` 且 `simulationErrorCode = "SIM-400-005"`（`INVALID_CONTINGENCY_SET`） |
| 实际结果 | 均被安全拦截并返回 `HTTP 400`，但 `simulationErrorCode` 返回了通用参数错误码 `"SIM-400-001"`（设备不存在时正确返回了 `SIM-400-005`） |
| 证据附件 | `reports/sprint2/stage4-logs/track-a-final.log`（`组 A-S2-5 结果: ok=2 fail=3`） |
| 根因与修复 | `SimulationParameterValidator` 仅对“故障设备不存在”映射为 `INVALID_CONTINGENCY_SET (SIM-400-005)`，对结构级空集/重复 ID 复用了 `INVALID_ARGUMENT (SIM-400-001)`。该问题不影响非法输入拦截（均 400 拒绝），列为 Minor/P2 挂账至 Sprint 3 首个补丁统一映射为 `SIM-400-005` |
| 回归验证 | 待 Sprint 3 修复后复跑轨道 A `A-S2-5` 核销 |

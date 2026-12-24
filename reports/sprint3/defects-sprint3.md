# Sprint 3（4.4.4 GA）全属性缺陷单台账

> 模板依据：`templates/交付与度量模板集.md` 第 3 节（全属性缺陷单模板）。
> 统计周期：Sprint 3（`4.4.3` → `4.4.4` GA，2026-12-24）。
> 统计口径：所有缺陷均来自真实执行命令、退出码与归档日志；严禁遗漏、涂改或伪造复测结论。无人工签表栏位。

## 缺陷总览

| Bug ID | 标题 | 模块 | Severity | Priority | Detection Stage | Status | Resolution | 关联 PBI / TC | 修复提交 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `BUG-SIM-0013` | （承接 Sprint 2 挂账 `AC-D1`）N-1 `contingencies` 缺失/为空/重复 `contingencyId`/类型非法返回 `400 SIM-400-001` 而非 `400 SIM-400-005` | `core` | Minor | P2 | 集成（Sprint 2 `A-S2-5` → Sprint 3 复验） | `VERIFIED` | `FIXED` | `AC-D1` / PBI-09 / `TC-SIMINT-312..325` | `7f0bd04`（Merge `b8749f5`） |
| `BUG-SIM-0014` | `POST /api/admin/users/{userId}/roles/SIMULATION_ENGINEER` 授予角色调用 `UserService.saveUser(doValidate=true)` 被 `UserDataValidator.validateUpdate` 拦截返回 `500 SIM-500-001` | `core` | Critical | P0 | EC1 / 集成（Stage 4 Round 1 `E-14`） | `VERIFIED` | `FIXED` | PBI-13 / UC-08 MF / `TC-EC1-060..064` | `1bec79b`（Merge `1f5c62a`） |
| `BUG-SIM-0015` | `ReplicaOpsView` 缺少 `name` 别名且 `app.yml` 双副本未固定 `container_name: simulation-service-1/2`，导致 EC1 `E-11`/`E-13` 容器发现与指标键不匹配 | `core` / `deploy` | Major | P1 | EC1（Stage 4 Round 1 `E-11`/`E-13`） | `VERIFIED` | `FIXED` | PBI-13, PBI-15 / `TC-EC1-049..059` | `3cc3a41`（Merge `2ecb395`） |

> **汇总统计**：本 Sprint 共跟踪产品与部署缺陷 **3 条**（含承接 Sprint 2 遗留 Minor 挂账 `BUG-SIM-0013` 与 Sprint 3 新发现 `BUG-SIM-0014`、`BUG-SIM-0015`）；全部 **3/3（100%）** 已修复并实测复验关闭（`VERIFIED / FIXED`）。**遗留 Blocker = 0、遗留 Critical = 0、遗留 Major = 0、遗留 Minor = 0**，满足 GA 发布零遗留缺陷门禁。
> 另注：测试脚本缺陷（非产品代码）共发现并闭环 2 处——`smoke.sh` 中 `4.4.4` 镜像校验正则 / `kafka-1:29092` bootstrap / SConnect `EntityId` 嵌套 UUID 解析（提交 `b439be7`，Merge `989467f`）与 `smoke.sh` `E-14` 中 Bash `${EC1_GOV_GRANT_URL:-...{userId}...}` 花括号提前闭合截断（提交 `b40afdd`，Merge `305bdcb`，均经 `xcheck-turn -Role tester-reg-a` 审计通过）。

---

## BUG-SIM-0013（Sprint 2 挂账清零：`AC-D1`）

| 属性 | 填写内容 | 属性 | 填写内容 |
| --- | --- | --- | --- |
| Bug ID | `BUG-SIM-0013` | 标题 | N-1 `contingencies` 缺失/为空/重复 `contingencyId`/非法 `elementType`/空 `elementId` 返回 `400 SIM-400-001` 而非 `400 SIM-400-005` |
| 产品 / 版本 | SConnect `4.4.3` → `4.4.4` GA | 组件 / 模块 | `core`（`SimulationParameterValidator`） |
| 环境 | Windows 11 Docker Desktop、JDK 25、`sconnect/app:4.4.4` | 关联 PBI / UC / TC | `AC-D1` / UC-05 AF1 / `TC-SIMINT-312..325`, `TC-SIMINT-630..634` |
| 提交人 / 指派人 | `tester-int` / `dev` | 提交时间 | 2026-12-24（Sprint 2 挂账，Sprint 3 Slice 2 清零） |
| **Severity** | `Minor` | **Priority** | `P2` |
| **Detection Stage** | `集成` | **Status** | `VERIFIED` |
| Resolution | `FIXED` | Fix Time | Sprint 3 Slice 2 一次性闭环（`7f0bd04`） |
| **Depends on** | `None` | **Blocks** | `AC-D1` 挂账清零门禁 |

| 复现与证据 | 内容 |
| --- | --- |
| 前置条件 | `4.4.4` 双副本栈就绪，`SC_SIM_N1_ENABLED=true`，已实例化 `IEEE_14` 模型 |
| 复现步骤 | 以 `SIMULATION_ENGINEER` 向 `POST /api/simulation/tasks` 提交 5 类非法 `N1_SECURITY_ANALYSIS` 请求：缺 `contingencies`、空数组 `[]`、重复 `contingencyId`、非法 `elementType="INVALID_TYPE"`、空白 `elementId="   "` |
| 预期结果 | 5/5 全部返回 `HTTP 400` 且 `simulationErrorCode == "SIM-400-005"`，任务表新增行 = 0 |
| 实际结果 | `4.4.3` 上返回 `400 SIM-400-001`；`4.4.4` 修复后 5/5 均精确返回 `400 SIM-400-005` |
| 证据附件 | 单元测试：`SimulationOpsAndRateLimitTest#acD1EmptyMissingDuplicateInvalidTypeContingenciesMapToSim400005`（`212/212 PASS`）；真实联调归档：`reports/sprint3/stage4-logs/ha-degradation-security-perf-final.log`（`[AC-D1]` 5/5 `http=400 has_SIM-400-005=True`） |
| 根因与修复 | 提交 `7f0bd04`（Merge `b8749f5`）将 `SimulationParameterValidator` 对 N-1 故障集 5 类语义非法统一映射为 `SimulationErrorCode.INVALID_CONTINGENCY_SET`（`SIM-400-005`），并补充对应单测 |
| 回归验证 | `4.4.4` 双副本实测 5/5 `400 SIM-400-005`，结论 **`VERIFIED`** |

---

## BUG-SIM-0014

| 属性 | 填写内容 | 属性 | 填写内容 |
| --- | --- | --- | --- |
| Bug ID | `BUG-SIM-0014` | 标题 | `POST /api/admin/users/{userId}/roles/SIMULATION_ENGINEER` 授予角色触发 `UserDataValidator` 拦截返回 `500 SIM-500-001` |
| 产品 / 版本 | SConnect `4.4.4` GA（Sprint 3） | 组件 / 模块 | `core`（`SimulationOpsAndGovernanceService`） |
| 环境 | Windows 11 Docker Desktop、JDK 25、`sconnect/app:4.4.4` | 关联 PBI / UC / TC | PBI-13 / UC-08 MF & AF1 / `TC-EC1-060..064` |
| 提交人 / 指派人 | `tester-reg-a` / `dev` | 提交时间 | 2026-12-24 17:40 |
| **Severity** | `Critical` | **Priority** | `P0` |
| **Detection Stage** | `EC1` | **Status** | `VERIFIED` |
| Resolution | `FIXED` | Fix Time | `2026-12-24 17:40 → 2026-12-24 20:55`（净代码修复 < 0.2 h，含重编打包与镜像重建） |
| **Depends on** | `None` | **Blocks** | EC1 `E-14` 门禁与 GA 封板 |

| 复现与证据 | 内容 |
| --- | --- |
| 前置条件 | `4.4.4` 双副本栈就绪，`customer@sconnect.org` 处于 `CUSTOMER_USER` 角色 |
| 复现步骤 | 1) 以 `tenant@sconnect.org`（`TENANT_ADMIN`）调用 `POST /api/admin/users/{customerUserId}/roles/SIMULATION_ENGINEER`；2) 以 `customer@sconnect.org` 重新登录访问 `/api/simulation/models`；3) 调用 `DELETE .../roles/SIMULATION_ENGINEER` 撤权；4) 使用旧 JWT 立即访问 `/api/simulation/models/built-in` |
| 预期结果 | 授予 `200 GRANTED`、重登访问 `200`、撤销 `200 REVOKED`、旧 JWT 秒级拒 `403 SIM-403-001`、`/api/admin/simulation/audit` 含授予与撤销双记录 |
| 实际结果 | 修复前 `POST` 触发 `DataValidationException: Can't update user authority!`（`UserDataValidator.java:58`），被全局异常处理器归一化为 `500 SIM-500-001` |
| 证据附件 | 失败日志：`sconnect-core-1` 日志（`traceId=d00b618a-c717-4aff-a505-0e3c6db21410`）；修复复验日志：`reports/sprint3/stage4-logs/ec1-smoke-444-final-1.log`、`ec1-smoke-444-final-2.log`、`ec1-smoke-444-final-3.log`（连续 3 次 `E-14` 全项 `[ok]`） |
| 根因与修复 | SConnect 原生 `UserDataValidator.validateUpdate` 禁止通过 `saveUser(tenantId, user)` 修改已有用户的 `authority` / `customerId` / `tenantId`，而 `UserServiceImpl.changeOwner` 已提供官方绕过接口 `saveUser(tenantId, user, false)`（保留持久化与 `UserCacheEvictEvent` 缓存淘汰）。修复提交 `1bec79b`（Merge `1f5c62a`）在 `SimulationOpsAndGovernanceService` 中改用 `userService.saveUser(..., false)` 并在授予/撤销间记忆与恢复原 `customerId`，同步更新 `SimulationOpsAndRateLimitTest` |
| 回归验证 | 重建 `sconnect/app:4.4.4`（`sha256:7cc4a48bfeee...`）并全量重启栈后，单测全过、现场 API 闭环 100% 通过、EC1 连续 3 次 `73/73 PASS`（`E-14` 授予 ≤5s 生效 + 旧 JWT 秒级 `403 SIM-403-001` + 审计 ≥2 条全绿），结论 **`VERIFIED`** |

---

## BUG-SIM-0015

| 属性 | 填写内容 | 属性 | 填写内容 |
| --- | --- | --- | --- |
| Bug ID | `BUG-SIM-0015` | 标题 | `ReplicaOpsView` 缺少 `name` 别名且 `app.yml` 双副本未固定容器名 `simulation-service-1/2` |
| 产品 / 版本 | SConnect `4.4.4` GA（Sprint 3） | 组件 / 模块 | `core`（`SimulationOpsAndGovernanceService`） / `deploy`（`script/deploy/app.yml`） |
| 环境 | Windows 11 Docker Desktop、`sconnect/app:4.4.4` | 关联 PBI / UC / TC | PBI-13, PBI-15 / UC-09 MF, UC-10 MF / `TC-EC1-049..059` |
| 提交人 / 指派人 | `tester-reg-a` / `dev` | 提交时间 | 2026-12-24 17:05 |
| **Severity** | `Major` | **Priority** | `P1` |
| **Detection Stage** | `EC1` | **Status** | `VERIFIED` |
| Resolution | `FIXED` | Fix Time | `2026-12-24 17:06 → 2026-12-24 17:18`（0.20 h） |
| **Depends on** | `None` | **Blocks** | EC1 `E-11` / `E-13` 门禁 |

| 复现与证据 | 内容 |
| --- | --- |
| 前置条件 | `script/deploy/app.yml` 拉起双副本栈并执行 EC1 `E-11`、`E-13` |
| 复现步骤 | 1) 检查 `docker ps` 双副本容器名；2) 调用 `GET /api/admin/simulation/ops` 检查每个副本 JSON 字段 |
| 预期结果 | 容器名为 `simulation-service-1` 与 `simulation-service-2`；Ops 响应每个副本对象含 `replicaId` 与 `name` 标识及 5 项指标 |
| 实际结果 | Round 1（`reports/sprint3/stage4-logs/ec1-smoke-444-round1.log`）Docker Compose 默认加项目前缀 `sconnect-simulation-service-1-1`，且 `ReplicaOpsView` 仅序列化 `replicaId` 未输出 `name` 别名 |
| 证据附件 | Round 1 失败日志：`reports/sprint3/stage4-logs/ec1-smoke-444-round1.log`；复验日志：`reports/sprint3/stage4-logs/ec1-smoke-444-final-1..3.log` |
| 根因与修复 | 提交 `3cc3a41`（Merge `2ecb395`）在 `script/deploy/app.yml` 固定 `container_name: simulation-service-1` / `simulation-service-2`，并在 `ReplicaOpsView` 新增 `name` 字段与 `replicaId` 同步输出 |
| 回归验证 | EC1 连续 3 次 `E-11` 与 `E-13` 全部 `[ok]`，结论 **`VERIFIED`** |

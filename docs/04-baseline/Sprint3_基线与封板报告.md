# Sprint 3（4.4.4 GA）基线与最终封板报告

> 基线版本：**`sconnect-4.4.4`（GA 正式版，Tag：`rc-4.4.4` / `4.4.4`）**｜基线来源：`4.4.3`（`rc-4.4.3`）｜完整版本链：`4.4.1 → 4.4.2 → 4.4.3 → 4.4.4`｜封板日期：2026-12-24｜负责人：`scrum-master`
> 封板结论：**`GO`（正式 GA 封板）**。EC1（`E-1 ~ E-14`）连续 3 次全绿通过（**73 PASS / 0 FAIL / 0 SKIP**，`82.8s / 82.4s / 81.2s ≤ 180s`），324/324 单元测试 100% 通过，`productservices` JaCoCo 行覆盖率 **85.78%**，累计 **972** 条全局唯一测试用例实现 **37/37 UC 路径零缺口（`Gap=0`）**，双副本限流（`202=24 / 429=1`）、3 轮真实 JVM 终止自愈（`MTTR=8.74–9.36s ≤ 30s`、`60/60` 成功）、全停 503 降级与 `11.56s` 恢复、SQLi/JWT/`AC-D1`/跨租户/审计脱敏安全核验与开源 License 审计全部通过，**遗留缺陷清零（Blocker=0 / Critical=0 / Major=0 / Minor=0）**。无人工签表栏位。
> 详细三级度量分析与 McCall 11 因子评分（**4.70**）见 `reports/sprint3/Sprint3_阶段报告.md`；全属性缺陷台账见 `reports/sprint3/defects-sprint3.md`。

## 1. GA 封板基线范围与总览

| 项 | 内容 |
| --- | --- |
| 最终 GA 版本 | `4.4.4`（不可变 Tag：`rc-4.4.4` / `4.4.4`，承接 `4.4.1 → 4.4.2 → 4.4.3`） |
| Sprint 3 覆盖范围 | **PBI-13 ~ PBI-18** + **5 项 Sprint 2 挂账清零（`AC-D1 ~ AC-D5`）**：角色授予/撤销即时生效与跨租户治理（UC-08）、逐副本运维监控聚合 + Prometheus 指标 + Webconsole `/simulation/ops`（UC-09）、全局 429 限流与执行端有界线程池（`SC_SIM_RATE_LIMIT_ENABLED=true`）、全停 503 熔断降级与主业务零回归、双副本 HA 强杀自愈与 Kafka 消费者组分摊（UC-10）、复合性能压测、安全动态测试与开源合规审计、全项目 GA 封板 |
| 全项目累计范围 | **18/18 PBI（PBI-01 ~ PBI-18）**、**10/10 用例（UC-01 ~ UC-10）共 37/37 条 MF/AF 路径 100% Covered（`Gap=0`、`Blocked=0`）** |
| 准入前置 | 依赖 `4.4.3` 基线与 Sprint 3 Stage 2 TDD 门禁 **`GO`**（`reports/sprint3/stage2-tdd-gate.md`，972 条全局唯一 TC、8/8 红灯先行归档） |
| 准出判定 | **EC1：PASS**（连续 3 次 `RC=0`，73/73 PASS，`0 FAIL / 0 SKIP`，82.8s / 82.4s / 81.2s）；**EC2：GO（GA 正式封板）** |
| 遗留缺陷 | **Blocker = 0、Critical = 0、Major = 0、Minor = 0**（3/3 缺陷 `VERIFIED / FIXED`，Sprint 2 挂账 `BUG-SIM-0013` 与 Sprint 3 `BUG-SIM-0014`/`0015` 全部关闭） |
| McCall 加权均分 | **4.70**（三轮演进：`4.09` → `4.40` → **`4.70`**） |

## 2. Sprint 3 代码、部署与测试交付清单

### 2.1 代码与部署交付（全部经 `feature/*` / `fix/*` 分支 `--no-ff` 合入 `main`）

| 模块 / 路径 | 关键合并提交 | 交付内容 | 边界约束核验 |
| --- | --- | --- | --- |
| `deliverable/productservices/src` | `101fec2`（`1c830a4`） | 升级 `4.4.4`；引入 `micrometer-registry-prometheus` 并暴露 `/actuator/prometheus`；替换为有界线程池 `ThreadPoolExecutor(maxConcurrent, maxConcurrent, ArrayBlockingQueue(queueCapacity))` 及 `executor_active_threads` / `executor_queued_tasks` 指标；满队溢出汇报终态 `FAILED` + `SIM-429-001`（`QUEUE_FULL`、`retryable=true`）；启动参数范围校验 `[1,8]` / `[1,50]` / `[1,3600]`；Kafka `@KafkaListener(concurrency="${sc.sim.max-concurrent:2}")` | 零 Postgres/Cassandra/Groovy 依赖；无 `src/test/`；112/112 单测 PASS，JaCoCo 行 **85.78%** |
| `deliverable/core/src` | `b8749f5`（`7f0bd04`）、`2ecb395`（`3cc3a41`）、`1f5c62a`（`1bec79b`） | `CoreSimulationProperties.internalUrls` 多副本配置与边界校验；`SimulationInternalClient` 多副本故障转移、1.5s 健康/Prometheus 抓取与取消广播；`SimulationLiveRoleService` 撤权即时拦截旧 JWT（`403 SIM-403-001`）；`SimulationOpsAndGovernanceService` + `SimulationAdminController`（`/api/admin/simulation/ops`、`/audit`、`/users/{userId}/roles/SIMULATION_ENGINEER`、`/tenant`，修复 `BUG-SIM-0014` 改用 `UserService.saveUser(..., false)` 并还原 `customerId`）；Sprint 3 §2.6 判定序（`400` → `503` → `429` + 审计）；`AC-D1` 统一 `SIM-400-005` 映射；`SconnectErrorResponseHandler` 补齐 `401 SIM-401-001` | 零 PowSyBl 直接依赖；主库写操作经 `core/dao`；`connectivity` 较 `4.4.1` 零改动；212/212 单测 PASS |
| `deliverable/webconsole/src` | `49cb2c4`（`f6cedd0`） | 新增管理员专属 `/simulation/ops` 运维与治理视图（`ops.vue`，零 `v-html`）及 API 封装，展示逐副本健康/线程/队列/堆内存/P95 与角色治理/审计记录 | 仅代理 `/api` 至 `core`；`pnpm -F webconsole build` PASS（2m30s） |
| `script/deploy/` & `script/` | `49cb2c4`（`f6cedd0`）、`2ecb395`（`3cc3a41`） | `app.yml` 双副本 `simulation-service-1` / `simulation-service-2`（固定 `container_name`、`restart: always`、`1536m`/`2 cpus`、仅内部网络）；`core.env` 与 `simulation-service.env` 翻转 **`SC_SIM_RATE_LIMIT_ENABLED=true`**、`SC_SIM_SERVICE_VERSION=4.4.4`、`SC_SIM_INTERNAL_URLS`；`xinfra.sh` 集成幂等 `seed_edge_database()`（`AC-D2`，95 表）；`xcontainers.sh` 自动确保 Kafka `sim.task.req` 4 分区（`AC-15-2`） | 全栈运行镜像均为精确 `4.4.4` Tag，禁用 `:latest` |

### 2.2 全项目累积测试资产清单

| 测试资产 | 位置 | 规模与实测结果 |
| --- | --- | --- |
| 单元测试（1:1） | 模块顶层 `test/`（`productservices`、`core`） | `productservices` **112/112** + `core` **212/212** = **324/324 PASS（100%）**；`productservices` JaCoCo 行 **85.78%** / 指令 **86.61%** / 分支 **72.06%** / 方法 **92.78%** |
| 集成测试（轨道 A） | `tests/qa-suite/integration/` | Sprint 3 新增 120 条（`TC-SIMINT-525..644`）+ 7 个安全/边界夹具与 `manifest.json`（`--fixtures-only` 48/48 PASS）；累计 644 条 |
| SConnect 回归与 EC1（轨道 B） | `tests/qa-suite/regression-sconnect/`、`tests/qa-suite/ec1/` | Sprint 3 新增 80 条（`TC-REGA-058..121` + `TC-EC1-049..064`）；`ec1/smoke.sh` 升级至 **`E-1 ~ E-14`** 并连续 3 次 **`RC=0`（73 PASS / 0 FAIL / 0 SKIP，82.8s / 82.4s / 81.2s）** |
| PowSyBl 回归（轨道 C） | `tests/qa-suite/regression-powsybl/` | Sprint 3 新增 50 条（`TC-REGB-094..143`），累计 143 条 |
| 追溯审计与红灯归档 | `reports/sprint3/stage2-tdd-gate.md`、`reports/sprint3/red-light/` | 全项目 9 份 TC 文件合计 **972 条全局唯一 TC**（0 重号、972/972 标准 7 列、**37/37 UC 路径 `Gap=0` `Blocked=0`**）；8/8 红灯与夹具日志归档 |

## 3. GA 镜像交付（`4.4.4`，完整 SHA-256 Digest，零 `:latest`）

| 镜像 | 镜像短 ID | 完整 `sha256` Digest | 用途 |
| --- | --- | --- | --- |
| `sconnect/app:4.4.4` | `7cc4a48bfeee` | `sha256:7cc4a48bfeeec5f9a8de48efb34413966443c15cef7ec25a5f3f4e44aedcc968` | `core` + `connectivity` + `edgeruntime` + `report` + `integration-executor`（Java 25 JRE，含 `BUG-SIM-0014` 修复） |
| `sconnect/simulation:4.4.4` | `f6b7ffda3fc0` | `sha256:f6b7ffda3fc0a6c26d9cfa0081d03e208c9b535801a72d1084f5d3aa41398adb` | 双副本 `simulation-service-1/2`（PowSyBl 7.5.0 + OpenLoadFlow 3.0.2 + KLU + DejaVu + Prometheus + 有界线程池） |
| `sconnect/webconsole:4.4.4` | `7d641d5428d6` | `sha256:7d641d5428d68738e8e8c2f50c9e62e5e29181b656f4b5394915b8a0d8362bd7` | 前端门户（含仿真主界面 + DOMPurify SVG + ECharts + 管理员 `/simulation/ops` 视图） |

> 证据来源：`reports/sprint3/stage4-logs/docker-stats-444-final.log`。

## 4. GA 冻结开关终值与 `features` 快照（`4.4.4`）

### 4.1 11 项冻结开关终值（实测 `sconnect-core-1`、`simulation-service-1`、`simulation-service-2` 三容器 11/11 全匹配）

| # | 配置项 | `4.4.2`（S1） | `4.4.3`（S2） | **`4.4.4` GA 终值** | 变更说明 |
| --- | --- | --- | --- | --- | --- |
| 1 | `SC_SIM_CUSTOM_MODEL_ENABLED` | `false` | `true` | **`true`** | 保持（上传开启） |
| 2 | `SC_SIM_ADJUSTMENTS_ENABLED` | `false` | `true` | **`true`** | 保持（工况调整开启） |
| 3 | `SC_SIM_N1_ENABLED` | `false` | `true` | **`true`** | 保持（N-1 扫描开启） |
| 4 | `SC_SIM_DIAGRAM_ENABLED` | `false` | `true` | **`true`** | 保持（SLD/NAD 图形开启） |
| 5 | `SC_SIM_CANCEL_ENABLED` | `false` | `true` | **`true`** | 保持（取消开启） |
| 6 | `SC_SIM_TIMEOUT_ENABLED` | `false` | `true` | **`true`** | 保持（60s 超时开启） |
| 7 | `SC_SIM_ALERT_STUB` | `true` | `false` | **`false`** | 保持（真实平台告警） |
| 8 | **`SC_SIM_RATE_LIMIT_ENABLED`** | `false` | `false` | **`true`** | **Sprint 3 唯一翻转项（全局 429 限流生效，双副本容量 = `2 × (2 + 10) = 24`）** |
| 9 | `SC_SIM_MAX_CONCURRENT` | `2` | `2` | **`2`** | 单副本工作线程数（启动范围 `[1,8]`） |
| 10 | `SC_SIM_QUEUE_CAPACITY` | `10` | `10` | **`10`** | 单副本有界队列容量（启动范围 `[1,50]`） |
| 11 | `SC_SIM_TASK_TIMEOUT_SECONDS` | `60` | `60` | **`60`** | 任务超时秒数（启动范围 `[1,3600]`） |

### 4.2 5 项 `features` 终值（`GET /internal/simulation/v1/engine` 与 EC1 `E-3` 实测）

- `serviceVersion`: **`4.4.4`**｜`powsyblVersion`: **`7.5.0`**｜`solverVersion`: **`3.0.2`**｜`jvmVersion`: **`25`**
- `features`: `customModelUpload=true`、`loadFlow=true`、`n1SecurityAnalysis=true`、`diagram=true`、`cancel=true`（**5/5 全 `true`**）

## 5. GA 实测门禁命令与证据索引

| 门禁 / 验收项 | 执行方式 | 实测结果 | 证据文件 |
| --- | --- | --- | --- |
| Stage 2 TDD 门禁 | `stage2-tdd-audit.py` + 4×夹具 + 4×红灯 | **`GO`**（972 唯一 TC，37/37 UC `Gap=0`，8/8 归档） | `reports/sprint3/stage2-tdd-gate.md`、`reports/sprint3/red-light/` |
| 单元测试 & JaCoCo | `mvn -o test jacoco:report` | **324/324 PASS**；`productservices` 行 **85.78%** / 分支 **72.06%** / 方法 **92.78%** | `reports/sprint3/build-logs/jacoco-simulation.csv` |
| **EC1 准入冒烟 × 3（`E-1~E-14`）** | `bash tests/qa-suite/ec1/smoke.sh`（`sconnect_net` 全栈） | **3/3 `RC=0`（73 PASS / 0 FAIL / 0 SKIP，82.8s / 82.4s / 81.2s ≤ 180s）**；含 `E-11` 双副本/Kafka、`E-12` 25 并发 `202=24/429=1`、`E-13` Ops/Prometheus、`E-14` 角色授予/撤权/审计 | `reports/sprint3/stage4-logs/ec1-smoke-444-final-1..3.log` |
| **HA 崩溃自愈 MTTR × 3** | `docker exec simulation-service-1 kill -15 1` + 20 并发任务 × 3 轮 | **`MTTR = 9.19s / 9.36s / 8.74s`（max 9.36s ≤ 30s）**、**60/60 任务 `SUCCEEDED`**、`restartCount` `1→2→3→4`、Kafka 2 副本宿主恢复 | `reports/sprint3/stage4-logs/ha-degradation-security-perf-final.log` |
| **全停 503 降级与恢复** | `docker stop simulation-service-1 simulation-service-2` → 探测 → `docker start` | 5/5 `503 SIM-503-001`（稳态 **13.4–26.3ms**）、DB 新增 = **0**、历史任务 `200`、Ops `degraded=True`、主业务 5 端点全 `200`、恢复 **11.56s ≤ 30s** | `reports/sprint3/stage4-logs/ha-degradation-security-perf-final.log` |
| **安全动态探测 & `AC-D1`** | SQLi × 12、JWT × 4、`AC-D1` × 5、跨租户、审计日志扫描 | SQLi `0` 5xx；JWT 4/4 `401 SIM-401-001`；`AC-D1` 5/5 `400 SIM-400-005`；跨租户 `403 SIM-403-002`；审计 `0` 密钥泄漏 | `reports/sprint3/stage4-logs/ha-degradation-security-perf-final.log` |
| **复合性能 P95 基准** | IEEE 14/30/118 潮流 + IEEE 30 N-1（n=30 任务） | IEEE 14 median 34ms / IEEE 30 P95 50ms / IEEE 118 P95 209ms / N-1 3C P95 152ms；Live Ops P95 **209ms**（50 样本） | `reports/sprint3/stage4-logs/ha-degradation-security-perf-final.log` |
| **资源水位与镜像摘要** | `docker stats --no-stream` + `docker inspect` | `simulation-service-1/2` 各 **314 MiB / 1.5 GiB（20.4%）**、全栈 `OOMKilled=false`、3 枚 `4.4.4` 镜像 Digest 核验无 `:latest` | `reports/sprint3/stage4-logs/docker-stats-444-final.log` |
| **静态红线与开源合规** | `git diff 4.4.1..HEAD` + XML POM + License 审计 | `connectivity` 0 改动、新增 `src/test/` = 0、`core` 0 PowSyBl、`productservices` 0 DB/Groovy、GPL/AGPL = 0 | `reports/sprint3/stage4-logs/static-and-license-audit.log` |
| **Edge 自动建表（`AC-D2`）** | `script/xinfra.sh seed` 幂等双跑 | `sconnect_edge` 95 表幂等就绪，`sconnect-edge-1` `200 UP` | `49cb2c4`、`ec1-smoke-444-final-1..3.log` |

## 6. 挂账项清零核销表（Sprint 2 → Sprint 3 GA）

| # | Sprint 2 挂账项 | Sprint 3 对应 AC | 关闭结果与证据 |
| --- | --- | --- | --- |
| 1 | `BUG-SIM-0013`：N-1 空/缺/重复故障集返回 `SIM-400-001` | `AC-D1` | **已关闭（`VERIFIED`）** — `7f0bd04`，单测与实测 5/5 返回 `400 SIM-400-005` |
| 2 | `sconnect_edge` 建表纳入 `script/xinfra.sh seed` | `AC-D2` | **已关闭** — `f6cedd0` 新增幂等 `seed_edge_database()`，双跑验证 95 表 + `sconnect-edge-1` `200 UP` |
| 3 | `IEEE_30 AC` 1e-6 基线口径复验与收敛稳定 | `AC-D3` | **已关闭** — Sprint 3 双副本实测 IEEE 14/30/118 潮流与 EC1 `E-2`（`totalLossMw=13.393272±1e-4`）全绿 |
| 4 | 轨道脚本与 `smoke.sh` 契约对齐 | `AC-D4` | **已关闭** — `b439be7`、`b40afdd`，EC1 `E-1~E-14` 连续 3 次 73/73 PASS（0 FAIL / 0 SKIP） |
| 5 | `core`/`edge` 内存水位压测零 OOM | `AC-D5` | **已关闭** — 全栈压测与 3 轮 HA 强杀后 `docker-stats-444-final.log` 全容器 `OOMKilled=false` |

---

**最终 GA 封板结论**：SConnect 电力仿真融合平台 **`sconnect-4.4.4`（GA）** 已完成全部 3 个 Sprint（18/18 PBI、37/37 UC 路径、972 条全局唯一测试用例、324 个 1:1 单元测试、JaCoCo 行覆盖 85.78%、三枚固定 Digest 镜像、EC1 `E-1~E-14` 连续 3 次零失败零跳过全绿、HA 3 轮自愈 MTTR ≤ 9.36s、503 熔断降级与恢复、全维度安全与开源合规审计、遗留缺陷清零，McCall 加权均分 **4.70**），正式批准在 `main` 合并后打不可变 GA 标签 **`rc-4.4.4`** 与 **`4.4.4`**，完成整个项目封板交付。

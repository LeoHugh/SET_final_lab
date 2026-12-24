# Sprint 2（4.4.3）基线与封板报告

> 基线版本：`sconnect-4.4.3`（Tag：`rc-4.4.3` / `4.4.3`）｜基线来源：Sprint 1 封板 `4.4.2`（`rc-4.4.2`）｜封板日期：2026-12-24｜负责人：`scrum-master`
> 封板结论：**Conditional GO（允许封板）**。EC1（`E-1 ~ E-10`）连续 3 次全绿通过（`RC=0`，`0 FAIL / 0 SKIP`，8s / 7s / 8s ≤ 180s），308/308 单元测试全绿，`productservices` JaCoCo 行覆盖率 **85.14%**，N-1 40 故障 P95 = **4.822–5.552 s ≤ 8 s**，遗留 Blocker = 0、遗留 Critical = 0；1 条 Minor 缺陷（`BUG-SIM-0013`）及若干测试脚本/跨平台对齐项以明确挂账单交接 Sprint 3（`4.4.4`）。本封板全程基于真实命令、退出码与归档日志，无人工签表栏位。
> 详细三级度量分析与 McCall 评分见 `reports/sprint2/Sprint2_阶段报告.md`；全属性缺陷台账见 `reports/sprint2/defects-sprint2.md`。

## 1. 封板基线范围与结论

| 项 | 内容 |
| --- | --- |
| 基线版本 | `4.4.3`（Sprint 2 交付版本；版本链 `4.4.1` → `4.4.2` → `4.4.3` → `4.4.4`） |
| 覆盖 PBI | **PBI-07 ~ PBI-12**（自定义模型安全上传与反 XXE / SHA-256、潮流工况 `adjustments` 重算、N-1 批量预想故障扫描与 `VariantManager` 复用、SLD/NAD SVG 可视化与零 XSS 消毒 + ECharts、真实 SConnect 平台告警 1:1 联动、任务多维检索 + 取消 + 60s 超时兜底） |
| 准入前置 | 依赖 Sprint 1 封板基线 `4.4.2`（`rc-4.4.2`）与 Stage 2 TDD 门禁 **`GO`**（`reports/sprint2/stage2-tdd-gate.md`，新增 402 条 TC / 累计 722 条全局唯一，`Gap = 0`） |
| 准出判定 | **EC1：PASS**（3/3，`RC=0`，`0 FAIL / 0 SKIP`，8s / 7s / 8s）；**EC2：Conditional GO** |
| 遗留缺陷 | **Blocker = 0、Critical = 0**；5 条缺陷中 4 条 `VERIFIED / FIXED`（含 Sprint 1 挂账 #2 `sconnect-edge-1`），遗留 1 条 Minor/P2（`BUG-SIM-0013`） |
| McCall 加权均分 | **4.40**（11 因子，权重和 1.00，较 Sprint 1 `4.09` 提升 +0.31） |

## 2. 代码与测试交付清单

### 2.1 代码交付（4 个纵向切片 + Stage 4 缺陷修复，全部 `--no-ff` 合入 `main`）

| 模块 / 路径 | 关键合并提交 | 交付内容 | 边界约束核验 |
| --- | --- | --- | --- |
| `deliverable/productservices/src` | `a155d63`、`a1645b5`、`22f8c0d`、`ceda5de`、`4971308` | 版本升级 `4.4.3`；`MatpowerMFileParser`、`NetworkModelLoader`（XIIDM/IEEE_CDF/MATPOWER + 统一反 XXE + JAXP 加固 SAX）、`ModelValidationService` + `POST /internal/simulation/v1/models/validate`；`loadScale` 先行 + `adjustments` 覆写；`PowSyBlSecurityAnalysisSolver`（`VariantManager` 单次解析复用、辐射孤岛 `ISLANDED`、`NON_CONVERGED` `iterationCount=null`、§8.4 越限分级）；`PowSyBlDiagramGenerator`（SLD + 无 `<foreignObject>` 纯 SVG NAD + 服务端 4 类零 XSS 守卫 + Linux DejaVu 无头字体）；`POST /internal/simulation/v1/tasks/{taskId}/cancel` + 工作线程中断 + 60s 超时与启动参数 `[1, 3600]` 校验 | 未建多余嵌套目录；零 Postgres/Cassandra/Groovy 依赖；1:1 单测全在模块顶层 `test/` |
| `deliverable/core/src` | `a155d63`、`a1645b5`、`22f8c0d`、`ad9bdb5`、`4971308`、`d9de352` | `POST /api/simulation/models`（P2→P4 顺序校验 + 50 MB `PayloadSizeFilter` 放宽 + SHA-256 校验）；`adjustments` 与 N-1 参数校验；`GET /api/simulation/tasks/{taskId}/diagram`（`image/svg+xml; charset=UTF-8`）；`SC_SIM_ALERT_STUB=false` 真实 SConnect `Alarm` 入库（先于 `SUCCEEDED` 落库消除竞态，`type="SIMULATION_VIOLATION:{taskId}:{violationId}"`）；7 参数任务检索、`POST .../cancel`（`202 CANCELLED` / `409 SIM-409-001`）、60s Saga 兜底清扫 | 主库写操作仅经 `core/dao`；`core` 零 PowSyBl 直接依赖；`deliverable/connectivity/` 较 `4.4.1` 零改动 |
| `deliverable/webconsole/src` | `22f8c0d` | `DOMPurify` 零 XSS SVG 渲染器 + `@vben/plugins/echarts` 电压/负载率图表；模型上传、工况 `adjustments`、N-1 故障选择、任务取消与本地 JSON/SVG 导出 | 仅代理 `/api` 与 `/api/ws` 至 `core`，无旁路直连；`typecheck` 0 错、`vite build` PASS |
| `script/deploy/env/` | `e2042a1`、`d9de352`、`36ddfa7` | 7 项 Sprint 2 功能开关翻转 + 4 项保持不变；`core.env` 放宽 `/api/simulation/models=52428800` | 全栈容器固定 `4.4.3` Tag，禁用 `:latest` |

### 2.2 测试交付

| 测试资产 | 位置 | 规模 / 结果 |
| --- | --- | --- |
| 单元测试（1:1） | 模块顶层 `test/`（`productservices`、`core`） | `productservices` **108/108 PASS**、`core` **200/200 PASS**，合计 **308/308 PASS**；`productservices` JaCoCo 行覆盖 **85.14%**、指令 **85.91%**、分支 **71.46%**、方法 **91.94%** |
| 集成测试（轨道 A） | `tests/qa-suite/integration/` | 新增 297 条 TC（`TC-SIMINT-228..524`）+ 19 个夹具与 `manifest.json`（含 `synthetic-200.xiidm`）；`A-S2-1`(11/11)、`A-S2-2`(9/9)、`A-S2-3`(4/4)、`A-S2-13`(10/10)、`A-S2-15`(11/11)、`A-S2-17`(3/3) 全绿；API P95 = 5.2–17.4 ms |
| SConnect 回归与 EC1（轨道 B） | `tests/qa-suite/regression-sconnect/`、`tests/qa-suite/ec1/` | 新增 57 条 TC（`TC-REGA-032..057` + `TC-EC1-018..048`）；`ec1/smoke.sh` 升级至 `E-1 ~ E-10` 并连续 3 次 **`RC=0`**（`0 FAIL / 0 SKIP`，8s / 7s / 8s）；`scenarios.py alarm` **`exit 0`**；`sconnect-edge-1` **`200 UP`**（`sconnect_edge` 95 表含 `public.queue`） |
| PowSyBl 回归（轨道 C） | `tests/qa-suite/regression-powsybl/` | 新增 48 条 TC（`TC-REGB-046..093`）+ IEEE 30 40 故障集与孤岛集 + `verify_sprint2.py`；`C-S2-1`(9/9)、`C-S2-3`(10/10) 全绿；N-1 40 故障 P95 = **4.822–5.552 s ≤ 8 s**、单故障增量 = **108.17–114.05 ms ≤ 150 ms**；SLD/NAD 零 XSS 10/10 + 双跑 SHA-256 一致；§8.4 分级 175/175 一致 |
| 红灯先行与 Stage 2 审计 | `reports/sprint2/red-light/`、`reports/sprint2/stage2-tdd-gate.md` | 8 份夹具/红灯日志（4× `exit 0` + 4× `exit 1`）先于 Stage 3 落盘；累计 722 条全局唯一 TC，`Gap = 0` |

## 3. 镜像交付（4.4.3，全量带完整 Digest）

| 镜像 | 镜像短 ID | 完整 `sha256` Digest | 体积 | 构建时间 | 用途 |
| --- | --- | --- | --- | --- | --- |
| `sconnect/app:4.4.3` | `4b681eeee88b` | `sha256:4b681eeee88bd833ad952c2eb6ba012d39f47a073af8d18b4804fc88c21e157c` | 5.23 GB | 2026-12-24 15:10:33 +0800 | `core` + `connectivity` + `edgeruntime` + `report` + `integration-executor`（Java 25 JRE） |
| `sconnect/simulation:4.4.3` | `6e12316ef272` | `sha256:6e12316ef2721a42c31e0b26070fd658fdf2642746fb6e4ea3456a9807157f8e` | 609 MB | 2026-12-24 14:53:58 +0800 | `simulation-service`（PowSyBl 7.5.0 + OpenLoadFlow 3.0.2 + KLU + DejaVu 无头字体） |
| `sconnect/webconsole:4.4.3` | `dc914d6570c3` | `sha256:dc914d6570c3cbdccb822b65392af1bbb2cd2b001237d73215e22e5b81d76d37` | 137 MB | 2026-12-24 13:54:39 +0800 | 前端门户（`VITE_PORT=28100`，含 DOMPurify + ECharts） |

> 证据来源：`reports/sprint2/stage4-logs/docker-stats-final.log`。

## 4. 冻结开关与 features 快照（4.4.3）

### 4.1 11 项冻结开关（实测 11/11 与目标值一致，见 `track-a-flags-final.log`）

| # | 开关 | 4.4.2 基线值 | **4.4.3 冻结值（本次变更）** | Sprint 3（`4.4.4`）目标值 |
| --- | --- | --- | --- | --- |
| 1 | `SC_SIM_CUSTOM_MODEL_ENABLED` | `false` | **`true`**（翻转） | `true` |
| 2 | `SC_SIM_ADJUSTMENTS_ENABLED` | `false` | **`true`**（翻转） | `true` |
| 3 | `SC_SIM_N1_ENABLED` | `false` | **`true`**（翻转） | `true` |
| 4 | `SC_SIM_DIAGRAM_ENABLED` | `false` | **`true`**（翻转） | `true` |
| 5 | `SC_SIM_CANCEL_ENABLED` | `false` | **`true`**（翻转） | `true` |
| 6 | `SC_SIM_TIMEOUT_ENABLED` | `false` | **`true`**（翻转） | `true` |
| 7 | `SC_SIM_ALERT_STUB` | `true` | **`false`**（翻转，切换真实平台告警） | `false` |
| 8 | `SC_SIM_RATE_LIMIT_ENABLED` | `false` | `false`（保持） | **`true`**（Sprint 3 PBI-14 限流 429） |
| 9 | `SC_SIM_MAX_CONCURRENT` | `2` | `2`（保持） | 按双副本压测基线配置（支持动态调整） |
| 10 | `SC_SIM_QUEUE_CAPACITY` | `10` | `10`（保持） | 按限流压测基线配置 |
| 11 | `SC_SIM_TASK_TIMEOUT_SECONDS` | `60` | `60`（保持） | `60` |

### 4.2 5 项 features（`GET /internal/simulation/v1/engine` 实测快照，`engine-probe-final.log`）

| # | 字段 | 4.4.3 实测值 | 对应能力 |
| --- | --- | --- | --- |
| 1 | `serviceVersion` / `powsyblVersion` / `solverVersion` / `jvmVersion` | `4.4.3` / `7.5.0` / `3.0.2` / `25` | 引擎版本锁死 |
| 2 | `features.customModelUpload` | **`true`** | PBI-07 自定义模型上传（XIIDM / IEEE_CDF / MATPOWER） |
| 3 | `features.loadFlow` | **`true`** | AC/DC 潮流 + PBI-08 `adjustments` 工况重算 |
| 4 | `features.n1SecurityAnalysis` | **`true`** | PBI-09 N-1 预想故障扫描 |
| 5 | `features.diagram` | **`true`** | PBI-10 SLD/NAD SVG 生成与消毒展示 |
| 6 | `features.cancel` | **`true`** | PBI-12 任务取消与超时治理 |

## 5. 已验证门禁命令与证据索引

| 门禁 / 验证项 | 命令 / 方式 | 退出码 / 结果 | 证据路径 |
| --- | --- | --- | --- |
| Stage 2 TDD 门禁 | `stage2-tdd-audit.py` + 4×夹具 + 4×红灯 | `GO`（722 TC，Gap=0，4×exit 0 + 4×exit 1） | `reports/sprint2/stage2-tdd-gate.md`、`reports/sprint2/red-light/` |
| 单元测试（`productservices` + `core`） | `mvn -o test` | `108/108` + `200/200` = **308/308 PASS** | `reports/sprint2/build-logs/jacoco-simulation.csv` |
| JaCoCo 覆盖率实算 | `mvn -o jacoco:report` + CSV 汇总 | 行 **85.14%** / 指令 **85.91%** / 分支 **71.46%** / 方法 **91.94%** | `reports/sprint2/build-logs/jacoco-simulation.csv` |
| 引擎自检与 KLU | `curl /actuator/health` + `/internal/simulation/v1/engine` | `RC=0`，`klu=UP`，`4.4.3`，5 features 全 `true` | `reports/sprint2/stage4-logs/engine-probe-final.log` |
| **EC1 准入冒烟（连续 3 次）** | `bash tests/qa-suite/ec1/smoke.sh`（`sconnect_net` 全链路） | **`RC=0` × 3**，`0 FAIL / 0 SKIP`，**8s / 7s / 8s ≤ 180s** | `reports/sprint2/stage4-logs/ec1-smoke-final-1..3.log` |
| 11 项开关核验 | `run-sprint2.sh --group A-S2-15` | `ok=11 fail=0`（7 翻转 + 4 保持全匹配） | `reports/sprint2/stage4-logs/track-a-flags-final.log` |
| 边缘节点与独立库核验 | `curl :28290/actuator/health` + `psql sconnect_edge` | `{"status":"UP"}`，`public_tables=95`，`has_queue=t` | `reports/sprint2/stage4-logs/edge-verify-final.log` |
| 轨道 A 集成与 API P95 | `run-sprint2.sh --group A-S2-1..16` / `A-S2-17` | `A-S2-1/2/3/13/15/17` 全绿；API P95 = 5.2–17.4 ms | `reports/sprint2/stage4-logs/track-a-final.log`、`track-a-perf.log` |
| 轨道 B 告警零回归 | `scenarios.py alarm`（由 `run-sprint2.sh` 触发） | `exit 0`（原设备告警链路零回归） | `reports/sprint2/stage4-logs/track-b-final.log` |
| 轨道 C N-1 与 SVG 回归 | `run-sprint2.sh --group C-S2-1..7` | `C-S2-1`(9/9)、`C-S2-3`(10/10) 全绿；N-1 P95 = 5.552s（Round 1 4.822s），单故障 108.17ms；SLD/NAD 零 XSS 10/10 | `reports/sprint2/stage4-logs/track-c-final.log`、`track-c-round1.log` |
| 资源水位与镜像摘要 | `docker stats --no-stream` + `docker images --digests` | `simulation-service` 363.1 MiB / 1.5 GiB（23.64%）；21 容器全栈运行正常 | `reports/sprint2/stage4-logs/docker-stats-final.log` |
| 缺陷与度量归档 | 缺陷台账 + `metrics.json` | 4/5 关闭，Blocker=0 / Critical=0；37 轮次，USD 1.308905 | `reports/sprint2/defects-sprint2.md`、`reports/sprint2/metrics.json` |

## 6. 进入 Sprint 3（`4.4.4`）的交接清单与挂账项

### 6.1 交接清单（Sprint 3 目标：`4.4.4`，PBI-13 ~ PBI-18）

| # | 交接项 | 内容 | 承接方 | 验收方式 |
| --- | --- | --- | --- | --- |
| 1 | 基线版本 | 从 `4.4.3` / `rc-4.4.3` 起算，目标 `4.4.4`（收官交付版） | 全角色 | 不可变 Tag 链 `4.4.1 → 4.4.2 → 4.4.3 → 4.4.4` |
| 2 | Sprint 3 范围 | PBI-13（角色授予/撤销与跨租户权限管理 UC-08）、PBI-14（并发上限/队列与限流 `429 SIM-429-001`、`SC_SIM_RATE_LIMIT_ENABLED=true` UC-09）、PBI-15（双副本 HA 强杀恢复 MTTR ≤30s 与熔断降级 UC-10）、PBI-16~18（全链路压测、安全审计与最终发布封板） | `ba` + `dev` + 三轨测试 | Stage 1 冻结 `sprint3-backlog.md`，Stage 2 TDD 门禁 `GO` |
| 3 | 既有能力回归底线 | `4.4.1` 原功能 + `4.4.2` 基础潮流 + `4.4.3` 上传/工况/N-1/SVG/真实告警/取消超时全部累积回归 | `tester-reg-a` / `tester-reg-b` | EC1 3/3 `RC=0` + `connectivity` 零修改 |
| 4 | 效率工具链基线 | 同角色热容器复用 + 切换即销毁、`sconnect_net` 容器内执行 QA、`mvn -pl <module>` 增量构建 | 全角色 | 保持零并发、高隔离、低容器开销 |

### 6.2 挂账项（Sprint 2 遗留，Sprint 3 优先清零）

| # | 挂账项 | 事实依据 | 责任方 | 关闭判定 |
| --- | --- | --- | --- | --- |
| 1 | **`BUG-SIM-0013`（Minor/P2）**：N-1 空/缺/重复 `contingencies` 返回 `SIM-400-001` 而非 `SIM-400-005` | `defects-sprint2.md`；`track-a-final.log` `A-S2-5` | `dev` + `tester-int` | 统一映射 `INVALID_CONTINGENCY_SET (SIM-400-005)` 并复测 `A-S2-5` 5/5 PASS |
| 2 | `sconnect_edge` 建表纳入 `script/xinfra.sh seed` | 本 Sprint 已通过官方 DDL 验证 95 表 + `200 UP`（`BUG-SIM-0011` 关闭），但干净卷重建仍需脚本自动执行 | `dev` | `xinfra.sh reset --up --seed && xcontainers.sh up` 一键拉起 `sconnect-edge-1` `200 UP` |
| 3 | `IEEE_30 AC` 无功基线快照与 `tolerance=1e-6` 口径统一（承接 Sprint 1 挂账 #1） | `track-c-final.log` `C-S2-4` 16 条无功微差（`DC` 0 偏差、`IEEE_14 AC` 0 偏差） | `dev` + `tester-reg-b` | 统一 `1e-6` 口径重建快照后 `C-S2-4` 0 偏差 |
| 4 | 轨道 A/B/C 脚本细节与双租户自动化补齐 | `track-a-final.log`（`submit_task` 默认 `mode:"AC"`、子 shell `$CODE`）、`track-b-final.log`（`admin@sconnect.org` 凭据对接与容器内 `psql`）、`C-S2-6` Windows 宿主机 SVG 样本比对 | `tester-int` / `tester-reg-a` / `tester-reg-b` | Sprint 3 累积回归中全组 `exit 0` |
| 5 | `core`（89.6%）与 `edge`（92.6%）内存水位观察 | `docker-stats-final.log` | `dev` + `scrum-master` | Sprint 3 双副本 HA 与并发压测期间全程零 OOM |

**封板结论**：`sconnect-4.4.3`（Tag：`rc-4.4.3` / `4.4.3`）三镜像（含完整 `sha256` Digest）、6/6 PBI 代码与 308 个 1:1 单元测试、722 条全局唯一测试用例、11 项冻结开关与 5 项 `features=true` 快照、连续 3 次全绿零跳过 EC1 证据及全属性缺陷台账均已完整归档，遗留 Blocker = 0 / Critical = 0，满足 **Conditional GO** 封板条件，正式进入 Sprint 3（`4.4.4`）。

# Sprint 3（4.4.4）Backlog 与验收清单冻结

> 文档位置：`docs/02-requirements/sprint3-backlog.md`
> 版本：`v1.0`（Sprint 3 收官迭代可执行输入冻结，2026-12-24）
> 交付基线：`sconnect-4.4.3` → `sconnect-4.4.4`（最终生产级交付，**零 Stub / 零 Mock**）；分支 `feature/sprint3-plan`（宿主机切分，容器内不执行 git）
> 上游冻结依据：
> - `AGENTS.md`（构建基线、写入边界、测试先行闭环、诚实红线）
> - `docs/02-requirements/Product Backlog 与 Use Case 模型.md`（PBI-13 ~ PBI-18、UC-01 ~ UC-10、NFR-01 ~ NFR-06）
> - `docs/02-requirements/团队共享术语与接口契约基线.md` `v1.0`（重点 §2、§5、§6、§7、§8、§9、§10.1、§10.5、§11）
> - `docs/02-requirements/contracts/openapi-simulation.v1.json`（OpenAPI 3.0.3 / `1.0.0`，12 paths / 15 operations，`POST /api/simulation/tasks` 已声明 `429` 与 `503`）
> - `docs/02-requirements/contracts/asyncapi-simulation.v1.json`（AsyncAPI 2.6.0 / `1.0.0`，4 channels）
> - `docs/02-requirements/contracts/simulation-flags.defaults.env`（11 项默认值；Sprint 3 注释已冻结"`RATE_LIMIT = true`"）
> - `docs/04-baseline/Sprint2_基线与封板报告.md`（`4.4.3` 封板基线、§4 开关快照、§6.1 交接清单、§6.2 五条挂账项）
> - `docs/01-architecture/融合架构图.md`（§6.2 运维监控与故障降级链路、§9.1 单机 Docker 双副本 HA、§6.2 degraded mode 豁免说明）
> - `docs/03-process/流程与配置管理手册.md`（表 2 EC1/EC2、表 3 镜像命名、表 5 降级豁免、§6）
> - `templates/交付与度量模板集.md`（第 1 节 7 列用例表、第 2 节 UC×TC 矩阵、第 3 节缺陷单、第 4 节三级报告）
> - `docs/02-requirements/sprint2-backlog.md`（结构与严格程度参照）
> 范围约束：本文件是 Sprint 3 唯一新增的冻结输入，**不修改**任何 `v1.0` 契约文件、夹具、Product Backlog、Sprint 1/2 backlog 或其他文档；与契约基线冲突时以契约基线 `v1.0` 为唯一裁决。
> 状态声明：本文件只冻结"可执行输入基准"，不含任何已执行测试结论；门禁放行一律以真实命令、退出码与归档日志（`reports/sprint3/`、`docs/04-baseline/`）为准。

---

## 0. 硬约束速查（与契约基线逐字一致）

| 项 | 冻结值 | 依据 |
| --- | --- | --- |
| 目标版本 / Sprint | `4.4.4` / Sprint 3（PBI-13 ~ PBI-18，收官迭代） | Product Backlog §5.2、§6 |
| 镜像 Tag | `sconnect/app:4.4.4`、`sconnect/simulation:4.4.4`、`sconnect/webconsole:4.4.4`（禁用 `latest`；不可变 Tag 链 `4.4.1 → 4.4.2 → 4.4.3 → 4.4.4`） | 手册表 3、Sprint2_基线与封板报告 §3/§6.1 |
| 仿真服务 | 服务名 / Compose 名 `simulation-service`；Maven `artifactId=simulation`；代码落 `deliverable/productservices/src/pom.xml`；**禁止**新建 `deliverable/productservices/simulation-service/`；双副本容器名 `simulation-service-1`、`simulation-service-2` | AGENTS.md §1、契约 §1.3/§3、融合架构图 §9.1 |
| 前端端口 | `VITE_PORT=28100`（`deliverable/webconsole/src/apps/console/.env.development`） | AGENTS.md §1、手册 §6 |
| core 端口 | 本地 dev `http://localhost:28180`；容器 demo `http://localhost:28280` | openapi-simulation.v1.json `servers` |
| 仿真服务端口 | 仅 Docker 内网可达，dev 进程 `:28193`；不配置 Nginx 路由、不对外暴露业务端点 | 契约 §7.1、融合架构图 §9.1 |
| 边缘库端口 | `sconnect-edge-1` `:28290/actuator/health` 与 `sconnect_edge` 库（95 表含 `public.queue`） | Sprint2_基线与封板报告 §5 |
| Kafka | `sim.task.req`（消费组 `simulation-service`，**双副本同组**，分区数 ≥ 2）、`sim.task.res`（消费组 `core-simulation-result`）；Key = `taskId`；`schemaVersion="1.0"`；单条 < 1 MB | 契约 §6.7、融合架构图 §9.1 |
| 用户侧 / 内部基路径 | `/api/simulation/**`（仅 `core`，JWT + 租户） / `/internal/simulation/v1/**`（仅内网，`X-Internal-Token`）；运维与治理沿用 `/api/admin/**` 平台既有能力 | 契约 §7.1、§7.2 说明、§7.4 |
| 角色枚举 | `SIMULATION_ENGINEER`、`TENANT_ADMIN`、`SYS_ADMIN`、`CUSTOMER_USER`、内部参与者 `RuleEngine` | 契约 §2 |
| 状态枚举 | `PENDING`、`RUNNING`、`SUCCEEDED`、`FAILED`、`TIMEOUT`、`CANCELLED`（终态不可回退，仅 `core` 写主库并推 WS） | 契约 §5.1 |
| 任务类型 / 模型来源 / 图形类型 | `LOAD_FLOW` + `N1_SECURITY_ANALYSIS`；`BUILT_IN` + `UPLOAD`；`DiagramType` = `SLD` / `NAD` | 契约 §5.2、§10.4 |
| 错误码族（19 个，逐字冻结） | `SIM-400-001`、`SIM-400-002`、`SIM-400-003`、`SIM-400-004`、`SIM-400-005`、`SIM-401-001`、`SIM-403-001`、`SIM-403-002`、`SIM-404-001`、`SIM-404-002`、`SIM-404-003`、`SIM-408-001`、`SIM-409-001`、`SIM-422-001`、`SIM-429-001`、`SIM-500-001`、`SIM-501-001`、`SIM-503-001`、`SIM-503-002` | 契约 §9.2、OpenAPI `SimulationErrorCode` |
| Sprint 3 可达错误码 | **19 / 19 全部可达**（含 `SIM-429-001` 与 `SIM-503-001`）；`SIM-501-001` 仅作为"开关为 `false` 的部署覆盖"兜底分支保留，生产配置下不得命中 | 契约 §9.2、§10.5 |
| 共享存储路径 | 模型 `simulation/models/{tenantId}/{modelId}/model.{xiidm\|cdf\|m}`；结果 `simulation/results/{taskId}/result.json`；图形 `simulation/results/{taskId}/diagram-sld.svg`、`simulation/results/{taskId}/diagram-nad.svg` | 契约 §8.1 |
| 代码 / 测试位置 | 所有测试位于模块顶层 `test/`，**仓库不存在 `src/test/`**；QA 资产落 `tests/qa-suite/`（三轨目录） | AGENTS.md §1 |
| 依赖锁定 | `powsybl-core` / `iidm-api` / `iidm-impl` `7.5.0`、`powsybl-open-loadflow` `3.0.2`、`powsybl-math-native` `1.5.0`、`powsybl-single-line-diagram-core` `5.7.0`；JVM 25 | Sprint0_基线与封板报告 区块 2、Sprint2_基线与封板报告 §2.1 |
| 每副本资源上限 | `simulation-service-1/2` 各 `cpus ≤ 2`、`mem_limit ≤ 1.5 GB`（NFR-02） | 契约 NFR-02、融合架构图 §9.1 |
| 禁止项（Sprint 3 复核） | 修改 `deliverable/connectivity/`；改变 `deliverable/edgeruntime/` 既有行为；`simulation-service` 直连 PostgreSQL/Cassandra；启用 PowSyBl Groovy 脚本；Nginx 旁路 `core`；N-1 循环内重复解析模型文件或新建 `Network` 大对象；SVG 未经 `DOMPurify` 渲染；仓库内新建 `src/test/`；任何 Stub/Mock 求解或 Mock 告警路径留存 | AGENTS.md §1、契约 §3、§4、§10.5、NFR-04、NFR-05 |

**Sprint 3 新增硬约束（本文件冻结，逐条可验证）：**

1. **零 Stub / 零 Mock**：`SC_SIM_ALERT_STUB=false`、`SC_SIM_RATE_LIMIT_ENABLED=true`，11 项开关为 §3.1 终值；告警来自平台 `Alarm` 真实落库，求解为真实 PowSyBl + OpenLoadFlow；`501` 分支仅由开关 `false` 的测试侧 overlay 验证，生产配置命中 `501` 即为缺陷。单元测试允许对 Kafka/共享存储/PowSyBl 使用测试替身，集成/契约/回归用例必须使用真实组件（契约 §10.5）。
2. **双副本对等**：`simulation-service-1` 与 `simulation-service-2` 同镜像、同开关、同并发配置、同消费者组、同共享卷；不得存在"仅单副本可用"的逻辑分支；任务状态与结果仅经 Kafka + 共享存储 + `core` 主库流转，进程内无跨副本共享状态依赖。
3. **限流双层且可观测**：受理端由 `core` 按在飞任务数（`PENDING` + `RUNNING`）与系统容量判定并返回 `429` + `SIM-429-001`；执行端由 `simulation-service` 有界队列与求解线程上限兜底，满队列时上报终态 `FAILED` + `error.code="SIM-429-001"` + `error.reason="QUEUE_FULL"` + `retryable=true`。**禁止**静默丢弃任务或让任务无限停留 `PENDING`（契约 §9.2 硬约束）。
4. **降级豁免边界**（手册表 5、融合架构图 §6.2）：全部副本不可用时仅仿真子系统由 `core` 熔断快速失败并返回 `503` + `SIM-503-001`；**不得**写主库、不得伪造求解成功、不得擅改既有任务终态；`connectivity`/`edgeruntime` 与主业务链路零受阻。
5. **不新增契约面**：不新增 `/api/simulation/**` 端点、不新增枚举、不新增错误码、不改既有字段名；运维与治理沿用 `/api/admin/**` 与 Actuator；运维/治理错误响应复用契约 §9.1 的 `simulationErrorCode` 兼容扩展字段（`401`→`SIM-401-001`、`403` 角色不允许→`SIM-403-001`、跨租户→`SIM-403-002`）；被观测的指标族名为 Micrometer 标准名（`jvm_memory_used_bytes`、`executor_active_threads`、`executor_queued_tasks`），`name` 标签取值由 `dev` 在 `reports/sprint3/` 登记。
6. **并发参数取值域（Sprint 3 冻结）**：`SC_SIM_MAX_CONCURRENT` 整数 `[1, 8]`（基线 `2`）、`SC_SIM_QUEUE_CAPACITY` 整数 `[1, 50]`（基线 `10`）、`SC_SIM_TASK_TIMEOUT_SECONDS` 整数 `[1, 3600]`（基线 `60`，沿用 Sprint 2 冻结）；三者**每副本生效**，越界或非整数时进程启动期校验失败（容器非 `0` 退出或 `/actuator/health=DOWN` 并输出原因）。
7. **无人工确认环节**：Sprint 3 不设人工签表/审批栏位，全部门禁以真实命令、退出码与归档日志为放行依据。

---

## 1. Sprint 3 目标、版本范围与 4 个纵向切片

### 1.1 Sprint 3（`4.4.4`）目标与版本范围

在 `sconnect-4.4.3` 基础上交付**最终生产级版本**：运维监控与角色治理、并发限流与优雅降级、单机 Docker 双副本高可用、性能与安全全面加固、全量回归与交付封板；**零 Stub / 零 Mock**，全部真实组件在单机 Docker Compose 下端到端实测，并保持 `4.4.1` + `4.4.2` + `4.4.3` 累积零退化。

1. **运维（Ops）与角色治理**：运维聚合面板逐副本展示 `simulation-service-1/2` 的健康、活跃线程、队列深度、P95 求解耗时、JVM 堆内存；`SIMULATION_ENGINEER` 的授予/撤销/租户归属调整即时生效并 100% 落审计（UC-08 MF/AF1/AF2、UC-09 MF/AF2）。
2. **并发限流与优雅降级**：`SC_SIM_RATE_LIMIT_ENABLED` 翻转 `true`，双副本下系统容量 = `2 × (2 + 10) = 24`；超限 `429` + `SIM-429-001`、限流 429 零 OOM；全部副本不可用时 `503` + `SIM-503-001` 快速失败且主业务 100% 正常（UC-09 AF1、UC-10 AF1、UC-05 AF3）。
3. **单机 Docker 双副本 HA**：`docker compose` 一键拉起 `simulation-service-1/2`，强杀单副本由存活副本经 Kafka 消费者组接管，**MTTR ≤ 30 s**，新任务成功率 100%（UC-10 MF/AF2）。
4. **性能与反模式清零**：NFR-01/02 达标；静态扫描 Blocker/Critical = 0；循环内模型解析/`new Network` 命中 = 0；压测与 HA 演练全程零 OOM。
5. **安全加固与审计闭环**：SQLi / XSS / XXE / RBAC 四类动态测试通过，令牌篡改与日志安全核验通过，无高危/中危未闭环问题，审计覆盖率 100%，开源依赖许可登记完整。
6. **最终全量回归与交付封板**：三轨全量回归 100%、EC1 连续 3 次 `exit 0`、干净环境一键复现、三镜像 `4.4.4`（含 Digest）、GA 封板报告。

**同轮清零 Sprint 2 封板报告 §6.2 全部 5 条挂账项（详见 §2.3）：**

| # | 挂账项 | 归属 AC |
| --- | --- | --- |
| 1 | `BUG-SIM-0013`（Minor/P2）：N-1 空/缺/重复 `contingencies` 应映射 `SIM-400-005` 而非 `SIM-400-001` | `AC-D1` |
| 2 | `sconnect_edge` 建表纳入 `script/xinfra.sh seed` | `AC-D2`、`AC-15-8` |
| 3 | `IEEE_30 AC` 无功基线快照与 `tolerance=1e-6` 口径统一 | `AC-D3` |
| 4 | 轨道 A/B/C 脚本口径对齐与双租户自动化 | `AC-D4`、`AC-18-9` |
| 5 | `core`（89.6%）与 `edge`（92.6%）内存水位观察 | `AC-D5`、`AC-14-5`、`AC-16-4` |

**`4.4.3` 基线事实（引用 `docs/04-baseline/Sprint2_基线与封板报告.md`，非本文件结论）**：`4.4.3` 308/308 单元测试全绿、`productservices` 行覆盖 85.14%、N-1 40 故障 P95 = 4.822–5.552 s ≤ 8 s、EC1 `E-1 ~ E-10` 3/3 `RC=0`（8s/7s/8s）、`simulation-service` 内存 363.1 MiB / 1.5 GiB（23.64%）、遗留 Blocker = 0 / Critical = 0、遗留 1 条 Minor（`BUG-SIM-0013`）。Sprint 3 的门禁值不得低于上述实测水平（回归口径）。

Sprint 3 **明确不**新增功能范围：不新增任务类型、不新增模型格式、不新增错误码/枚举、不改状态机、不改 `/api/simulation/**` 端点集合（PBI-13~18 为运维治理、资格限流、高可用、性能、安全与交付整合）。

### 1.2 四个纵向切片拆解表

| 切片 | 范围（PBI） | 主要交付物与落盘路径 | 上游依赖 | 完成定义（DoD） | 契约锚点 |
| --- | --- | --- | --- | --- | --- |
| **Slice 1 — Ops 与角色治理** | PBI-13 | `core`：`/api/admin/**` 下仿真运维聚合（逐副本 health/线程/队列/P95/堆）与仿真角色授予/撤销/租户调整 + 审计；`simulation-service`：`/actuator/prometheus` 指标族与 KLU 自检健康；`webconsole`：运维监控页（仅 `TENANT_ADMIN`/`SYS_ADMIN` 可见）+ 管理台角色治理入口 | `4.4.3` 封板基线；**双副本已编排**（Slice 3 前置可按单副本先行，双副本指标在 Slice 3 后复验） | 5 项指标逐副本可观测且与 Actuator 一致；授予/撤销 ≤ 5 s 或在下一请求生效；跨租户授权 `403` + `SIM-403-002` 并审计；`CUSTOMER_USER` 访问 `403` + `SIM-403-001` | 契约 §2、§7.2、§7.4 `engine`/Actuator、§9.1 |
| **Slice 2 — 限流与降级** | PBI-14 | `core`：受理端容量判定（在飞计数 vs 容量）→ `429` + `SIM-429-001`，全副本不可用熔断 → `503` + `SIM-503-001` + 审计/告警；`simulation-service`：有界队列 + 求解线程池、满队列 `SIM-429-001`/`QUEUE_FULL` 终态上报；`webconsole`：限流/降级提示与重试引导 | Slice 1（运维指标用于"429 零 OOM"观测）、`SC_SIM_RATE_LIMIT_ENABLED=true` | 在飞 24 时第 25 个合法提交 `429` + `SIM-429-001` 且 0 落库 0 消息；阶梯并发零 OOM；双副本全停时 `503` 快速失败且主业务 100% 正常 | 契约 §9.2 `SIM-429-001`/`SIM-503-001`、§10.1、§7.3 `POST /tasks`、§6.9 `reason` |
| **Slice 3 — 双副本 HA 与编排** | PBI-15 | `script/deploy/`：Compose 双副本（`simulation-service-1/2`）、healthcheck、`restart: always`、资源配额、`sim.task.req` 分区 ≥ 2；`core`：双副本取消路由与状态对账；`script/xinfra.sh seed`：`sconnect_edge` 自动建表（挂账项 2） | Slice 1/2（指标与限流在双副本口径下复验） | 强杀 1 副本 → 新任务成功率 100%、未确认任务接管；MTTR ≤ 30 s（3 次取最大）；恢复自动入组；干净卷一键拉起并 EC1 `exit 0` | 契约 §6.7、§7.4、§5.1、NFR-03、§10.5 |
| **Slice 4 — 性能、安全与封板** | PBI-16、PBI-17、PBI-18 | `reports/sprint3/`（压测样本与脚本、静态扫描、安全审计清单与记录、三级报告、`metrics.json`、缺陷台账）；三轨测试资产；`4.4.4` 三镜像与 Digest；`docs/04-baseline/Sprint3_基线与封板报告.md` | Slice 1~3 全量、挂账项 1/3/4 修复 | NFR-01/02/05 达标；四类安全测试通过且无高危/中危未闭环；全量回归 100%、EC1 3/3 `exit 0`、零 Mock、干净环境复现 | 契约全文 `v1.0`、NFR-01~06、手册表 2 |

### 1.3 切片依赖与串行顺序

| 顺序 | 步骤 | 责任角色 | 放行条件（可复查证据） |
| --- | --- | --- | --- |
| 1 | 本文件冻结（需求/验收输入） | `ba` | `docs/02-requirements/sprint3-backlog.md` 落盘且 §7 自检清单全过 |
| 2 | 三轨用例 + 失败红灯脚本落盘（先于实现） | `tester-int` / `tester-reg-a` / `tester-reg-b` | 7 列用例表、UC×TC 矩阵（37 条路径全 `Covered`）、红灯脚本在 `4.4.3` 基线上真实 `exit != 0`（`reports/sprint3/red-light/`） |
| 3 | Slice 1 → Slice 2 → Slice 3 → Slice 4 实现 + 模块顶层 `test/` 1:1 单测 | `dev` | 独立构建 `exit 0`；`core` 依赖树无 `powsybl`；单测与实现 1:1；`jacoco.csv` 归档 |
| 4 | 契约 Mapping 核对 | `scrum-master` | 实现端点/字段/枚举/错误码/开关与契约 `v1.0` 及本文件 §3 逐项对齐 |
| 5 | 三轨执行与缺陷提交 | `tester-*` | 失败用例落 `BUG-<模块>-<四位序号>` 缺陷单（模板第 3 节） |
| 6 | 缺陷修复 | `dev` | 缺陷单 `FIXED` 且复测 `VERIFIED` |
| 7 | EC1 冒烟 + Sprint 3 / GA 封板报告 | `scrum-master` | 命令 + 退出码 + 归档日志（`reports/sprint3/`、`docs/04-baseline/Sprint3_基线与封板报告.md`） |

---

## 2. PBI-13 ~ PBI-18 逐项映射与可观测验收标准（AC）

### 2.1 映射总表（Epic / 优先级 / UC 路径 / 契约锚点 / 枚举与错误码 / 目标 Sprint）

| PBI | Epic | 优先级 | UC 与具体 MF/AF 路径 | 冻结 OpenAPI / 通道锚点 | 关键枚举与错误码 | 目标 Sprint |
| --- | --- | --- | --- | --- | --- | --- |
| **PBI-13** | EPIC-04 | P0 | UC-08 **MF**（授予 `SIMULATION_ENGINEER` 与租户归属调整，即时生效）；UC-08 **AF1**（撤销后立即无法提交/查看）；UC-08 **AF2**（禁止跨租户授权并记安全审计）；UC-09 **MF**（逐副本健康/活跃线程/队列深度/P95/堆内存，按需调整并发上限与强制中止异常任务）；UC-09 **AF2**（健康检查连续失败标红告警并触发容器自动重启） | `/api/admin/**`（平台治理与运维，契约 §7.2 说明）；`GET /internal/simulation/v1/engine`；每副本 `GET /actuator/health`、`GET /actuator/prometheus`；`POST /api/simulation/tasks/{taskId}/cancel`（运维干预） | `SIM-401-001`、`SIM-403-001`、`SIM-403-002`、`SIM-404-002`、`SIM-409-001`；角色 `SIMULATION_ENGINEER`/`TENANT_ADMIN`/`SYS_ADMIN`/`CUSTOMER_USER` | Sprint 3 (`4.4.4`) |
| **PBI-14** | EPIC-04 | P0 | UC-09 **AF1**（并发超限 `429` 防 OOM）；UC-10 **AF1**（全副本不可用熔断降级、主业务 100% 正常）；UC-05 **AF3**（大批量 N-1 触发并发配额 → `429` 限流提示） | `POST /api/simulation/tasks`（OpenAPI 已声明 `429`/`503`）；`sim.task.res` 的 `error`（`code`/`reason`/`retryable`）；`GET /api/simulation/tasks/{taskId}/result` | `SIM-429-001`（`retryable=true`、`reason="QUEUE_FULL"`）、`SIM-503-001`、`SIM-408-001`、`SIM-409-001` | Sprint 3 (`4.4.4`) |
| **PBI-15** | EPIC-04 | P0 | UC-10 **MF**（强杀 1 副本，存活副本经 Kafka 消费组接管，MTTR ≤ 30 s，新任务成功率 100%）；UC-10 **AF2**（副本恢复后自动重新入组恢复服务） | `sim.task.req` 消费组 `simulation-service`（双成员）；`POST /internal/simulation/v1/tasks/{taskId}/cancel`；`GET /internal/simulation/v1/tasks/{taskId}/status`；`GET /api/simulation/tasks/{taskId}` | `SIM-503-001`、`SIM-408-001`、`SIM-409-001`、`SIM-404-002`；状态机 §5.1 全枚举 | Sprint 3 (`4.4.4`) |
| **PBI-16** | EPIC-04 | P0 | UC-02 **MF**（双副本异步闭环稳态）；UC-04 **MF**（潮流端到端时延基线）；UC-05 **MF**（N-1 时延与复用基线）；UC-09 **MF**（负载指标在压测下可观测） | 全文契约、§8 结果文件、Actuator 指标、NFR-01/02/05 | 全部错误码与状态枚举（压测期间 `429`/`408` 可达） | Sprint 3 (`4.4.4`) |
| **PBI-17** | EPIC-04 | P0 | UC-01 **MF/AF1/AF2/AF3**（鉴权、菜单、令牌篡改、跨租户）；UC-03 **MF/AF1/AF2**（上传安全）；UC-06 **AF1**（SVG 零 XSS）；UC-09 **AF1**（压力下限流保护） | 契约 §9、§7.2、§8.4、SVG/XXE 规则 | `SIM-400-003`、`SIM-400-001`、`SIM-400-002`、`SIM-401-001`、`SIM-403-001`、`SIM-403-002`、`SIM-429-001` | Sprint 3 (`4.4.4`) |
| **PBI-18** | EPIC-04 | P0 | UC-01–UC-10 全部 MF/AF（最终全量回归基线） | 全文契约 `v1.0` + 本文件 §3/§4/§6 | 全部枚举 / 错误码 / 响应结构 / 11 项开关终值 | Sprint 3 (`4.4.4`) |

### 2.2 逐 PBI 可观测验收标准（Sprint 3 门禁口径）

> 本节 AC 均可由黑盒观察（HTTP 状态码 / 响应字段 / 容器状态与资源 / Kafka 报文 / 共享存储文件 / 平台 `Alarm` 与审计记录 / Actuator 指标 / 结构化日志 / 命令退出码）判定；浮点断言沿用 `1e-4` 容差（绝对或相对），整数字段精确相等；时间以 ISO-8601 UTC 记录，耗时以 `durationMs`（非负整数毫秒）记录。

**PBI-13（运维监控面板与 Actuator 指标接入 + 角色账号治理）**

- **AC-13-1 治理入口鉴权与错误码（UC-08 MF/AF2 入口）**：`SIMULATION_ENGINEER` 与 `CUSTOMER_USER` 调用角色授予/撤销或租户归属调整 → `403` + `SIM-403-001`；无/过期/篡改 JWT → `401` + `SIM-401-001`；`TENANT_ADMIN` 与 `SYS_ADMIN` 的合法调用成功；错误响应体保持契约 §9.1 字段（`status`、`message`、`errorCode`、`timestamp`、`simulationErrorCode`、`traceId`、`details`）且 `details` 不含堆栈、内部路径、密钥或跨租户数据。
- **AC-13-2 授权即时生效（UC-08 MF）**：为新建或既有用户授予 `SIMULATION_ENGINEER` 后，该用户在下一次请求或令牌刷新（取先到者）≤ `5 s` 内可见"电网仿真"导航并可 `POST /api/simulation/tasks` → `202` + `PENDING`；授权后 `GET /api/simulation/models` 返回 `200`；角色绑定经 `core/dao` 落主库（`simulation-service` 无任何写入连接）；本次授权写审计（`operatorId`、`targetUserId`、`targetTenantId`、`action`、`result`、`traceId`、`occurredAt`）。
- **AC-13-3 撤权即时生效（UC-08 AF1）**：撤销 `SIMULATION_ENGINEER` 后，≤ `5 s` 内或该用户下一次请求（取先到者）其全部 `/api/simulation/**` 调用（模型上传/查询/删除、任务提交/列表/详情/结果/图形/取消）返回 `403` + `SIM-403-001`；已签发 JWT 不得继续以旧角色通过；导航中"电网仿真"入口消失（重新登录或刷新后可见）；撤权写审计。
- **AC-13-4 撤权后的历史数据与状态机**：撤权不改变既有任务状态、不删除结果与图形；本租户 `TENANT_ADMIN` 仍可只读查看该用户历史任务（`GET /api/simulation/tasks/{taskId}` `200`）与取消其非终态任务（`202`）；被撤权用户重复调用一律 `403` + `SIM-403-001`；无重复/丢失审计（撤权审计条数 = 1）。
- **AC-13-5 跨租户授权拦截与审计（UC-08 AF2）**：`TENANT_ADMIN` 对他租户用户授予/撤销 → `403` + `SIM-403-002`，目标租户角色绑定新增/删除行 = 0，安全审计条数 = 1 且含被拒原因码与 `traceId`；`SYS_ADMIN` 跨租户治理允许且必须写审计（操作者租户与目标租户分别记录）；响应不泄露目标租户是否已存在该用户。
- **AC-13-6 三租户隔离回归**：自动初始化 `tenant-b`、`tenant-c`；跨租户组合（模型查询/删除、任务详情/结果/图形/取消、上传表单 `tenantId` 伪造字段）全部 `403` + `SIM-403-002` 且不泄露存在性；本租户调用保持 `200/202/201/204`；请求中客户端声明的租户字段一律忽略（以 JWT 解析租户为准）。
- **AC-13-7 运维聚合数据面（UC-09 MF）**：`TENANT_ADMIN`（本租户视角）与 `SYS_ADMIN` 可取得逐副本（`simulation-service-1`、`simulation-service-2`）5 项指标：健康状态、活跃求解线程数、排队任务数、P95 求解耗时、JVM 堆内存；`SIMULATION_ENGINEER` 与 `CUSTOMER_USER` 访问该运维数据 → `403` + `SIM-403-001`；未登录 → `401` + `SIM-401-001`；数据面在 `/api/admin/**` 下提供（子路径由 `dev` 在 `reports/sprint3/` 登记，Stage 2 用例须引用登记路径）。
- **AC-13-8 指标族与上限可观测**：每个副本 `GET /actuator/prometheus` 暴露 `jvm_memory_used_bytes{area="heap"}`、`executor_active_threads`、`executor_queued_tasks`（Micrometer 标准指标名，`name` 标签取值登记于 `reports/sprint3/`），量纲为非负整数/字节；空载时 `executor_active_threads ≤ SC_SIM_MAX_CONCURRENT=2`、`executor_queued_tasks ≤ SC_SIM_QUEUE_CAPACITY=10`；`/actuator/health=UP` 之前必须完成 PowSyBl/OpenLoadFlow 初始化与 KLU 原生库自检（初始化失败 `DOWN` 且日志给出原因）。
- **AC-13-9 P95 口径（UC-09 MF）**：P95 求解耗时样本集 = 查询窗口内最近 `50` 个终态任务（`SUCCEEDED`/`FAILED`/`TIMEOUT`）的 `durationMs`，升序取第 95 百分位；面板展示值与按同一算法独立重算值差 ≤ `1 ms`；样本数 < 50 时按实际样本取 P95 并在面板标注样本数；`durationMs` 与 `result.json` 及任务响应中的耗时口径一致。
- **AC-13-10 面板一致性**：面板 5 项指标与该时刻同一采样窗口的 Actuator 抓取值差异 ≤ `10%`（同窗口单次采样）；副本 `DOWN` 时该副本展示 `DOWN` 状态且不展示陈旧数值（或显式标注 stale），不得显示为 `0` 造成误判；面板与运维数据面在压测与降级期间均无 `5xx`、前端无未捕获异常与白屏。
- **AC-13-11 运维干预（UC-09 MF）**：`SYS_ADMIN` 可取消任意租户非终态任务（`202`）、`TENANT_ADMIN` 可取消本租户非终态任务（`202`）；取消生效 ≤ `5 s` 且槽位可被后续任务复用；并发上限调整通过部署配置 `SC_SIM_MAX_CONCURRENT`（取值域 `[1, 8]`）注入并经滚动重启生效，生效后每副本 `executor_active_threads ≤ 新值`（可观测）；越界或非整数值（如 `0`、`9`、`abc`）时启动期校验失败。
- **AC-13-12 健康失败与自动重启（UC-09 AF2）**：healthcheck 配置 `interval=5s`、`timeout=3s`、`retries=3`、`start_period=30s`；注入故障（容器内杀进程或使健康探针失败）后 ≤ `15 s` 内运维面板将该副本标红并生成运维告警 + 审计记录（含副本名、时刻、原因）；容器按 `restart: always` 自动拉起；恢复后 `/actuator/health=UP` 且重新入组（时刻与 MTTR 见 AC-15-4）；`core` 侧无未处理 `500`、无状态回退。

**PBI-14（并发限流、隔离线程池调优与优雅降级）**

- **AC-14-1 限流开关与容量口径（冻结）**：`SC_SIM_RATE_LIMIT_ENABLED=true`（本 Sprint 唯一翻转项，见 §3.1）；系统容量 = 存活副本数 ×（`SC_SIM_MAX_CONCURRENT` + `SC_SIM_QUEUE_CAPACITY`），基线双副本 = `2 × (2 + 10) = 24`；`core` 与两副本注入值逐项一致并在 `reports/sprint3/` 登记生效值；开关为 `false` 的 overlay 下不得注入 `429`（仅作开关一致性验证）。
- **AC-14-2 受理端限流（UC-09 AF1 主路径）**：当在飞任务数（`PENDING` + `RUNNING`，全局跨租户口径）达到容量 `24` 时，新的**合法** `POST /api/simulation/tasks`（通过 AC 校验且模型归属合法）→ `429`，响应体为 `SimulationErrorResponse` 7 字段齐全、`status=429`、`simulationErrorCode="SIM-429-001"`、`message` 非空、`traceId` 非空、`details` 为 `{}` 或含容量信息（不含跨租户数据）；任务表新增行 = `0`、`sim.task.req` 消息新增 = `0`、不产生共享存储对象、不产生告警。
- **AC-14-3 边界精确性与槽位回收**：在飞 `23` 时提交第 `24` 个合法任务 → `202`；在飞 `24` 时提交第 `25` 个 → `429` + `SIM-429-001`（重复 10 次结果一致）；任务进入终态后 ≤ `1 s` 内恢复受理 `202`；取消（`CANCELLED`）与超时（`TIMEOUT`）同样释放容量（在飞计数下降可观测）。
- **AC-14-4 执行端有界队列兜底**：两副本各自的求解线程数 ≤ `2`、等待队列 ≤ `10`；当受理端计数与实况不一致（竞态或消息积压）导致副本队列满载时，`simulation-service` 上报终态 `FAILED`、`error.code="SIM-429-001"`、`error.reason="QUEUE_FULL"`、`retryable=true`、`result=null`；不得静默丢弃消息、不得让任务无限停留 `PENDING`（受理后必有终态，长于 60 s 由超时兜底）；`GET /api/simulation/tasks/{taskId}/result` → `409` + `SIM-409-001`。
- **AC-14-5 限流 429 零 OOM（NFR-02）**：阶梯并发 `1 → 12 → 24 → 48`（每档 ≥ 1 分钟、间隔 ≤ 200 ms 近同时提交）全过程：两副本 `OOMKilled=false`、容器内存 ≤ `1.5 GiB`、`executor_active_threads ≤ 2`、`executor_queued_tasks ≤ 10`、JVM 堆未触及上限且无 `OutOfMemoryError` 日志；`core` 与 `sconnect-edge-1` 全程 `OOMKilled=false`、内存峰值 ≤ 容器上限 `95%`；`docker stats` / `docker inspect` 采样与命令归档 `reports/sprint3/`。
- **AC-14-6 限流不劣化其他端点**：`429` 发生期间查询/结果/图形/取消/模型列表端点继续可用且 P95 ≤ `200 ms`；已受理任务正常推进至终态（无因限流被中断）；被拒请求不改变任何既有任务状态。
- **AC-14-7 熔断降级（UC-10 AF1）**：`docker stop simulation-service-1 simulation-service-2` 后，`POST /api/simulation/tasks` → `503` + `SIM-503-001`，从请求发起至响应的墙钟时间 ≤ `2 s`（快速失败，不等待 Kafka 超时）；任务表新增行 = `0`、不产生 `sim.task.req`、不伪造成功；既有任务状态不被擅改；触发运维告警 + 审计（含降级开始时刻、`replicaHealth`、`traceId`）。
- **AC-14-8 降级期间取消与超时语义**：降级期间对非终态任务取消 → `202` 且**不谎报** `CANCELLED`（状态保持 `PENDING`/`RUNNING` 直至服务端裁决）；`60 s` 超时 + `core` Saga 兜底（`createdAt + 60 s + 补偿窗口`）仍将非终态任务置 `TIMEOUT` + `SIM-408-001` + `progressPercent=100` + `result=null`；终态一旦写入不回退；降级期间 `GET /api/simulation/tasks/{taskId}` 对既有任务仍 `200`。
- **AC-14-9 主业务零受阻（NFR-03）**：降级全程（≥ `5 min`）`connectivity` 设备接入/遥测入库、`core` 登录与设备/看板/告警、`edgeruntime` 规则与云边同步 100% 正常（轨道 B 回归断言全绿、失败 0）；`deliverable/connectivity/` 零修改（只读挂载与目录核对证据）；降级期间原设备告警无漏报、无误报。
- **AC-14-10 降级自动恢复**：副本恢复后 ≤ `30 s` 内 `POST /api/simulation/tasks` 恢复 `202`（熔断由打开转闭合）；恢复瞬间不产生重复任务行、不丢失已受理任务；降级期间被拒（`503`）的请求需由调用方重试，服务端不做隐式重放；恢复事件写审计与告警（含恢复时刻）。
- **AC-14-11 与 UC-05 AF3 合流**：大批量 N-1（`contingencies=200`，合成模型）在容量饱和时按 AC-14-2 返回 `429` + `SIM-429-001`（Sprint 2 的"不可达/不验收"口径在本 Sprint 失效，`SIM-429-001` 为门禁项）；降级优先于限流判定（无健康副本时 `503` 先于 `429`）；校验失败（`400` 族）先于限流判定（非法请求不占容量、不返回 `429`）。
- **AC-14-12 限流与降级可观测**：每次 `429` 与 `503` 写审计与指标（`tenantId`、操作者或 `system`、`traceId`、`inFlight`、`capacity`、`replicaHealth`、时刻）；限流/降级日志不含 JWT、密码、`X-Internal-Token`、堆栈；在飞计数在无任务时回到 `0`（无泄漏、无单调增长）。

**PBI-15（单机 Docker 双副本高可用与容灾验证）**

- **AC-15-1 双副本编排契约**：Compose 定义 `simulation-service-1`、`simulation-service-2` 两容器，同镜像 `sconnect/simulation:4.4.4`、同 11 项开关与 3 项并发配置、同消费者组 `simulation-service`、同共享卷；均 `restart: always`；healthcheck `interval=5s`/`timeout=3s`/`retries=3`/`start_period=30s`；每副本 `cpus ≤ 2`、`mem_limit ≤ 1.5g`；不对外暴露业务端口、不配置 Nginx 路由（仅 Docker 内网 + `X-Internal-Token`）；`docker compose config` 输出归档。
- **AC-15-2 分区与组成员**：`sim.task.req` 分区数 ≥ `2`；`kafka-consumer-groups.sh --describe --group simulation-service` 显示 `2` 个成员且各至少分配 `1` 个分区、无未分配分区；两副本完成任务计数各 ≥ `1`（日志/指标可证）；`sim.task.req` Key 仍为 `taskId`。
- **AC-15-3 单副本强杀接管（UC-10 MF）**：对 `simulation-service-1` 执行 `docker kill`；期间新提交 `≥ 20` 次合法任务成功率 `100%`（0 失败、0 永久 `PENDING`）；被杀副本正在处理且未确认的任务由存活副本经重平衡后接管并到达终态（`SUCCEEDED`，或按业务结果 `FAILED` 并带冻结错误码）；`GET /api/simulation/tasks/{taskId}` 与结果文件一致，无永久 `RUNNING`。
- **AC-15-4 MTTR 量化（NFR-03，冻结口径）**：`t0` = `docker kill` 返回时刻；`t1` = 该副本 `/actuator/health` 首次返回 `UP` 且消费者组成员数恢复为 `2` 的时刻；**`t1 - t0 ≤ 30 s`**；连续 3 次演练（每次间隔 ≥ 60 s 恢复稳定）取最大值 ≤ `30 s`；归档时间戳、命令与日志于 `reports/sprint3/`；若单次 > 30 s 记 `BUG` 并复测。
- **AC-15-5 恢复自动入组（UC-10 AF2）**：恢复副本无需人工干预即重新加入消费者组并分摊分区；入组后 `≥ 10` 次提交在两副本间均有完成记录（各 ≥ `1`）；无重复消费导致的双写结果文件覆盖、无重复告警（`taskId + violationId` 去重）。
- **AC-15-6 重平衡期幂等与不丢单**：强杀/重平衡期间同一 `taskId` 的重复 `sim.task.res` 与乱序消息按 §5.1 幂等忽略，状态不回退；`result.json` 与 SVG 的 `sha256` 与任务响应中 `resultSha256` 一致；告警条数 = `violations` 长度（不因重投翻倍）。
- **AC-15-7 双副本取消路由**：`RUNNING` 任务取消 ≤ `5 s` 内进入 `CANCELLED`；`core` 命中持有任务的副本（或广播至两副本，非持有副本按 `UNKNOWN` 登记墓碑、不改写终态）；重复取消 `409` + `SIM-409-001`；跨租户取消 `403` + `SIM-403-002`；`CUSTOMER_USER` `403` + `SIM-403-001`。
- **AC-15-8 干净环境一键复现（NFR-06，含挂账项 2）**：干净卷下 `script/xinfra.sh reset --up --seed && script/xcontainers.sh up` 一键拉起全栈；`sconnect_edge` 库与 `95` 张表（含 `public.queue`）由 `xinfra.sh seed` 自动创建（`seed` 连续执行 2 次幂等、表数不变）；`sconnect-edge-1` `:28290/actuator/health` 返回 `UP`、`psql -c "\dt"` 计数 = `95`；无任何手工 DDL 步骤；从起栈到 EC1 完整模式 `exit 0` 总耗时 ≤ `10 min`（镜像已在本机，不含拉取）。
- **AC-15-9 副本一致性与版本锁**：两副本 `GET /internal/simulation/v1/engine` 返回 `serviceVersion="4.4.4"`、`powsyblVersion="7.5.0"`、`solverName="open-loadflow"`、`solverVersion="3.0.2"`、`jvmVersion="25"`、`supportedTaskTypes=["LOAD_FLOW","N1_SECURITY_ANALYSIS"]`、`supportedFormats=["XIIDM","IEEE_CDF","MATPOWER"]`、`features` 5 字段全 `true`；两副本 env 逐项一致（无配置漂移，差异项 = 0）。
- **AC-15-10 降级与容量随副本数收敛**：全副本不可用按 AC-14-7/14-10 处理；单副本存活时容量按实际副本数收敛为 `1 × 12 = 12`（在飞 `12` 时第 `13` 个 → `429`），该口径登记于 `reports/sprint3/`；两副本均正常时为 `24`。
- **AC-15-11 编排与构建边界**：Compose 服务名 `simulation-service`（多实例以容器名 `simulation-service-1/-2` 区分）、镜像 Tag 固定 `4.4.4`（禁用 `latest`）；未新建 `deliverable/productservices/simulation-service/`；`core` 依赖树 `powsybl` 命中 = `0`；`simulation-service` 依赖树无 PostgreSQL/Cassandra 驱动；仓库不存在 `src/test/`。
- **AC-15-12 无共享内存假设**：两副本间无进程内共享状态依赖（取消/状态核对仅经 §7.4 内部端点与 Kafka）；停止任一副本后存活副本日志无未处理异常堆栈、指标无负值/突降为零；`sim.task.res` 只由实际执行的副本发布一次（重复由幂等处理）。

**PBI-16（性能压测与静态代码/内存反模式清零）**

- **AC-16-1 复合业务压测（NFR-01）**：单机 Docker 双副本、混合负载（登录、模型列表/上传、`LOAD_FLOW` AC/DC、`N1_SECURITY_ANALYSIS`、SVG、结果查询）连续 ≥ `10 min`：登录 + 菜单加载 P95 ≤ `500 ms`；`IEEE_14`/`IEEE_30` 单次 AC 潮流端到端 P95 ≤ `2 s`；`IEEE_30` 40 故障 N-1 P95 ≤ `8 s`（≤ `4.4.3` 实测 5.552 s 不得劣化超过 `+20%`）；SVG 生成与 `GET .../diagram` 各 P95 ≤ `1.5 s`；合法 ≤ `5 MB` 模型上传受理 P95 ≤ `3 s`；非求解类 REST P95 ≤ `200 ms`（各 ≥ `20` 次采样、非求解类 ≥ `50` 次）。
- **AC-16-2 并发与排队达标（NFR-02）**：≥ `10` 并发任务稳定排队并全部到达终态（0 永久 `PENDING`）；在飞 `24` 满载下无 `SIM-503-002`（依赖/求解器初始化失败）、无 `500`、无 `OOM`；每副本 `executor_active_threads ≤ 2`、`executor_queued_tasks ≤ 10`；队列满时按 AC-14-2/14-4 明确拒绝（不静默丢弃）。
- **AC-16-3 静态反模式清零（NFR-05）**：静态扫描工具、规则集与命令登记于 `reports/sprint3/`；新增与存量核心代码 Blocker/Critical = `0`；循环内模型解析或 `new Network` 命中 = `0`；`VariantManager` 复用断言保持（40 故障任务模型解析次数 = `1`）；`core` 无 `powsybl` 依赖、`simulation-service` 无关系型/NoSQL 驱动；无未使用/重复的限流计数器与线程池泄漏（扫描与运行期核对）。
- **AC-16-4 内存泄漏判定（含挂账项 5）**：3 轮 × 24 任务压测后静置 `60 s`：两副本堆占用（`jvm_memory_used_bytes{area="heap"}`）较压测前基线增幅 ≤ `15%`，且静置后 `0/30/60 s` 三个采样点差异 ≤ `5%`；`core` 与 `sconnect-edge-1` RSS 峰值 ≤ 容器上限 `95%`、`OOMKilled=false`、压测后 RSS 增幅 ≤ `10%`；采样数据与计算脚本归档。
- **AC-16-5 反复压测稳定性**：连续 3 轮同规模压测通过率 `100%`；无任务丢失、无重复告警、无状态回退、无结果文件覆盖；每轮压测后 EC1 完整模式 `exit 0`。
- **AC-16-6 超时与限流协同**：满载排队下常规负载 `10` 次执行 0 次 `TIMEOUT`（不误杀）；排队超时任务 `TIMEOUT` + `SIM-408-001` + 槽位释放；`429` 与 `TIMEOUT`/`CANCELLED` 竞争时终态唯一确定且不回退；`progressPercent` 单调不减至 `100`。
- **AC-16-7 资源配额核对**：`docker inspect` / Compose 配置显示两副本各 `cpus ≤ 2`、`mem_limit ≤ 1.5g`；`core`、`edge` 配额与 `4.4.3` 一致或更优（不得下调）；宿主机无 Swap 抖动导致的容器被杀。
- **AC-16-8 双副本 API 一致性**：同一 `taskId` 的 `GET /api/simulation/tasks/{taskId}`、`GET .../result`、`GET .../diagram` 在多次请求与两副本间返回一致（`1e-4` 容差内数值一致，`sha256` 完全一致）；REST 与 `result.json` 双通道一致；无副本局部状态影响响应。
- **AC-16-9 压测期间主业务不受影响**：压测全程 `connectivity` 遥测入库速率与告警生成相对基线偏差 ≤ `10%`（连续 `10 min`）；原设备告警 0 误报 0 漏报；`core` 非仿真接口 P95 不下滑超过 `20%`。
- **AC-16-10 压测证据完整**：原始样本（CSV/JSON）、P95 计算脚本、执行命令、退出码、容器资源采样归档 `reports/sprint3/`；`metrics.json` 含压测轮次、并发梯度与耗时；样本波动 > `20%` 时复测并在 `reports/sprint3/` 说明。
- **AC-16-11 静态扫描与运行期证据同源**：AC-16-3 的扫描命令可复跑（同一命令退出码与输出归档）；反模式清单按"发现项—修复提交—复验结果"三段记录（模板第 3 节缺陷单格式），未修复项 = `0`。

**PBI-17（全面安全加固与安全审计闭环）**

- **AC-17-1 零 SQL 注入（SQLi）**：对登录、模型列表过滤（`sourceType`/`format`/`page`/`size`）、任务列表过滤（`status`/`taskType`/`modelId`/`createdFrom`/`createdTo`）、任务 `name`、模型 `name`、`contingencyId`、`elementId`、路径参数 `taskId`/`modelId` 注入 ≥ `6` 类 payload（`' OR '1'='1`、`'; DROP TABLE`、`1' UNION SELECT`、时间盲注、布尔盲注、注释截断）：无 `5xx`、无堆栈/内部路径泄露、无越权数据返回、无表结构变化（`information_schema` 表/列计数不变）；被拒时返回 `400` + `SIM-400-001`（`details.field` 指明字段）；拦截率 `100%`。
- **AC-17-2 零存储型 XSS**：模型名、任务名、`contingencyId`、运维面板展示字段（副本名、错误消息）注入 `<script>`、`<img onerror>`、`javascript:`、`"><svg onload=…>`：前端与运维面板渲染后 DOM 中 `script` 节点 = `0`、事件属性 = `0`、哨兵全局变量未置位、控制台无脚本执行报错；服务端存储不改变输入原值（同一数据再次查询一致）。
- **AC-17-3 错误回显与响应头**：错误响应 `message`/`details` 中的用户输入按文本转义、不拼入 HTML；JSON 响应 `Content-Type: application/json; charset=UTF-8`、SVG 响应 `image/svg+xml; charset=UTF-8`；响应头不含 `X-Powered-By` 或框架版本泄露（如存在须在报告中登记处置）。
- **AC-17-4 零 XXE 复验**：上传入口 XXE 4 类载荷（DOCTYPE 外部实体、参数实体、XInclude、盲 XXE 外连）→ `400` + `SIM-400-003`；诱饵 HTTP 端点请求数 = `0`、诱饵本地文件读取 = `0`、拒绝后共享存储新增对象 = `0`、审计条数 = 拒绝次数；`disallow-doctype-decl` 等禁用配置在 `core` 与 `simulation-service` 两侧一致启用。
- **AC-17-5 RBAC 越权矩阵全覆盖（契约 §7.2）**：4 个角色 + 已撤权用户 + 无/过期 JWT × 全部用户侧端点（模型 5 + 任务检索/详情/结果/图形/取消 5 + 上传 1）与运维/治理端点：越权统一 `401` + `SIM-401-001` 或 `403` + `SIM-403-001`/`SIM-403-002`；非 `401`/`403` 响应次数 = `0`；越权尝试 `100%` 写审计；跨租户不泄露资源存在性（同一响应与不存在资源一致）。
- **AC-17-6 令牌与会话安全**：篡改 JWT payload（提权为 `SYS_ADMIN`、改 `tenantId`）、改签名、改 `alg`、过期令牌、缺失 `Bearer` → 一律 `401` + `SIM-401-001`，无 `5xx`、无部分成功；若平台以 Cookie 承载会话，则 Cookie 具备 `HttpOnly`、`SameSite`、HTTPS 下 `Secure`，且篡改 Cookie 不被接受；令牌不落地日志与 URL。
- **AC-17-7 压力下的限流与可用性安全**：压测期间 `429` 保护生效（无 OOM、无 `5xx` 风暴、无连接耗尽）；`429` 响应不泄露内部实现细节（无堆栈、无队列实现类名、无副本 IP）；限流期间 `/actuator/health` 仍 `UP`、运维面板可用（`200`）。
- **AC-17-8 日志与错误体安全**：日志、错误响应、审计记录中不含 JWT、密码、`X-Internal-Token`、数据库连接串、堆栈、绝对路径；关键词扫描（`grep` 命令与输出归档）命中 = `0`；`X-Internal-Token` 不出现在前端产物与 Swagger 文档中。
- **AC-17-9 审计覆盖率（NFR-04）**：登录、角色授予/撤销（成功与拒绝）、模型上传/删除（成功与拒绝）、任务提交/取消、`429` 限流拒绝、`503` 降级、越限告警生成 全部写审计，覆盖率 `100%`（缺失条数 = `0`）；审计字段含 `tenantId`、操作者、动作、目标、结果、`traceId`、`occurredAt`，可按 `traceId` 与请求日志对齐。
- **AC-17-10 高危/中危漏洞闭环**：四类动态安全测试（SQLi/XSS/XXE/RBAC）发现的 High/Medium 级问题全部关闭（未关闭 = `0`）；剩余 Low 登记于 `reports/sprint3/` 并给出不修理由与影响评估；每类问题附复验请求/响应证据。
- **AC-17-11 合规基线与许可登记**：开源依赖许可清单覆盖全部直接与传递依赖（字段：名称、版本、许可、用途），缺项 = `0`；PowSyBl Groovy 脚本未启用（依赖与配置核验）；`deliverable/connectivity/` 零修改（只读挂载与差异核对）；安全审计检查清单与记录归档 `reports/sprint3/`（沿用模板第 3/4 节格式，**不设人工签字栏位**）。

**PBI-18（最终版 `4.4.4` 全量回归套件整合与交付打包）**

- **AC-18-1 全量回归通过率 100%（EC2 门禁）**：`tests/qa-suite/regression-sconnect/`（系统 A + `4.4.2`/`4.4.3` 增量）、`tests/qa-suite/regression-powsybl/`（PowSyBl 基准）、`tests/qa-suite/integration/`（融合契约）全量执行：通过率 `100%`、失败 = `0`、`SKIP` = `0`；`4.4.1` + `4.4.2` + `4.4.3` 累积用例全部纳入且全绿。
- **AC-18-2 EC1 连续 3 次全绿（升级至 `4.4.4`）**：`bash tests/qa-suite/ec1/smoke.sh` 扩展为 `E-1 ~ E-14`（含双副本、消费者组、限流 `429`、Ops 门禁、治理即时生效）；连续 3 次 `exit 0`、`0 FAIL / 0 SKIP`、单次 wall-clock ≤ `180 s`；三次日志归档 `reports/sprint3/stage4-logs/`.
- **AC-18-3 UC 覆盖 100%（追溯矩阵）**：`UC × TC` 矩阵中 10 个 UC 的 `37` 条 MF/AF 路径全部 `Covered`，`Gap = 0`、`Blocked = 0`；`UC-05 AF3`、`UC-08 MF/AF1/AF2`、`UC-09 MF/AF1/AF2`、`UC-10 MF/AF1/AF2` 由 Sprint 3 用例覆盖（映射见 §4.2）。
- **AC-18-4 零 Stub / 零 Mock 证据**：11 项开关实测为 §3.1 终值（`SC_SIM_ALERT_STUB=false`、`SC_SIM_RATE_LIMIT_ENABLED=true`）；`EngineInfo.features` 5 字段全 `true`、`serviceVersion="4.4.4"`；生产配置下 `501` 命中 = `0`（`501` 仅由开关 `false` 的 overlay 用例验证）；告警来自平台 `Alarm` 真实落库（非日志 Mock）；无 Mock 求解器或桩结果文件。
- **AC-18-5 三镜像与 Digest（`4.4.4`）**：`sconnect/app:4.4.4`、`sconnect/simulation:4.4.4`、`sconnect/webconsole:4.4.4` 构建成功并归档完整 `sha256` Digest；体积相对 `4.4.3` 增幅 ≤ `10%`（`4.4.3` 基线：5.23 GB / 609 MB / 137 MB）；禁用 `latest`；Tag 链 `4.4.1 → 4.4.2 → 4.4.3 → 4.4.4` 不可变（未使用 `tag -f`）。
- **AC-18-6 干净环境独立复现**：在干净卷/干净环境按 `docs/04-baseline/Sprint3_基线与封板报告.md` 步骤，从 `xinfra.sh reset --up --seed` 至 EC1 `exit 0` 一次成功，无手工步骤、无隐藏环境变量、无缓存残留依赖；总耗时 ≤ `10 min`（镜像已在本机）；复现命令与耗时归档。
- **AC-18-7 零关键缺陷**：Blocker = `0`、Critical = `0`、未关闭 P0/P1 = `0`；未关闭 P2 须列影响范围与规避方案并登记 `reports/sprint3/defects-sprint3.md`；`BUG-SIM-0013` 状态为 `VERIFIED`。
- **AC-18-8 单元测试与覆盖率**：`core` 与 `simulation-service` 模块顶层 `test/` 全绿（0 失败、0 跳过）；行覆盖率 ≥ `75%` 且 `simulation-service` 不低于 `4.4.3` 实算 `85.14%`；归档 `reports/sprint3/build-logs/jacoco-core.csv`、`jacoco-simulation.csv`；含 Spring 启动上下文用例（双副本配置下同样通过）。
- **AC-18-9 双租户/三租户自动化与三轨脚本口径对齐（挂账项 4）**：`tenant-b`/`tenant-c` 自动初始化；跨租户用例 100% 自动执行、无"待手工准备"；三轨脚本全组 `exit 0`：`submit_task` 显式传入 `mode`、子 shell 退出码正确传递（`$CODE`/`PIPESTATUS` 处理）、`admin@sconnect.org` 凭据由测试配置读取（不以明文入库/入日志）、容器内 `psql` 调用统一封装、`C-S2-6` Windows 宿主机 SVG 样本比对改为容器内执行；`NOT_EXECUTED` 清单 = `0`（若有须附复测命令与原因）。
- **AC-18-10 交付文档与证据归档**：`docs/04-baseline/Sprint3_基线与封板报告.md`、`reports/sprint3/`（三级报告、`defects-sprint3.md`、`metrics.json`、`stage2-tdd-gate.md`、`red-light/`、`build-logs/`、`stage4-logs/`）、压测与安全证据、EC1 三次日志齐备；每条结论附命令、退出码与关键输出；**全文无人工签表/审批栏位**。
- **AC-18-11 EC2 准出判定口径**：失败用例 = `0`、Blocker/Critical = `0`、P0/P1 = `0`、覆盖率达标、NFR-01~06 全达标（§6）、零 Mock、`connectivity/` 零修改、`edgeruntime/` 行为不变、干净环境复现通过；任一项不达标即 `NO-GO` 并退回 `dev`；判定由 `scrum-master` 依命令与日志给出。
- **AC-18-12 变更影响回填**：本文件 §7 自检清单全过；变更影响（`PBI-13 ~ PBI-18`、`UC-05 AF3`、`UC-08/09/10` 全路径、三轨 `TC-*` 与追溯矩阵、五条挂账项）已登记，并在 GA 报告中回填实际完成状态与偏差。

### 2.3 Sprint 2 挂账项清零验收（5 项，逐条关闭）

| 挂账项 | 关闭判定（可观测） | 归属 AC | 责任方 |
| --- | --- | --- | --- |
| 1 `BUG-SIM-0013` | N-1 `contingencies` 空/缺失/重复 `contingencyId`/`elementId` 不存在/`elementType` 非法/`contingencyId` 空或 > 64 → 一律 `400` + `SIM-400-005`；长度 `201` 与元素缺必填仍 `400` + `SIM-400-001`；`A-S2-5` 5/5 PASS；缺陷单 `VERIFIED` | `AC-D1` | `dev` + `tester-int` |
| 2 `sconnect_edge` 纳入 `xinfra.sh seed` | `seed` 幂等创建 95 表（含 `public.queue`）；`reset --up --seed && xcontainers.sh up` 后 `sconnect-edge-1` `200 UP` | `AC-D2`、`AC-15-8` | `dev` |
| 3 `IEEE_30 AC` 1e-6 基线统一 | 以 `tolerance=1e-6` 重建快照，断言容差统一 `1e-4`；`C-S2-4` 16 条无功微差归零（超差 = 0） | `AC-D3` | `dev` + `tester-reg-b` |
| 4 三轨脚本口径与双租户自动化 | 三轨全组 `exit 0`；跨租户用例自动执行；`NOT_EXECUTED` = 0 | `AC-D4`、`AC-18-9` | 三轨 `tester-*` |
| 5 `core`/`edge` 内存观测 | 压测与 HA 演练全程 `OOMKilled=false`、峰值 ≤ 上限 `95%`、压测后 RSS 增幅 ≤ `10%` | `AC-D5`、`AC-14-5`、`AC-16-4` | `dev` + `scrum-master` |

- **AC-D1（挂账项 1，`BUG-SIM-0013`）**：N-1 故障集 `contingencies=[]`（空数组）、缺失 `contingencies`、重复 `contingencyId`、`elementId` 不存在、`elementType` 非 `BRANCH`/`TRANSFORMER`、`contingencyId` 为空串或长度 > `64` → **统一** `400` + `SIM-400-005`（`details` 指明非法项下标与 `contingencyId`），不再返回 `SIM-400-001`；`contingencies` 长度 `201` 与元素缺必填字段保持 `400` + `SIM-400-001`；任一拒绝场景任务表新增行 = `0`；`A-S2-5` 复测 5/5 PASS；`BUG-SIM-0013` 置 `FIXED` 并复测 `VERIFIED`。
- **AC-D2（挂账项 2）**：`script/xinfra.sh seed` 自动创建 `sconnect_edge` 库与 `95` 张表（含 `public.queue`），连续执行 2 次幂等（表数不变、无错误退出）；`script/xinfra.sh reset --up --seed && script/xcontainers.sh up` 后 `sconnect-edge-1` `:28290/actuator/health` 为 `{"status":"UP"}`、`psql` 表计数 = `95`、`has_queue = t`；EC1 含边缘断言（`E-1`）；干净卷首次执行即成功（无手工 DDL）。
- **AC-D3（挂账项 3）**：`IEEE_30 AC` 基线快照以 `tolerance=1e-6` 重建（重建脚本、时间、版本登记于 `tests/qa-suite/regression-powsybl/` 的 manifest 与 `reports/sprint3/`），断言容差统一 `1e-4`；`C-S2-4` 复跑超差项 = `0`（原 16 条无功微差归零）；`DC` 与 `IEEE_14 AC` 保持 0 偏差；重建 manifest 保留 v1 快照与重建记录并可追溯。
- **AC-D4（挂账项 4）**：三轨脚本在 Sprint 3 累积回归中全组 `exit 0`；`submit_task` 显式 `mode`、子 shell 退出码正确传递、`admin@sconnect.org` 凭据从测试配置读取且不入日志、容器内 `psql` 统一封装、`C-S2-6` 样本比对容器内执行；`tenant-b`/`tenant-c` 自动初始化；`NOT_EXECUTED` 清单 = `0`（见 `AC-18-9`）。
- **AC-D5（挂账项 5）**：压测与 HA 演练全程（`AC-14-5`、`AC-16-4`、`AC-16-7`）`core` 与 `sconnect-edge-1` 内存峰值 ≤ 容器上限 `95%`、`OOMKilled=false`、压测后 RSS 增幅 ≤ `10%`；两副本堆占用 ≤ 上限且 3 轮压测后回落判定通过；采样原始数据与脚本归档 `reports/sprint3/`。

### 2.4 AC 分布（计数口径）

| PBI | AC 编号 | 条数 |
| --- | --- | --- |
| PBI-13 | `AC-13-1` ~ `AC-13-12` | 12 |
| PBI-14 | `AC-14-1` ~ `AC-14-12` | 12 |
| PBI-15 | `AC-15-1` ~ `AC-15-12` | 12 |
| PBI-16 | `AC-16-1` ~ `AC-16-11` | 11 |
| PBI-17 | `AC-17-1` ~ `AC-17-11` | 11 |
| PBI-18 | `AC-18-1` ~ `AC-18-12` | 12 |
| 挂账项清零 | `AC-D1` ~ `AC-D5` | 5 |
| **合计** | — | **75** |

### 2.5 UC 路径的 Sprint 3 归属边界（防止越界验收与漏测）

| UC | 路径 | Sprint 3 是否验收 | Sprint 3 契约表现 / 归属说明 |
| --- | --- | --- | --- |
| UC-01 | MF / AF1 / AF2 / AF3 | 复验（安全强化） | 登录、菜单、越权矩阵保持；新增令牌篡改/过期 `401` + `SIM-401-001` 与三租户跨租户 `403` + `SIM-403-002` 复验（`AC-17-5/17-6`、`AC-13-6`） |
| UC-02 | MF | 复验（扩展） | 双副本异步闭环与消费者组分摊（`AC-15-2`）；状态机、幂等、WS 推送保持 |
| UC-02 | AF1 | 复验（扩展） | 新增满队列终态 `FAILED` + `SIM-429-001`（`QUEUE_FULL`，`AC-14-4`）；既有 `SIM-400-003`/`SIM-422-001` 保持 |
| UC-02 | AF2 | 复验（扩展） | 双副本与降级下 `TIMEOUT` + `SIM-408-001` + Saga 兜底保持（`AC-14-8`、`AC-16-6`） |
| UC-02 | AF3 | 复验（扩展） | 重平衡期重复/乱序消息幂等（`AC-15-6`） |
| UC-03 | MF / AF1 / AF2 / AF3 | 复验 | 上传白名单/大小/XXE/软删除保持；XXE 零外连复验（`AC-17-4`）、存储型 XSS 复验（`AC-17-2`） |
| UC-04 | MF / AF1 / AF2 / AF3 | 复验 | 潮流与时延基线保持（`AC-16-1`）；参数注入防护（`AC-17-1`） |
| UC-05 | MF | 复验（扩展） | N-1 结果与 `VariantManager` 复用保持；满载下限流边界（`AC-14-11`） |
| UC-05 | AF1 | **是（Sprint 3 收口）** | 空/缺/重复/未知元件/类型非法统一 `400` + `SIM-400-005`（`AC-D1` 关闭 `BUG-SIM-0013`） |
| UC-05 | AF2 | 复验 | 孤岛/不收敛标注不中断保持（`AC-18-1`） |
| UC-05 | **AF3** | **是（Sprint 3 新增）** | 大批量 N-1 触发配额 → `429` + `SIM-429-001`（`AC-14-2/14-11`），Sprint 2 的"不可达"口径作废 |
| UC-06 | MF / AF1 / AF2 / AF3 | 复验（安全强化） | SVG 零 XSS 保持；运维面板展示字段零 XSS（`AC-17-2`）；导出与空态保持 |
| UC-07 | MF | 复验（扩展） | 真实告警与 WS 保持；审计覆盖 100%（`AC-17-9`） |
| UC-07 | AF1 | 复验（扩展） | 双副本取消路由与 ≤ 5 s 生效（`AC-15-7`）；降级期间不谎报 `CANCELLED`（`AC-14-8`） |
| UC-07 | AF2 / AF3 | 复验 | 无越限不误告警、模板未启用仅记录摘要保持 |
| UC-08 | **MF** | **是（Sprint 3 收口）** | 授予 `SIMULATION_ENGINEER` 与租户归属调整，即时生效并审计（`AC-13-2`） |
| UC-08 | **AF1** | **是（Sprint 3 收口）** | 撤权后立即无法提交/查看：`403` + `SIM-403-001`（`AC-13-3/13-4`） |
| UC-08 | **AF2** | **是（Sprint 3 收口）** | 跨租户授权 `403` + `SIM-403-002` 并写安全审计（`AC-13-5`） |
| UC-09 | **MF** | **是（Sprint 3 收口）** | 逐副本健康/活跃线程/队列深度/P95/堆内存 + 并发上限调整 + 强制中止异常任务（`AC-13-7 ~ AC-13-11`） |
| UC-09 | **AF1** | **是（Sprint 3 收口）** | 并发超限 `429` + `SIM-429-001` 防 OOM（`AC-14-2/14-5`） |
| UC-09 | **AF2** | **是（Sprint 3 收口）** | 健康检查连续失败标红 + 自动重启（`AC-13-12`） |
| UC-10 | **MF** | **是（Sprint 3 收口）** | 强杀 1 副本接管、新任务成功率 100%、MTTR ≤ 30 s（`AC-15-3/15-4`） |
| UC-10 | **AF1** | **是（Sprint 3 收口）** | 全副本不可用熔断降级 `503` + `SIM-503-001`，主业务与 `connectivity` 100% 正常（`AC-14-7/14-9`） |
| UC-10 | **AF2** | **是（Sprint 3 收口）** | 副本恢复自动重新入组（`AC-15-5`） |

### 2.6 判定优先级（Sprint 3 冻结，命中即返回）

- **P1 鉴权**：无/无效/过期/篡改 JWT → `401` + `SIM-401-001`；角色不在允许集合 → `403` + `SIM-403-001`；跨租户 → `403` + `SIM-403-002`（不泄露存在性）。
- **P2 开关先于资源判定**：对应能力开关为 `false` 时返回 `501` + `SIM-501-001`（Sprint 3 生产配置 11 项均为终值，该分支仅由开关 overlay 用例验证）。
- **P3 任务提交顺序**：`401` → `403`（角色）→ `404` + `SIM-404-001`（模型不存在/已删除）→ `403` + `SIM-403-002`（模型属他租户）→ `400` + `SIM-400-001`（schema/数值）→ `400` + `SIM-400-001`（`adjustments` 语义）→ `400` + `SIM-400-005`（N-1 故障集语义）→ **`503` + `SIM-503-001`（无健康副本，熔断打开）** → **`429` + `SIM-429-001`（在飞 ≥ 容量）** → `202`。
- **P4 上传顺序**：`401` → `403`（角色）→ `400` + `SIM-400-002`（格式/后缀）→ `400` + `SIM-400-004`（> 20 MB）→ `400` + `SIM-400-003`（空/畸形/XXE/路径非法）→ `201`（上传不受限流计数影响，仅受并发与存储约束）。
- **P5 运维/治理入口**：`401` → `403`（角色：仅 `TENANT_ADMIN`/`SYS_ADMIN`）→ `403` + `SIM-403-002`（跨租户治理）→ 成功；治理操作不允许 `501` 分支。
- **P6 查询类端点**：列表/详情/结果/图形/取消 不受受理端限流计数影响，不返回 `429`；降级期间既有任务的查询仍 `200`。
- **P7 超时与取消竞争**：首个写入终态者生效，另一事件按幂等忽略并记指标；终态不可回退。

### 2.7 错误码可达性速查（Sprint 3）

| 错误码 | Sprint 3 触发入口 | HTTP / 承载 |
| --- | --- | --- |
| `SIM-400-001` | 参数越界/耦合、`adjustments` 语义、分页与时间过滤非法、`contingencies` 长度越界/缺必填、治理请求非法、SQLi 被拒 | `400`（REST） |
| `SIM-400-002` | 上传后缀/格式不在白名单 | `400`（REST） |
| `SIM-400-003` | 空文件、畸形解析、XXE、路径/文件名非法、模型哈希不一致 | `400`（REST）/ `FAILED` 终态 `error.code` |
| `SIM-400-004` | 上传文件 > `20971520` 字节 | `400`（REST） |
| `SIM-400-005` | N-1 故障集为空/缺失/重复/元件不存在/`elementType` 非法/`contingencyId` 空或 > 64（Sprint 3 统一映射，`AC-D1`） | `400`（REST） |
| `SIM-401-001` | 无/过期/篡改 JWT（含运维与治理入口） | `401`（REST） |
| `SIM-403-001` | 角色不允许（含普通用户/仿真工程师访问运维与治理、撤权用户访问仿真端点） | `403`（REST） |
| `SIM-403-002` | 跨租户访问任务/模型/结果/图形/取消、跨租户授权 | `403`（REST） |
| `SIM-404-001`、`SIM-404-002`、`SIM-404-003` | 模型/任务/结果或图形缺失 | `404`（REST） |
| `SIM-408-001` | 60 s 超时任务终态（含降级期间 Saga 兜底） | `TIMEOUT` 终态 `error.code` + `sim.task.res`（异步，无 `504`） |
| `SIM-409-001` | 终态取消、未成功任务取结果/图形、重复取消 | `409`（REST） |
| `SIM-422-001` | AC/DC 基态不收敛（潮流与 N-1 基态） | `FAILED` 终态 `error.code` |
| **`SIM-429-001`** | 受理端在飞 ≥ 容量（`AC-14-2`）、执行端满队列（`FAILED` + `reason="QUEUE_FULL"`） | **`429`（REST）/ `FAILED` 终态 `error.code`，`retryable=true`** |
| `SIM-500-001` | 未预期异常归一化 | `500`（REST）或终态 `error.code` |
| `SIM-501-001` | 开关为 `false` 的 overlay 兜底分支（Sprint 3 生产配置命中 = 0） | `501`（REST） |
| **`SIM-503-001`** | 全副本不可用熔断降级（`AC-14-7`）、Kafka 投递失败、健康检查 `DOWN` | **`503`（REST），`retryable=true`** |
| `SIM-503-002` | PowSyBl/KLU/图形库初始化失败 | `503`（REST）/ 终态 `error.code` |

---

## 3. Sprint 3 能力开关与双副本配置（冻结）

### 3.1 11 项冻结开关（`docs/02-requirements/contracts/simulation-flags.defaults.env` 单一事实来源）

| # | 配置项 | `4.4.3`（Sprint 2） | **`4.4.4` 冻结值（本次变更）** | 变更 | 作用域 | 直接可观测影响 |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | `SC_SIM_CUSTOM_MODEL_ENABLED` | `true` | `true` | 保持 | 两侧一致 | 上传 `201`；`features.customModelUpload=true` |
| 2 | `SC_SIM_ADJUSTMENTS_ENABLED` | `true` | `true` | 保持 | 两侧一致 | 非空 `adjustments` 参与计算并留存快照 |
| 3 | `SC_SIM_N1_ENABLED` | `true` | `true` | 保持 | 两侧一致 | N-1 任务 `202` 并产出 `securityAnalysis`；`features.n1SecurityAnalysis=true` |
| 4 | `SC_SIM_DIAGRAM_ENABLED` | `true` | `true` | 保持 | 两侧一致 | SLD/NAD 生成；`GET .../diagram` `200`；`features.diagram=true` |
| 5 | `SC_SIM_CANCEL_ENABLED` | `true` | `true` | 保持 | 两侧一致 | 取消 `202` 并终态 `CANCELLED`；终态取消 `409`；`features.cancel=true` |
| 6 | `SC_SIM_TIMEOUT_ENABLED` | `true` | `true` | 保持 | 两侧一致 | `TIMEOUT` + `SIM-408-001` 可达 |
| 7 | `SC_SIM_ALERT_STUB` | `false` | `false` | 保持（零 Mock 基线） | 两侧一致 | 越限生成真实平台 `Alarm` 并推送；无 Mock 日志告警路径 |
| 8 | **`SC_SIM_RATE_LIMIT_ENABLED`** | `false` | **`true`** | **翻转（本 Sprint 唯一翻转）** | 两侧一致 | 受理端 `429` + `SIM-429-001` 可达；执行端有界队列与满队列 `QUEUE_FULL` 生效；`SIM-429-001` 成为门禁项 |
| 9 | `SC_SIM_MAX_CONCURRENT` | `2` | `2` | 保持（取值域 `[1, 8]`） | **每副本生效** | 每副本活跃求解线程 ≤ `2`；越界/非整数启动期校验失败 |
| 10 | `SC_SIM_QUEUE_CAPACITY` | `10` | `10` | 保持（取值域 `[1, 50]`） | **每副本生效** | 每副本等待队列 ≤ `10`；满队列按 `AC-14-4` 上报 |
| 11 | `SC_SIM_TASK_TIMEOUT_SECONDS` | `60` | `60` | 保持（取值域 `[1, 3600]`） | 每任务生效（两副本一致） | 单任务 60 s 超时 + Saga 兜底 |

**合计**：1 项翻转（第 8 行 `SC_SIM_RATE_LIMIT_ENABLED` `false` → `true`）、10 项保持（与 `4.4.3` 目标值一致）。

**容量换算（冻结）**：系统在飞容量 = 存活副本数 ×（`SC_SIM_MAX_CONCURRENT` + `SC_SIM_QUEUE_CAPACITY`）；双副本基线 = `2 × (2 + 10) = 24`；单副本存活 = `1 × 12 = 12`；无存活副本 = 不接待（`503` + `SIM-503-001`）。

### 3.2 `EngineInfo.features`（5 个冻结布尔字段全部为 `true`）

| `features` 字段 | `4.4.3` | **`4.4.4`** | 对应开关 | 备注 |
| --- | --- | --- | --- | --- |
| `customModelUpload` | `true` | `true` | `SC_SIM_CUSTOM_MODEL_ENABLED` | 上传入口开放 |
| `loadFlow` | `true` | `true` | 无（真实能力） | `LOAD_FLOW` AC/DC 保持 |
| `n1SecurityAnalysis` | `true` | `true` | `SC_SIM_N1_ENABLED` | N-1 可提交，含限流边界 `AC-14-11` |
| `diagram` | `true` | `true` | `SC_SIM_DIAGRAM_ENABLED` | SLD/NAD 可生成与获取 |
| `cancel` | `true` | `true` | `SC_SIM_CANCEL_ENABLED` | 双副本取消路由（`AC-15-7`） |

**硬约束**：`EngineInfo.features` 只有上述 5 个冻结布尔字段，**不得新增** `rateLimit`/`ha`/`ops` 等字段；`serviceVersion="4.4.4"`、`powsyblVersion="7.5.0"`、`solverName="open-loadflow"`、`solverVersion="3.0.2"`、`jvmVersion="25"`、`supportedTaskTypes=["LOAD_FLOW","N1_SECURITY_ANALYSIS"]`、`supportedFormats=["XIIDM","IEEE_CDF","MATPOWER"]`；两副本返回值逐字段一致（`AC-15-9`）。

### 3.3 双副本部署配置矩阵（`simulation-service-1` / `simulation-service-2`）

| 项 | `simulation-service-1` | `simulation-service-2` | 约束 |
| --- | --- | --- | --- |
| 镜像 | `sconnect/simulation:4.4.4` | 同（同一 Digest） | 禁用 `latest` |
| Maven 构件 | `artifactId=simulation`（`deliverable/productservices/src/pom.xml`） | 同 | 禁止新建 `productservices/simulation-service/` |
| 环境变量 | §3.1 全部 11 项 + 3 项并发参数 | 与 1 完全相同（差异项 = 0） | 逐项比对并归档 |
| Kafka 消费组 | `simulation-service` | `simulation-service`（同组） | `sim.task.req` 分区 ≥ 2，各成员至少 1 分区 |
| 内部令牌 | `X-Internal-Token`（部署注入） | 同配置注入（不落日志/前端） | 契约 §7.4 |
| 共享存储 | 共享卷挂载 | 共享卷挂载 | 模型/结果/图形路径同契约 §8.1 |
| 重启策略 | `restart: always` | `restart: always` | 支撑 `AC-13-12`、`AC-15-4` |
| 健康检查 | `interval=5s`、`timeout=3s`、`retries=3`、`start_period=30s`，`/actuator/health` | 同 | `UP` 前须完成 KLU 自检 |
| 资源配额 | `cpus ≤ 2`、`mem_limit ≤ 1.5g` | 同 | NFR-02 |
| 端口暴露 | 仅 Docker 内网（dev 进程 `:28193`）；无 Nginx 路由 | 同 | 契约 §7.1、融合架构图 §9.1 |
| 指标 | `GET /actuator/prometheus`（`jvm_memory_used_bytes`、`executor_active_threads`、`executor_queued_tasks`） | 同 | 分别抓取，不合并 |
| 角色定位 | 无主备之分（对等） | 同 | 不得存在"仅主副本可用"的逻辑 |

### 3.4 开关与降级一致性硬约束

- 11 项须在 `core` 与两副本部署配置中以相同取值注入；任一取值与 §3.1 不一致即为缺陷；单一事实来源为 `docs/02-requirements/contracts/simulation-flags.defaults.env`。
- 任一开关为 `false` 时，`EngineInfo.features` 对应项必须为 `false`，受限入口返回 `501` + `SIM-501-001`，**不得返回伪造成功、不得静默降级**。
- `SC_SIM_RATE_LIMIT_ENABLED=true` 后，`429` 与 `503` 的判定顺序遵循 §2.6（先降级后限流、先校验后限流）；被拒请求不得写主库、不得发 Kafka 消息。
- `SC_SIM_ALERT_STUB=false` 后仍不得跳过越限计算与结果文件生成；告警不得退回日志 Mock。
- 测试需要验证 `false` 分支或并发参数边界时，须使用测试侧独立 overlay 文件（不得修改 `contracts/simulation-flags.defaults.env` 与仓库默认部署值），并在报告中标注覆盖取值。
- 降级能力不受任何 `SC_SIM_*` 开关控制（区别于 degraded mode 豁免，见手册表 5）；降级期间不得写主库、不得伪造成功。

---

## 4. UC-01 ~ UC-10 全量 MF/AF 覆盖总表（Sprint 3 收口口径）

### 4.1 全量覆盖总表（10 个 UC，37 条路径，`Gap = 0`）

| UC | 路径 | 验收要点摘要 | Sprint 3 归属（PBI / AC） | 状态 |
| --- | --- | --- | --- | --- |
| UC-01 | MF | 统一登录、按角色渲染导航、经 `core` 鉴权 | 复验：`AC-18-1`（PBI-18） | 累积回归保持 100% |
| UC-01 | AF1 | 普通用户无菜单且直调 `403` + `SIM-403-001` | 复验 + 撤权用户同口径：`AC-17-5`（PBI-17）、`AC-13-3`（PBI-13） | 累积回归 + 强化 |
| UC-01 | AF2 | JWT 过期/篡改 → `401` + `SIM-401-001` 强制重登 | 强化：`AC-17-6`（PBI-17） | 累积回归 + 强化 |
| UC-01 | AF3 | 跨租户访问他人任务 `403` + `SIM-403-002` | 强化（三租户）：`AC-13-6`（PBI-13） | 累积回归 + 强化 |
| UC-02 | MF | `PENDING` → Kafka → 求解 → 结果回写 → WS 推送 | 复验 + 双副本分摊：`AC-15-2`（PBI-15）、`AC-16-8`（PBI-16） | 累积回归 + 双副本 |
| UC-02 | AF1 | 求解/解析失败回传 `FAILED` 与结构化错误码 | 复验 + 满队列 `FAILED`/`SIM-429-001`：`AC-14-4`（PBI-14） | 累积回归 + 扩展 |
| UC-02 | AF2 | 超时中断并标记 `TIMEOUT` + `SIM-408-001` | 复验 + 降级期 Saga 兜底：`AC-14-8`（PBI-14）、`AC-16-6`（PBI-16） | 累积回归 + 扩展 |
| UC-02 | AF3 | 重复消费按 `taskId` 幂等，不重复写库/告警 | 复验 + 重平衡幂等：`AC-15-6`（PBI-15） | 累积回归 + 双副本 |
| UC-03 | MF | 内置 IEEE 14/30/118 与安全上传模型 | 复验：`AC-18-1`（PBI-18） | 累积回归保持 100% |
| UC-03 | AF1 | 非白名单后缀或 > 20 MB → `400` + `SIM-400-002`/`SIM-400-004` | 复验：`AC-18-1` | 累积回归保持 100% |
| UC-03 | AF2 | XXE/畸形拓扑拦截并记审计 | 强化：`AC-17-4`（PBI-17）、`AC-17-1`（PBI-17） | 累积回归 + 复验 |
| UC-03 | AF3 | 历史引用模型逻辑软删除，历史任务可追溯 | 复验：`AC-18-1` | 累积回归保持 100% |
| UC-04 | MF | AC/DC 潮流提交、收敛与结果展示 | 复验 + 时延基线：`AC-16-1`（PBI-16） | 累积回归保持 100% |
| UC-04 | AF1 | 非法参数提交前拦截 `400` + `SIM-400-001` | 复验 + 注入防护：`AC-17-1`（PBI-17） | 累积回归 + 复验 |
| UC-04 | AF2 | 不收敛返回 `MAX_ITERATION_REACHED`（`SIM-422-001`） | 复验：`AC-18-1` | 累积回归保持 100% |
| UC-04 | AF3 | 局部工况重算并保留新旧快照 | 复验：`AC-18-1` | 累积回归保持 100% |
| UC-05 | MF | N-1 批量扫描与越限清单（`VariantManager` 复用） | 复验 + 复用断言保持：`AC-16-3`（PBI-16）、`AC-16-1`（PBI-16） | 累积回归保持 100% |
| UC-05 | AF1 | 故障集空/缺失/重复/元件不存在/类型非法 → `400` + `SIM-400-005` | **Sprint 3 收口**：`AC-D1`（挂账项 1） | 收口（缺陷修复复验） |
| UC-05 | AF2 | 孤岛/不收敛标注且不中断扫描 | 复验：`AC-18-1` | 累积回归保持 100% |
| UC-05 | AF3 | 大批量 N-1 触发配额限制 → `429` + `SIM-429-001` | **Sprint 3 新增**：`AC-14-2`、`AC-14-11`（PBI-14） | Sprint 3 首验 |
| UC-06 | MF | SVG 消毒渲染与 ECharts 图表 | 复验 + 面板字段零 XSS：`AC-17-2`（PBI-17） | 累积回归 + 复验 |
| UC-06 | AF1 | 含脚本 SVG 被消毒，零 XSS 执行 | 复验：`AC-17-2`（PBI-17） | 累积回归保持 100% |
| UC-06 | AF2 | `PENDING`/`FAILED` 展示空态/失败原因，非白屏 | 复验：`AC-18-1` | 累积回归保持 100% |
| UC-06 | AF3 | 导出结果 JSON 与 SVG 到本地 | 复验：`AC-18-1` | 累积回归保持 100% |
| UC-07 | MF | 进度 WS 追踪与越限告警联动（真实告警） | 复验 + 审计覆盖：`AC-17-9`（PBI-17） | 累积回归 + 扩展 |
| UC-07 | AF1 | 取消 `PENDING`/`RUNNING` → `CANCELLED` 并释放槽位 | 复验 + 双副本路由：`AC-15-7`（PBI-15）、`AC-14-8`（PBI-14） | 累积回归 + 双副本 |
| UC-07 | AF2 | 无越限不误告警 | 复验：`AC-18-1` | 累积回归保持 100% |
| UC-07 | AF3 | 告警模板未启用仅记录越限摘要，不影响任务状态 | 复验：`AC-18-1` | 累积回归保持 100% |
| UC-08 | MF | 授予 `SIMULATION_ENGINEER` 与租户归属调整，变更即时生效 | **Sprint 3 收口**：`AC-13-1`、`AC-13-2`（PBI-13） | Sprint 3 首验 |
| UC-08 | AF1 | 撤销 `SIMULATION_ENGINEER` 后立即无法提交/查看 | **Sprint 3 收口**：`AC-13-3`、`AC-13-4`（PBI-13） | Sprint 3 首验 |
| UC-08 | AF2 | 禁止跨租户授权，非法操作写安全审计 | **Sprint 3 收口**：`AC-13-5`、`AC-13-6`（PBI-13） | Sprint 3 首验 |
| UC-09 | MF | 逐副本健康/活跃线程/队列深度/P95/堆内存 + 调整并发上限 + 强制中止异常任务 | **Sprint 3 收口**：`AC-13-7` ~ `AC-13-11`（PBI-13） | Sprint 3 首验 |
| UC-09 | AF1 | 并发超限 `429` 防 OOM | **Sprint 3 收口**：`AC-14-2`、`AC-14-3`、`AC-14-5`（PBI-14） | Sprint 3 首验 |
| UC-09 | AF2 | 健康检查连续失败标红告警并触发容器自动重启 | **Sprint 3 收口**：`AC-13-12`（PBI-13）、`AC-15-4`（PBI-15） | Sprint 3 首验 |
| UC-10 | MF | 强杀 1 副本后接管，整体可用且 MTTR ≤ 30 s | **Sprint 3 收口**：`AC-15-3`、`AC-15-4`（PBI-15） | Sprint 3 首验 |
| UC-10 | AF1 | 全副本宕机熔断降级，`connectivity` 与主业务 100% 正常 | **Sprint 3 收口**：`AC-14-7`、`AC-14-8`、`AC-14-9`、`AC-14-10`（PBI-14） | Sprint 3 首验 |
| UC-10 | AF2 | 副本恢复后自动重新入组恢复服务 | **Sprint 3 收口**：`AC-15-5`（PBI-15） | Sprint 3 首验 |

### 4.2 Sprint 3 收口清单（Sprint 2 未验收路径，本 Sprint 全部关闭）

| UC | 路径 | Sprint 3 关闭证据 AC | 覆盖轨道 |
| --- | --- | --- | --- |
| UC-05 | AF3 | `AC-14-2`、`AC-14-11` | 轨道 A + 轨道 C |
| UC-08 | MF | `AC-13-1`、`AC-13-2` | 轨道 A + 轨道 B |
| UC-08 | AF1 | `AC-13-3`、`AC-13-4` | 轨道 A + 轨道 B |
| UC-08 | AF2 | `AC-13-5`、`AC-13-6` | 轨道 A |
| UC-09 | MF | `AC-13-7`、`AC-13-8`、`AC-13-9`、`AC-13-10`、`AC-13-11` | 轨道 A + 轨道 C |
| UC-09 | AF1 | `AC-14-2`、`AC-14-3`、`AC-14-5` | 轨道 A + 轨道 C |
| UC-09 | AF2 | `AC-13-12` | 轨道 A + 轨道 B |
| UC-10 | MF | `AC-15-3`、`AC-15-4` | 轨道 B + 轨道 A |
| UC-10 | AF1 | `AC-14-7`、`AC-14-8`、`AC-14-9`、`AC-14-10` | 轨道 A + 轨道 B |
| UC-10 | AF2 | `AC-15-5` | 轨道 B |

**收口判定（EC2 门禁）**：上述 10 条路径全部 `Covered` 后，UC-01 ~ UC-10 共 37 条 MF/AF 路径 `Covered = 37`、`Gap = 0`、`Blocked = 0`；全项目用例编号全局唯一；任何 `Gap` 存在即 `NO-GO`（`AC-18-3`）。

---

## 5. Stage 2 三轨测试分工指引与 Stage 3 四个纵向切片规划

### 5.1 通用交接规则（三轨共同遵守）

1. **顺序**：三轨用例与失败红灯脚本必须先于 `dev` 实现落盘；红灯脚本在 `4.4.3` 基线上真实运行且 `exit != 0`，保留命令、退出码与日志路径（`reports/sprint3/red-light/`）。
2. **写入边界**：`tester-int` 仅写 `tests/qa-suite/integration/`；`tester-reg-a` 仅写 `tests/qa-suite/regression-sconnect/` 与 `tests/qa-suite/ec1/`；`tester-reg-b` 仅写 `tests/qa-suite/regression-powsybl/`。不得改 `deliverable/`、`docs/02-requirements/`、`tests/qa-suite/` 下他人目录。
3. **不得改冻结契约**：`docs/02-requirements/contracts/**`（含 `fixtures/*.v1.json`）只读；新增夹具写在各自测试目录。
4. **用例格式**：按 `templates/交付与度量模板集.md` 第 1 节 7 列（`TC-<模块>-<三位序号>`，类型取 `功能/异常/边界/安全/性能/回归/冒烟`）；追溯矩阵按第 2 节，第 2 列必须写 `UC-xx 路径` + `PBI-xx`；一个用例只验证一个主断言。
5. **断言口径**：状态码精确、枚举值闭合、错误码用冻结 `SIM-xxx` 串；浮点用 `1e-4` 容差，整数精确；禁止对 JSON 做字符串化精确比对；`429`/`503` 断言必须同时校验"无侧效应"（任务表新增行 = 0、无 Kafka 消息）。
6. **编号建议（全局唯一，承接 Sprint 2 末位）**：集成 `TC-SIMINT-525` 起、S9 回归 `TC-REGA-058` 起、EC1 `TC-EC1-049` 起、PowSyBl 回归 `TC-REGB-094` 起。
7. **不得依赖实现内部**：用例不得引用 `deliverable/` 内部类名/包名，除非验证构建与目录约束（`artifactId=simulation`、`deliverable/productservices/src/pom.xml`、无 `src/test/`、依赖树无数据库驱动）。
8. **公平性与对照测量**：`dev` 不挂载 `tests/qa-suite/`；性能与故障演练须在同一单机 Docker 环境、同一镜像 Tag 下测量并记录原始样本与计算脚本。
9. **门禁证据**：每条结论附命令、退出码与日志路径；未执行属 `NOT_EXECUTED`（Sprint 3 目标 = 0），必须附原因与复测命令。

### 5.2 轨道 A — `tester-int`（`tests/qa-suite/integration/`）：契约、运维与安全集成测试

**覆盖的 UC 路径**：UC-08 MF/AF1/AF2；UC-09 MF/AF1/AF2；UC-10 AF1；UC-05 AF3；UC-01 MF/AF1/AF2/AF3（安全强化）；UC-03 AF2（XXE/注入复验）；UC-02 AF1（`QUEUE_FULL`）。

| 组 | 必测项 | 断言要点 |
| --- | --- | --- |
| A-S3-1 角色治理契约 | 授予/撤销 `SIMULATION_ENGINEER`、租户归属调整；权限矩阵；错误码 | 授权后 ≤ `5 s` 或下一请求 `202`/`200`；撤销后全部 `/api/simulation/**` `403` + `SIM-403-001`；`CUSTOMER_USER`/`SIMULATION_ENGINEER` 调治理 `403` + `SIM-403-001`；跨租户治理 `403` + `SIM-403-002`；无 JWT `401` + `SIM-401-001`；每次操作审计条数 = 1 |
| A-S3-2 撤权即时性与历史数据 | 持旧 JWT 连续请求、历史任务查询、取消 | 旧 JWT 不再通过（无 200 泄漏）；既有任务状态与结果不变；本租户管理员只读可查并可取消；重复撤销幂等 |
| A-S3-3 三租户越权矩阵 | 自动初始化 `tenant-b`/`tenant-c`，遍历模型/任务/结果/图形/取消/治理 | 跨租户统一 `403` + `SIM-403-002`（不泄露存在性）；本租户 `200/202/201/204`；伪造 `tenantId` 字段被忽略 |
| A-S3-4 运维聚合数据面 | 逐副本 5 项指标、角色可见性、采样一致性 | `TENANT_ADMIN`/`SYS_ADMIN` `200` 且含 `simulation-service-1/2` 两组数值；`SIMULATION_ENGINEER`/`CUSTOMER_USER` `403` + `SIM-403-001`；指标与 `/actuator/prometheus` 同窗口差异 ≤ `10%`；P95 重算差 ≤ `1 ms`（最近 50 终态 `durationMs`） |
| A-S3-5 指标族与上限 | `/actuator/prometheus` 指标名、空载值、健康自检 | `jvm_memory_used_bytes{area="heap"}`、`executor_active_threads`、`executor_queued_tasks` 存在；空载 `active ≤ 2`、`queued ≤ 10`；KLU 自检在 `UP` 前完成；`name` 标签映射已登记 |
| A-S3-6 限流受理端（429） | 在飞 23/24/25 边界、容量换算、无侧效应、优先顺序 | 在飞 24 时第 25 个合法提交 `429` + `SIM-429-001`（7 字段齐全）；任务表新增 = 0、Kafka 消息 = 0、共享存储对象 = 0；`400` 族先于 `429`；`503` 先于 `429`；终态释放后 ≤ `1 s` 恢复 `202` |
| A-S3-7 限流执行端（队列满） | 队列与线程满载、竞态注入、终态断言 | 终态 `FAILED` + `SIM-429-001` + `reason="QUEUE_FULL"` + `retryable=true`；无静默丢弃、无永久 `PENDING`；`GET .../result` `409` + `SIM-409-001` |
| A-S3-8 降级与恢复 | 双副本全停后的提交/查询/取消/超时 | `503` + `SIM-503-001` 且响应 ≤ `2 s`；任务表新增 = 0；不伪造成功；既有任务查询 `200`；降级期取消 `202` 不谎报；60 s + Saga → `TIMEOUT` + `SIM-408-001`；恢复后 ≤ `30 s` 受理 `202` |
| A-S3-9 降级期主业务 | `connectivity`/遥测/设备告警/`edgeruntime` 在降级全程（≥ 5 min） | 主链路 100% 正常；原设备告警 0 漏报 0 误报；`connectivity/` 零修改 |
| A-S3-10 双副本语义 | 消费者组 2 成员、分区分配、双副本取消路由、幂等 | 组成员 = 2、各分区有归属；两副本均完成任务；取消 ≤ `5 s` 生效且非持有副本不改写终态；重复 `sim.task.res` 幂等；两副本 `engine` 一致 |
| A-S3-11 安全动态测试（SQLi/XSS） | 6 类 SQLi payload × 全部输入面；4 类 XSS payload × 展示面 | 无 `5xx`、无堆栈、无越权数据、表结构不变；被拒 `400` + `SIM-400-001`；DOM 零脚本/零事件属性/哨兵未置位；拦截率 100% |
| A-S3-12 令牌与会话安全 | 篡改 payload/签名/`alg`、过期、缺失 `Bearer`、Cookie 属性 | 一律 `401` + `SIM-401-001`；无部分成功；Cookie（若用）具备安全属性且篡改无效 |
| A-S3-13 审计与日志安全 | 关键操作全量审计与关键词扫描 | 审计覆盖率 100%（登录/治理/上传/提交/取消/429/503/告警）；日志与错误体无 JWT、密码、`X-Internal-Token`、连接串、堆栈、绝对路径 |
| A-S3-14 开关与 `features` 终值 | 11 项终值核对、`features` 5 字段、`serviceVersion="4.4.4"`、`501` overlay 兜底 | 两副本与 `core` 取值逐项一致；`features` 全 `true` 且无未定义字段；`false` overlay 下受限入口 `501` + `SIM-501-001`；生产配置 `501` 命中 = 0 |
| A-S3-15 挂账项 1 复验（`A-S2-5` 升级） | N-1 空/缺/重复/未知元件/类型非法；长度 201；缺必填；`LOAD_FLOW` 带 `contingencies` | 归属 `SIM-400-005` 的五类场景全部 `400` + `SIM-400-005`；`SIM-400-001` 三类保持；`A-S2-5` 5/5 PASS；拒绝时任务表新增 = 0 |
| A-S3-16 存储与构建边界 | 路径规范、依赖树、镜像 Tag、`src/test/` 不存在 | 路径符合 §8.1；`simulation-service` 无 DB 驱动；`core` 无 `powsybl`；镜像 Tag `4.4.4`；无 `productservices/simulation-service/`；无 `src/test/` |
| A-S3-17 存量回归 | Sprint 2 轨道 A 全部组在 `4.4.4` 上复跑 | 通过率 100%、失败 0、`SKIP` 0；失败项落缺陷单 |

**红灯脚本要求**：至少一组一键执行脚本（如 `tests/qa-suite/integration/run.sh`），支持按组（`A-S3-*`）选择；在 `4.4.3` 基线上因“无 `429` 注入（开关 `false`）、无 RATE_LIMIT 配置校验、单副本（无 `simulation-service-2`）、运维聚合数据面不存在、治理即时生效与 429/503 审计缺失、`BUG-SIM-0013` 映射错误”而 `exit != 0`，并输出失败项清单。

### 5.3 轨道 B — `tester-reg-a`（`tests/qa-suite/regression-sconnect/` + `tests/qa-suite/ec1/`）：累积零退化回归、EC1 升级与 HA/降级演练

**覆盖的 UC 路径**：UC-01 MF/AF1/AF2/AF3（登录与入口）；UC-02 MF（EC1 冒烟闭环）；UC-08 MF/AF1（治理回归）；UC-09 AF2、UC-10 MF/AF1/AF2（HA 与降级演练）；`4.4.1` + `4.4.2` + `4.4.3` 既有全部能力。

| 组 | 回归对象 | 断言要点 |
| --- | --- | --- |
| B-S3-1 `4.4.1` 基线（承接 B-1~B-8） | 认证与账号、设备与遥测、协议接入、规则与告警、看板与前端、边缘与解耦服务、数据库与初始化、部署入口 | 与 `4.4.1` 一致；`connectivity/` 零修改（只读挂载证据）；`edgeruntime/` 行为不变 |
| B-S3-2 `4.4.2` 增量 | `SIMULATION_ENGINEER` 登录与菜单、内置 IEEE 算例、`LOAD_FLOW` 闭环、任务分页、WS 推送、越权矩阵 | 行为一致、无退化 |
| B-S3-3 `4.4.3` 增量 | 上传、`adjustments`、N-1、SVG、真实告警、取消、60 s 超时、检索 | 行为一致、无退化（含 `SIM-400-005` 新映射） |
| B-S3-4 累积零退化 | `4.4.1` + `4.4.2` + `4.4.3` 累积用例在 `4.4.4` 上全量执行 | 通过率 100%（失败 = 0、`SKIP` = 0）；失败项落缺陷单并附请求/响应片段 |
| B-S3-5 HA 演练（UC-10 MF） | `docker kill simulation-service-1` × 3 轮 | 新任务成功率 100%（≥ 20 次提交）；被接管任务到达终态；MTTR `t1 - t0 ≤ 30 s`（3 次取最大）；时间戳与命令归档 |
| B-S3-6 恢复与入组（UC-10 AF2） | 恢复副本重新入组、分区再分配 | 自动入组无需人工干预；入组后两副本均有任务完成；无重复告警、无结果覆盖 |
| B-S3-7 降级演练（UC-10 AF1） | 双副本全停 ≥ 5 min 后恢复 | `503` + `SIM-503-001` 且 ≤ `2 s`；主业务 100% 正常；恢复后 ≤ `30 s` 恢复受理；降级期 Saga `TIMEOUT` 生效 |
| B-S3-8 治理回归（UC-08 MF/AF1） | 授予 → 使用 → 撤销 → 拒绝 全链 | ≤ `5 s` 或下一请求生效；撤销后全部仿真端点 `403` + `SIM-403-001`；审计条数准确 |
| B-S3-9 挂账项 2 复核 | `xinfra.sh seed` 与干净卷一键拉起 | `sconnect_edge` 95 表（含 `public.queue`）；`sconnect-edge-1` `200 UP`；`seed` 幂等；无手工 DDL |
| B-S3-10 原链路隔离 | 仿真告警与设备告警隔离、降级期设备告警 | 仿真告警不串扰设备告警；原设备告警链路 100% 通过 |
| B-S3-11 EC1 冒烟（升级，见下表） | `E-1 ~ E-14` 完整模式 | 连续 3 次 `exit 0`、`0 FAIL / 0 SKIP`、单次 ≤ `180 s` |
| B-S3-12 存量未执行项 | Sprint 2 `NOT_EXECUTED` 项复跑 | 全量执行或显式落盘并附复测命令（Sprint 3 目标 = 0） |

**EC1 冒烟扩展点（`tests/qa-suite/ec1/smoke.sh` 完整模式，`4.4.4`）**

| 步骤 | 断言（可观测） | 失败行为 |
| --- | --- | --- |
| E-1 环境与镜像 | `core`、`webconsole`、`connectivity`、`sconnect-edge-1` 健康；`simulation-service-1` 与 `simulation-service-2` 均 `/actuator/health=UP`（含 KLU 自检）；三镜像 Tag 均为 `4.4.4`（非 `latest`）；`sconnect_edge` 表数 = 95 | `exit != 0` 并打印 `FAIL: E-1` |
| E-2 既有基线保持 | Sprint 2 `E-2 ~ E-9` 全部断言保持（内置列表、实例化、潮流闭环、结果 `totalLossMw=13.393272 ± 1e-4`、越权 `403`） | 同上 |
| E-3 `features`、版本与开关终值 | `GET /internal/simulation/v1/engine`（两副本）：`serviceVersion="4.4.4"`、`features` 5 字段全 `true`；11 项开关实测为 §3.1 终值（含 `SC_SIM_RATE_LIMIT_ENABLED=true`） | 同上 |
| E-4 自定义模型上传 | 上传 ≤ 1 MB 合法 XIIDM → `201`，`sourceType="UPLOAD"`，`sha256` 一致 | 同上 |
| E-5 上传模型参与计算 | 以上传模型提交 `LOAD_FLOW`/`AC` → `202` 至 `SUCCEEDED` | 同上 |
| E-6 N-1 冒烟（含挂账项 1） | `N1_SECURITY_ANALYSIS` + 3 条 `BRANCH` 故障 → `SUCCEEDED`、`contingencyCount=3`；`contingencies=[]` → `400` + `SIM-400-005`；重复 `contingencyId` → `400` + `SIM-400-005` | 同上 |
| E-7 SVG 冒烟 | `generateDiagram=true` → `GET .../diagram` `200` + `image/svg+xml`，不含 `<script` | 同上 |
| E-8 取消冲突冒烟 | 对 `SUCCEEDED` 任务取消 → `409` + `SIM-409-001` | 同上 |
| E-9 真实告警冒烟 | `branchLoadingLimitPercent=50.0` 越限任务 → 告警新增 = `violations` 长度且 > 0 | 同上 |
| E-10 双副本与消费者组 | 两副本容器 `running` 且 `healthy`；`kafka-consumer-groups.sh` 显示 `simulation-service` 组 2 成员；`sim.task.req` 分区 ≥ 2 | 同上 |
| E-11 限流冒烟 | 以近同时提交（间隔 ≤ 200 ms）25 个 `IEEE_30` 40 故障 N-1 任务饱和系统 → 至少 1 次 `429` + `SIM-429-001`；其余 `202`；全部任务在预算内到达终态（无永久 `PENDING`） | 同上 |
| E-12 Ops 门禁 | `TENANT_ADMIN` 取运维聚合 → `200` 且含 `simulation-service-1/2` 两组 5 项指标；`CUSTOMER_USER` → `403` + `SIM-403-001` | 同上 |
| E-13 治理冒烟 | 授予临时 `SIMULATION_ENGINEER` → ≤ `5 s` 可 `POST /api/simulation/tasks` `202`；撤销 → `403` + `SIM-403-001`；审计条数 ≥ 2 | 同上 |
| E-14 汇总与退出码 | 全部断言通过才 `exit 0`；任一失败输出失败项名称与响应片段并 `exit != 0`；总时长 ≤ `180 s` | — |

**冒烟时延与红灯要求**：连续 3 次执行每次 wall-clock ≤ `180 s`；扩展断言在 `4.4.3` 基线上必须失败（`SC_SIM_RATE_LIMIT_ENABLED=false` 无 `429`、仅 1 个仿真容器、无 `simulation-service-2`、运维聚合数据面不存在、`empty contingencies` 返回 `SIM-400-001`），红灯日志记真实 `exit != 0`。

### 5.4 轨道 C — `tester-reg-b`（`tests/qa-suite/regression-powsybl/`）：压测、反模式与 PowSyBl 最终回归

**覆盖的 UC 路径**：UC-04 MF/AF2/AF3（数值基线与工况）；UC-05 MF/AF3（N-1 结果、性能与限流边界）；UC-06 MF/AF1/AF3（SVG 内容安全与确定性）；UC-09 MF/AF1（负载指标与压测）；UC-02 MF（异步时延）；UC-03 MF（上传模型数值基线）。

| 组 | 必测项 | 断言要点 |
| --- | --- | --- |
| C-S3-1 `IEEE_30 AC` 基线对齐（挂账项 3） | 以 `tolerance=1e-6` 重建 AC/DC 快照并复跑 | 重建 manifest 保留 v1 快照与重建记录；断言容差 `1e-4`；`C-S2-4` 超差项 = 0（原 16 条无功微差归零）；`DC`/`IEEE_14 AC` 0 偏差保持 |
| C-S3-2 N-1 数值与性能 | `C-001..C-040` 全量扫描结果与 P95 | 四状态计数自洽、逐场景数值与快照 `1e-4` 一致；P95 ≤ `8 s`（≥ 20 次采样）且不劣于 `4.4.3` 实测 5.552 s 的 `+20%`；单故障增量 ≤ `150 ms`；模型解析次数 = 1 |
| C-S3-3 限流下数值不变 | 容量饱和与 `429` 前后的 N-1/潮流结果 | 被限流（`429`）不影响已受理任务结果；相同参数两次运行结果一致（`1e-4`）；`QUEUE_FULL` 终态无结果文件 |
| C-S3-4 SVG 安全与确定性 | 生成物内容扫描、双跑哈希、双副本生成 | 不含 `<script`/`on*=`/`javascript:`/`foreignObject`；同一输入两次生成 `sha256` 完全一致；两副本生成的节点结构与标签集合一致 |
| C-S3-5 复合压测与阶梯并发 | NFR-01/02 全部条目（见 §6） | 各 P95 达标；阶梯 `1/12/24/48` 零 OOM；每副本 `active ≤ 2`、`queued ≤ 10`；无 `SIM-503-002` |
| C-S3-6 内存与泄漏判定 | 3 轮 × 24 任务 + 60 s 静置；`core`/`edge` RSS | 堆增幅 ≤ `15%`、静置三点差异 ≤ `5%`；`core`/`sconnect-edge-1` 峰值 ≤ 上限 `95%`、`OOMKilled=false`、RSS 增幅 ≤ `10%`（挂账项 5） |
| C-S3-7 超时与限流协同 | 满载排队下误超时、竞争终态 | 常规负载 10 次 0 次 `TIMEOUT`；排队超时 `TIMEOUT` + `SIM-408-001` + 槽位释放；终态唯一不回退；`progressPercent` 单调 |
| C-S3-8 越限与严重级别 | §8.4 三类型 × 三档边界重算 | 边界值（`20%`/`5%`/`0.05`/`0.02`）逐档一致；`severity` 未被前端或规则层重算 |
| C-S3-9 静态反模式扫描 | 扫描命令、规则集、输出 | Blocker/Critical = 0；循环内模型解析/`new Network` = 0；`core` 无 `powsybl`、`simulation-service` 无 DB 驱动 |
| C-S3-10 存量未执行项 | Sprint 2 轨道 C `NOT_EXECUTED` 项复跑 | 全量执行或显式落盘并附复测命令 |
| C-S3-11 双平台 SVG 一致性 | 容器内执行（`C-S2-6` 口径对齐） | 无字体缺失/headless 异常；`fc-list` ≥ 1；节点计数与标签集合一致；宿主机比对改为容器内执行（挂账项 4） |

### 5.5 `6N+1` 边界变量集、耦合隐藏边界与 Pairwise（Sprint 3 新增）

**方法**：`N` = 输入变量个数；单缺陷假设下每个变量取 6 个边界值（`min-1 / min / min+1 / max-1 / max / max+1`），其余 `N-1` 个变量取 nominal，另加 1 个全部变量取 nominal 的基线用例。越界统一期望启动期校验失败或 `400` + 冻结错误码（`details.field` 指出字段）。

**集 S3-A（容量与并发域，N = 3，用例数 = 6N+1 = 19）**

| 变量 | 契约/冻结区间 | 值1（min-1） | 值2（min） | 值3（min+1） | 值4（max-1） | 值5（max） | 值6（max+1） | nominal |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `SC_SIM_MAX_CONCURRENT` | `[1, 8]`（§0 约束 6） | `0` → 启动期校验失败 | `1` → 启动成功 | `2` → 启动成功 | `7` → 启动成功 | `8` → 启动成功 | `9` → 启动期校验失败 | `2` |
| `SC_SIM_QUEUE_CAPACITY` | `[1, 50]`（§0 约束 6） | `0` → 启动期校验失败 | `1` → 启动成功 | `2` → 启动成功 | `49` → 启动成功 | `50` → 启动成功 | `51` → 启动期校验失败 | `10` |
| 近同时提交数（双副本，容量 24） | 容量推导值 `24` | `0`（无提交）→ 受理 0 无 `429` | `1` → 全部 `202` | `2` → 全部 `202` | `23` → 全部 `202` | `24` → 全部 `202` | `25` → 第 25 个 `429` + `SIM-429-001` | `3` |

**集 S3-A 说明**：`SC_SIM_MAX_CONCURRENT` 与 `SC_SIM_QUEUE_CAPACITY` 的 6 个取值通过测试侧部署 overlay 注入（不改仓库默认 `2`/`10`），以进程启动退出码或 `/actuator/health` 观测；合法值仅断言"启动成功且健康 `UP`"与 `executor_*` 上限与取值一致，不要求等到超时；"近同时提交数"用例须在任务未进入终态前完成提交（以饱和负载保证）。

**集 S3-B（治理与越权域，N = 4，用例数 = 6N+1 = 25）**

| 变量 | 6 个取值（值1 ~ 值6） | nominal |
| --- | --- | --- |
| 调用身份 | `SIMULATION_ENGINEER`、`TENANT_ADMIN`、`SYS_ADMIN`、`CUSTOMER_USER`、有效 JWT 但角色已撤销、无/过期 JWT | `SIMULATION_ENGINEER` |
| 目标资源归属 | 本租户本用户任务、本租户他人任务、他租户任务、不存在的 `taskId`、已删除模型、系统级运维资源 | 本租户本用户任务 |
| 操作 | 提交任务、取消任务、查看结果、获取图形、授予/撤销角色、查看运维面板 | 提交任务 |
| 越权尝试手段 | 无（正常）、声明他租户 `tenantId` 字段、跨租户 `modelId`、跨租户治理目标、伪造 JWT 提权、缺失租户上下文 | 无（正常） |

**集 S3-B 说明**：值组合的期望由 §2.6 判定优先级确定（`401` → `403` → `404` → `400` → `503` → `429` → 成功）；越权一律 `401`/`403` + 冻结码且不泄露存在性。

**耦合隐藏边界（等价类 + 边界，必测）**

| 变量 / 组合 | 取值与期望 |
| --- | --- |
| 在飞计数 × 终态 | 在飞 `24` 时任务终态（`SUCCEEDED`/`FAILED`/`TIMEOUT`/`CANCELLED`）→ ≤ `1 s` 恢复 `202`；无泄漏（空载回落 `0`） |
| `429` × 校验失败 | 非法参数 + 满容量 → `400`（校验先于限流），不返回 `429`；无落库 |
| `429` × 降级 | 无健康副本 + 满容量 → `503`（降级先于限流） |
| `429` × 跨租户 | 他租户 `modelId` + 满容量 → `403` + `SIM-403-002`（不泄露存在性） |
| `429` × 查询端点 | 满容量下 `GET /api/simulation/tasks`/`/{taskId}`/`result`/`diagram` → `200`（不返回 `429`） |
| `QUEUE_FULL` × 结果取回 | 终态 `FAILED` + `SIM-429-001` → `GET .../result` `409` + `SIM-409-001`，无 `result.json` |
| 双副本 × 单副本存活容量 | 存活 1 副本 → 容量 `12`，在飞 `12` 时第 `13` 个 `429`；恢复 2 副本 → 容量 `24` |
| 强杀 × 在飞任务 | `docker kill` 时有 `RUNNING` 任务 → 存活副本接管并到达终态；无永久 `RUNNING` |
| 强杀 × 取消竞争 | 取消请求在强杀瞬间发出 → ≤ `5 s` 终态 `CANCELLED` 或按接管结果终态；不出现双终态 |
| 降级 × 取消 | 双副本全停时取消 → `202` 不谎报 `CANCELLED`；60 s 后 `TIMEOUT` + `SIM-408-001` |
| 撤权 × 在飞请求 | 撤权与提交并发 → 该用户提交 `403` + `SIM-403-001`；已受理任务不受影响 |
| 撤权 × 旧 JWT | 撤销后使用旧 JWT 提交/查询 → `403` + `SIM-403-001`（不以 `401` 代替） |
| 撤权 × 重新授予 | 撤销后再次授予 → ≤ `5 s` 恢复 `202`；审计两条（撤销 + 授予） |
| 跨租户授权 × 目标存在性 | 他租户用户存在/不存在 → 同一 `403` + `SIM-403-002`（不泄露） |
| 治理 × 开关覆盖 | `SC_SIM_CANCEL_ENABLED=false` overlay 下取消治理/运维干预 → `501` + `SIM-501-001` |
| 运维面板 × 副本 DOWN | 一副本 DOWN → 该副本显示 `DOWN` 且不展示陈旧数值；另一副本指标正常；面板无 `5xx` |
| P95 × 样本不足 | 终态任务 < 50 → 按实际样本取 P95 并标注样本数；`0` 样本 → 展示空态不报错 |
| 并发参数越界 × 启动 | `SC_SIM_MAX_CONCURRENT=0/9/abc`、`SC_SIM_QUEUE_CAPACITY=0/51` → 启动期校验失败 |
| 压测 × 主业务 | 满载压测期间 `connectivity` 遥测速率偏差 ≤ `10%`；设备告警 0 漏报 0 误报 |
| 压测 × 双副本重启 | 压测中重启 1 副本 → 新任务不失败（重平衡接管），无 OOM |
| 内存 × 3 轮压测 | 堆增幅 ≤ `15%`、静置三点差异 ≤ `5%`；`core`/`edge` 峰值 ≤ 上限 `95%` |
| 开关 `false` overlay × 入口 | `SC_SIM_RATE_LIMIT_ENABLED=false` → 不注入 `429`；`SC_SIM_DIAGRAM_ENABLED=false` → `GET .../diagram` `501` + `SIM-501-001` |
| 安全 payload × 角色 | SQLi/XSS payload 在未授权角色下 → `401`/`403`（鉴权先于参数校验） |

**Pairwise 设计（2-way 覆盖，写入用例表）**

| 组合 | 因子与取值 | 用例数基线 |
| --- | --- | --- |
| 限流主链路 | 在飞状态（`<24`/`=24`/`>24`） × 校验结果（合法/`400` 族） × 副本状态（2 UP/1 UP/0 UP） × 角色（`SIMULATION_ENGINEER`/`TENANT_ADMIN`/`CUSTOMER_USER`/无 JWT） | 覆盖全部 2-way，最少 16 条 |
| 治理主链路 | 操作（授予/撤销/租户调整） × 操作者（`TENANT_ADMIN`/`SYS_ADMIN`/`SIMULATION_ENGINEER`/`CUSTOMER_USER`） × 目标租户（本租户/他租户） × 目标状态（存在/不存在/已撤销） | 覆盖全部 2-way，最少 16 条 |
| 运维与 HA | 副本状态（2 UP/1 UP/1 DOWN/0 UP） × 观测面（health/指标/面板/提交任务） × 角色（`TENANT_ADMIN`/`SYS_ADMIN`/`SIMULATION_ENGINEER`/`CUSTOMER_USER`） × 时间（稳态/恢复中） | 覆盖全部 2-way，最少 16 条 |
| 安全与令牌 | 身份（4 角色 + 撤权 + 无 JWT） × 令牌形态（有效/过期/篡改 payload/改签名/缺 `Bearer`） × 端点组（模型/任务/结果/图形/取消/运维） × 租户（本/他） | 覆盖全部 2-way，最少 16 条 |

### 5.6 夹具与追溯要求（三轨统一）

1. 复用冻结夹具 `docs/02-requirements/contracts/fixtures/*.v1.json`（8 个）作为期望结构蓝本，**只读**；新增负向/边界夹具落各自测试目录，命名沿用 `sim-*` / `simulation-*` / `error.sim-*.v1.json` 风格并附 `.v1` 后缀。
2. Sprint 3 新增夹具至少覆盖：饱和负载夹具（`IEEE_30` 40 故障 × 25 任务脚本）、三租户账号与角色夹具、SQLi 6 类 payload 集合、XSS 4 类 payload 集合、令牌篡改（payload/签名/`alg`/过期）样例、降级与强杀演练脚本、`SC_SIM_*` 并发参数 overlay（非法值集）、指标快照样本。
3. 每条 `TC-xxx` 在追溯矩阵填写：`PBI`、`UC` 路径（`UC-xx MF/AFn`）、契约锚点（如 `§7.3 POST /api/simulation/tasks`、`§9.2 SIM-429-001`、`§5.1`、`§7.4 engine`、`§8.4`）、断言枚举/错误码。
4. 三轨用例编号前缀：`TC-SIMINT-xxx`（集成）、`TC-REGA-xxx`（`4.4.1`/`4.4.2`/`4.4.3` 回归）、`TC-EC1-xxx`（冒烟）、`TC-REGB-xxx`（PowSyBl 与性能）；同一编号全局唯一。
5. 红灯脚本必须覆盖三轨各自主组，并在 Stage 2 交付说明中记录（命令、`exit` 码、日志路径）。
6. 交接物清单（Stage 2 完成后交 `dev`/`scrum-master`）：7 列用例表、UC×TC 矩阵（37 条路径全 `Covered`、`Gap = 0`）、红灯脚本、夹具、运行说明（含端口 `28100`/`28280`/`28193`/`28290`、镜像 Tag `4.4.4`、11 项开关终值、双副本与三租户初始化说明）。

### 5.7 Stage 3 四个纵向切片规划（实施顺序与放行）

| 切片 | 范围 | 实施要点（落盘路径） | 放行条件（可复查证据） | 对外可观测增量 |
| --- | --- | --- | --- | --- |
| **Slice 1 — Ops 与角色治理** | PBI-13 | `core`：`/api/admin/**` 仿真运维聚合与角色治理 + 审计；`simulation-service`：`/actuator/prometheus` 指标族、KLU 自检；`webconsole`：运维监控页（按角色显隐）+ 管理台治理入口 | 单测（含启动上下文）绿；运维数据面 5 项指标齐全；授予/撤销 ≤ `5 s` 或在下一请求生效；跨租户治理 `403` + `SIM-403-002`；轨迹 A-S3-1 ~ A-S3-5 转绿 | 运维可看逐副本负载；管理员可即时授/撤权并留审计 |
| **Slice 2 — 限流与降级** | PBI-14 | `core`：受理端容量判定与熔断降级 + 审计/指标；`simulation-service`：有界队列与求解线程池、`QUEUE_FULL` 终态上报；`webconsole`：限流/降级提示 | 在飞 24 → 第 25 个 `429` + `SIM-429-001` 且 0 落库；阶梯并发零 OOM；双副本全停 `503` 且 ≤ `2 s`；轨迹 A-S3-6 ~ A-S3-9 转绿 | 突发并发不 OOM；全停时快速失败且主业务不受影响 |
| **Slice 3 — 双副本 HA 与编排** | PBI-15 | `script/deploy/`：双副本 Compose、healthcheck、`restart: always`、资源配额、`sim.task.req` 分区 ≥ 2；`core`：取消路由与状态对账；`script/xinfra.sh seed`：`sconnect_edge` 建表 | 强杀 1 副本新任务成功率 100%；MTTR ≤ `30 s`（3 次）；恢复自动入组；干净卷一键拉起并 EC1 `exit 0`；轨迹 A-S3-10、B-S3-5 ~ B-S3-9 转绿 | 单副本故障自动接管与自愈；干净环境一键复现 |
| **Slice 4 — 性能、安全与封板** | PBI-16、PBI-17、PBI-18 | `reports/sprint3/` 压测与扫描证据、安全审计清单、三级报告与缺陷台账；三轨回归收口；三镜像 `4.4.4`；GA 封板报告 | NFR-01/02/05 达标；四类安全测试通过且 High/Medium 未关闭 = 0；全量回归 100%；EC1 3/3 `exit 0`；零 Mock；干净环境复现 | `4.4.4` GA 交付包、回归基线与封板报告 |

---

## 6. Sprint 3 量化验收度量（NFR 映射：对象 / 条件 / 阈值 / 统计方法）

| NFR | 对象 | 条件 | 阈值 | 统计方法 |
| --- | --- | --- | --- | --- |
| NFR-01 | 登录 + 菜单加载端到端 | 单机 Docker 双副本，`4.4.4` 镜像 | P95 ≤ `500 ms` | ≥ 20 次请求，按耗时升序取第 95 百分位 |
| NFR-01 | `IEEE_14`/`IEEE_30` 单次 AC 潮流端到端（`202` 至终态可查） | 单机 Docker 双副本，默认参数 | P95 ≤ `2 s` | ≥ 20 次采样取 P95 |
| NFR-01 | `IEEE_30` 常规 N-1 全扫描（40 个 `BRANCH` 故障，`C-001..C-040`） | 单机 Docker 双副本，默认参数 | P95 ≤ `8 s`；单故障平均增量 ≤ `150 ms`；相对 `4.4.3` 实测（5.552 s）劣化 ≤ `+20%` | ≥ 20 次采样取 P95，原始样本与脚本归档 `reports/sprint3/` |
| NFR-01 | SVG 生成阶段与 `GET .../diagram` 返回 | `IEEE_118` SLD 与 `IEEE_30` NAD | 生成 P95 ≤ `1.5 s`；返回 P95 ≤ `1.5 s` | 各 ≥ 20 次采样取 P95 |
| NFR-01 | 合法 ≤ `5 MB` 模型上传受理 | `SIMULATION_ENGINEER`，双副本 | P95 ≤ `3 s` | ≥ 20 次采样取 P95 |
| NFR-01 | 非求解类 REST（模型/任务列表与详情、结果 JSON、取消） | 双副本，含限流发生期间 | P95 ≤ `200 ms` | ≥ 50 次采样取 P95 |
| NFR-01 | N-1 对象复用解析次数 | 40 故障任务 | 模型解析次数 = `1` | 单测调用计数断言 + 运行期读取计数/指标 |
| NFR-02 | 每副本资源上限 | 双副本 Compose | `cpus ≤ 2`、`mem_limit ≤ 1.5 GB`；每副本并发求解 ≤ `2`、排队 ≤ `10` | Compose/`docker inspect` 核对 + 运行期 `executor_*` 采样 |
| NFR-02 | 限流保护与零 OOM | 阶梯并发 `1/12/24/48`，`SC_SIM_RATE_LIMIT_ENABLED=true` | 超限 `429` + `SIM-429-001`；`OOMKilled=false`；容器内存 ≤ `1.5 GB`；`core`/`edge` 峰值 ≤ 上限 `95%` | `docker stats`/`docker inspect` 采样 + 429 计数统计 |
| NFR-02 | 系统在飞容量 | 双副本基线 | `24`（单副本存活 `12`） | 在飞 `24` 时第 `25` 个 `429` 的可重复性验证（10 次一致） |
| NFR-03 | 双副本 HA / 接管 | `docker kill` 单副本 × 3 轮 | 新任务成功率 `100%`；未确认任务由存活副本接管 | ≥ 20 次提交统计 + `docker kill` 演练记录 |
| NFR-03 | MTTR | 强杀单副本后恢复 | **`t1 - t0 ≤ 30 s`**（3 次取最大） | `t0`=`docker kill` 返回时刻；`t1`=该副本 `/actuator/health=UP` 且消费者组成员 = 2 的时刻；时间戳与命令归档 |
| NFR-03 | 全副本不可用降级 | 双副本全停 ≥ `5 min` | `POST /tasks` → `503` + `SIM-503-001` 且 ≤ `2 s`；主业务可用率 `100%`；`connectivity` 零修改 | 降级期请求统计 + 轨道 B 回归 100% |
| NFR-04 | 零 SQL 注入 | 6 类 payload × 全部输入面 | 无 `5xx`、无越权数据、无表结构变化；拦截率 `100%` | 逐输入面请求统计 + `information_schema` 比对 |
| NFR-04 | 零 XSS | 4 类 payload × 全部展示面（含运维面板） | DOM `script` = 0、事件属性 = 0、哨兵未置位 | 浏览器自动化断言 + 控制台无执行报错 |
| NFR-04 | 零 XXE | 上传入口 4 类载荷 | 外连请求 = 0、本地文件读取 = 0；拦截率 `100%`（`400` + `SIM-400-003`） | 诱饵 HTTP 端点与诱饵文件观测 + 审计条数核对 |
| NFR-04 | 未授权/越权拦截率 | 4 角色 + 撤权 + 无/过期 JWT × 全端点 | 拦截率 `100%`（`401`/`403` + 冻结码），非 `401`/`403` 次数 = 0 | 矩阵全量统计（A-S3-3、A-S3-11、A-S3-12） |
| NFR-04 | 关键操作审计覆盖率 | 登录、角色授予/撤销、模型上传/删除、任务提交/取消、`429`/`503`、告警生成 | 覆盖率 `100%`（缺失 = 0） | 审计记录与请求日志逐条比对 |
| NFR-05 | 新增核心业务代码覆盖率 | `core`/`simulation-service` 模块顶层 `test/` 1:1 单测 | 行/语句覆盖 ≥ `75%`；`simulation-service` 不低于 `4.4.3` 实测 `85.14%`；**必须归档** `jacoco.csv` | JaCoCo 报告 + CSV 实算，命令与输出留痕 |
| NFR-05 | 启动上下文单测 | 模块顶层 `test/` 含 Spring 启动上下文用例（含双副本配置） | 上下文加载通过（失败即门禁不通过） | 单测执行记录 + 用例清单 |
| NFR-05 | 静态代码扫描 | 新增与存量核心代码 | Blocker/Critical = `0`；循环内模型解析/`new Network` = `0` | 静态扫描报告（命令与输出归档） |
| NFR-06 | `4.4.1` + `4.4.2` + `4.4.3` 累积回归通过率 | `4.4.4`，单机 Docker 双副本 | `100%`（失败 0、`SKIP` 0） | 三轨全量执行结果统计 |
| NFR-06 | PowSyBl 基准回归通过率 | `IEEE_14/30/118` AC/DC + `IEEE_30` N-1 `C-001..C-040` 与 `manifest` 对比（运行容差 `1e-6`，断言容差 `1e-4`） | `100%` | `tests/qa-suite/regression-powsybl/` 数值断言统计 |
| NFR-06 | EC1 冒烟可重复性 | 干净环境 `docker compose up` 后 `E-1 ~ E-14` 完整模式 | 连续 3 次 `exit 0`，单次 ≤ `180 s` | 冒烟脚本计时与退出码记录 |
| NFR-06 | 干净环境复现 | 干净卷 `xinfra.sh reset --up --seed && xcontainers.sh up` 至 EC1 `exit 0` | 一次成功、无手工步骤；总耗时 ≤ `10 min` | 计时 + 日志归档 |
| 通用 | 内存水位 | 3 轮 × 24 任务压测 + 静置 `60 s` | 副本堆增幅 ≤ `15%`；静置三点差异 ≤ `5%`；`core`/`edge` 峰值 ≤ 上限 `95%`、`OOMKilled=false` | 指标采样与 RSS/`docker stats` 原始数据 |

---

## 7. 冻结自检清单（本文件一致性）

| # | 检查项 | 结论 |
| --- | --- | --- |
| 1 | 本文件为唯一新增文件，未修改 `Product Backlog 与 Use Case 模型.md`、`团队共享术语与接口契约基线.md`、`contracts/**`、`sprint1-backlog.md`、`sprint2-backlog.md` | 通过（新建文件，无其他写入） |
| 2 | PBI-13 ~ PBI-18 均含 Epic、优先级、关联 UC、目标 Sprint 与可验证 AC（`AC-13-1 ~ AC-18-12`，共 75 条含挂账 AC） | 通过（§2.1、§2.2、§2.3、§2.4） |
| 3 | Sprint 2 挂账项 5 条全部承接并给出可观测关闭判定（`AC-D1 ~ AC-D5`） | 通过（§1.1、§2.3） |
| 4 | 能力开关 11 项与契约 §10.1 及 `4.4.3` 封板快照逐项一致（1 项翻转 `SC_SIM_RATE_LIMIT_ENABLED=false→true` + 10 项保持）；并发参数声明为"每副本生效"并给出 `[1,8]`/`[1,50]`/`[1,3600]` 取值域 | 通过（§3.1、§3.4） |
| 5 | `EngineInfo.features` 5 个冻结布尔字段全 `true` 且未新增字段；`serviceVersion="4.4.4"`、依赖版本锁不变 | 通过（§3.2） |
| 6 | 双副本配置矩阵列出 `simulation-service-1`/`simulation-service-2`、同镜像/同组/同配置/资源配额/健康检查/重启策略/无端口暴露 | 通过（§3.3） |
| 7 | UC-01 ~ UC-10 全部 37 条 MF/AF 路径给出归属与 AC，`UC-05 AF3`、`UC-08 MF/AF1/AF2`、`UC-09 MF/AF1/AF2`、`UC-10 MF/AF1/AF2` 明确为 Sprint 3 收口项 | 通过（§4.1、§4.2） |
| 8 | 错误码全部取冻结 `SIM-xxx-xxx` 值（19 个族内），无自造码；`SIM-429-001` 与 `SIM-503-001` 可达且为门禁项；`SIM-501-001` 仅作开关 overlay 兜底 | 通过（§0、§2.6、§2.7） |
| 9 | 判定优先级覆盖"先校验后限流、先降级后限流、查询不 `429`"并列出可观测顺序 | 通过（§2.6） |
| 10 | 端口统一 `28100`（前端）、`28280`/`28180`（core 容器/dev）、`28193`（dev 仿真服务）、`28290`（edge） | 通过（§0） |
| 11 | 角色枚举仅出现 `SIMULATION_ENGINEER`、`TENANT_ADMIN`、`SYS_ADMIN`、`CUSTOMER_USER`、`RuleEngine`，无同义变体 | 通过（全文核对） |
| 12 | 目标版本 `4.4.4`、镜像 `sconnect/{app,simulation,webconsole}:4.4.4` 全文一致，禁用 `latest` | 通过（§0、§1.1、§5.3 EC1 E-1） |
| 13 | NFR 全部量化（对象/条件/阈值/统计方法），含 MTTR ≤ `30 s`、限流零 OOM、各 P95、覆盖率 ≥ `75%`、干净环境 ≤ `10 min`、EC1 3 次 ≤ `180 s`、回归 100% | 通过（§6） |
| 14 | Stage 2 三轨分工给出目录边界、UC 路径、必测组、红灯脚本、EC1 `E-1 ~ E-14` 升级、`6N+1` 两套变量集（19 + 25）、耦合隐藏边界与 Pairwise；Stage 3 四个纵向切片给出落盘路径与放行条件 | 通过（§5.1 ~ §5.7） |
| 15 | 禁止项逐条可验证（不改 `connectivity/`、`edgeruntime` 行为不变、不直连 PG/Cassandra、禁 Groovy、`VariantManager` 复用、`DOMPurify` 零 XSS、无 `src/test/`、无 Mock 路径） | 通过（§0、`AC-15-11`、`AC-16-3`、`AC-17-4`、`AC-17-11`、`AC-18-4`） |
| 16 | 不新增契约面（无新端点/新枚举/新错误码/新字段名）；运维与治理沿用 `/api/admin/**` 与 Actuator，错误体复用契约 §9.1 `simulationErrorCode`；指标族名为 Micrometer 标准名 | 通过（§0 约束 5、§2.2 AC-13-7/13-8） |
| 17 | 文件内无未完成标记（关键词全文检索命中 0）；**全文无人工签字/审批表栏位**，门禁以命令、退出码与归档日志为据 | 通过（全文检索与结构核对） |

**变更影响声明**：本文件为 `v1.0` 首版冻结，影响 `PBI-13 ~ PBI-18`、`UC-05 AF3`、`UC-08 MF/AF1/AF2`、`UC-09 MF/AF1/AF2`、`UC-10 MF/AF1/AF2`，并影响 Sprint 1/2 既有全部 UC 路径的 Sprint 3 累计回归用例（`TC-*`）与追溯矩阵（37 条路径收口）；同时关闭 Sprint 2 封板报告 §6.2 五条挂账项的验收口径定义（`AC-D1 ~ AC-D5`），并废止 Sprint 2 关于"`SIM-429-001` 不可达、不作门禁"的临时口径。本文件不修改 `docs/02-requirements/contracts/**` 与任何 `v1.0` 基线文件；后续若需变更（如容量口径、MTTR 统计方法、`6N+1` 变量集或判定优先级），须先回退 `ba` 更新本文件并标注影响 `PBI/UC/TC`，再通知 `scrum-master` 与三轨 `tester-*`。

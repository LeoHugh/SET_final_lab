# Sprint 1（4.4.2）Backlog 与验收清单冻结

> 文档位置：`docs/02-requirements/sprint1-backlog.md`
> 版本：`v1.0`（Sprint 1 可执行输入冻结，2026-12-23）
> 交付基线：`sconnect-4.4.1-SNAPSHOT` → `sconnect-4.4.2`；分支 `feature/sprint1-plan`（宿主机切分，容器内不执行 git）
> 上游冻结依据：
> - `AGENTS.md`（构建基线、写入边界、五步闭环、诚实红线）
> - `docs/02-requirements/Product Backlog 与 Use Case 模型.md`（Sprint 0 封板，PBI-01~PBI-18 与 UC-01~UC-10）
> - `docs/02-requirements/团队共享术语与接口契约基线.md` `v1.0`（重点 §2、§5、§6、§7、§8、§9、§10、§11）
> - `docs/02-requirements/contracts/openapi-simulation.v1.json`（OpenAPI 3.0.3 / `1.0.0`，12 paths / 15 operations）
> - `docs/02-requirements/contracts/asyncapi-simulation.v1.json`（AsyncAPI 2.6.0 / `1.0.0`，4 channels）
> - `docs/02-requirements/contracts/simulation-flags.defaults.env`（11 项 Sprint 1 默认值）
> - `docs/02-requirements/contracts/fixtures/*.v1.json`（8 个冻结 v1 夹具）
> - `docs/03-process/流程与配置管理手册.md`（表 2 EC1/EC2、表 5、§6）
> - `templates/交付与度量模板集.md`（第 1 节 7 列用例表、第 2 节 UC×TC 矩阵）
> - `docs/04-baseline/Sprint0_基线与封板报告.md`（PowSyBl 7.5.0 / open-loadflow 3.0.2 / IEEE 14/30/118 基准快照）
> 范围约束：本文件是 Sprint 1 唯一新增的冻结输入，**不修改**任何 v1.0 契约文件、夹具、Product Backlog 或其他文件；与契约基线冲突时以契约基线 `v1.0` 为唯一裁决。
> 状态声明：本文件只冻结"可执行输入基准"，不含任何已执行测试结论；门禁放行一律以真实命令、退出码与归档日志（`reports/`、`docs/04-baseline/`）为准。

---

## 0. 硬约束速查（与契约基线逐字一致）

| 项 | 冻结值 | 依据 |
| --- | --- | --- |
| 目标版本 / Sprint | `4.4.2` / Sprint 1（PBI-01 ~ PBI-06） | Product Backlog §6 |
| 仿真服务 | 服务名/Compose 名 `simulation-service`；Maven `artifactId=simulation`；代码落 `deliverable/productservices/src/pom.xml`；镜像 `sconnect/simulation:4.4.2`；**禁止**新建 `deliverable/productservices/simulation-service/` | AGENTS.md §1、契约 §1.3/§3 |
| 前端端口 | `VITE_PORT=28100`（`deliverable/webconsole/src/apps/console/.env.development`） | AGENTS.md §1、手册 §6 |
| core 端口 | 本地 dev `http://localhost:28180`；容器 demo `http://localhost:28280`（OpenAPI `servers`） | openapi-simulation.v1.json `servers` |
| 仿真服务端口 | 仅 Docker 内网可达，dev 进程 `:28193`；不配置 Nginx 路由、不对外暴露业务端点 | 契约 §7.1、融合架构图开发环境拓扑 |
| Kafka | `sim.task.req`（`core` → `simulation-service`，消费组 `simulation-service`）、`sim.task.res`（`simulation-service` → `core`，消费组 `core-simulation-result`）；Key = `taskId`；`schemaVersion="1.0"`；单条 < 1 MB；Broker dev `:28154/:28155/:28156` | 契约 §6.7、融合架构图 |
| 用户侧基路径 / 内部基路径 | `/api/simulation/**`（仅 `core` 提供，JWT + 租户） / `/internal/simulation/v1/**`（仅内网，`X-Internal-Token`） | 契约 §7.1、§7.4 |
| 角色枚举 | `SIMULATION_ENGINEER`（新增）、`TENANT_ADMIN`、`SYS_ADMIN`、`CUSTOMER_USER`、内部参与者 `RuleEngine` | 契约 §2 |
| 状态枚举 | `PENDING`、`RUNNING`、`SUCCEEDED`、`FAILED`、`TIMEOUT`、`CANCELLED`（终态不可回退，仅 `core` 写主库并推 WS） | 契约 §5.1 |
| 任务类型 / 潮流模式 / 模型来源 | `LOAD_FLOW`（`N1_SECURITY_ANALYSIS` 在 Sprint 1 未启用）；`AC`、`DC`；`BUILT_IN`（`UPLOAD` 在 Sprint 1 不可产生） | 契约 §5.2、§10.2 |
| 内置算例枚举 | `IEEE_14`、`IEEE_30`、`IEEE_118` | 契约 §5.2 |
| 错误码族（19 个，逐字冻结） | `SIM-400-001`、`SIM-400-002`、`SIM-400-003`、`SIM-400-004`、`SIM-400-005`、`SIM-401-001`、`SIM-403-001`、`SIM-403-002`、`SIM-404-001`、`SIM-404-002`、`SIM-404-003`、`SIM-408-001`、`SIM-409-001`、`SIM-422-001`、`SIM-429-001`、`SIM-500-001`、`SIM-501-001`、`SIM-503-001`、`SIM-503-002` | 契约 §9.2、OpenAPI `SimulationErrorCode`（`SIM-400-002`/`SIM-400-004` 属 Sprint 2 上传路径，Sprint 1 在 `501` 之后不可达，取值仍为冻结基线） |
| 共享存储路径 | 模型 `simulation/models/{tenantId}/{modelId}/model.xiidm`；结果 `simulation/results/{taskId}/result.json`；图形 `simulation/results/{taskId}/diagram-sld.svg` 与 `simulation/results/{taskId}/diagram-nad.svg` | 契约 §8.1 |
| 代码/测试位置 | 所有测试位于模块顶层 `test/`，仓库不存在 `src/test/`；QA 资产落 `tests/qa-suite/` | AGENTS.md §1 |
| 禁止项 | 修改 `deliverable/connectivity/`；改变 `deliverable/edgeruntime/` 既有行为；`simulation-service` 直连 PostgreSQL/Cassandra；启用 PowSyBl Groovy 脚本；Nginx 旁路 `core` 直连仿真服务 | AGENTS.md §1 |
| 依赖锁定 | `powsybl-core` / `iidm-api` / `iidm-impl` `7.5.0`、`powsybl-open-loadflow` `3.0.2`、`powsybl-math-native` `1.5.0`、`powsybl-single-line-diagram-core` `5.7.0`（Sprint 2 使用） | Sprint0_基线与封板报告 区块 2 |

---

## 1. Sprint 1 目标与 4 个垂直切片拆解

### 1.1 Sprint 1（`4.4.2`）目标

在 `sconnect-4.4.1-SNAPSHOT` 基础上交付"可登录、角色隔离、统一导航、可运行内置 IEEE 算例 AC/DC 潮流"的最小完整融合版本，同时固化 `4.4.1` 基线回归与 EC1 冒烟门禁：

1. 新增 `SIMULATION_ENGINEER` 角色与数据库迁移，`SIMULATION_ENGINEER` 与 `CUSTOMER_USER` / `TENANT_ADMIN` / `SYS_ADMIN` 权限边界按契约 §7.2 生效（写入为真实能力，非 Stub）。
2. 激活 `deliverable/productservices/src` 为独立 Java 25 / Spring Boot 3.5.15 服务 `simulation-service`（`artifactId=simulation`，镜像 `sconnect/simulation:4.4.2`），集成 PowSyBl 7.5.0 + OpenLoadFlow 3.0.2，跑通 `sim.task.req` / `sim.task.res` 异步闭环与 `PENDING → RUNNING → SUCCEEDED/FAILED` 状态机。
3. 内置 IEEE 14/30/118 标准算例可列举、可实例化为本租户模型快照，AC（Newton-Raphson）/ DC 潮流结果与 Sprint 0 基准快照在 `1e-4` 容差内一致。
4. `webconsole` 统一登录与"电网仿真"路由树按角色显隐，前端端口统一 `28100`，全部 `/api/simulation/**` 经 `core` 鉴权代理，零 Nginx 旁路。
5. 单机 Docker 单副本编排可一键拉起全套融合平台，EC1 冒烟脚本含仿真链路并可在失败时阻断流水线；`4.4.1` 原功能回归 100%。

Sprint 1 明确**不**交付（边界以契约 §10.2 为准）：自定义模型上传（PBI-07）、局部工况编辑（PBI-08）、N-1 安全分析（PBI-09）、SVG 单线图（PBI-10）、真实规则引擎告警落库（PBI-11）、任务取消与 60s 超时（PBI-12）、运维聚合面板（PBI-13）、并发限流与 `429`（PBI-14）、双副本 HA 与故障切换（PBI-15）。

### 1.2 四个垂直切片拆解表

| 切片 | 范围（PBI） | 主要交付物与落盘路径 | 上游依赖 | 完成定义（DoD） | 契约锚点 |
| --- | --- | --- | --- | --- | --- |
| **Slice 1 — 角色与迁移** | PBI-01 | `deliverable/core/src/migrator/`（幂等迁移脚本：`SIMULATION_ENGINEER` 角色 + 仿真模型/任务表）；`core` `Authority` 枚举新增独立值 | Sprint 0 封板基线、`4.4.1` 109 张表种子数据 | 迁移连续执行两次 exit 0 且无重复记录；管理接口可创建用户并分配 `SIMULATION_ENGINEER`；`core/dao` 为主库唯一写入方 | §2 角色表、§5 枚举、§7.2 RBAC |
| **Slice 2 — 仿真服务引擎与 Kafka** | PBI-03、PBI-04（内置算例资产与 `BuiltInCaseDescriptor` 服务端能力）、PBI-05（求解器与结果文件） | `deliverable/productservices/src/pom.xml`（`artifactId=simulation`）、`simulation-service` 独立镜像 `sconnect/simulation:4.4.2`；内置 IEEE 14/30/118 IIDM 资源；`/internal/simulation/v1/**`、`/actuator/health`、Kafka 消费者/生产者、`SharedStorage` 写入 | Slice 1（角色与表结构契约的联调依赖） | 独立 `mvn -B package` exit 0 且不污染 `core` 依赖树；`/actuator/health=UP`（含 KLU 自检）；`sim.task.req` → PowSyBl 求解 → `result.json` → `sim.task.res` 闭环；`GET /internal/simulation/v1/engine` 如实反映 Sprint 1 `features` | §6.7–6.9、§7.4、§8.1–8.2、§5.1 |
| **Slice 3 — core 编排与鉴权代理** | PBI-02（服务端鉴权代理）、PBI-03（任务落库/状态机/WS）、PBI-04（模型端点）、PBI-05（任务与结果端点） | `deliverable/core/src`：`/api/simulation/**` 12 个端点、`/api/ws` `SIMULATION_TASK_STATUS` 推送、JWT + 租户过滤、主库状态机、本地消息表投递、能力开关拦截 | Slice 1（角色）、Slice 2（Kafka 闭环） | 全部 12 路径按 OpenAPI 返回码工作；普通用户直调 `403`（`SIM-403-001`）、跨租户 `403`（`SIM-403-002`）、未认证 `401`（`SIM-401-001`）；Stub 能力返回 `501` + `SIM-501-001`；状态只由 `core` 写主库并推 WS | §7.1–7.3、§9.1–9.2、§10.1 |
| **Slice 4 — webconsole 门户与单机部署接入** | PBI-02（登录与动态导航）、PBI-06（单机 Docker 编排与 EC1 冒烟接入） | `deliverable/webconsole/src`：`VITE_PORT=28100`、"电网仿真"路由树按角色显隐、仿真模型/任务/结果页（含 Stub 隐藏规则）；`script/deploy/` 单机 Compose 追加 `simulation-service`（单副本）；`tests/qa-suite/ec1/smoke.sh` 仿真断言扩展点（由 `tester-reg-a` 落盘） | Slice 3（API 可用）、Slice 2（服务可启动） | `28100` 前端登录后按角色显隐菜单；Nginx/Vite 仅代理 `/api` 与 `/api/ws` 到 `core`；`docker compose up` 后 EC1 冒烟全通且无 `[skip]` 仿真项 | §7.1–7.2、EC1 门禁（手册表 2）、NFR-06 |

**PBI-06 跨切片门禁职责（非独立切片）：** PBI-06 的 `4.4.1` 基线回归集与 EC1 冒烟脚本由 `tester-reg-a` 在 Stage 2 先落盘到 `tests/qa-suite/regression-sconnect/` 与 `tests/qa-suite/ec1/`；其执行证据是 Slice 1–4 全部合入后的 Sprint 1 准出门禁，不单独构成第五个切片。

### 1.3 切片依赖与串行顺序

| 顺序 | 步骤 | 责任角色 | 放行条件（可复查证据） |
| --- | --- | --- | --- |
| 1 | 本文件冻结（需求/验收输入） | `ba` | `docs/02-requirements/sprint1-backlog.md` 落盘且自检清单全过 |
| 2 | 三轨测试用例 + 失败红灯脚本落盘（先于实现） | `tester-int` / `tester-reg-a` / `tester-reg-b` | 7 列用例表、UC×TC 矩阵、红灯脚本在 `4.4.1` 基线上真实 `exit != 0` |
| 3 | Slice 1 → Slice 2 → Slice 3 → Slice 4 实现 + 模块顶层 `test/` 1:1 单测 | `dev` | 独立构建 exit 0；core 依赖树无 `powsybl`；单测与实现 1:1 |
| 4 | 契约 Mapping 核对 | `scrum-master` | 实现字段/枚举/错误码与契约 `v1.0` 逐项对齐 |
| 5 | 三轨执行与缺陷提交 | `tester-*` | 失败用例落 `BUG-<模块>-<四位序号>` 缺陷单 |
| 6 | 缺陷修复 | `dev` | 缺陷单 `FIXED` 且复测 `VERIFIED` |
| 7 | EC1 冒烟 + Sprint 1 报告 | `scrum-master` | 命令 + 退出码 + 归档日志（`reports/`、`docs/04-baseline/`） |

---

## 2. PBI-01 ~ PBI-06 逐项映射

### 2.1 映射总表（Epic / 优先级 / UC 路径 / 契约锚点 / 枚举与错误码 / 目标 Sprint）

| PBI | Epic | 优先级 | UC 与具体 MF/AF 路径 | 冻结 OpenAPI 锚点（operationId + path） | 冻结 AsyncAPI / 通道锚点 | 关键枚举与错误码 | 目标 Sprint |
| --- | --- | --- | --- | --- | --- | --- | --- |
| **PBI-01** | EPIC-01 | P0 | UC-01 MF（统一登录获取 JWT、经 `core` 鉴权）；UC-08 MF（管理员创建用户并分配 `SIMULATION_ENGINEER` 与租户归属）；UC-08 AF2（禁止跨租户授权并写安全审计日志） | 契约 §2/§7.2；全部 `/api/simulation/**` 的 `x-allowed-roles`；`BearerAuth` | — | `SIMULATION_ENGINEER`、`CUSTOMER_USER`、`TENANT_ADMIN`、`SYS_ADMIN`；`SIM-403-001`、`SIM-403-002`、`SIM-401-001` | Sprint 1 (`4.4.2`) |
| **PBI-02** | EPIC-01 | P0 | UC-01 MF（按角色渲染导航、`/api/simulation/**` 经 `core`）；UC-01 AF1（普通用户无菜单 + 直调 `403`）；UC-01 AF2（JWT 过期/篡改 `401`）；UC-01 AF3（跨租户 `403`） | 全部 12 paths：`listBuiltInCases` (`GET /api/simulation/models/built-in`)、`instantiateBuiltInCase`、`uploadGridModel`、`listGridModels`、`getGridModel`、`deleteGridModel`、`createSimulationTask`、`listSimulationTasks`、`getSimulationTask`、`cancelSimulationTask`、`getSimulationTaskResult`、`getSimulationTaskDiagram` | `/api/ws#SIMULATION_TASK_STATUS`（`SimulationTaskStatusEvent`） | `SIM-401-001`、`SIM-403-001`、`SIM-403-002` | Sprint 1 (`4.4.2`) |
| **PBI-03** | EPIC-01 | P0 | UC-02 MF（`PENDING` 落库 → `sim.task.req` → 求解 → 结果落盘 → `sim.task.res` → `core` 更新主库 + WS 推送）；UC-02 AF1（求解/模型异常回传 `FAILED` + 结构化错误码）；UC-02 AF3（按 `taskId` 幂等、不重复求解/写库） | `getInternalEngineInfo` (`GET /internal/simulation/v1/engine`)、`getInternalTaskStatus` (`GET /internal/simulation/v1/tasks/{taskId}/status`)、`createSimulationTask` (`POST /api/simulation/tasks`)、`getSimulationTask`、`getSimulationTaskResult` | `sim.task.req`（`publishSimTaskRequest` / `SimTaskRequestMessage`）、`sim.task.res`（`consumeSimTaskResponse` / `SimTaskResponseMessage`）、`/api/ws#SIMULATION_TASK_STATUS` | `PENDING/RUNNING/SUCCEEDED/FAILED/TIMEOUT/CANCELLED`；`SIM-503-001`、`SIM-503-002`、`SIM-500-001`、`SIM-422-001`、`SIM-409-001` | Sprint 1 (`4.4.2`) |
| **PBI-04** | EPIC-02 | P0 | UC-03 MF（选用内置 IEEE 14/30/118 算例，`core` 生成模型快照并记录哈希）；UC-03 AF3（删除被历史任务引用的模型采用逻辑软删除，历史任务可凭 `modelSha256` 追溯） | `listBuiltInCases`、`instantiateBuiltInCase` (`POST /api/simulation/models/built-in/{caseCode}/instantiate`)、`listGridModels` (`GET /api/simulation/models`)、`getGridModel` (`GET /api/simulation/models/{modelId}`)、`deleteGridModel` (`DELETE /api/simulation/models/{modelId}`) | — | `BuiltInCase` (`IEEE_14`/`IEEE_30`/`IEEE_118`)、`ModelSourceType` (`BUILT_IN`)、`ModelFormat` (`XIIDM`)；`SIM-404-001`、`SIM-403-002`、`SIM-501-001` | Sprint 1 (`4.4.2`) |
| **PBI-05** | EPIC-02 | P0 | UC-04 MF（提交 `LOAD_FLOW` AC/DC 任务、收敛并展示母线/支路/网损）；UC-04 AF1（参数越界/非法在提交前拦截且不落库）；UC-04 AF2（AC 不收敛返回 `MAX_ITERATION_REACHED`）；UC-04 AF3（Sprint 1 子集：不同参数提交各自保留参数快照，元件级局部编辑属 Sprint 2 PBI-08） | `createSimulationTask`、`listSimulationTasks`、`getSimulationTask`、`getSimulationTaskResult` (`GET /api/simulation/tasks/{taskId}/result`) | `sim.task.req` / `sim.task.res` 的 `parameters`（`LoadFlowParameters`）与 `result.summary` | `LoadFlowMode` (`AC`/`DC`)、`ViolationType`、`ViolationSeverity`；`SIM-400-001`、`SIM-422-001`、`SIM-409-001`、`SIM-404-003` | Sprint 1 (`4.4.2`) |
| **PBI-06** | EPIC-01 | P0 | UC-01 MF（EC1 冒烟覆盖登录与仿真入口）；UC-02 MF（EC1 冒烟覆盖 IEEE 14 潮流异步闭环） | 全部 12 paths 被 EC1 冒烟子集覆盖（健康、登录、内置列表、实例化、提交、查结果） | `sim.task.req` / `sim.task.res` 闭环被冒烟覆盖 | 全部冻结枚举/错误码；`SIM-401-001`、`SIM-403-001` | Sprint 1 (`4.4.2`) |

### 2.2 逐 PBI 可观测验收标准（Sprint 1 门禁口径）

> 本节 AC 均可由黑盒观察（HTTP 状态码 / 响应字段 / 共享存储文件 / Kafka 报文 / 结构化日志 / 构建与依赖树命令）判定；数值断言统一使用 `1e-4` 容差（绝对值或相对值，见 §4.4），禁止字符串化精确比对。

**PBI-01（角色与迁移）**

- **AC-01-1 迁移幂等**：在 `4.4.1` 基线库上连续两次执行 `core/migrator` 迁移，两次均 `exit 0`；既有 109 张表的结构与数据不变；仿真相关新增表与 `SIMULATION_ENGINEER` 角色记录存在且不重复（角色标识唯一约束冲突数 = 0）。
- **AC-01-2 角色可分配**：管理员账号通过平台既有 `/api/admin/**` 能力（契约 §7.2 注）创建用户并分配 `SIMULATION_ENGINEER` 与租户归属；该用户登录后 JWT 的 authority 含 `SIMULATION_ENGINEER`；随后 `GET /api/simulation/models/built-in` 返回 `200`；新建用户与该授权写入可复查审计日志。
- **AC-01-3 主库写入边界**：`simulation-service` 依赖树（`mvn -B dependency:tree`）不含 PostgreSQL / Cassandra 驱动，Compose 中未向其注入任何数据库连接串；任务状态与模型元数据仅由 `core/dao` 写入（代码路径与运行期同时核对）。
- **AC-01-4 角色实现方式**：`Authority` 枚举新增独立常量 `SIMULATION_ENGINEER`（与契约 §2 逐字一致），未复用 `CUSTOMER_USER`、未以散落字符串硬编码替代（静态扫描可核对）。
- **AC-01-5 授权边界生效**：被分配 `SIMULATION_ENGINEER` 的用户仅可提交/查询本租户仿真资源；无该角色的 `CUSTOMER_USER` 调用任何 `/api/simulation/**` 返回 `403` + `SIM-403-001`；跨租户授权尝试被拒绝并写安全审计日志（UC-08 AF2）。

**PBI-02（统一登录、动态导航、零旁路鉴权）**

- **AC-02-1 端口与代理**：`deliverable/webconsole/src/apps/console/.env.development` 中 `VITE_PORT=28100`；Nginx 与 Vite 代理配置中仅存在指向 `core` 的 `/api` 与 `/api/ws` 规则，不存在指向 `simulation-service` 的上游（配置文本核对 + 运行期直连验证）。OpenAPI `servers` 对应的 `28180`（dev）与 `28280`（containers demo）均可访问 `/api/simulation/**`。
- **AC-02-2 菜单按角色显隐**：`SIMULATION_ENGINEER` 登录后可见"电网仿真"导航并可进入其路由；`CUSTOMER_USER` 登录后侧边导航无仿真入口；手工访问仿真路由不渲染业务数据。
- **AC-02-3 零旁路**：带 `X-Internal-Token` 的 `/internal/simulation/v1/**` 仅 `core` 可调用；无 token 访问 `/internal/simulation/v1/engine` 返回 `401`；容器网络外不可达该路径；`/api/simulation/**` 不由 `simulation-service` 提供。
- **AC-02-4 认证/越权矩阵**：无 JWT → `401` + `SIM-401-001`；过期或被篡改 JWT → `401` + `SIM-401-001` 且前端强制重登；`CUSTOMER_USER` → `403` + `SIM-403-001`；跨租户访问他租户 `taskId`/`modelId` → `403` + `SIM-403-002`（不泄露资源是否存在）；`TENANT_ADMIN`/`SYS_ADMIN` 仅按 §7.2 行权限读取/取消/干预，不得提交任务或上传/实例化/删除模型。
- **AC-02-5 响应时延**：登录 + 菜单加载端到端 P95 ≤ `500 ms`（单机 Docker，连续 ≥ 20 次请求取 P95）。

**PBI-03（`simulation-service` 骨架与异步调度契约）**

- **AC-03-1 独立构建与依赖隔离**：`deliverable/productservices/src` 下 `mvn -B package` `exit 0`；`core` 侧 `mvn -B dependency:tree` 中 `powsybl` 命中数 = 0；`core` 不反向依赖 `productservices`；镜像 Tag `sconnect/simulation:4.4.2`（禁用 `latest`）。
- **AC-03-2 引擎就绪**：`GET /actuator/health` 返回 `UP`（`UP` 前完成 PowSyBl / OpenLoadFlow 初始化与 KLU 原生库自检）；KLU 加载失败时返回 `DOWN` 并在日志输出明确原因；无 `UnsatisfiedLinkError`。
- **AC-03-3 引擎能力如实申报**：`GET /internal/simulation/v1/engine` 返回 `200`，`serviceVersion="4.4.2"`、`powsyblVersion="7.5.0"`、`solverName="open-loadflow"`、`solverVersion="3.0.2"`、`jvmVersion="25"`，`supportedFormats` 含 `XIIDM`，`features` 恰为 Sprint 1 取值（见 §3.2）。
- **AC-03-4 Kafka 闭环**：`POST /api/simulation/tasks`（`LOAD_FLOW` / `AC` / 内置 `IEEE_14` 模型）→ `202` 且响应 `status=PENDING`、`progressPercent=0`；`sim.task.req` 报文 Key = `taskId`、`schemaVersion="1.0"`、通过 AsyncAPI `SimTaskRequestMessage` schema 校验；`simulation-service` 先发 `RUNNING`（`progressPercent=10`）再发终态；终态 `SUCCEEDED` 时 `result.resultObjectKey` 指向 `simulation/results/{taskId}/result.json` 且 `resultSha256` 与实际文件哈希一致。
- **AC-03-5 状态只由 `core` 写主库并经 WS 推送**：任务状态变化序列 `PENDING → RUNNING → SUCCEEDED` 仅体现在 `core` 主库；`/api/ws` 收到 `SIMULATION_TASK_STATUS` 事件（字段符合 `SimulationTaskStatusEvent`）；`GET /api/simulation/tasks/{taskId}` 与 WS 的 `status`/`progressPercent` 一致（REST 为唯一事实来源）。
- **AC-03-6 幂等与乱序**：对同一 `taskId` 重放 `sim.task.req` → `simulation-service` 不重复求解（仅一条执行记录、结果文件不二次写入），重发同一终态事件；`core` 在任务已终态后再收到 `RUNNING` 消息时忽略并记录指标，主库状态不回退。
- **AC-03-7 `FAILED` 结构化回传**：AC 不收敛（见 AC-05-8）→ 终态 `FAILED`、`progressPercent=100`、`result=null`、`error.code="SIM-422-001"`、`error.reason="MAX_ITERATION_REACHED"`、`error.retryable=false`；`core` 落库 `error` 与状态 `FAILED`；`GET .../result` 返回 `409` + `SIM-409-001`。
- **AC-03-8 服务不可用语义**：当 `simulation-service` 健康检查 `DOWN` 或 `sim.task.req` 投递失败且无法登记待发消息时，`POST /api/simulation/tasks` 返回 `503` + `SIM-503-001`（禁止返回 `202` 后任务永久停留 `PENDING`）；引擎初始化失败类错误归一化为 `SIM-503-002`。
- **AC-03-9 消息幂等与重试**：`sim.task.req` 生产者 `acks=all` + `enable.idempotence=true`；失败重试预算 3 次后发布 `FAILED`（不无限阻塞）；`core` 本地消息表保证"落库成功即最终投递"。
- **AC-03-10 `UPLOAD` 无入口**：Sprint 1 不存在 `sourceType=UPLOAD` 的模型；引用不存在 `modelId` 的任务提交返回 `404` + `SIM-404-001`。

**PBI-04（内置标准 IEEE 算例）**

- **AC-04-1 列表与拓扑统计**：`GET /api/simulation/models/built-in` 返回 `200`，恰有 3 个 `BuiltInCaseDescriptor`：`IEEE_14`（`busCount=14`、`branchCount=20`、`generatorCount=5`）、`IEEE_30`（`30`/`41`/`6`）、`IEEE_118`（`118`/`186`/`54`）；三项 `format="XIIDM"`；`sha256` 为 64 位小写十六进制且与共享存储中对应 `model.xiidm` 的实际哈希一致；`sizeBytes ≥ 1` 且 ≤ `20971520`。
- **AC-04-2 实例化**：`POST /api/simulation/models/built-in/{caseCode}/instantiate` → `201` `GridModelResponse`，其中 `sourceType="BUILT_IN"`、`builtInCase=caseCode`、`format="XIIDM"`、`deleted=false`、`tenantId` 等于调用者租户、`objectKey="simulation/models/{tenantId}/{modelId}/model.xiidm"`、`busCount/branchCount/generatorCount/sha256/sizeBytes` 与对应 descriptor 完全一致；共享存储文件存在且哈希可复算。
- **AC-04-3 重复实例化**：同一 `caseCode` 再次实例化返回新的独立 `modelId` 快照，统计与哈希与 descriptor 一致，两快照 `objectKey` 各自独立，无跨租户路径混用。
- **AC-04-4 异常码**：未知 `caseCode` → `404` + `SIM-404-001`；查询/删除不存在或已删除 `modelId` → `404` + `SIM-404-001`；跨租户 `modelId` → `403` + `SIM-403-002`。
- **AC-04-5 分页与软删除**：`GET /api/simulation/models` 支持 `page`（≥0，默认 0）、`size`（`1..100`，默认 20）、`sourceType`、`format`、`includeDeleted`（默认 `false`），返回 `GridModelPageResponse`（`items`/`total`/`page`/`size`）；`page=-1`、`size=0`、`size=101` → `400` + `SIM-400-001`；`DELETE /api/simulation/models/{modelId}` → `204`，此后默认列表不含该项、`includeDeleted=true` 可见且 `deleted=true`；被历史任务引用的模型软删除后，历史任务的 `modelSha256` 与结果文件仍可读（契约 §6.6/§8.1）。
- **AC-04-6 角色矩阵**：`instantiate` 与 `delete` 仅 `SIMULATION_ENGINEER` 成功，`TENANT_ADMIN`/`SYS_ADMIN`/`CUSTOMER_USER` 返回 `403` + `SIM-403-001`；三个角色（`SIMULATION_ENGINEER` 本租户、`TENANT_ADMIN`/`SYS_ADMIN` 只读）调用 `listBuiltInCases`、`listGridModels`、`getGridModel` 的可见范围符合 §7.2。

**PBI-05（基础 AC / DC 稳态潮流与结果查询）**

- **AC-05-1 IEEE 14 AC 基线**：`IEEE_14` + `mode=AC` + 默认参数任务终态 `SUCCEEDED`；结果 `loadFlow.converged=true`、`loadFlow.summary.busCount=14`、`branchCount=20`、`totalGenerationMw=272.393272`、`totalLoadMw=259.0`、`totalLossMw=13.393272`（`1e-4` 容差内）；`iterationCount` 为正整数且 ≤ `maxIterations`。
- **AC-05-2 IEEE 30 AC 基线**：`IEEE_30` + `mode=AC`：`busCount=30`、`branchCount=41`、`totalGenerationMw=300.951635`、`totalLoadMw=283.4`、`totalLossMw=17.551635`（`1e-4` 容差内）。
- **AC-05-3 IEEE 118 AC 基线**：`IEEE_118` + `mode=AC`：`busCount=118`、`branchCount=186`、`totalLossMw=132.612554`（`1e-4` 容差内）；其余 `summary` 字段与 `tests/qa-suite/regression-powsybl/ieee/manifest.json` 的 AC 快照在 `1e-4` 容差内一致。
- **AC-05-4 DC 模式**：`IEEE_14`（及 `IEEE_30`/`IEEE_118`）`mode=DC` 任务 `SUCCEEDED`；`loadFlow.mode="DC"`、`converged=true`；`buses` 中 DC 无法给出的 `voltageKv`/`voltagePu`/`angleDeg` 允许为 `null`（字段必须存在）；`branches` 负载率与 `summary.totalLossMw` 与 manifest DC 快照在 `1e-4` 容差内一致。
- **AC-05-5 结果结构与排序**：`GET /api/simulation/tasks/{taskId}/result` 返回 `200` `SimulationResult`，通过 OpenAPI `SimulationResult` schema 校验；`buses` 按 `busId` 升序、`branches` 按 `branchId` 升序、`violations` 按 `phase`→`contingencyId`→`violationId` 升序；`schemaVersion="1.0"`、`taskType="LOAD_FLOW"`、`securityAnalysis=null`、`diagram=null`；`result.json` 文件内容与 REST 响应一致（UI 页面展示与 REST 一致，双通道核对）。
- **AC-05-6 结果获取前置**：任务为 `PENDING`/`RUNNING`/`FAILED` 时 `GET .../result` 返回 `409` + `SIM-409-001`；`SUCCEEDED` 但文件缺失返回 `404` + `SIM-404-003`；查询不存在/他租户任务返回 `404` + `SIM-404-002` 或 `403` + `SIM-403-002`。
- **AC-05-7 参数越界拦截（UC-04 AF1）**：任一参数越界（见 §4.5 边界表）→ `400` + `SIM-400-001`，响应含 `status`/`message`/`errorCode`/`timestamp`/`simulationErrorCode`/`traceId`/`details`（`details.field`、`details.rejectedValue`、`details.expected`）；错误响应字段不含堆栈与内部路径；校验失败**不落库**（任务表新增行 = 0）。
- **AC-05-8 不收敛（UC-04 AF2）**：对 `IEEE_14`（或 `IEEE_30`）以 `mode=AC`、`maxIterations=1`（合法区间 `[1,1000]` 内）提交，必须终态 `FAILED` + `error.code="SIM-422-001"` + `error.reason="MAX_ITERATION_REACHED"`；依据 Sprint 0 归档基线（IEEE 14 AC `iterationCount=3`、IEEE 30 AC `iterationCount=4`）单次迭代不足以收敛；不生成 `result.json`；若实现实测单次迭代即收敛，按契约缺陷提交 `BUG` 并回退 `ba` 走契约变更流程，不得由 `dev` 私自改断言。
- **AC-05-9 参数快照与引擎元数据**：任务 `parameters` 保存提交值并补齐默认值（`tolerance=1e-6`、`maxIterations=30`、`loadScale=1.0`、`voltageLimits={0.95,1.05}`、`branchLoadingLimitPercent=100.0`、`generateDiagram=false`、`diagramType="SLD"`、`slackBusId=null`）；`engine` 含 `powsyblVersion="7.5.0"`、`solverName="open-loadflow"`、`solverVersion="3.0.2"`、`jvmVersion="25"`；以不同 `loadScale`（如 `1.0` 与 `1.5`）连续提交两次，两任务各自留存参数快照且结果不同（UC-04 AF3 Sprint 1 子集）。
- **AC-05-10 越限自洽（含 Mock 告警前置）**：`violations` 集合必须与结果文件中数值重算一致：`BRANCH_OVERLOAD` 当且仅当 `loadingPercent > branchLoadingLimitPercent`（`value=loadingPercent`、`limit=branchLoadingLimitPercent`、`unit="%"`）；`BUS_UNDER_VOLTAGE` / `BUS_OVER_VOLTAGE` 当且仅当 `voltagePu` 越出 `voltageLimits.minPu`/`maxPu`（`unit="p.u."`）；`severity` 严格按契约 §8.4 计算（`excessRatio`/`deviationPu` 阈值 `CRITICAL`/`MAJOR`/`MINOR`），不得由前端或 Mock 层重算。以 `branchLoadingLimitPercent=50.0` 与默认 `100.0` 两次提交分别核对集合相等。
- **AC-05-11 时延**：`IEEE_14` 与 `IEEE_30` 单次 AC 潮流端到端（`202` 到终态可查询）P95 ≤ `2 s`（单机 Docker，连续 ≥ 20 次取 P95）。

**PBI-06（`4.4.1` 基线回归保护与 EC1 冒烟门禁）**

- **AC-06-1 原功能零退化**：`tests/qa-suite/regression-sconnect/` 回归集在 `4.4.2` 上通过率 `100%`（失败数 = 0），覆盖 §4.3 列出的 `4.4.1` 范围。
- **AC-06-2 EC1 冒烟一键执行且含仿真链路**：`bash tests/qa-suite/ec1/smoke.sh`（完整模式）`exit 0`，且仿真项不再 `[skip]`：`core` 健康 `UP`、`tenant@sconnect.org` 登录、webconsole `200`、内置算例列表、`IEEE_14` 实例化、`LOAD_FLOW` AC 提交至 `SUCCEEDED`、`result` 取回且 `totalLossMw` 在 `13.393272 ± 1e-4` 内；任一断言失败脚本 `exit != 0` 并打印失败项名称，CI 后续阶段不执行。
- **AC-06-3 冒烟时延**：EC1 完整冒烟连续执行 3 次，每次 wall-clock ≤ `180 s` 且均 `exit 0`（"秒级"的量化门禁口径）。
- **AC-06-4 契约 CI 保持绿**：`bash script/check/contracts.sh` `exit 0`（12 个 REST 路径、19 个 `SIM-xxx` 错误码、4 个异步通道、11 个 `SC_SIM_*` 默认值、8 个 v1 夹具）。
- **AC-06-5 单机 Docker 干净环境复现**：`docker compose up` 一键拉起 `core`/`connectivity`/`webconsole`/`simulation-service`（**单副本**）与依赖，随后 EC1 冒烟通过；`simulation-service` 容器资源上限 `≤ 2 vCPU / 1.5 GB RAM`。
- **AC-06-6 门禁阻断**：Sprint 1 报告（`reports/`）中 EC1 冒烟命令、退出码与日志路径可复查；冒烟失败未修复时不得进入 Sprint 1 评审。

### 2.3 UC 路径的 Sprint 1 归属边界（防止越界验收与漏测）

| UC | 路径 | Sprint 1 是否验收 | Sprint 1 契约表现 / 归属说明 |
| --- | --- | --- | --- |
| UC-01 | MF | 是 | 统一登录 + 角色导航 + 经 `core` 鉴权（AC-02-2/3） |
| UC-01 | AF1 | 是 | 无菜单 + `403` `SIM-403-001` |
| UC-01 | AF2 | 是 | `401` `SIM-401-001` + 强制重登 |
| UC-01 | AF3 | 是 | 跨租户 `403` `SIM-403-002` |
| UC-02 | MF | 是 | `sim.task.req`/`sim.task.res` 全链路 + WS |
| UC-02 | AF1 | 是 | `FAILED` + `SIM-400-003`（哈希/模型）/`SIM-422-001`（不收敛）/`SIM-500-001`（未预期异常归一化） |
| UC-02 | AF2 | 否（Sprint 2） | `SC_SIM_TIMEOUT_ENABLED=false`，Sprint 1 不触发 60 s 超时裁决，任务不得被置 `TIMEOUT`（见 §3.4） |
| UC-02 | AF3 | 是 | 按 `taskId` 幂等；终态后乱序 `RUNNING` 被忽略 |
| UC-03 | MF | 部分（内置部分） | Sprint 1 仅内置算例路径；上传路径见下两行 |
| UC-03 | AF1 | 否（Sprint 2） | Sprint 1 由 `POST /api/simulation/models` 的 `501` + `SIM-501-001` Stub 覆盖（§3.3） |
| UC-03 | AF2 | 否（Sprint 2） | XXE/畸形解析属 PBI-07 |
| UC-03 | AF3 | 是 | 逻辑软删除 + 历史任务 `modelSha256` 追溯保留 |
| UC-04 | MF | 是 | AC/DC 提交、收敛、结果双通道 |
| UC-04 | AF1 | 是 | 提交前拦截且不落库（§4.5 边界集） |
| UC-04 | AF2 | 是 | `maxIterations=1` 触发 `FAILED` + `SIM-422-001` |
| UC-04 | AF3 | 部分 | Sprint 1 覆盖"不同参数提交各自保留快照"；元件级局部编辑由 Sprint 2 PBI-08 验收（`adjustments` 在 Sprint 1 返回 `501`） |
| UC-05 | MF/AF1/AF2/AF3 | 否（Sprint 2） | Sprint 1 提交 `N1_SECURITY_ANALYSIS` 返回 `501` + `SIM-501-001` |
| UC-06 | MF/AF1/AF2/AF3 | 否（Sprint 2） | Sprint 1 `generateDiagram=true` 被忽略（`diagram=null`），`GET .../diagram` 返回 `501` + `SIM-501-001` |
| UC-07 | MF | 部分 | Sprint 1 覆盖任务进度/列表与"越限 Mock 事件"（`SC_SIM_ALERT_STUB=true`）；真实平台告警落库由 Sprint 2 PBI-11 验收（§3.5） |
| UC-07 | AF1 | 否（Sprint 2） | 取消属 PBI-12，Sprint 1 取消入口 `501` |
| UC-07 | AF2 | 是 | 无越限任务不得产生任何 `SIMULATION_VIOLATION` 事件（§3.5） |
| UC-07 | AF3 | 否（Sprint 2） | 告警模板未启用场景随 PBI-11 |
| UC-08 | MF | 是 | 创建用户 + 分配 `SIMULATION_ENGINEER` + 租户归属 |
| UC-08 | AF1 | 否（Sprint 3） | 撤权即时生效属 PBI-13（契约 §11.2 标注 Sprint 3） |
| UC-08 | AF2 | 是 | 跨租户授权拦截 + 安全审计日志 |
| UC-09 | MF/AF1/AF2 | 否（Sprint 3） | Sprint 1 仅要求 `GET /actuator/health=UP`（含 KLU 自检），监控面板与限流不纳入 Sprint 1 门禁 |
| UC-10 | MF/AF1/AF2 | 否（Sprint 3） | Sprint 1 单副本运行；接口与状态机不得假设单机（消费者组配置保持可水平扩展），故障切换/降级不验收 |

---

## 3. 能力开关、Stub 501 拒绝清单与越限日志 Mock 规则

### 3.1 Sprint 1 能力开关取值表（与 `contracts/simulation-flags.defaults.env` 逐项一致）

| # | 配置项 | Sprint 1 取值 | 控制范围 | 直接可观测影响 |
| --- | --- | --- | --- | --- |
| 1 | `SC_SIM_CUSTOM_MODEL_ENABLED` | `false` | `POST /api/simulation/models` 与 `UPLOAD` 模型任务 | 上传入口 `501` + `SIM-501-001`；`features.customModelUpload=false`；前端隐藏上传入口 |
| 2 | `SC_SIM_ADJUSTMENTS_ENABLED` | `false` | `parameters.adjustments` 局部工况编辑 | 非空 `adjustments` → `501` + `SIM-501-001` |
| 3 | `SC_SIM_N1_ENABLED` | `false` | `N1_SECURITY_ANALYSIS` 任务与 N-1 参数 | 提交 N-1 → `501` + `SIM-501-001`，不落库；`features.n1SecurityAnalysis=false` |
| 4 | `SC_SIM_DIAGRAM_ENABLED` | `false` | SVG 生成与 `GET .../diagram` | `generateDiagram=true` 被忽略（`diagram=null`）；`GET .../diagram` → `501`；`features.diagram=false` |
| 5 | `SC_SIM_CANCEL_ENABLED` | `false` | `POST .../cancel` 与内部取消接口 | 用户侧取消 → `501`；`features.cancel=false`；Sprint 1 不调用内部取消 |
| 6 | `SC_SIM_TIMEOUT_ENABLED` | `false` | 单任务 60 s 超时中断 | 不触发执行超时中断与 `core` Saga 超时裁决；任务不得被置 `TIMEOUT` |
| 7 | `SC_SIM_ALERT_STUB` | `true` | 越限联动是否走事件日志 Mock | 越限按 §3.5 输出 `SIMULATION_VIOLATION` 结构化日志/测试捕获器，不创建平台告警 |
| 8 | `SC_SIM_RATE_LIMIT_ENABLED` | `false` | 有界队列、并发上限与 `429` | 不注入 `429`；`SIM-429-001` 在 Sprint 1 不构成验收门禁 |
| 9 | `SC_SIM_MAX_CONCURRENT` | `2` | 单副本并发求解上限（RB-13 默认） | 求解并发 ≤ 2；超出的任务排队等待，不 OOM |
| 10 | `SC_SIM_QUEUE_CAPACITY` | `10` | 排队容量（RB-13 默认） | 队列容量基线值；因开关 8 为 `false`，Sprint 1 不做队列满拒绝验收 |
| 11 | `SC_SIM_TASK_TIMEOUT_SECONDS` | `60` | 单任务超时阈值（RB-13 默认） | 配置值随部署注入；因开关 6 为 `false`，Sprint 1 不触发超时中断 |

**开关一致性硬约束**：
- 上述 11 项须在 `core` 与 `simulation-service` 两侧部署配置中以相同取值注入，任一取值与上表不一致即为缺陷；单一事实来源为 `docs/02-requirements/contracts/simulation-flags.defaults.env`。
- 开关为 `false` 时，`GET /internal/simulation/v1/engine` 的 `features` 对应项必须为 `false`（§10.1），且受限入口返回 `501` + `SIM-501-001`，**不得返回伪造成功、不得静默降级**。
- `SC_SIM_ALERT_STUB=true` 的 Mock 仅替换告警投递目的地，不跳过越限计算与结果文件生成（§10.3）。

### 3.2 `EngineInfo.features` 与开关的对应（仅 5 个冻结布尔字段）

| `features` 字段 | Sprint 1 期望值 | 对应开关 | 备注 |
| --- | --- | --- | --- |
| `customModelUpload` | `false` | `SC_SIM_CUSTOM_MODEL_ENABLED` | 上传入口 `501` |
| `loadFlow` | `true` | 无（Sprint 1 真实能力） | `LOAD_FLOW` AC/DC 可用 |
| `n1SecurityAnalysis` | `false` | `SC_SIM_N1_ENABLED` | N-1 提交 `501` |
| `diagram` | `false` | `SC_SIM_DIAGRAM_ENABLED` | `GET .../diagram` 返回 `501`，但 `generateDiagram=true` 不报错 |
| `cancel` | `false` | `SC_SIM_CANCEL_ENABLED` | Sprint 1 取 `false`（开关 #5） |

**硬约束**：`EngineInfo.features` 只有上述 5 个冻结布尔字段，**不得新增** `adjustments`/`timeout`/`rateLimit` 等字段（契约 §6.1 "未定义字段不得随意加入报文"）；这三项能力通过 `501` 与行为观测验证（§3.3/§3.4）。

### 3.3 全部 Stub 能力 `501` / `SIM-501-001` 拒绝清单（Sprint 1）

| # | 入口 | 触发条件 | HTTP | 错误码 | 落库/落盘副作用 | 前端表现 | QA 断言要点 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | `POST /api/simulation/models` | 任何携带 `file` 的请求（含合法 XIIDM/合法大小） | `501` | `SIM-501-001` | 不落库、不写共享存储、不解析文件 | 隐藏上传入口，仅提供内置算例选择/实例化 | 响应 `simulationErrorCode="SIM-501-001"`；模型表新增行 = 0；共享存储无新对象；**不编写上传成功用例** |
| 2 | `POST /api/simulation/tasks` | `parameters.adjustments` 非空（结构合法） | `501` | `SIM-501-001` | 不落库 | 不提供局部工况编辑控件 | 任务表新增行 = 0 |
| 3 | `POST /api/simulation/tasks` | `taskType="N1_SECURITY_ANALYSIS"` | `501` | `SIM-501-001` | 不落库、不产生 Kafka 消息 | 不提供 N-1 入口 | 任务表新增行 = 0 |
| 4 | `GET /api/simulation/tasks/{taskId}/diagram` | 任何已鉴权调用（`type=SLD`/`NAD`、任意任务状态） | `501` | `SIM-501-001` | 无 | 页面无 SVG 区域 | 断言 `501` 与 `SIM-501-001`；不将 `404`/`409` 作为 Sprint 1 该端点期望值 |
| 5 | `POST /api/simulation/tasks/{taskId}/cancel` | 任何已鉴权调用（任意任务状态） | `501` | `SIM-501-001` | 任务状态不变 | 不提供取消按钮 | 断言任务状态提交前后一致；`features.cancel=false` |

**判定优先级（冻结，命中即返回）**：
- **P1 鉴权**：无/无效/过期 JWT → `401` + `SIM-401-001`；角色不在该操作允许集合 → `403` + `SIM-403-001`。
- **P2 能力开关先于资源判定**：第 1、4、5 行入口在角色校验通过后**立即**返回 `501`，不做 `modelId`/`taskId` 存在性与归属判定（避免泄露资源是否存在）。
- **P3 任务提交顺序**：`401` → `403`（角色）→ `404` + `SIM-404-001`（`modelId` 不存在或已删除）→ `403` + `SIM-403-002`（`modelId` 属他租户）→ `501`（第 2、3 行）→ `400` + `SIM-400-001`（schema 结构/类型/必填/枚举）→ `400` + `SIM-400-001`（数值区间与耦合约束）→ `202`。
- **P4**：`adjustments` 结构非法（缺 `elementType`/`elementId`/`targetPMw`）时，Sprint 1 仍按 P3 在第 2 行位置返回 `501`（能力未开放优先于字段级校验）；基础参数越界与 `adjustments` 同时出现时亦返回 `501`（第 2 行先于数值区间校验）。
- **P5**：`generateDiagram=true` 不进入上述任一拒绝分支（Sprint 1 忽略该字段，任务正常执行，结果 `diagram=null`）。
- **P6**：`contingencies` 字段出现在 `taskType="LOAD_FLOW"` 请求中 → `400` + `SIM-400-001`（schema 结构不符）；`taskType="N1_SECURITY_ANALYSIS"` 且 `contingencies` 为空 → Sprint 1 返回 `501`（第 3 行），Sprint 2 起为 `400` + `SIM-400-005`。

### 3.4 Sprint 1 非 `501` 的 Stub / 延后行为（防止测试期望错位）

| 项 | Sprint 1 行为 | 不得出现的期望 |
| --- | --- | --- |
| `generateDiagram=true` | 忽略，任务正常执行，`result.diagram=null`、`GET .../result` 中 `diagram=null` | 不得断言 `501`；不得断言生成 SVG |
| 60 s 超时 | `SC_SIM_TIMEOUT_ENABLED=false`：不中断执行、`core` 不做 Saga 超时裁决；`TIMEOUT` 在本 Sprint 无触发路径 | 不得在 Sprint 1 验收超时用例 |
| `429` 限流 | `SC_SIM_RATE_LIMIT_ENABLED=false`：不注入 `429`；`SIM-429-001` 保留在契约中 | 不得把 `429` 作为 Sprint 1 门禁；不得因未返回 `429` 判缺陷 |
| 双副本 HA | 单副本 `simulation-service`；Kafka 消费组 `simulation-service` 配置保持可水平扩展 | 不做故障切换、重平衡、MTTR 验收（PBI-15，Sprint 3） |
| 运维监控 | 仅 `GET /actuator/health`（含 KLU 自检）与基础 JVM 指标 | 不验收聚合监控面板、并发上限调整（PBI-13，Sprint 3） |
| 真实告警 | `SC_SIM_ALERT_STUB=true`：结构化日志/测试捕获器，不创建平台告警 | 不得断言 `Alarm` 表新增仿真告警；不得断言无日志输出 |

### 3.5 `SC_SIM_ALERT_STUB=true` 越限日志 Mock 验收规则

**契约锚点**：AsyncAPI channel `internal.ruleengine.simulation-violation` → `SimulationViolationEvent`；夹具 `docs/02-requirements/contracts/fixtures/event.simulation-violation.v1.json`；契约 §10.3。

**规则（MUST）**：
1. **一对一如数**：每个 `Violation` 产生且仅产生一条 `SIMULATION_VIOLATION` 事件；事件总数 = `SimulationResult.violations` 长度；Sprint 1 全部为 `phase="BASE_CASE"`、`contingencyId=null`。
2. **字段完整**：事件必须包含 `eventId`、`eventType`、`tenantId`、`taskId`、`modelId`、`occurredAt`、`severity`、`violationType`、`phase`、`contingencyId`、`elementId`、`elementName`、`value`、`limit`、`unit`、`message` 共 16 个字段，且 `eventType="SIMULATION_VIOLATION"`。
3. **字段取值来源**：`tenantId`/`taskId`/`modelId` 与任务快照一致；`severity` 直接取 `Violation.severity`（契约 §8.4 映射结果，Mock 层禁止重算）；`violationType`/`phase`/`elementId`/`elementName`/`value`/`limit`/`unit` 与对应 `Violation` 逐字段一致；`unit` 仅 `p.u.` 或 `%`；`occurredAt` 为 ISO-8601 UTC。
4. **幂等**：同一 `(taskId, violationId)` 只产生一条事件（重复消费同一终态 `sim.task.res` 消息不得重复输出）。
5. **无越限零事件**：任务 `violations=[]`（如默认参数 `IEEE_14` AC 基线）时，**不得**产生任何 `SIMULATION_VIOLATION` 事件（UC-07 AF2）。
6. **落点可观测**：事件以单行 JSON 写入 `core` 结构化日志并注入测试捕获器（`tester-int` 通过日志/捕获器断言，不依赖平台告警表）；断言平台告警记录无新增仿真来源告警。
7. **Mock 不跳过计算**：`result.json` 仍按契约 §8.2 生成，`violations` 数组完整；越限严重级别仍由 §8.4 计算并写入结果文件。
8. **`message` 可读性**：`message` 非空，包含 `elementId` 与 `value`/`limit` 数值（格式示例见契约 §10.3 `"Branch line-1-2 loading 105.2% exceeds limit 100.0%"`）；断言不做精确字符串比对。
9. **原链路不受影响**：`4.4.1` 设备告警/规则引擎链路无退化（由 `tester-reg-a` 在回归中验证，证据须可复查）。
10. **Sprint 1 不验收**：平台告警落库/推送/规则链联动与"告警模板未启用"场景（UC-07 AF3）归属 Sprint 2 PBI-11。

---

## 4. Stage 2 三轨测试先行交接清单

### 4.1 通用交接规则（三轨共同遵守）

1. **顺序**：三轨用例与失败红灯脚本必须先于 `dev` 实现落盘；红灯脚本在 `4.4.1` 基线上真实运行且 `exit != 0`，并保留命令、退出码与日志路径。
2. **写入边界**：`tester-int` 仅写 `tests/qa-suite/integration/`；`tester-reg-a` 仅写 `tests/qa-suite/regression-sconnect/` 与 `tests/qa-suite/ec1/`；`tester-reg-b` 仅写 `tests/qa-suite/regression-powsybl/`。不得改 `deliverable/`、`docs/02-requirements/`、`tests/qa-suite/` 下他人目录。
3. **不得改冻结契约**：`docs/02-requirements/contracts/**`（含 `fixtures/*.v1.json`）为冻结资产，只读；新增夹具写在各自测试目录。
4. **用例格式**：按 `templates/交付与度量模板集.md` 第 1 节 7 列（`TC-<模块>-<三位序号>`，类型取 `功能/异常/边界/安全/性能/回归/冒烟`）；追溯矩阵按第 2 节，第 2 列必须写 `UC-xx 路径` + `PBI-xx`；一个用例只验证一个主断言。
5. **断言口径**：状态码精确、枚举值闭合、错误码用冻结 `SIM-xxx` 串；数值用 `1e-4` 容差（§4.4），整数字段精确；禁止对 JSON 做字符串化精确比对。
6. **不得依赖实现细节**：仅按 OpenAPI/AsyncAPI/契约字段断言；实现与用例分歧以契约 `v1.0` 裁决，确认需变更时回退 `ba`。
7. **公平性**：`dev` 不挂载 `tests/qa-suite/`；用例不得引用 `deliverable/` 内部类名/包名，除非验证构建与目录约束（如 `artifactId=simulation`、`deliverable/productservices/src/pom.xml`、无 `src/test/`）。

### 4.2 轨道 A — `tester-int`（`tests/qa-suite/integration/`）：契约与集成测试

**覆盖的 UC 路径**：UC-01 MF/AF1/AF2/AF3；UC-02 MF/AF1/AF3；UC-03 MF（内置部分）/AF3；UC-04 MF/AF1/AF2（AF3 快照子集）；UC-07 MF（Mock 事件部分）/AF2；UC-08 MF/AF2。

| 组 | 必测项 | 断言要点 |
| --- | --- | --- |
| A-1 OpenAPI 契约 | 12 paths / 15 operations 的请求/响应 schema 校验 | 响应通过 `openapi-simulation.v1.json` 对应 schema；`SimulationErrorResponse` 7 个必填字段齐全；`SimulationTaskResponse`/`GridModelResponse`/`SimulationResult`/`EngineInfo` 必填字段齐全 |
| A-2 状态机 | 合法迁移 `PENDING→RUNNING→SUCCEEDED`、`PENDING→RUNNING→FAILED`；非法迁移拒绝 | 终态回退被忽略并记指标；`core` 收到终态后乱序 `RUNNING` 不改变状态；`progressPercent`：`RUNNING` 为 `0..99`、终态 `100` |
| A-3 Kafka 契约 | `sim.task.req` / `sim.task.res` 双向 schema 校验 | Key = `taskId`；`schemaVersion="1.0"`；`attempt ≥ 1`；`SimTaskResponseMessage.status ≠ PENDING`；响应含 `engine` 4 字段；`SUCCEEDED` 时 `result.summary` 10 字段齐全（`converged`/`iterationCount`/`totalGenerationMw`/`totalLoadMw`/`totalLossMw`/`busCount`/`branchCount`/`violationCount`/`contingencyCount`/`failedContingencyCount`）；单条消息 < 1 MB 且不含模型 XML / 结果数组 / SVG 文本 |
| A-4 幂等与重复消费 | 重放同一 `sim.task.req`；重复/乱序 `sim.task.res` | 不重复求解、不重复写库、不重复告警；终态仅一次生效 |
| A-5 模型校验与哈希 | `sim.task.req` 引用共享存储模型文件哈希不一致 | `simulation-service` 校验失败回传 `FAILED` + `SIM-400-003`（契约 §6.8）；`objectKey` 含 `..` 被拒 |
| A-6 错误码与 HTTP 映射 | §9.2 中 Sprint 1 可达错误码逐项触发 | `SIM-400-001`(400)、`SIM-401-001`(401)、`SIM-403-001`(403)、`SIM-403-002`(403)、`SIM-404-001`(404)、`SIM-404-002`(404)、`SIM-404-003`(404)、`SIM-409-001`(409)、`SIM-422-001`（Kafka 终态 `FAILED` / `reason=MAX_ITERATION_REACHED`）、`SIM-500-001`(500)、`SIM-501-001`(501)、`SIM-503-001`(503)、`SIM-503-002`(503)；`errorCode`/`timestamp`/`traceId`/`details` 格式正确；`details` 不含堆栈与内部路径 |
| A-7 RBAC 矩阵 | 契约 §7.2 全部端点组 × 4 个角色 | `SIMULATION_ENGINEER` 本租户允许；`TENANT_ADMIN`/`SYS_ADMIN` 只读与运维干预按矩阵；`CUSTOMER_USER` 全部 `403` + `SIM-403-001`；越权不泄露资源存在性 |
| A-8 租户隔离 | 跨租户 `modelId`/`taskId`/结果 | `403` + `SIM-403-002`；列表查询不含他租户数据；任务分页按租户过滤 |
| A-9 能力开关与 Stub 边界 | §3.1 11 项开关 + §3.3 五行 501 清单 + P1~P6 优先级 | 开关取值与 `simulation-flags.defaults.env` 一致；`features` 5 字段取值见 §3.2；`501` 分支无落库/落盘副作用；`generateDiagram=true` 不返回 `501` 且 `diagram=null` |
| A-10 内部端点 | `GET /internal/simulation/v1/engine`、`GET .../tasks/{taskId}/status`、取消端点不进入调用路径 | 无 `X-Internal-Token` → `401`；`X-Internal-Token` 不出现在前端/日志；状态核对视图 `SimulationTaskStatusView` 字段齐全；Sprint 1 不验收内部取消（`SC_SIM_CANCEL_ENABLED=false`） |
| A-11 WS 推送 | `/api/ws` `SIMULATION_TASK_STATUS` 事件 | 事件字段与 `SimulationTaskStatusEvent` 一致；`status`/`progressPercent` 与 REST 一致；终态事件 `errorCode` 为 `SIM-422-001` 等或 `null` |
| A-12 Mock 越限事件 | §3.5 规则 1~9 | 事件条数 = `violations` 长度；16 字段齐全；`severity` 与结果一致；无越限零事件；平台告警表无仿真告警新增 |
| A-13 存储与构建边界 | 共享存储路径规范、独立构建与依赖树 | `simulation/models/{tenantId}/{modelId}/model.xiidm`、`simulation/results/{taskId}/result.json`；`simulation-service` 依赖树无 PostgreSQL/Cassandra 驱动；`core` 依赖树无 `powsybl`；镜像 Tag `sconnect/simulation:4.4.2`；不存在 `deliverable/productservices/simulation-service/`；仓库不存在 `src/test/` |
| A-14 性能 | NFR-01 子集 | 登录菜单 P95 ≤ `500 ms`；`IEEE_14`/`IEEE_30` AC 端到端 P95 ≤ `2 s`（≥ 20 次采样，记录 P95 计算脚本与原始样本） |

**红灯脚本要求**：至少一组可一键执行的契约/集成红灯脚本（如 `tests/qa-suite/integration/run.sh`），在 `4.4.1` 基线上必须因端点不存在或仿真服务未启动而 `exit != 0`，并输出失败项清单；脚本需支持按组（A-1~A-14）选择运行以便分批转绿。

### 4.3 轨道 B — `tester-reg-a`（`tests/qa-suite/regression-sconnect/` + `tests/qa-suite/ec1/`）：`4.4.1` 回归与 EC1 冒烟

**覆盖的 UC 路径**：UC-01 MF（登录与入口）；UC-02 MF（EC1 冒烟闭环）；UC-08 MF（管理侧角色创建/分配回归）；原系统无仿真路径的既有能力。

**`4.4.1` 原功能回归范围（通过率必须 100%，NFR-06）**：

| 组 | 回归对象 | 断言要点 |
| --- | --- | --- |
| B-1 认证与账号 | 登录页、`/api/auth/login`、JWT 刷新、三个既有角色（`SYS_ADMIN`/`TENANT_ADMIN`/`CUSTOMER_USER`） | 登录 `200` 并返回令牌；菜单与权限与 `4.4.1` 一致；`CUSTOMER_USER` 无仿真入口 |
| B-2 设备与遥测 | 设备 CRUD、HTTP 网关遥测上报与回读（`4.4.1` 已验证链路：登录 → 建设备 → 上报 `temperature=42` → `core` 回读 `42`） | 上报与回读数值一致；时序数据可查询 |
| B-3 协议接入 | `connectivity` 既有协议（HTTP/MQTT/CoAP/LwM2M/SNMP）接入冒烟 | 行为与 `4.4.1` 一致；`deliverable/connectivity/` 无修改（只读挂载证据） |
| B-4 规则与告警 | 规则链、平台告警生成与推送 | 设备告警链路无退化；仿真 Mock 事件不干扰原告警 |
| B-5 看板与前端 | 既有设备/遥测/告警看板与页面、`/api/ws` 原通道 | 页面 `200`、无控制台报错、既有交互不变 |
| B-6 边缘与解耦服务 | `edgeruntime` 既有行为、`integration-executor` 等后台服务 | 行为不变（不修改既有行为） |
| B-7 数据库与初始化 | `4.4.1` 种子（109 张表）与升级到 `4.4.2` 迁移后的兼容性 | 既有表结构与数据不变；迁移后原功能回归仍 100% |
| B-8 部署入口 | `core` 健康、Swagger UI、webconsole 前门 `200`、`script/xcontainers.sh smoke` 路径 | 与 `4.4.1` 基线一致 |

**EC1 冒烟扩展点（`tests/qa-suite/ec1/smoke.sh` 完整模式新增断言）**：

| 步骤 | 断言（可观测） | 失败行为 |
| --- | --- | --- |
| E-1 环境与镜像 | 容器健康：`core`、`simulation-service`（`/actuator/health=UP`）、`webconsole`、`connectivity`；镜像 Tag 非 `latest` | `exit != 0` 并打印 `FAIL: E-1` |
| E-2 既有基线断言保持 | 既有 10 项 IEEE 夹具校验、`core` health、`tenant@sconnect.org` 登录、`webconsole` `200` 全部保持 | 同上 |
| E-3 仿真角色登录 | 以 `SIMULATION_ENGINEER`（或具备该角色的种子账号）登录，JWT authority 含 `SIMULATION_ENGINEER` | 同上 |
| E-4 仿真入口 | `GET /api/simulation/models/built-in` 返回 `200` 且含 `IEEE_14`/`IEEE_30`/`IEEE_118`（`busCount` 14/30/118） | 同上 |
| E-5 实例化 | `POST /api/simulation/models/built-in/IEEE_14/instantiate` 返回 `201`，`sourceType="BUILT_IN"` | 同上 |
| E-6 潮流闭环 | `POST /api/simulation/tasks`（`LOAD_FLOW`/`AC`/上一步 `modelId`）→ `202`；轮询 `GET /api/simulation/tasks/{taskId}` 至终态 `SUCCEEDED`（轮询上限 60 s，超限即冒烟失败） | 同上 |
| E-7 结果与基线 | `GET .../result` 返回 `200`，`totalLossMw` 在 `13.393272 ± 1e-4` 内，`busCount=14`、`branchCount=20` | 同上 |
| E-8 越权负向 | `CUSTOMER_USER` 直调 `GET /api/simulation/models/built-in` 返回 `403` 且 `simulationErrorCode="SIM-403-001"` | 同上 |
| E-9 汇总与退出码 | 全部断言通过才 `exit 0`；任一失败输出失败项名称与响应片段并 `exit != 0`，CI 后续阶段阻断 | — |

**冒烟时延与红灯要求**：连续 3 次执行每次 wall-clock ≤ `180 s`；扩展断言在 `4.4.1` 基线上必须失败（当前仿真项为 `[skip]`，Stage 2 落盘后转为失败断言），红灯脚本记录真实 `exit != 0`。

### 4.4 轨道 C — `tester-reg-b`（`tests/qa-suite/regression-powsybl/`）：PowSyBl 基准与数值回归

**覆盖的 UC 路径**：UC-04 MF/AF2（数值基线）；UC-03 MF（内置算例统计与哈希）；UC-02 MF（`engine` 元数据）。

**IEEE 14 / 30 / 118 拓扑统计与基准（冻结口径）**：

| 算例 | `busCount` | `branchCount` | `generatorCount` | AC `totalLossMw` 基线 | 来源 |
| --- | --- | --- | --- | --- | --- |
| `IEEE_14` | 14 | 20 | 5 | 13.393272 | `Sprint0_基线与封板报告.md` 区块 2、`sim-task-res.succeeded.v1.json` |
| `IEEE_30` | 30 | 41 | 6 | 17.551635 | `Sprint0_基线与封板报告.md` 区块 2、`simulation-result.n1.v1.json` |
| `IEEE_118` | 118 | 186 | 54 | 132.612554 | `Sprint0_基线与封板报告.md` 区块 2 |

**基准资产**：源文件 `tests/qa-suite/regression-powsybl/ieee/ieee{14,30,118}cdf.txt`、逐母线/支路结果快照与 SHA-256 归档于同目录 `manifest.json`（Sprint 0 已归档）；`IEEE_14` AC/DC 在 Linux 容器与 Windows 基线的逐字节一致性已有 Sprint 0 实测记录，Sprint 1 需在 `4.4.2` 镜像上复测。

**1e-4 容差要求（冻结）**：
- 全部浮点数值断言使用**绝对容差 `1e-4` 或相对容差 `1e-4`**（`|actual-expected| ≤ 1e-4` 或 `|actual-expected|/|expected| ≤ 1e-4`），满足其一即通过；单位与量纲按契约 §5.2（MW/MVar/kV/degree/p.u./%/ms）。
- `busCount`、`branchCount`、`generatorCount`、`violationCount`、`contingencyCount`、`failedContingencyCount` 使用精确相等；`iterationCount` 断言为 `≥ 1` 且 `≤ maxIterations`（不锁定具体迭代次数）。
- `buses` 按 `busId` 升序、`branches` 按 `branchId` 升序；逐母线 `voltageKv`/`voltagePu`/`angleDeg` 与逐支路 `pFromMw`/`qFromMvar`/`pToMw`/`qToMvar`/`loadingPercent` 与 `manifest.json` 快照逐项在容差内一致。
- DC 模式：`voltageKv`/`voltagePu`/`angleDeg` 允许为 `null`（字段必须存在，类型为 `number`/`null`）；线路负载率与网损仍按 `1e-4` 容差比对。
- 禁止字符串化精确比对、禁止以 `floor`/`round` 后比较代替容差断言。

**其余必测项**：
- **C-1 内置算例文件身份**：`simulation-service` 内置 `IEEE_14/30/118` 可加载为合法 IIDM（无解析告警），`GET /api/simulation/models/built-in` 返回的 `busCount/branchCount/generatorCount` 与上表一致，`sha256` 与共享存储 `model.xiidm` 实际哈希一致（模型在服务端存为 IIDM，客户端可见 `XIIDM`，契约 §5.2）。
- **C-2 引擎版本**：`/internal/simulation/v1/engine` 与每条终态任务的 `engine` 均报 `powsyblVersion="7.5.0"`、`solverName="open-loadflow"`、`solverVersion="3.0.2"`、`jvmVersion="25"`。
- **C-3 KLU 与无头环境**：Linux 容器与 Windows 宿主机双平台加载 `powsybl-math-native` `1.5.0` 无 `UnsatisfiedLinkError`；`JAVA_TOOL_OPTIONS=-Djava.awt.headless=true` 下服务启动正常。
- **C-4 依赖与构建隔离**：`powsybl-*` 仅出现在 `deliverable/productservices/src/pom.xml` 依赖树；`core` 依赖树 `powsybl` 命中 = 0；不启用 PowSyBl Groovy 脚本（配置与依赖核对）。
- **C-5 数值回归基线对比**：以 Sprint 0 归档快照为期望值，Sprint 1 结果在 `1e-4` 容差内一致；`IEEE_14/30/118` 的 AC 与 DC 均需覆盖（N-1 故障集基线与 `C-001..C-040` 属 Sprint 2 PBI-09）。
- **C-6 失败追溯**：任一数值偏离超出容差时必须输出 `actual`/`expected`/差值/任务 `traceId` 与结果文件路径，作为 `BUG` 证据。

### 4.5 `6N+1` 边界变量列表（Sprint 1 必测，按模板第 1 节）

**方法**：`N` = 输入变量个数；单缺陷假设下每个变量取 6 个边界值（`min-1 / min / min+1 / max-1 / max / max+1`），其余 `N-1` 个变量取 nominal，另加 1 个全部变量取 nominal 的基线用例。

**必测数值域变量集（N = 6，用例数 = 6N+1 = 37：1 条 nominal 基线 + 每变量 6 条边界）**

| 变量 | 契约区间（§6.3） | 值1（min-1，越下界） | 值2（min） | 值3（min+1） | 值4（max-1） | 值5（max） | 值6（max+1，越上界） | nominal |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `tolerance` | `[1e-9, 1e-2]` | `5e-10` → `400` | `1e-9` → 接受 | `1e-8` → 接受 | `5e-3` → 接受 | `1e-2` → 接受 | `1.1e-2` → `400` | `1e-6` |
| `maxIterations` | `[1, 1000]` | `0` → `400` | `1` → 接受 | `2` → 接受 | `999` → 接受 | `1000` → 接受 | `1001` → `400` | `30` |
| `loadScale` | `[0.1, 5.0]` | `0.0` → `400` | `0.1` → 接受 | `0.2` → 接受 | `4.9` → 接受 | `5.0` → 接受 | `5.1` → `400` | `1.0` |
| `branchLoadingLimitPercent` | `[50.0, 200.0]` | `49.9` → `400` | `50.0` → 接受 | `50.1` → 接受 | `199.9` → 接受 | `200.0` → 接受 | `200.1` → `400` | `100.0` |
| `voltageLimits.minPu` | `(0, 2.0)` 且 `< maxPu` | `-0.1` → `400` | `0.001` → 接受 | `0.01` → 接受 | `0.94` → 接受 | `1.04` → 接受 | `2.0` → `400` | `0.95` |
| `voltageLimits.maxPu` | `(0, 2.0)` 且 `> minPu` | `0.0` → `400` | `0.96` → 接受 | `1.0` → 接受 | `1.99` → 接受 | `1.999` → 接受 | `2.0` → `400` | `1.05` |

**说明**：`voltageLimits.minPu`/`maxPu` 为开区间 `(0, 2.0)`，值 1/值 6 取区间外可表达值（`-0.1`、`0.0`、`2.0`），值 2/值 5 取最靠近边界且满足 `minPu < maxPu` 的合法值；所有越界与耦合违规统一期望 `400` + `SIM-400-001`（`details.field` 指出字段）。`maxIterations` 的 `min=1` 为合法值但触发不收敛（见 AC-05-8），该用例主断言为终态 `FAILED` + `SIM-422-001`；其余 5 个值的主断言为"任务受理并最终 `SUCCEEDED`"。`tolerance=1e-2`（`max` 值）可能因容差过宽导致结果相对基线偏移超 `1e-4`，该用例主断言限定为"任务 `SUCCEEDED` 且响应字段类型正确"，数值基线断言不适用于该用例。

**非连续域边界与耦合隐藏边界（等价类 + 边界，必测）**

| 变量 | 取值与期望 |
| --- | --- |
| `name` | `""` → `400`；`"   "`（去空白后为空）→ `400`；长度 `1` → 接受；`128` → 接受；`129` → `400`；`"IEEE 14 AC 基态潮流"` → nominal |
| `taskType` | `LOAD_FLOW` → 接受；`N1_SECURITY_ANALYSIS` → `501` + `SIM-501-001`（§3.3 第 3 行）；缺失 → `400`；非法值（如 `OPF`）→ `400` |
| `mode` | `AC` → 接受；`DC` → 接受；缺失 → `400`（`required`）；非法值 → `400` |
| `slackBusId` | `null` → 接受；模型内存在的母线 ID → 接受；不存在的母线 ID → `400` + `SIM-400-001`；空字符串 → `400` + `SIM-400-001` |
| `modelId` | 本租户有效模型 → 接受；随机 UUID → `404` + `SIM-404-001`；已软删除模型 → `404` + `SIM-404-001`；他租户模型 → `403` + `SIM-403-002`；非 UUID 格式 → `400` |
| `caseCode`（实例化路径） | `IEEE_14`/`IEEE_30`/`IEEE_118` → `201`；未知编码（如 `IEEE_9`）→ `404` + `SIM-404-001` |
| `page` / `size`（分页） | `page=-1` → `400`；`page=0` → 接受；`size=0` → `400`；`size=1` → 接受；`size=100` → 接受；`size=101` → `400` |
| `generateDiagram` | `false` → nominal（`diagram=null`）；`true` → 忽略，任务正常执行且 `diagram=null`（不返回 `501`） |
| `adjustments` | `[]` → nominal；非空（结构合法）→ `501` + `SIM-501-001`（§3.3 第 2 行） |
| 耦合边界 | `minPu == maxPu` → `400`；`minPu > maxPu` → `400`；`taskType=LOAD_FLOW` 且带 `contingencies` → `400`；`modelId` 属他租户且 `taskType=N1` → `403` 优先于 `501`（§3.3 P3） |

### 4.6 夹具与追溯要求（三轨统一）

1. 复用冻结夹具 `docs/02-requirements/contracts/fixtures/*.v1.json`（8 个）作为期望结构蓝本，**只读**；新增负向/边界夹具落各自测试目录，命名沿用 `sim-*` / `simulation-*` / `error.sim-*.v1.json` 风格并附 `.v1` 后缀。
2. 每条 `TC-xxx` 在追溯矩阵填写：`PBI`、`UC` 路径（`UC-xx MF/AFn`）、契约锚点（如 `§6.8 / sim.task.req`、`§7.3 POST /api/simulation/tasks`、`OpenAPI createSimulationTask`、`AsyncAPI sim.task.res`）、断言枚举/错误码。
3. 三轨用例编号前缀建议：`TC-SIMINT-xxx`（集成）、`TC-REGA-xxx`（`4.4.1` 回归）、`TC-EC1-xxx`（冒烟）、`TC-REGB-xxx`（PowSyBl 基线）；同一编号全局唯一。
4. 红灯脚本必须覆盖三轨各自的主组，并在 Stage 2 交付说明中记录（命令、`exit` 码、日志路径）。
5. 交接物清单（Stage 2 完成后交 `dev`/`scrum-master`）：7 列用例表、UC×TC 矩阵（Sprint 1 范围内 `Gap=0` 目标）、红灯脚本、夹具、运行说明（含端口 `28100`/`28280`、镜像 Tag、开关取值）。

---

## 5. Sprint 1 量化验收度量（NFR 映射：对象 / 条件 / 阈值 / 统计方法）

| NFR | 对象 | 条件 | 阈值 | 统计方法 |
| --- | --- | --- | --- | --- |
| NFR-01 | 登录 + 菜单加载端到端 | 单机 Docker，`4.4.2` 镜像，连续请求 | P95 ≤ `500 ms` | ≥ 20 次请求，按耗时升序取第 95 百分位 |
| NFR-01 | `IEEE_14`/`IEEE_30` 单次 AC 潮流端到端（`202` 至终态可查） | 单机 Docker，默认参数，单副本 `SC_SIM_MAX_CONCURRENT=2` | P95 ≤ `2 s` | ≥ 20 次采样取 P95 |
| NFR-02 | `simulation-service` 容器资源上限 | 单机 Docker Compose | `≤ 2 vCPU / 1.5 GB RAM`；并发 ≤ 2 求解不发生 OOM | Compose 资源限制配置核对 + 并发冒烟期间 RSS 采样 |
| NFR-04 | `/api/simulation/**` 未授权/普通用户拦截率 | `CUSTOMER_USER` 与无 JWT 的全端点遍历 | 拦截率 `100%`（`401`/`403` + 冻结错误码） | 12 路径 × 2 身份全量请求，统计非 `401`/`403` 次数 = 0 |
| NFR-05 | 新增核心业务代码覆盖率 | `core`/`simulation-service` 模块顶层 `test/` 1:1 单测 | 行/语句覆盖率 ≥ `75%`；静态扫描 Blocker/Critical = 0 | JaCoCo 报告 + 静态扫描报告（命令与输出归档） |
| NFR-06 | `4.4.1` 原功能回归通过率 | `4.4.2` 版本，单机 Docker | `100%`（失败 0） | `tests/qa-suite/regression-sconnect/` 全量用例执行结果 |
| NFR-06 | PowSyBl 基准回归通过率 | `IEEE_14/30/118` AC/DC 与 `manifest.json` 对比 | `100%`（`1e-4` 容差内全部一致） | `tests/qa-suite/regression-powsybl/` 数值断言统计 |
| NFR-06 | EC1 冒烟可重复性 | 干净环境 `docker compose up` 后完整模式 | 3 次执行均 `exit 0`，单次 ≤ `180 s` | 冒烟脚本计时与退出码记录 |
| 非门禁 | `429` 限流、`TIMEOUT` 中断、双副本 HA/MTTR | `SC_SIM_RATE_LIMIT_ENABLED=false`、`SC_SIM_TIMEOUT_ENABLED=false`、单副本 | 不适用（Sprint 2/3 门禁） | 不在 Sprint 1 统计范围 |

---

## 6. 冻结自检清单（本文件一致性）

| # | 检查项 | 结论 |
| --- | --- | --- |
| 1 | 本文件为唯一新增文件，未修改 `Product Backlog 与 Use Case 模型.md`、`团队共享术语与接口契约基线.md`、`contracts/**` | 通过（新建文件，无其他写入） |
| 2 | PBI-01~PBI-06 均含 Epic、优先级、关联 UC、目标 Sprint 与可验证 AC | 通过（§2.1、§2.2） |
| 3 | Sprint 1 覆盖的 UC 路径均标注 MF/AF 与归属边界，未把 Sprint 2/3 能力误纳入门禁 | 通过（§2.3） |
| 4 | 能力开关 11 项与 `simulation-flags.defaults.env` 逐项一致 | 通过（§3.1 与源文件 11 项默认值逐项核对） |
| 5 | 全部 Stub 能力均给出 `501` + `SIM-501-001` 表现、`features` 取值与判定优先级 | 通过（§3.2、§3.3） |
| 6 | `SC_SIM_ALERT_STUB=true` 越限日志 Mock 验收规则可观测且与 §10.3 字段一致 | 通过（§3.5） |
| 7 | 端口统一 `28100`（前端）、`28280`（容器 core）、`28180`（dev core）、`28193`（dev 仿真服务） | 通过（§0、AC-02-1） |
| 8 | 角色枚举仅出现 `SIMULATION_ENGINEER`、`CUSTOMER_USER`、`TENANT_ADMIN`、`SYS_ADMIN`，无同义变体 | 通过（全文核对） |
| 9 | 错误码全部取冻结 `SIM-xxx-xxx` 值，无自造码 | 通过（§0、§3.3、§4.2 A-6） |
| 10 | OpenAPI/AsyncAPI 锚点均存在（12 paths / 15 operations；4 channels：`sim.task.req`、`sim.task.res`、`/api/ws#SIMULATION_TASK_STATUS`、`internal.ruleengine.simulation-violation`） | 通过（与两份 JSON 逐项核对） |
| 11 | 三轨测试先行交接含目录、UC 路径、`6N+1` 变量列表、IEEE 拓扑统计与 `1e-4` 容差、EC1 冒烟扩展点、`4.4.1` 回归范围 | 通过（§4.1~§4.6） |
| 12 | 文件内无未决占位标记（未决占位符全文检索命中 0） | 通过（全文检索） |

**变更影响声明**：本文件为 `v1.0` 首版冻结，影响 `PBI-01`~`PBI-06`、`UC-01`~`UC-04`/`UC-07`/`UC-08` 的 Sprint 1 测试用例（`TC-*`）与追溯矩阵；不改变 `UC-05`/`UC-06`/`UC-09`/`UC-10` 的 Sprint 2/3 归属。后续若需变更本文件（例如调整 `6N+1` 变量集或判定优先级），须先回退 `ba` 更新本文件并标注影响 `PBI/UC/TC`，再通知 `scrum-master` 与三轨 `tester-*`。
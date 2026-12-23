# Sprint 2（4.4.3）Backlog 与验收清单冻结

> 文档位置：`docs/02-requirements/sprint2-backlog.md`
> 版本：`v1.0`（Sprint 2 可执行输入冻结，2026-12-23）
> 交付基线：`sconnect-4.4.2` → `sconnect-4.4.3`；分支 `feature/sprint2-plan`（宿主机切分，容器内不执行 git）
> 上游冻结依据：
> - `AGENTS.md`（构建基线、写入边界、测试先行闭环、诚实红线）
> - `docs/02-requirements/Product Backlog 与 Use Case 模型.md`（PBI-07 ~ PBI-12、UC-02 ~ UC-07、NFR-01 ~ NFR-06）
> - `docs/02-requirements/团队共享术语与接口契约基线.md` `v1.0`（重点 §2、§5、§6、§7、§8、§9、§10、§11）
> - `docs/02-requirements/contracts/openapi-simulation.v1.json`（OpenAPI 3.0.3 / `1.0.0`，12 paths / 15 operations）
> - `docs/02-requirements/contracts/asyncapi-simulation.v1.json`（AsyncAPI 2.6.0 / `1.0.0`，4 channels）
> - `docs/02-requirements/contracts/simulation-flags.defaults.env`（11 项 Sprint 1 默认值，含 Sprint 2 切换注释）
> - `docs/04-baseline/Sprint1_基线与封板报告.md`（`4.4.2` 封板基线、§4 开关快照、§6 交接与挂账项）
> - `docs/03-process/流程与配置管理手册.md`（表 2 EC1/EC2、表 3 镜像命名、表 5、§6）
> - `templates/交付与度量模板集.md`（第 1 节 7 列用例表、第 2 节 UC×TC 矩阵）
> - `docs/02-requirements/sprint1-backlog.md`（结构与严格程度参照）
> 范围约束：本文件是 Sprint 2 唯一新增的冻结输入，**不修改**任何 v1.0 契约文件、夹具、Product Backlog、Sprint 1 backlog 或其他文档；与契约基线冲突时以契约基线 `v1.0` 为唯一裁决。
> 状态声明：本文件只冻结"可执行输入基准"，不含任何已执行测试结论；门禁放行一律以真实命令、退出码与归档日志（`reports/sprint2/`、`docs/04-baseline/`）为准。

---

## 0. 硬约束速查（与契约基线逐字一致）

| 项 | 冻结值 | 依据 |
| --- | --- | --- |
| 目标版本 / Sprint | `4.4.3` / Sprint 2（PBI-07 ~ PBI-12） | Product Backlog §5.2、§6 |
| 镜像 Tag | `sconnect/app:4.4.3`、`sconnect/simulation:4.4.3`、`sconnect/webconsole:4.4.3`（禁用 `latest`） | 手册表 3、Sprint1_基线与封板报告 §3 |
| 仿真服务 | 服务名/Compose 名 `simulation-service`；Maven `artifactId=simulation`；代码落 `deliverable/productservices/src/pom.xml`；**禁止**新建 `deliverable/productservices/simulation-service/` | AGENTS.md §1、契约 §1.3/§3 |
| 前端端口 | `VITE_PORT=28100`（`deliverable/webconsole/src/apps/console/.env.development`） | AGENTS.md §1、手册 §6 |
| core 端口 | 本地 dev `http://localhost:28180`；容器 demo `http://localhost:28280`（OpenAPI `servers`） | openapi-simulation.v1.json `servers` |
| 仿真服务端口 | 仅 Docker 内网可达，dev 进程 `:28193`；不配置 Nginx 路由、不对外暴露业务端点 | 契约 §7.1、融合架构图 |
| Kafka | `sim.task.req`（消费组 `simulation-service`）、`sim.task.res`（消费组 `core-simulation-result`）；Key = `taskId`；`schemaVersion="1.0"`；单条 < 1 MB；Broker dev `:28154/:28155/:28156` | 契约 §6.7 |
| 用户侧 / 内部基路径 | `/api/simulation/**`（仅 `core`，JWT + 租户） / `/internal/simulation/v1/**`（仅内网，`X-Internal-Token`） | 契约 §7.1、§7.4 |
| 角色枚举 | `SIMULATION_ENGINEER`、`TENANT_ADMIN`、`SYS_ADMIN`、`CUSTOMER_USER`、内部参与者 `RuleEngine` | 契约 §2 |
| 状态枚举 | `PENDING`、`RUNNING`、`SUCCEEDED`、`FAILED`、`TIMEOUT`、`CANCELLED`（终态不可回退，仅 `core` 写主库并推 WS） | 契约 §5.1 |
| Sprint 2 启用的任务类型 / 模型来源 / 图形类型 | `LOAD_FLOW` + `N1_SECURITY_ANALYSIS`；`BUILT_IN` + `UPLOAD`；`DiagramType` = `SLD` / `NAD` | 契约 §5.2、§10.4 |
| 上传格式白名单（冻结） | `XIIDM`（`.xiidm`）、`IEEE_CDF`（`.cdf`）、`MATPOWER`（`.m`）；扩展名小写归一化后匹配，其余后缀（含 `.mat`）→ `SIM-400-002` | 契约 §4、§5.2、§8.1 |
| 内置算例枚举 | `IEEE_14`、`IEEE_30`、`IEEE_118` | 契约 §5.2 |
| 错误码族（19 个，逐字冻结） | `SIM-400-001`、`SIM-400-002`、`SIM-400-003`、`SIM-400-004`、`SIM-400-005`、`SIM-401-001`、`SIM-403-001`、`SIM-403-002`、`SIM-404-001`、`SIM-404-002`、`SIM-404-003`、`SIM-408-001`、`SIM-409-001`、`SIM-422-001`、`SIM-429-001`、`SIM-500-001`、`SIM-501-001`、`SIM-503-001`、`SIM-503-002` | 契约 §9.2、OpenAPI `SimulationErrorCode` |
| Sprint 2 可达错误码 | 上述 19 个中 18 个；`SIM-429-001` 因 `SC_SIM_RATE_LIMIT_ENABLED=false` 在 Sprint 2 不可达且不作为门禁（Sprint 3） | 契约 §9.2、§10.4 |
| 共享存储路径 | 模型 `simulation/models/{tenantId}/{modelId}/model.{xiidm\|cdf\|m}`；结果 `simulation/results/{taskId}/result.json`；图形 `simulation/results/{taskId}/diagram-sld.svg`、`simulation/results/{taskId}/diagram-nad.svg` | 契约 §8.1 |
| 代码/测试位置 | 所有测试位于模块顶层 `test/`，**仓库不存在 `src/test/`**；QA 资产落 `tests/qa-suite/` | AGENTS.md §1 |
| 依赖锁定 | `powsybl-core` / `iidm-api` / `iidm-impl` `7.5.0`、`powsybl-open-loadflow` `3.0.2`、`powsybl-math-native` `1.5.0`、`powsybl-single-line-diagram-core` `5.7.0` | Sprint0_基线与封板报告 区块 2、Sprint1_基线与封板报告 §1 |
| 禁止项（Sprint 2 复核） | 修改 `deliverable/connectivity/`；改变 `deliverable/edgeruntime/` 既有行为；`simulation-service` 直连 PostgreSQL/Cassandra；启用 PowSyBl Groovy 脚本；Nginx 旁路 `core`；N-1 循环内重复解析模型文件或新建 `Network` 大对象（必须用 `VariantManager`）；SVG 未经 `DOMPurify` 渲染（零 XSS）；仓库内新建 `src/test/` | AGENTS.md §1、契约 §3、§4、NFR-04、NFR-05 |

**Sprint 2 新增硬约束（本文件冻结，逐条可验证）：**

1. **N-1 对象复用**：`VariantManager` 变体复用，单个 N-1 任务的模型文件读取/解析次数 = 1；禁止在 `contingencies` 循环内调用模型解析或 `new Network`（以单测断言调用计数 + 运行期读取计数核验）。
2. **SVG 零 XSS**：服务端导出 SVG 落盘前不得包含 `<script` 与事件属性；前端渲染前必须经 `DOMPurify`（`USE_PROFILES: {svg: true}` 且禁止脚本/事件属性/`foreignObject`），恶意载荷零执行。
3. **上传安全**：XML 解析禁用外部实体（`disallow-doctype-decl` 或等价的实体禁止配置），禁止外部 DTD 访问与外连；文件名不得参与共享存储路径拼接。
4. **告警真实化**：`SC_SIM_ALERT_STUB=false`，越限必须生成 SConnect 平台 `Alarm`，不得保留仅日志的 Mock 路径（Sprint 1 Mock 规则同时失效）。
5. **无人工确认环节**：Sprint 2 不设人工确认环节，各门禁一律以真实命令、退出码与归档日志为放行依据。

---

## 1. Sprint 2 目标与 4 个垂直切片拆解

### 1.1 Sprint 2（`4.4.3`）目标

在 `sconnect-4.4.2` 基础上交付"功能完备版本"：自定义模型安全导入、局部工况编辑、N-1 安全分析（`VariantManager` 复用）、SLD/NAD SVG 安全可视化、规则引擎越限告警真实联动、任务取消与 60 s 超时中断，并保持 `4.4.1` + `4.4.2` 累积零退化：

1. `POST /api/simulation/models` 真实可用：XIIDM / IEEE_CDF / MATPOWER 白名单上传、≤ `20 * 1024 * 1024` 字节、防 XXE、SHA-256 落库，上传模型可直接参与潮流与 N-1 计算。
2. `parameters.adjustments` 真实可用：`LOAD` / `GENERATOR` 目标值编辑，"先 `loadScale` 缩放、后 `adjustments` 按序覆盖"，参数快照随任务持久化（UC-04 AF3 完整闭环）。
3. `N1_SECURITY_ANALYSIS` 真实可用：`contingencies` 1..200 故障批量扫描、基态 + 各故障场景越限清单、孤岛/不收敛标注不中断扫描；IEEE 30 ≤ 40 故障 P95 ≤ `8 s`。
4. `powsybl-single-line-diagram-core` `5.7.0` 服务端 SLD/NAD SVG 导出（无头 AWT + Linux 容器字体），前端 `DOMPurify` 零 XSS 渲染 + ECharts 图表 + 本地导出 JSON/SVG，SVG 生成与返回 P95 ≤ `1.5 s`。
5. 越限经真实规则引擎/平台 `Alarm` 落库并推送；任务支持按模型/状态/时间检索、手动取消（`CANCELLED`）与 60 s 超时中断（`TIMEOUT` + `SIM-408-001`）；单机 Compose 切到 `4.4.3` 三镜像；`4.4.1` + `4.4.2` 全量回归 100%。

Sprint 2 明确**不**交付（归属 Sprint 3）：运维聚合面板（PBI-13）、并发限流与 `429`（PBI-14，`SC_SIM_RATE_LIMIT_ENABLED` 保持 `false`）、双副本 HA / MTTR（PBI-15）、压测与反模式清零（PBI-16）、安全专项审计（PBI-17）、全量套件整合（PBI-18）。

### 1.2 四个垂直切片拆解表

| 切片 | 范围（PBI） | 主要交付物与落盘路径 | 上游依赖 | 完成定义（DoD） | 契约锚点 |
| --- | --- | --- | --- | --- | --- |
| **Slice 1 — 上传与工况** | PBI-07、PBI-08 | `core`：`POST /api/simulation/models`（multipart 校验、白名单、大小、XXE 禁用、SHA-256、审计）、`UPLOAD` 模型 CRUD 参与 `GridModelPageResponse`；`simulation-service`：`XIIDM` / `IEEE_CDF` / `MATPOWER` 解析为 IIDM、任务哈希校验、`SimulationAdapter` 应用 `adjustments`；`webconsole`：上传入口 + 工况编辑区 | Sprint 1 封板基线（`4.4.2`）、共享存储、`SC_SIM_CUSTOM_MODEL_ENABLED=true`、`SC_SIM_ADJUSTMENTS_ENABLED=true` | 三类合法格式均 `201` 且可参与计算；畸形/超大/XXE 全部 `400` + 对应冻结码且无副作用；`adjustments` 先缩放后覆盖且快照留存 | 契约 §6.3、§6.6、§7.3、§8.1、§9.2、§10.4 |
| **Slice 2 — N-1** | PBI-09 | `simulation-service`：`N1_SECURITY_ANALYSIS` 求解管线、`VariantManager` 变体复用、孤岛/不收敛标注、`securityAnalysis` 结果结构；`core`：N-1 参数校验（`SIM-400-005`）与列表/结果透出 | Slice 1（上传模型可作 N-1 对象与故障元件来源）、`SC_SIM_N1_ENABLED=true` | 40 故障 IEEE 30 任务 `SUCCEEDED` 且 P95 ≤ `8 s`；模型解析次数 = 1；孤岛/不收敛场景标注且扫描不中断 | 契约 §6.4、§8.3、§9.2 |
| **Slice 3 — 图形与可视化** | PBI-10 | `simulation-service`：`powsybl-single-line-diagram-core` `5.7.0` SLD/NAD 导出、无头 AWT（`-Djava.awt.headless=true`）、Linux 容器字体包、SVG 原子落盘；`core`：`GET .../diagram` 返回 `image/svg+xml`；`webconsole`：`DOMPurify` 渲染 + 缩放平移 + ECharts + JSON/SVG 导出 | Slice 1/2（`generateDiagram=true` 的潮流与 N-1 任务）、`SC_SIM_DIAGRAM_ENABLED=true` | `GET .../diagram` 对已生成任务返回 `200`；恶意 SVG 零执行；Linux 与 Windows 双平台无字体异常；P95 ≤ `1.5 s` | 契约 §6.3、§7.3、§8.1、§8.2、§10.4 |
| **Slice 4 — 告警、任务治理与编排** | PBI-11、PBI-12 + 前端工作台升级 + 单机 Compose 切版 | `core`：越限→规则引擎→平台 `Alarm` 落库与推送（`SC_SIM_ALERT_STUB=false`）、任务检索过滤、取消（`CANCELLED`）、60 s 超时与 Saga 兜底（`TIMEOUT` + `SIM-408-001`）；`simulation-service`：内部取消接口与工作线程中断、超时上报；`script/deploy/`：`4.4.3` 三镜像与 11 项开关注入；`webconsole`：任务列表筛选、取消按钮、告警跳转 | Slice 1~3 全量、`SC_SIM_CANCEL_ENABLED=true`、`SC_SIM_TIMEOUT_ENABLED=true`、`SC_SIM_ALERT_STUB=false` | 越限任务告警条数 = `violations` 长度且严重级别逐条一致；取消 ≤ `5 s` 生效并释放槽位；超时任务 `TIMEOUT` + `SIM-408-001`；Compose 4.4.3 一键拉起并通过 EC1 | 契约 §5.1、§7.3、§7.4、§8.4、§9.2、§10.3、§10.4 |

### 1.3 切片依赖与串行顺序

| 顺序 | 步骤 | 责任角色 | 放行条件（可复查证据） |
| --- | --- | --- | --- |
| 1 | 本文件冻结（需求/验收输入） | `ba` | `docs/02-requirements/sprint2-backlog.md` 落盘且 §6 自检清单全过 |
| 2 | 三轨用例 + 失败红灯脚本落盘（先于实现） | `tester-int` / `tester-reg-a` / `tester-reg-b` | 7 列用例表、UC×TC 矩阵、红灯脚本在 `4.4.2` 基线上真实 `exit != 0` |
| 3 | Slice 1 → Slice 2 → Slice 3 → Slice 4 实现 + 模块顶层 `test/` 1:1 单测 | `dev` | 独立构建 `exit 0`；`core` 依赖树无 `powsybl`；单测与实现 1:1；`jacoco.csv` 归档 |
| 4 | 契约 Mapping 核对 | `scrum-master` | 实现字段/枚举/错误码/开关与契约 `v1.0` 逐项对齐 |
| 5 | 三轨执行与缺陷提交 | `tester-*` | 失败用例落 `BUG-<模块>-<四位序号>` 缺陷单 |
| 6 | 缺陷修复 | `dev` | 缺陷单 `FIXED` 且复测 `VERIFIED` |
| 7 | EC1 冒烟 + Sprint 2 报告 | `scrum-master` | 命令 + 退出码 + 归档日志（`reports/sprint2/`、`docs/04-baseline/`） |

---

## 2. PBI-07 ~ PBI-12 逐项映射与可观测验收标准（AC）

### 2.1 映射总表（Epic / 优先级 / UC 路径 / 契约锚点 / 枚举与错误码 / 目标 Sprint）

| PBI | Epic | 优先级 | UC 与具体 MF/AF 路径 | 冻结 OpenAPI 锚点（operationId + path） | 冻结 AsyncAPI / 通道锚点 | 关键枚举与错误码 | 目标 Sprint |
| --- | --- | --- | --- | --- | --- | --- | --- |
| **PBI-07** | EPIC-02 | P0 | UC-03 MF（上传 XIIDM / IEEE-CDF / MATPOWER，校验格式、大小、XXE 并计算 SHA-256）；UC-03 AF1（非白名单后缀或 > 20 MB → `400`）；UC-03 AF2（XXE / 畸形拓扑拦截并记审计） | `uploadGridModel`（`POST /api/simulation/models`）、`listGridModels`、`getGridModel`、`deleteGridModel` | `sim.task.req` 的 `model.sourceType="UPLOAD"`、`model.format`、`model.sha256`、`model.sizeBytes` | `ModelSourceType`(`UPLOAD`)、`ModelFormat`(`XIIDM`/`IEEE_CDF`/`MATPOWER`)；`SIM-400-002`、`SIM-400-003`、`SIM-400-004`、`SIM-400-001`、`SIM-403-001`、`SIM-403-002` | Sprint 2 (`4.4.3`) |
| **PBI-08** | EPIC-02 | P1 | UC-04 MF（提交含 `adjustments` 的潮流并展示结果）；UC-04 AF1（`adjustments` 结构与数值越界提交前拦截且不落库）；UC-04 AF3（局部负荷/发电机调整后重算，新旧任务快照保留可对比） | `createSimulationTask`（`POST /api/simulation/tasks`）、`getSimulationTask`、`getSimulationTaskResult`、`listSimulationTasks` | `sim.task.req` / `sim.task.res` 的 `parameters.adjustments`、`parameters.loadScale` | `AdjustmentElementType`(`LOAD`/`GENERATOR`)；`SIM-400-001`、`SIM-422-001`、`SIM-409-001`、`SIM-404-001`、`SIM-400-005` | Sprint 2 (`4.4.3`) |
| **PBI-09** | EPIC-03 | P0 | UC-05 MF（提交 N-1 故障集，`VariantManager` 复用批量求解，输出基态与各场景越限清单）；UC-05 AF1（故障集为空 / 元件不存在 / 重复 / 类型非法 → `400`）；UC-05 AF2（孤岛 / 不收敛场景明确标注且不中断其余扫描） | `createSimulationTask`（`taskType="N1_SECURITY_ANALYSIS"`）、`getSimulationTask`、`getSimulationTaskResult` | `sim.task.req` 的 `parameters.contingencies`；`sim.task.res` 的 `result.summary`（`contingencyCount`/`failedContingencyCount`/`violationCount`） | `SimulationTaskType`(`N1_SECURITY_ANALYSIS`)、`ContingencyElementType`、`ContingencyResultStatus`(`CONVERGED`/`NON_CONVERGED`/`ISLANDED`/`SKIPPED`)、`ViolationType`；`SIM-400-005`、`SIM-400-001`、`SIM-422-001`、`SIM-409-001` | Sprint 2 (`4.4.3`) |
| **PBI-10** | EPIC-03 | P0 | UC-06 MF（打开任务详情，`core` 返回 SLD/NAD SVG 与结果 JSON，前端 `DOMPurify` 消毒渲染 + ECharts 图表）；UC-06 AF1（SVG 含脚本/事件属性被剥离，零 XSS）；UC-06 AF2（`PENDING`/`FAILED` 任务展示空态/失败原因）；UC-06 AF3（导出结果 JSON 与 SVG 到本地） | `getSimulationTaskDiagram`（`GET /api/simulation/tasks/{taskId}/diagram`，`type=SLD\|NAD`）、`getSimulationTaskResult` | `sim.task.res` 的 `result.diagram`（`type`/`objectKey`/`sha256`） | `DiagramType`(`SLD`/`NAD`)；`SIM-404-003`、`SIM-409-001`、`SIM-404-002`、`SIM-403-002` | Sprint 2 (`4.4.3`) |
| **PBI-11** | EPIC-03 | P1 | UC-07 MF（任务进度 WS 追踪 + 越限摘要送入规则引擎触发平台告警与通知）；UC-07 AF2（无越限不误告警）；UC-07 AF3（告警模板未启用时仅记录越限摘要，不影响任务完成状态） | `createSimulationTask`、`getSimulationTask`、`getSimulationTaskResult`（`violations`） | `internal.ruleengine.simulation-violation`（`emitSimulationViolationEvent` / `SimulationViolationEvent`）、`/api/ws#SIMULATION_TASK_STATUS` | `ViolationType`、`ViolationSeverity` → `AlarmSeverity` 同名映射；`SIM-400-001`、`SIM-404-002` | Sprint 2 (`4.4.3`) |
| **PBI-12** | EPIC-03 | P1 | UC-02 AF2（单任务超过 60 s 阈值被中断并标记 `TIMEOUT`）；UC-07 MF（历史任务按模型/状态/时间检索，版本与哈希审计）；UC-07 AF1（取消 `PENDING`/`RUNNING` 任务 → `CANCELLED` 并释放槽位） | `cancelSimulationTask`（`POST /api/simulation/tasks/{taskId}/cancel`）、`listSimulationTasks`（`page`/`size`/`status`/`taskType`/`modelId`/`createdFrom`/`createdTo`）、`getSimulationTask`、`cancelInternalTask`（`POST /internal/simulation/v1/tasks/{taskId}/cancel`） | `sim.task.res` 的 `status="TIMEOUT"/"CANCELLED"` 与 `error`（`SIM-408-001` / `reason="TIMEOUT"` / `CANCELLED_BY_USER`） | `SimulationTaskStatus`(`TIMEOUT`/`CANCELLED`)、`SimulationErrorPayload.reason`；`SIM-408-001`、`SIM-409-001`、`SIM-404-002`、`SIM-403-002`、`SIM-403-001`、`SIM-400-001` | Sprint 2 (`4.4.3`) |

### 2.2 逐 PBI 可观测验收标准（Sprint 2 门禁口径）

> 本节 AC 均可由黑盒观察（HTTP 状态码 / 响应字段 / 共享存储文件 / Kafka 报文 / 平台 `Alarm` 记录 / 结构化日志 / 构建与依赖树命令）判定；浮点断言统一使用 `1e-4` 容差（绝对或相对，见 §4.4），整数字段精确相等，禁止字符串化精确比对。

**PBI-07（自定义电网模型安全导入与管理）**

- **AC-07-1 合法上传（三类格式）**：以 `SIMULATION_ENGINEER` 身份 `POST /api/simulation/models`（`multipart/form-data`，`file` 必填、`name` 可选）上传合法 `.xiidm`、`.cdf`、`.m` 各一次 → 均 `201` + `GridModelResponse`，其中 `sourceType="UPLOAD"`、`builtInCase=null`、`format` 分别为 `XIIDM`/`IEEE_CDF`/`MATPOWER`、`objectKey="simulation/models/{tenantId}/{modelId}/model.{xiidm|cdf|m}"`、`sha256` 为 64 位小写十六进制且等于上传字节的实际 SHA-256、`sizeBytes` 等于实际上传字节数、`busCount`/`branchCount`/`generatorCount` 为正整数且与解析后统计一致、`deleted=false`、`tenantId` 等于调用者租户。
- **AC-07-2 存储与可读**：上传成功后共享存储存在对应 `objectKey` 文件且哈希可复算；`GET /api/simulation/models/{modelId}` 返回 `200` 且字段与创建响应一致；`GET /api/simulation/models?sourceType=UPLOAD` 可分页检索到该模型。
- **AC-07-3 格式白名单（UC-03 AF1）**：上传 `.cgmes`、`.ucte`、`.psse`、`.raw`、`.mat`、无扩展名文件 → 均 `400` + `SIM-400-002`；模型表新增行 = 0；共享存储无新对象；请求体声明 CGMES/UCTE/PSSE/PowerFactory/AMPL 语义同样归 `SIM-400-002`。
- **AC-07-4 大小上限（UC-03 AF1）**：`sizeBytes = 20971521`（`20 * 1024 * 1024 + 1`）→ `400` + `SIM-400-004`，无副作用；`sizeBytes = 20971520` 时**不得**返回 `SIM-400-004`（内容合法则 `201`，内容不合法则 `400` + `SIM-400-003`）。
- **AC-07-5 XXE 与畸形文件（UC-03 AF2）**：含 `<!DOCTYPE ... [<!ENTITY xxe SYSTEM "http://...">]>`、参数实体、`XInclude` 的 XIIDM 与 CDF 载荷 → `400` + `SIM-400-003`；测试诱饵 HTTP 端点未收到任何请求（零外连），诱饵本地文件内容不出现在响应、日志与落盘对象中；0 字节文件与随机二进制内容 → `400` + `SIM-400-003`；每次拒绝写一条上传安全审计日志（`tenantId`、`userId`、`sha256`/`sizeBytes`、拒绝原因码、`traceId`），日志条数 = 拒绝次数。
- **AC-07-6 路径与文件名安全**：文件名含 `..`、`/`、`\`、`%2e%2e` 编码或空字节 → `400` + `SIM-400-003`；落盘 `objectKey` 不含 `..`、不以 `/` 开头、不等于客户端文件名；哈希一律由服务端对实际字节计算，请求中任何客户端声明的哈希被忽略。
- **AC-07-7 上传模型参与计算**：以 `UPLOAD` 模型提交 `LOAD_FLOW`/`AC` 任务 → `202` + `PENDING`，最终 `SUCCEEDED`；`SimulationTaskResponse` 中 `modelSourceType="UPLOAD"`、`modelFormat` 与上传一致、`modelSha256` 等于上传哈希；`sim.task.req` 的 `model.sourceType/format/builtInCase=null/sha256/sizeBytes` 与模型元数据一致；结果可经 `GET .../result` 取回。
- **AC-07-8 服务端哈希校验**：将共享存储中 `model.{ext}` 篡改（字节变化但元数据不变）后再提交任务 → `sim.log` 侧校验失败，终态 `FAILED`、`error.code="SIM-400-003"`、`error.reason="INVALID_MODEL"`、`retryable=false`、`result=null`；`GET .../result` 返回 `409` + `SIM-409-001`。
- **AC-07-9 权限与租户**：`TENANT_ADMIN`、`SYS_ADMIN`、`CUSTOMER_USER` 调上传入口 → `403` + `SIM-403-001`；跨租户查询/删除他租户上传模型 → `403` + `SIM-403-002`（不泄露存在性）；`name` 缺省时取上传文件名（去扩展名，截断至 128 字符），提供时按 `1..128` 且去空白后非空校验，越界 → `400` + `SIM-400-001`；缺 `file` 字段或空文件名 → `400` + `SIM-400-001`。
- **AC-07-10 删除与追溯**：`DELETE` 已上传模型 → `204`，其后默认列表不含该项、`includeDeleted=true` 可见且 `deleted=true`；被历史任务引用的上传模型软删除后，历史任务 `modelSha256` 与结果文件仍可读（UC-03 AF3 延续）。
- **AC-07-11 审计与可观测**：上传成功与每次拒绝均写审计日志（成功率 `100%`），日志含 `tenantId`、`userId`、`traceId`；`EngineInfo.features.customModelUpload=true`；前端上传入口按角色与开关显隐。
- **AC-07-12 时延**：合法 ≤ `5 MB` XIIDM 的上传受理（含校验、解析、SHA-256、落存储并返回 `201`）P95 ≤ `3 s`（单机 Docker，连续 ≥ 20 次采样取 P95）。

**PBI-08（仿真参数配置与局部工况编辑）**

- **AC-08-1 结构校验（UC-04 AF1）**：`parameters.adjustments` 长度 `0..200`；长度 `201` → `400` + `SIM-400-001`（`details.field="parameters.adjustments"`）；元素缺 `elementType`/`elementId`/`targetPMw` → `400` + `SIM-400-001`（`details.field` 指向具体下标与字段）；`elementType` 非 `LOAD`/`GENERATOR` → `400` + `SIM-400-001`；`targetPMw` 超出 `[-10000, 10000]` → `400` + `SIM-400-001`；同请求内 `elementId` 重复 → `400` + `SIM-400-001`；`targetQMvar` 非数值且非 `null` → `400` + `SIM-400-001`。以上任一失败任务表新增行 = 0、不产生 Kafka 消息。
- **AC-08-2 元件存在性与类型匹配**：`elementId` 不存在于目标模型，或 `elementType` 与模型实际元件类型不匹配（如 `GENERATOR` 指向负荷）→ `400` + `SIM-400-001`（`details.field="parameters.adjustments[i].elementId"`）；`[]`（空数组）视为无调整，任务正常受理。
- **AC-08-3 应用顺序（冻结）**：先以 `loadScale` 缩放全部负荷，再按 `adjustments` 数组顺序覆盖指定元件目标值。可观测断言：以 `loadScale=1.5` 且对某 `LOAD` 指定 `targetPMw=X` 提交 → 结果中该负荷贡献为 `X`（而非 `1.5X`），且 `loadFlow.summary.totalLoadMw` 等于"未被覆盖负荷 × 1.5 + 被覆盖元件 `targetPMw` 之和"（由测试按模型原始值重算期望，绝对/相对容差 `1e-4`）。
- **AC-08-4 物理变化方向（UC-04 AF3）**：对 `IEEE_14` 将某 `LOAD` 的 `targetPMw` 提高 10% 后重算 → `totalLoadMw` 增加量等于调整增量（容差 `1e-4`），`totalGenerationMw` 增加，且 `totalGenerationMw - totalLoadMw = totalLossMw`（容差 `1e-4`）；将某 `GENERATOR` 的 `targetPMw` 下调 10% 后重算 → 该机出力下降、平衡机出力上升，`totalGenerationMw` 变化在容差内等于调整量；`targetQMvar=null` 时该元件无功保持原值（两次提交结果该电压量差异 ≤ `1e-4`），`targetQMvar` 非 `null` 时生效。
- **AC-08-5 参数快照留存**：任务 `parameters` 原样保存 `adjustments`（含 `targetQMvar=null` 与数组顺序）并补齐默认值；以不同 `adjustments` 连续提交的两个任务各自留存独立快照（互不覆盖），结果不同；历史任务快照不因后续任何编辑改变（UC-04 AF3）。
- **AC-08-6 模式覆盖**：`mode=AC` 与 `mode=DC` 下 `adjustments` 均生效（DC 下断言 `totalLoadMw` 变化量一致，`voltageKv`/`voltagePu`/`angleDeg` 可为 `null`）。
- **AC-08-7 与 N-1 叠加**：`N1_SECURITY_ANALYSIS` 任务的 `adjustments` 对基态与全部故障场景生效（`securityAnalysis.baseCase` 与基态 `loadFlow.summary` 与同参数 `LOAD_FLOW` 任务一致，容差 `1e-4`）。
- **AC-08-8 开关一致性**：生产配置 `SC_SIM_ADJUSTMENTS_ENABLED=true`；开关为 `false` 的部署覆盖下，非空 `adjustments` 仍必须返回 `501` + `SIM-501-001` 且不落库（保留 §8 P2 判定优先级）。

**PBI-09（N-1 故障安全分析与 `VariantManager` 复用优化）**

- **AC-09-1 受理与结构**：提交 `taskType="N1_SECURITY_ANALYSIS"` + `contingencies`（1..200 条）→ `202` + `PENDING`；`sim.task.req` 通过 AsyncAPI `SimTaskRequestMessage` schema 校验，`parameters.contingencies` 原样传递；`progressPercent` 按 `RUNNING` `0..99`、终态 `100` 推送。
- **AC-09-2 故障集校验（UC-05 AF1）**：`contingencies=[]`、缺失 `contingencies`、重复 `contingencyId`、`elementId` 不存在于模型、`elementType` 非 `BRANCH`/`TRANSFORMER`、`contingencyId` 为空串或长度 > 64 → `400` + `SIM-400-005`（`details` 指明非法项下标与 `contingencyId`），任务表新增行 = 0；`contingencies` 长度 `201` → `400` + `SIM-400-001`；`contingencies` 元素缺必填字段 → `400` + `SIM-400-001`（`details.field` 指向缺失字段）；`taskType="LOAD_FLOW"` 请求中出现 `contingencies` → `400` + `SIM-400-001`。
- **AC-09-3 结果结构（§8.3）**：`GET .../result` 返回 `200`，通过 OpenAPI `SimulationResult` schema 校验；`taskType="N1_SECURITY_ANALYSIS"`、`securityAnalysis≠null`、`securityAnalysis.mode` 等于请求模式、`securityAnalysis.baseCase.converged=true`、`contingencies[]` 数量与顺序等于请求、`summary.contingencyCount` = 请求长度、`convergedCount + nonConvergedCount + islandedCount + skippedCount = contingencyCount`、`summary.violationCount` = 顶层 `violations` 长度、每条 `contingencies[].violationCount` = 其 `violationIds` 长度且 `violationIds` 均可在顶层 `violations[]` 找到、`summary.maxLoadingPercent` 为全部已收敛场景最大值、`summary.minVoltagePu` 为已收敛场景最小值（DC 或全无数据时 `null`）；`sim.task.res` 的 `result.summary.failedContingencyCount = nonConvergedCount + islandedCount`，`summary.violationCount` 与 `violations` 长度一致。
- **AC-09-4 越限识别**：`violations` 与结果数值重算一致：`BRANCH_OVERLOAD` 当且仅当故障后该支路 `loadingPercent > branchLoadingLimitPercent`；`BUS_UNDER_VOLTAGE` / `BUS_OVER_VOLTAGE` 当且仅当 `voltagePu` 越出 `voltageLimits`；`phase` 取 `BASE_CASE`（`contingencyId=null`）或 `CONTINGENCY`（`contingencyId` 非空）；`violationId` 任务内唯一且以 `{phase}:{contingencyId|BASE}:{violationType}:{elementId}` 形式可推导；`violations` 按 `phase`→`contingencyId`→`violationId` 升序稳定排序；`severity` 严格按契约 §8.4 计算，不得前端或 Mock 层重算。
- **AC-09-5 孤岛/不收敛不中断（UC-05 AF2）**：含解列/孤岛故障的故障集（由 `tester-reg-b` 在 `tests/qa-suite/regression-powsybl/` 内固化并在报告中登记构造方式）→ 对应场景 `status="ISLANDED"`、`iterationCount=null`、`violationCount=0`、`violationIds=[]`；其余场景正常扫描并有各自 `status`；任务终态仍为 `SUCCEEDED`（基态收敛前提下）；`failedContingencyCount` 等于 `NON_CONVERGED + ISLANDED` 计数；任一场景不收敛 likewise 标注 `NON_CONVERGED` 且不使任务 `FAILED`。
- **AC-09-6 基态不收敛**：`contingencies` 合法但 `maxIterations=1`（合法区间内）导致基态不收敛 → 任务 `FAILED` + `error.code="SIM-422-001"` + `error.reason="MAX_ITERATION_REACHED"`，不生成 `result.json`，`GET .../result` 返回 `409` + `SIM-409-001`。
- **AC-09-7 规模与限流边界**：`contingencies` 长度 `200` 在 ≥ 200 条支路的模型（`tester-int` 自制合成 XIIDM 上传）上受理并完成；`SC_SIM_RATE_LIMIT_ENABLED=false` 时不得注入 `429`（`SIM-429-001` 在 Sprint 2 不可达，UC-05 AF3 归属 Sprint 3，不做验收）。
- **AC-09-8 `VariantManager` 复用（可观测）**：40 故障任务中模型文件读取/解析次数 = 1（`simulation-service` 单测断言解析调用计数 = 1，且运行期 `SharedStorage` 读取计数或指标显示模型读取 1 次）；`contingencies` 循环内不存在模型解析调用与 `new Network` 大对象（静态扫描 + 代码评审证据归档 `reports/sprint2/`）；对照口径：朴素重建为每故障 1 次解析（40 次），复用实现为 1 次，解析次数比 ≥ `40:1`。
- **AC-09-9 性能（NFR-01）**：`IEEE_30` 40 故障（`C-001..C-040`，`BRANCH`）N-1 任务端到端（`202` 至终态可查）P95 ≤ `8 s`（单机 Docker，默认参数，连续 ≥ 20 次采样取 P95）；单故障平均增量 ≤ `150 ms`；相对 Sprint 1 基态潮流 P95（≤ `2 s`）的 N-1 增量 ≤ `6 s`；采样波动 > 20% 时复测并在报告中说明。
- **AC-09-10 版本与引擎元数据**：N-1 任务的 `engine` 与 `EngineInfo` 均为 `powsyblVersion="7.5.0"`、`solverName="open-loadflow"`、`solverVersion="3.0.2"`、`jvmVersion="25"`；`EngineInfo.serviceVersion="4.4.3"`、`features.n1SecurityAnalysis=true`。

**PBI-10（单线图 SVG 生成与前端安全可视化）**

- **AC-10-1 服务端生成**：`generateDiagram=true` 且 `diagramType="SLD"` / `"NAD"` 的任务终态 `SUCCEEDED`，`result.diagram` 为 `{"type","objectKey","sha256"}`，`objectKey="simulation/results/{taskId}/diagram-sld.svg"`（或 `diagram-nad.svg`），文件存在、SHA-256 可复算一致；`generateDiagram=false` 时 `result.diagram=null` 且不产生 SVG 文件；`diagramType` 缺省按 `SLD`。
- **AC-10-2 端点语义**：`GET /api/simulation/tasks/{taskId}/diagram`（`type` 缺省 `SLD`）→ `200` + `Content-Type: image/svg+xml; charset=UTF-8`，正文以 `<svg` 开始；`type=SLD`/`NAD` 各自返回对应文件；任务非 `SUCCEEDED` → `409` + `SIM-409-001`；`SUCCEEDED` 但未生成图形或文件缺失 → `404` + `SIM-404-003`；任务不存在 → `404` + `SIM-404-002`；他租户任务 → `403` + `SIM-403-002`；`CUSTOMER_USER` → `403` + `SIM-403-001`。
- **AC-10-3 无头 AWT 与字体**：容器以 `JAVA_TOOL_OPTIONS=-Djava.awt.headless=true` 运行；Linux 容器镜像内含可用字体（`fc-list` 输出 ≥ 1 条字体记录）；SLD 与 NAD 生成过程日志无字体缺失、无 headless 相关异常；同一 SVG 生成在 Windows 宿主机（dev 进程）与 Linux 容器均成功；SVG 内至少 1 个非空 `<text>` 标签（无空标签串）。
- **AC-10-4 SVG 内容安全**：服务端落盘前校验，生成结果不含 `<script`、`on*=` 事件属性、`javascript:` 与 `<foreignObject>`（命中即 `FAILED` + `SIM-500-001` 并记审计，不得落盘）；`tester-int` 以注入方式替换共享存储 `diagram-sld.svg` 为恶意载荷（含 `<script>`、`onload=`、`javascript:` href、`<foreignObject>` 四类），前端加载后 DOM 中 `script` 节点数 = 0、事件属性数 = 0、注入的哨兵全局变量未被置位（零执行），控制台无脚本执行报错。
- **AC-10-5 前端渲染与图表（UC-06 MF）**：页面可缩放、可平移渲染单线图；ECharts 母线电压分布图数据点数 = `buses` 长度、支路负载率图数据点数 = `branches` 长度；页面展示的数值与 `GET .../result` 一致（双通道核对）；`generateDiagram=false` 的任务不渲染 SVG 区域且不报错；`CUSTOMER_USER` 无入口。
- **AC-10-6 空态与失败态（UC-06 AF2）**：`PENDING`/`RUNNING` 任务详情页展示"计算中"空态、`FAILED` 任务展示 `error.code` 与可读原因，页面无白屏、无未捕获异常、无 `500`；此状态下调用 `GET .../diagram` 返回 `409` + `SIM-409-001`。
- **AC-10-7 本地导出（UC-06 AF3）**：结果 JSON 与 SVG 均可导出到本地，文件名含 `taskId` 与扩展名（`.json` / `.svg`），下载内容 SHA-256 与共享存储文件一致。
- **AC-10-8 时延（NFR-01）**：`generateDiagram=true` 的 `IEEE_118` SLD 与 `IEEE_30` NAD 生成阶段耗时 P95 ≤ `1.5 s`（≥ 20 次采样）；`GET .../diagram` 返回 P95 ≤ `1.5 s`（≥ 20 次采样）；SVG 生成不得使同任务的 N-1 / 潮流端到端时延超出对应 P95 门槛。
- **AC-10-9 依赖与开关**：`deliverable/productservices/src/pom.xml` 锁定 `powsybl-single-line-diagram-core` `5.7.0`（同族 `powsybl-diagram` 组件同版本），`core` 依赖树 `powsybl` 命中 = 0；`EngineInfo.features.diagram=true`；开关为 `false` 的部署覆盖下 `generateDiagram=true` 不生成图形、`GET .../diagram` 返回 `501` + `SIM-501-001`。

**PBI-11（仿真越限结果联动规则引擎告警）**

- **AC-11-1 真实告警落库（UC-07 MF）**：`SC_SIM_ALERT_STUB=false` 部署下，提交产生越限的任务（默认参数下 `IEEE_14` 设 `branchLoadingLimitPercent=50.0`，或 N-1 含越限故障）→ 平台 `Alarm` 新增记录数 = `result.violations` 长度（1:1）；每条告警 `tenantId` 等于任务租户、`severity` 与对应 `Violation.severity` 逐条一致（`ViolationSeverity` → `AlarmSeverity` 同名映射）、可追溯到 `taskId` 与 `violationId`、`message` 非空且含 `elementId` 与 `value`/`limit` 数值。
- **AC-11-2 实时推送**：既有告警推送通道在告警生成时向前端推送，事件数与告警数一致；`/api/ws#SIMULATION_TASK_STATUS` 仍按契约推送任务状态，两者互不替代。
- **AC-11-3 无越限不误告警（UC-07 AF2，Sprint 2 复验）**：`violations=[]` 的任务（默认参数 `IEEE_14` AC 基线）→ 平台 `Alarm` 新增仿真来源记录 = 0，无 `SIMULATION_VIOLATION` 事件，任务仍 `SUCCEEDED`。
- **AC-11-4 幂等**：重放同一终态 `sim.task.res`、或重复消费同一结果 → 告警不重复（按 `taskId + violationId` 去重），告警条数不变；`GET .../result` 重复调用不产生新告警。
- **AC-11-5 告警模板未启用（UC-07 AF3）**：租户规则链/告警模板未启用的场景下，仅记录越限结果摘要（结构化日志 + 审计），不创建平台告警、不改变 `SUCCEEDED` 状态、不使任务 `FAILED`、不阻断后续任务。
- **AC-11-6 N-1 越限告警**：N-1 结果中 `phase="BASE_CASE"` 与 `phase="CONTINGENCY"` 的越限各自产生告警，`contingencyId` 可在告警信息中追溯；告警数 = 顶层 `violations` 长度；`severity` 映射一致。
- **AC-11-7 Mock 关闭可观测**：Sprint 1 的"仅日志 Mock 事件"路径在 `SC_SIM_ALERT_STUB=false` 下不再作为告警落点（同一业务字段改为真实投递）；`EngineInfo` 不新增任何告警相关布尔字段（仍仅 5 个冻结字段）；平台告警表存在仿真来源记录即为非 Mock 证据（归档于 `reports/sprint2/`）。
- **AC-11-8 审计与原有链路**：每次告警生成写审计日志（`tenantId`/`taskId`/`violationId`/`severity`），成功率 `100%`；`4.4.1`/`4.4.2` 原有设备告警与规则链链路无退化（轨道 B 回归 100%，见 AC-11-8 证据路径 `tests/qa-suite/regression-sconnect/`）。

**PBI-12（历史任务追溯、超时中断与手动取消）**

- **AC-12-1 检索（UC-07 MF）**：`GET /api/simulation/tasks` 支持 `page`（≥0，默认 0）、`size`（`1..100`，默认 20）、`status`、`taskType`、`modelId`、`createdFrom`、`createdTo`；各过滤条件单独与组合生效，`total` 等于满足条件的本租户任务总数，`items` 仅含本租户数据；`page=-1`、`size=0`、`size=101` → `400` + `SIM-400-001`；`createdFrom`/`createdTo` 非 ISO-8601 → `400` + `SIM-400-001`；`createdFrom > createdTo` → `400` + `SIM-400-001`（`details.field="createdFrom"`）。
- **AC-12-2 版本与哈希审计**：每个终态任务在 `SimulationTaskResponse` 中保留 `engine` 4 字段与 `modelSha256`、`modelFormat`、`modelSourceType`；模型软删除后历史任务仍可查询与取回结果（`SUCCEEDED`）；`resultSha256` 与 `result.json` 实际哈希一致；结果可下载（JSON/SVG 见 AC-10-7）。
- **AC-12-3 取消 `PENDING`（UC-07 AF1）**：`POST /api/simulation/tasks/{taskId}/cancel` → `202` + `SimulationTaskResponse`，`status="CANCELLED"`、`finishedAt` 非空、`progressPercent=100`、`result=null`；随后到达的 `RUNNING`/终态消息按状态机忽略，状态不回退；任务不生成 `result.json`；`GET .../result` 返回 `409` + `SIM-409-001`。
- **AC-12-4 取消 `RUNNING`（UC-07 AF1）**：取消请求 → `202`；`core` 调用 `POST /internal/simulation/v1/tasks/{taskId}/cancel` 返回 `202` + `CancelResponse`（`cancelRequested=true`、`state` 取 `RUNNING` 或 `UNKNOWN`）；任务在取消请求后 ≤ `5 s` 内进入终态 `CANCELLED`（`error` 可为 `null` 或 `reason="CANCELLED_BY_USER"`，`code` 若存在必须为冻结码）；计算槽位释放：取消后立即提交的合法任务可在原并发上限（`SC_SIM_MAX_CONCURRENT=2`）内正常执行并 `SUCCEEDED`。
- **AC-12-5 取消冲突与权限**：对 `SUCCEEDED`/`FAILED`/`TIMEOUT`/`CANCELLED` 任务取消 → `409` + `SIM-409-001`，终态不变；不存在任务 → `404` + `SIM-404-002`；他租户任务 → `403` + `SIM-403-002`；`CUSTOMER_USER` → `403` + `SIM-403-001`；`TENANT_ADMIN`（本租户）与 `SYS_ADMIN` 按 §7.2 允许；重复取消同一已终态任务第二次返回 `409` + `SIM-409-001`。
- **AC-12-6 取消可观测**：`/api/ws` 收到 `SIMULATION_TASK_STATUS` 事件且 `status="CANCELLED"`、`progressPercent=100`；任务详情 REST 与 WS 一致；不产生越限告警（无 `violations` 则不告警）。
- **AC-12-7 60 s 超时（UC-02 AF2）**：`SC_SIM_TIMEOUT_ENABLED=true`、`SC_SIM_TASK_TIMEOUT_SECONDS=60` 注入 `core` 与 `simulation-service` 两侧；三条可观测路径：① 排队超时（并发占满后入队任务等待 > `60 s`）→ `PENDING → TIMEOUT`；② 执行超时 → `RUNNING → TIMEOUT`（`simulation-service` 工作线程中断并上报终态）；③ 终态消息丢失时的 `core` Saga 兜底（`createdAt + 60 s + 补偿窗口` 内仍非终态）→ `TIMEOUT`。三者共同断言：`status="TIMEOUT"`、`progressPercent=100`、`result=null`、`error.code="SIM-408-001"`、`error.reason="TIMEOUT"`、`retryable=false`、不生成 `result.json`、`GET .../result` 返回 `409` + `SIM-409-001`；超时后槽位释放，后续合法任务可 `SUCCEEDED`。
- **AC-12-8 超时语义与误超时（冻结口径）**：`SIM-408-001` 在 Sprint 2 以任务终态 `error.code` 与 Kafka 终态 `error.code` 观测（契约 §9.2 的 HTTP `504` 属同步语义，Sprint 2 无同步求解端点，**不得**断言异步提交端点返回 `504`）；默认 60 s 阈值下，`IEEE_14`/`IEEE_30` 潮流与 `IEEE_30` 40 故障 N-1 任务不得被误置 `TIMEOUT`（连续 10 次执行 0 次超时）；开关为 `false` 的部署覆盖下不触发超时中断、状态机无 `TIMEOUT` 触发路径。
- **AC-12-9 超时配置校验（Sprint 2 冻结）**：`SC_SIM_TASK_TIMEOUT_SECONDS` 取值域冻结为整数 `[1, 3600]`；越界（`0`、`-1`、`3601`）或非整数时进程启动期配置校验失败（容器非 `0` 退出或 `/actuator/health=DOWN`，日志给出明确原因）；基线部署值固定 `60`，两侧一致（配置文本核对）。
- **AC-12-10 状态机与幂等**：`PENDING→RUNNING→TIMEOUT`、`PENDING→TIMEOUT`、`PENDING→CANCELLED`、`RUNNING→CANCELLED` 为合法迁移；`TIMEOUT`/`CANCELLED` 一旦写入不可回退；取消与超时竞争时首个写入终态生效，另一事件按幂等忽略并记指标；`sim.task.res` 不得上报 `PENDING`。

### 2.3 UC 路径的 Sprint 2 归属边界（防止越界验收与漏测）

| UC | 路径 | Sprint 2 是否验收 | Sprint 2 契约表现 / 归属说明 |
| --- | --- | --- | --- |
| UC-01 | MF / AF1 / AF2 / AF3 | 复验（不新增） | Sprint 1 已验收；Sprint 2 由累计回归（`4.4.1` + `4.4.2`）保持 100% |
| UC-02 | MF | 复验（扩展） | Sprint 1 闭环保持；新增 N-1 任务与取消/超时终态事件在同一通道 |
| UC-02 | AF1 | 复验（扩展） | 新增 `UPLOAD` 模型哈希不一致 → `FAILED` + `SIM-400-003`（`INVALID_MODEL`）；`SIM-400-005` 为提交前同步拒绝不产生 `FAILED` |
| UC-02 | **AF2** | **是（Sprint 2 新增）** | `SC_SIM_TIMEOUT_ENABLED=true`：60 s 超时中断 → `TIMEOUT` + `SIM-408-001`（AC-12-7/12-8） |
| UC-02 | AF3 | 复验（扩展） | `taskId` 幂等保持；新增取消/超时终态后的乱序消息忽略 |
| UC-03 | **MF（上传路径）** | **是（Sprint 2 新增）** | `POST /api/simulation/models` `201` + `UPLOAD` 模型（AC-07-1/2/7）；内置算例路径保持 |
| UC-03 | **AF1** | **是（Sprint 2 新增）** | 非白名单后缀 → `400` + `SIM-400-002`；> 20 MB → `400` + `SIM-400-004`（AC-07-3/4） |
| UC-03 | **AF2** | **是（Sprint 2 新增）** | XXE / 畸形拓扑 → `400` + `SIM-400-003` + 审计日志（AC-07-5） |
| UC-03 | AF3 | 复验 | 逻辑软删除 + 历史任务 `modelSha256` 追溯（AC-07-10） |
| UC-04 | MF | 复验（扩展） | 新增 `adjustments` 与 `loadScale` 叠加路径（AC-08-3/4/6） |
| UC-04 | AF1 | 复验（扩展） | 新增 `adjustments` 结构/语义/数值越界拦截（AC-08-1/2） |
| UC-04 | AF2 | 复验 | `maxIterations=1` 不收敛 → `FAILED` + `SIM-422-001`（N-1 基态同样适用，AC-09-6） |
| UC-04 | **AF3** | **是（Sprint 2 新增）** | 局部负荷/发电机调整后重算，新旧任务快照保留可对比（AC-08-3/4/5） |
| UC-05 | **MF** | **是（Sprint 2 新增）** | N-1 批量扫描 + `VariantManager` 复用 + 越限清单（AC-09-1/3/4/8/9） |
| UC-05 | **AF1** | **是（Sprint 2 新增）** | 故障集为空 / 元件不存在 / 重复 / 类型非法 → `400` + `SIM-400-005`（AC-09-2）；`contingencies` 长度越界/缺必填 → `400` + `SIM-400-001` |
| UC-05 | **AF2** | **是（Sprint 2 新增）** | 孤岛 / 不收敛场景标注，不中断其余故障扫描（AC-09-5） |
| UC-05 | AF3 | 否（Sprint 3） | `SC_SIM_RATE_LIMIT_ENABLED=false`：不注入 `429`，`SIM-429-001` 不作 Sprint 2 门禁（PBI-14） |
| UC-06 | **MF** | **是（Sprint 2 新增）** | SLD/NAD SVG 返回 + `DOMPurify` 渲染 + ECharts（AC-10-1/2/5） |
| UC-06 | **AF1** | **是（Sprint 2 新增）** | 恶意 SVG 被消毒，零 XSS 执行（AC-10-4） |
| UC-06 | **AF2** | **是（Sprint 2 新增）** | `PENDING`/`FAILED` 展示空态与失败原因，非白屏（AC-10-6） |
| UC-06 | **AF3** | **是（Sprint 2 新增）** | 导出结果 JSON 与 SVG 到本地（AC-10-7） |
| UC-07 | **MF（进度追踪）** | 复验 | WS `SIMULATION_TASK_STATUS` 与 REST 一致（Sprint 1 保持） |
| UC-07 | **MF（真实告警联动）** | **是（Sprint 2 新增）** | 越限 → 规则引擎 → 平台 `Alarm` 落库与推送（AC-11-1/2/6） |
| UC-07 | **AF1** | **是（Sprint 2 新增）** | 取消 `PENDING`/`RUNNING` → `CANCELLED` 并释放槽位（AC-12-3/4/5/6） |
| UC-07 | AF2 | 复验（真实告警下） | 无越限不误告警（AC-11-3），由 Mock 路径改判为真实告警路径复验 |
| UC-07 | **AF3** | **是（Sprint 2 新增）** | 告警模板未启用仅记录越限摘要，不影响任务状态（AC-11-5） |
| UC-08 | MF / AF2 | 复验 | 角色分配与跨租户授权拦截保持；新增第二租户自动初始化使用例全量执行 |
| UC-08 | AF1 | 否（Sprint 3） | 撤权即时生效属 PBI-13 |
| UC-09 | MF / AF1 / AF2 | 否（Sprint 3） | Sprint 2 仅要求 `/actuator/health=UP`（含 KLU 自检）与 `/actuator/prometheus` 原生指标可用；聚合面板与 `429` 不验收（PBI-13/PBI-14） |
| UC-10 | MF / AF1 / AF2 | 否（Sprint 3） | Sprint 2 保持单副本，接口与状态机不得假设单机；故障切换/降级/MTTR 不验收（PBI-15） |

### 2.4 判定优先级（Sprint 2 冻结，命中即返回）

- **P1 鉴权**：无/无效/过期 JWT → `401` + `SIM-401-001`；角色不在该操作允许集合 → `403` + `SIM-403-001`。
- **P2 开关先于资源判定**：对应能力开关为 `false` 时，在资源存在性判定前返回 `501` + `SIM-501-001`（Sprint 2 生产配置 6 项均 `true`，该分支仅由开关一致性用例以部署覆盖验证）。
- **P3 任务提交顺序**：`401` → `403`（角色）→ `404` + `SIM-404-001`（`modelId` 不存在或已删除）→ `403` + `SIM-403-002`（`modelId` 属他租户）→ `400` + `SIM-400-001`（schema：缺字段/类型/枚举/长度）→ `400` + `SIM-400-001`（数值区间）→ `400` + `SIM-400-001`（`adjustments` 语义：元件不存在/类型不匹配/重复）→ `400` + `SIM-400-005`（N-1 故障集语义：空/重复/元件不存在/`elementType` 非法）→ `202`。
- **P4 上传顺序**：`401` → `403`（角色）→ `400` + `SIM-400-002`（后缀/格式不在白名单或缺失，且先于大小与解析）→ `400` + `SIM-400-004`（`sizeBytes > 20971520`）→ `400` + `SIM-400-003`（空文件/畸形/XXE/文件名路径非法/解析失败）→ `201`。`name` 长度越界与缺 `file` 归 `SIM-400-001`，在 P2 之后、格式判定之前返回。
- **P5 `generateDiagram=true`**：不进入任何拒绝分支；Sprint 2 下 `SLD` 与 `NAD` 均生成，`diagram` 写入结果与 `result.diagram`。
- **P6 `contingencies` 归属**：`taskType="LOAD_FLOW"` 请求中出现 `contingencies` → `400` + `SIM-400-001`；`taskType="N1_SECURITY_ANALYSIS"` 且 `contingencies` 为空 → `400` + `SIM-400-005`（Sprint 2 起，不再 `501`）。

### 2.5 错误码可达性速查（Sprint 2）

| 错误码 | Sprint 2 触发入口 | HTTP / 承载 |
| --- | --- | --- |
| `SIM-400-001` | 任务参数越界/耦合、`adjustments` 结构或语义非法、上传 `name`/`file` 缺失、分页与时间过滤非法、`contingencies` 长度越界或元素缺必填 | `400`（REST） |
| `SIM-400-002` | 上传后缀/格式不在白名单（含 `.mat`、无扩展名）、请求 CGMES/UCTE/PSSE/PowerFactory/AMPL | `400`（REST） |
| `SIM-400-003` | 空文件、畸形解析、XXE、路径/文件名非法、服务端模型哈希不一致 | `400`（REST）/ `FAILED` 终态 `error.code` |
| `SIM-400-004` | 上传文件 > `20971520` 字节 | `400`（REST） |
| `SIM-400-005` | N-1 故障集为空/重复 `contingencyId`/元件不存在/`elementType` 非法/`contingencyId` 为空或 > 64 字符 | `400`（REST） |
| `SIM-401-001`、`SIM-403-001`、`SIM-403-002` | 认证与越权矩阵（含取消、图形、N-1、上传、跨租户） | `401` / `403`（REST） |
| `SIM-404-001`、`SIM-404-002`、`SIM-404-003` | 模型/任务/结果或图形缺失 | `404`（REST） |
| `SIM-408-001` | 60 s 超时任务终态 | `TIMEOUT` 终态 `error.code` + `sim.task.res`（异步，无 `504`） |
| `SIM-409-001` | 终态取消、未成功任务取结果/图形、非法迁移 | `409`（REST） |
| `SIM-422-001` | AC/DC 基态不收敛（潮流与 N-1 基态） | `FAILED` 终态 `error.code` |
| `SIM-429-001` | 不启用（`SC_SIM_RATE_LIMIT_ENABLED=false`） | Sprint 2 不可达，不作门禁 |
| `SIM-500-001`、`SIM-501-001`、`SIM-503-001`、`SIM-503-002` | 未预期异常归一化 / 开关为 `false` 的 501 分支 / 引擎或 Kafka 不可用 / 图形与 KLU 初始化失败 | `500` / `501` / `503`（REST）或终态 `error.code` |

---

## 3. Sprint 2 能力开关变更表（11 项）

### 3.1 11 项开关（`docs/02-requirements/contracts/simulation-flags.defaults.env` 单一事实来源）

| # | 配置项 | Sprint 1（`4.4.2`） | Sprint 2（`4.4.3`） | 变更 | 控制范围 | 直接可观测影响 |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | `SC_SIM_CUSTOM_MODEL_ENABLED` | `false` | **`true`** | 翻转 | `POST /api/simulation/models` 与 `UPLOAD` 模型任务 | 上传 `201`；`features.customModelUpload=true`；前端显示上传入口；关闭时仍 `501` + `SIM-501-001` |
| 2 | `SC_SIM_ADJUSTMENTS_ENABLED` | `false` | **`true`** | 翻转 | `parameters.adjustments` 局部工况编辑 | 非空 `adjustments` 参与计算并留存快照；关闭时 `501` + `SIM-501-001` |
| 3 | `SC_SIM_N1_ENABLED` | `false` | **`true`** | 翻转 | `N1_SECURITY_ANALYSIS` 任务与故障集参数 | N-1 任务 `202` 并产出 `securityAnalysis`；`features.n1SecurityAnalysis=true` |
| 4 | `SC_SIM_DIAGRAM_ENABLED` | `false` | **`true`** | 翻转 | SVG 生成与 `GET .../diagram` | `generateDiagram=true` 生成 SLD/NAD；`GET .../diagram` 返回 `200` `image/svg+xml`；`features.diagram=true` |
| 5 | `SC_SIM_CANCEL_ENABLED` | `false` | **`true`** | 翻转 | `POST .../cancel` 与内部取消接口 | 取消 `202` 并终态 `CANCELLED`；终态取消 `409`；`features.cancel=true` |
| 6 | `SC_SIM_TIMEOUT_ENABLED` | `false` | **`true`** | 翻转 | 单任务 60 s 超时中断与 Saga 兜底 | `TIMEOUT` + `SIM-408-001` 可达；`PENDING→TIMEOUT`、`RUNNING→TIMEOUT` 生效 |
| 7 | `SC_SIM_ALERT_STUB` | `true` | **`false`** | 翻转 | 越限联动是否走事件日志 Mock | 越限生成真实平台 `Alarm` 并推送；Mock 日志事件不再作为告警落点 |
| 8 | `SC_SIM_RATE_LIMIT_ENABLED` | `false` | 保持 `false` | 保持 | 有界队列、并发上限与 `429` | 不注入 `429`；`SIM-429-001` 不作 Sprint 2 门禁（Sprint 3 置 `true`） |
| 9 | `SC_SIM_MAX_CONCURRENT` | `2` | 保持 `2` | 保持 | 单副本并发求解上限（RB-13 默认） | 求解并发 ≤ 2；超出排队，不 OOM；取消/超时后槽位可释放并被复用 |
| 10 | `SC_SIM_QUEUE_CAPACITY` | `10` | 保持 `10` | 保持 | 排队容量（RB-13 默认） | 队列容量基线值；因开关 8 为 `false`，不做队列满拒绝验收 |
| 11 | `SC_SIM_TASK_TIMEOUT_SECONDS` | `60` | 保持 `60` | 保持 | 单任务超时阈值（RB-13 默认，取值域冻结 `[1, 3600]`） | 两侧一致注入；超时由开关 6 控制；越界配置启动期校验失败（AC-12-9） |

**合计**：7 项翻转（第 1~7 行，含 `SC_SIM_ALERT_STUB` 由 `true`→`false`）、4 项保持（第 8~11 行）。

### 3.2 `EngineInfo.features`（5 个冻结布尔字段全部为 `true`）

| `features` 字段 | Sprint 1（`4.4.2`） | Sprint 2（`4.4.3`） | 对应开关 | 备注 |
| --- | --- | --- | --- | --- |
| `customModelUpload` | `false` | **`true`** | `SC_SIM_CUSTOM_MODEL_ENABLED` | 上传入口开放 |
| `loadFlow` | `true` | **`true`** | 无（真实能力） | `LOAD_FLOW` AC/DC 保持 |
| `n1SecurityAnalysis` | `false` | **`true`** | `SC_SIM_N1_ENABLED` | N-1 可提交 |
| `diagram` | `false` | **`true`** | `SC_SIM_DIAGRAM_ENABLED` | SLD/NAD 可生成与获取 |
| `cancel` | `false` | **`true`** | `SC_SIM_CANCEL_ENABLED` | 取消入口开放 |

**硬约束**：`EngineInfo.features` 只有上述 5 个冻结布尔字段，**不得新增** `adjustments`/`timeout`/`alert`/`rateLimit` 等字段；`serviceVersion="4.4.3"`、`powsyblVersion="7.5.0"`、`solverName="open-loadflow"`、`solverVersion="3.0.2"`、`jvmVersion="25"`、`supportedTaskTypes=["LOAD_FLOW","N1_SECURITY_ANALYSIS"]`、`supportedFormats=["XIIDM","IEEE_CDF","MATPOWER"]`。

### 3.3 开关一致性硬约束

- 11 项须在 `core` 与 `simulation-service` 两侧部署配置中以相同取值注入；任一取值与 §3.1 不一致即为缺陷；单一事实来源为 `docs/02-requirements/contracts/simulation-flags.defaults.env`。
- 任一开关为 `false` 时，`EngineInfo.features` 对应项必须为 `false`，受限入口返回 `501` + `SIM-501-001`，**不得返回伪造成功、不得静默降级**。
- `SC_SIM_ALERT_STUB=false` 后仍不得跳过越限计算与结果文件生成；告警仅替换投递目的地（由日志 Mock 改为平台 `Alarm`）。
- 开关取值以部署 env 注入；测试需要验证 `false` 分支时，须使用测试侧独立 overlay 文件（不得修改 `contracts/simulation-flags.defaults.env` 与仓库默认部署值），并在报告中标注该用例的覆盖取值。

### 3.4 Sprint 2 的 `501` 边界

- Sprint 2 生产配置下上述 6 项能力全部开放，`POST /api/simulation/models`、非空 `adjustments`、`N1_SECURITY_ANALYSIS`、`GET .../diagram`、`POST .../cancel` 均**不得**再返回 `501`。
- `501` + `SIM-501-001` 仅作为"开关为 `false` 时的兜底分支"保留，由开关一致性用例以部署覆盖验证。
- 已撤销的 Sprint 1 Stub 期望（例如"N-1 提交返回 `501`"、"`GET .../diagram` 返回 `501`"、"取消返回 `501`"）在 Sprint 2 用例中一律改为真实功能断言，不得残留。

---

## 4. Stage 2 三轨测试先行交接清单

### 4.1 通用交接规则（三轨共同遵守，含 Sprint 1 过程改进）

1. **顺序**：三轨用例与失败红灯脚本必须先于 `dev` 实现落盘；红灯脚本在 `4.4.2` 基线上真实运行且 `exit != 0`，保留命令、退出码与日志路径（`reports/sprint2/red-light/`）。
2. **写入边界**：`tester-int` 仅写 `tests/qa-suite/integration/`；`tester-reg-a` 仅写 `tests/qa-suite/regression-sconnect/` 与 `tests/qa-suite/ec1/`；`tester-reg-b` 仅写 `tests/qa-suite/regression-powsybl/`。不得改 `deliverable/`、`docs/02-requirements/`、`tests/qa-suite/` 下他人目录。
3. **不得改冻结契约**：`docs/02-requirements/contracts/**`（含 `fixtures/*.v1.json`）只读；新增夹具写在各自测试目录。
4. **用例格式**：按 `templates/交付与度量模板集.md` 第 1 节 7 列（`TC-<模块>-<三位序号>`，类型取 `功能/异常/边界/安全/性能/回归/冒烟`）；追溯矩阵按第 2 节，第 2 列必须写 `UC-xx 路径` + `PBI-xx`；一个用例只验证一个主断言。
5. **断言口径**：状态码精确、枚举值闭合、错误码用冻结 `SIM-xxx` 串；浮点用 `1e-4` 容差（绝对或相对，§4.4），整数精确；禁止对 JSON 做字符串化精确比对。
6. **Sprint 1 过程改进（强制落地）**：
   - **第二租户自动初始化**：`tester-int` 夹具自动创建第二租户（`tenant-b`）与该租户 `SIMULATION_ENGINEER` 账号，凡涉及跨租户的用例（`403` + `SIM-403-002`）必须自动执行，不得再以"待手工准备"为由记为未执行。
   - **未执行项归零**：Sprint 1 挂账的 40 项（轨道 A 30 / 轨道 B 9 / 轨道 C 1）在 Sprint 2 Stage 4 全量执行；确有环境不可执行项必须在报告中以 `NOT_EXECUTED` 清单显式落盘并给出复测命令，不得静默省略。
   - **覆盖率归档强制**：`dev` 单元测试必须产出并归档 `jacoco.csv`（`reports/sprint2/build-logs/jacoco-core.csv`、`jacoco-simulation.csv`），覆盖率为门禁项而非口头声明。
   - **启动上下文单测**：`core` 与 `simulation-service` 的模块顶层 `test/` 必须包含 Spring 启动上下文用例（`@SpringBootTest` 等价上下文加载），防止配置缺失、Bean 装配失败或开关误配在单测阶段逃逸到运行期。
   - **度量契约**：`metrics.json` 按角色/切片分桶，回合数与 `max_turns=16` 逐段对齐（关闭 Sprint 1 挂账项 4）。
7. **公平性**：`dev` 不挂载 `tests/qa-suite/`；用例不得引用 `deliverable/` 内部类名/包名，除非验证构建与目录约束（`artifactId=simulation`、`deliverable/productservices/src/pom.xml`、无 `src/test/`、依赖树无数据库驱动）。
8. **对照测量**：性能与安全对照（朴素重建 vs `VariantManager`、明文 SVG vs 消毒后 DOM）须在同一单机 Docker 环境、同一镜像 Tag 下测量并记录原始样本与计算脚本。

### 4.2 轨道 A — `tester-int`（`tests/qa-suite/integration/`）：契约与集成测试

**覆盖的 UC 路径**：UC-02 MF/AF1/AF2/AF3；UC-03 MF（上传）/AF1/AF2/AF3；UC-04 MF/AF1/AF2/AF3；UC-05 MF/AF1/AF2；UC-06 MF/AF1/AF2/AF3；UC-07 MF（真实告警）/AF1/AF2/AF3；UC-01 越权矩阵复验。

| 组 | 必测项 | 断言要点 |
| --- | --- | --- |
| A-S2-1 上传契约 | `uploadGridModel` schema（`multipart/form-data`，`file` 必填、`name` 可选）、三类格式成功路径 | `201` + `GridModelResponse` 必填字段齐全；`sourceType="UPLOAD"`、`builtInCase=null`、`objectKey` 路径模板、`sha256`/`sizeBytes` 与实际字节一致；`400/401/403` 错误体 7 字段齐全 |
| A-S2-2 上传安全（XXE/畸形） | DOCTYPE 外部实体、参数实体、XInclude、0 字节、随机二进制、畸形 XML、路径穿越文件名 | 均 `400` + `SIM-400-003`；诱饵 HTTP 端点零请求（零外连）；诱饵文件内容不出现；模型表新增行 = 0；共享存储无新对象；审计日志条数 = 拒绝次数 |
| A-S2-3 上传大小与后缀边界 | 集 S2-A 变量 V1（`sizeBytes`）与后缀白名单；P4 判定顺序 | `0/1/2` 字节 → `400` + `SIM-400-003`；`20971519/20971520` 不得返回 `SIM-400-004`；`20971521` → `400` + `SIM-400-004`；`.mat`/无扩展名/`.cgmes` → `400` + `SIM-400-002`（且 `25MB+.cgmes` 优先 `002`） |
| A-S2-4 `adjustments` 契约与语义 | 集 S2-A 变量 V2/V3；结构/类型/重复/不存在元件；应用顺序与物理方向 | 长度 `0` 接受、`201` → `400` + `SIM-400-001`；`targetPMw` 越界 `400` + `SIM-400-001`；`elementType` 错配 `400` + `SIM-400-001`；`loadScale` 缩放与 `adjustments` 覆盖顺序按 AC-08-3 重算；`totalLoadMw`/`totalGenerationMw`/`totalLossMw` 容差 `1e-4`；`targetQMvar=null` 保持原值 |
| A-S2-5 N-1 故障集校验 | 集 S2-A 变量 V4/V5；空/重复/不存在元件/`elementType` 非法；P6 归属 | 空集 → `400` + `SIM-400-005`；重复 `contingencyId` → `400` + `SIM-400-005`；未知 `elementId` → `400` + `SIM-400-005`；`contingencies=201` → `400` + `SIM-400-001`；`LOAD_FLOW` 带 `contingencies` → `400` + `SIM-400-001`；拒绝时任务表新增行 = 0 |
| A-S2-6 N-1 结果结构 | `securityAnalysis`（§8.3）字段完整性、计数自洽、排序、`violationIds` 引用、DC 模式 | 四计数之和 = `contingencyCount`；`violationCount` = 顶层 `violations` 长度；`maxLoadingPercent`/`minVoltagePu` 与逐场景数值一致（`1e-4`）；DC 下 `minVoltagePu=null`；`sim.task.res` 的 `failedContingencyCount` 自洽；`result.json` 与 REST 一致（双通道） |
| A-S2-7 孤岛/不收敛 | 含孤岛故障的故障集、含不收敛场景的故障集、基态不收敛 | `ISLANDED` 场景 `iterationCount=null`、`violationCount=0`；其余场景仍产出结果；任务 `SUCCEEDED`；基态不收敛 → `FAILED` + `SIM-422-001`、无 `result.json`、`GET .../result` `409` + `SIM-409-001` |
| A-S2-8 SVG 契约 | `generateDiagram=true` 的 SLD/NAD 任务、`GET .../diagram` 语义、`result.diagram` 引用 | `200` + `image/svg+xml`；`objectKey` 与 `sha256` 可复算；`type` 缺省 `SLD`；非 `SUCCEEDED` → `409` + `SIM-409-001`；未生成/缺失 → `404` + `SIM-404-003`；他租户 → `403` + `SIM-403-002`；`generateDiagram=false` 时 `diagram=null` 且无 SVG 文件 |
| A-S2-9 SVG 安全（零 XSS） | 恶意 SVG 注入（`<script>`、`onload=`、`javascript:` href、`<foreignObject>`）与前端渲染入口 | DOM 中 `script` 节点 = 0、事件属性 = 0、哨兵全局变量未置位、控制台无执行报错；服务端生成物不含 `<script`/`on*=`/`javascript:`/`foreignObject`；消毒前后 DOM 节点数差异可观测 |
| A-S2-10 真实告警联动 | `SC_SIM_ALERT_STUB=false` 下潮流越限、N-1 越限、无越限、模板未启用、重复消费 | 告警条数 = `violations` 长度；`severity` 逐条与 `Violation.severity` 一致；`tenantId`/`taskId` 可追溯；无越限告警新增 = 0；重复消费不新增；模板未启用仅记录摘要且任务 `SUCCEEDED`；原有设备告警表无串扰 |
| A-S2-11 手动取消 | `PENDING`/`RUNNING`/终态取消、重复取消、权限矩阵、跨租户 | `202` + `CANCELLED`（`finishedAt` 非空、`progressPercent=100`）；`RUNNING` 取消 ≤ `5 s` 生效；终态取消 `409` + `SIM-409-001`；`404` + `SIM-404-002`；`403` + `SIM-403-002`；`CUSTOMER_USER` `403` + `SIM-403-001`；取消不生成 `result.json`；WS 收到 `CANCELLED` |
| A-S2-12 60 s 超时 | 排队超时、执行超时、Saga 兜底、取消与超时竞争、误超时 | `status="TIMEOUT"`、`error.code="SIM-408-001"`、`reason="TIMEOUT"`、`result=null`、`progressPercent=100`；不生成 `result.json`；槽位释放；常规任务 10 次执行 0 次误超时；不返回 HTTP `504` 的期望值 |
| A-S2-13 任务检索 | `status`/`taskType`/`modelId`/`createdFrom`/`createdTo` 组合、分页、非法过滤、租户隔离 | `total` 与 `items` 自洽；跨租户不出现在列表；`page=-1`/`size=0`/`size=101`/时间格式非法/`createdFrom>createdTo` → `400` + `SIM-400-001` |
| A-S2-14 跨租户自动验证（第二租户） | 自动初始化 `tenant-b` 及其 `SIMULATION_ENGINEER`，遍历模型/任务/结果/图形/取消/列表 | 跨租户统一 `403` + `SIM-403-002`（不泄露存在性）；本租户 `200`；用例自动执行、无"待执行"残留 |
| A-S2-15 开关与 `features` | 11 项开关取值核对、`features` 5 字段全 `true`、`serviceVersion="4.4.3"`、`501` 兜底分支（部署覆盖） | 两侧配置取值逐项一致；`EngineInfo` 字段与契约逐字一致且无未定义字段；`false` 覆盖下受限入口 `501` + `SIM-501-001` 且无副作用；Sprint 1 旧 `501` 期望已全部替换 |
| A-S2-16 存储与构建边界 | `objectKey` 路径规范、原子写入、`src/test/` 不存在、依赖树、镜像 Tag、`connectivity/` 只读 | 上传/结果/图形路径符合 §8.1；`simulation-service` 依赖树无 PostgreSQL/Cassandra 驱动；`core` 依赖树无 `powsybl`；镜像 Tag `sconnect/*:4.4.3`；不存在 `deliverable/productservices/simulation-service/`；仓库无 `src/test/` |
| A-S2-17 性能 | NFR-01 全部条目（见 §5） | 上传受理 P95 ≤ `3 s`；N-1 40 故障 P95 ≤ `8 s`；SVG 生成与返回 P95 ≤ `1.5 s`；记录原始样本与 P95 计算脚本 |
| A-S2-18 存量未执行项 | Sprint 1 未执行 30 项（轨道 A）复跑 | 全量执行或 `NOT_EXECUTED` 显式落盘并附复测命令 |

**红灯脚本要求**：至少一组一键执行脚本（如 `tests/qa-suite/integration/run.sh`），支持按组（A-S2-*）选择；在 `4.4.2` 基线上因上传入口 `501`、N-1 `501`、`GET .../diagram` `501`、取消 `501`、`features` 全 `false`、无真实告警而 `exit != 0`，并输出失败项清单。

### 4.3 轨道 B — `tester-reg-a`（`tests/qa-suite/regression-sconnect/` + `tests/qa-suite/ec1/`）：累积零退化回归与 EC1 冒烟

**覆盖的 UC 路径**：UC-01 MF/AF1/AF2/AF3（登录与入口）；UC-02 MF（EC1 冒烟闭环）；UC-08 MF/AF2（角色治理回归）；`4.4.1` 与 `4.4.2` 既有全部能力。

| 组 | 回归对象 | 断言要点 |
| --- | --- | --- |
| B-S2-1 `4.4.1` 基线（承接 Sprint 1 B-1~B-8） | 认证与账号、设备与遥测、协议接入、规则与告警、看板与前端、边缘与解耦服务、数据库与初始化、部署入口 | 全部与 `4.4.1` 一致；`connectivity/` 无修改（只读挂载证据）；`edgeruntime/` 行为不变 |
| B-S2-2 `4.4.2` 增量（Sprint 1 交付面） | `SIMULATION_ENGINEER` 登录与菜单、内置 IEEE 算例列表/实例化、`LOAD_FLOW` AC/DC 闭环、任务分页、WS `SIMULATION_TASK_STATUS`、越权 `401/403/403-002` | 行为与 `4.4.2` 一致；无退化；原 `501` Stub 入口在 `4.4.3` 上按新契约表现（由轨道 A 断言，回归仅覆盖未变更部分） |
| B-S2-3 累积零退化 | `4.4.1` + `4.4.2` 累积用例集在 `4.4.3` 上全量执行 | 通过率 `100%`（失败数 = 0）；失败项落缺陷单并附请求/响应片段 |
| B-S2-4 EC1 冒烟扩展（见下表） | 冒烟新增上传、N-1、SVG、`features`、取消冲突断言 | 完整模式 `exit 0`、连续 3 次、每次 ≤ `180 s` |
| B-S2-5 挂账项复核 | `sconnect-edge-1` 独立库初始化（Sprint 1 挂账项 2） | `docker compose up` 后边缘容器 `Up`；EC1 含边缘断言 |
| B-S2-6 原告警链路隔离 | 设备告警/规则链在 `SC_SIM_ALERT_STUB=false` 下的隔离 | 仿真告警不串扰原有设备告警；原告警链路 100% 通过 |

**EC1 冒烟扩展点（`tests/qa-suite/ec1/smoke.sh` 完整模式）**

| 步骤 | 断言（可观测） | 失败行为 |
| --- | --- | --- |
| E-1 环境与镜像 | `core`、`simulation-service`（`/actuator/health=UP` 含 KLU 自检）、`webconsole`、`connectivity` 健康；镜像 Tag 均为 `4.4.3`（非 `latest`） | `exit != 0` 并打印 `FAIL: E-1` |
| E-2 既有基线断言保持 | Sprint 1 E-2~E-9 全部断言保持（内置列表、实例化、潮流闭环、结果 `totalLossMw=13.393272 ± 1e-4`、越权 `403`） | 同上 |
| E-3 `features` 与版本 | `GET /internal/simulation/v1/engine`：`serviceVersion="4.4.3"`，`features` 5 字段全 `true` | 同上 |
| E-4 自定义模型上传 | 以 `SIMULATION_ENGINEER` 上传 ≤ 1 MB 合法 XIIDM 夹具 → `201`，`sourceType="UPLOAD"`，`sha256` 与上传字节一致 | 同上 |
| E-5 上传模型参与计算 | 以上传模型提交 `LOAD_FLOW`/`AC` → `202` 至 `SUCCEEDED`，`modelSourceType="UPLOAD"` | 同上 |
| E-6 N-1 冒烟 | `N1_SECURITY_ANALYSIS` + 3 条 `BRANCH` 故障（`IEEE_30`）→ `SUCCEEDED`，`securityAnalysis.contingencyCount=3`，`contingencies` 长度 = 3 | 同上 |
| E-7 SVG 冒烟 | `generateDiagram=true` 任务 → `GET .../diagram` `200` + `image/svg+xml`，体积 ≥ 1 字节且不含 `<script` | 同上 |
| E-8 取消语义冒烟 | 对已 `SUCCEEDED` 任务调用取消 → `409` + `SIM-409-001`（确定性，不依赖竞争） | 同上 |
| E-9 真实告警冒烟 | `branchLoadingLimitPercent=50.0` 的越限任务 → 告警新增条数 = `violations` 长度且 > 0 | 同上 |
| E-10 汇总与退出码 | 全部断言通过才 `exit 0`；任一失败输出失败项名称与响应片段并 `exit != 0` | — |

**冒烟时延与红灯要求**：连续 3 次执行每次 wall-clock ≤ `180 s`；扩展断言在 `4.4.2` 基线上必须失败（上传/N-1/SVG/取消入口为 `501`、`features` 全 `false`、无真实告警），红灯日志记真实 `exit != 0`。

### 4.4 轨道 C — `tester-reg-b`（`tests/qa-suite/regression-powsybl/`）：PowSyBl 基准、N-1 与图形回归

**覆盖的 UC 路径**：UC-04 MF/AF2/AF3（数值基线与工况调整）；UC-05 MF/AF2（N-1 结果与性能）；UC-06 MF/AF1/AF3（SVG 内容安全与确定性）；UC-03 MF（上传模型数值基线）。

| 组 | 必测项 | 断言要点 |
| --- | --- | --- |
| C-S2-1 IEEE 30 N-1 回归（`C-001..C-040`） | 40 条 `BRANCH` 故障全量扫描结果快照 | `contingencyCount=40`、`contingencies` 顺序与请求一致、四状态计数之和 = 40；逐场景 `status`/`iterationCount`/`violationCount`/`violationIds` 与归档快照在 `1e-4` 容差内一致；`violations` 集合与按 §8.4 重算的严重级别完全一致；`summary.maxLoadingPercent`/`minVoltagePu` 与逐场景数值一致（`1e-4`） |
| C-S2-2 `VariantManager` 复用性能对比 | 解析次数计数、端到端时延、与基态潮流增量对比 | 单任务模型解析次数 = 1（解析次数比 ≥ `40:1` 对照朴素重建 40 次）；40 故障 P95 ≤ `8 s`；单故障平均增量 ≤ `150 ms`；相对 `LOAD_FLOW` 基态 P95 增量 ≤ `6 s`；采样 ≥ 20 次并归档原始样本与计算脚本 |
| C-S2-3 SLD/NAD SVG 安全与确定性 | 生成物内容扫描、确定性哈希、两次相同输入对比 | 生成物不含 `<script`、`on*=`、`javascript:`、`foreignObject`（命中数 = 0）；同一模型 + 同一参数两次生成的 SVG SHA-256 完全一致（实现不得写入时间戳/随机 ID）；`sha256` 与共享存储文件一致；`<text>` 标签 ≥ 1 且无空标签 |
| C-S2-4 `IEEE_30 AC` 容差对齐（Sprint 1 挂账项 1） | 以 `tolerance=1e-6` 重建 AC/DC 快照并在 `4.4.3` 复跑 | **冻结口径**：求解器运行容差取契约默认 `tolerance=1e-6`，断言容差统一为 `1e-4`（绝对或相对，满足其一即通过）；重建后的 `manifest` 保留 v1 快照与重建记录并标注 `tolerance=1e-6`；复跑超差项 = 0；仍有超差则输出 `actual`/`expected`/差值/`traceId`/结果文件路径作为 `BUG` 证据 |
| C-S2-5 越限严重级别映射 | §8.4 三类型 × 三档（`CRITICAL`/`MAJOR`/`MINOR`）边界重算 | `excessRatio`/`deviationPu` 边界值（`20%`、`5%`、`0.05`、`0.02`）逐档一致；`severity` 与结果文件一致且未被前端/规则层重算 |
| C-S2-6 无头 AWT 与字体双平台 | Linux 容器与 Windows 宿主机 dev 进程各生成 SLD 与 NAD | 无字体缺失/headless 异常；`fc-list` 记录 ≥ 1 字体；同一输入两平台生成的 SVG 节点结构一致（节点计数与标签集合一致） |
| C-S2-7 上传模型数值基线 | 合法上传 XIIDM/CDF/MATPOWER 的潮流与 N-1 结果 | 与内置同源算例结果在 `1e-4` 容差内一致（转换前后语义等价）；哈希、`modelFormat`、`modelSourceType` 一致 |
| C-S2-8 存量未执行项 | Sprint 1 未执行 9 项（轨道 B）复跑 | 全量执行或 `NOT_EXECUTED` 显式落盘并附复测命令 |

### 4.5 `6N+1` 边界变量集、耦合隐藏边界与 Pairwise（Sprint 2 新增）

**方法**：`N` = 输入变量个数；单缺陷假设下每个变量取 6 个边界值（`min-1 / min / min+1 / max-1 / max / max+1`），其余 `N-1` 个变量取 nominal，另加 1 个全部变量取 nominal 的基线用例。越界统一期望 `400` + 冻结错误码（`details.field` 指出字段），合法值主断言为"受理并最终 `SUCCEEDED`"。

**集 S2-A（数值域，N = 6，用例数 = 6N+1 = 37）**

| 变量 | 契约区间 | 值1（min-1） | 值2（min） | 值3（min+1） | 值4（max-1） | 值5（max） | 值6（max+1） | nominal |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 上传文件 `sizeBytes` | `[1, 20971520]`（§9.2；0 字节为"文件为空"） | `0` → `400` `SIM-400-003` | `1` → `400` `SIM-400-003`（解析失败） | `2` → `400` `SIM-400-003` | `20971519` → 不返回 `SIM-400-004` | `20971520` → 不返回 `SIM-400-004` | `20971521` → `400` `SIM-400-004` | `1048576`（1 MB 合法 XIIDM，`201`） |
| `adjustments` 长度 | `0..200`（§6.3、OpenAPI `maxItems=200`） | 缺失 / `[]`（等价于 0，下界无负值）→ 接受 | `1` → 接受 | `2` → 接受 | `199` → 接受 | `200` → 接受 | `201` → `400` `SIM-400-001` | `1`（单个 `LOAD` 调整） |
| `adjustments[].targetPMw` | `[-10000, 10000]`（§6.3、OpenAPI） | `-10000.1` → `400` `SIM-400-001` | `-10000` → 不返回 `SIM-400-001` | `-9999.9` → 受理 | `9999.9` → 受理 | `10000` → 不返回 `SIM-400-001` | `10000.1` → `400` `SIM-400-001` | `原始值 + 10%` |
| `contingencies` 长度 | `[1, 200]`（§6.4） | `0`（空）→ `400` `SIM-400-005` | `1` → 接受 | `2` → 接受 | `199` → 接受 | `200` → 接受 | `201` → `400` `SIM-400-001` | `3`（`IEEE_30` 三条 `BRANCH`） |
| `contingencyId` 长度 | `[1, 64]`（§6.4） | `0`（空串）→ `400` `SIM-400-005` | `1` → 接受 | `2` → 接受 | `63` → 接受 | `64` → 接受 | `65` → `400` `SIM-400-005` | `C-001` |
| `SC_SIM_TASK_TIMEOUT_SECONDS` | `[1, 3600]`（本文件 AC-12-9 冻结） | `0` → 启动期校验失败 | `1` → 启动成功 | `2` → 启动成功 | `3599` → 启动成功 | `3600` → 启动成功 | `3601` → 启动期校验失败 | `60` |

**集 S2-A 说明**：
- `sizeBytes` 的值 5（`20971520`）主断言限定为"不返回 `SIM-400-004`"（内容可合法 `201` 或畸形 `400` + `SIM-400-003`）；值 2/值 3 的 1~2 字节文件必然解析失败，主断言为 `SIM-400-003`。
- `adjustments` 长度值 4/值 5（`199`/`200`）需要 ≥ 200 个可调整元件的模型（`IEEE_118` 的负荷 + 发电机数不足 200），由 `tester-int` 自制 ≥ 200 个 `LOAD` 的合成 XIIDM 上传后使用，夹具与生成脚本登记于 `tests/qa-suite/integration/`。
- `targetPMw` 值 2/值 5（`±10000`）主断言限定为"不因参数越界返回 `SIM-400-001`"；物理上可能不收敛，终态允许为 `FAILED` + `SIM-422-001`。
- `contingencies` 长度值 4/值 5（`199`/`200`）需要 ≥ 200 条支路的模型（`IEEE_118` 仅 186 条支路），同上由合成 XIIDM 提供。
- 超时阈值 6 个值通过测试侧部署 overlay 注入（不改仓库默认 `60`），以进程启动退出码或 `/actuator/health` 观测；合法值仅断言"启动成功且健康 `UP`"，不要求真的等到超时。

**集 S2-B（长度 / 枚举 / 时间域，N = 4，用例数 = 6N+1 = 25）**

| 变量 | 契约区间 | 值1 | 值2 | 值3 | 值4 | 值5 | 值6 | nominal |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 上传 `name` 长度 | `1..128`（OpenAPI minLength/maxLength） | `0`（空串）→ `400` `SIM-400-001` | `1` → 接受 | `2` → 接受 | `127` → 接受 | `128` → 接受 | `129` → `400` `SIM-400-001` | `11 chars` |
| `GET .../diagram` 的 `type` | 枚举 `SLD`/`NAD` | `""`（空）→ `400` `SIM-400-001` | `SLD` → `200` | `NAD` → `200` | `sld`（小写）→ `400` `SIM-400-001` | `SLD` 重复值按缺省校验 → `200` | 非法枚举（如 `XYZ`）→ `400` `SIM-400-001` | 缺省（等价 `SLD`）→ `200` |
| `createdFrom`/`createdTo` 时间过滤 | ISO-8601 UTC | 格式非法（`2026-13-40`）→ `400` `SIM-400-001` | `createdFrom=createdTo`（等值）→ `200` | 相差 `1 ms` → `200` | 相差 `1 天` → `200` | 跨越任务全部时间范围 → `200` | `createdFrom > createdTo` → `400` `SIM-400-001` | 不传（不过滤）→ `200` |
| `parameters.adjustments[].elementType` | 枚举 `LOAD`/`GENERATOR` | `""`（空）→ `400` `SIM-400-001` | `LOAD` → 接受 | `GENERATOR` → 接受 | 大小写变体 `load` → `400` `SIM-400-001` | 非法值 `BUS` → `400` `SIM-400-001` | 缺失字段 → `400` `SIM-400-001` | `LOAD` |

**耦合隐藏边界（等价类 + 边界，必测）**

| 变量 / 组合 | 取值与期望 |
| --- | --- |
| 上传后缀 × 大小优先级 | `25MB + .cgmes` → `400` + `SIM-400-002`（格式先于大小）；`25MB + .xiidm` → `400` + `SIM-400-004`；`0 字节 + .cgmes` → `400` + `SIM-400-002` |
| 后缀大小写与多点文件名 | `.XIIDM`（大写）与 `model.v2.xiidm` 按小写扩展名归一化 → 接受；`model.xiidm.exe` → `400` + `SIM-400-002` |
| 扩展名/内容不一致 | `.cdf` 但内容为 XIIDM，或 `.xiidm` 但内容为 MATPOWER → 按声明格式解析失败 → `400` + `SIM-400-003` |
| `loadScale` × `adjustments` 顺序 | `loadScale=1.5` + 同一 `LOAD` 的 `targetPMw=X` → 最终该元件 = `X`（先缩放后覆盖，AC-08-3） |
| `adjustments` 中 `elementId` 重复 | 两条同 `elementId` → `400` + `SIM-400-001`（即使 `elementType` 不同） |
| `adjustments` 类型错配 | `elementType=GENERATOR` 指向 `LOAD` 元件（或反之）→ `400` + `SIM-400-001` |
| `adjustments` × `mode=DC` | DC 下 `adjustments` 生效，`totalLoadMw` 变化量一致；`voltageKv/voltagePu/angleDeg` 可为 `null` |
| `adjustments` × `N1` | N-1 任务的 `adjustments` 对基态与全部故障场景生效（AC-08-7） |
| `contingencies` 重复 `contingencyId` | 同 ID 两条不同元件 → `400` + `SIM-400-005` |
| `contingencies` 元件类型错配 | `elementType=TRANSFORMER` 指向线路，或 `BRANCH` 指向变压器 → `400` + `SIM-400-005` |
| `contingencies` 与 `taskType` 耦合 | `LOAD_FLOW` 带 `contingencies` → `400` + `SIM-400-001`；`N1` 空 `contingencies` → `400` + `SIM-400-005`（不再 `501`） |
| `N1` × `generateDiagram=true` | 任务 `SUCCEEDED` 且生成 `diagram`（`result.diagram≠null`、`GET .../diagram` `200`） |
| `N1` × `maxIterations=1` | 基态不收敛 → `FAILED` + `SIM-422-001`，不生成 `result.json` |
| 故障集故障元件为被 `adjustments` 调整过的元件 | 任务 `SUCCEEDED`，场景结果反映调整后工况 |
| `generateDiagram=true` × `mode=DC` | `diagram` 生成成功（SLD/NAD 与模式无关） |
| `diagram` 请求 × 任务终态 | `FAILED`/`TIMEOUT`/`CANCELLED` 任务请求图形 → `409` + `SIM-409-001` |
| 取消 × 超时竞争 | `RUNNING` 任务先在 59.5 s 取消、60 s 边界触发超时 → 首个终态生效，另一事件按幂等忽略，状态不回退 |
| 取消 × 跨租户 | 他租户 `taskId` 取消 → `403` + `SIM-403-002`（不泄露存在性） |
| 告警 × 无越限 | `violations=[]` → 平台告警新增 = 0；`violations` 非空且模板未启用 → 仅记录摘要、任务 `SUCCEEDED` |
| 告警 × 重放 | 同一终态消息重复投递 → 告警条数不变（`taskId + violationId` 去重） |
| 上传 × 软删除 × 历史任务 | 上传模型被软删除后，历史任务结果与 `modelSha256` 仍可读；新任务引用该模型 → `404` + `SIM-404-001` |
| 上传 × 哈希不一致 | 共享存储篡改模型后提交任务 → `FAILED` + `SIM-400-003`（`INVALID_MODEL`） |
| 开关 `false` 覆盖 × 入口 | 部署覆盖 `SC_SIM_DIAGRAM_ENABLED=false` → `GET .../diagram` `501` + `SIM-501-001`；`features.diagram=false` |

**Pairwise 设计（2-way 覆盖，写入用例表）**

| 组合 | 因子与取值 | 用例数基线 |
| --- | --- | --- |
| 上传主链路 | `format`（`XIIDM`/`IEEE_CDF`/`MATPOWER`/非法） × `size`（`0`/`1MB`/`20MB`/`20MB+1`） × `角色`（`SIMULATION_ENGINEER`/`TENANT_ADMIN`/`CUSTOMER_USER`/无 JWT） × `租户`（本租户/他租户） | 覆盖全部 2-way 组合，最少 16 条 |
| N-1 主链路 | `taskType`（`LOAD_FLOW`/`N1_SECURITY_ANALYSIS`） × `contingencies`（无/空/合法 3 条/非法元件/重复 ID/201 条） × `mode`（`AC`/`DC`） × `generateDiagram`（`true`/`false`） | 覆盖全部 2-way 组合，最少 16 条 |
| 图形与告警 | `任务终态`（`SUCCEEDED`/`FAILED`/`TIMEOUT`/`CANCELLED`） × `generateDiagram`（`true`/`false`） × `diagramType`（`SLD`/`NAD`） × `violations`（空/非空） × `告警模板`（启用/未启用） | 覆盖全部 2-way 组合，最少 16 条 |
| 取消与超时 | `任务状态`（`PENDING`/`RUNNING`/`SUCCEEDED`/`FAILED`） × `角色`（`SIMULATION_ENGINEER`/`TENANT_ADMIN`/`SYS_ADMIN`/`CUSTOMER_USER`） × `租户`（本租户/他租户） × `重复取消`（否/是） | 覆盖全部 2-way 组合，最少 16 条 |

### 4.6 夹具与追溯要求（三轨统一）

1. 复用冻结夹具 `docs/02-requirements/contracts/fixtures/*.v1.json`（8 个，含 `simulation-result.n1.v1.json`、`event.simulation-violation.v1.json`）作为期望结构蓝本，**只读**；新增负向/边界夹具落各自测试目录，命名沿用 `sim-*` / `simulation-*` / `error.sim-*.v1.json` 风格并附 `.v1` 后缀。
2. Sprint 2 新增夹具至少覆盖：合法 `.xiidm`/`.cdf`/`.m` 各 1（含 ≥ 200 元件合成 XIIDM）、XXE 载荷 3 类、超大文件（`20971521` 字节）、孤岛故障集、恶意 SVG 载荷 4 类、`adjustments` 正负样例。
3. 每条 `TC-xxx` 在追溯矩阵填写：`PBI`、`UC` 路径（`UC-xx MF/AFn`）、契约锚点（如 `§6.3 LoadFlowParameters.adjustments`、`§7.3 POST /api/simulation/models`、`§8.3 securityAnalysis`、`§8.4`、`§9.2`）、断言枚举/错误码。
4. 三轨用例编号前缀建议：`TC-SIMINT-xxx`（集成）、`TC-REGA-xxx`（`4.4.1`/`4.4.2` 回归）、`TC-EC1-xxx`（冒烟）、`TC-REGB-xxx`（PowSyBl 基线）；同一编号全局唯一。
5. 红灯脚本必须覆盖三轨各自主组，并在 Stage 2 交付说明中记录（命令、`exit` 码、日志路径）。
6. 交接物清单（Stage 2 完成后交 `dev`/`scrum-master`）：7 列用例表、UC×TC 矩阵（Sprint 2 范围内 `Gap=0`）、红灯脚本、夹具、运行说明（含端口 `28100`/`28280`、镜像 Tag `4.4.3`、11 项开关取值、第二租户初始化说明）。

---

## 5. Sprint 2 量化验收度量（NFR 映射：对象 / 条件 / 阈值 / 统计方法）

| NFR | 对象 | 条件 | 阈值 | 统计方法 |
| --- | --- | --- | --- | --- |
| NFR-01 | 登录 + 菜单加载端到端 | 单机 Docker，`4.4.3` 镜像 | P95 ≤ `500 ms` | ≥ 20 次请求，按耗时升序取第 95 百分位 |
| NFR-01 | `IEEE_14`/`IEEE_30` 单次 AC 潮流端到端（`202` 至终态可查） | 单机 Docker，默认参数，`SC_SIM_MAX_CONCURRENT=2` | P95 ≤ `2 s` | ≥ 20 次采样取 P95 |
| NFR-01 | `IEEE_30` 常规 N-1 全扫描（40 个 `BRANCH` 故障，`C-001..C-040`） | 单机 Docker，默认参数，单副本 | P95 ≤ `8 s`；单故障平均增量 ≤ `150 ms` | ≥ 20 次采样取 P95，原始样本与脚本归档 |
| NFR-01 | SVG 单线图生成（`generateDiagram=true` 任务内生成阶段）与 `GET .../diagram` 返回 | `IEEE_118` SLD 与 `IEEE_30` NAD，单机 Docker | 生成 P95 ≤ `1.5 s`；返回 P95 ≤ `1.5 s` | 各 ≥ 20 次采样取 P95 |
| NFR-01 | 合法自定义模型上传受理（≤ `5 MB` XIIDM，含校验/解析/SHA-256/落存储） | 单机 Docker，`SIMULATION_ENGINEER` | P95 ≤ `3 s` | ≥ 20 次采样取 P95 |
| NFR-01 | N-1 对象复用解析次数 | 40 故障任务 | 模型解析次数 = `1`（对照朴素重建 `40`，比 ≥ `40:1`） | 单测调用计数断言 + 运行期读取计数/指标 |
| NFR-02 | `simulation-service` 容器资源上限 | 单机 Docker Compose（单副本） | `≤ 2 vCPU / 1.5 GB RAM`；并发 ≤ 2 求解不发生 OOM；取消/超时后槽位可释放 | Compose 资源配置核对 + 并发与取消期间 RSS 采样 |
| NFR-02 | 排队上限 | `SC_SIM_RATE_LIMIT_ENABLED=false`、`SC_SIM_QUEUE_CAPACITY=10` | 队列满拒绝与 `429` **不适用**（Sprint 3） | 不在 Sprint 2 统计范围 |
| NFR-03 | 双副本 HA / MTTR / 降级 | 单副本运行 | **不适用**（Sprint 3 PBI-15） | 不在 Sprint 2 统计范围 |
| NFR-04 | 零 XXE | 上传入口注入外部实体/参数实体/XInclude 载荷 | 外连请求 = 0、本地文件读取 = 0、响应/日志无敏感内容；拦截率 `100%`（`400` + `SIM-400-003`） | 诱饵 HTTP 端点与诱饵文件观测 + 审计日志条数核对 |
| NFR-04 | 零 XSS（SVG） | 4 类恶意 SVG 载荷经前端渲染 | DOM 中 `<script>` = 0、事件属性 = 0、`javascript:` 链接 = 0、哨兵未置位 | 浏览器自动化断言 + 控制台无执行报错 |
| NFR-04 | 未授权/普通用户拦截率 | `CUSTOMER_USER` 与无 JWT 遍历 12 个用户侧路径（含新增上传/取消/图形） | 拦截率 `100%`（`401`/`403` + 冻结错误码），非 `401`/`403` 次数 = 0 | 12 路径 × 2 身份 + 跨租户用例全量请求统计 |
| NFR-04 | 关键操作审计覆盖率 | 登录、角色变更、模型上传（成功/拒绝）、任务提交、任务取消、告警生成 | 审计记录覆盖率 `100%`（缺失条数 = 0） | 按操作逐条比对审计日志与请求日志 |
| NFR-05 | 新增核心业务代码覆盖率 | `core`/`simulation-service` 模块顶层 `test/` 1:1 单测 | 行/语句覆盖率 ≥ `75%`；**强制归档** `jacoco.csv`（`reports/sprint2/build-logs/jacoco-core.csv`、`jacoco-simulation.csv`） | JaCoCo 报告 + 归档 CSV 实算，命令与输出留痕 |
| NFR-05 | 启动上下文单测 | 模块顶层 `test/` 含 Spring 启动上下文用例 | 上下文加载通过（失败即门禁不通过，禁止逃逸到运行期） | 单测执行记录 + 用例清单 |
| NFR-05 | 静态代码扫描 | 新增核心业务代码 | Blocker/Critical = `0`；循环内模型解析或 `new Network` 命中数 = `0` | 静态扫描报告（命令与输出归档） |
| NFR-06 | `4.4.1` + `4.4.2` 累积回归通过率 | `4.4.3` 版本，单机 Docker | `100%`（失败 0） | `tests/qa-suite/regression-sconnect/` 全量执行结果 |
| NFR-06 | PowSyBl 基准回归通过率 | `IEEE_14/30/118` AC/DC + `IEEE_30` N-1 `C-001..C-040` 与 `manifest` 对比 | `100%`（`1e-4` 容差内全部一致，运行容差 `1e-6`） | `tests/qa-suite/regression-powsybl/` 数值断言统计 |
| NFR-06 | EC1 冒烟可重复性 | 干净环境 `docker compose up` 后完整模式 | 连续 3 次 `exit 0`，单次 ≤ `180 s` | 冒烟脚本计时与退出码记录 |
| 非门禁 | `429` 限流、双副本 HA/MTTR、聚合监控面板 | `SC_SIM_RATE_LIMIT_ENABLED=false`、单副本 | 不适用（Sprint 3 门禁） | 不在 Sprint 2 统计范围 |

---

## 6. 冻结自检清单（本文件一致性）

| # | 检查项 | 结论 |
| --- | --- | --- |
| 1 | 本文件为唯一新增文件，未修改 `Product Backlog 与 Use Case 模型.md`、`团队共享术语与接口契约基线.md`、`contracts/**`、`sprint1-backlog.md` | 通过（新建文件，无其他写入） |
| 2 | PBI-07 ~ PBI-12 均含 Epic、优先级、关联 UC、目标 Sprint 与可验证 AC | 通过（§2.1、§2.2） |
| 3 | Sprint 2 覆盖的 UC 路径均标注 MF/AF 与归属边界；Sprint 3 项（UC-05 AF3、UC-08 AF1、UC-09、UC-10）未被误纳入门禁 | 通过（§2.3） |
| 4 | 能力开关 11 项与 `simulation-flags.defaults.env` 及 Sprint1_基线与封板报告 §4.1 目标值逐项一致（7 项翻转 + 4 项保持） | 通过（§3.1） |
| 5 | `EngineInfo.features` 5 个冻结布尔字段全部为 `true` 且未新增字段 | 通过（§3.2） |
| 6 | Sprint 1 旧 `501` Stub 期望已全部按 Sprint 2 真实功能口径替换，`501` 仅保留为开关 `false` 兜底分支 | 通过（§3.4、AC-07-8/09-2/12-7） |
| 7 | 端口统一 `28100`（前端）、`28280`（容器 core）、`28180`（dev core）、`28193`（dev 仿真服务） | 通过（§0） |
| 8 | 角色枚举仅出现 `SIMULATION_ENGINEER`、`TENANT_ADMIN`、`SYS_ADMIN`、`CUSTOMER_USER`、`RuleEngine`，无同义变体 | 通过（全文核对） |
| 9 | 错误码全部取冻结 `SIM-xxx-xxx` 值（19 个族内），无自造码；`SIM-429-001` 明确为 Sprint 2 不可达且不作门禁 | 通过（§0、§2.5） |
| 10 | 目标版本 `4.4.3`、镜像 `sconnect/{app,simulation,webconsole}:4.4.3` 全文一致，禁用 `latest` | 通过（§0、§4.3 EC1 E-1） |
| 11 | NFR 全部量化（对象、条件、阈值、统计方法），含 N-1 ≤ `8 s`、SVG ≤ `1.5 s`、覆盖率 ≥ `75%` + 强制 `jacoco.csv` + 启动上下文单测 | 通过（§5） |
| 12 | 三轨交接含目录边界、UC 路径、`6N+1` 变量集（集 S2-A 37 条 + 集 S2-B 25 条）、耦合隐藏边界、Pairwise、第二租户自动跨租户 `403 SIM-403-002` 验证、EC1 冒烟扩展（≤ `180 s`）、`IEEE_30 AC` 容差对齐口径 | 通过（§4.1 ~ §4.6） |
| 13 | 文件内无未完成标记（关键词全文检索命中 0）；无人工确认环节 | 通过（全文检索与结构核对） |
| 14 | 禁止项在 §0 与各 AC 中逐条可验证（不改 `connectivity/`、不直连 PG/Cassandra、禁 Groovy、`VariantManager` 复用、`DOMPurify` 零 XSS、无 `src/test/`） | 通过（§0、AC-07/09/10） |

**变更影响声明**：本文件为 `v1.0` 首版冻结，影响 `PBI-07` ~ `PBI-12`、`UC-02 AF2`、`UC-03 MF/AF1/AF2`、`UC-04 AF3`、`UC-05 MF/AF1/AF2`、`UC-06 MF/AF1/AF2/AF3`、`UC-07 MF/AF1/AF3` 的 Sprint 2 测试用例（`TC-*`）与追溯矩阵，并关闭 Sprint 1 挂账项 1（`IEEE_30 AC` 容差口径）、2（`sconnect-edge-1`）、3（未执行 40 项）的验收口径定义；不改变 `UC-05 AF3`、`UC-08 AF1`、`UC-09`、`UC-10` 的 Sprint 3 归属。后续若需变更本文件（例如调整 `6N+1` 变量集、错误码归属边界或判定优先级），须先回退 `ba` 更新本文件并标注影响 `PBI/UC/TC`，再通知 `scrum-master` 与三轨 `tester-*`。

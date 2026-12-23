# Sprint 0 需求预审与可测试性验证记录

> 文档位置：reports / Sprint 0 / QA 预审留痕（需求基线见 `docs/02-requirements/`）  
> 预审对象：[Product Backlog 与 Use Case 模型](../../docs/02-requirements/Product%20Backlog%20与%20Use%20Case%20模型.md)（SConnect `4.4.1-SNAPSHOT` → `4.4.4`）  
> 修正依据：[团队共享术语与接口契约基线](../../docs/02-requirements/团队共享术语与接口契约基线.md)、[融合架构图](../../docs/01-architecture/融合架构图.md)、[开源选型与技术可行性报告](../../docs/01-architecture/开源选型与技术可行性报告.md)  
> 预审角色：QA（质量保证）  
> 预审方式：需求文档静态走查 + 当前代码/架构约束比对 + 可测试性分析（Sprint 0 未执行功能测试）  
> 预审结论：**正式通过（Pass）——27 项 Requirement Bug、RB-17/R-01/R-02、OpenAPI/AsyncAPI 契约与 CI 校验及 4.4.1 单机 Docker 冒烟均已闭环，可直接进入 Sprint 1 开发与测试并行阶段**

---

## 1. 预审目的与范围

### 1.1 目的
1. 以 QA 视角检查 Product Backlog 的**完备性、逻辑正确性、一致性与可测试性**，在编码前暴露需求歧义与冲突。
2. 对每一项需求缺陷（Requirement Bug）给出可判定、可追溯的修正结论，完成 Requirement Bug Fixing 留痕。
3. 将修正结论与《团队共享术语与接口契约基线》对齐，使 Dev 实现与 QA 用例编写基于同一 Baseline 并行推进。

### 1.2 预审范围
- 产品范围与 Out-of-Scope 边界：`Product Backlog` §1。
- 角色模型与权限边界：`Product Backlog` §2。
- UC-01 ~ UC-10 主流程（MF）与备选/异常流程（AF）：`Product Backlog` §4。
- PBI-01 ~ PBI-18、Sprint 1–3 路线图与 Stub/Mock 边界：`Product Backlog` §5–§6。
- NFR-01 ~ NFR-06 指标与验证方式：`Product Backlog` §7。
- 需求追溯与变更控制：`Product Backlog` §8。

### 1.3 不在本次预审范围
- 具体代码实现与性能实测（属 Sprint 1–3 测试执行阶段）。
- 第三方开源组件的许可法律意见（已由开源选型报告登记，QA 仅检查可测性与合规验证点）。
- 新增超出 Product Backlog §1.2 范围的产品功能。

### 1.4 严重级别定义

| 级别 | 名称 | 判定标准 | 处置要求 |
| --- | --- | --- | --- |
| `S1` | 阻断（Blocker） | 需求缺失/冲突导致开发无法开工，或验收结果无法判定 | Sprint 准入前必须修正；未关闭不得进入 Sprint |
| `S2` | 重要（Major） | 存在多种合理解释，易造成 Dev/QA 口径分歧、返工或漏测 | Sprint 准入前必须修正并写入冻结基线 |
| `S3` | 次要（Minor） | 术语、文案或边界说明不完整，不影响主线功能实现 | 对应 Sprint 开始前补齐；可带入 Sprint Backlog 跟踪 |

---

## 2. 预审检查表与结论

| 检查维度 | 检查要点 | 预审发现 | 结论 |
| --- | --- | --- | --- |
| 范围完备性 | In-Scope/Out-of-Scope 是否清晰；排除项是否可被识别并拒绝 | 排除格式（CGMES/UCTE/PSSE/PowerFactory/AMPL）明确；但上传白名单后缀、MATPOWER 扩展名与安全校验细节未量化 | **修正后通过**（RB-10） |
| 角色与权限一致性 | 角色标识、菜单、REST 鉴权、租户隔离是否前后一致 | `SIMULATION_ENGINEER` 在现有 `Authority.java` 中不存在，需新增；管理员权限边界与跨租户约束未落到接口矩阵 | **修正后通过**（RB-01、RB-15） |
| 模块与部署一致性 | Backlog、架构图、开源报告对服务名/运行时版本是否一致 | 架构图别名 `powsybl-adapter` 与正式模块 `simulation-service` 并存；PowSyBl 本机 JDK 21 基线与服务 JDK 25 需明确隔离边界 | **修正后通过**（RB-02） |
| 逻辑正确性 | UC 前置条件、MF/AF、PBI、NFR 之间是否自相矛盾 | UC-06 前置条件与 AF2 冲突；UC-05 AF3 限流时点早于 PBI-14；UC-08 撤权生效时点与 JWT 生命周期存在歧义 | **修正后通过**（RB-20、RB-21、RB-15） |
| 状态与数据完备性 | 任务状态、DTO、模型/结果文件、错误结构是否可闭合 | Backlog 仅零散出现部分状态与错误码，缺少状态机、Kafka 报文、结果文件结构、越限级别映射 | **修正后通过**（RB-03、04、05、08、09） |
| 参数与边界可测性 | 每个输入是否有类型、默认值、范围、非法值处理 | UC-04/PBI-08 的求解参数、平衡节点策略、局部调整语义不完整；队列/限流阈值未参数化 | **修正后通过**（RB-06、07、13） |
| 异步与幂等可测性 | 提交、消费、重试、取消、超时、重复消息是否定义 | 仅有 Topic 名与“按 taskId 幂等”原则，缺少报文、提交/取消竞态与 WS 断线对账规则 | **修正后通过**（RB-04、11、19） |
| 安全合规可测性 | XXE/XSS/越权/审计/脚本禁用是否有可执行验证点 | XXE 与 SVG 消毒有原则；审计字段、Groovy 禁用边界、上传格式与大小需固化 | **修正后通过**（RB-10、15、25） |
| NFR 可验证性 | 指标是否有测量对象、条件、样本量、统计方法 | NFR-01/02/03/05 均缺少测量口径或阈值参数，无法写出无争议的性能/覆盖率用例 | **修正后通过**（RB-12、13、14、16） |
| Stub/Mock 边界 | 未就绪依赖是否有开关、替代行为、退出条件 | 仅有文字描述，未定义开关名、返回码、Mock 事件结构与 Sprint 3 清零校验 | **修正后通过**（RB-18） |
| 追溯可执行性 | PBI/UC/契约/TC 是否可逐层映射 | 五层追溯原则清晰，但缺 PBI→契约锚点→关键错误码/枚举的映射表 | **修正后通过**（术语契约基线 §11） |
| 版本与门禁术语 | EC1/EC2、系统 A/模块 B 是否定义 | 术语出现但未给出判定口径 | **修正后通过**（RB-23） |

---

## 3. 问题统计与总体结论

### 3.1 统计

| 维度 | 分类 | 数量 |
| --- | --- | --- |
| 严重级别 | `S1` 阻断 | 4 |
| 严重级别 | `S2` 重要 | 17 |
| 严重级别 | `S3` 次要 | 6 |
| **合计** | **Requirement Bug** | **27** |
| 状态 | 已关闭（修正结论已冻结） | 27 |
| 状态 | 未关闭 | 0 |

### 3.2 总体结论
- Product Backlog 的**业务目标、角色诉求、UC 主备选流、PBI 优先级与 Sprint 划分整体成立**，范围边界清晰，具备作为 Sprint 0 需求输入的基础。
- 预审发现的问题集中在“**接口/状态/参数/错误码未冻结**”和“**NFR 测量口径不可直接执行**”，而非产品方向错误。通过《团队共享术语与接口契约基线》冻结术语、DTO、REST/Kafka 契约、错误码与 Stub/Mock 开关，并在本记录补充 NFR 测量规则后，全部 27 项已关闭。
- **准入判定：有条件通过。** 条件为：Sprint 1 启动首日完成 RB-17（内置 IEEE 资源与基准值固化）与 RB-02（PowSyBl 正式版锁定、KLU/Kafka 环境自检）两项执行类前置确认；其余契约项已冻结，可直接用于 TDD 用例生成与并行开发。

---

## 4. Requirement Bug 清单与修正留痕

> 说明：“落点”指修正后写入的权威位置；`契约 §x` 表示《团队共享术语与接口契约基线》对应章节，`本记录 §5/§6` 表示下文补充的裁决或验收口径。

| ID | 关联项 | QA 发现的原需求问题 | 类型 / 级别 | 修正结论与落点 |
| --- | --- | --- | --- | --- |
| **RB-01** | PBI-01、UC-01、UC-08、§2 角色表 | 需求要求新增 `SIMULATION_ENGINEER`，但未说明与现有 `Authority` 枚举、RBAC、数据库迁移的关系；现有代码仅有 `SYS_ADMIN`、`TENANT_ADMIN`、`CUSTOMER_USER` 等值，存在复用普通用户或硬编码字符串风险 | 冲突 / 完备性 / **S1** | 冻结新增独立枚举值 `SIMULATION_ENGINEER`，通过 `core/migrator` 幂等迁移 + RBAC 绑定；禁止复用 `CUSTOMER_USER`。管理员默认不具提交/上传权限，仅只读运维与取消干预。落点：契约 §2、§7.2；验收见本记录 T-REQ-01 |
| **RB-02** | PBI-03、架构图、开源报告 | 架构图使用 `powsybl-adapter` / sidecar 别名，Backlog 使用 `simulation-service`；同时 PowSyBl 本机仓库为 JDK 21 构建，而目标服务为 JDK 25 / Spring Boot 3.5.15，存在“模块名/运行时基线”两种表述 | 冲突 / **S1** | 正式服务/Compose 名统一为 `simulation-service`，代码直接落 `deliverable/productservices/src/pom.xml`（Maven `artifactId=simulation`，镜像 `sconnect/simulation:<version>`），别名仅作逻辑说明；PowSyBl 作为独立库内嵌于独立 Java 25 进程，不并入 `core` reactor，Kafka/REST 契约隔离。落点：契约 §1.3、§3、AGENTS.md §1；已于 2026-12-23 完成 PowSyBl 7.5.0 正式版锁定与双平台 KLU 门禁（本记录 §7） |
| **RB-03** | UC-02、PBI-03、PBI-12、PB-06 | Backlog 零散出现 `PENDING`、`TIMEOUT`、`CANCELLED` 等状态，但未给出完整状态枚举、终态定义、合法迁移与重复/乱序消息处理，Dev 与 QA 可能各自扩展状态 | 完备性 / **S1** | 冻结 `PENDING/RUNNING/SUCCEEDED/FAILED/TIMEOUT/CANCELLED` 六态及状态机：终态不可变；仅 `core` 写主库与推送；`PENDING` 可转 `RUNNING/CANCELLED/TIMEOUT/FAILED`，`RUNNING` 可转 `SUCCEEDED/FAILED/TIMEOUT/CANCELLED`；非法迁移忽略并记告警。落点：契约 §5.1 |
| **RB-04** | UC-02、PBI-03、PBI-12 | 仅约定 Topic 名 `sim.task.req` / `sim.task.res` 与“按 taskId 幂等”，缺少 Key、消息字段、`schemaVersion`、消息大小、重试预算、offset 提交时机、结果文件引用与 `RUNNING` 中间事件约定，无法编写 Kafka 契约测试 | 完备性 / **S1** | 冻结 Key=`taskId`、UTF-8 JSON、`schemaVersion="1.0"`、单消息 <1 MB；定义 `SimTaskRequestMessage` / `SimTaskResponseMessage` 全字段、消费组、重试 3 次、at-least-once、终态发布后提交 offset、重复请求直接重发终态不重复求解、大对象仅走共享存储。落点：契约 §6.7–§6.9 |
| **RB-05** | UC-02 AF1、UC-03/04/05/09、NFR-04 | 错误仅以 `400`、`403`、`429`、`MAX_ITERATION_REACHED` 等零散描述出现，未定义统一错误响应结构、仿真错误码与平台 `SconnectErrorCode` 的映射，也未规定用户可见 message 与内部 details 边界 | 完备性 / **S2** | 冻结 `SIM-xxx` 字符串错误码表（19 项）及 HTTP 状态、平台数字错误码、`retryable`、触发条件；REST 沿用 `status/message/errorCode/timestamp` 并新增 `simulationErrorCode/traceId/details`；内部与 Kafka 使用归一化错误载荷；未识别异常统一 `SIM-500-001`。落点：契约 §9 |
| **RB-06** | UC-04、PBI-05、PBI-08 | “基准电压、负荷倍率与最大迭代次数”“平衡节点策略”等表述缺少字段名、默认值、有效范围与非法边界；且“基准电压”易被误解为可修改模型标称电压；收敛判据（容差）与 `slackBusId` 不存在时如何处理未定义 | 模糊 / **S2** | 冻结 `LoadFlowParameters`：`mode`（AC/DC）、`tolerance=1e-6 [1e-9,1e-2]`、`maxIterations=30 [1,1000]`、`loadScale=1.0 [0.1,5.0]`、`slackBusId`（空则由求解器默认策略选、非空必须存在）、`voltageLimits` 默认 `0.95/1.05` 且 `min<max`、`branchLoadingLimitPercent=100 [50,200]`；非法统一 `SIM-400-001`。**术语澄清：** 模型标称电压由导入模型决定、v1 不可编辑；Backlog 中“基准电压”落实为可编辑的电压越限阈值 `voltageLimits.minPu/maxPu`，UI 标签统一为“电压越限阈值（p.u.）”。落点：契约 §6.3、§9.2；本记录 §5.1 |
| **RB-07** | UC-04 AF3、PBI-08 | “动态调整指定负荷/发电机出力后重算”未定义元件类型、目标值还是增量、顺序与冲突规则，无法编写结果断言 | 模糊 / **S2** | 新增可选 `adjustments[]`（最多 200 项）：`elementType`=`LOAD`/`GENERATOR`、`elementId`、`targetPMw`、可选 `targetQMvar`；同一请求 `elementId` 不得重复；应用顺序固定为“原始模型 → loadScale → adjustments 绝对值覆盖”；元件不存在或类型不符返回 `SIM-400-001`；Sprint 2 启用。落点：契约 §5.2、§6.3 |
| **RB-08** | UC-05、PBI-09、PBI-11 | PBI-09 写“电压/电流越限诊断”，UC-05 写“电压越限及支路过载”，术语混用；故障集上限、重复故障、单场景不收敛/孤岛、基态不收敛时任务状态与是否继续扫描均未定义 | 冲突 / 模糊 / **S2** | 统一越限类型为 `BUS_UNDER_VOLTAGE`、`BUS_OVER_VOLTAGE`、`BRANCH_OVERLOAD`（基于 `loadingPercent`，本期不单独输出电流字段，电流约束折算为支路负载率阈值）；故障集 `1..200`、`contingencyId` 唯一；单场景 `NON_CONVERGED`/`ISLANDED` 继续扫描且任务可 `SUCCEEDED`；基态不收敛任务 `FAILED` + `SIM-422-001`；未知元件/空集 `SIM-400-005`。落点：契约 §4、§5.2、§6.4、§8.3、§9.2 |
| **RB-09** | PBI-11、UC-07、AlarmSeverity | 要求越限生成“对应租户与严重级别”的平台告警，但未定义严重级别如何计算、与现有 `AlarmSeverity` 如何映射，QA 无法断言告警级别 | 模糊 / **S2** | 冻结 `ViolationSeverity`=`CRITICAL/MAJOR/MINOR/WARNING/INDETERMINATE`；按过载超额比例（≥20% / ≥5% / >0）与电压偏差（≥0.05 / ≥0.02 / >0 p.u.）计算，结果写入 `Violation.severity`；告警与 Mock 事件直接沿用该值映射到 `AlarmSeverity` 同名枚举，禁止前端或规则脚本重算。落点：契约 §8.4、§10.3 |
| **RB-10** | UC-03、PBI-07、NFR-04 | “上传 XIIDM / IEEE-CDF / MATPOWER（含大小、后缀及防 XXE 校验）”未冻结扩展名白名单、准确字节阈值、编码识别、MATPOWER 是 `.m` 还是 `.mat`、畸形/XXE 的返回码与审计要求 | 模糊 / **S2** | 冻结白名单后缀 `.xiidm`、`.cdf`、`.m`；单文件上限 `20 * 1024 * 1024` 字节；空文件/解析失败/XXE/哈希不符 `SIM-400-003`，超大 `SIM-400-004`，非白名单（含 CGMES/UCTE/PSSE/PowerFactory/AMPL）`SIM-400-002`，均 HTTP `400` 并记审计；上传后校验 SHA-256，服务端读取模型再次校验哈希；Sprint 1 关闭该能力返回 `SIM-501-001`。落点：契约 §7.3、§9.2、§10.1 |
| **RB-11** | UC-02 AF2、UC-07 AF1、PBI-12、NFR-02 | 超时仅有“超过阈值”，未定义 60s 从何时起算、排队是否计入；取消 `PENDING` 与 `RUNNING` 的竞态（消息已投递但未消费）及终态重复取消无明确语义 | 模糊 / 逻辑 / **S2** | 冻结默认 60s 超时从 `createdAt` 起算（含排队与执行），`core` 定时扫描 + 服务执行超时双端兜底置 `TIMEOUT`；取消 `PENDING` 立即置 `CANCELLED` 并调用内部取消登记墓碑；`RUNNING` 保持 `RUNNING` 直至服务停止并上报 `CANCELLED`；内部取消未知任务登记短期墓碑，后续收到请求直接回报 `CANCELLED`；终态取消返回 `409` + `SIM-409-001`。落点：契约 §5.1、§7.3、§7.4、§9.2、§10.1 |
| **RB-12** | NFR-01 全项 | 性能指标未定义测量起止点、并发条件、冷/热启动、样本量与统计方法；“端到端”“生成与返回”可被不同测试脚本解释 | 可测试性 / **S2** | 冻结测量口径（详见本记录 §5.1）：登录/菜单为请求发起至菜单接口完整响应；潮流为任务 `POST` 受理至通过 API/WS 观测终态（空队列、预热 JVM）；N-1 为同一口径下 ≤40 故障；SVG 以同一任务的 `diagram_generate_ms` 阶段耗时与 `GET .../diagram` 完整响应耗时之和统计 P95 ≤1.5s；每项样本量、预热与 P95 算法均固定 | 
| **RB-13** | NFR-02、UC-09 AF1、PBI-14 | “≥10 并发任务稳定排队”“队列满返回 429”“单副本 ≤2 vCPU/1.5 GB”缺少默认并发数、排队容量、超时参数名，无法确定第几个请求应被拒绝 | 可测试性 / **S2** | 冻结默认参数：`SC_SIM_MAX_CONCURRENT=2`、`SC_SIM_QUEUE_CAPACITY=10`、`SC_SIM_TASK_TIMEOUT_SECONDS=60`；总受理上限 = 运行中 2 + 排队 10 = 12，第 13 个并发提交返回 `429` + `SIM-429-001`；10 个并发任务须稳定排队并全部终态；Sprint 3 启用限流开关，Sprint 1–2 不作 429 验收。落点：本记录 §5.1；契约 §9.2、§10.1 |
| **RB-14** | NFR-03、UC-10、PBI-15 | “MTTR ≤30s”未定义计时起止；“进行中任务经消费者组重平衡接管”未定义被强杀副本上的在途任务最终状态、失败率口径与重复执行处理，可能产生“任务丢失但服务恢复”的假通过 | 模糊 / 可测试性 / **S2** | MTTR 定义为：从执行 `docker kill` 目标副本起，至存活副本持续健康且可接管新任务、被杀容器自动重启且 `/actuator/health=UP` 为止；新提交任务成功率 100%；被中断的在途任务须由存活副本重投并最终 `SUCCEEDED`（at-least-once + taskId 幂等，不重复告警、不重复写结果）；3 次故障注入均 ≤30s。落点：本记录 §5.2；契约 §6.7、§6.9 |
| **RB-15** | UC-08 AF1、NFR-04、§2 角色表 | “角色变更立即在下一次鉴权或令牌刷新生效”存在歧义：未过期 JWT 是否应立即失效未定义；关键操作审计日志未规定最小字段，无法验证 100% 留痕 | 逻辑 / 可测试性 / **S2** | 明确验收路径为“新登录或刷新令牌后立即生效”：撤权后刷新获得的令牌调用 `/api/simulation/**` 返回 `403`、菜单隐藏；旧未过期令牌不作为强制缺陷（符合 UC 原文“或令牌刷新”）；审计事件种子刷新/重登最小字段：`eventId/tenantId/userId/action/resourceType/resourceId/result/timestamp/traceId`，覆盖登录、角色变更、模型上传、任务提交/取消。落点：本记录 §5.3、T-REQ-12；契约 §2、§7.2 |
| **RB-16** | NFR-05、PBI-01/03 等 | “新增核心业务代码单元测试覆盖率 ≥75%”未说明统计范围、工具、排除项及“1:1 映射”如何检查，模块间可能选择性统计 | 可测试性 / **S2** | 固定口径：Sprint 1–3 在 `core` 与 `simulation-service` 新增/修改的业务代码，按 JaCoCo 行覆盖率统计 ≥75%；排除 DTO/Entity/配置类/代码生成物/启动类；每个新增业务类对应至少 1 个测试类（1:1 清单在 PR 中核对）；Web 控制台新增逻辑以组件/交互用例覆盖并纳入追溯矩阵，不并入该 75% 分母。落点：本记录 §5.4 |
| **RB-17** | PBI-04、UC-03 MF、NFR-06 | 内置 IEEE 14/30/118 未指定权威源文件、版本/许可登记、预期拓扑统计、模型 SHA-256 与基准潮流结果/容差；缺少它们无法判定“准确节点/支路统计”和“与基准值误差在容差内” | 完备性 / **S2** | Sprint 1 首日冻结权威源文件及 SHA-256，随交付包与测试夹具登记；拓扑统计基线为 IEEE 14（14 节点/20 支路/5 发电机）、IEEE 30（30/41/6）、IEEE 118（118/186/54），若 PowSyBl 解析口径差异须走变更评审；AC/DC 基准结果以固定源文件 + 固定求解器版本生成快照，QA 数值断言容差 `1e-4`；许可/来源记入依赖清单。落点：本记录 §5.5、§7 |
| **RB-18** | §6 Stub/Mock 边界、PBI-06/07/09/10/11/12/13/14/15 | Stub/Mock 仅有“自定义上传由内置 IEEE 替代”“告警用事件日志 Mock”“监控用 Actuator”等文字，未定义能力开关名、未开放接口返回码、Mock 事件结构及 Sprint 3 如何证明零 Mock | 完备性 / **S2** | 冻结 8 个能力开关（`SC_SIM_*`）及各 Sprint 取值；未开放能力统一 `SIM-501-001`（HTTP 501）且 `engine.features` 对应为 `false`；定义 `SIMULATION_VIOLATION` Mock 事件字段与无越限不产生事件规则；明确“零 Mock”验收：开关最终值 + 真实告警落库/推送 + 无日志替代分支启用。落点：契约 §10.1–§10.5 |
| **RB-19** | UC-02 MF、UC-07 MF、PBI-02 | 需求要求 `core` 更新状态后经 WS 推送，但未定义 WS 事件字段、连接断开/重连期间的状态补偿；若 WS 丢消息，任务列表可能长期显示旧状态 | 完备性 / **S2** | WebSocket 复用现有 SConnect 通道，不新增独立端口；推送载荷至少含 `taskId/tenantId/status/progressPercent/updatedAt/errorCode`；**REST 查询为唯一事实源**，WS 仅为加速通知；前端断线重连或超过 2s 未收到更新时以 `GET /tasks/{id}` / 列表对账；验收同时覆盖“WS 正常实时刷新”与“断线重连后状态一致”。落点：本记录 §5.3；契约 §6.9、§7.3 |
| **RB-20** | UC-06 前置条件与 AF2 | UC-06 前置条件为“任务状态为 `SUCCEEDED`”，但 AF2 要求请求 `PENDING` 或 `FAILED` 任务视图展示空态/失败原因，前置条件与异常流自相矛盾 | 逻辑 / **S3** | 修正前置条件为“任务已存在且用户具备本租户查看权限”；MF 限定仅在 `SUCCEEDED` 时渲染 SVG/图表；`PENDING/RUNNING/FAILED/TIMEOUT/CANCELLED` 进入 AF2 空态/错误态，不请求或展示 SVG；结果/图形接口对非成功任务返回 `409` + `SIM-409-001`。落点：本记录 §5.3；契约 §7.3 |
| **RB-21** | UC-05 AF3、PBI-09、PBI-14 | UC-05 AF3 将“大批量 N-1 触发并发配额 / 429”写在 Sprint 2 的 N-1 用例中，但 PBI-14 并发限流、有界队列与 429 属于 Sprint 3，Sprint 归属冲突 | 冲突 / **S2** | 裁决：N-1 功能（含空故障集、未知元件、≤40 故障扫描）在 Sprint 2 验收；有界队列、`429` 限流与高并发配额验收统一归属 Sprint 3（`SC_SIM_RATE_LIMIT_ENABLED` Sprint 2 仍为 `false`）；Sprint 2 仅验证单任务/功能级并发冒烟不触发 OOM。落点：契约 §10.1–§10.4；本记录 §6 T-REQ-10 |
| **RB-22** | UC-06 AF3、PBI-12 | “导出结果 JSON 报告与 SVG 文件到本地”“下载结果包”未说明导出格式与是否包含额外报告格式，可能被误解为 PDF/Excel 或打包 ZIP | 模糊 / **S3** | 本期导出范围固定为：结果 JSON（`result.json` 原文件）与 SVG（`image/svg+xml` 原文件）分别下载；不提供 PDF/Excel/ZIP 报告服务端生成；前端可本地触发浏览器下载，文件名建议 `{taskId}-result.json` / `{taskId}-diagram-{type}.svg`。落点：本记录 §5.3；契约 §7.3 |
| **RB-23** | PBI-06、PBI-18、NFR-06 | 出现“EC1 冒烟门禁”“EC2 准出门禁”“系统 A 回归”“模块 B 回归”等术语，但未在 Backlog 中给出判定内容，测试脚本与验收报告可能口径不一 | 术语 / **S3** | 明确：**系统 A** = SConnect 4.4.1 原平台回归（设备接入、规则引擎、登录、基础接口）；**模块 B** = PowSyBl 求解/导入/图形能力回归；**EC1** = 容器健康 + 登录 + 仿真角色入口 + IEEE14 潮流 的秒级冒烟门禁；**EC2** = 全量回归 100% + 无 Blocker/Critical + 干净环境 Compose 可复现。落点：本记录 §5.6 |
| **RB-24** | PBI-12、UC-03 AF3、架构共享存储 | 未说明历史任务/结果/模型文件的保留期限与清理策略；共享存储持续增长可能影响 NFR-02 资源约束与长期回归复现 | 完备性 / **S3** | 本期（`4.4.4`）不引入自动清理/过期删除：模型逻辑软删除、任务与结果文件保留以支持追溯与回归，测试须验证重启后仍可查询/下载；存储容量监控纳入 Ops 指标，超限治理留待后续版本。落点：本记录 §5.7 |
| **RB-25** | NFR-04、§1.2 Out-of-Scope | “禁用无沙箱的 PowSyBl Groovy 脚本”缺少可验证边界：是禁止依赖、禁止上传脚本还是禁止任何脚本执行端点，QA 难以编写对应安全用例 | 可测试性 / 安全 / **S3** | 冻结验证边界：系统不提供任何用户脚本上传/执行端点，`simulation-service` 不调用 PowSyBl Groovy 脚本扩展，依赖清单/路由扫描不得出现用户可控的 Groovy 执行入口；安全测试以“无脚本端点 + 依赖/代码扫描 + 上传脚本被拒绝/忽略”作为通过证据。落点：本记录 §5.7、§6 T-REQ-11；契约 §9.2、§10 |
| **RB-26** | PBI-04、UC-03 MF、PBI-12 | PBI-04/UC-03 验收要求展示“模型版本”，但契约 `GridModelResponse` 仅含 `id/createdAt/sha256` 等字段，无 `modelVersion` 定义；若按可变版本号实现，会与不可变结果快照、历史追溯产生歧义 | 模糊 / **S2** | 裁决：模型采用**不可变快照**模型，每次实例化/上传产生新的 `modelId`；`sha256` 作为内容版本与审计依据，UI 展示短哈希（如前 12 位）而非独立版本号；任务固化 `modelId + modelSha256`；本期不引入可变模型版本号/版本链，后续如需版本标签走变更评审。落点：本记录 §5.5；契约 §6.5、§6.6、§8.1 |
| **RB-27** | UC-04 AF3、PBI-08、PBI-12 | “保留新旧任务结果快照，可对比查看”未定义对比入口与后端是否新增 diff 接口；若不澄清，Dev 可能新增契约外端点或 QA 漏测对比路径 | 完备性 / **S3** | 裁决：不新增后端 diff API；前端分别调用两个任务的详情/结果接口，并排展示参数快照与关键结果（电压/支路负载/越限），差异计算在前端完成；两个任务独立存储、不可互相覆盖，权限与普通详情一致（跨租户不可见）；验收以 T-REQ-05 的两个任务可分别追溯、同屏对比为准。落点：本记录 §5.3、§6 T-REQ-05；契约 §6.5、§7.3 |

---

## 5. 关键缺陷裁决与可测试性补充口径

> 本节补充的测量口径、默认阈值和验收规则与《团队共享术语与接口契约基线》共同生效；如后续变更，须同步更新两处文档并记录变更原因。

### 5.1 NFR-01 / NFR-02 测量口径与并发参数（RB-12、RB-13）

**环境基线：** 单机 Docker，单 `simulation-service` 副本硬限制 `--cpus=2 --memory=1536m`，PostgreSQL、Kafka、`core` 正常启动；测试前 JVM 预热 5 次请求，监控无其他压测流量；所有响应时间由压测脚本在客户端记录，P95 使用最近秩法（nearest-rank）计算。

| 指标 | 测量起止点 | 样本与条件 | 通过线 | 证据 |
| --- | --- | --- | --- | --- |
| 登录与菜单加载 | 发起登录请求 → 登录响应完成；随后发起菜单/用户信息请求 → 完整响应 | 预热 10 次；连续 100 次，单用户串行 | P95 ≤ `500 ms` | 压测脚本 CSV/JSON、服务端访问日志 |
| IEEE 14 / IEEE 30 AC 潮流 | `POST /api/simulation/tasks` 请求发起 → 通过 WS（或 100ms 轮询兜底）首次观测到终态；同时核对 `finishedAt - createdAt` | 分别预热 5 个任务；每种算例 ≥ `30` 个任务，队列为空、无并发压测 | 两种算例 P95 均 ≤ `2 s`，且终态 `SUCCEEDED` | 任务时间戳、压测日志、结果 API 校验 |
| IEEE 30 N-1（≤40 故障） | 同上；固定 IEEE 30 模型 + 固定 40 个故障的夹具 `C-001..C-040` | 预热 3 个任务；≥ `20` 个任务，队列为空 | P95 ≤ `8 s` | 任务时间戳、N-1 结果摘要（`contingencyCount=40`） |
| SVG 生成与返回 | 同一任务：仿真服务结构化日志/指标 `diagram_generate_ms` 阶段耗时 + `GET /api/simulation/tasks/{id}/diagram` 完整响应耗时之和 | ≥ `30` 个带 `generateDiagram=true` 的 IEEE 14/30 潮流任务 | 合计 P95 ≤ `1.5 s`，HTTP `200` 且 SVG 非空 | 结构化日志、指标、接口响应时间 |

**并发与限流默认参数（单副本验收基线）：**

| 配置项 | 默认值 | 说明 |
| --- | --- | --- |
| `SC_SIM_MAX_CONCURRENT` | `2` | 同时执行的求解任务上限（与 2 vCPU 配额匹配） |
| `SC_SIM_QUEUE_CAPACITY` | `10` | 等待队列容量；运行中 + 排队总受理上限为 `12` |
| `SC_SIM_TASK_TIMEOUT_SECONDS` | `60` | 任务从 `createdAt` 起算的总超时，含排队与执行 |

- **排队验收：** 同时提交 10 个任务，全部应被受理并最终达到终态（无 OOM、无丢失、无重复告警/重复结果）；随后持续提交直至达到总上限 12，第 13 个任务返回 `429` + `SIM-429-001`，不得静默丢弃。
- **资源验收：** 压测全程容器内存不超过硬配额、无 OOM Kill，JVM 堆与非堆内存稳定；服务 `/actuator/health` 保持 `UP`。
- 上述并发参数作用于单副本 NFR-02 基线；双副本部署的容量配置按部署参数调整，不改变 `429` 与状态机语义。限流开关 `SC_SIM_RATE_LIMIT_ENABLED` 在 Sprint 3 启用（RB-21）。
- **“基准电压”口径：** UC-04 的“基准电压”统一落实为 `voltageLimits.minPu/maxPu` 电压越限阈值（p.u.），由用户配置；模型标称电压由模型文件决定，v1 不提供编辑入口（RB-06）。

### 5.2 NFR-03 高可用与 MTTR 验收口径（RB-14）

1. **部署基线：** 同一 Docker Compose 启动 `simulation-service-1` 与 `simulation-service-2`，同一 Kafka 消费组 `simulation-service`，共享存储可用，Nginx 不旁路。
2. **故障注入：** 提交一个运行时间足够观测的在途任务（推荐 IEEE 30 N-1 多故障任务），确认其正在某副本运行后执行 `docker kill <该副本>`。
3. **期望结果：**
   - 存活副本在消费者组重平衡后接管未提交 offset 的任务；被中断任务最终 `SUCCEEDED`（允许重算，但同一 `taskId` 只产生一份结果与一组告警，不重复写库）。
   - 故障注入期间新提交任务成功率 `100%`（在被受理的前提下，无 `FAILED`/丢任务；队列满导致的 `429` 不计入失败，但注入期间应控制提交速率避免人为触发限流）。
   - 被杀容器按健康检查/重启策略自动拉起，恢复后 `/actuator/health=UP` 并重新加入消费组。
4. **MTTR 计时：** 从 `docker kill` 发出时刻起，至（a）存活副本健康且可正常受理/处理任务、并且（b）被杀容器自动重启且健康检查 `UP` 两者同时满足为止；执行 3 次故障注入，3 次均 ≤ `30 s`。记录 `docker events`、容器健康日志、任务时间线作为证据。
5. **全宕机降级（UC-10 AF1）：** 强制停止全部仿真容器后，`core` 登录、设备接入、遥测入库、规则引擎与原平台告警链路 100% 正常；`/api/simulation/**` 返回明确维护/不可用提示（`503` + `SIM-503-001` 或前端维护提示），不得拖垮 `core` 线程/连接池；容器恢复后新任务与未完成队列任务恢复处理。

### 5.3 状态展示、撤权、导出与 WebSocket 补充规则（RB-15、RB-19、RB-20、RB-22）

- **UC-06 前置条件修正：** 由“任务状态为 `SUCCEEDED`”修正为“任务已存在且当前用户具备本租户查看权限”。主流程仅在 `SUCCEEDED` 时渲染 SVG/图表；`PENDING/RUNNING/FAILED/TIMEOUT/CANCELLED` 走 AF2 空态或失败态，不显示破损控件；直接调用结果/图形接口返回 `409` + `SIM-409-001`。
- **WebSocket 最小事件 `SimulationTaskStatusEvent`：**

```json
{
  "eventType": "SIMULATION_TASK_STATUS",
  "taskId": "2b9c9c33-0d4e-4f7f-9d8e-9c0a1b2c3d4e",
  "tenantId": "11111111-1111-4111-8111-111111111111",
  "status": "RUNNING",
  "progressPercent": 40,
  "updatedAt": "2026-12-22T08:00:02Z",
  "errorCode": null,
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736"
}
```

- WS 复用平台现有通道与订阅机制，不新增独立端口；`tenantId` 用于服务端与前端双重过滤，禁止向其他租户推送任务；
- **REST 为唯一事实源：** WS 仅加速通知；连接断开、重连或超过 `2 s` 未收到更新时，前端必须调用任务详情/列表接口对账；验收用例包含“重连后状态与服务端一致、不得从终态回退到旧状态”。
- **角色撤权：** 以刷新令牌或重新登录后的新 JWT 验证：`SIMULATION_ENGINEER` 被移除后，仿真菜单不可见，直调 `/api/simulation/**` 返回 `403`（`SIM-403-001`）；旧 JWT 在有效期内不作为缺陷判定；审计日志必须记录操作者、租户、动作、目标用户、结果与时间。
- **导出：** 仅支持结果 JSON 与 SVG 原文件下载，不承诺 PDF/Excel/ZIP 报告生成；导出内容与共享存储文件哈希一致，下载需再次校验租户权限（禁止仅凭 URL 越权下载）。
- **新旧任务对比：** 不新增后端 diff API；前端通过两个任务详情/结果接口并排对比参数快照与关键结果，差异在前端计算；两个任务独立存储且不可互相覆盖；跨租户任务按不可见处理（RB-27）。
- **模型版本语义：** 内置/上传模型均为不可变快照；每次实例化或上传生成新的 `modelId`，`sha256` 作为内容版本与审计依据，UI 展示短哈希；任务固化 `modelId + modelSha256`，不引入可变版本号（RB-26）。

### 5.4 覆盖率统计口径（RB-16）

- **统计对象：** `core` 与 `simulation-service` 在 Sprint 1–3 **新增或修改的业务代码**（Controller、Service、Adapter、状态机、校验器、共享存储访问、Kafka 监听/发布、安全与限流组件）。
- **排除项：** DTO/Record/Entity、纯配置类、启动类、Maven 生成物、常量/枚举定义、前端样式文件。
- **工具与门禁：** 后端使用 JaCoCo 行覆盖率报告，两个模块各自新增/修改业务代码行覆盖率均 ≥ `75%`；每个新增业务类在测试清单中登记至少一个对应测试类（1:1 Mapping），PR 评审时核对，不允许“测试类为空壳”或仅测 getter 充数。
- **Web 控制台：** 新增仿真页面、路由守卫、状态解析、SVG 消毒与 API 调用逻辑采用组件/单元/交互测试覆盖，纳入 `UC × TC` 追溯矩阵；不并入上述后端 JaCoCo 75% 分母。
- **证据：** CI 生成覆盖率文件与报告，记录排除项清单、未覆盖行原因说明（仅允许异常兜底/不可达防御分支）。

### 5.5 内置 IEEE 算例与基准结果冻结要求（RB-17）

| 内置算例 | 预期节点数 `busCount` | 预期支路数 `branchCount` | 预期发电机数 `generatorCount` | Sprint 1 验证范围 |
| --- | --- | --- | --- | --- |
| `IEEE_14` | `14` | `20` | `5` | 加载/统计/AC/DC 潮流/基准误差/P95 |
| `IEEE_30` | `30` | `41` | `6` | 加载/统计/AC/DC 潮流/基准误差/P95/40 故障 N-1 基准 |
| `IEEE_118` | `118` | `186` | `54` | 加载/统计/实例化/哈希；AC 冒烟（不纳入 2s P95 门禁） |

- Sprint 1 首日由 Dev + QA 共同冻结三个算例的源文件、来源与 SHA-256，生成 `BuiltInCaseDescriptor` 期望值并将文件放入版本化测试夹具；若 PowSyBl 解析结果与上表计数不一致，必须提交变更评审并更新契约示例，禁止修改测试“凑数”。
- AC/DC 基准结果：在锁定 PowSyBl/OpenLoadFlow 版本与默认求解参数下生成一次基准快照，记录母线电压/相角、支路潮流、网损；QA 断言使用绝对/相对容差 `1e-4`（数值字段），状态、收敛布尔值与计数精确匹配。
- `IEEE_30` N-1 基准：固定 IEEE 30 模型 + `C-001..C-040` 故障列表与基线结果（收敛场景、孤岛场景、越限清单），用于 NFR-01 与回归比对。
- **模型版本口径：** 内置算例实例化与上传均生成不可变模型快照和新 `modelId`，以 `sha256` 标识内容版本（UI 展示短哈希），不提供可变 `modelVersion` 字段；测试以“重复实例化生成不同 `modelId`、同源内容哈希一致、任务固化模型哈希”验证（RB-26）。
- 源文件与依赖许可（PowSyBl MPL-2.0 等）登记进开源依赖与许可清单；禁止使用来源不明的 IEEE 数据。

### 5.6 EC1 / EC2 与回归范围定义（RB-23）

| 术语 | 冻结定义 | 执行方式与通过标准 |
| --- | --- | --- |
| 系统 A 回归 | SConnect `4.4.1` 原平台回归集：登录、租户/用户、设备接入（HTTP/MQTT/CoAP/LwM2M/SNMP 既有自动化范围）、遥测、规则引擎、平台告警、基础 REST | 自动化脚本执行，通过率 100%；不得因仿真集成导致既有功能退化 |
| 模块 B 回归 | PowSyBl 能力回归：模型解析（XIIDM/IEEE-CDF/MATPOWER）、AC/DC 潮流、N-1、SLD/NAD 导出 | 固定夹具 + 基准结果断言，通过率 100% |
| EC1 冒烟门禁 | 容器健康（`core`、Kafka、DB、`simulation-service`）+ 登录 + `SIMULATION_ENGINEER` 入口 + IEEE 14 AC 潮流端到端 | 一键脚本秒级执行；任一步失败即非零退出并阻断后续流水线 |
| EC2 准出门禁 | 系统 A + 模块 B + 融合功能测试全量回归 100%；无 Blocker/Critical 未闭环缺陷；干净环境 `docker compose up` 可复现并通过 EC1 | `4.4.4` 交付前最终验收门禁 |

### 5.7 保留策略、脚本禁用与运维补充（RB-24、RB-25）

- **保留策略：** `4.4.4` 不自动清理任务、结果文件与软删除模型；重启后历史查询与下载仍可用；共享存储容量作为 Ops 监控项观测，不在本期承诺自动归档。
- **Groovy/脚本禁用：** 不提供用户脚本上传/执行接口；`simulation-service` 不启用 PowSyBl Groovy 脚本扩展；安全用例通过路由枚举、依赖清单检查与上传脚本文件被拒绝共同验证。
- **运维干预：** `SYS_ADMIN`/`TENANT_ADMIN` 强制中止异常任务必须走契约 §7.3 取消接口并记录审计；不得直接操作数据库改状态。

---

## 6. 可测试性验证用例骨架（需求级，供 Sprint 1–3 落地）

> 本节是依据修正后的需求/契约推导的验收用例骨架，**不是已执行的测试结果**；Sprint 1 起由 QA 按此细化步骤、夹具和自动化脚本，并建立 `TC ↔ PBI/UC/RB` 映射。

| 用例编号 | 追溯 | 核心场景 | 关键断言（可观测结果） |
| --- | --- | --- | --- |
| **T-REQ-01** | RB-01；PBI-01；UC-01/UC-07 | 角色模型与权限矩阵 | `SIMULATION_ENGINEER` 可实例化/上传模型、提交/取消本租户任务、查结果/图形；`TENANT_ADMIN` 仅本租户只读+取消，上传/提交返回 `403` + `SIM-403-001`；`SYS_ADMIN` 仅运维只读+取消；`CUSTOMER_USER` 所有 `/api/simulation/**` 返回 `403`；跨租户 ID 访问返回 `404`（`SIM-404-*`）或 `403` 且不泄露资源存在性 |
| **T-REQ-02** | RB-03、RB-19；PBI-02/03/12；UC-02/UC-07 | 状态机、WS 推送与断线对账 | 提交后观测 `PENDING → RUNNING → SUCCEEDED` 合法序列；终态后再次取消返回 `409` + `SIM-409-001` 且状态不变；WS 收到 `SIMULATION_TASK_STATUS` 载荷且字段齐全；断开 WS 期间完成的任务在重连后通过 REST 对账显示终态，不回退 |
| **T-REQ-03** | RB-04；PBI-03/12；UC-02 AF1 | Kafka 消息契约、幂等与异常 | 校验 req/res 关键字段、Key=`taskId`、`schemaVersion=1.0`、结果仅走共享存储 Key；重复投递同一 req 不重复求解、结果文件与告警不重复；结果发布失败可重试且不丢终态；不可重试畸形消息按契约失败/隔离，不阻塞后续任务 |
| **T-REQ-04** | RB-06、RB-26；PBI-04/05/08；UC-03/04 | 潮流参数边界、默认值与模型快照 | 省略可选参数时使用冻结默认值；`tolerance`/`maxIterations`/`loadScale`/`voltageLimits`/`branchLoadingLimitPercent` 取边界值均按契约处理；越界、类型错误、未知字段返回 `400` + `SIM-400-001`；指定不存在的 `slackBusId` 返回 `400` + `SIM-400-001`；模型详情展示 `sha256` 且每次实例化生成新 `modelId`，无独立可变 `modelVersion`；UI 可编辑项为电压越限阈值而非模型标称基准电压 |
| **T-REQ-05** | RB-07、RB-27；PBI-08/12；UC-04 AF3 | 局部负荷/发电机调整与快照对比 | Sprint 2 开启开关后：单负荷 `targetPMw`、单发电机 `targetPMw/targetQMvar` 按绝对值生效；同请求先缩放后调整可观测；重复 `elementId` 或不存在元件返回 `SIM-400-001`；调整前后两个任务参数快照与结果分别可查、互不覆盖；前端可并排对比两任务参数与关键结果，无契约外后端 diff 接口，跨租户任务不可见 |
| **T-REQ-06** | RB-08、RB-21；PBI-09；UC-05 | N-1 扫描与故障集边界 | 固定 IEEE 30 + `C-001..C-040` 全部扫描并返回 40 个场景；含 `NON_CONVERGED`/`ISLANDED` 场景时继续完成其余扫描且任务可 `SUCCEEDED`；故障集为空、>200、重复 ID、未知元件返回 `400` + `SIM-400-005`；基态不收敛时任务 `FAILED` + `SIM-422-001` 且不生成空成功结果 |
| **T-REQ-07** | RB-20；PBI-10；UC-06 | SVG/NAD 图形与异常态 | `SUCCEEDED` 且 `generateDiagram=true` 返回可渲染 SVG（无缺字/破损），`SLD`/`NAD` 类型正确；`PENDING/RUNNING/FAILED/TIMEOUT/CANCELLED` 进入空态/错误态，直接请求结果/图形接口返回 `409` + `SIM-409-001`；前端对 SVG 执行消毒，不执行脚本/事件属性；非法 `diagramType` 返回 `400` + `SIM-400-001` |
| **T-REQ-08** | RB-09；PBI-11；UC-07 | 越限分级与告警联动 | 构造支路过载 `5%`/`20%` 与电压偏差 `0.02`/`0.05 p.u.` 边界，校验 `MINOR/MAJOR/CRITICAL` 分级；无越限任务不产生平台告警；规则模板禁用时仅记录越限摘要、任务仍 `SUCCEEDED`；Sprint 1 Mock 事件字段完整且与结果一致；重复消费不重复告警 |
| **T-REQ-09** | RB-10；PBI-07；UC-03 | 上传安全与生命周期 | 仅 `.xiidm/.cdf/.m` 且 ≤ `20*1024*1024` 字节可上传；`.xml/.zip/.mat/.cgmes` 等返回 `SIM-400-002`；超 1 字节返回 `SIM-400-004`；空文件、畸形、XXE 实体注入、哈希不符返回 `SIM-400-003`；上传/失败均记审计；软删除后默认列表不可见且不可再提交任务 |
| **T-REQ-10** | RB-11、RB-13、RB-21；PBI-12/14；UC-07 AF1、UC-09 AF1 | 并发队列、429、超时与取消竞态 | 单副本 10 个任务全部受理并终态；运行 2 + 排队 10 达上限后第 13 个返回 `429` + `SIM-429-001`；60s 超时（排队/执行）置 `TIMEOUT` 且不阻塞队列；取消 `PENDING` 和 `RUNNING` 均可达 `CANCELLED`（服务无响应时由 core 兜底）；在消息已投递未消费窗口取消不产生“幽灵成功/结果” |
| **T-REQ-11** | RB-25；NFR-04；§1.2 | 安全基线与脚本禁用 | 未认证 `401`；普通用户/跨租户访问全部 `403`/`404`；任务名/模型元数据/文件名注入 `<script>`、`../../` 不产生 XSS/路径穿越；无任何用户脚本上传/执行端点，依赖与路由扫描无 Groovy 脚本执行入口；关键操作审计字段满足 RB-15 并 100% 留痕 |
| **T-REQ-12** | RB-15；PBI-01；UC-08 | 角色变更与撤权审计 | 管理员修改用户角色并审计；被撤权用户刷新令牌后仿真菜单消失、API 返回 `403`；被授予 `SIMULATION_ENGINEER` 后新令牌可访问；跨租户授权操作被拒绝并留痕（`SIM-403-002`） |
| **T-REQ-13** | RB-14；PBI-15；UC-10；NFR-03 | 双副本 HA、MTTR 与全宕机降级 | `docker kill` 运行中副本：新任务成功率 100%，被中断任务最终 `SUCCEEDED` 且无重复结果/告警；3 次注入 MTTR 均 ≤ `30 s`；全停仿真容器时 `core` 登录、设备接入、遥测、规则引擎与原告警 100% 正常，仿真 API 明确返回 `503`/维护提示；恢复后服务自动重新入组 |
| **T-REQ-14** | RB-12、RB-16、RB-18、RB-23；NFR-01/02/05/06 | 性能、资源、覆盖率与门禁 | 按压测口径输出各项 P95 报告与资源曲线，全部达标且无 OOM；JaCoCo 新增/修改业务代码行覆盖率 ≥ `75%`，1:1 测试类清单完整；Sprint 1 未开放能力返回 `SIM-501-001`；Sprint 3 零 Mock 校验通过；EC1 在干净环境 Compose 一键通过 |

---

## 7. 遗留风险与 Sprint 准入条件

### 7.1 遗留风险（需在对应门禁验证，不构成需求缺陷）

| 风险编号 | 风险描述 | 影响 | 验证/关闭门禁 | Owner |
| --- | --- | --- | --- | --- |
| `R-01` | PowSyBl 官方发布版本与本机 `powsybl-core` 快照可能存在差异；JDK 25 + 原生 KLU 库在 Windows/Linux 容器需实测 | 求解失败、构建不可复现 | Sprint 1 Day 1 锁定正式版本与依赖清单，双环境跑通 IEEE 14 AC/DC 与最小单测；失败则切换到已验证版本并走契约变更。**已关闭（2026-12-23）**：锁定 `powsybl-core 7.5.0` / `powsybl-open-loadflow 3.0.2` / `powsybl-math-native 1.5.0`，Windows x64 与 `hermes-dev:4.4` Linux 容器 KLU 烟测通过，IEEE 14 AC/DC 双平台输出逐字节一致；证据见 `docs/04-baseline/Sprint0_基线与封板报告.md` 区块 2 | Dev + QA |
| `R-02` | 内置 IEEE 算例源文件、SHA-256、基准快照尚未实际生成（RB-17 仅冻结要求与预期统计） | 统计/结果断言无法判定 | Sprint 1 Day 1 生成并评审夹具与哈希；EC1 前完成。**已关闭（2026-12-23）**：`ieee14cdf.txt` / `ieee30cdf.txt` / `ieee118cdf.txt` 源文件 SHA-256 与 14/30/118 AC/DC 基准快照（统计值 14/20/5、30/41/6、118/186/54，均 `FULLY_CONVERGED`）归档于 `tests/qa-suite/regression-powsybl/ieee/` 及同目录 `manifest.json`；IEEE 30 N-1 基准随 Sprint 1 N-1 扫描实现补齐 | Dev + QA |
| `R-03` | WebSocket 复用现有平台通道的订阅细节（topic、鉴权、重连）未在代码层验证 | 实时进度不可用或串租户 | Sprint 1 第 1 周完成 WS 联调冒烟 + 断线重连对账用例；不合规时降级为 2s 轮询但保持验收口径 | Dev |
| `R-04` | Sprint 2 真实规则告警替换 Sprint 1 Mock 时，规则模板配置/告警去重可能与平台现有行为不一致 | 重复告警、误告警 | Sprint 2 集成测试覆盖模板禁用、无越限、重复消息三种场景，并核对告警表与 WS | Dev + QA |
| `R-05` | 容器内 SVG 字体缺失导致中文/符号显示异常或图形导出失败 | SVG 质量不达标 | Sprint 1 镜像内固化字体并在 Linux 容器执行 SVG 渲染检查 | Dev |
| `R-06` | 性能测量环境与后台任务（数据库、既有回归）相互干扰 | P95 不可复现或误判 | 性能测试固定单机基线、独占运行、记录环境快照与资源限额；纳入测试报告 | QA |

### 7.2 Sprint 1 准入条件清单

- [x] RB-01 ~ RB-27 修正结论冻结，Contract Baseline 与本记录无未决冲突。
- [x] （2026-12-23 完成）RB-17 内置算例源文件、SHA-256、统计值与 AC/DC 基准夹具归档；R-02 关闭（证据：`tests/qa-suite/regression-powsybl/ieee/manifest.json` 与 6 个基准快照）。
- [x] （2026-12-23 完成）PowSyBl 正式版本、OpenLoadFlow 与 KLU 在开发机/容器双环境自检记录；R-01 关闭（证据：Sprint0 封板报告区块 2，Windows/Linux 容器 IEEE 14 AC/DC 输出逐字节一致）。
- [x] （2026-12-23 完成）OpenAPI 3.0.3、AsyncAPI 2.6.0（含 WS 最小载荷、Kafka 报文与越限事件）、`SC_SIM_*` 能力开关默认值及 8 个 v1 契约夹具已写入 `docs/02-requirements/contracts/`，并由 `script/check/contracts.{py,sh}` 纳入 `.github/workflows/ci.yml` 校验（本地实测 `exit=0`）。
- [x] （2026-12-23 完成）CI 具备 JaCoCo 覆盖率统计、静态扫描与 EC1 冒烟脚本骨架：`ci.yml` 新增 `java-quality` job（core/connectivity/edgeruntime `mvn install` 产出 `target/site/jacoco` 与 `spotbugsXml.xml`，汇总覆盖率与 priority=High 发现数并上传 artifact）；`tests/qa-suite/ec1/smoke.sh|.ps1` 骨架已接入 shell job（`--fixtures-only` 校验 RB-17 夹具）。说明：“零 Blocker/Critical”在当前 job 中为报告+告警口径，硬化门禁随 PBI-16 清理高危 Code Smell 后启用。

---

## 8. 评审结论与签署记录

### 8.1 预审结论

Product Backlog 与 Use Case 模型经 QA 预审共发现 **27 项 Requirement Bug**（`S1` 4 项、`S2` 17 项、`S3` 6 项），全部已给出修正结论并关闭；无未决需求冲突。修正后的需求具备：

1. **完备性：** 角色、UC、PBI、状态机、接口契约、错误码、Stub/Mock 边界与 NFR 测量口径完整闭环。
2. **逻辑正确性：** 冲突项（角色、模块名、越限类型、Sprint 归属、UC 前置条件）已裁决统一。
3. **可测试性：** 每个 PBI/UC 均有可观测断言、错误码与量化验收口径，可支撑 Dev 与 QA 基于同一 Baseline 并行开发。

**最终判定：正式通过（Pass），满足 Sprint 1 准入要求。** RB-17、RB-02/R-01、OpenAPI/AsyncAPI/能力开关入库与 CI 校验、以及 `4.4.1` 单机 Docker 启动与初始冒烟均已于 2026-12-23 实测闭环（证据见 §7.1/§7.2 与 [Sprint0_基线与封板报告.md](../../docs/04-baseline/Sprint0_基线与封板报告.md)）。

### 8.2 关联文档与版本

| 文档 | 用途 | 基线状态 |
| --- | --- | --- |
| [Product Backlog 与 Use Case 模型](../../docs/02-requirements/Product%20Backlog%20%E4%B8%8E%20Use%20Case%20%E6%A8%A1%E5%9E%8B.md) | 需求来源与预审对象 | 需求输入，修正项见本记录 |
| [团队共享术语与接口契约基线](../../docs/02-requirements/%E5%9B%A2%E9%98%9F%E5%85%B1%E4%BA%AB%E6%9C%AF%E8%AF%AD%E4%B8%8E%E6%8E%A5%E5%8F%A3%E5%A5%91%E7%BA%A6%E5%9F%BA%E7%BA%BF.md) | 术语、枚举、DTO、REST/Kafka、错误码、Stub/Mock 权威基线 | 已冻结（本记录补充 NFR 测量规则） |
| [融合架构图](../../docs/01-architecture/%E8%9E%8D%E5%90%88%E6%9E%B6%E6%9E%84%E5%9B%BE.md) | 服务边界与部署拓扑 | 架构基线 |
| [开源选型与技术可行性报告](../../docs/01-architecture/%E5%BC%80%E6%BA%90%E9%80%89%E5%9E%8B%E4%B8%8E%E6%8A%80%E6%9C%AF%E5%8F%AF%E8%A1%8C%E6%80%A7%E6%8A%A5%E5%91%8A.md) | 版本兼容、选型与许可输入 | 可行性基线 |

---

**记录维护：** 本记录作为 Sprint 0 需求预审与 Requirement Bug Fixing 留痕归档；后续任何变更须按 Product Backlog §8.2 走变更控制，并同步更新本记录 RB 状态、契约基线与追溯矩阵。


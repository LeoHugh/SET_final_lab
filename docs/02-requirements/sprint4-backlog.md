# Sprint 4（4.4.5）Backlog 与集群增量契约冻结

> 位置：`docs/02-requirements/sprint4-backlog.md`｜版本 `v1.0`（2026-12-30）｜目标 `sconnect-4.4.5`（基线 `4.4.4`）
> 上游：`AGENTS.md`、`docs/02-requirements/Product Backlog 与 Use Case 模型.md`（UC-01~10）、`团队共享术语与接口契约基线.md`、`contracts/**`、`docs/04-baseline/Sprint3_基线与封板报告.md`、`docs/03-process/流程与配置管理手册.md`、`templates/交付与度量模板集.md`。
> 说明：`/workspace/assignment/` 当前不存在，未读取原始课程附件；本文件仅冻结可执行增量输入，不含任何测试结论，门禁以真实命令、退出码与归档日志为准。契约文件为单一事实来源，本文件不修改 `contracts/**`；冲突时以契约基线 §2/§5/§6/§7/§8/§9 为裁决。

## 0. 冻结增量契约速查

| 项 | 冻结值 |
| --- | --- |
| 对外唯一入口 | Nginx 网关 `:28200`；根路径 LB 至 2 个无状态 `webconsole:80`；`/api` 与 WebSocket 经网关至 2 个 `core`（容器内 `:28280`）鉴权；无仿真旁路 |
| 仿真服务端口 | `simulation-service` 仅内网 `:28193`，Compose 服务名 `simulation-service`，N 个副本缺省 2；容器不直接对外暴露 |
| 跨实例观测头 | 网关对每次响应注入 `X-SC-Upstream`（值为实际处理的 `core`/`webconsole` 实例 ID）；不返回 JWT、Cookie、`X-Internal-Token` 或任何密钥 |
| 服务发现 | Docker 内置 DNS（服务名 `simulation-service`）；同步调用动态选择健康实例；异步任务由 Kafka 消费组 `simulation-service` 分摊 |
| 共享状态 | 跨实例可见业务状态仅存 Redis/DB；Redis 必须 `appendonly yes`（AOF）；禁止共享目录/宿主 bind 挂载承载会话、权限、限流、幂等或任务业务状态 |
| 节点内状态 | 进程连接池、Tomcat 连接、WebSocket 连接、线程池与本地瞬时缓存属节点内状态，不得作为跨节点一致性依据；模型/结果/图形按契约 §8.1 `objectKey` 经对象存储/DB 统一访问，不依赖节点间共享目录 |
| 幂等 | 仅显式 `Idempotency-Key` 去重；未携带幂等键的普通新请求必须生成新任务，不得误去重；重复 Kafka 投递按 `taskId` 幂等 |
| 既有契约 | `/api/simulation/**`、`/internal/simulation/v1/**`、`sim.task.req/res`、DTO、角色枚举、状态机、19 个错误码保持不变；不新增枚举/错误码/字段 |
| 集群配置 | 放 `deliverable/productservices/config/cluster/`，由宿主脚本加载注入；单机 Compose；镜像固定 `4.4.5`，禁用 `latest` |
| 测试编号 | 轨道 A `TC-CLINT-0001` 起；轨道 B `TC-CLREG-0001` 起；轨道 C `TC-CLSIM-0001` 起 |
## 1. PBI-19 ~ PBI-22 映射（Epic / 优先级 / UC / 目标 Sprint）

| PBI | Epic | 优先级 | UC 路径 | 目标 Sprint | 核心交付 |
| --- | --- | --- | --- | --- | --- |
| PBI-19 | EPIC-05 | P0 | UC-11 MF/AF1~4；UC-01/02/10 复验 | Sprint 4 (`4.4.5`) | 统一原生微服务：Nginx 28200 网关、双 webconsole、双 core 唯一实例 ID、`X-SC-Upstream`、单机 Compose、既有接口保持 |
| PBI-20 | EPIC-05 | P0 | UC-12 MF/AF1~4；UC-02/09/10 复验 | Sprint 4 (`4.4.5`) | Docker DNS 服务注册发现、`simulation-service` N 副本（缺省 2）、同步健康实例选择、Kafka 消费组分摊、2→3→2 动态伸缩 |
| PBI-21 | EPIC-05 | P0 | UC-13 MF/AF1~4；UC-01/08/09 复验 | Sprint 4 (`4.4.5`) | 业务状态下沉 Redis/DB、Redis AOF、跨节点登录/撤权、租户权限、全局限流与显式幂等原子化、DB 事务/outbox |
| PBI-22 | EPIC-05 | P0 | UC-14 MF/AF1~4；UC-01~10 全路径复验 | Sprint 4 (`4.4.5`) | Core 切换、故障重试、重复交付幂等、全停降级、并发正确性、真实潮流/N-1 结果、既有顺序与零退化回归 |
## 2. 可验证验收标准（AC）

**PBI-19（网关与统一原生微服务编排）**
- **AC-19-1 单一入口与代理拓扑**：仅 `:28200` 对外；`/` 经网关轮询/负载均衡到 2 个 `webconsole`（内部 80），`/api/**` 与 WebSocket 到 2 个 `core`（内部 28280）；`/api/simulation/**` 100% 经 core 鉴权，网关配置与运行态均无 `simulation-service` 路由/旁路；直接访问 `core`/`simulation-service` 外部端口连接失败或被拒。
- **AC-19-2 X-SC-Upstream 可观测且不泄密**：连续 ≥20 次请求中 `X-SC-Upstream` 出现两个不同 core 实例 ID（webconsole 同理）；客户端自带的同名请求头被覆盖；响应头与响应体不含 JWT、Cookie、`X-Internal-Token`、密码或连接串。
- **AC-19-3 Core 双实例无状态**：两 core 容器实例 ID 唯一且可查；同库/同 Redis 配置一致；停止 core-1 后网关在 ≤5 s 内转至 core-2，新请求与已登录会话保持可用；core 依赖树无 `powsybl`，主库仅 `core/dao` 写入。
- **AC-19-4 Compose 与宿主脚本**：单机 `docker compose` 一键拉起网关、webconsole×2、core×2、`simulation-service` N（缺省 2）、PostgreSQL、Kafka、Redis（AOF）、connectivity/edgeruntime；集群配置由宿主脚本从 `deliverable/productservices/config/cluster/` 加载；镜像 Tag 全部 `4.4.5`；`simulation-service` 无 PostgreSQL/Cassandra/Groovy 依赖；无 `src/test/`；`deliverable/connectivity/` 0 差异。
- **AC-19-5 既有接口零破坏**：UC-01~10 原有端点、Kafka Topic/Key/`schemaVersion`、DTO 字段、状态机、角色枚举、错误码与 11 项开关语义保持；根路径与 `/api` 经网关后与 `4.4.4` 行为一致；不新增契约字段。

**PBI-20（服务发现、动态伸缩与异步分摊）**
- **AC-20-1 Docker DNS 动态发现**：`simulation-service` 服务名解析返回当前健康副本集合（2 副本 ≥2 个地址，伸缩后数量同步变化）；core 同步调用 `/internal/simulation/v1/**` 仅选择健康实例，单实例故障后 ≤5 s 内摘除且请求不落入该实例；无健康实例时快速失败 `503` + `SIM-503-001`（≤2 s）。
- **AC-20-2 2→3→2 动态伸缩**：宿主脚本执行 2→3→2；每个阶段 DNS 地址数、Kafka 消费组成员数、系统容量（副本数 × `(2+10)`：24→36→24）在 ≤30 s 内收敛；伸缩全程已提交任务 0 丢失、0 永久 `PENDING`，新提交合法任务成功率 100%；缩至 2 后不残留第 3 实例端点。
- **AC-20-3 异步消费组分摊**：`sim.task.req` 分区数 ≥ 最大副本数，成员各分到 ≥1 分区；每次伸缩后两/三副本均实际完成任务；重平衡期间重复投递按 `taskId` 幂等，无重复结果文件覆盖、无重复告警；Key 仍为 `taskId`。
- **AC-20-4 无状态 webconsole 与节点内边界区分**：任一副本可返回同一版本静态资源与登录/导航；WebSocket 连接绑定节点但任务事件经共享总线/DB 广播，客户端连接任一副本均收到同一状态序列；节点内缓存不作为跨节点业务真相。
- **AC-20-5 同步调用容错**：GET/幂等查询超时失败可换健康实例重试；仅携带显式幂等键或幂等语义的请求允许自动重试，普通无键 POST 不自动重放；全部同步失败不静默成功，返回冻结 `503` + `SIM-503-001` 且无落库/无 Kafka 消息。
- **AC-20-6 伸缩期健康与容量一致**：运维面板/指标按副本实时列出当前实例；缩容实例从健康与容量计数中移除；并发在飞计数跨节点一致，无泄漏（空载回落 0）。

**PBI-21（共享状态、跨节点一致性与原子幂等）**
- **AC-21-1 跨节点登录与会话**：在 core-1 登录取得的 JWT 在 core-2 立即有效；登出/会话失效后两节点一致拒绝（`401` + `SIM-401-001`）；登录态不以 node-local 内存为唯一来源。
- **AC-21-2 跨节点撤权与租户权限**：在任一节点撤销 `SIMULATION_ENGINEER` 后，≤5 s 内或该用户下一请求（取先到）所有 `/api/simulation/**` 在两 core 均 `403` + `SIM-403-001`；跨租户统一 `403` + `SIM-403-002` 且不泄露存在性；角色/租户变更经 DB/Redis 共享并对两节点生效。
- **AC-21-3 全局原子限流**：限流计数以 Redis 原子操作（Lua/单命令）跨 core 全局判定，容量 = 存活 `simulation-service` 副本数 × 12；2 副本在飞 24 时第 25 个合法提交 `429` + `SIM-429-001`，3 副本容量 36；100 个近同时请求中受理数 ≤ 容量且无超额放行、无负计数、无 OOM；终态释放后 ≤1 s 恢复受理。
- **AC-21-4 显式幂等与未带键语义**：仅携带 `Idempotency-Key` 的请求按“租户+用户+路由+键”去重；同键同载荷并发/重试返回同一 `202` 与同一 `taskId`，仅 1 条任务/1 条 Kafka 消息；同键不同载荷 `409` + `SIM-409-001`；未携带幂等键的 10 个相同普通新请求产生 10 个不同任务，不得误去重；键 TTL 与清理策略登记于 `reports/sprint4/`。
- **AC-21-5 Redis AOF 与无共享目录**：Redis 运行配置 `appendonly yes`，重启后已完成的会话/撤权/限流计数/幂等记录按持久化策略保留（策略与验证命令归档）；`simulation-service`/`core`/`webconsole` 不挂载节点间共享业务目录，业务状态仅来自 Redis/DB；节点内连接/线程池/WS 不参与跨节点一致性。
- **AC-21-6 DB 事务与一致性**：任务落库与待发消息登记在同一数据库事务（outbox/本地消息表）；节点在提交后、投递前宕机可由存活节点补投且不重复创建任务；幂等/限流/状态迁移遇 Redis 不可用时 fail-closed 返回 `503` + `SIM-503-001`，不写主库、不放行超限请求。

**PBI-22（故障切换、重试、降级与真实结果）**
- **AC-22-1 Core 切换与请求语义**：停止 core-1 后 ≤5 s 网关切换至 core-2；带显式幂等键的提交重试只产生 1 个任务；未带幂等键的普通新请求不被网关去重、不自动重放；已登录用户跨节点持续可用；切换后查询结果与 `4.4.4` 一致。
- **AC-22-2 故障重试与重复交付**：同步调用失败按健康实例重试，重试预算耗尽返回 `503` + `SIM-503-001`（`retryable=true`）；Kafka 同一 `taskId` 重复投递/重平衡重投不重复求解、不重复写结果、不重复告警，终态不回退；不同 `taskId` 相同参数为独立任务。
- **AC-22-3 全停降级与恢复**：停止全部 `simulation-service` 后合法 `POST /api/simulation/tasks` 返回 `503` + `SIM-503-001` 且墙钟 ≤2 s；任务表新增 = 0、无 Kafka 消息、不伪造成功、不改既有任务终态；降级期查询既有任务/结果 `200`；`connectivity` 设备接入/遥测/原设备告警与 core 主业务 100% 正常；恢复后 ≤30 s 自动重新入组并恢复受理，无重复任务。
- **AC-22-4 并发正确性**：2 副本与 3 副本下并发提交（≥容量与超容量梯度）所有已受理任务到达唯一终态；无丢失更新、无双终态、无永久 `RUNNING/PENDING`；`progressPercent` 单调至 100；在飞计数与容量跨节点精确一致；超容量请求仅返回冻结 `429` + `SIM-429-001` 或 `503` + `SIM-503-001`。
- **AC-22-5 真实潮流与 N-1 结果**：经集群 2→3→2、Core 切换与重复投递后，IEEE_14/30/118 AC/DC 及 IEEE_30 N-1（≥40 故障）使用真实 PowSyBl/OpenLoadFlow 完成；关键数值与 `4.4.4` 基线容差 `1e-4` 一致（IEEE_14 AC `totalLossMw=13.393272 ± 1e-4`）；同一任务结果 `sha256` 一致；零 Mock/Stub/伪造结果。
- **AC-22-6 错误优先级与开关保持**：提交顺序保持 `401`→`403`（角色）→`404` + `SIM-404-001`→`403` + `SIM-403-002`→`400` + `SIM-400-001/005`→`501` + `SIM-501-001`（仅开关关闭 overlay）→`503` + `SIM-503-001`→`429` + `SIM-429-001`→`202`；校验 `400` 先于 `503`/`429`，降级 `503` 先于 `429`，查询端点不返回 `429`；11 项开关与 `features` 5 字段维持 `4.4.4` 终值。
- **AC-22-7 累积零退化与边界红线**：UC-01~10 共 37 条 MF/AF 路径在集群版本全量复验，行为与 `4.4.4` 一致；`connectivity` 0-diff、`edgeruntime` 行为不变、core 无 `powsybl`、`productservices` 无数据库驱动/Groovy、无 `src/test/`；审计覆盖新增的网关切换、伸缩、缩容、幂等命中、跨节点撤权与降级事件且日志不含密钥。
## 3. 新增 UC-11 ~ UC-14 的 MF/AF 路径与验收归属

| UC | 路径 | 规格（可观测） | 覆盖 AC | 主责轨道 |
| --- | --- | --- | --- | --- |
| UC-11 统一网关与双核无状态接入 | MF | 经 28200 登录并访问根路径/`/api`/WS；请求分发至 webconsole×2 与 core×2；`X-SC-Upstream` 可观测；鉴权与租户过滤保持 | AC-19-1/2/3/5 | 集成（A） |
| UC-11 | AF1 | 单 webconsole 停止，根路径由另一切换返回 `200`；静态资源与导航一致 | AC-19-1/4 | 回归 A（B） |
| UC-11 | AF2 | core-1 停止，网关 ≤5 s 切换 core-2；已登录 JWT 仍有效；`X-SC-Upstream` 变为 core-2；无 5xx 风暴 | AC-19-3、AC-22-1 | 集成（A） |
| UC-11 | AF3 | 两 core 均不可用，网关返回 `503` + `SIM-503-001`，不泄露内部地址/令牌；主业务恢复后自动可用 | AC-19-1、AC-20-5 | 集成（A） |
| UC-11 | AF4 | 客户端伪造 `X-SC-Upstream`、`tenantId` 或角色字段被忽略/覆盖；无/篡改 JWT `401` + `SIM-401-001` | AC-19-2、AC-22-6 | 集成（A） |
| UC-12 服务发现、伸缩与任务分摊 | MF | `simulation-service` DNS 返回健康副本；同步调用选健康实例；Kafka 消费组按分区消费；真实潮流完成 | AC-20-1/3、AC-22-5 | 集成（A）+ PowSyBl（C） |
| UC-12 | AF1 | 2→3→2 伸缩：地址/成员/容量 24→36→24 收敛，任务 0 丢失、新任务成功率 100% | AC-20-2/3/6 | 回归 A（B） |
| UC-12 | AF2 | 单仿真副本停止/恢复：≤5 s 摘除与重新入组，存活副本接管未确认任务，无永久 `PENDING` | AC-20-1/3、AC-22-2 | 回归 A（B） |
| UC-12 | AF3 | 同步健康实例耗尽：快速失败 `503` + `SIM-503-001`（≤2 s），不写库不发消息；普通无键 POST 不自动重放 | AC-20-5、AC-22-1/2 | 集成（A） |
| UC-12 | AF4 | 伸缩/重平衡期重复投递：同 `taskId` 幂等，结果文件/告警/状态不重复 | AC-20-3、AC-22-2 | PowSyBl（C） |
| UC-13 共享状态与跨节点一致性 | MF | 跨 core 登录与请求；撤权/角色/租户变更共享；全局 Redis 原子限流；显式幂等；AOF 持久化；DB 事务 outbox | AC-21-1/2/3/4/5/6 | 集成（A） |
| UC-13 | AF1 | 任一节点撤销 `SIMULATION_ENGINEER` 后另一节点 ≤5 s 对全部仿真端点 `403` + `SIM-403-001`；跨租户 `403` + `SIM-403-002` | AC-21-2 | 集成（A）+ 回归 A（B） |
| UC-13 | AF2 | 同幂等键同载荷返回原响应/原 `taskId`；同键不同载荷 `409` + `SIM-409-001`；未带键相同请求不去重（各自新任务） | AC-21-4、AC-22-1 | 集成（A） |
| UC-13 | AF3 | Redis 不可用或原子操作失败：fail-closed `503` + `SIM-503-001`，不落库、不超额放行；AOF 恢复后状态可续 | AC-21-5/6、AC-22-4 | 集成（A） |
| UC-13 | AF4 | 跨节点并发提交/取消/重试竞争：计数精确、终态唯一、无丢失更新；无键请求不被代理去重 | AC-21-3/4、AC-22-4 | PowSyBl（C）+ 集成（A） |
| UC-14 集群容错、重试与全停降级 | MF | Core 切换、故障重试、重复交付幂等后任务完成真实潮流/N-1 且结果与基线一致 | AC-22-1/2/5 | PowSyBl（C）+ 集成（A） |
| UC-14 | AF1 | core-1 宕机：带幂等键重试只 1 个任务；无键新请求为独立任务；跨节点会话与查询持续可用 | AC-22-1、AC-21-1 | 集成（A） |
| UC-14 | AF2 | 全部仿真副本停止：`503` + `SIM-503-001` ≤2 s；无 DB/Kafka 侧效应；主业务 100% 正常；恢复 ≤30 s 自动入组 | AC-22-3、AC-22-7 | 回归 A（B） |
| UC-14 | AF3 | 容量饱和/队列满：受理端 `429` + `SIM-429-001`（无侧效应）；执行端 `QUEUE_FULL` 终态；60 s 超时 `TIMEOUT` + `SIM-408-001` | AC-21-3、AC-22-4/6 | 集成（A） |
| UC-14 | AF4 | 既有 UC-01~10 全量复验（含 19 错误码、400/503/429 顺序、11 开关、真实告警、SVG/取消/上传），零退化 | AC-22-6/7 | 三轨联合 |
## 4. 11 项能力开关冻结快照（`4.4.5` 与 `4.4.4` 一致，单一来源 `contracts/simulation-flags.defaults.env`）

| # | 配置项 | 冻结值 | # | 配置项 | 冻结值 |
| --- | --- | --- | --- | --- | --- |
| 1 | `SC_SIM_CUSTOM_MODEL_ENABLED` | `true` | 7 | `SC_SIM_ALERT_STUB` | `false` |
| 2 | `SC_SIM_ADJUSTMENTS_ENABLED` | `true` | 8 | `SC_SIM_RATE_LIMIT_ENABLED` | `true` |
| 3 | `SC_SIM_N1_ENABLED` | `true` | 9 | `SC_SIM_MAX_CONCURRENT` | `2`（每副本） |
| 4 | `SC_SIM_DIAGRAM_ENABLED` | `true` | 10 | `SC_SIM_QUEUE_CAPACITY` | `10`（每副本） |
| 5 | `SC_SIM_CANCEL_ENABLED` | `true` | 11 | `SC_SIM_TASK_TIMEOUT_SECONDS` | `60` |
| 6 | `SC_SIM_TIMEOUT_ENABLED` | `true` | — | `features` 5 布尔字段 | 全 `true`，不新增字段 |

## 5. Stage 2 三轨测试指引（先用例与红灯脚本，后 dev 实现；静态用例库不写执行状态）

| 轨道 / 写入边界 | 新 TC 起点 | Sprint 4 必测重点 | 红灯基线（`4.4.4`）可观测缺口 |
| --- | --- | --- | --- |
| 集成 `tester-int`：`tests/qa-suite/integration/`（`TC-CLINT-0001` 起） | `TC-CLINT-0001` | 网关 28200 与 `X-SC-Upstream`、无旁路、DNS 发现、同步健康选择、跨节点登录/撤权、Redis 全局限流、显式幂等/无键不去重、AOF、DB outbox、重复交付、全停 `503`、错误优先级、审计与日志脱敏 | 无 28200 网关、无双 core/唯一实例 ID 头、无 DNS N 副本伸缩、无 Redis AOF/原子限流与幂等、无跨节点撤权、无 2→3→2 与全停集群脚本 |
| 回归 A `tester-reg-a`：`tests/qa-suite/regression-sconnect/` 与 `tests/qa-suite/ec1/`（`TC-CLREG-0001` 起） | `TC-CLREG-0001` | `4.4.1~4.4.4` 累积零退化、EC1 集群化升级（网关/双 core/双 webconsole/伸缩/全停/切核）、2→3→2 演练、主业务与 `connectivity` 隔离、无共享目录、镜像 4.4.5 与干净环境复现 | EC1 为单 core/单网关旧拓扑，无网关 28200、无伸缩/切核/跨节点撤权断言，镜像仍 `4.4.4` |
| 回归 B `tester-reg-b`：`tests/qa-suite/regression-powsybl/`（`TC-CLSIM-0001` 起） | `TC-CLSIM-0001` | 2/3 副本与切核后 IEEE 14/30/118 AC/DC、N-1 40 故障数值基线（`1e-4`）、结果/图形 `sha256` 跨节点一致、重复投递不重复求解、并发/缩放性能与零 OOM、真实 PowSyBl 零 Mock | 无多副本/缩放下数值与哈希对照、无跨节点重复交付幂等样本、无 3 副本基线 |

补充：红灯脚本必须在 `4.4.4` 基线真实执行且 `exit != 0`，日志落 `reports/sprint4/red-light/`；静态 `test-cases-*.md` 不得写执行状态；每轮结果独立落 `reports/sprint4/test-runs/run-4.4.5-<round>.md`（模板 §2.5，含 TC ID/预期/实测/判定/日志/BUG ID）；固定闭环 `ba`→`tester-*`→`dev`→`scrum-master`→`tester-*`→`dev`→`scrum-master`，失败退回 `dev`。

## 6. Stage 3 纵向切片规划

| 切片 | PBI / UC | 实施要点 | 放行观测 |
| --- | --- | --- | --- |
| Slice 1 统一入口与双核 | PBI-19；UC-11 | Nginx 28200（根 LB→webconsole×2 80，`/api`+WS→core×2 28280），无仿真旁路，core 唯一实例 ID，`X-SC-Upstream` 注入与脱敏，Compose 基础编排，宿主脚本加载集群配置 | 28200 单入口可达；两 core 实例 ID 可观测；停 core-1 ≤5 s 切换；无令牌回传；既有接口回归一致 |
| Slice 2 发现、伸缩与分摊 | PBI-20；UC-12 | `simulation-service` N 副本经 Docker DNS 注册，同步调用选健康实例，Kafka 消费组分摊，2→3→2 宿主脚本，容量随副本数收敛，健康摘除/入组 | DNS 地址/消费组成员/容量随 2→3→2 收敛（24→36→24）；任务 0 丢失；各副本均有完成记录 |
| Slice 3 共享状态与原子一致性 | PBI-21；UC-13 | Redis AOF，跨节点会话/撤权/租户/权限，Redis 原子全局限流与显式幂等，任务+outbox DB 事务，无共享目录，Redis 故障 fail-closed | 跨 core 登录/撤权 ≤5 s 生效；2 副本在飞 24 第 25 个 `429` + `SIM-429-001`；同键单任务、无键不误去重；Redis 重启状态保留 |
| Slice 4 容错、降级与真实结果封板 | PBI-22；UC-14 | Core 切换与重试语义、重复交付幂等、全停 `503` 降级与恢复、并发正确性、真实潮流/N-1 数值、全量 UC-01~10 回归、安全/审计与镜像 `4.4.5` | 切核/重试/全停/伸缩演练全达标；真实结果与 `4.4.4` 基线一致；三轨回归零退化；无 Mock/Stub；证据落 `reports/sprint4/` |

## 7. 冻结自检与变更影响

- 自检：PBI-19~22 均含 Epic/优先级/UC/目标 Sprint/可验证 AC；UC-11~14 均写全 MF 与 AF1~AF4；端口（28200/80/28280/28193）、`X-SC-Upstream`、服务名 `simulation-service` 默认 2 副本、Redis AOF、禁止共享目录、显式幂等与无键不去重、错误优先级、11 开关快照、三轨 TC 起点均已写入；本文件无人工签表/审批栏位、未引用任何未执行测试结论。
- 变更影响：新增 `PBI-19~22`、`UC-11~14`、`AC-19-1~22-7`、`EPIC-05`；复验影响 `UC-01~10`（37 路径）、三轨全部既有 `TC-*` 与 EC1 集群化升级；不修改 `contracts/**` 与 `4.4.1~4.4.4` 基线文档；后续变更须回退 `ba` 更新本文件并标注影响 PBI/UC/TC 后通知 `scrum-master` 与三轨 `tester-*`。

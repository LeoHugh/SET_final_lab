# Sprint 4（4.4.5）轨道 A — 集成与安全静态测试用例库

> 范围：`tests/qa-suite/integration/`，TC 编号自 `TC-CLINT-0001` 起，与 Sprint 1~3 的 `TC-SIMINT-*` 全局唯一不重复。
> 来源契约：`docs/02-requirements/sprint4-backlog.md`（PBI-19~22，UC-11~14，AC-19-1~22-7）与 `docs/02-requirements/contracts/**`。
> 本文件为跨 Sprint 复用的静态用例库，仅描述前置条件、步骤与可观测断言，不含任何执行结论或瞬时状态。
> 配套执行器：`run-sprint4.sh`（`--fixtures-only` / `--topology <json>` / `--live`），夹具目录 `fixtures-sprint4/`。

## 1. 标准测试用例表（7 列）

| TC ID | 关联 UC / AC | 测试类型与方法 | 前置条件 | 测试步骤 / 输入 | 预期结果（可观测断言） | 优先级 |
| --- | --- | --- | --- | --- | --- | --- |
| TC-CLINT-0001 | UC-11.MF；UC-11.AF3；UC-01.MF；PBI-19；AC-19-1/2/5、AC-20-5 | 安全 / 等价类 + 错误信封边界 | 宿主导出 `docker compose config --format json`（白名单字段）；`SC_BASE_URL` 指向 `:28200`；`SC_TOKEN` 为 `SIMULATION_ENGINEER` JWT；全停演练时宿主机注入 `SC_FAULT_ALL_CORES_DOWN=1`（停止全部 core 容器）；故障注入条件：`docker stop <core 全部实例>` | 1) `bash run-sprint4.sh --topology <4.4.5-topology.json>` 校验 `gateway` 为唯一对外业务入口且仅其发布 `28200`，`core`/`webconsole`/`simulation-service` 无宿主发布端口；2) `bash run-sprint4.sh --live` 经网关请求 `GET /` 与 `GET /api/simulation/models/built-in`（携带 `X-Internal-Token` 哨兵头）；3) 在 `SC_FAULT_ALL_CORES_DOWN=1` 下提交 `POST /api/simulation/tasks`（夹具 `cross-core-probes.json` 合法载荷）并计时 | 拓扑：`services.gateway.ports` 含 published `28200`，且其他服务 `ports` 为空/不含宿主发布；`gateway` 镜像非 `:latest` 且属 `4.4.5`；live：根路径 `200`、`/api` 响应含 `X-SC-Upstream` 且响应头/体不含 `X-Internal-Token`、`Bearer eyJ` 或 Cookie；全停时合法提交返回 `503` 且 `simulationErrorCode=SIM-503-001`、墙钟 ≤2 s、响应体不含内网地址或令牌 | P0 |
| TC-CLINT-0002 | UC-11.MF；UC-11.AF2；UC-11.AF4；PBI-19；AC-19-2/3 | 功能 / 并发轮询（双 core 无状态） | 集群 `4.4.5` 已启动并经 `:28200` 暴露；`SC_TOKEN` 有效；宿主机故障注入条件：`docker stop <core-1 实例>`（单独手工演练步骤，live 轮询阶段验证双实例可观测） | 1) 连续 ≥20 次 `GET /api/simulation/models/built-in` 携带 `SC_TOKEN`，每次记录响应头 `X-SC-Upstream`；2) 其中 1 次在请求头伪造 `X-SC-Upstream: forged-node`；3) 统计 `X-SC-Upstream` 去重集合与伪造值命中情况 | 20 次请求全部 `200`；`X-SC-Upstream` 去重集合 ≥2（两个不同 core 实例 ID）；客户端伪造值在响应头中被覆盖（响应值 != `forged-node`）；响应中无 JWT/Cookie/内部令牌字段；停止 core-1 后 ≤5 s 内新请求由 core-2 承接且已登录 JWT 持续可用 | P0 |
| TC-CLINT-0003 | UC-12.MF；UC-13.MF；UC-11.AF1；UC-01.MF；PBI-20；PBI-21；AC-19-4、AC-20-1、AC-21-5、AC-22-7 | 功能 / 拓扑与共享状态等价类 | 宿主导出 `4.4.5` Compose JSON；`sim-redis` 使用 `--appendonly yes`（或 `REDIS_APPENDONLY=yes`）；手工/故障注入条件：`docker restart sim-redis` 验证 AOF 后状态保留由宿主在 Stage 4 演练执行 | 1) `bash run-sprint4.sh --topology <4.4.5-topology.json>`；2) 检查存在单服务名 `simulation-service` 且 `deploy.replicas=2`，不再存在 `simulation-service-1/-2` 分服务；3) 检查 `deploy.replicas`：`core=2`、`webconsole=2`；4) 检查 `simulation-service` 环境/命令无 PostgreSQL/Cassandra/Groovy 依赖线索；5) 检查 `core`/`webconsole`/`simulation-service` 无 `type=bind` 共享宿主目录卷 | 拓扑校验全部断言成立；`simulation-service` 副本数默认 `2`；`sim-redis` 存在且 AOF 生效（命令含 `appendonly yes` 或 `REDIS_APPENDONLY=yes`）；应用服务卷列表无 `bind` 共享业务目录；四个应用服务镜像 Tag 均为 `4.4.5` 且全拓扑无 `:latest`；`sim-redis` 镜像 Tag 固定且非 `latest` | P0 |
| TC-CLINT-0004 | UC-11.AF2；UC-11.AF4；UC-01.AF2；UC-13.MF；PBI-19；PBI-21；AC-21-1、AC-22-6 | 安全 / 越权与令牌篡改（等价类） | 集群 `4.4.5` 经 `:28200` 可达；`SC_TOKEN` 有效；手工/故障注入条件：两 core 均可被网关轮询到（≥20 次请求观测到 2 个实例 ID） | 1) 使用 `SC_TOKEN` 连续请求直至观察到 2 个不同 `X-SC-Upstream`，两实例均断言 `200`；2) 用 `SC_TOKEN` 末位篡改的伪造 JWT 请求 `GET /api/simulation/tasks`；3) 不带 `Authorization` 请求同一端点 | 同一 JWT 在两个 core 实例均返回 `200`（跨节点会话有效）；篡改 JWT 返回 `401` 且 `simulationErrorCode=SIM-401-001`；缺失令牌返回 `401` 且 `simulationErrorCode=SIM-401-001`；响应体不回显令牌字符串 | P0 |
| TC-CLINT-0005 | UC-13.AF1；UC-01.AF1；UC-01.AF3；UC-08.AF2；PBI-21；AC-21-2 | 安全 / 权限与租户隔离（Pairwise：角色 × 租户 × 节点） | `SC_ADMIN_TOKEN`（`SYS_ADMIN`）、`SC_TOKEN`（`SIMULATION_ENGINEER`）、`SC_CUSTOMER_TOKEN`（`CUSTOMER_USER`）、`SC_TENANT_B_TOKEN`（另一租户工程师）、`SC_ENG_USER_ID`、`SC_CROSS_TENANT_TASK_ID`；故障/手工注入条件：经 `SC_REVOKE_PATH` 撤销 `SC_ENG_USER_ID` 角色后在 ≤5 s 内轮询两 core，再经 `SC_GRANT_PATH` 恢复角色 | 1) `CUSTOMER_USER` 请求 `GET /api/simulation/tasks`；2) 租户 B 令牌请求 `GET /api/simulation/tasks/{SC_CROSS_TENANT_TASK_ID}`；3) 管理员撤销 `SIMULATION_ENGINEER` 后连续请求直至观察到两 core 实例，逐次记录状态码与 `simulationErrorCode`；4) 调用恢复授权接口还原角色并核对恢复结果 | 步骤 1 导航/接口均无仿真入口且直调返回 `403` + `SIM-403-001`；步骤 2 返回 `403` + `SIM-403-002` 且响应体不包含任务名称/状态/模型信息（不泄露存在性）；步骤 3 两 core 均在 ≤5 s 内返回 `403` + `SIM-403-001`；步骤 4 恢复后 `SC_TOKEN` 提交接口不再返回 `403` | P0 |
| TC-CLINT-0006 | UC-13.MF；UC-13.AF3；UC-14.AF3；UC-09.AF1；PBI-21；PBI-22；AC-21-3、AC-22-4/6 | 性能 / 并发压力与 6N+1 容量边界 | `SC_TOKEN`、`SC_MODEL_ID`（合法 UUID 模型）；`SC_SIM_REPLICAS`（默认 2）；`SC_RATE_LIMIT_PROBE_REQUESTS`（默认 100）；手工/故障注入条件：`docker stop sim-redis` 或断网验证 fail-closed 503 由宿主在 Stage 4 执行；3 副本阶段由宿主执行 `2→3` 伸缩 | 1) 以 100 个近同时请求并发 `POST /api/simulation/tasks`（各自独立无幂等键、唯一 name，夹具 `cross-core-probes.json` 模板）；2) 统计 `202` 受理数、`429` 拒绝数、其他状态码数量；3) 校验每个 `429` 响应 `simulationErrorCode=SIM-429-001`；4) 轮询已受理任务至终态后等待 ≤1 s 再提交 1 个合法新任务；5) 可选步骤按宿主注入的 `SC_EXPECTED_CAPACITY`（2 副本 24、3 副本 36）核对上限 | 受理数 `202` ≤ 容量（默认 `SC_SIM_REPLICAS × 12`，2 副本为 24，3 副本为 36）且 ≥1；拒绝全部为 `429` + `SIM-429-001`；无其他 5xx/超时伪成功；受理数 + 拒绝数 = 发出请求数；已受理任务全部到达唯一终态且 `progressPercent` 单调不超过 100；终态释放后 ≤1 s 新合法提交返回 `202`；并发期间无负计数 | P0 |
| TC-CLINT-0007 | UC-13.AF2；UC-14.AF1；UC-04.AF1；PBI-21；PBI-22；AC-21-4、AC-22-1/6 | 功能 / 幂等与错误优先级（等价类 + Pairwise） | `SC_TOKEN` 与 `SC_MODEL_ID` 有效；同键不同载荷对照夹具 `cross-core-probes.json`；手工/故障注入条件：`docker stop <core-1>` 后重试带幂等键提交由宿主在 Stage 4 执行 | 1) 并发 5 次携带相同 `Idempotency-Key` 与相同合法载荷提交 `POST /api/simulation/tasks`；2) 同键提交不同载荷（name 变更）；3) 不带幂等键连续提交 10 次相同载荷；4) 无令牌请求、不存在 `taskId` 的查询、非法参数（`maxIterations=0`）提交、合法提交依次执行并记录状态码与 `simulationErrorCode` | 步骤 1 全部返回 `202` 且 `id` 去重后仅 1 个 `taskId`（仅 1 条任务/1 条 Kafka 消息）；步骤 2 返回 `409` + `SIM-409-001`；步骤 3 的 10 次返回 `202` 且生成 10 个互不相同 `taskId`（未带键不去重）；步骤 4 依次为 `401` + `SIM-401-001`、`404` + `SIM-404-001`、`400` + `SIM-400-001`（校验先于限流/降级，不得为 `429`/`503`）、`202`；同键重试与切核后任务数仅 1 | P0 |

## 2. UC (MF/AF) × TC 覆盖追溯矩阵（轨道 A 所辖路径）

| UC | 路径 | 验收要点摘要 | 覆盖 TC ID | 覆盖状态 | 备注 / 缺陷 |
| --- | --- | --- | --- | --- | --- |
| UC-11 | MF | 经 28200 单入口登录并访问根路径、`/api`、WS；请求分发至 webconsole×2 与 core×2；`X-SC-Upstream` 可观测且脱敏 | TC-CLINT-0001, TC-CLINT-0002, TC-CLINT-0003 | Covered | 拓扑 + live 轮询；主责轨道 A |
| UC-11 | AF1 | 单 webconsole 停止，根路径由另一切换返回 200；静态资源与导航一致 | TC-CLINT-0003 | Covered | 故障注入条件：宿主 `docker stop <webconsole 单实例>`；本轨校验 `webconsole.deploy.replicas=2` 与网关拓扑，端到端切换由回归 A 联合演练 |
| UC-11 | AF2 | core-1 停止，网关 ≤5 s 切换 core-2；已登录 JWT 仍有效；`X-SC-Upstream` 变为 core-2；无 5xx 风暴 | TC-CLINT-0002, TC-CLINT-0004 | Covered | 故障注入条件：`docker stop <core-1 实例>`，宿主编排器在 Stage 4 执行并归档日志 |
| UC-11 | AF3 | 两 core 均不可用，网关返回 503 + `SIM-503-001`，不泄露内部地址/令牌；恢复后自动可用 | TC-CLINT-0001 | Covered | 故障注入条件：`docker stop <core 全部实例>` 并注入 `SC_FAULT_ALL_CORES_DOWN=1`；恢复由宿主重启后复测 `/` 200 |
| UC-11 | AF4 | 客户端伪造 `X-SC-Upstream`、`tenantId` 或角色字段被忽略/覆盖；无/篡改 JWT 返回 401 + `SIM-401-001` | TC-CLINT-0002, TC-CLINT-0004 | Covered | 哨兵头 `forged-node` 与篡改 JWT 由 live 自动构造 |
| UC-12 | MF | `simulation-service` DNS 返回健康副本；同步调用选健康实例；Kafka 消费组分摊；真实潮流完成 | TC-CLINT-0003 | Covered | 本轨覆盖 Compose 单服务名 + `deploy.replicas=2` 拓扑契约；DNS/消费组运行态与真实求解由回归 A / 回归 B 联合验证 |
| UC-12 | AF1 | 2→3→2 伸缩：地址/成员/容量 24→36→24 收敛，任务 0 丢失、新任务成功率 100% | TC-CLINT-0006 | Covered | 手工条件：宿主执行 `2→3→2` 伸缩脚本；本轨校验容量 24/36 与 429 上限；端到端伸缩由回归 A 执行 |
| UC-12 | AF2 | 单仿真副本停止/恢复：≤5 s 摘除与重新入组，存活副本接管未确认任务，无永久 PENDING | TC-CLINT-0003, TC-CLINT-0006 | Covered | 故障注入条件：`docker stop <simulation-service 单副本>`，恢复后核对容量与受理恢复；端到端由回归 A 执行 |
| UC-12 | AF3 | 同步健康实例耗尽：快速失败 503 + `SIM-503-001`（≤2 s），不写库不发消息；普通无键 POST 不自动重放 | TC-CLINT-0001, TC-CLINT-0007 | Covered | 故障注入条件：停止全部 `simulation-service` 副本；本轨校验 503 错误信封与无键请求语义 |
| UC-13 | MF | 跨 core 登录与请求；撤权/角色/租户变更共享；全局 Redis 原子限流；显式幂等；AOF 持久化；DB 事务 outbox | TC-CLINT-0003, TC-CLINT-0004, TC-CLINT-0006, TC-CLINT-0007 | Covered | 拓扑校验 `sim-redis` AOF 与 `appendonly yes`；outbox/DB 事务由宿主注入库核对 |
| UC-13 | AF1 | 任一节点撤销 `SIMULATION_ENGINEER` 后另一节点 ≤5 s 对全部仿真端点 403 + `SIM-403-001`；跨租户 403 + `SIM-403-002` | TC-CLINT-0005 | Covered | 手工/自动化条件：管理员撤销后恢复角色，全程轮询两 core 实例 |
| UC-13 | AF2 | 同幂等键同载荷返回原响应/原 taskId；同键不同载荷 409 + `SIM-409-001`；未带键相同请求不去重 | TC-CLINT-0007 | Covered | 并发同键 5 次 + 无键 10 次对照 |
| UC-13 | AF3 | Redis 不可用或原子操作失败：fail-closed 503 + `SIM-503-001`，不落库、不超额放行；AOF 恢复后状态可续 | TC-CLINT-0003, TC-CLINT-0006 | Covered | 故障注入条件：宿主 `docker stop sim-redis` 及 `docker restart sim-redis`；本轨校验 AOF 配置与限额上限，故障时 503 由宿主 Stage 4 演练归档 |
| UC-13 | AF4 | 跨节点并发提交/取消/重试竞争：计数精确、终态唯一、无丢失更新；无键请求不被代理去重 | TC-CLINT-0006, TC-CLINT-0007 | Covered | 本轨承担并发提交无线程竞争断言；取消竞争与重算由回归 B 联合执行 |
| UC-14 | MF | Core 切换、故障重试、重复交付幂等后任务完成真实潮流/N-1 且结果与基线一致 | TC-CLINT-0002, TC-CLINT-0004, TC-CLINT-0007 | Covered | 本轨校验切核后会话、上游头与幂等单任务；真实潮流数值由回归 B 执行 |
| UC-14 | AF1 | core-1 宕机：带幂等键重试只 1 个任务；无键新请求为独立任务；跨节点会话与查询持续可用 | TC-CLINT-0004, TC-CLINT-0007 | Covered | 手工条件：`docker stop <core-1>` 后重试带键提交；本轨提供幂等与无键语义断言，切换动作由宿主注入 |
| UC-14 | AF2 | 全部仿真副本停止：503 + `SIM-503-001` ≤2 s；无 DB/Kafka 侧效应；主业务 100% 正常；恢复 ≤30 s 自动入组 | TC-CLINT-0001, TC-CLINT-0003 | Covered | 故障注入条件：停止全部 `simulation-service` 与后续恢复；主业务与 connectivity 隔离由回归 A 联合验证 |
| UC-14 | AF3 | 容量饱和/队列满：受理端 429 + `SIM-429-001`（无侧效应）；执行端 `QUEUE_FULL` 终态；60 s 超时 `TIMEOUT` + `SIM-408-001` | TC-CLINT-0006, TC-CLINT-0007 | Covered | 压测提交 100 并发请求；超时/队列终态由回归 B 联合验证 |
| UC-14 | AF4 | 既有 UC-01~10 全量复验（含 19 错误码、400/503/429 顺序、11 开关、真实告警、SVG/取消/上传），零退化 | TC-CLINT-0001, TC-CLINT-0004, TC-CLINT-0005, TC-CLINT-0007 | Covered | 本轨覆盖 401/403/404/400/429/503 顺序与开关默认拓扑，其余路径由三轨联合回归（Sprint 1~3 用例库）执行 |

### 2.1 追溯统计

- 本轨静态用例共 7 条：`TC-CLINT-0001` ~ `TC-CLINT-0007`，编号连续且与 Sprint 1~3 `TC-SIMINT-*` 全局唯一。
- 覆盖路径：UC-11（MF/AF1~AF4）、UC-12（MF/AF1~AF3）、UC-13（MF/AF1~AF4）、UC-14（MF/AF1~AF4），共 16 条路径行；每条路径至少回链 1 条 TC，无空缺行。
- 设计方法：等价类划分（角色/租户/令牌/状态码）、6N+1 并发容量边界（2 副本容量 24 与 3 副本 36 的 `capacity-1/capacity/capacity+1` 梯度）、Pairwise（角色 × 租户 × core 节点）。

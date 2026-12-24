# Sprint 3（4.4.4）运维聚合、角色治理端点与指标标签登记表

> 依据：`docs/02-requirements/sprint3-backlog.md` §0 约束 5、`AC-13-7`、`AC-13-8`、`AC-14-1`、`AC-15-10`。

## 1. 运维与角色治理 REST 端点（`/api/admin/**`）

| 端点 | 方法 | 允许角色 | 越权错误码 | 说明 |
| --- | --- | --- | --- | --- |
| `/api/admin/simulation/ops`（别名 `/api/admin/simulation/metrics`） | `GET` | `TENANT_ADMIN`、`SYS_ADMIN` | 非管理角色 `403 SIM-403-001`；未登录 `401 SIM-401-001` | 逐副本返回 `simulation-service-1/2` 的 `status`、`kluStatus`、`activeThreads`、`queuedTasks`、`p95DurationMs`（最近 50 终态样本）、`heapUsedBytes`/`heapMaxBytes`、`stale` 及集群 `inFlight`/`capacity`/`degraded` |
| `/api/admin/simulation/audit` | `GET` | `TENANT_ADMIN`（本租户）、`SYS_ADMIN`（全租户） | `403 SIM-403-001` / `401 SIM-401-001` | 返回角色治理、限流 429、降级 503、任务提交/取消结构化审计记录 |
| `/api/admin/users/{userId}/roles/SIMULATION_ENGINEER` | `POST` | `TENANT_ADMIN`（本租户）、`SYS_ADMIN` | 非管理 `403 SIM-403-001`；跨租户 `403 SIM-403-002`（不泄露存在性） | 授予 `SIMULATION_ENGINEER` 角色并写治理审计 |
| `/api/admin/users/{userId}/roles/SIMULATION_ENGINEER` | `DELETE` | `TENANT_ADMIN`（本租户）、`SYS_ADMIN` | 非管理 `403 SIM-403-001`；跨租户 `403 SIM-403-002` | 立即撤销 `SIMULATION_ENGINEER`（幂等），旧 JWT 下一请求即刻返回 `403 SIM-403-001` |
| `/api/admin/users/{userId}/tenant` | `PUT` | `SYS_ADMIN` | `TENANT_ADMIN` 跨租户 `403 SIM-403-002`；非管理 `403 SIM-403-001` | 调整用户租户归属并写治理审计 |

## 2. Prometheus 指标族与标签映射（每副本 `GET /actuator/prometheus`）

| 指标族名 | 关键标签 | 量纲 | 说明 |
| --- | --- | --- | --- |
| `jvm_memory_used_bytes` | `area="heap"` | 字节（bytes） | Spring Boot / Micrometer 标准 JVM 堆内存占用 |
| `jvm_memory_max_bytes` | `area="heap"` | 字节（bytes） | JVM 堆内存上限 |
| `executor_active_threads` | `name="simulation-solver"` | 线程数（`≤ SC_SIM_MAX_CONCURRENT`） | 有界求解线程池当前活跃线程数 |
| `executor_queued_tasks` | `name="simulation-solver"` | 任务数（`≤ SC_SIM_QUEUE_CAPACITY`） | 有界阻塞队列当前排队任务数 |

## 3. 生效并发与容量换算口径（4.4.4）

- `SC_SIM_RATE_LIMIT_ENABLED=true`、`SC_SIM_MAX_CONCURRENT=2`（范围 `[1,8]`）、`SC_SIM_QUEUE_CAPACITY=10`（范围 `[1,50]`）、`SC_SIM_TASK_TIMEOUT_SECONDS=60`（范围 `[1,3600]`）。
- 双副本存活总容量 = `2 × (2 + 10) = 24`；单副本存活收敛容量 = `1 × (2 + 10) = 12`；全副本不可用触发 `503 SIM-503-001` 快速降级。

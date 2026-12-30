# Sprint 2（4.4.3）Stage 2 测试先行 — 轨道 B（tester-reg-a）用例与追溯矩阵

> 归属：`tester-reg-a`；落盘目录：`tests/qa-suite/regression-sconnect/` 与 `tests/qa-suite/ec1/`。
> 输入依据：`docs/02-requirements/sprint2-backlog.md` §0、§3、§4.1、§4.3、§4.6、§5；`templates/交付与度量模板集.md` 第 1/2 节；`docs/03-process/流程与配置管理手册.md` 表 2。
> 版本基线：`sconnect-4.4.2` → `sconnect-4.4.3`；契约基线 `v1.0`（未修改任何冻结契约与 Sprint 1 既有资产）。
> **静态测试用例库声明（1:N 复用规范）**：本文件为可跨 Sprint 与多轮回归复用的静态测试用例库，**不承载任何瞬时执行状态或测试结果**；各版本、各轮次的执行结果与缺陷追溯请统一查阅 `reports/sprint{1,2,3}/test-runs/`。
> 断言口径：状态码精确；枚举值闭合；错误码使用冻结 `SIM-xxx-xxx` 串；浮点数值使用 `abs(actual - expected) <= 1e-4` 或相对容差 `1e-4`（§4.4）；整数字段精确相等；禁止对 JSON 做字符串化精确比对。
> 编号连续性：Sprint 1 已用 `TC-REGA-001 ~ TC-REGA-031` 与 `TC-EC1-001 ~ TC-EC1-017`，本文件从 `TC-REGA-032` 与 `TC-EC1-018` 起连续编号，无重号。

## 第 1 节 7 列标准测试用例表

### 1.1 累积零退化回归（B-S2-1 ~ B-S2-6：`TC-REGA-032 ~ TC-REGA-057`）

| TC ID | 关联 UC / AC | 测试类型与方法 | 前置条件 | 测试步骤 / 输入 | 预期结果（可观测断言） | 优先级 |
| --- | --- | --- | --- | --- | --- | --- |
| TC-REGA-032 | UC-01 MF；PBI-06（B-S2-1） | 回归 / 等价类 | `4.4.3` 单机 Docker 已启动；种子租户、系统管理员与普通用户账号存在 | 1) 执行 `bash tests/qa-suite/regression-sconnect/run.sh --group B-1`；2) 执行 `run.sh --group B-2`；3) 记录两次退出码 | 认证与账号（登录、JWT、三角色、错误口令、管理侧账号查询）与设备/HTTP 遥测 `temperature=42` 回读、时序窗口查询与 `4.4.1` 一致，两次命令退出码均为 `0` | P0 |
| TC-REGA-033 | UC-01 MF；PBI-06（B-S2-1） | 回归 / 只读保护 | `deliverable/connectivity/` 只读挂载；协议传输已启动 | 1) 执行 `run.sh --group B-3`；2) 计算 `deliverable/connectivity` 文件树 SHA-256；3) 与基线文件 `REGA_CONNECTIVITY_BASELINE` 比对 | HTTP、MQTT、CoAP、LwM2M、SNMP 监听与 `4.4.1` 一致；文件树摘要与基线逐字相同，`connectivity/` 无修改；命令退出码 `0` | P0 |
| TC-REGA-034 | UC-01 MF、UC-07 MF（原规则链与告警）；PBI-06（B-S2-1） | 回归 / 功能 | `4.4.3` 服务已启动；租户令牌可获取 | 1) 执行 `run.sh --group B-4`；2) 执行 `run.sh --group B-5` | 规则链、平台告警、告警规则/计算字段列表均 HTTP `200` 且含 `data`；`webconsole` 前门、健康端点、`/api` 代理、看板列表与 `/api/ws` 握手 `101` 与 `4.4.1` 一致；两次命令退出码 `0` | P0 |
| TC-REGA-035 | UC-01 MF；PBI-06（B-S2-1） | 回归 / 健康 | 边缘与后台服务已启动 | 1) 执行 `run.sh --group B-6`；2) 执行 `run.sh --group B-8` | `edgeruntime`、`integration-executor`、`report`、`core` 健康端点 HTTP `200`；Swagger UI HTTP `200`；`script/xcontainers.sh` 含 `smoke)` 入口且语法检查退出码 `0`；行为与 `4.4.1` 一致 | P1 |
| TC-REGA-036 | UC-01 MF（数据基线）；PBI-06（B-S2-1） | 回归 / 边界与幂等 | `psql` 可用；`REGA_MIGRATE_CMD` 已注入 `4.4.3` 迁移命令 | 1) 执行 `run.sh --group B-7`；2) 核对表数量、四张核心表存在性、迁移连续两次退出码与种子计数 | 公共表数量 `>= 109`；`device`/`tenant`/`alarm`/`rule_chain` 四表存在；迁移两次退出码均为 `0`；`tenant` 计数 `>= 1`；命令退出码 `0` | P0 |
| TC-REGA-037 | UC-01 MF；PBI-07（B-S2-2） | 回归 / 认证与角色 | 已建 `SIMULATION_ENGINEER` 账号（`REGA_SIM_USER`，默认 `sim@sconnect.org`） | 1) `POST $REGA_S2_CORE_URL/api/auth/login` 提交仿真工程师账号；2) Base64URL 解码 JWT payload | HTTP `200` 且返回三段式 JWT；JWT payload 含 `SIMULATION_ENGINEER` 角色串；`/api/auth/user` 返回 `200` | P0 |
| TC-REGA-038 | UC-03 MF（内置算例）；PBI-06（B-S2-2） | 回归 / 契约枚举 | 已取得 `SIMULATION_ENGINEER` 令牌 | 1) `GET $REGA_S2_CORE_URL/api/simulation/models/built-in` | HTTP `200`；列表含 `IEEE_14`、`IEEE_30`、`IEEE_118` 且 `busCount` 分别为 `14`、`30`、`118`；`format` 为 `XIIDM` | P0 |
| TC-REGA-039 | UC-03 MF（内置实例化）；PBI-06（B-S2-2） | 回归 / 状态码 | 已取得 `SIMULATION_ENGINEER` 令牌 | 1) `POST /api/simulation/models/built-in/IEEE_14/instantiate` | HTTP `201`；`sourceType` 为 `BUILT_IN`、`builtInCase` 为 `IEEE_14`、`id` 为合法 UUID | P0 |
| TC-REGA-040 | UC-02 MF、UC-04 MF；PBI-06（B-S2-2） | 回归 / 状态机与数值 | 已实例化 `IEEE_14` 模型得 `modelId`；`SIMULATION_ENGINEER` 令牌可用 | 1) `POST /api/simulation/tasks` 提交 `LOAD_FLOW` 与 `parameters.mode=AC`；2) 每 1s 轮询任务至终态（上限 60s）；3) `GET .../result` | 提交 HTTP `202`；终态 `SUCCEEDED` 且 `progressPercent=100`；结果 `loadFlow.summary.totalLossMw` 与 `13.393272` 差值绝对值 `<= 1e-4` 或相对容差 `<= 1e-4`，`busCount=14`、`branchCount=20` | P0 |
| TC-REGA-041 | UC-02 MF、UC-04 MF；PBI-06（B-S2-2） | 回归 / DC 模式 | 已实例化 `IEEE_14` 模型；`SIMULATION_ENGINEER` 令牌可用 | 1) 提交 `LOAD_FLOW` 且 `parameters.mode=DC`；2) 轮询至终态；3) `GET .../result` | 提交 HTTP `202`；终态 `SUCCEEDED`；结果 `loadFlow.mode=DC`、`loadFlow.converged=true`、`summary.busCount=14`、`branchCount=20` | P1 |
| TC-REGA-042 | UC-07 MF（历史任务）；PBI-06（B-S2-2） | 回归 / 分页 | 已存在至少 1 个历史任务；`SIMULATION_ENGINEER` 令牌可用 | 1) `GET /api/simulation/tasks?page=0&size=5` | HTTP `200`；响应为分页结构，含 `items`（或 `data`）数组与 `total`（或 `totalElements`）整数 | P1 |
| TC-REGA-043 | UC-07 MF（进度追踪）；PBI-06（B-S2-2） | 回归 / 协议握手 | `core` 已启动，`/api/ws` 可达 | 1) `curl --http1.1` 向 `$REGA_S2_CORE_URL/api/ws` 发送 `Upgrade: websocket` 握手头；2) 校验任务详情 REST 状态字段存在 | 握手返回状态码 `101`（原 WS 通道与仿真状态推送通道就绪）；任务详情 `status` 字段为合法枚举值 | P1 |
| TC-REGA-044 | UC-01 AF1；PBI-06（B-S2-2） | 回归 / 安全越权 | 已建 `CUSTOMER_USER` 账号（默认 `customer@sconnect.org`） | 1) 以普通用户登录得令牌；2) `GET /api/simulation/models/built-in` 与 `GET /api/simulation/tasks` | 两个请求均 HTTP `403` 且响应 `simulationErrorCode=SIM-403-001` | P0 |
| TC-REGA-045 | UC-01 AF3、UC-08 AF2；PBI-06（B-S2-2） | 回归 / 跨租户 | 已自动初始化第二租户 `tenant-b` 及其 `SIMULATION_ENGINEER` 账号（`REGA_TENANT_B_USER`/`REGA_TENANT_B_PASS`） | 1) 以 `tenant-b` 令牌访问本租户任务的 `GET /api/simulation/tasks/{taskId}`、结果与图形端点 | 统一 HTTP `403` 且 `simulationErrorCode=SIM-403-002`（不泄露资源存在性）；本租户访问仍 `200` | P0 |
| TC-REGA-046 | UC-01 AF2；PBI-06（B-S2-2） | 回归 / 异常鉴权 | `core` 已启动 | 1) 以合法 JWT 末尾追加 1 字符构造篡改令牌；2) 携带该令牌 `GET /api/simulation/tasks`；3) 以无 `Authorization` 请求同一端点 | 篡改令牌与无令牌请求均 HTTP `401` 且 `simulationErrorCode=SIM-401-001` | P0 |
| TC-REGA-047 | UC-08 MF；PBI-06（B-S2-2） | 回归 / 角色治理 | `TENANT_ADMIN`、`SYS_ADMIN`、`CUSTOMER_USER` 与 `SIMULATION_ENGINEER` 账号可用 | 1) 分别以四角色请求 `/api/simulation/models/built-in`；2) 记录状态码与错误码 | `SIMULATION_ENGINEER`、`TENANT_ADMIN`、`SYS_ADMIN` 按契约允许（`200` 或契约允许集合）；`CUSTOMER_USER` 恒为 `403` 且 `SIM-403-001`；角色枚举无新增变体 | P1 |
| TC-REGA-048 | UC-01 MF、UC-02 MF；PBI-06（B-S2-3） | 回归 / 累积全量 | `4.4.3` 服务已启动；`REGA_MIGRATE_CMD` 已注入；三套基线账号可用 | 1) 执行 `bash tests/qa-suite/regression-sconnect/run.sh` 全量组；2) 执行 `run-sprint2.sh --group B-S2-2` 仿真基线组；3) 汇总失败数 | `4.4.1` 原功能回归与 `4.4.2` 仿真基线在 `4.4.3` 上全量执行通过率 `100%`（失败数 `= 0`），两条命令退出码均为 `0` | P0 |
| TC-REGA-049 | UC-01 MF；PBI-06（B-S2-3） | 回归 / 证据归档 | 已完成 TC-REGA-048 全量执行 | 1) 检查日志目录 `${TMPDIR:-/tmp}/rega-s2-logs` 与 `rega-logs`；2) 核对退出码记录与 `deliverable/connectivity` 基线哈希文件 | 日志文件存在且非空；退出码记录均为 `0`；连接层基线哈希文件存在且可复算；当前日志 `[FAIL]` 计数为 `0` | P1 |
| TC-REGA-050 | UC-02 MF；PBI-06（B-S2-4） | 回归 / EC1 冒烟重复性 | `4.4.3` 单机 Docker 已就绪；`ec1/smoke.sh` 完整模式可运行 | 1) 连续 3 次执行 `bash tests/qa-suite/ec1/smoke.sh`；2) 记录每次退出码 | 连续 3 次均 `exit 0`；任一失败即记录失败项并判该用例失败 | P0 |
| TC-REGA-051 | UC-02 MF；PBI-06（B-S2-4） | 回归 / 性能 | 同 TC-REGA-050 | 1) 记录 `smoke.sh` 每次起止时间；2) 计算 wall-clock | 3 次执行每次 wall-clock 均 `<= 180s` | P1 |
| TC-REGA-052 | UC-01 MF（边缘）；PBI-06（B-S2-5） | 回归 / 容器状态 | `docker compose -f script/deploy/compose.yml up -d` 已执行；Docker daemon 可达 | 1) `docker inspect` 容器 `sconnect-edge-1`；2) 读取 `State.Status` 与健康状态 | 容器 `sconnect-edge-1` 存在且 `State.Status=running`（若定义健康检查则为 `healthy`） | P0 |
| TC-REGA-053 | UC-01 MF（边缘独立库）；PBI-06（B-S2-5） | 回归 / 数据初始化 | `psql` 可用；边缘独立库 `sconnect_edge` 可由 `REGA_PG_*` 连接 | 1) 连接 `sconnect_edge` 查询 `information_schema.tables` 中 `public` 表数量；2) 查询 `to_regclass('public.queue')`；3) 检查 `ec1/smoke.sh` 含边缘健康断言 | 表数量 `>= 1` 且 `public.queue` 存在（Sprint 0 的 `relation "queue" does not exist` 已消除）；边缘健康端点 HTTP `200` | P1 |
| TC-REGA-054 | UC-07 MF（原告警与规则链）；PBI-11（B-S2-6） | 回归 / 隔离 | `SC_SIM_ALERT_STUB=false` 部署；租户令牌可用 | 1) `GET /api/ruleChains?pageSize=5&page=0`；2) `GET /api/alarms?pageSize=5&page=0`；3) `GET /api/calculatedFields?pageSize=5&page=0` | 三个端点均 HTTP `200` 且含 `data` 数组；原告警链路在 `SC_SIM_ALERT_STUB=false` 下可用 | P0 |
| TC-REGA-055 | UC-07 MF（原告警链路与仿真告警隔离）；PBI-11（B-S2-6） | 回归 / 隔离对照 | 已实例化 `IEEE_14`；`SIMULATION_ENGINEER` 令牌可用 | 1) 记录当前 `/api/alarms` 告警 ID 集合；2) 提交 `branchLoadingLimitPercent=50.0` 的 `LOAD_FLOW` 越限任务至终态；3) 对比任务前后告警集合与原设备告警记录 | 新增告警条数等于结果 `violations` 长度且 `> 0`；新增告警均关联仿真 `taskId`/`violationId`；原设备告警记录条数与字段未被修改或串扰 | P0 |
| TC-REGA-056 | UC-07 MF（原告警链路）；PBI-11（B-S2-6） | 回归 / 只读复用场景 | `script/deploy/scenarios.py` 只读可用；`4.4.3` 服务已启动 | 1) 设置 `CORE_URL` 与 `HTTP_TRANSPORT_URL` 后执行 `python3 script/deploy/scenarios.py alarm` | 场景命令退出码 `0`，输出 `all checks passed`；原告警规则创建、触发、确认、指派、评论与清除链路 100% 通过 | P0 |
| TC-REGA-057 | UC-07 MF（真实告警）；PBI-11（B-S2-6） | 回归 / 非 Mock 证据 | `SC_SIM_ALERT_STUB=false` 部署；已提交越限任务 | 1) 查询平台告警并定位新增仿真来源记录；2) 核对 `taskId`、`violationId`、`severity` 与结果 `violations` 逐条对应；3) 检查结构化日志无 Mock 告警落点 | 平台告警表存在仿真来源记录且条数等于 `violations` 长度；`severity` 与 `Violation.severity` 同名映射逐条一致；Mock 路径不作为告警落点 | P0 |

### 1.2 EC1 冒烟扩展（E-1 ~ E-10：`TC-EC1-018 ~ TC-EC1-048`）

| TC ID | 关联 UC / AC | 测试类型与方法 | 前置条件 | 测试步骤 / 输入 | 预期结果（可观测断言） | 优先级 |
| --- | --- | --- | --- | --- | --- | --- |
| TC-EC1-018 | UC-01 MF；PBI-06（E-1） | 冒烟 / 健康 | `4.4.3` 单机 Docker 堆栈已启动（`EC1_CORE_URL`，默认 `http://localhost:28280`） | 1) `GET $EC1_CORE_URL/actuator/health` | HTTP `200` 且 `status=UP`；否则打印 `[FAIL] E-1 ...` 并最终 `exit != 0` | P0 |
| TC-EC1-019 | UC-01 MF；PBI-06（E-1） | 冒烟 / 健康含自检 | `simulation-service` 已启动；`EC1_SIM_HEALTH_URL` 或 Docker 容器可观测 | 1) `GET simulation-service /actuator/health`；2) 校验响应 `status=UP` 与 KLU 自检通过标记 | HTTP `200` 且 `status=UP`（PowSyBl/KLU 自检通过；未通过为 `DOWN` 并判失败） | P0 |
| TC-EC1-020 | UC-01 MF；PBI-06（E-1） | 冒烟 / 前端健康 | `webconsole` 已启动（`EC1_FRONTEND_URL`，默认 `http://localhost:28200`） | 1) `GET $EC1_FRONTEND_URL/` | HTTP `200` | P0 |
| TC-EC1-021 | UC-01 MF；PBI-06（E-1） | 冒烟 / 连接层健康 | `connectivity` HTTP 传输已启动（`EC1_HTTP_TRANSPORT_URL`，默认 `http://localhost:28281`） | 1) `GET $EC1_HTTP_TRANSPORT_URL/actuator/health` | HTTP `200` | P0 |
| TC-EC1-022 | UC-01 MF；PBI-06（E-1） | 冒烟 / 镜像约束 | Docker CLI 与 daemon 可用；堆栈容器运行中 | 1) `docker ps --format '{{.Image}}'`；2) 断言无 `:latest` 或未打标镜像；3) 断言存在 `sconnect/simulation:4.4.3` 及 `sconnect/app:4.4.3`、`sconnect/webconsole:4.4.3`（按运行镜像校验） | 运行镜像无一为 `latest`；仿真镜像 Tag 为 `4.4.3`；目标版本取自 `EC1_EXPECTED_VERSION` 默认 `4.4.3`，不符判失败 | P0 |
| TC-EC1-023 | UC-01 MF（边缘）；PBI-06（E-1、B-S2-5） | 冒烟 / 边缘健康 | 边缘服务已启动（`EC1_EDGE_URL`，默认 `http://localhost:28290`）；Docker 可用 | 1) `GET $EC1_EDGE_URL/actuator/health`；2) `docker inspect` 容器 `sconnect-edge-1` 状态 | HTTP `200` 且 `status=UP`；容器 `sconnect-edge-1` 状态为 `running` 或 `healthy` | P1 |
| TC-EC1-024 | UC-01 MF；PBI-06（E-2） | 冒烟 / 夹具 | `tests/qa-suite/regression-powsybl/ieee/` 与 `tests/qa-suite/ec1/fixtures/` 随完整仓库挂载 | 1) 校验 `manifest.json`、`ieee14cdf.txt`、`ieee30cdf.txt`、`ieee118cdf.txt`、`ieee14-ac-baseline.json`、`ieee14-dc-baseline.json`、`ieee30-ac-baseline.json`、`ieee30-dc-baseline.json`、`ieee118-ac-baseline.json`、`ieee118-dc-baseline.json` 共 10 项；2) 校验 `ec1-sample.xiidm` 存在且 `1 <= sizeBytes <= 5120` | 11 项夹具全部存在；10 项 IEEE 夹具在目录挂载时逐项校验，任一缺失即 `[FAIL]` 并 `exit 1`；`ec1-sample.xiidm` 严格校验存在与体积上限 | P0 |
| TC-EC1-025 | UC-01 MF；PBI-06（E-2） | 冒烟 / 认证 | 种子租户账号 `tenant@sconnect.org` / `tenant` | 1) `POST /api/auth/login` 提交租户账号 | HTTP `200` 且响应含非空 `token` | P0 |
| TC-EC1-026 | UC-01 MF；PBI-06（E-2） | 冒烟 / 认证与角色 | `SIMULATION_ENGINEER` 账号（`EC1_SIM_USER` 默认 `sim@sconnect.org`，兼容 `simulation@sconnect.org` 覆盖） | 1) `POST /api/auth/login`；2) Base64URL 解码 JWT payload | HTTP `200`；JWT 三段式且 payload 含 `SIMULATION_ENGINEER` | P0 |
| TC-EC1-027 | UC-03 MF（内置）；PBI-06（E-2） | 冒烟 / 契约枚举 | 已取得 `SIMULATION_ENGINEER` 令牌 | 1) `GET /api/simulation/models/built-in` | HTTP `200`；含 `IEEE_14`、`IEEE_30`、`IEEE_118` 且 `busCount` 为 `14`、`30`、`118` | P0 |
| TC-EC1-028 | UC-03 MF（内置实例化）；PBI-06（E-2） | 冒烟 / 状态码 | 已取得 `SIMULATION_ENGINEER` 令牌 | 1) `POST /api/simulation/models/built-in/IEEE_14/instantiate` | HTTP `201`；`sourceType=BUILT_IN`、`id` 为 UUID | P0 |
| TC-EC1-029 | UC-02 MF、UC-04 MF；PBI-06（E-2） | 冒烟 / 状态机 | TC-EC1-028 已得 `IEEE_14` 的 `modelId` | 1) `POST /api/simulation/tasks` 提交 `LOAD_FLOW` 与 `mode=AC`；2) 每 1s 轮询至终态（上限 60s） | 提交 HTTP `202`；终态 `SUCCEEDED`、`progressPercent=100` | P0 |
| TC-EC1-030 | UC-04 MF（数值基线）；PBI-06（E-2） | 冒烟 / 数值容差 | TC-EC1-029 终态 `SUCCEEDED` | 1) `GET /api/simulation/tasks/{taskId}/result`；2) 读取 `loadFlow.summary.totalLossMw`、`busCount`、`branchCount` | HTTP `200`；`abs(totalLossMw - 13.393272) <= 1e-4` 或相对容差 `<= 1e-4`；`busCount=14`、`branchCount=20` | P0 |
| TC-EC1-031 | UC-01 AF1；PBI-06（E-2） | 冒烟 / 安全越权 | `CUSTOMER_USER` 账号（`EC1_CUSTOMER_USER`，默认 `customer@sconnect.org`） | 1) 普通用户登录得令牌；2) `GET /api/simulation/models/built-in` | HTTP `403` 且 `simulationErrorCode=SIM-403-001` | P0 |
| TC-EC1-032 | UC-01 MF、UC-03 MF（能力发现）；PBI-07（E-3） | 冒烟 / 契约字段 | 引擎内部端点可达（`EC1_SIM_INTERNAL_URL` 或 `EC1_SIM_HEALTH_URL` 派生基地址）；内部令牌可用（`EC1_INTERNAL_TOKEN`） | 1) 携带 `X-Internal-Token` 请求 `GET /internal/simulation/v1/engine` | HTTP `200`；`serviceVersion=4.4.3`；`features` 恰含 5 个字段 `customModelUpload`、`loadFlow`、`n1SecurityAnalysis`、`diagram`、`cancel` 且全部为 `true`；无未定义布尔字段 | P0 |
| TC-EC1-033 | UC-01 MF；PBI-07（E-3） | 冒烟 / 版本元数据 | 同 TC-EC1-032 | 1) 读取引擎响应 `powsyblVersion`、`solverName`、`solverVersion`、`jvmVersion`、`supportedTaskTypes`、`supportedFormats` | `powsyblVersion=7.5.0`、`solverName=open-loadflow`、`solverVersion=3.0.2`、`jvmVersion=25`；`supportedTaskTypes` 含 `LOAD_FLOW` 与 `N1_SECURITY_ANALYSIS`；`supportedFormats` 含 `XIIDM`、`IEEE_CDF`、`MATPOWER` | P1 |
| TC-EC1-034 | UC-03 MF（上传）；PBI-07（E-4） | 冒烟 / 上传 | 夹具 `tests/qa-suite/ec1/fixtures/ec1-sample.xiidm` 存在且 `<= 1 MB`；`SIMULATION_ENGINEER` 令牌可用 | 1) `POST /api/simulation/models`，`multipart/form-data` 携带 `file=@ec1-sample.xiidm` 与 `name=ec1-sample` | HTTP `201`；`sourceType=UPLOAD`；`builtInCase=null`；`format=XIIDM` | P0 |
| TC-EC1-035 | UC-03 MF（上传完整性）；PBI-07（E-4） | 冒烟 / 哈希与路径 | 同 TC-EC1-034 且上传成功返回 `GridModelResponse` | 1) 本地计算 `sha256sum ec1-sample.xiidm` 与 `stat -c %s`；2) 对比响应 `sha256`、`sizeBytes`、`objectKey`、`id` | `sha256` 为 64 位小写十六进制且与上传字节实算一致；`sizeBytes` 等于文件实际字节数；`objectKey` 以 `simulation/models/` 开头且以 `/{modelId}/model.xiidm` 结尾；`id` 为 UUID | P0 |
| TC-EC1-036 | UC-02 MF、UC-03 MF（上传模型参与计算）；PBI-07（E-5） | 冒烟 / 上传模型闭环 | TC-EC1-034 已得上传模型 `modelId`；`SIMULATION_ENGINEER` 令牌可用 | 1) 以该 `modelId` 提交 `LOAD_FLOW` 与 `mode=AC`；2) 每 1s 轮询至终态（上限 60s）；3) 读取任务详情字段 | 提交 HTTP `202`；终态 `SUCCEEDED`；任务详情 `modelSourceType=UPLOAD`、`modelFormat=XIIDM`、`modelSha256` 等于上传哈希 | P0 |
| TC-EC1-037 | UC-04 MF；PBI-07（E-5） | 冒烟 / 结果可取回 | TC-EC1-036 终态 `SUCCEEDED` | 1) `GET /api/simulation/tasks/{taskId}/result` | HTTP `200`；结果 JSON 含 `loadFlow.summary` 与 `modelSha256` 且哈希与上传一致 | P1 |
| TC-EC1-038 | UC-05 MF（N-1）；PBI-09（E-6） | 冒烟 / N-1 闭环 | 已实例化 `IEEE_30` 得 `modelId`；已取得其 `loadFlow.branches` 前 3 条 `branchId` | 1) `POST /api/simulation/tasks` 提交 `taskType=N1_SECURITY_ANALYSIS`、3 条 `BRANCH` 故障（`C-001`、`C-002`、`C-003`）；2) 轮询至终态（上限 60s）；3) `GET .../result` | 提交 HTTP `202`；终态 `SUCCEEDED`；`securityAnalysis.contingencyCount=3`；`securityAnalysis.summary.contingencyCount=3` | P0 |
| TC-EC1-039 | UC-05 MF；PBI-09（E-6） | 冒烟 / 结果结构 | TC-EC1-038 终态 `SUCCEEDED` | 1) 读取结果 `securityAnalysis.contingencies` 数组长度与顺序；2) 核对 `contingencyId` 序列 | `contingencies` 长度为 `3`；`contingencyId` 顺序为 `C-001`、`C-002`、`C-003` 且与请求一致；每条 `elementType=BRANCH` | P0 |
| TC-EC1-040 | UC-06 MF（图形）；PBI-10（E-7） | 冒烟 / SVG 端到端 | 已实例化 `IEEE_14` 模型；`SIMULATION_ENGINEER` 令牌可用 | 1) 提交 `LOAD_FLOW`/`AC` 且 `generateDiagram=true`、`diagramType=SLD`；2) 轮询至 `SUCCEEDED`；3) `GET /api/simulation/tasks/{taskId}/diagram?type=SLD` | 任务 `SUCCEEDED` 且结果 `diagram` 非空；图形端点 HTTP `200` 且 `Content-Type` 含 `image/svg+xml`；响应正文含 `<svg` 标签 | P0 |
| TC-EC1-041 | UC-06 AF1（零 XSS）；PBI-10（E-7） | 冒烟 / 内容安全 | TC-EC1-040 已获取 SVG 响应 | 1) 保存响应正文到临时文件；2) 校验字节数 `>= 1`；3) 扫描 `<script` 与 `onload=` 与 `javascript:` 与 `foreignObject` | SVG 字节数 `>= 1`；正文不含 `<script`、不含 `onload=`、不含 `javascript:`、不含 `foreignObject`；含至少 1 个非空 `<text>` 标签 | P0 |
| TC-EC1-042 | UC-07 AF1（取消）；PBI-12（E-8） | 冒烟 / 确定性冲突 | 已存在终态 `SUCCEEDED` 任务（取 TC-EC1-029 或 TC-EC1-036 的 `taskId`） | 1) `POST /api/simulation/tasks/{taskId}/cancel` | HTTP `409` 且 `simulationErrorCode=SIM-409-001` | P0 |
| TC-EC1-043 | UC-07 AF1；PBI-12（E-8） | 冒烟 / 状态不变 | 同 TC-EC1-042 | 1) 取消失败后 `GET /api/simulation/tasks/{taskId}`；2) `GET .../result` | 任务 `status` 仍为 `SUCCEEDED`；结果端点仍 HTTP `200`（终态不可回退） | P1 |
| TC-EC1-044 | UC-07 MF（真实告警）；PBI-11（E-9） | 冒烟 / 告警 1:1 | `SC_SIM_ALERT_STUB=false` 部署；已实例化 `IEEE_14`；`SIMULATION_ENGINEER` 与租户令牌可用 | 1) 记录提交前 `/api/alarms` 告警集合；2) 提交 `LOAD_FLOW`/`AC` 且 `branchLoadingLimitPercent=50.0`；3) 轮询至 `SUCCEEDED`；4) 读取结果 `violations` 长度；5) 再次查询告警集合 | 结果 `violations` 长度 `> 0`；平台告警新增条数等于 `violations` 长度（1:1） | P0 |
| TC-EC1-045 | UC-07 MF；PBI-11（E-9） | 冒烟 / 告警映射 | TC-EC1-044 已产生越限与新增告警 | 1) 核对新增告警 `severity` 列表与结果 `violations` 的 `severity` 列表；2) 核对告警可追溯 `taskId` 与 `violationId` | 新增告警数等于 `violations` 长度；`severity` 逐条与 `Violation.severity` 同名映射一致；告警记录可追溯 `taskId` 与 `violationId`；告警 `message` 非空 | P1 |
| TC-EC1-046 | UC-02 MF；PBI-06（E-10） | 冒烟 / 退出码 | 完整模式执行 `bash tests/qa-suite/ec1/smoke.sh` | 1) 观察汇总输出、失败项清单与进程退出码 | 全部断言通过才 `exit 0`；任一失败打印失败项名称与响应片段并 `exit 1`，打印摘要 `ec1-smoke: N check(s) failed` | P0 |
| TC-EC1-047 | UC-02 MF；PBI-06（E-10） | 冒烟 / 性能 | 完整模式执行；无服务或服务就绪均可计时 | 1) 记录脚本 `start_s` 与结束时间；2) 结束时计算 wall-clock | 完整模式 wall-clock `<= 180s`；超限打印 `[FAIL] E-10 wall-clock ...` 并 `exit 1` | P1 |
| TC-EC1-048 | UC-01 MF；PBI-06（E-10） | 冒烟 / 夹具模式 | `bash tests/qa-suite/ec1/smoke.sh --fixtures-only`；`ec1/fixtures/ec1-sample.xiidm` 存在 | 1) 执行 `--fixtures-only`；2) 校验 10 项 IEEE 夹具与 1 项 `ec1-sample.xiidm` 的存在性与体积；3) 移除本地样本复测负向 | 全部夹具齐全且样本合法时 `exit 0`；任一夹具缺失或样本缺失或样本 `> 5KB` 时 `[FAIL]` 且 `exit 1`（严格阻断） | P0 |

## 第 2 节 UC (MF/AF) × TC 覆盖追溯矩阵（本轨：tester-reg-a）

> 说明：本轨 Sprint 2 覆盖范围 = 累积零退化回归（B-S2-1 ~ B-S2-6）+ EC1 冒烟扩展（E-1 ~ E-10）。本轨范围内 **Gap = 0、Blocked = 0**，全部用例状态 **待红灯 / 待执行**。
> 范围外说明：`UC-03 AF1/AF2/AF3`、`UC-04 AF1/AF2/AF3`、`UC-05 AF1/AF2/AF3`、`UC-06 MF/AF1/AF2/AF3`、`UC-07 AF1/AF3`、`UC-09`、`UC-10` 的完整契约与集成断言分别归属 `tester-int`（`tests/qa-suite/integration/`）与 `tester-reg-b`（`tests/qa-suite/regression-powsybl/`）；本轨只承载登录与入口（`UC-01 MF/AF1/AF2/AF3`）、EC1 冒烟闭环（`UC-02 MF`）、角色治理回归（`UC-08 MF/AF2`）与 `4.4.1`/`4.4.2` 既有能力，不构成 Gap；`TC-EC1-032~048` 为 Sprint 2 门禁冒烟对上传/N-1/SVG/取消/告警的最小可观测点。

| UC | 路径 | 验收要点摘要 | 覆盖 TC ID | 覆盖状态 | 备注 / 缺陷 |
| --- | --- | --- | --- | --- | --- |
| UC-01 | MF | 统一登录获取 JWT（既有三角色 + `SIMULATION_ENGINEER`）、经 core 鉴权、原有控制台与入口可用 | TC-REGA-032, TC-REGA-034, TC-REGA-035, TC-REGA-037, TC-REGA-043, TC-REGA-048, TC-REGA-050, TC-EC1-018, TC-EC1-019, TC-EC1-020, TC-EC1-021, TC-EC1-022, TC-EC1-023, TC-EC1-024, TC-EC1-025, TC-EC1-026, TC-EC1-032, TC-EC1-033, TC-EC1-046, TC-EC1-047, TC-EC1-048 | Covered | 冒烟闭环含健康、登录与能力发现 |
| UC-01 | AF1 | 普通用户无仿真入口且直调 `/api/simulation/**` 返回 `403` + `SIM-403-001` | TC-REGA-044, TC-REGA-047, TC-EC1-031 | Covered | E-2 越权基线保持 |
| UC-01 | AF2 | JWT 过期或篡改返回 `401` + `SIM-401-001` 强制重登 | TC-REGA-046, TC-REGA-034 | Covered | 篡改令牌与无令牌负向 |
| UC-01 | AF3 | 跨租户访问他人任务/模型返回 `403` + `SIM-403-002`（不泄露存在性） | TC-REGA-045, TC-REGA-047 | Covered | 第二租户 `tenant-b` 自动初始化 |
| UC-02 | MF | `sim.task.req`/`sim.task.res` 全链路、`IEEE_14` AC 潮流端到端、上传模型潮流、N-1 与图形任务闭环 | TC-REGA-040, TC-REGA-041, TC-REGA-043, TC-REGA-048, TC-REGA-050, TC-EC1-029, TC-EC1-030, TC-EC1-036, TC-EC1-037, TC-EC1-038, TC-EC1-039, TC-EC1-040, TC-EC1-041, TC-EC1-046, TC-EC1-047 | Covered | EC1 冒烟闭环；结果文件双通道核对归集成轨 |
| UC-03 | MF | 内置 IEEE 14/30/118 算例列表/实例化；EC1 冒烟上传合法 XIIDM 并参与计算 | TC-REGA-038, TC-REGA-039, TC-EC1-027, TC-EC1-028, TC-EC1-034, TC-EC1-035, TC-EC1-036, TC-EC1-037 | Covered | 上传完整契约矩阵归集成轨 A-S2-1~A-S2-3 |
| UC-04 | MF | AC/DC 潮流提交、收敛、结果容量与数值基线 | TC-REGA-040, TC-REGA-041, TC-EC1-029, TC-EC1-030, TC-EC1-036 | Covered | `totalLossMw=13.393272 ± 1e-4` 保持 |
| UC-05 | MF | N-1 批量扫描冒烟：`IEEE_30` 3 条 `BRANCH` 故障结果结构与顺序 | TC-EC1-038, TC-EC1-039 | Covered | 40 故障全量与数值基线归 PowSyBl 轨 C-S2-1 |
| UC-06 | MF | EC1 冒烟：`generateDiagram=true` 生成并获取 SVG，内容无脚本 | TC-EC1-040, TC-EC1-041 | Covered | 前端 `DOMPurify` 渲染与导出归集成轨 A-S2-8/A-S2-9 |
| UC-06 | AF1 | EC1 冒烟 SVG 内容安全：无 `<script`、无事件属性与 `javascript:` | TC-EC1-041 | Covered | 恶意载荷四类与浏览器 DOM 断言归集成轨 A-S2-9 |
| UC-07 | MF | 原规则链/告警/计算字段列表与原告警链路 100% 通过；真实越限告警落库与严重级别映射 | TC-REGA-034, TC-REGA-054, TC-REGA-055, TC-REGA-056, TC-REGA-057, TC-EC1-044, TC-EC1-045 | Covered | 告警模板未启用与幂等归集成轨 A-S2-10 |
| UC-07 | AF1 | 对已成功任务取消返回 `409` + `SIM-409-001` 且终态不回退 | TC-EC1-042, TC-EC1-043 | Covered | 取消 `PENDING`/`RUNNING` 与槽位释放归集成轨 A-S2-11 |
| UC-07 | AF2 | 无越限不误告警与原告警链路不串扰 | TC-REGA-055, TC-REGA-056 | Covered | 无越限告警新增 = 0 由集成轨 A-S2-10 强化 |
| UC-08 | MF | 既有角色归属与管理侧能力回归，角色枚举无新增变体 | TC-REGA-032, TC-REGA-037, TC-REGA-044, TC-REGA-047 | Covered | 新角色分配由集成轨 A-S2-14 覆盖 |
| UC-08 | AF2 | 跨租户授权拦截并记审计 | TC-REGA-045, TC-REGA-047 | Covered | `tenant-b` 自动初始化后执行 |
| PBI-06 | 回归组 B-S2-1 | `4.4.1` 认证/账号、设备/遥测、协议/只读保护、规则/告警、看板/前端、边缘/后台、数据库、部署入口全部一致 | TC-REGA-032, TC-REGA-033, TC-REGA-034, TC-REGA-035, TC-REGA-036, TC-REGA-054, TC-REGA-056 | Covered | 复用既有 `run.sh` 组 B-1~B-8 |
| PBI-07 | 回归组 B-S2-2 | `4.4.2` 仿真基线：`SIMULATION_ENGINEER` 登录、内置算例、AC/DC 潮流、任务分页、WS、越权矩阵 | TC-REGA-037, TC-REGA-038, TC-REGA-039, TC-REGA-040, TC-REGA-041, TC-REGA-042, TC-REGA-043, TC-REGA-044, TC-REGA-045, TC-REGA-046, TC-REGA-047, TC-EC1-025, TC-EC1-026, TC-EC1-027, TC-EC1-028, TC-EC1-029, TC-EC1-030, TC-EC1-031 | Covered | 原 `501` Stub 入口按新契约由集成轨断言 |
| PBI-07 | 回归组 B-S2-3 | `4.4.1` + `4.4.2` 累积用例集在 `4.4.3` 上通过率 100%，失败数 0，日志与基线哈希归档 | TC-REGA-048, TC-REGA-049 | Covered | `run.sh` + 仿真基线联合执行 |
| PBI-10 | 回归组 B-S2-4 | EC1 冒烟扩展连续 3 次 `exit 0` 且每次 `<= 180s` | TC-REGA-050, TC-REGA-051, TC-EC1-046, TC-EC1-047 | Covered | 完整模式 E-1 ~ E-10 |
| PBI-06 | 回归组 B-S2-5 | `sconnect-edge-1` 独立库初始化复核：容器 `Up`、`sconnect_edge` 初始化、EC1 含边缘断言 | TC-REGA-052, TC-REGA-053, TC-EC1-023 | Covered | 关闭 Sprint 1 挂账项 2 |
| PBI-11 | 回归组 B-S2-6 | `SC_SIM_ALERT_STUB=false` 下原告警链路 100% 通过、仿真告警不串扰原设备告警、真实平台告警非 Mock | TC-REGA-054, TC-REGA-055, TC-REGA-056, TC-REGA-057, TC-EC1-044, TC-EC1-045 | Covered | 只读复用 `script/deploy/scenarios.py alarm` |
| PBI-11 | EC1 冒烟 E-9 | `branchLoadingLimitPercent=50.0` 越限任务告警新增条数 = `violations` 长度且 `> 0`，严重级别逐条一致 | TC-EC1-044, TC-EC1-045 | Covered | `smoke.sh` 完整模式阻断断言 |


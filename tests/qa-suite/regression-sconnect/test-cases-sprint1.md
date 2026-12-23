# Sprint 1（4.4.2）Stage 2 测试先行 — 轨道 B（tester-reg-a）用例与追溯矩阵

> 归属：`tester-reg-a`；落盘目录：`tests/qa-suite/regression-sconnect/` 与 `tests/qa-suite/ec1/`。
> 输入依据：`docs/02-requirements/sprint1-backlog.md` §0、§2、§4.3、§4.6、§5；`templates/交付与度量模板集.md` 第 1/2 节；`docs/03-process/流程与配置管理手册.md` 表 2。
> 版本基线：`sconnect-4.4.1-SNAPSHOT` → `sconnect-4.4.2`；契约基线 `v1.0`（未修改任何冻结契约）。
> **执行状态声明**：本文件为 Stage 2 测试先行资产，所有用例**尚未对运行中服务执行**，断言状态一律为 **待红灯 / 待执行**；真实命令、退出码与日志以 `tests/qa-suite/regression-sconnect/README.md` 与 `${TMPDIR:-/tmp}/rega-logs/` 记录为准。
> 断言口径：状态码精确；枚举值闭合；错误码使用冻结 `SIM-xxx-xxx` 串；浮点数值使用 `|actual-expected| ≤ 1e-4` 或相对容差 `1e-4`（§4.4）；整数字段精确相等；禁止对 JSON 做字符串化精确比对。

## 第 1 节 7 列标准测试用例表

### 1.1 `4.4.1` 原功能回归（B-1 ~ B-8）

| TC ID | 关联 UC / AC | 测试类型与方法 | 前置条件 | 测试步骤 / 输入 | 预期结果（可观测断言） | 优先级 |
| --- | --- | --- | --- | --- | --- | --- |
| TC-REGA-001 | UC-01 MF；PBI-06（B-1） | 回归 / 等价类（待红灯/待执行） | `4.4.2` 单机 Docker 已启动；种子租户账号 `tenant@sconnect.org` / `tenant` | 1) `POST $REGA_CORE_URL/api/auth/login`，Body `{"username":"tenant@sconnect.org","password":"tenant"}` | HTTP `200`；响应 JSON 含非空 `token` 字段（JWT 三段式） | P0 |
| TC-REGA-002 | UC-01 MF；PBI-06（B-1） | 回归 / 功能（待红灯/待执行） | 同 TC-REGA-001，已取得 `token` | 1) 检查登录响应字段；2) `GET $REGA_CORE_URL/api/auth/user`，头 `X-Authorization: Bearer <token>` | 登录响应含 `refreshToken` 字段（JWT 刷新凭据，与 `4.4.1` 一致）；`/api/auth/user` 返回 `200` | P0 |
| TC-REGA-003 | UC-01 MF、UC-08 MF；PBI-06（B-1） | 回归 / 等价类（待红灯/待执行） | 三个既有种子角色账号：`SYS_ADMIN`、`TENANT_ADMIN`、`CUSTOMER_USER` | 对每个角色：1) `POST /api/auth/login` 得 `token`；2) `GET /api/auth/user` 读 `authority` | 三个角色登录均 `200` 且返回 `token`；`authority` 分别与 `4.4.1` 一致（`SYS_ADMIN` / `TENANT_ADMIN` / `CUSTOMER_USER`），无新增/缺失既有角色 | P0 |
| TC-REGA-004 | UC-01 MF；PBI-06（B-1） | 异常 / 负向（待红灯/待执行） | `core` 可达 | 1) `POST /api/auth/login`，Body `{"username":"tenant@sconnect.org","password":"definitely-wrong-password"}` | HTTP `401`（或 `400`）；响应不含有效 `token`（拒绝签发 JWT） | P1 |
| TC-REGA-005 | UC-08 MF；PBI-06（B-1） | 回归 / 管理侧能力（待红灯/待执行） | 已取得 `TENANT_ADMIN`（`tenant@sconnect.org`）与 `SYS_ADMIN`（`admin@sconnect.org`）令牌 | 1) 以 `TENANT_ADMIN` 令牌 `GET /api/users?pageSize=5&page=0`；2) 以 `SYS_ADMIN` 令牌重复 | 两次均 HTTP `200`，响应体为分页结构（`data` 数组存在）；管理侧账号/角色查询能力与 `4.4.1` 一致 | P1 |
| TC-REGA-006 | UC-04 MF（设备域）；PBI-06（B-2） | 回归 / 功能（待红灯/待执行） | 已取得租户令牌 | 1) `POST $REGA_CORE_URL/api/device`，Body `{"name":"rega-device-<epoch>","type":"default"}`，头 `X-Authorization` | HTTP `200`；响应含 `id.id`（设备 ID 非空）与 `name` 与入参一致 | P0 |
| TC-REGA-007 | UC-04 MF（设备域）；PBI-06（B-2） | 回归 / 功能（待红灯/待执行） | TC-REGA-006 设备已创建，得 `deviceId` | 1) `GET /api/device/{deviceId}/credentials`，头 `X-Authorization` | HTTP `200`；响应 `credentialsId` 非空字符串（设备访问令牌） | P0 |
| TC-REGA-008 | UC-04 MF（遥测域）；PBI-06（B-2） | 回归 / 端到端（待红灯/待执行） | TC-REGA-007 得 `credentialsId`；`connectivity` HTTP 传输可达（`REGA_HTTP_TRANSPORT_URL`，默认 `http://localhost:28281`） | 1) `POST $REGA_HTTP_TRANSPORT_URL/api/v1/{credentialsId}/telemetry`，Body `{"temperature":42}`，头 `Content-Type: application/json` | HTTP `200`（遥测被 HTTP 网关接收） | P0 |
| TC-REGA-009 | UC-04 MF（遥测域）；PBI-06（B-2） | 回归 / 端到端闭环（待红灯/待执行） | TC-REGA-008 已上报 `temperature=42` | 1) 每 1s 轮询 `GET $REGA_CORE_URL/api/plugins/telemetry/DEVICE/{deviceId}/values/timeseries?keys=temperature`，最多 10 次，头 `X-Authorization` | HTTP `200`；`temperature[0].value` 数值等于 `42`（`abs(actual - 42) ≤ 1e-4`），即 core 回读与上报一致 | P0 |
| TC-REGA-010 | UC-04 MF（遥测域）；PBI-06（B-2） | 回归 / 时序查询（待红灯/待执行） | TC-REGA-009 已回读到 `temperature=42` | 1) `GET /api/plugins/telemetry/DEVICE/{deviceId}/values/timeseries?keys=temperature&startTs=<now-300000>&endTs=<now+5000>&limit=100` | HTTP `200`；`temperature` 数组长度 ≥ 1，窗口内可查询到已入库时序点 | P1 |
| TC-REGA-011 | UC-04 MF（接入域）；PBI-06（B-3） | 回归 / 协议冒烟（待红灯/待执行） | `connectivity` HTTP 传输已启动（容器 `transport-http`） | 1) `GET $REGA_HTTP_TRANSPORT_URL/actuator/health` | HTTP `200`（传输进程健康端点可用，与 `4.4.1` 一致） | P0 |
| TC-REGA-012 | UC-04 MF（接入域）；PBI-06（B-3） | 回归 / 协议冒烟（待红灯/待执行） | `connectivity` MQTT 传输已启动（容器端口 `28260`，dev 端口 `1883`，由 `REGA_MQTT_PORT` 覆盖） | 1) TCP 连接 `$REGA_MQTT_HOST:$REGA_MQTT_PORT`（`/dev/tcp` 探测，3s 超时） | TCP 连接建立成功（MQTT 监听端口可达） | P1 |
| TC-REGA-013 | UC-04 MF（接入域）；PBI-06（B-3） | 回归 / 只读保护（待红灯/待执行） | `deliverable/connectivity/` 存在（只读挂载） | 1) 计算 `deliverable/connectivity` 文件树 SHA-256 摘要；2) 与持久化基线文件（`REGA_CONNECTIVITY_BASELINE` 或 `$REGA_LOG_DIR/connectivity-baseline.sha256`）比对；3) 无基线时写入基线并记录 | 目录存在；若已有基线则摘要逐字一致（`deliverable/connectivity/` 无修改，只读保护成立）；基线摘要记录到日志 | P0 |
| TC-REGA-014 | UC-04 MF（接入域）；PBI-06（B-3） | 回归 / 协议冒烟（待红灯/待执行） | CoAP/LwM2M/SNMP 传输进程已启动（UDP `5683`/`5685`/`1620`，由 `REGA_COAP_PORT` 等覆盖） | 1) `ss -lun` 检查 UDP 监听端口 `5683`、`5685`、`1620` | 三个 UDP 端口均处于 LISTEN 状态（既有协议接入行为与 `4.4.1` 一致） | P1 |
| TC-REGA-015 | UC-07 MF（原规则链）；PBI-06（B-4） | 回归 / 功能（待红灯/待执行） | 已取得租户令牌 | 1) `GET /api/ruleChains?pageSize=5&page=0`，头 `X-Authorization` | HTTP `200`；响应为分页结构且 `data` 数组存在（既有规则链可列举） | P0 |
| TC-REGA-016 | UC-07 MF（原告警）；PBI-06（B-4） | 回归 / 功能（待红灯/待执行） | 已取得租户令牌 | 1) `GET /api/alarms?pageSize=5&page=0`，头 `X-Authorization` | HTTP `200`；响应为分页结构且 `data` 数组存在（原告警查询链路可用） | P0 |
| TC-REGA-017 | UC-07 MF（原告警规则）；PBI-06（B-4） | 回归 / 功能（待红灯/待执行） | 已取得租户令牌 | 1) `GET /api/calculatedFields?pageSize=5&page=0`，头 `X-Authorization` | HTTP `200`；响应 `data` 数组存在（告警规则/计算字段列表可用，`script/deploy/scenarios.py alarm` 依赖同一端点） | P1 |
| TC-REGA-018 | UC-01 MF（既有控制台）；PBI-06（B-5） | 回归 / 界面冒烟（待红灯/待执行） | `webconsole` 已启动（`REGA_FRONTEND_URL`，默认 `http://localhost:28200`） | 1) `GET $REGA_FRONTEND_URL/` | HTTP `200`（控制台前门可达） | P0 |
| TC-REGA-019 | UC-01 MF（既有控制台）；PBI-06（B-5） | 回归 / 界面冒烟（待红灯/待执行） | `webconsole` 已启动 | 1) `GET $REGA_FRONTEND_URL/healthz-web` | HTTP `200`（Nginx 健康端点可用，与 `script/xcontainers.sh smoke` 口径一致） | P1 |
| TC-REGA-020 | UC-01 MF（前端代理）；PBI-06（B-5） | 回归 / 代理（待红灯/待执行） | `webconsole` 与 `core` 均已启动 | 1) `GET $REGA_FRONTEND_URL/api/noauth/system/development` | HTTP `200`（前端 `/api` 代理指向 `core`，无旁路，与 `4.4.1` 一致） | P1 |
| TC-REGA-021 | UC-01 MF（既有看板）；PBI-06（B-5） | 回归 / 功能（待红灯/待执行） | 已取得租户令牌 | 1) `GET /api/dashboards?pageSize=5&page=0`，头 `X-Authorization` | HTTP `200`；响应 `data` 数组存在（既有设备/遥测/告警看板元数据可读） | P1 |
| TC-REGA-022 | UC-01 MF（原 WS 通道）；PBI-06（B-5） | 回归 / 协议握手（待红灯/待执行） | `core` 已启动，`/api/ws` 可达 | 1) `curl --http1.1` 向 `$REGA_CORE_URL/api/ws` 发送 `Upgrade: websocket` 握手头 | 响应状态行 `101`（原 WebSocket 通道握手成功） | P0 |
| TC-REGA-023 | UC-01 MF（边缘）；PBI-06（B-6） | 回归 / 服务健康（待红灯/待执行） | `edgeruntime` 已启动（`REGA_EDGE_URL`，默认 `http://localhost:28290`） | 1) `GET $REGA_EDGE_URL/actuator/health` | HTTP `200`（边缘服务健康，既有行为未改变） | P1 |
| TC-REGA-024 | UC-01 MF（解耦服务）；PBI-06（B-6） | 回归 / 服务健康（待红灯/待执行） | `integration-executor` 已启动（`REGA_EXECUTOR_URL`，默认 `http://localhost:28291`） | 1) `GET $REGA_EXECUTOR_URL/actuator/health` | HTTP `200`（后台集成执行器健康） | P1 |
| TC-REGA-025 | UC-01 MF（解耦服务）；PBI-06（B-6） | 回归 / 服务健康（待红灯/待执行） | `report` 服务已启动（`REGA_REPORT_URL`，默认 `http://localhost:28292`） | 1) `GET $REGA_REPORT_URL/actuator/health` | HTTP `200`（报表后台服务健康） | P2 |
| TC-REGA-026 | UC-01 MF（数据基线）；PBI-06（B-7） | 回归 / 边界（待红灯/待执行） | `psql` 可用且 `REGA_PG_*` 指向 `sconnect` 主库（默认 `localhost:28250/sconnect`） | 1) `SELECT count(*) FROM information_schema.tables WHERE table_schema='public' AND table_type='BASE TABLE'`；2) 查询 `device`/`tenant`/`alarm`/`rule_chain` 四张既有核心表存在性 | 表数量 `≥ 109`（`4.4.1` 109 张表基线未丢失）；四张核心表均存在 | P0 |
| TC-REGA-027 | UC-01 MF（数据基线）；PBI-06（B-7） | 回归 / 幂等（待红灯/待执行） | 升级到 `4.4.2` 的迁移命令通过 `REGA_MIGRATE_CMD` 注入（默认未注入即失败） | 1) 连续执行 `REGA_MIGRATE_CMD` 两次，记录两次退出码 | 两次执行退出码均为 `0`（迁移幂等，无重复记录/冲突），且执行前后 TC-REGA-026 表基线仍满足 | P0 |
| TC-REGA-028 | UC-01 MF（数据基线）；PBI-06（B-7） | 回归 / 数据兼容（待红灯/待执行） | `psql` 可用；`4.4.1` 种子数据已导入 | 1) `SELECT count(*) FROM tenant`、`SELECT count(*) FROM device`、`SELECT count(*) FROM alarm` | 三张表计数查询成功且 `tenant` 计数 `≥ 1`（既有种子数据未被迁移破坏） | P1 |
| TC-REGA-029 | UC-01 MF（部署入口）；PBI-06（B-8） | 回归 / 健康（待红灯/待执行） | `core` 已启动（`REGA_CORE_URL`，默认 `http://localhost:28280`） | 1) `GET $REGA_CORE_URL/actuator/health` | HTTP `200` 且响应 `status` 字段值为 `UP` | P0 |
| TC-REGA-030 | UC-01 MF（部署入口）；PBI-06（B-8） | 回归 / 界面（待红灯/待执行） | Swagger UI 已启动（`REGA_SWAGGER_URL`，默认 `http://localhost:28288`） | 1) `GET $REGA_SWAGGER_URL/` | HTTP `200`（Swagger UI 可达，与 `script/xcontainers.sh smoke` 一致） | P1 |
| TC-REGA-031 | UC-01 MF（部署入口）；PBI-06（B-8） | 回归 / 脚本入口（待红灯/待执行） | 仓库根存在 `script/xcontainers.sh` | 1) `test -f script/xcontainers.sh`；2) `bash -n script/xcontainers.sh`；3) 确认脚本含 `smoke)` 分支 | 文件存在、`bash -n` 退出码 `0`、脚本定义 `smoke` 子命令（`script/xcontainers.sh smoke` 入口路径完整） | P1 |

### 1.2 EC1 冒烟扩展（E-1 ~ E-9）

| TC ID | 关联 UC / AC | 测试类型与方法 | 前置条件 | 测试步骤 / 输入 | 预期结果（可观测断言） | 优先级 |
| --- | --- | --- | --- | --- | --- | --- |
| TC-EC1-001 | UC-01 MF；PBI-06（E-1） | 冒烟 / 健康（待红灯/待执行） | 单机 Docker 堆栈已启动（`EC1_CORE_URL`，默认 `http://localhost:28280`） | 1) `GET $EC1_CORE_URL/actuator/health`（`--connect-timeout 3 --max-time 10`） | HTTP `200` 且 `status=UP`；否则打印 `[FAIL] E-1 ...` 并最终 `exit != 0` | P0 |
| TC-EC1-002 | UC-01 MF；PBI-06（E-1） | 冒烟 / 健康（待红灯/待执行） | `simulation-service` 已启动（`EC1_SIM_URL`，默认 `http://localhost:28193`） | 1) `GET $EC1_SIM_URL/actuator/health`；URL 不可达且 docker 可用时回退 `docker inspect` 对应容器 `Health.Status` | HTTP `200` 且 `status=UP`（或容器健康状态 `healthy`，`UP` 前完成 PowSyBl/KLU 自检） | P0 |
| TC-EC1-003 | UC-01 MF；PBI-06（E-1） | 冒烟 / 健康（待红灯/待执行） | `webconsole` 与 `connectivity` HTTP 传输已启动（`EC1_FRONTEND_URL` 28200、`EC1_HTTP_TRANSPORT_URL` 28281） | 1) `GET $EC1_FRONTEND_URL/`；2) `GET $EC1_HTTP_TRANSPORT_URL/actuator/health` | 两次均 HTTP `200`（前端前门与 `connectivity` 健康） | P0 |
| TC-EC1-004 | UC-01 MF；PBI-06（E-1） | 冒烟 / 镜像约束（待红灯/待执行） | Docker CLI 与 daemon 可用，堆栈容器处于运行态 | 1) `docker ps --format '{{.Image}}'` 收集运行中容器镜像；2) 断言非空且无非 `latest` 标签；3) 断言存在 `sconnect/simulation:4.4.2`（非 `latest`） | 运行容器数 `≥ 4`；无任何镜像 Tag 为 `latest`（或缺少 Tag）；存在 `sconnect/simulation:` 且 Tag 不为 `latest` | P0 |
| TC-EC1-005 | UC-01 MF；PBI-06（E-2） | 冒烟 / 夹具（待红灯/待执行） | `tests/qa-suite/regression-powsybl/ieee/` 随完整仓库挂载 | 1) 校验 `manifest.json`、`ieee{14,30,118}cdf.txt`、`ieee{14,30,118}-{ac,dc}-baseline.json` 共 10 项存在；2) 目录未挂载（本轨隔离沙箱）时输出 `[note]` 说明归属并由 CI 完整仓库执行 | 10 项文件全部存在并逐项 `[ok]`；缺失任一即 `[FAIL]` 并 `exit 1`（`--fixtures-only` 模式同口径） | P0 |
| TC-EC1-006 | UC-01 MF；PBI-06（E-2） | 冒烟 / 认证（待红灯/待执行） | `core` 已启动；种子租户账号 `tenant@sconnect.org` / `tenant` | 1) `POST $EC1_CORE_URL/api/auth/login`，Body `{"username":"...","password":"..."}` | HTTP `200` 且响应含非空 `token` | P0 |
| TC-EC1-007 | UC-01 MF；PBI-06（E-2） | 冒烟 / 前端（待红灯/待执行） | `webconsole` 已启动 | 1) `GET $EC1_FRONTEND_URL/` | HTTP `200` | P0 |
| TC-EC1-008 | UC-01 MF；PBI-06（E-3） | 冒烟 / 认证与角色（待红灯/待执行） | 已建 `SIMULATION_ENGINEER` 种子账号（`EC1_SIM_USER`/`EC1_SIM_PASSWORD`） | 1) `POST /api/auth/login` 以仿真工程师账号登录；2) 解析响应 JWT `payload`（Base64URL 解码）或 `GET /api/auth/user` 的 `authority` | HTTP `200`；JWT authority 包含 `SIMULATION_ENGINEER`（与契约 §2 逐字一致）；否则 `[FAIL] E-3` | P0 |
| TC-EC1-009 | UC-01 MF、UC-03 MF（内置）；PBI-06（E-4） | 冒烟 / 契约枚举（待红灯/待执行） | 已取得 `SIMULATION_ENGINEER` 令牌 | 1) `GET $EC1_CORE_URL/api/simulation/models/built-in`，头 `X-Authorization: Bearer <sim token>` | HTTP `200`；响应为数组（或含 `items`）恰含 `IEEE_14`/`IEEE_30`/`IEEE_118` 三项且 `busCount` 分别为 `14`/`30`/`118`、`format="XIIDM"` | P0 |
| TC-EC1-010 | UC-03 MF（内置实例化）；PBI-06（E-5） | 冒烟 / 状态码（待红灯/待执行） | 已取得 `SIMULATION_ENGINEER` 令牌 | 1) `POST $EC1_CORE_URL/api/simulation/models/built-in/IEEE_14/instantiate`（无 Body） | HTTP `201`；响应 `sourceType="BUILT_IN"`、`builtInCase="IEEE_14"`、`id` 非空 UUID | P0 |
| TC-EC1-011 | UC-04 MF；PBI-06（E-6） | 冒烟 / 异步提交（待红灯/待执行） | TC-EC1-010 已得 `modelId` | 1) `POST /api/simulation/tasks`，Body `{"name":"ec1-ieee14-ac","taskType":"LOAD_FLOW","modelId":"<modelId>","parameters":{"mode":"AC"}}`，头 `X-Authorization: Bearer <sim token>` | HTTP `202`；响应 `status="PENDING"`、`progressPercent=0`、`id` 非空 UUID | P0 |
| TC-EC1-012 | UC-02 MF；PBI-06（E-6） | 冒烟 / 状态机（待红灯/待执行） | TC-EC1-011 已得 `taskId` | 1) 每 1s 轮询 `GET /api/simulation/tasks/{taskId}` 至终态，上限 60s | 终态为 `SUCCEEDED`；`progressPercent=100`；`durationMs` 为整数；超 60s 未终态即 `[FAIL] E-6` | P0 |
| TC-EC1-013 | UC-04 MF（数值基线）；PBI-06（E-7） | 冒烟 / 数值容差（待红灯/待执行） | TC-EC1-012 终态 `SUCCEEDED` | 1) `GET /api/simulation/tasks/{taskId}/result`；2) 取 `loadFlow.summary.totalLossMw`（兼容 `summary.totalLossMw`） | HTTP `200`；`abs(totalLossMw - 13.393272) ≤ 1e-4` 或相对容差 `≤ 1e-4`；越界打印 actual/expected/差值并 `[FAIL] E-7` | P0 |
| TC-EC1-014 | UC-04 MF（数值基线）；PBI-06（E-7） | 冒烟 / 拓扑统计（待红灯/待执行） | 同 TC-EC1-013 结果响应 | 1) 取 `loadFlow.summary.busCount` 与 `branchCount` | `busCount=14` 且 `branchCount=20`（整数精确相等） | P0 |
| TC-EC1-015 | UC-01 AF1；PBI-06（E-8） | 冒烟 / 安全越权（待红灯/待执行） | 已有 `CUSTOMER_USER` 账号（`EC1_CUSTOMER_USER`/`EC1_CUSTOMER_PASSWORD`） | 1) 以普通用户登录得 `token`；2) `GET /api/simulation/models/built-in`，头 `X-Authorization: Bearer <customer token>` | HTTP `403`；响应 `simulationErrorCode="SIM-403-001"`（同时满足 `status=403`） | P0 |
| TC-EC1-016 | UC-01 MF、UC-02 MF；PBI-06（E-9） | 冒烟 / 退出码（待红灯/待执行） | 完整模式执行 `bash tests/qa-suite/ec1/smoke.sh` | 1) 观察汇总输出与进程退出码 | 全部断言通过才 `exit 0`；任一失败打印失败项名称与响应片段（`ec1-smoke: N check(s) failed: ...`）并 `exit 1`，阻断后续 CI 阶段 | P0 |
| TC-EC1-017 | UC-01 MF；PBI-06（E-9） | 冒烟 / 性能（待红灯/待执行） | 完整模式执行，无服务或服务就绪均可计时 | 1) 记录脚本 `start_s` 与结束时间；2) 结束时计算 wall-clock | 完整模式 wall-clock `≤ 180s`；超限 `[FAIL] E-9 ...` 并 `exit 1`（秒级完成，无服务时数秒内红灯退出） | P1 |

## 第 2 节 UC (MF/AF) × TC 覆盖追溯矩阵（本轨：tester-reg-a）

> 说明：本轨覆盖范围 = `4.4.1` 原功能回归（B-1 ~ B-8）+ EC1 冒烟扩展（E-1 ~ E-9）。本轨范围内 **Gap = 0、Blocked = 0**。
> 范围外说明：`UC-01 AF1/AF2/AF3`、`UC-02 AF1/AF2/AF3`、`UC-03 AF1/AF2/AF3`、`UC-04 AF1/AF2/AF3`、`UC-05~UC-07`、`UC-09~UC-10` 的契约/集成与 PowSyBl 数值覆盖分别归属 `tester-int`（`tests/qa-suite/integration/`）与 `tester-reg-b`（`tests/qa-suite/regression-powsybl/`）；本轨仅承载 `UC-01 MF`（登录与入口）、`UC-02 MF`（EC1 冒烟闭环）、`UC-08 MF`（管理侧角色回归）以及原系统无仿真路径的既有能力，不构成 Gap（注：`TC-EC1-015` 作为 EC1 冒烟门禁顺带验证 `UC-01 AF1` 的 `403 + SIM-403-001` 可观测点）。

| UC | 路径 | 验收要点摘要 | 覆盖 TC ID | 覆盖状态 | 备注 / 缺陷 |
| --- | --- | --- | --- | --- | --- |
| UC-01 | MF | 统一登录获取 JWT（既有三角色 + `SIMULATION_ENGINEER`）、经 `core` 鉴权、原有控制台/导航可用 | TC-REGA-001, TC-REGA-002, TC-REGA-003, TC-REGA-018, TC-REGA-019, TC-REGA-020, TC-REGA-021, TC-REGA-022, TC-REGA-029, TC-EC1-001, TC-EC1-002, TC-EC1-003, TC-EC1-006, TC-EC1-007, TC-EC1-008, TC-EC1-016, TC-EC1-017 | Covered | 冒烟闭环覆盖登录 + 仿真入口（E-1/E-2/E-3/E-9） |
| UC-02 | MF | `sim.task.req`/`sim.task.res` 全链路、`IEEE_14` AC 潮流端到端至 `SUCCEEDED` 与结果基线 | TC-EC1-011, TC-EC1-012, TC-EC1-013, TC-EC1-014, TC-EC1-016 | Covered | EC1 冒烟闭环（E-6/E-7/E-9）；`result.json` 双通道核对归 `tester-int` A-12 |
| UC-08 | MF | 管理侧账号/角色查询与既有角色归属回归（`4.4.1` 管理员能力不退化） | TC-REGA-003, TC-REGA-005 | Covered | 新建 `SIMULATION_ENGINEER` 用户与跨租户授权（UC-08 AF2）归 `tester-int` A-7/A-8 |
| PBI-06 | 回归组 B-1 | 认证与账号（登录、JWT、三角色、错误口令、管理侧账号查询） | TC-REGA-001, TC-REGA-002, TC-REGA-003, TC-REGA-004, TC-REGA-005 | Covered | `run.sh --group B-1` |
| PBI-06 | 回归组 B-2 | 设备 CRUD 与 HTTP 遥测 `temperature=42` 闭环回读 + 时序窗口查询 | TC-REGA-006, TC-REGA-007, TC-REGA-008, TC-REGA-009, TC-REGA-010 | Covered | `run.sh --group B-2` |
| PBI-06 | 回归组 B-3 | `connectivity` 协议冒烟（HTTP/MQTT/CoAP/LwM2M/SNMP）与只读保护 | TC-REGA-011, TC-REGA-012, TC-REGA-013, TC-REGA-014 | Covered | `run.sh --group B-3`；只读挂载与哈希基线记录 |
| PBI-06 | 回归组 B-4 | 规则链、平台告警与告警规则列表无退化 | TC-REGA-015, TC-REGA-016, TC-REGA-017 | Covered | `run.sh --group B-4`；`script/deploy/scenarios.py alarm` 只读复用见 README |
| PBI-06 | 回归组 B-5 | 看板前端页面、前端代理与原 `/api/ws` 通道 | TC-REGA-018, TC-REGA-019, TC-REGA-020, TC-REGA-021, TC-REGA-022 | Covered | `run.sh --group B-5` |
| PBI-06 | 回归组 B-6 | 边缘 `edgeruntime` 与后台服务（`integration-executor`/`report`）健康 | TC-REGA-023, TC-REGA-024, TC-REGA-025 | Covered | `run.sh --group B-6` |
| PBI-06 | 回归组 B-7 | `4.4.1` 109 张表迁移兼容、迁移幂等与种子数据不变 | TC-REGA-026, TC-REGA-027, TC-REGA-028 | Covered | `run.sh --group B-7`；`REGA_MIGRATE_CMD` 注入迁移命令 |
| PBI-06 | 回归组 B-8 | 部署入口（core 健康、Swagger UI、`xcontainers.sh smoke` 路径） | TC-REGA-029, TC-REGA-030, TC-REGA-031 | Covered | `run.sh --group B-8` |
| PBI-06 | EC1 冒烟 E-1 ~ E-9 | 容器健康与非 `latest` 镜像、既有基线、仿真角色登录、内置列表、实例化、AC 潮流闭环、结果容差、越权 `SIM-403-001`、汇总与退出码/耗时 | TC-EC1-001, TC-EC1-002, TC-EC1-003, TC-EC1-004, TC-EC1-005, TC-EC1-006, TC-EC1-007, TC-EC1-008, TC-EC1-009, TC-EC1-010, TC-EC1-011, TC-EC1-012, TC-EC1-013, TC-EC1-014, TC-EC1-015, TC-EC1-016, TC-EC1-017 | Covered | `bash tests/qa-suite/ec1/smoke.sh`（完整模式）与 `--fixtures-only` |

**本轨覆盖统计**：`TC-REGA-001 ~ TC-REGA-031`（31 条）+ `TC-EC1-001 ~ TC-EC1-017`（17 条）= **48 条**；本轨 UC 路径 `UC-01 MF`、`UC-02 MF`、`UC-08 MF` 与 PBI-06 全部回归组（B-1~B-8）及 EC1 扩展点（E-1~E-9）均为 `Covered`，**Gap = 0，Blocked = 0**；执行状态全部 **待红灯 / 待执行**（Stage 2 测试先行，尚未对运行中服务执行）。

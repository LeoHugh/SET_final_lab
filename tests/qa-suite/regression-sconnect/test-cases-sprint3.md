# Sprint 3（4.4.4）Stage 2 测试先行 — 轨道 B（tester-reg-a）用例与追溯矩阵

> 归属：`tester-reg-a`；落盘目录：`tests/qa-suite/regression-sconnect/` 与 `tests/qa-suite/ec1/`。
> 输入依据：`docs/02-requirements/sprint3-backlog.md` §2、§3、§4、§5.1、§5.3；`templates/交付与度量模板集.md` 第 1/2 节；`docs/03-process/流程与配置管理手册.md` 表 2、表 5。
> 版本基线：`sconnect-4.4.3` → `sconnect-4.4.4`（最终生产级交付，零 Stub / 零 Mock）；契约基线 `v1.0`（只读，未修改任何冻结契约与夹具）。
> **执行状态声明**：本文件为 Sprint 3 Stage 2 测试先行资产，所有用例均**尚未对运行中的 4.4.4 服务执行**；真实命令、退出码、日志与基线哈希以 `tests/qa-suite/regression-sconnect/run-sprint3.sh` 的运行记录与 `${TMPDIR:-/tmp}/rega-s3-logs/` 为准。不得以本文件代替执行结论。
> 编号承接：Sprint 2 末位为 `TC-REGA-057` 与 `TC-EC1-048`，本文件从 `TC-REGA-058` 与 `TC-EC1-049` 起连续编号（`TC-REGA-058 ~ TC-REGA-121` 共 64 条；`TC-EC1-049 ~ TC-EC1-064` 共 16 条；合计 80 条），与既有编号无重号。
> 断言口径：状态码精确；枚举闭合；错误码使用冻结 `SIM-xxx-xxx` 串；浮点容差 `1e-4`（绝对或相对）；整数精确相等；禁止对 JSON 做字符串化精确比对；`429`/`503` 必须同时校验无侧效应（任务表新增行 = 0、无 Kafka 消息、无共享存储对象）。
> 路径口径：运维聚合数据面默认引用 `/api/admin/simulation/ops`（`EC1_OPS_URL` / `REGA_S3_OPS_URL` 可覆盖；最终登记路径以 `reports/sprint3/` 中 `dev` 登记为准）；治理授予/撤销默认引用 `/api/admin/users/{userId}/roles/SIMULATION_ENGINEER`（`EC1_GOV_*` / `REGA_S3_GOV_*` 可覆盖）。

## 第 1 节 7 列标准测试用例表

### 1.1 4.4.1 累积回归（B-S3-1：`TC-REGA-058 ~ TC-REGA-064`）

| TC ID | 关联 UC / AC | 测试类型与方法 | 前置条件 | 测试步骤 / 输入 | 预期结果（可观测断言） | 优先级 |
| --- | --- | --- | --- | --- | --- | --- |
| TC-REGA-058 | UC-01 MF; PBI-18; AC-18-1 | 回归 / 等价类 | `4.4.4` 单机 Docker 双副本已启动；种子账号可登录 | 1) 执行 `run-sprint3.sh --group B-S3-1` 中的 `run.sh --group B-1`；2) 记录退出码与日志 | 认证与账号（登录 200、JWT、三角色、错误口令拒绝、`/api/users` 200）与 `4.4.1` 一致；命令 `exit 0` 且日志无 `[FAIL]` | P0 |
| TC-REGA-059 | UC-01 MF; PBI-18; AC-18-1 | 回归 / 功能 | 租户令牌可获取；`connectivity` HTTP 传输已启动 | 1) 执行 `run.sh --group B-2`；2) 核对设备创建、凭据、HTTP 遥测 `temperature=42` 回读与时序窗口查询 | 设备创建 200、遥测受理 200、`core` 回读 `temperature=42`、时序查询有点位；命令 `exit 0` 且日志无 `[FAIL]` | P1 |
| TC-REGA-060 | UC-01 MF; PBI-18; AC-14-9 | 回归 / 只读保护 | `deliverable/connectivity/` 只读挂载；基线哈希文件存在 | 1) 执行 `run.sh --group B-3`；2) 复算 `deliverable/connectivity` 文件树 SHA-256 并与基线文件比对 | HTTP、MQTT、CoAP、LwM2M、SNMP 监听保持；文件树摘要逐字相同（零修改）；命令 `exit 0` | P0 |
| TC-REGA-061 | UC-07 MF; PBI-18; AC-18-1 | 回归 / 功能 | 租户令牌可获取；`4.4.4` 服务已启动 | 1) 执行 `run.sh --group B-4`；2) 核对 `/api/ruleChains`、`/api/alarms`、`/api/calculatedFields` | 三个端点均 HTTP `200` 且响应含 `data` 数组；命令 `exit 0` 且日志无 `[FAIL]` | P0 |
| TC-REGA-062 | UC-01 MF; PBI-18; AC-18-1 | 回归 / 前端与协议 | `webconsole` 已启动；`/api/ws` 可达 | 1) 执行 `run.sh --group B-5`；2) 核对 webconsole 前门、`/api` 代理、看板列表与 `/api/ws` 握手 | 前端前门 200、代理与看板 200、WS 握手 `101`；命令 `exit 0` 且日志无 `[FAIL]` | P1 |
| TC-REGA-063 | UC-01 MF; PBI-18; AC-18-1 | 回归 / 服务健康 | 边缘与后台服务已启动；`deliverable/edgeruntime` 只读基线可核对 | 1) 执行 `run.sh --group B-6`；2) 核对 `edgeruntime`、`integration-executor`、`report` 健康端点；3) 核对 `edgeruntime` 行为/目录基线 | 三个健康端点 HTTP `200`；`edgeruntime` 行为不变且无越界改动；命令 `exit 0` | P1 |
| TC-REGA-064 | UC-01 MF; PBI-18; AC-18-1 | 回归 / 边界与幂等 | `psql` 或数据库容器可查询；迁移命令可用 | 1) 执行 `run.sh --group B-7`；2) 执行 `run.sh --group B-8`；3) 核对公共表数量 `>= 109` 与迁移连续两次 `exit 0` | 公共表数量 `>= 109`、四张核心表存在、迁移两次均 `exit 0`、Swagger UI `200`、`script/xcontainers.sh` 含 `smoke)` 入口；两条命令均 `exit 0` | P0 |

### 1.2 4.4.2 仿真增量回归（B-S3-2：`TC-REGA-065 ~ TC-REGA-073`）

| TC ID | 关联 UC / AC | 测试类型与方法 | 前置条件 | 测试步骤 / 输入 | 预期结果（可观测断言） | 优先级 |
| --- | --- | --- | --- | --- | --- | --- |
| TC-REGA-065 | UC-01 MF; PBI-18; AC-18-1 | 回归 / 认证与角色 | 已建 `SIMULATION_ENGINEER` 账号（`REGA_SIM_USER`，默认 `sim@sconnect.org`） | 1) `POST /api/auth/login` 提交仿真工程师账号；2) Base64URL 解码 JWT payload；3) 调用 `/api/auth/user` | HTTP `200` 且返回三段式 JWT；payload 含 `SIMULATION_ENGINEER`；`/api/auth/user` 返回 `200`；导航入口可见 | P0 |
| TC-REGA-066 | UC-03 MF; PBI-18; AC-18-1 | 回归 / 契约枚举 | 已取得 `SIMULATION_ENGINEER` 令牌 | 1) `GET /api/simulation/models/built-in`；2) 核对 `IEEE_14`、`IEEE_30`、`IEEE_118` 与 `busCount` | HTTP `200`；三项算例存在且 `busCount` 分别为 `14`、`30`、`118`，`format=XIIDM` | P0 |
| TC-REGA-067 | UC-04 MF; PBI-18; AC-16-1 | 回归 / 数值与状态机 | 已实例化 `IEEE_14` 模型；令牌可用 | 1) `POST /api/simulation/tasks` 提交 `LOAD_FLOW` 且 `parameters.mode=AC`；2) 轮询至终态；3) `GET .../result` | 提交 `202`；终态 `SUCCEEDED`、`progressPercent=100`；`loadFlow.summary.totalLossMw=13.393272 ± 1e-4`、`busCount=14`、`branchCount=20` | P0 |
| TC-REGA-068 | UC-04 MF; PBI-18; AC-18-1 | 回归 / DC 模式 | 已实例化 `IEEE_14` 模型；令牌可用 | 1) 提交 `LOAD_FLOW` 且 `parameters.mode=DC`；2) 轮询至终态；3) `GET .../result` | 提交 `202`；终态 `SUCCEEDED`；`loadFlow.mode=DC`、`converged=true`、`summary.busCount=14`、`branchCount=20` | P1 |
| TC-REGA-069 | UC-02 MF; PBI-18; AC-18-1 | 回归 / 分页 | 已存在至少 1 个历史任务；令牌可用 | 1) `GET /api/simulation/tasks?page=0&size=5` | HTTP `200`；响应含 `items`（或 `data`）数组与 `total`（或 `totalElements`）整数 | P1 |
| TC-REGA-070 | UC-02 MF; PBI-18; AC-18-1 | 回归 / 协议握手 | `core` 已启动，`/api/ws` 可达 | 1) `curl --http1.1` 向 `/api/ws` 发送 `Upgrade: websocket` 握手头；2) 查询任务详情 `status` 字段 | 握手返回 `101`；任务详情 `status` 为冻结枚举值；状态推送通道可用 | P1 |
| TC-REGA-071 | UC-01 AF1; PBI-18; AC-18-1 | 回归 / 安全越权 | 已建 `CUSTOMER_USER` 账号（默认 `customer@sconnect.org`） | 1) 普通用户登录；2) `GET /api/simulation/models/built-in` 与 `GET /api/simulation/tasks` | 两个请求均 HTTP `403` 且 `simulationErrorCode=SIM-403-001`；导航无仿真入口 | P0 |
| TC-REGA-072 | UC-01 AF2; PBI-18; AC-18-1 | 回归 / 异常鉴权 | `core` 已启动 | 1) 合法 JWT 末尾追加 1 字符构造篡改令牌；2) `GET /api/simulation/tasks` 携带篡改令牌；3) 无 `Authorization` 重放 | 篡改令牌与无令牌请求均 HTTP `401` 且 `simulationErrorCode=SIM-401-001`；无 `5xx` | P0 |
| TC-REGA-073 | UC-01 AF3; PBI-18; AC-18-1 | 回归 / 跨租户 | `tenant-b` 及其中 `SIMULATION_ENGINEER` 账号自动初始化 | 1) 以 `tenant-b` 令牌访问本租户任务的详情、结果与图形端点；2) 本租户令牌访问同一任务 | 跨租户统一 HTTP `403` 且 `simulationErrorCode=SIM-403-002`（不泄露存在性）；本租户访问仍 `200` | P0 |

### 1.3 4.4.3 增量回归（B-S3-3：`TC-REGA-074 ~ TC-REGA-095`）

| TC ID | 关联 UC / AC | 测试类型与方法 | 前置条件 | 测试步骤 / 输入 | 预期结果（可观测断言） | 优先级 |
| --- | --- | --- | --- | --- | --- | --- |
| TC-REGA-074 | UC-03 MF; PBI-18; AC-18-1 | 回归 / 上传闭环 | 令牌可用；合法 XIIDM 样本存在 | 1) `POST /api/simulation/models` 上传 XIIDM；2) 计算样本 `sha256` 与响应比对 | HTTP `201`；`sourceType=UPLOAD`、`format=XIIDM`、`sha256` 一致、`objectKey` 符合 `simulation/models/{tenantId}/{modelId}/model.xiidm` | P0 |
| TC-REGA-075 | UC-03 AF1; PBI-18; AC-18-1 | 回归 / 异常上传 | 令牌可用 | 1) 上传后缀不在白名单文件；2) 上传 `> 20971520` 字节文件 | 分别 HTTP `400` 且 `simulationErrorCode` 为 `SIM-400-002` 与 `SIM-400-004`；模型表新增行 = 0 | P0 |
| TC-REGA-076 | UC-03 AF2; PBI-17; AC-17-4 | 回归 / 安全 XXE | 令牌可用；诱饵 HTTP 端点与本地诱饵文件就绪 | 1) 上传含 DOCTYPE 外部实体/参数实体/XInclude/盲 XXE 样本；2) 观测诱饵请求与文件读取；3) 查询审计条数 | 全部 HTTP `400` + `SIM-400-003`；诱饵外连请求数 = 0、本地文件读取 = 0、共享存储新增对象 = 0、审计条数 = 拒绝次数 | P0 |
| TC-REGA-077 | UC-03 AF3; PBI-18; AC-18-1 | 回归 / 软删除 | 存在被历史任务引用的模型；令牌可用 | 1) `DELETE /api/simulation/models/{modelId}`；2) `GET /api/simulation/models/{modelId}`；3) `GET` 历史任务详情 | 删除 HTTP `204`；模型 `deleted=true`；历史任务详情仍 `200` 且 `modelSha256` 可追溯；结果文件未删除 | P1 |
| TC-REGA-078 | UC-04 AF1; PBI-17; AC-17-1 | 回归 / 参数校验 | 令牌可用；已实例化 `IEEE_14` | 1) 提交 `LOAD_FLOW` 且 `parameters.mode=INVALID`；2) 提交 `adjustments` 语义非法请求 | HTTP `400` 且 `simulationErrorCode=SIM-400-001`；任务表新增行 = 0；`details.field` 指明字段 | P0 |
| TC-REGA-079 | UC-04 AF2; PBI-18; AC-18-1 | 回归 / 不收敛标注 | 令牌可用；已构造不收敛算例（参数越界或病态网络） | 1) 提交不收敛 AC 潮流任务；2) 轮询至终态；3) 读取终态 `error` | 终态 `FAILED` 且 `error.code=SIM-422-001`、`reason=MAX_ITERATION_REACHED`；`result=null`、`progressPercent=100` | P1 |
| TC-REGA-080 | UC-04 AF3; PBI-18; AC-18-1 | 回归 / 局部工况 | 令牌可用；已实例化 `IEEE_14` | 1) 提交含非空 `adjustments` 的 `LOAD_FLOW`；2) 再提交一版不同工况；3) 对比两次任务与 `result.json` | 两次提交均 `202` 至 `SUCCEEDED`；调整参数参与计算并留存快照；两个任务结果均保留且数值可区分 | P1 |
| TC-REGA-081 | UC-05 MF; PBI-18; AC-18-1 | 回归 / N-1 功能 | 令牌可用；已实例化 `IEEE_30` 模型 | 1) 取 3 条 `BRANCH` `elementId`；2) 提交 `N1_SECURITY_ANALYSIS` 3 条故障；3) 轮询并读取结果 | 提交 `202`；终态 `SUCCEEDED`；`securityAnalysis.contingencyCount=3`；每故障含越限/安全评估结构 | P0 |
| TC-REGA-082 | UC-05 AF1; PBI-18; AC-D1 | 回归 / 缺陷复验 | 令牌可用；已实例化 `IEEE_30`；`BUG-SIM-0013` 已修复 | 1) 提交 `contingencies=[]`、缺失 `contingencies`、重复 `contingencyId`、未知 `elementId`、非法 `elementType`、`contingencyId` 空或 `>64`；2) 提交长度 `201` 与元素缺必填 | 前六类统一 HTTP `400` 且 `simulationErrorCode=SIM-400-005`；后两类 HTTP `400` 且 `SIM-400-001`；任一拒绝任务表新增行 = 0 | P0 |
| TC-REGA-083 | UC-05 AF2; PBI-18; AC-18-1 | 回归 / 容错扫描 | 令牌可用；构造含孤岛与不收敛场景的模型 | 1) 提交 N-1 任务覆盖孤岛与不收敛故障；2) 轮询至终态 | 终态 `SUCCEEDED` 或按业务 `FAILED` 且带冻结错误码；孤岛/不收敛在结果中标注且不中断其余故障扫描；`contingencyCount` 等于输入数 | P1 |
| TC-REGA-084 | UC-06 MF; PBI-18; AC-18-1 | 回归 / 图形生成 | 令牌可用；已实例化 `IEEE_14` | 1) 提交 `generateDiagram=true` 且 `diagramType=SLD` 的 `LOAD_FLOW`；2) 轮询至 `SUCCEEDED`；3) `GET .../diagram?type=SLD` | HTTP `200`、`Content-Type: image/svg+xml`、响应非空且含 `<svg`；`diagram-sld.svg` 存在于共享存储 | P0 |
| TC-REGA-085 | UC-06 AF1; PBI-17; AC-17-2 | 回归 / SVG 安全 | 已取得 TC-REGA-084 的 SVG | 1) 对 SVG 做内容扫描；2) 浏览器/DOMPurify 渲染观测 | 响应体小写扫描不含 `<script`、`onload=`、`javascript:`、`foreignobject`；渲染后 DOM `script` 节点 = 0、哨兵变量未置位 | P0 |
| TC-REGA-086 | UC-07 MF; PBI-17; AC-17-9 | 回归 / 真实告警 | `SC_SIM_ALERT_STUB=false`；令牌可用；已实例化 `IEEE_14` | 1) 记录 `/api/alarms` 告警 ID 集合；2) 提交 `branchLoadingLimitPercent=50.0` 越限任务至终态；3) 对比任务前后告警集合与 `violations` | 新增平台告警条数 = `violations` 长度且 `> 0`；新增告警含 `taskId` 与 `violationId`；既有告警未被修改/删除 | P0 |
| TC-REGA-087 | UC-07 AF1; PBI-18; AC-18-1 | 回归 / 取消状态机 | 令牌可用；存在 `PENDING` 或 `RUNNING` 任务与一个 `SUCCEEDED` 任务 | 1) `POST /api/simulation/tasks/{id}/cancel` 取消非终态任务；2) 对 `SUCCEEDED` 任务再次取消；3) 查询终态与结果端点 | 非终态取消 HTTP `202` 且终态 `CANCELLED`、`progressPercent=100`、`result=null`；`GET .../result` `409` + `SIM-409-001`；终态取消 `409` + `SIM-409-001` 且状态不回退 | P0 |
| TC-REGA-088 | UC-07 AF2; PBI-18; AC-18-1 | 回归 / 无误告警 | `SC_SIM_ALERT_STUB=false`；令牌可用；已实例化 `IEEE_14` | 1) 记录告警集合；2) 提交宽松限值（无越限，如 `branchLoadingLimitPercent=150.0`）潮流任务至终态；3) 再查告警集合 | 任务 `SUCCEEDED`；`violations=[]`；新增告警条数 = 0；既有告警 0 变化 | P1 |
| TC-REGA-089 | UC-07 AF3; PBI-18; AC-18-1 | 回归 / 模板未启用 | 告警模板未启用配置；令牌可用 | 1) 提交越限任务并等待终态；2) 查询 `/api/alarms`；3) 读取任务 `status` 与结果摘要 | 平台告警新增 = 0；越限摘要仍记录在结果/日志；任务状态正常到终态且不被阻塞 | P1 |
| TC-REGA-090 | UC-02 AF1; PBI-18; AC-18-1 | 回归 / 失败终态 | 令牌可用；准备不可解析/失败场景输入 | 1) 提交可触发解析失败的任务；2) 轮询至终态并读取 `error` | 终态 `FAILED`、`progressPercent=100`、`result=null`；`error.code` 属于冻结错误码（`SIM-400-003` 或 `SIM-422-001`）；无 `500`/无永久 `PENDING` | P1 |
| TC-REGA-091 | UC-02 AF2; PBI-18; AC-16-6 | 回归 / 超时兜底 | `SC_SIM_TASK_TIMEOUT_SECONDS=60`；令牌可用；可构造长耗时任务 | 1) 提交超过 60s 的长任务；2) 等待超时阈值并轮询至终态 | 终态 `TIMEOUT`、`error.code=SIM-408-001`、`progressPercent=100`、`result=null`；状态不回退；槽位释放 | P1 |
| TC-REGA-092 | UC-02 AF3; PBI-15; AC-15-6 | 回归 / 幂等 | 存在终态任务；可重放 `sim.task.res` 消息 | 1) 同一 `taskId` 重复投递相同及乱序旧消息；2) 查询任务状态、告警条数与 `resultSha256` | 重复/乱序消息按 `taskId` 幂等忽略；状态不回退；告警条数 = `violations` 长度不翻倍；`result.json` `sha256` 与响应 `resultSha256` 一致 | P0 |
| TC-REGA-093 | UC-06 AF2; PBI-18; AC-18-1 | 回归 / 空态与失败态 | 令牌可用；存在 `PENDING` 与 `FAILED` 任务 | 1) 打开任务详情页/请求任务详情；2) 核对空态与失败原因展示；3) 检查控制台日志 | `PENDING` 展示空态、`FAILED` 展示失败原因；页面非白屏、无未捕获异常、无 5xx | P2 |
| TC-REGA-094 | UC-06 AF3; PBI-18; AC-18-1 | 回归 / 导出 | 存在 `SUCCEEDED` 任务及其结果与 SVG | 1) 导出结果 JSON 与 SVG；2) 计算导出文件 `sha256` 与 `resultSha256`/共享存储文件比对 | 导出文件非空且可解析；JSON `sha256` 与 `resultSha256` 一致；SVG 字节一致；导出无越权数据 | P1 |
| TC-REGA-095 | UC-05 AF3; PBI-14; AC-14-11 | 回归 / 限流合流 | `SC_SIM_RATE_LIMIT_ENABLED=true`；双副本容量 24；令牌可用 | 1) 以近同时提交（间隔 `<= 200 ms`）饱和系统容量；2) 提交 `contingencies=200` 的大批量 N-1 合法请求；3) 记录状态码与响应体 | 超限请求 HTTP `429` + `simulationErrorCode=SIM-429-001`；任务表新增行 = 0、`sim.task.req` 新增 = 0；不返回 `501`；非超限请求 `202` | P0 |

### 1.4 累积全量回归与证据（B-S3-4：`TC-REGA-096`）

| TC ID | 关联 UC / AC | 测试类型与方法 | 前置条件 | 测试步骤 / 输入 | 预期结果（可观测断言） | 优先级 |
| --- | --- | --- | --- | --- | --- | --- |
| TC-REGA-096 | UC-02 MF; PBI-18; AC-18-1 | 回归 / 累积全量 | `4.4.4` 单机 Docker 双副本已启动；三套基线账号可用；`REGA_MIGRATE_CMD` 已注入 | 1) 执行 `run.sh` 全量（`B-1 ~ B-8`）；2) 执行 `run-sprint2.sh` 全量（`B-S2-1 ~ B-S2-6`）；3) 执行 `run-sprint3.sh` 全量（`B-S3-1 ~ B-S3-12`）；4) 汇总退出码与日志 `[FAIL]` 计数 | 三条命令均 `exit 0`；通过率 `100%`、失败数 `= 0`、`SKIP = 0`、`[FAIL]` 计数 `= 0`；`4.4.1` + `4.4.2` + `4.4.3` 用例全部纳入且全绿；失败项落缺陷单 | P0 |

### 1.5 双副本 HA 演练（B-S3-5：`TC-REGA-097 ~ TC-REGA-102`）

| TC ID | 关联 UC / AC | 测试类型与方法 | 前置条件 | 测试步骤 / 输入 | 预期结果（可观测断言） | 优先级 |
| --- | --- | --- | --- | --- | --- | --- |
| TC-REGA-097 | UC-10 MF; PBI-15; AC-15-1 | 性能 / 编排契约 | `docker compose` 与 `docker compose config` 可用；`4.4.4` 镜像本机已载入 | 1) 执行 `docker compose -f script/deploy/compose.yml config` 归档；2) 核对 `simulation-service-1` 与 `simulation-service-2` 定义；3) `docker inspect` 两容器环境变量与资源配额 | 两容器同镜像 `sconnect/simulation:4.4.4`、同 11 项开关与 3 项并发配置、同组 `simulation-service`、同共享卷；`restart: always`；healthcheck `5s/3s/3/30s`；`cpus <= 2`、`mem_limit <= 1.5g`；无 `latest`；无 Nginx 路由；env 差异项 = 0 | P0 |
| TC-REGA-098 | UC-10 MF; PBI-15; AC-15-2 | 功能 / 分组与分区 | Kafka 容器可达；双副本消费组已入组 | 1) 执行 `kafka-topics.sh --describe --topic sim.task.req`；2) 执行 `kafka-consumer-groups.sh --describe --group simulation-service` | `sim.task.req` 分区数 `>= 2`；消费组 `simulation-service` 成员数 = `2` 且各至少分配 1 个分区、无未分配分区；`sim.task.req` Key = `taskId` | P0 |
| TC-REGA-099 | UC-10 MF; PBI-15; AC-15-3 | 性能 / 故障注入 | 双副本健康；`t0` 前系统在飞任务清空；演练脚本就绪 | 1) 记录 `t0 = date +%s.%N`；2) 对 `simulation-service-1` 执行 `docker kill`；3) 在接管窗口内提交 `>= 20` 次合法任务并轮询；4) 记录成功/失败数与退出码 | 新提交任务成功率 `100%`（0 失败、0 永久 `PENDING`）；全部到达冻结终态；命令退出码 `0`；时间戳与命令归档 | P0 |
| TC-REGA-100 | UC-10 MF; PBI-15; AC-15-3 | 性能 / 接管语义 | 存在被 `simulation-service-1` 处理且未确认的 `RUNNING` 任务 | 1) 在任务 `RUNNING` 时执行 `docker kill simulation-service-1`；2) 轮询该任务至终态；3) 核对 `GET .../result` 与共享存储文件 | 存活副本经重平衡接管并到达终态（`SUCCEEDED` 或按业务 `FAILED` 带冻结错误码）；无永久 `RUNNING`；REST 与结果文件一致 | P0 |
| TC-REGA-101 | UC-10 MF; PBI-15; AC-15-4 | 性能 / MTTR 单次 | 双副本健康；演练前置稳定 `>= 60s` | 1) 记录 `t0 = docker kill 返回时刻`；2) 轮询 `simulation-service-1` `/actuator/health=UP` 且消费者组成员数 = 2；3) 计算 `t1 - t0` | `t1 - t0 <= 30 s`；记录时间戳、命令与日志于 `reports/sprint3/`；超限记 `BUG` 并复测 | P0 |
| TC-REGA-102 | UC-10 MF; PBI-15; AC-15-4 | 性能 / MTTR 三轮 | 按 AC-15-4 口径执行；每轮间隔 `>= 60s` 恢复稳定 | 1) 连续 3 轮执行 `docker kill simulation-service-1`；2) 每轮记录 `t0`、`t1` 与 `t1 - t0`；3) 取 3 次最大值 | 3 轮 MTTR 均 `<= 30 s` 且最大值 `<= 30 s`；每轮归档命令、时间戳与日志；无重复任务/结果覆盖 | P0 |

### 1.6 恢复与自动入组（B-S3-6：`TC-REGA-103 ~ TC-REGA-104`）

| TC ID | 关联 UC / AC | 测试类型与方法 | 前置条件 | 测试步骤 / 输入 | 预期结果（可观测断言） | 优先级 |
| --- | --- | --- | --- | --- | --- | --- |
| TC-REGA-103 | UC-10 AF2; PBI-15; AC-15-5 | 功能 / 自动恢复 | 已执行单副本强杀或停止；另一副本存活 | 1) 恢复被停副本（`docker start` 或 `restart: always` 自动拉起）；2) 观测消费者组成员与分区分配；3) 记录重新入组耗时 | 无需人工干预即重新加入 `simulation-service` 消费组并分摊分区；成员数恢复为 `2`；`/actuator/health=UP` | P0 |
| TC-REGA-104 | UC-10 AF2; PBI-15; AC-15-5 | 功能 / 幂等与不重复 | 双副本已恢复并稳定 | 1) 重新入组后提交 `>= 10` 次合法任务；2) 核对两副本各自完成记录；3) 核对告警与 `result.json` 哈希 | 两副本均有 `>= 1` 次完成记录；无重复消费导致的结果覆盖、无重复告警（`taskId + violationId` 去重）；`resultSha256` 与文件一致 | P0 |

### 1.7 降级演练（B-S3-7：`TC-REGA-105 ~ TC-REGA-108`）

| TC ID | 关联 UC / AC | 测试类型与方法 | 前置条件 | 测试步骤 / 输入 | 预期结果（可观测断言） | 优先级 |
| --- | --- | --- | --- | --- | --- | --- |
| TC-REGA-105 | UC-10 AF1; PBI-14; AC-14-7 | 性能 / 熔断降级 | 双副本健康；令牌可用；任务表基线与告警基线已记录 | 1) `docker stop simulation-service-1 simulation-service-2`；2) 计时并 `POST /api/simulation/tasks` 合法请求；3) 比对任务表新增行与 Kafka 消息 | `POST` 返回 `503` + `simulationErrorCode=SIM-503-001`；墙钟响应时间 `<= 2 s`；任务表新增行 = 0、无 `sim.task.req`、不伪造成功；触发运维告警 + 审计含降级时刻与 `replicaHealth` | P0 |
| TC-REGA-106 | UC-10 AF1; PBI-14; AC-14-8 | 功能 / 降级期查询与取消 | 双副本全停；存在既有 `PENDING`/`RUNNING` 任务 | 1) `GET /api/simulation/tasks/{taskId}`；2) `POST .../cancel`；3) 立即查询任务状态 | 既有任务查询仍 `200`；取消返回 `202` 且不谎报 `CANCELLED`（保持原状态直至服务端裁决）；终态不回退 | P0 |
| TC-REGA-107 | UC-10 AF1; PBI-14; AC-14-8 | 功能 / Saga 兜底 | 双副本全停；非终态任务 `createdAt + 60 s` 已到 | 1) 等待 `60 s` 超时与 Saga 补偿窗口；2) 轮询任务状态与 `error` | 非终态任务被置 `TIMEOUT` + `SIM-408-001` + `progressPercent=100` + `result=null`；终态一旦写入不回退；无重复终态 | P0 |
| TC-REGA-108 | UC-10 AF1; PBI-14; AC-14-9 | 功能 / 主业务零受阻 | 双副本全停状态持续 `>= 5 min`；主业务回归脚本就绪 | 1) 降级全程执行 `run.sh` 主业务断言（登录/设备/遥测/规则链/告警/看板/边缘同步）；2) 统计失败数与告警漏报/误报；3) 核对 `deliverable/connectivity` 哈希 | 主业务 100% 正常（失败 = 0）；`connectivity` 设备接入/遥测入库正常；`edgeruntime` 云边同步正常；原设备告警 0 漏报 0 误报；`connectivity/` 零修改 | P0 |

### 1.8 角色治理回归（B-S3-8：`TC-REGA-109 ~ TC-REGA-111`）

| TC ID | 关联 UC / AC | 测试类型与方法 | 前置条件 | 测试步骤 / 输入 | 预期结果（可观测断言） | 优先级 |
| --- | --- | --- | --- | --- | --- | --- |
| TC-REGA-109 | UC-08 MF; PBI-13; AC-13-2 | 功能 / 授权即时生效 | `SYS_ADMIN` 或 `TENANT_ADMIN` 令牌可用；目标用户存在且当前无 `SIMULATION_ENGINEER` | 1) 调用治理入口授予目标用户 `SIMULATION_ENGINEER`；2) 目标用户下一次请求（或令牌刷新）后 `GET /api/simulation/models`；3) `POST /api/simulation/tasks` 提交 `LOAD_FLOW` | 授予成功（`200`/`201`/`204`）且 `<= 5 s` 或下一请求生效；`GET /api/simulation/models` `200`；任务提交 `202` + `PENDING`；角色绑定经 `core/dao` 落主库；写审计含 `operatorId`/`targetUserId`/`targetTenantId`/`action`/`result`/`traceId`/`occurredAt` | P0 |
| TC-REGA-110 | UC-08 AF1; PBI-13; AC-13-3 | 功能 / 撤权即时生效 | 目标用户已持有 `SIMULATION_ENGINEER` 且已签发旧 JWT | 1) 撤销目标用户 `SIMULATION_ENGINEER`；2) 使用旧 JWT 在 `<= 5 s` 或下一次请求访问全部 `/api/simulation/**`（模型/任务/结果/图形/取消）；3) 检查导航与审计 | 全部仿真端点 HTTP `403` + `SIM-403-001`；旧 JWT 不再以旧角色通过；导航仿真入口消失；撤权写审计且条数 = 1 | P0 |
| TC-REGA-111 | UC-08 AF2; PBI-13; AC-13-5 | 安全 / 跨租户授权 | `TENANT_ADMIN` 令牌可用；存在他租户目标用户 | 1) `TENANT_ADMIN` 对他租户用户授予/撤销 `SIMULATION_ENGINEER`；2) `SYS_ADMIN` 合法跨租户治理一次；3) 核对目标租户角色绑定行数、安全审计与响应 | `TENANT_ADMIN` 跨租户操作 HTTP `403` + `SIM-403-002`；目标租户角色绑定新增/删除行 = 0；安全审计条数 = 1 含拒绝原因码与 `traceId`；`SYS_ADMIN` 合法调用成功并写审计（操作者与目标租户分别记录）；响应不泄露目标用户存在性 | P0 |

### 1.9 挂账项 2 与干净卷复现（B-S3-9：`TC-REGA-112 ~ TC-REGA-113`）

| TC ID | 关联 UC / AC | 测试类型与方法 | 前置条件 | 测试步骤 / 输入 | 预期结果（可观测断言） | 优先级 |
| --- | --- | --- | --- | --- | --- | --- |
| TC-REGA-112 | UC-01 MF; PBI-18; AC-D2 | 功能 / 幂等初始化 | `script/xinfra.sh` 可执行；PostgreSQL 可达 | 1) 连续执行 2 次 `bash script/xinfra.sh seed`；2) 查询 `sconnect_edge` 库 `information_schema.tables` 表数；3) 查询 `to_regclass('public.queue')` | 两次 `seed` 均 `exit 0`；`sconnect_edge` 表数 = `95` 且两次不变；`public.queue` 存在；无手工 DDL；审计/日志无错误 | P0 |
| TC-REGA-113 | UC-01 MF; PBI-18; AC-15-8 | 功能 / 干净卷复现 | 干净卷/干净环境；镜像 `4.4.4` 已在本机 | 1) 执行 `bash script/xinfra.sh reset --up --seed`；2) 执行 `bash script/xcontainers.sh up`；3) 验证 `sconnect-edge-1` `:28290/actuator/health` 与 `psql` 表计数；4) 从起栈到 EC1 完整模式计时 | 一键拉起全栈 `exit 0`；`sconnect_edge` 95 表（含 `public.queue`）自动创建、`seed` 两次幂等；`sconnect-edge-1` 健康 `200` + `status=UP`；表计数 = `95`；无手工 DDL；从起栈至 EC1 完整模式 `exit 0` 总耗时 `<= 10 min` | P0 |

### 1.10 原链路隔离（B-S3-10：`TC-REGA-114`）

| TC ID | 关联 UC / AC | 测试类型与方法 | 前置条件 | 测试步骤 / 输入 | 预期结果（可观测断言） | 优先级 |
| --- | --- | --- | --- | --- | --- | --- |
| TC-REGA-114 | UC-07 AF2; PBI-18; AC-14-9 | 回归 / 隔离对照 | `SC_SIM_ALERT_STUB=false`；租户令牌可用；`script/deploy/scenarios.py` 只读可用 | 1) 记录任务前设备告警集合并提交仿真越限任务；2) 对比告警集合；3) 以 `CORE_URL` 与 `HTTP_TRANSPORT_URL` 执行 `python3 script/deploy/scenarios.py alarm` | 仿真告警不串扰设备告警（既有设备告警 0 变化、0 漏报、0 误报）；`scenarios.py alarm` `exit 0` 且输出 `all checks passed`；新增仿真告警均关联 `taskId` 与 `violationId` | P0 |

### 1.11 EC1 冒烟升级（B-S3-11：`TC-REGA-115 ~ TC-REGA-116`）

| TC ID | 关联 UC / AC | 测试类型与方法 | 前置条件 | 测试步骤 / 输入 | 预期结果（可观测断言） | 优先级 |
| --- | --- | --- | --- | --- | --- | --- |
| TC-REGA-115 | UC-02 MF; PBI-18; AC-18-2 | 冒烟 / 重复性 | `4.4.4` 单机 Docker 全栈已启动；`ec1/smoke.sh` 完整模式可运行 | 1) 连续 3 次执行 `bash tests/qa-suite/ec1/smoke.sh`；2) 每次记录退出码与起止时间 | 连续 3 次均 `exit 0`、`0 FAIL / 0 SKIP`；每次 wall-clock `<= 180 s`；三次日志归档 `reports/sprint3/stage4-logs/` 或日志目录 | P0 |
| TC-REGA-116 | UC-02 MF; PBI-18; AC-18-2 | 冒烟 / 扩展断言完整性 | 同 TC-REGA-115；`EC1_SIM_INTERNAL_URL`/`EC1_INTERNAL_TOKEN` 等环境变量按需注入 | 1) 执行 `bash tests/qa-suite/ec1/smoke.sh`；2) 核对输出覆盖 `E-1 ~ E-14`；3) 核对 0 `[FAIL]` 0 `[skip]` | 输出含 `E-1` 至 `E-14` 全部步骤；`0 FAIL / 0 SKIP`；异常时脚本打印失败项并 `exit 1`；总耗时 `<= 180 s`；`E-11` 双副本健康与镜像 `4.4.4`、`E-12` 限流 `429` + `SC_SIM_RATE_LIMIT_ENABLED=true`、`E-13` Ops 指标、`E-14` 角色治理断言均执行 | P0 |

### 1.12 存量未执行项清零（B-S3-12：`TC-REGA-117`）

| TC ID | 关联 UC / AC | 测试类型与方法 | 前置条件 | 测试步骤 / 输入 | 预期结果（可观测断言） | 优先级 |
| --- | --- | --- | --- | --- | --- | --- |
| TC-REGA-117 | UC-01 MF; PBI-18; AC-18-9 | 回归 / 未执行项复跑 | Sprint 2 `NOT_EXECUTED` 清单与复测命令已归档 | 1) 逐条复跑 Sprint 2 `NOT_EXECUTED` 项；2) 记录命令、退出码与日志；3) 登记剩余未执行项 | `NOT_EXECUTED` 清单 = 0；每条复跑命令 `exit 0` 且日志归档；若仍有未执行项须显式落盘原因与复测命令（不得写“通过”）；三轨脚本口径对齐（显式 `mode`、退出码传递、凭据不落日志、容器内 `psql` 封装） | P1 |

### 1.13 内存零 OOM 与最终交付包复核（`TC-REGA-118 ~ TC-REGA-121`）

| TC ID | 关联 UC / AC | 测试类型与方法 | 前置条件 | 测试步骤 / 输入 | 预期结果（可观测断言） | 优先级 |
| --- | --- | --- | --- | --- | --- | --- |
| TC-REGA-118 | UC-09 AF1; PBI-14; AC-14-5 | 性能 / 内存与 OOM | `SC_SIM_RATE_LIMIT_ENABLED=true`；双副本健康；阶梯并发脚本就绪 | 1) 执行阶梯并发 `1 → 12 → 24 → 48`（每档 `>= 1 min`、间隔 `<= 200 ms`）并触发 `429`；2) 采样 `docker inspect` OOMKilled 与 `docker stats` 内存峰值；3) 抓取两副本 `executor_active_threads`/`executor_queued_tasks` 与日志 | 两副本与 `core`、`sconnect-edge-1` 全程 `OOMKilled=false`；两副本内存 `<= 1.5 GiB` 且 `active <= 2`、`queued <= 10`；`core`/`edge` 内存峰值 `<=` 容器上限 `95%`；无 `OutOfMemoryError` 日志；采样与命令归档 | P0 |
| TC-REGA-119 | UC-01 MF; PBI-18; AC-18-5 | 功能 / 交付包镜像 | 三镜像已构建；Docker CLI 可用 | 1) `docker images` 核对 `sconnect/app:4.4.4`、`sconnect/simulation:4.4.4`、`sconnect/webconsole:4.4.4`；2) 归档 `docker inspect` Digest 与体积；3) 扫描运行容器镜像无 `latest`；4) 核对 Tag 链不可变 | 三镜像均为 `4.4.4` 且存在完整 `sha256` Digest；体积相对 `4.4.3` 基线（5.23 GB / 609 MB / 137 MB）增幅 `<= 10%`；无 `latest`；Tag 链 `4.4.1 → 4.4.2 → 4.4.3 → 4.4.4` 不可变且无 `tag -f` | P0 |
| TC-REGA-120 | UC-01 MF; PBI-18; AC-15-11 | 功能 / 构建与目录边界 | 仓库只读约束生效；构建产物与依赖树可查 | 1) 检查 `deliverable/productservices/src/pom.xml` 的 `artifactId=simulation` 与产物镜像名；2) 检查不存在 `deliverable/productservices/simulation-service/`；3) 检查仓库无 `src/test/`；4) 检查 `core` 依赖树无 `powsybl` 且 `simulation-service` 无 PostgreSQL/Cassandra 驱动；5) 检查 PowSyBl Groovy 未启用 | `artifactId=simulation`；无 `productservices/simulation-service/`；无 `src/test/`；`core` 依赖树 `powsybl` 命中 = 0；`simulation-service` 无 DB 驱动；Groovy 脚本未启用；`deliverable/connectivity/` 零修改、`edgeruntime` 行为不变；证据归档 | P0 |
| TC-REGA-121 | UC-09 AF2; PBI-13; AC-13-12 | 性能 / 健康失败与自愈 | 双副本健康；healthcheck `interval=5s`/`timeout=3s`/`retries=3`/`start_period=30s`；运维面板可观测 | 1) 向 `simulation-service-1` 注入故障（容器内杀进程或使健康探针失败）；2) 观测运维面板标红时间、运维告警与审计；3) 等待 `restart: always` 拉起并记录恢复 | `<= 15 s` 内运维面板将该副本标红并生成运维告警 + 审计（含副本名、时刻、原因）；容器自动重启恢复；恢复后 `/actuator/health=UP` 且重新入组；`core` 无未处理 `500`、无状态回退 | P0 |

### 1.14 EC1 冒烟升级断言（E-11 ~ E-14：`TC-EC1-049 ~ TC-EC1-064`）

| TC ID | 关联 UC / AC | 测试类型与方法 | 前置条件 | 测试步骤 / 输入 | 预期结果（可观测断言） | 优先级 |
| --- | --- | --- | --- | --- | --- | --- |
| TC-EC1-049 | UC-10 MF; PBI-15; AC-15-1 | 冒烟 / 双副本容器 | Docker 可达；`simulation-service-1` 与 `simulation-service-2` 已编排 | 1) `docker inspect --format '{{.State.Status}}/{{.State.Health.Status}}' simulation-service-1` | 容器 `simulation-service-1` 存在且状态为 `running/healthy`；否则打印 `FAIL: E-11` 并最终 `exit != 0` | P0 |
| TC-EC1-050 | UC-10 MF; PBI-15; AC-15-1 | 冒烟 / 双副本容器 | Docker 可达；双副本已编排 | 1) `docker inspect --format '{{.State.Status}}/{{.State.Health.Status}}' simulation-service-2` | 容器 `simulation-service-2` 存在且状态为 `running/healthy`；否则打印 `FAIL: E-11` 并最终 `exit != 0` | P0 |
| TC-EC1-051 | UC-10 MF; PBI-15; AC-15-9 | 冒烟 / 健康含 KLU | 双副本容器运行；health 端点可观测 | 1) 分别获取两副本 `/actuator/health`；2) 校验 `status=UP` 且 KLU 自检为 UP | 两副本均 `200 UP` 且健康体含 KLU 自检通过标记；任一为 `DOWN` 或缺 KLU 判失败 | P0 |
| TC-EC1-052 | UC-10 MF; PBI-15; AC-15-2 | 冒烟 / 消费组与分区 | Kafka 容器与双副本可达 | 1) `kafka-consumer-groups.sh --describe --group simulation-service`；2) `kafka-topics.sh --describe --topic sim.task.req` | 消费组 `simulation-service` 成员数 = `2` 且各成员至少分配 1 个分区；`sim.task.req` 分区数 `>= 2`；否则打印 `FAIL: E-11` | P0 |
| TC-EC1-053 | UC-10 MF; PBI-15; AC-15-1 | 冒烟 / 镜像约束 | Docker 可达；三容器与双副本运行中 | 1) `docker ps --format '{{.Image}}'`；2) 核对 `sconnect/simulation:4.4.4`、`sconnect/app:4.4.4`、`sconnect/webconsole:4.4.4` 存在且无 `:latest`/未打标 | 三镜像 Tag 均为 `4.4.4`；运行镜像无 `latest`；否则 `FAIL: E-11` 并 `exit != 0` | P0 |
| TC-EC1-054 | UC-09 AF1; PBI-14; AC-14-1 | 冒烟 / 开关校验 | 双副本与 `core` 容器运行；Docker 可达 | 1) 读取 `simulation-service-1`、`simulation-service-2` 与 `core` 容器环境变量 `SC_SIM_RATE_LIMIT_ENABLED`；2) 核对 11 项开关终值 | 两副本与 `core` 的 `SC_SIM_RATE_LIMIT_ENABLED=true`；`SC_SIM_ALERT_STUB=false`；其余 9 项与 §3.1 终值一致（逐项比对差异项 = 0）；否则 `FAIL: E-12` | P0 |
| TC-EC1-055 | UC-09 AF1; PBI-14; AC-14-2 | 冒烟 / 限流 429 | 双副本健康；容量 = 24；`SIMULATION_ENGINEER` 令牌可用；已实例化 `IEEE_30` | 1) 以近同时提交（间隔 `<= 200 ms`）25 个 `IEEE_30` 40 故障 N-1 合法任务；2) 统计 HTTP 状态码分布；3) 校验 `429` 响应体 | 至少 1 次 HTTP `429` 且 `simulationErrorCode=SIM-429-001`；其余为 `202`；无 `501`；否则 `FAIL: E-12` | P0 |
| TC-EC1-056 | UC-09 AF1; PBI-14; AC-14-3 | 冒烟 / 终态收敛 | 已执行 TC-EC1-055 提交 | 1) 轮询全部 `202` 任务至终态；2) 统计终态分布与永久 `PENDING` 数量 | 全部已受理任务在预算内到达冻结终态（`SUCCEEDED`/`FAILED`/`TIMEOUT`/`CANCELLED`）；永久 `PENDING` = 0；否则 `FAIL: E-12` | P0 |
| TC-EC1-057 | UC-09 AF1; PBI-14; AC-14-2 | 冒烟 / 无侧效应 | 已触发 `429` 响应 | 1) 校验 `429` 响应体字段 `status`/`message`/`errorCode`/`timestamp`/`simulationErrorCode`/`traceId`/`details`；2) 对比任务表与 Kafka 消息新增 | 7 字段齐全、`status=429`、`message` 非空、`traceId` 非空；被拒请求任务表新增行 = 0、`sim.task.req` 消息新增 = 0、无共享存储对象、无告警 | P0 |
| TC-EC1-058 | UC-09 MF; PBI-13; AC-13-7 | 冒烟 / Ops 聚合 | `TENANT_ADMIN` 令牌可用；运维数据面路径可达（默认 `/api/admin/simulation/ops`，`EC1_OPS_URL` 可覆盖） | 1) `GET $EC1_OPS_URL` 携带 `TENANT_ADMIN` 令牌；2) 解析响应逐副本结构 | HTTP `200`；响应含 `simulation-service-1` 与 `simulation-service-2` 两组数据，每组含健康、活跃线程、队列深度、P95 耗时、JVM 堆内存 5 项指标；否则 `FAIL: E-13` | P0 |
| TC-EC1-059 | UC-09 MF; PBI-13; AC-13-7 | 冒烟 / Ops 角色鉴权 | `CUSTOMER_USER` 与 `SIMULATION_ENGINEER` 令牌可用 | 1) 分别以 `CUSTOMER_USER`、`SIMULATION_ENGINEER` 请求 `GET $EC1_OPS_URL` | 两者均 HTTP `403` 且 `simulationErrorCode=SIM-403-001`；否则 `FAIL: E-13` | P0 |
| TC-EC1-060 | UC-01 AF2; PBI-13; AC-13-7 | 冒烟 / 未登录 | Ops 数据面可达 | 1) 不带令牌请求 `GET $EC1_OPS_URL` | HTTP `401` 且 `simulationErrorCode=SIM-401-001`；否则 `FAIL: E-13` | P0 |
| TC-EC1-061 | UC-09 MF; PBI-13; AC-13-8 | 冒烟 / Prometheus 指标 | 双副本运行；Actuator 端点可达（`EC1_SIM1_METRICS_URL`/`EC1_SIM2_METRICS_URL` 或 Docker 内网） | 1) 分别获取两副本 `GET /actuator/prometheus`；2) 检查指标族与空载上限 | 两副本均含 `jvm_memory_used_bytes`、`executor_active_threads`、`executor_queued_tasks`；空载 `active <= 2`、`queued <= 10`；量纲非负；否则 `FAIL: E-13` | P0 |
| TC-EC1-062 | UC-08 MF; PBI-13; AC-13-2 | 冒烟 / 治理授予即时生效 | `SYS_ADMIN`/`TENANT_ADMIN` 令牌可用；目标用户可临时授予；治理路径可达（`EC1_GOV_*` 可覆盖） | 1) 为目标用户授予 `SIMULATION_ENGINEER`；2) `<= 5 s` 内目标用户重新登录并 `POST /api/simulation/tasks`（`LOAD_FLOW`/`AC`，内置 `IEEE_14` 模型） | 授予成功（`200`/`201`/`204`）；`<= 5 s` 内任务提交 HTTP `202`；否则 `FAIL: E-14` | P0 |
| TC-EC1-063 | UC-08 AF1; PBI-13; AC-13-3 | 冒烟 / 治理撤销与审计 | 已执行 TC-EC1-062 授予；目标用户旧 JWT 已签发 | 1) 撤销目标用户 `SIMULATION_ENGINEER`；2) 使用旧 JWT 调用 `/api/simulation/models/built-in` 与 `/api/simulation/tasks`；3) 查询审计记录并统计本次授予/撤销条数 | 撤权成功；旧 JWT 两请求均 HTTP `403` + `simulationErrorCode=SIM-403-001`；审计新增条数 `>= 2`（授予 + 撤销）；否则 `FAIL: E-14` | P0 |
| TC-EC1-064 | UC-02 MF; PBI-18; AC-18-2 | 冒烟 / 汇总与退出码 | 完整模式 E-1 ~ E-14 已执行 | 1) 汇总 `E-1 ~ E-14` 断言结果与 `FAIL`/`SKIP` 计数；2) 计算 wall-clock；3) 检查退出码 | 全部断言通过才 `exit 0`；任一失败输出失败项名称与响应片段并 `exit != 0`；`0 FAIL / 0 SKIP`；总时长 `<= 180 s` | P0 |

## 第 2 节 UC (MF/AF) × TC 覆盖追溯矩阵（轨道 B）

> 填写规则：每条 UC 路径占一行，`覆盖 TC ID` 仅引用第 1 节实际存在的编号；`覆盖状态` 全部 `Covered`；本轨 `Gap = 0`、`Blocked = 0`。第 1 节每个 TC 至少回链以下一行。

| UC | 路径 | 验收要点摘要 | 覆盖 TC ID | 覆盖状态 | 备注 / 缺陷 |
| --- | --- | --- | --- | --- | --- |
| UC-01 | MF | 统一登录、按角色渲染导航、经 `core` 鉴权；4.4.1 认证/设备/遥测/协议/看板/边缘/部署基线保持 | TC-REGA-058, TC-REGA-059, TC-REGA-060, TC-REGA-062, TC-REGA-063, TC-REGA-064, TC-REGA-065, TC-REGA-112, TC-REGA-113, TC-REGA-117, TC-REGA-119, TC-REGA-120 | Covered | 4.4.1 累积回归 + 最终交付包复核 |
| UC-01 | AF1 | 普通用户无菜单且直调 `403` + `SIM-403-001` | TC-REGA-071 | Covered | 4.4.2 越权回归保持 |
| UC-01 | AF2 | JWT 过期/篡改/缺失 → `401` + `SIM-401-001` | TC-REGA-072, TC-EC1-060 | Covered | 仿真端点与 Ops 数据面 |
| UC-01 | AF3 | 跨租户访问他人任务 `403` + `SIM-403-002` | TC-REGA-073 | Covered | `tenant-b` 自动初始化 |
| UC-02 | MF | `PENDING` → Kafka → 求解 → 结果回写 → WS 推送；双副本闭环 | TC-REGA-069, TC-REGA-070, TC-REGA-096, TC-REGA-115, TC-REGA-116, TC-EC1-064 | Covered | 累积全量与 EC1 3 次 |
| UC-02 | AF1 | 求解/解析失败回传 `FAILED` 与结构化错误码 | TC-REGA-090 | Covered | 满队列 `QUEUE_FULL` 归轨道 A |
| UC-02 | AF2 | 超时中断并标记 `TIMEOUT` + `SIM-408-001` | TC-REGA-091 | Covered | 降级期 Saga 兜底另见 TC-REGA-107 |
| UC-02 | AF3 | 重复消费按 `taskId` 幂等，不重复写库/告警 | TC-REGA-092 | Covered | 重平衡期幂等 |
| UC-03 | MF | 内置 IEEE 14/30/118 与安全上传模型 | TC-REGA-066, TC-REGA-074 | Covered | 4.4.2/4.4.3 回归 |
| UC-03 | AF1 | 非白名单后缀或 >20MB → `400` + `SIM-400-002`/`SIM-400-004` | TC-REGA-075 | Covered | 无副作用 |
| UC-03 | AF2 | XXE/畸形拓扑拦截并记审计 | TC-REGA-076 | Covered | 零外连、零本地读取 |
| UC-03 | AF3 | 历史引用模型逻辑软删除，历史任务可追溯 | TC-REGA-077 | Covered | `deleted=true` |
| UC-04 | MF | AC/DC 潮流提交、收敛与结果展示 | TC-REGA-067, TC-REGA-068 | Covered | `totalLossMw=13.393272 ± 1e-4` |
| UC-04 | AF1 | 非法参数提交前拦截 `400` + `SIM-400-001` | TC-REGA-078 | Covered | `adjustments` 语义与 schema |
| UC-04 | AF2 | 不收敛返回 `MAX_ITERATION_REACHED`（`SIM-422-001`） | TC-REGA-079 | Covered | 终态 `FAILED` |
| UC-04 | AF3 | 局部工况重算并保留新旧快照 | TC-REGA-080 | Covered | 两次任务均留存 |
| UC-05 | MF | N-1 批量扫描与越限清单（`VariantManager` 复用保持） | TC-REGA-081 | Covered | `VariantManager` 复用归轨道 C |
| UC-05 | AF1 | 故障集空/缺失/重复/元件不存在/类型非法 → `400` + `SIM-400-005` | TC-REGA-082 | Covered | 挂账项 1 / `BUG-SIM-0013` 复验 |
| UC-05 | AF2 | 孤岛/不收敛标注且不中断扫描 | TC-REGA-083 | Covered | 容错继续 |
| UC-05 | AF3 | 大批量 N-1 触发配额限制 → `429` + `SIM-429-001` | TC-REGA-095, TC-EC1-055 | Covered | Sprint 3 新增限流合流 |
| UC-06 | MF | SVG 消毒渲染与 ECharts 图表 | TC-REGA-084 | Covered | 生成与获取端到端 |
| UC-06 | AF1 | 含脚本 SVG 被消毒，零 XSS 执行 | TC-REGA-085 | Covered | 内容扫描 + DOM 断言 |
| UC-06 | AF2 | `PENDING`/`FAILED` 展示空态/失败原因，非白屏 | TC-REGA-093 | Covered | 前端回归 |
| UC-06 | AF3 | 导出结果 JSON 与 SVG 到本地 | TC-REGA-094 | Covered | `sha256` 一致 |
| UC-07 | MF | 进度 WS 追踪与越限告警联动（真实告警） | TC-REGA-061, TC-REGA-086 | Covered | 平台真实 `Alarm` 落库 |
| UC-07 | AF1 | 取消 `PENDING`/`RUNNING` → `CANCELLED` 并释放槽位 | TC-REGA-087 | Covered | 终态取消 `409` + `SIM-409-001` |
| UC-07 | AF2 | 无越限不误告警；原设备告警链路不串扰 | TC-REGA-088, TC-REGA-114 | Covered | 仿真/设备告警隔离 |
| UC-07 | AF3 | 告警模板未启用仅记录越限摘要，不影响任务状态 | TC-REGA-089 | Covered | 任务状态不受影响 |
| UC-08 | MF | 授予 `SIMULATION_ENGINEER` 与租户归属调整，变更即时生效 | TC-REGA-109, TC-EC1-062 | Covered | 治理回归 + EC1 E-14 |
| UC-08 | AF1 | 撤销 `SIMULATION_ENGINEER` 后立即无法提交/查看 | TC-REGA-110, TC-EC1-063 | Covered | 旧 JWT 一律 `403` + `SIM-403-001` |
| UC-08 | AF2 | 禁止跨租户授权，非法操作写安全审计 | TC-REGA-111 | Covered | `403` + `SIM-403-002` + 审计 1 条 |
| UC-09 | MF | 逐副本健康/活跃线程/队列深度/P95/堆内存 + 调整并发上限 + 强制中止异常任务 | TC-EC1-058, TC-EC1-059, TC-EC1-061 | Covered | Ops 数据面 + Prometheus 指标 |
| UC-09 | AF1 | 并发超限 `429` 防 OOM | TC-REGA-095, TC-REGA-118, TC-EC1-054, TC-EC1-055, TC-EC1-056, TC-EC1-057 | Covered | 阶梯并发零 OOM |
| UC-09 | AF2 | 健康检查连续失败标红告警并触发容器自动重启 | TC-REGA-121, TC-EC1-051 | Covered | 标红 + 审计 + 自愈入组 |
| UC-10 | MF | 强杀 1 副本后接管，整体可用且 MTTR `<= 30 s` | TC-REGA-097, TC-REGA-098, TC-REGA-099, TC-REGA-100, TC-REGA-101, TC-REGA-102, TC-EC1-049, TC-EC1-050, TC-EC1-051, TC-EC1-052, TC-EC1-053 | Covered | 编排契约 + 3 轮 MTTR |
| UC-10 | AF1 | 全副本不可用熔断降级 `503` + `SIM-503-001`，`connectivity` 与主业务 100% 正常 | TC-REGA-105, TC-REGA-106, TC-REGA-107, TC-REGA-108 | Covered | 降级期间主业务零受阻 |
| UC-10 | AF2 | 副本恢复后自动重新入组恢复服务 | TC-REGA-103, TC-REGA-104 | Covered | 自动入组 + 无重复结果 |
| PBI-18 | B-S3-1 | `4.4.1` 原功能回归（`run.sh` B-1 ~ B-8）：认证/设备/遥测/协议/规则/告警/看板/边缘/数据库/部署 | TC-REGA-058, TC-REGA-059, TC-REGA-060, TC-REGA-061, TC-REGA-062, TC-REGA-063, TC-REGA-064 | Covered | `connectivity/` 零修改、`edgeruntime` 行为不变 |
| PBI-18 | B-S3-2 | `4.4.2` 仿真基线回归：登录/内置算例/AC+DC 潮流/分页/WS/越权矩阵 | TC-REGA-065, TC-REGA-066, TC-REGA-067, TC-REGA-068, TC-REGA-069, TC-REGA-070, TC-REGA-071, TC-REGA-072, TC-REGA-073 | Covered | 无退化 |
| PBI-18 | B-S3-3 | `4.4.3` 增量回归：上传/XXE/adjustments/N-1/SVG/真实告警/取消/超时/检索/幂等 | TC-REGA-074, TC-REGA-075, TC-REGA-076, TC-REGA-077, TC-REGA-078, TC-REGA-079, TC-REGA-080, TC-REGA-081, TC-REGA-082, TC-REGA-083, TC-REGA-084, TC-REGA-085, TC-REGA-086, TC-REGA-087, TC-REGA-088, TC-REGA-089, TC-REGA-090, TC-REGA-091, TC-REGA-092, TC-REGA-093, TC-REGA-094, TC-REGA-095 | Covered | 含 `SIM-400-005` 新映射与 N-1 限流 |
| PBI-18 | B-S3-4 | `4.4.1` + `4.4.2` + `4.4.3` 累积用例在 `4.4.4` 上全量执行 | TC-REGA-096 | Covered | 通过率 100%、失败 0、SKIP 0 |
| PBI-15 | B-S3-5 | 双副本 HA 演练：`docker kill simulation-service-1` × 3 轮，MTTR `<= 30 s` | TC-REGA-097, TC-REGA-098, TC-REGA-099, TC-REGA-100, TC-REGA-101, TC-REGA-102 | Covered | 时间戳与命令归档 |
| PBI-15 | B-S3-6 | 恢复副本自动重新入组、分区再分配、两副本均有完成记录 | TC-REGA-103, TC-REGA-104 | Covered | 无重复告警/结果覆盖 |
| PBI-14 | B-S3-7 | 双副本全停 `>= 5 min` 降级演练与恢复 | TC-REGA-105, TC-REGA-106, TC-REGA-107, TC-REGA-108 | Covered | `503` `<= 2 s`、Saga 超时兜底 |
| PBI-13 | B-S3-8 | 治理回归：授予 → 使用 → 撤销 → 拒绝全链 + 跨租户拦截 | TC-REGA-109, TC-REGA-110, TC-REGA-111 | Covered | 审计条数准确 |
| PBI-18 | B-S3-9 | 挂账项 2 复核：`xinfra.sh seed` 与干净卷一键拉起（`sconnect_edge` 95 表含 `public.queue`） | TC-REGA-112, TC-REGA-113 | Covered | `seed` 幂等、无手工 DDL |
| PBI-18 | B-S3-10 | 原链路隔离：仿真告警与设备告警隔离、降级期设备告警 | TC-REGA-114 | Covered | `scenarios.py alarm` 只读复用 |
| PBI-18 | B-S3-11 | EC1 冒烟升级 `E-1 ~ E-14` 连续 3 次 `exit 0` 且单次 `<= 180 s` | TC-REGA-115, TC-REGA-116, TC-EC1-064 | Covered | 含双副本/限流/Ops/治理 |
| PBI-18 | B-S3-12 | Sprint 2 `NOT_EXECUTED` 项复跑与清零 | TC-REGA-117 | Covered | `NOT_EXECUTED` 清单 = 0 |
| PBI-14 | 内存零 OOM | 限流 429 与阶梯并发全程两副本/`core`/`edge` 零 OOM、峰值 `<= 95%` | TC-REGA-118 | Covered | 挂账项 5 内存观测 |
| PBI-18 | 最终交付包 | 三镜像 `4.4.4` 与 Digest、Tag 链不可变、构建与目录边界复核 | TC-REGA-119, TC-REGA-120 | Covered | 禁用 `latest`、无 `src/test/` |
| PBI-13 | E-11 双副本健康与镜像 | `E-11` 双副本容器健康、消费组、分区、`4.4.4` 三镜像 | TC-EC1-049, TC-EC1-050, TC-EC1-051, TC-EC1-052, TC-EC1-053 | Covered | `smoke.sh` 完整模式 |
| PBI-14 | E-12 限流开关与 `429` | `E-12` `SC_SIM_RATE_LIMIT_ENABLED=true`、25 并发 `429` + `SIM-429-001`、终态收敛、无侧效应 | TC-EC1-054, TC-EC1-055, TC-EC1-056, TC-EC1-057 | Covered | `smoke.sh` 完整模式 |
| PBI-13 | E-13 Ops 指标 | `E-13` 运维聚合 `TENANT_ADMIN` 200（两副本 5 项指标）、角色拒绝 `403`、未登录 `401`、Prometheus 指标族 | TC-EC1-058, TC-EC1-059, TC-EC1-060, TC-EC1-061 | Covered | `smoke.sh` 完整模式 |
| PBI-13 | E-14 角色治理与安全基线 | `E-14` 临时授予 `SIMULATION_ENGINEER` `<= 5 s`、撤销后 `403` + `SIM-403-001`、审计 `>= 2`、总时长与退出码 | TC-EC1-062, TC-EC1-063, TC-EC1-064 | Covered | `smoke.sh` 完整模式 |

**本轨 Sprint 3 覆盖统计**：第 1 节 7 列用例共 **80 条**（`TC-REGA-058 ~ TC-REGA-121` 共 64 条 + `TC-EC1-049 ~ TC-EC1-064` 共 16 条）；矩阵覆盖 37 条 UC MF/AF 路径全部 `Covered`，`Gap = 0`、`Blocked = 0`；回归组 `B-S3-1 ~ B-S3-12` 与 EC1 `E-11 ~ E-14` 全部 `Covered`；全部 TC 编号与第 1 节逐条对应，无漏链。执行状态：**Stage 2 测试先行 — 待红灯 / 待执行**（真实命令、退出码与日志以 `run-sprint3.sh` 运行记录为准）。

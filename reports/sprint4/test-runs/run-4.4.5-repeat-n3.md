# Sprint 4（4.4.5）联调复核 Test Run — repeat-n3（1:N 动态执行记录）

> 模板依据：`templates/交付与度量模板集.md` 第 2.5 节（1:N 分离：静态用例库不带任何执行状态，本文件逐条携带 `TC ID`、来源用例文件、摘自用例库的预期断言与实测证据）。
> 数据来源：宿主程序从本轮日志逐用例抽取的 `reports/sprint4/stage4-logs/index-repeat-n3.json`；原始日志 `reports/sprint4/stage4-logs/*.txt`；命令与退出码记录 `reports/sprint4/stage4-logs/verify-commands.txt`、`repeat-commands.txt`。
> 判定枚举仅 `PASS` / `FAIL` / `SKIP` / `BLOCKED` / `NOT_EXECUTED`；未执行项一律不填 `PASS`。本轮表内共 13 条，均有真实日志证据。
> 本回合仅写 `reports/sprint4/test-runs/`；未修改 `tests/`、`deliverable/`、`docs/02-requirements/` 及任何原始拓扑报告。

## 1. 执行元数据

| 字段 | 内容 |
| --- | --- |
| Run ID | `RUN-4.4.5-REPEAT-N3` |
| 目标版本 / 镜像 | 4.4.5 候选（`sconnect/*:4.4.5`，仅本地镜像，未推送镜像仓库；见 `reports/sprint4/stage4-logs/scope.txt`） |
| 执行轮次与性质 | `repeat-n3`：repeat-n3 轮（仅两轨：integration + regression-powsybl）；QA 脚本 `--live` + 批次 `--topology` 静态拓扑校验 |
| 环境与拓扑 | 宿主 Docker 三副本（`sconnect445-simulation-service-1/2/3`，`reports/sprint4/stage4-logs/repeat-commands.txt` Healthy 行）；断言经网关 `:28200`；单机串行 |
| 执行时间与汇总 | 2026-12-31（证据归档时间戳 `20261231T022148Z` / `20261231T022207Z`）；`PASS=13 / FAIL=0 / SKIP=0 / BLOCKED=0 / NOT_EXECUTED=0` |
| 索引与原文核对 | Python 逐条核对 `index-repeat-n3.json` 的 `lines`/`actual` 与日志原文（去行首缩进后比对）：核对 79 行，不一致 0 行 |
| 范围声明 | 本文件只记录本轮 Sprint 4 用例的真实验证结果；不声称全量 37 路径回归，不作出 EC1/EC2 放行或发布结论；`scope.txt` 已载明 EC1 未满足、EC2=NO-GO |

## 2. 本轮命令与退出码（日志首行原文）

| 证据日志（相对仓库根） | 日志首行命令原文 | rc |
| --- | --- | --- |
| `reports/sprint4/stage4-logs/integration-live-repeat-n3-live.txt` | `integration bash run-sprint4.sh --live  rc=0` | 0 |
| `reports/sprint4/stage4-logs/regression-powsybl-live-repeat-n3-live.txt` | `regression-powsybl bash run-sprint4.sh --live  rc=0` | 0 |

批量命令记录：`reports/sprint4/stage4-logs/repeat-commands.txt`；本批次 `--topology` 为批次级真实拓扑校验（`TC-CLREG-0001` 证据文件在 verify-1/2/3 共用 `regression-sconnect-topology-verify-topology.txt`，repeat 各轮共用 `regression-sconnect-topology-repeat-topology.txt`）。

## 3. 逐条执行结果表（8 列：TC ID | 来源文件 | 预期 | 实测 | 判定 | 证据+行号 | rc | BUG ID）

| TC ID | 来源文件 | 预期断言（摘自用例库，转义竖线） | 本轮实测（关键行摘要 + 检查数） | 判定 | 证据日志（相对仓库根）+ 行号 | rc | 关联 BUG ID |
| --- | --- | --- | --- | :---: | --- | :---: | --- |
| TC-CLINT-0001 | `tests/qa-suite/integration/test-cases-sprint4.md` | 拓扑：`services.gateway.ports` 含 published `28200`，且其他服务 `ports` 为空/不含宿主发布；`gateway` 镜像非 `:latest` 且属 `4.4.5`；live：根路径 `200`、`/api` 响应含 `X-SC-Upstream` 且响应头/体不含 `X-Internal-Token`、`Bearer eyJ` 或 Cookie；全停时合法提交返回 `503` 且 `simulationErrorCode=SIM-503-001`、墙钟 ≤2 s、响应体不含内网地址或令牌 | 11 项检查（PASS 11）：TC-CLINT-0001 正常期 网关根路径 GET / 返回 200 -- status=200；TC-CLINT-0001 恢复后 ≤90s /api 返回 200 且含真实 X-SC-Upstream -- status=200 upstream=172.20.0.16:28280 elapsed=0.4s；其余 9 行见证据行号 | `PASS` | `reports/sprint4/stage4-logs/integration-live-repeat-n3-live.txt` L11–L21 | 0 | — |
| TC-CLINT-0002 | `tests/qa-suite/integration/test-cases-sprint4.md` | 20 次请求全部 `200`；`X-SC-Upstream` 去重集合 ≥2（两个不同 core 实例 ID）；客户端伪造值在响应头中被覆盖（响应值 != `forged-node`）；响应中无 JWT/Cookie/内部令牌字段；停止 core-1 后 ≤5 s 内新请求由 core-2 承接且已登录 JWT 持续可用 | 3 项检查（PASS 3）：TC-CLINT-0002 连续 20 次请求全部 200 -- statuses=[200]；TC-CLINT-0002 客户端伪造 X-SC-Upstream 被覆盖 -- forged_sentinel=forged-node observed_on_first=172.20.0.16:28280；其余 1 行见证据行号 | `PASS` | `reports/sprint4/stage4-logs/integration-live-repeat-n3-live.txt` L23–L25 | 0 | — |
| TC-CLINT-0003 | `tests/qa-suite/integration/test-cases-sprint4.md` | 拓扑校验全部断言成立；`simulation-service` 副本数默认 `2`；`sim-redis` 存在且 AOF 生效（命令含 `appendonly yes` 或 `REDIS_APPENDONLY=yes`）；应用服务卷列表无 `bind` 共享业务目录；四个应用服务镜像 Tag 均为 `4.4.5` 且全拓扑无 `:latest`；`sim-redis` 镜像 Tag 固定且非 `latest` | 1 项检查（PASS 1）：TC-CLINT-0003 --topology 校验通过（simulation-service replicas=3（SIM_REPLICAS 目标）、sim-redis AOF、无 bind、镜像 4.4.5） --… | `PASS` | `reports/sprint4/stage4-logs/integration-live-repeat-n3-live.txt` L27 | 0 | — |
| TC-CLINT-0004 | `tests/qa-suite/integration/test-cases-sprint4.md` | 同一 JWT 在两个 core 实例均返回 `200`（跨节点会话有效）；篡改 JWT 返回 `401` 且 `simulationErrorCode=SIM-401-001`；缺失令牌返回 `401` 且 `simulationErrorCode=SIM-401-001`；响应体不回显令牌字符串 | 4 项检查（PASS 4）：TC-CLINT-0004 同一 JWT 在两个 core 实例均返回 200（跨节点会话） -- upstream_status={'172.20.0.16:28280': [200], '172.20.0.17:28…；TC-CLINT-0004 401 响应不回显令牌 -- redaction_check；其余 2 行见证据行号 | `PASS` | `reports/sprint4/stage4-logs/integration-live-repeat-n3-live.txt` L29–L32 | 0 | — |
| TC-CLINT-0005 | `tests/qa-suite/integration/test-cases-sprint4.md` | 步骤 1 导航/接口均无仿真入口且直调返回 `403` + `SIM-403-001`；步骤 2 返回 `403` + `SIM-403-002` 且响应体不包含任务名称/状态/模型信息（不泄露存在性）；步骤 3 两 core 均在 ≤5 s 内返回 `403` + `SIM-403-001`；步骤 4 恢复后 `SC_TOKEN` 提交接口不再返回 `403` | 6 项检查（PASS 6）：TC-CLINT-0005 CUSTOMER_USER 直调仿真接口 403 SIM-403-001 -- status=403 code=SIM-403-001；TC-CLINT-0005 恢复授权后不再被 403 拦截 -- status=200 code=；其余 4 行见证据行号 | `PASS` | `reports/sprint4/stage4-logs/integration-live-repeat-n3-live.txt` L34–L39 | 0 | — |
| TC-CLINT-0006 | `tests/qa-suite/integration/test-cases-sprint4.md` | 受理数 `202` ≤ 容量（默认 `SC_SIM_REPLICAS × 12`，2 副本为 24，3 副本为 36）且 ≥1；拒绝全部为 `429` + `SIM-429-001`；无其他 5xx/超时伪成功；受理数 + 拒绝数 = 发出请求数；已受理任务全部到达唯一终态且 `progressPercent` 单调不超过 100；终态释放后 ≤1 s 新合法提交返回 `202`；并发期间无负计数 | 8 项检查（PASS 8）：TC-CLINT-0006 受理数 202 <= 容量 36 且 >=1 -- accepted=36 capacity=36；TC-CLINT-0006 终态释放后 ≤1s 新合法提交返回 202 -- status=202 code= taskId=04e17a93-5b04-4618-87e1-6c5b8549659b；其余 6 行见证据行号 | `PASS` | `reports/sprint4/stage4-logs/integration-live-repeat-n3-live.txt` L41–L48 | 0 | — |
| TC-CLINT-0007 | `tests/qa-suite/integration/test-cases-sprint4.md` | 步骤 1 全部返回 `202` 且 `id` 去重后仅 1 个 `taskId`（仅 1 条任务/1 条 Kafka 消息）；步骤 2 返回 `409` + `SIM-409-001`；步骤 3 的 10 次返回 `202` 且生成 10 个互不相同 `taskId`（未带键不去重）；步骤 4 依次为 `401` + `SIM-401-001`、`404` + `SIM-404-001`、`400` + `SIM-400-001`（校验先于限流/降级，不得为 `429`/`503`）、`202`；同键重试与切核后任务数仅 1 | 9 项检查（PASS 9）：TC-CLINT-0007 无键提交前上一轮已提交任务全部达终态（≤60s） -- elapsed=1.0s ids=1 terminal=1 pending=0 nonterminal=[] statusCounts=…；TC-CLINT-0007 合法提交成功受理 202 -- status=202 code=；其余 7 行见证据行号 | `PASS` | `reports/sprint4/stage4-logs/integration-live-repeat-n3-live.txt` L50–L58 | 0 | — |
| TC-CLSIM-0001 | `tests/qa-suite/regression-powsybl/test-cases-sprint4.md` | 必需服务名 `gateway`/`core`/`webconsole`/`simulation-service`/`sim-redis` 齐全；`simulation-service` 为单一可扩容服务名且 `deploy.replicas ≥ 2`（缺省 2）、`core`/`webconsole` 同样以 `deploy.replicas ≥ 2` 声明、无 `container_name`、无 `simulation-service-1/-2` 固定实例名；`core`/`webconsole`/`simulation-service`/`gateway` 无宿主 bind 挂载、无共享卷；`sim-redis` 可观测 `appendonly yes`（AOF）；镜像无 `:latest` 且 `sconnect/*` 固定 `4.4.5`；`4.4.4` 夹具输出带 `TC-CLSIM-0001` 的 `EXPECTED-MISSING` 明细并退出 1，`4.4.5` 夹具退出 0 | 2 项检查（PASS 2）：TC-CLSIM-0001 拓扑契约满足：5 服务齐全、simulation-service 单一可扩容服务名无 container_name、无共享文件系统、sim-redis AOF、镜像 4.4.5 无 :late…；TC-CLSIM-0001 宿主挂载的集群拓扑契约核验 rc=0 path=/topology.json (5 服务齐全/单一可扩容 simulation-service/无共享文件系统/sim-redis AOF/镜像… | `PASS` | `reports/sprint4/stage4-logs/regression-powsybl-live-repeat-n3-live.txt` L7–L8 | 0 | `BUG-LIVE-004` |
| TC-CLSIM-0002 | `tests/qa-suite/regression-powsybl/test-cases-sprint4.md` | 受理返回 `202` 且最终 `status="SUCCEEDED"`、`progressPercent=100`；`loadFlow.converged=true`；`loadFlow.summary.totalLossMw` 与 `13.393272` 在 `1e-4` 内一致；`busCount=14`、`branchCount=20` 整数精确；`engine.solverName` 非空且非 `MOCK`/`STUB`；证据归档含 `modelSha256` 与结果字节 `sha256` | 6 项检查（PASS 6）：TC-CLSIM-0002 IEEE_14 AC task.status==SUCCEEDED；TC-CLSIM-0002 IEEE_14 AC engine.solverName real (not mock/stub)；其余 4 行见证据行号 | `PASS` | `reports/sprint4/stage4-logs/regression-powsybl-live-repeat-n3-live.txt` L12–L17 | 0 | — |
| TC-CLSIM-0003 | `tests/qa-suite/regression-powsybl/test-cases-sprint4.md` | 两次结果正文 `sha256` 完全一致且已归档；任务详情 `status="SUCCEEDED"`、`progressPercent=100`；`result.taskId` 等于任务 ID；`result.modelSha256` 等于实例化模型 `sha256`；图引用与导出正文哈希一致；任一字段缺失或不一致输出实测值并关联 `BUG-SIM-*` | 5 项检查（PASS 5）：TC-CLSIM-0003 两次 GET result sha256 一致 (4d5d655aa356bb71…, status 200/200)；TC-CLSIM-0003 result.diagram 未生成（该任务 generateDiagram=false，跳过图引用比对）；其余 3 行见证据行号 | `PASS` | `reports/sprint4/stage4-logs/regression-powsybl-live-repeat-n3-live.txt` L20–L24 | 0 | — |
| TC-CLSIM-0004 | `tests/qa-suite/regression-powsybl/test-cases-sprint4.md` | 每份 SVG 四类禁止模式命中数均为 `0`；XML 可解析且根元素为 `svg`；同一任务两次 `GET` 字节 `sha256` 一致并与 `result.diagram.sha256` 一致；两次独立 SLD 任务产物 `sha256` 完全一致（无时间戳/随机 ID 等易变内容）；模型/结果/图形哈希全部归档 | 13 项检查（PASS 13）：TC-CLSIM-0004 SLD-a 两次 GET diagram 字节可复现 sha256=a74f5677974622b9…；TC-CLSIM-0004 IEEE_14 SLD 跨任务可复现 sha256 一致 (a74f5677974622b9…)；其余 11 行见证据行号 | `PASS` | `reports/sprint4/stage4-logs/regression-powsybl-live-repeat-n3-live.txt` L26–L40（不连续） | 0 | — |
| TC-CLSIM-0005 | `tests/qa-suite/regression-powsybl/test-cases-sprint4.md` | 终态 `SUCCEEDED`；`securityAnalysis.contingencies` 长度 `40` 且 `contingencyId` 集合与夹具完全一致；`CONVERGED+NON_CONVERGED+ISLANDED+SKIPPED=40`（整数精确）；`summary.violationCount=len(violations)`；`baseCase` 的 `totalLossMw` 与 `IEEE_30 AC` 基线（`1e-4`）一致；结果规范化哈希与字节 `sha256` 归档；零 Mock/Stub | 5 项检查（PASS 5）：TC-CLSIM-0005 N-1 场景数=40 且 contingencyId 集合与夹具一致 (got 40)；TC-CLSIM-0005 N-1 baseCase loadFlow.summary.totalLossMw=17.551894 vs expected=17.551635 absErr=2.590000e-04 re…；其余 3 行见证据行号；verify-3 曾查询超时失败（BUG-LIVE-005），本轮读取成功；原失败记录保留于 `run-4.4.5-verify-3.md`，不回改 | `PASS` | `reports/sprint4/stage4-logs/regression-powsybl-live-repeat-n3-live.txt` L42–L46 | 0 | — |
| TC-CLSIM-0006 | `tests/qa-suite/regression-powsybl/test-cases-sprint4.md` | 两次无键提交生成两个不同 `taskId`，均 `SUCCEEDED`，`loadFlow` 数值在 `1e-4` 内一致且规范化结果 `sha256` 相同；同键同载荷两次返回同一 `202` 与同一 `taskId`（仅 1 条任务）；并发批次受理数等于副本数且全部 `SUCCEEDED`、规范化结果 `sha256` 收敛为 1 个、无永久 `PENDING`；容量探测受理数 ≤ `replicas*12`、超容量返回 `429` + `SIM-429-001`、终态唯一无泄漏 | 6 项检查（PASS 6）：TC-CLSIM-0006 未带 Idempotency-Key 的两次相同提交生成不同 taskId (4a1390c4-7779-4813-9abe-9d328dba30df vs 5da260d9-e6da-447…；TC-CLSIM-0006 并发批次规范化结果 sha256 收敛为 1 个 (['415bb1429feeeb7412fa7ac38067d4ce0c7c0cf01d6d2036eaf9156ef1cebeb4'])；其余 4 行见证据行号 | `PASS` | `reports/sprint4/stage4-logs/regression-powsybl-live-repeat-n3-live.txt` L48–L55（不连续） | 0 | — |

## 4. 本轮观察与边界

1. 本轮**只实际执行两条轨**：`integration`（`integration-live-repeat-n3-live.txt`，TC-CLINT-0001..0007）与 `regression-powsybl`（`regression-powsybl-live-repeat-n3-live.txt`，TC-CLSIM-0001..0006），合计 13 条；命令见 `reports/sprint4/stage4-logs/repeat-commands.txt` 末段（两轨 `--live` rc=0、`aggregate rc=0`）。
2. `regression-sconnect` 轨（TC-CLREG-0001..0007，7 条）本轮**未执行**，不列入本表、不统计，故本轮**不是三轨**轮次，不得作为三轨回归证据引用。
3. 汇总 `PASS=13 / FAIL=0`；`TC-CLSIM-0005` 本轮读取成功（verify-3 的 BUG-LIVE-005 失败记录独立保留）。
4. 关联缺陷登记状态：`BUG-LIVE-001`（TC-CLREG-0004）、`BUG-LIVE-002` 与 `BUG-LIVE-003`（TC-CLREG-0006）、`BUG-LIVE-004`（TC-CLSIM-0001）、`BUG-LIVE-005`（verify-3 TC-CLSIM-0005）为本批次记录的缺陷 ID；对 `reports/sprint4/defects-sprint4.md` 做字符串检索无 `BUG-LIVE-` 条目，缺陷单登记待对账（本回合未新建或修改缺陷文件）。
5. 证据边界：本报告仅依据上述日志与索引；不声称 37 路径全量回归，不构成 EC1 通过或 EC2 准出/正式放行结论（`reports/sprint4/stage4-logs/scope.txt`：无完整双 Core 安装、EC1 未满足、EC2=NO-GO、未打发布标签）。
6. 1:N 合规：本文件为动态执行记录，未向 `tests/qa-suite/**/test-cases-*.md` 写回任何执行状态；同一 `TC ID` 的其余轮次结果见 `reports/sprint4/test-runs/` 对应轮次文件。


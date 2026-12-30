# Sprint 4（4.4.5）Stage 4 拓扑 / 离线证据 Test Run（1:N 动态执行记录）

> 模板依据：`templates/交付与度量模板集.md` 第 2.5 节（1:N 分离：静态用例库不带执行状态，本报告逐条携带 `TC ID`、来源用例文件与预期断言）。
> 本文件只记录本轮真实执行与已归档证据；**不含任何 live 通过声明**。本回合只读抓取 `tests/qa-suite/**`，未写入该目录。
> 判定口径：判定枚举仅 `PASS` / `FAIL` / `SKIP` / `BLOCKED` / `NOT_EXECUTED`；未执行项一律不填 `PASS`。
> 边界：本轮仅执行「default 轮 + n3-final 轮」两轮**静态拓扑 JSON 校验**、三轨**离线夹具自检**与若干**独立组件探针**；**夹具 / 探针通过不得等同 live**。

## 1. 执行元数据

| 字段 | 内容 |
| --- | --- |
| Run ID | `RUN-4.4.5-TOPOLOGY` |
| 目标版本 / 镜像 | 4.4.5；仅本地镜像 ID（`reports/sprint4/build-logs/image-ids.txt`，`rc=0`）：`sconnect/gateway:4.4.5` `sha256:11302c0ac453…`、`sconnect/app:4.4.5` `sha256:19812f3b56ad…`、`sconnect/simulation:4.4.5` `sha256:8306a36f7c34…`、`sconnect/webconsole:4.4.5` `sha256:8681c602b6e1…`；**未推送镜像仓库** |
| 执行轮次与性质 | `stage4-topology`：① 默认轮（`bash run-sprint4.sh --topology`，`SIM_REPLICAS` 缺省 2）② `SIM_REPLICAS=3` 的 `--round n3-final` 轮；性质为**静态拓扑契约校验**，另附离线 `--fixtures-only` 与独立组件探针（非 TC 判定） |
| 环境与拓扑 | 宿主 Docker 一次性副本（工具链镜像 `sconnect/sprint4-toolchain:4.4.5`），单机串行；**无完整双 Core 安装**（`reports/sprint4/stage4-logs/scope.txt`） |
| 执行时间与汇总 | 2026-12-30（`stage4-logs/` 归档时间 16:32）；`PASS=3 / FAIL=0 / SKIP=0 / BLOCKED=15 / NOT_EXECUTED=2`（共 20 条 Sprint 4 用例） |
| 归档证据目录 | `reports/sprint4/stage4-logs/`（拓扑 / 夹具 / 探针）、`reports/sprint4/build-logs/`（模块测试与镜像构建摘录）、`reports/sprint4/stage4-logs/scope.txt`（本轮范围与阻塞事实） |
| 静态用例库只读校验 | 三轨用例库 sha256 与 `reports/sprint4/mapping.md` §1 登记值**均不一致（3/3）**，本回合未运行 git、无法判定变更时点与会话，已建 `BUG-QA-0004` 待对账（详见 §7 观察项 1） |

| 静态用例库（只读） | 本回合实测 sha256 | `mapping.md` §1 登记值 | 比对 |
| --- | --- | --- | --- |
| `tests/qa-suite/integration/test-cases-sprint4.md` | `4abef1658e6148cdebf45fea65fb1308161b649ebe29495f47130d61cd0d9601` | `b82bed25c2f22bb6b700efd68b690c42ef721c54fe492bb921d4437c93aad906` | 不一致 |
| `tests/qa-suite/regression-sconnect/test-cases-sprint4.md` | `21185e6fd497dae9147b441623627848c563f26c3ac99db0f6a025728e93e77e` | `a11b1a8a2ead2fcfd943bc7bfbe3cbd4767771bf3fd86bdce531db7885e1d605` | 不一致 |
| `tests/qa-suite/regression-powsybl/test-cases-sprint4.md` | `b590b9d8003e13df8b3425a6129cad0c732f370c2d9376f7d6ad31decbb8e1ac` | `c02d41d7034ea62437a6f551e4da51063a70b72e330c89610c0f5e08266f3260` | 不一致 |

## 2. 逐条测试执行结果表（20 条，8 列，显式携带 `TC ID` 与预期断言）

| TC ID | 来源用例文件 | 用例摘要 / 预期断言（摘自用例库） | 本轮实际结果 | 判定 | 证据日志 / 退出码 | 关联 BUG ID | 备注 |
| --- | --- | --- | --- | :---: | --- | --- | --- |
| TC-CLINT-0001 | `tests/qa-suite/integration/test-cases-sprint4.md` | 安全 / 等价类 + 错误信封边界：`拓扑：`services.gateway.ports` 含 published `28200`，且其他服务 `ports` 为空/不含宿主发布 …` | 仅拓扑子集执行：default 轮与 n3-final 轮各 3 项 PASS（rc=0：`gateway published=['28200']`、其他服务无宿主发布端口、`gateway` 环境无仿真旁路线索）；TC 断言集中的 live 子集（`GET /` 200、`/api` 响应头脱敏、全停 503+`SIM-503-001` ≤2 s）未执行 | `NOT_EXECUTED` | `reports/sprint4/stage4-logs/integration-topology-default-topology.txt` (`rc=0`)；`reports/sprint4/stage4-logs/integration-topology-n3-final-topology.txt` (`rc=0`) | `BUG-GW-0001`；`BUG-ENV-0002` | 拓扑子集 3/3 PASS 已据实记录，但未覆盖 TC 全部断言，按「未执行不得判 PASS」记 NOT_EXECUTED |
| TC-CLINT-0002 | `tests/qa-suite/integration/test-cases-sprint4.md` | 功能 / 并发轮询（双 core 无状态）：`20 次请求全部 `200`；`X-SC-Upstream` 去重集合 ≥2（两个不同 core 实例 ID）；客户端伪造值在响应头中被覆盖（响应值 != `forged-node`） …` | 仅拓扑前置相关 2 项 PASS（`core.deploy.replicas=2`、`webconsole.deploy.replicas=2`，两轮 rc=0）；TC 主断言（≥20 次 `/api` 请求 `X-SC-Upstream` 去重 ≥2、伪造头被覆盖、停 core-1 ≤5 s 切换）属 live，未执行 | `NOT_EXECUTED` | `reports/sprint4/stage4-logs/integration-topology-default-topology.txt` (`rc=0`)；`reports/sprint4/stage4-logs/integration-topology-n3-final-topology.txt` (`rc=0`) | `BUG-ENV-0002` | 拓扑日志中的 replicas 断言属本 TC 前置条件而非主断言；live 轮次未执行 |
| TC-CLINT-0003 | `tests/qa-suite/integration/test-cases-sprint4.md` | 功能 / 拓扑与共享状态等价类：`拓扑校验全部断言成立；`simulation-service` 副本数默认 `2` …` | default 轮 9 项 PASS（rc=0）：`simulation-service` 单服务名 replicas=2、`sim-redis` 命令 `--appendonly yes`、无共享 bind 挂载、全拓扑镜像 Tag=4.4.5 且无 `:latest`、`simulation-service` 配置无 PostgreSQL/Cassandra/Groovy 线索；n3-final 轮 9 项 PASS（rc=0，期望值由 `SIM_REPLICAS=3` 注入） | `PASS` | `reports/sprint4/stage4-logs/integration-topology-default-topology.txt` (`rc=0`)；`reports/sprint4/stage4-logs/integration-topology-n3-final-topology.txt` (`rc=0`)；两轮 `reports/sprint4/stage4-logs/integration-topology-<round>-fixtures-only.txt` (`rc=0`) | `BUG-QA-0001`（已修复）；`BUG-QA-0003`（已修复） | 用例步骤中的 `sim-redis` 重启保留演练属宿主手工前置条件，未执行；两轮断言集齐全故判 PASS |
| TC-CLINT-0004 | `tests/qa-suite/integration/test-cases-sprint4.md` | 安全 / 越权与令牌篡改（等价类）：`同一 JWT 在两个 core 实例均返回 `200`（跨节点会话有效）；篡改 JWT 返回 `401` 且 `simulationErrorCode=SIM-401-001` …` | 未执行：需经 `:28200` 的 live 双 core 集群、`SC_TOKEN` 有效与篡改 JWT 构造；宿主未提供完整双 Core 栈 | `BLOCKED` | `reports/sprint4/stage4-logs/scope.txt`（阻塞说明）；该 TC 无执行日志 | `BUG-ENV-0002` | 跨节点会话 / 401 顺序无任何实测数据 |
| TC-CLINT-0005 | `tests/qa-suite/integration/test-cases-sprint4.md` | 安全 / 权限与租户隔离（Pairwise：角色 × 租户 × 节点）：`步骤 1 导航/接口均无仿真入口且直调返回 `403` + `SIM-403-001`；步骤 2 返回 `403` + `SIM-403-002` 且响应体不包含任务名称/状态/模型信息（不泄露存在性） …` | 未执行：需 `SC_ADMIN_TOKEN`、`SC_TENANT_B_TOKEN`、`SC_REVOKE_PATH`/`SC_GRANT_PATH` 撤权-恢复路径与两 core 轮询 | `BLOCKED` | `reports/sprint4/stage4-logs/scope.txt`（阻塞说明）；该 TC 无执行日志 | `BUG-ENV-0002` | 角色 / 租户隔离矩阵无任何实测数据 |
| TC-CLINT-0006 | `tests/qa-suite/integration/test-cases-sprint4.md` | 性能 / 并发压力与 6N+1 容量边界：`受理数 `202` ≤ 容量（默认 `SC_SIM_REPLICAS × 12`，2 副本为 24，3 副本为 36）且 ≥1；拒绝全部为 `429` + `SIM-429-001` …` | 未执行：需 100 并发提交、`SC_SIM_REPLICAS`/`SC_RATE_LIMIT_PROBE_REQUESTS`、宿主注入 `docker stop sim-redis` 与 2→3 伸缩 | `BLOCKED` | `reports/sprint4/stage4-logs/scope.txt`（阻塞说明）；该 TC 无执行日志 | `BUG-ENV-0002` | 容量 24/36 仅由离线夹具自检核对基线数值，非 live 容量验证 |
| TC-CLINT-0007 | `tests/qa-suite/integration/test-cases-sprint4.md` | 功能 / 幂等与错误优先级（等价类 + Pairwise）：`步骤 1 全部返回 `202` 且 `id` 去重后仅 1 个 `taskId`（仅 1 条任务/1 条 Kafka 消息）；步骤 2 返回 `409` + `SIM-409-001` …` | 未执行：需幂等键并发提交与停 core-1 后重试（宿主注入）；错误优先级 401/404/400/202 顺序未实测 | `BLOCKED` | `reports/sprint4/stage4-logs/scope.txt`（阻塞说明）；该 TC 无执行日志 | `BUG-ENV-0002` | admission 探针 discovery3 仅单 JVM、Kafka 关闭，不覆盖本 TC |
| TC-CLREG-0001 | `tests/qa-suite/regression-sconnect/test-cases-sprint4.md` | 回归 / 契约与边界（静态拓扑 JSON）：`输出以 `TC-CLREG-0001` 标识：services 含 `gateway`、`core`、`webconsole`、`simulation-service`、`sim-redis` …` | default 轮 PASS（rc=0）：5 服务齐全、core/webconsole=2、simulation-service=2、仅 gateway 发布 28200、`sconnect/*:4.4.5` 无 `:latest`、`sim-redis` AOF、无 bind/共享卷；n3-final 轮 PASS（rc=0，simulation-service=3）；两轮 `--fixtures-only` 均 rc=0 | `PASS` | `reports/sprint4/stage4-logs/regression-sconnect-topology-default-topology.txt` (`rc=0`)；`reports/sprint4/stage4-logs/regression-sconnect-topology-n3-final-topology.txt` (`rc=0`)；两轮 `-fixtures-only.txt` (`rc=0`) | `BUG-QA-0001`（已修复） | scale3 轮曾 rc=1（硬编码期望 2），修复后 n3-final rc=0；4.4.4 sample 被拒 16 项属用例预期 |
| TC-CLREG-0002 | `tests/qa-suite/regression-sconnect/test-cases-sprint4.md` | 回归 / 动态端到端（经网关 HTTP）：``GET /` 与静态资源均 `200`，webconsole 响应 `X-SC-Upstream` 非空且出现 `>=2` 个不同实例 ID …` | 未执行：需经网关 HTTP 的 live 轮询（`GET /`、`/api/noauth/...`、伪造 `X-SC-Upstream`、无令牌 401+`SIM-401-001`） | `BLOCKED` | `reports/sprint4/stage4-logs/scope.txt`（阻塞说明）；该 TC 无执行日志 | `BUG-ENV-0002` | 无网关活体流量记录 |
| TC-CLREG-0003 | `tests/qa-suite/regression-sconnect/test-cases-sprint4.md` | 回归 / 安全与跨节点会话：`登录 `200` 且返回三段式 JWT；20 次 `/api/auth/user` 全部 `200` 且出现 `>=2` 个不同 core 实例 ID（跨节点登录态一致） …` | 未执行：需种子租户凭据 / `SC_ADMIN_TOKEN` / `SC_TENANT_B_*` 与撤权路径（环境变量未配置时脚本按契约输出 BLOCKED） | `BLOCKED` | `reports/sprint4/stage4-logs/scope.txt`（阻塞说明）；该 TC 无执行日志 | `BUG-ENV-0002` | 跨节点撤权 ≤5 s 无实测数据 |
| TC-CLREG-0004 | `tests/qa-suite/regression-sconnect/test-cases-sprint4.md` | 回归 / 原功能闭环：`设备创建返回 `200` 且含非空设备 ID；凭据返回 `200` 且 `credentialsId` 非空；遥测上报 `200` …` | 未执行：需经网关租户令牌与 `SC_HTTP_TRANSPORT_URL`（connectivity 传输）、遥测回读与 `/api/ws` 握手 | `BLOCKED` | `reports/sprint4/stage4-logs/scope.txt`（阻塞说明）；该 TC 无执行日志 | `BUG-ENV-0002` | UC-01~10 既有能力回归未执行 |
| TC-CLREG-0005 | `tests/qa-suite/regression-sconnect/test-cases-sprint4.md` | 冒烟 / 端到端数值断言：`内置模型 `200` 且含 `IEEE_14`/`IEEE_30`/`IEEE_118`、`busCount` 分别为 `14`/`30`/`118`、`format="XIIDM"` …` | 未执行：EC1 4.4.5 扩展冒烟，需 `SC_TOKEN`、可实例化 IEEE_14 与真实 AC 求解；旁证 kafka2/kafka3 探针得 `totalLossMw=13.393272`，但探针不等于本 TC | `BLOCKED` | `reports/sprint4/stage4-logs/scope.txt`（阻塞说明）；旁证 `reports/sprint4/stage4-logs/kafka2.txt`/`kafka3.txt` (`rc=0`) | `BUG-ENV-0002` | EC1 扩展冒烟未执行，不得据此宣称 EC1 通过 |
| TC-CLREG-0006 | `tests/qa-suite/regression-sconnect/test-cases-sprint4.md` | 回归 / 故障注入（宿主机执行运维命令）：`单 webconsole 停止期间全部请求 `200` 且由存活实例响应，恢复 `<=30s` 后两实例 `X-SC-Upstream` 均重新出现 …` | 未执行：需宿主注入 `SC_WEB_STOP_CMD`/`SC_SIM1_STOP_CMD`/`SC_SIM_STOP_CMD` 故障注入命令与完整运行栈 | `BLOCKED` | `reports/sprint4/stage4-logs/scope.txt`（阻塞说明）；该 TC 无执行日志 | `BUG-ENV-0002` | 全停 503 语义仅有无 Core 单机探针旁证（gateway-probe3） |
| TC-CLREG-0007 | `tests/qa-suite/regression-sconnect/test-cases-sprint4.md` | 回归 / 动态伸缩（宿主机注入命令）：`初始观测副本数 `2`；伸缩到 `3` 后 `<=30s` 观测到 3 个 `simulation-service` 实例且既有已提交任务查询 `200` 无丢失 …` | 未执行：需 `SC_SIM_SCALE_CMD` 与 `SC_ADMIN_TOKEN` 的 2→3→2 live 伸缩观测 | `BLOCKED` | `reports/sprint4/stage4-logs/scope.txt`（阻塞说明）；该 TC 无执行日志 | `BUG-ENV-0002` | live 伸缩、Kafka 负载下重平衡均未执行 |
| TC-CLSIM-0001 | `tests/qa-suite/regression-powsybl/test-cases-sprint4.md` | 回归 / 部署契约静态校验（等价类 + 边界）：`必需服务名 `gateway`/`core`/`webconsole`/`simulation-service`/`sim-redis` 齐全 …` | default 轮 PASS（rc=0）：5 服务齐全、`simulation-service` 单一可扩容无 `container_name`、replicas=2、`sim-redis` AOF、镜像 4.4.5 无 `:latest`；n3-final 轮 PASS（rc=0，replicas=3）；两轮 `--fixtures-only` rc=0（66 checks；4.4.4 夹具 10 项 EXPECTED-MISSING 且 rc=1，4.4.5 夹具 rc=0） | `PASS` | `reports/sprint4/stage4-logs/regression-powsybl-topology-default-topology.txt` (`rc=0`)；`reports/sprint4/stage4-logs/regression-powsybl-topology-n3-final-topology.txt` (`rc=0`)；两轮 `-fixtures-only.txt` (`rc=0`) | — | 4.4.4 夹具 rc=1 为用例预期红灯；scale3 轮本轨已 rc=0（断言为 ≥2） |
| TC-CLSIM-0002 | `tests/qa-suite/regression-powsybl/test-cases-sprint4.md` | 功能 / 真实异步求精（等价类）：`受理返回 `202` 且最终 `status="SUCCEEDED"`、`progressPercent=100`；`loadFlow.converged=true` …` | 未执行：需 `SC_TOKEN` 与真实 IEEE_14 AC 异步求解（校验 `totalLossMw=13.393272±1e-4`、`engine.solverName` 非 MOCK/STUB） | `BLOCKED` | `reports/sprint4/stage4-logs/scope.txt`（阻塞说明）；旁证 `reports/sprint4/stage4-logs/kafka2.txt`/`kafka3.txt` (`rc=0`) | `BUG-ENV-0002` | 离线探针取得同数值仅作旁证，不替代本 TC |
| TC-CLSIM-0003 | `tests/qa-suite/regression-powsybl/test-cases-sprint4.md` | 回归 / 查询一致性与哈希溯源：`两次结果正文 `sha256` 完全一致且已归档；任务详情 `status="SUCCEEDED"`、`progressPercent=100`；`result.taskId` 等于任务 ID …` | 未执行：依赖 TC-CLSIM-0002 的任务结果两次 `GET .../result` 哈希比对与 `result.modelSha256` 核对 | `BLOCKED` | `reports/sprint4/stage4-logs/scope.txt`（阻塞说明）；该 TC 无执行日志 | `BUG-ENV-0002` | 上游 TC-CLSIM-0002 未执行，本 TC 必然不可执行 |
| TC-CLSIM-0004 | `tests/qa-suite/regression-powsybl/test-cases-sprint4.md` | 安全 / SVG 零 XSS 与可复现（边界）：`每份 SVG 四类禁止模式命中数均为 `0`；XML 可解析且根元素为 `svg`；同一任务两次 `GET` 字节 `sha256` 一致并与 `result.diagram.sha256` 一致 …` | 未执行：需 `SC_SIM_DIAGRAM_ENABLED=true` 与 SLD/NAD SVG 导出、零 XSS 扫描与哈希可复现 | `BLOCKED` | `reports/sprint4/stage4-logs/scope.txt`（阻塞说明）；该 TC 无执行日志 | `BUG-ENV-0002` | SVG 与图形无任何实测证据 |
| TC-CLSIM-0005 | `tests/qa-suite/regression-powsybl/test-cases-sprint4.md` | 回归 / N-1 40 故障真实结果与 `VariantManager` 复用：`终态 `SUCCEEDED`；`securityAnalysis.contingencies` 长度 `40` 且 `contingencyId` 集合与夹具完全一致 …` | 未执行：需 IEEE_30 与 `n1-sprint2/ieee30-n1-40-contingencies.json` 的 40 故障真实 N-1 求解与四状态计数 | `BLOCKED` | `reports/sprint4/stage4-logs/scope.txt`（阻塞说明）；该 TC 无执行日志 | `BUG-ENV-0002` | 夹具仅做哈希/计数自检，未参与求解 |
| TC-CLSIM-0006 | `tests/qa-suite/regression-powsybl/test-cases-sprint4.md` | 回归 / 伸缩一致性、重复投递幂等与容量边界（Pairwise）：`两次无键提交生成两个不同 `taskId`，均 `SUCCEEDED`，`loadFlow` 数值在 `1e-4` 内一致且规范化结果 `sha256` 相同 …` | 未执行：需 `SC_EXPECT_REPLICAS`/`SC_SCALE_PROBE` 并发批次、重复投递与宿主 2→3→2 伸缩 | `BLOCKED` | `reports/sprint4/stage4-logs/scope.txt`（阻塞说明）；该 TC 无执行日志 | `BUG-ENV-0002` | 重复投递幂等仅有 kafka2/kafka3 探针旁证（同终态响应） |

## 3. 判定统计与口径

| 判定 | 条数 | TC ID |
| --- | :---: | --- |
| `PASS` | 3 | `TC-CLINT-0003`、`TC-CLREG-0001`、`TC-CLSIM-0001` |
| `FAIL` | 0 | — |
| `SKIP` | 0 | — |
| `BLOCKED` | 15 | `TC-CLINT-0004`~`0007`、`TC-CLREG-0002`~`0007`、`TC-CLSIM-0002`~`0006` |
| `NOT_EXECUTED` | 2 | `TC-CLINT-0001`、`TC-CLINT-0002` |

口径：

1. 仅当某 TC 的**全部预期断言**都在本轮被实际校验且通过，才记 `PASS`；含未执行子断言的 TC（`TC-CLINT-0001`、`TC-CLINT-0002`，断言集同时含 live 部分）记 `NOT_EXECUTED`，其拓扑子集通过事实保留在「本轮实际结果」列。
2. `BLOCKED` 指该 TC 依赖 live 运行栈 / 令牌 / 宿主故障注入，而本轮宿主未提供：`reports/sprint4/stage4-logs/scope.txt` 记录「需要已初始化 SConnect 基础设施、本地 xaccount、已认证账号与模型 ID；无已配置 xaccount；宿主资源余量不足」。
3. 拓扑日志中 `[PASS] TC-CLINT-0002 core deploy.replicas == 2` 等行是脚本对**前置拓扑条件**的断言，不作为该 TC 主断言通过的依据。

## 4. 离线夹具自检（非 TC 判定）

| 轨道 | 轮次 | rc | 关键输出 | 证据日志 |
| --- | --- | :---: | --- | --- |
| integration | default | 0 | `PASS=15 FAIL=0`：3 夹具哈希 / 大小、用例表 7 列、TC 连续、静态库无瞬时状态、容量基线 2 副本=24 与 3 副本=36、4.4.5 夹具通过、4.4.4 夹具 `rc=1` 预期缺失 | `reports/sprint4/stage4-logs/integration-topology-default-fixtures-only.txt` |
| integration | n3-final | 0 | 同上 `PASS=15 FAIL=0` | `reports/sprint4/stage4-logs/integration-topology-n3-final-fixtures-only.txt` |
| regression-sconnect | default | 0 | `fixtures-only: all checks passed`（`ec1-sample.xiidm` 1276 bytes、4.4.5 sample 通过、4.4.4 sample 被拒 16 项、纯 LF、静态库纯净度） | `reports/sprint4/stage4-logs/regression-sconnect-topology-default-fixtures-only.txt` |
| regression-sconnect | n3-final | 0 | 同上 | `reports/sprint4/stage4-logs/regression-sconnect-topology-n3-final-fixtures-only.txt` |
| regression-powsybl | default | 0 | `fixtures-only PASS (66 checks)`；4.4.4 夹具 10 项 `EXPECTED-MISSING` 且 `rc=1`（用例预期），4.4.5 夹具 `PASS` | `reports/sprint4/stage4-logs/regression-powsybl-topology-default-fixtures-only.txt` |
| regression-powsybl | n3-final | 0 | 同上（66 checks） | `reports/sprint4/stage4-logs/regression-powsybl-topology-n3-final-fixtures-only.txt` |

夹具自检**不是** TC 执行结果：它校验夹具哈希、用例库格式与脚本可执行性，不代表任何业务断言通过。

## 5. 独立组件探针（非 TC 执行，不得替代 live）

| 探针日志 | 复现命令（日志记录） | rc | 关键实测输出（摘录） | 关联 BUG |
| --- | --- | :---: | --- | --- |
| `reports/sprint4/stage4-logs/gateway-probe1.txt` | `python script/check/cluster_smoke.py`（connect timeout 修复前） | 1 | 一次性工程 `sc445-probe-501d3e`；Redis AOF 启用且 key 跨容器替换存活；20 次真实 WebUI 请求 `{'172.20.0.3:80': 10, '172.20.0.2:80': 10}`；`urllib.error.HTTPError: HTTP Error 504: Gateway Time-out` | `BUG-GW-0001` |
| `reports/sprint4/stage4-logs/gateway-probe3.txt` | `python script/check/cluster_smoke.py` | 0 | 工程 `sc445-probe-7943c5`；`No Core: HTTP 503 SIM-503-001, no upstream header`；20 次 WebUI 请求 10/10 分摊；单 WebUI 20 次 `elapsed 0.612`；WebUI 重新入列 DNS 与负载均衡；日志自述 “No Core or solver tested by this probe.” | `BUG-GW-0001`（修复后复跑） |
| `reports/sprint4/stage4-logs/discovery3.txt` | `python script/check/discovery_smoke.py`（Kafka 关闭，启动期有恢复告警） | 0 | `ADMISSION sameKey=true reserved=1 hit=99 full=0 unique=1`；`sameKey=false reserved=24 hit=0 full=76 unique=24`；`READY expected=2 elapsedMs=1230` / `expected=3 elapsedMs=5763` / 回到 `expected=2 elapsedMs=8` | 观察项（§7） |
| `reports/sprint4/stage4-logs/cross-node1.txt` | `python script/check/cross_node_probe.py`（共享存储切片） | 0 | `OK writer 4621f363cb74` / `OK worker 87f29a708aa2` / `OK reader 534614abf745`（独立 JVM，二进制测试对象） | — |
| `reports/sprint4/stage4-logs/postgres1.txt` | `python script/check/postgres_smoke.py` | 0 | 并发 PostgreSQL schema DDL、幂等插入与回滚 `1 binding, 1 task, 1 outbox`；`FOR UPDATE SKIP LOCKED: 10 + 10 distinct tasks, 0 early reclaims, 20 recovered after lease`（Core DAO + Spring 事务模板，**非完整应用 / 默认账号启动**） | — |
| `reports/sprint4/stage4-logs/kafka1.txt` | `python script/check/kafka_smoke.py`（broker 堆未调优） | 1 | `java.util.concurrent.TimeoutException`；`ERROR Encountered fatal fault: Error starting LogManager` | `BUG-ENV-0001` |
| `reports/sprint4/stage4-logs/kafka2.txt` | `python script/check/kafka_smoke.py` | 0 | 4 分区；消费组分区来自两个不同 worker 地址；IEEE_14 AC `SUCCEEDED`，`totalLossMw=13.393272`、`busCount=14`、`branchCount=20`、结果字节 7868；重复投递终态响应一致 | `BUG-ENV-0001` |
| `reports/sprint4/stage4-logs/kafka3.txt` | `python script/check/kafka_smoke.py`（选定分区分属不同 worker） | 0 | 分区 `[0, 2]` 分摊；其余同上（IEEE_14 AC `13.393272`、重复投递一致） | `BUG-ENV-0001` |

探针边界（源自 `reports/sprint4/stage4-logs/scope.txt`）：`gateway-probe3` 为无 Core 的一次性工程；`discovery3` 为 Kafka 关闭、单 JVM 内两个 Java 服务对象；`kafka3` 为两个真实 simulation 消费者 + 单临时 broker + Redis，**无网关、无 Core**；`postgres1` 非完整应用启动。**上述探针均不替代经鉴权的 live 测试，也不构成任何 TC 的判定。**

## 6. 模块测试与镜像构建摘录（非验收用例）

| 日志 | 复现命令 | rc | 关键输出 | 关联 BUG |
| --- | --- | :---: | --- | --- |
| `reports/sprint4/build-logs/core-consistency.txt` | `python script/build_cluster.py core-tests` | 1 | `SimulationRepositoryIdempotencyTest.claimPendingOutboxMarksRowsSendingAndUsesSkipLocked:71`；`Tests run: 251, Failures: 1`；BUILD FAILURE（15:52:09Z） | `BUG-CORE-0001` |
| `reports/sprint4/build-logs/core-recheck.txt` | 同上 | 0 | `Tests run: 251, Failures: 0, Errors: 0`；BUILD SUCCESS（15:58:41Z） | `BUG-CORE-0001`（复跑） |
| `reports/sprint4/build-logs/core-final.txt` | 同上 | 1 | `SimulationOrchestrationServiceTest.java:[2128,28] cannot find symbol: method taskId()`；BUILD FAILURE（16:17:17Z） | `BUG-CORE-0002` |
| `reports/sprint4/build-logs/core-final2.txt` | `core-tests` + 镜像打包 | 0 | `Tests run: 265, Failures: 0, Errors: 0, Skipped: 0`；`naming to docker.io/sconnect/app:4.4.5`；镜像 `sha256:19812f3b56ad…`（16:19:45Z） | `BUG-CORE-0002`（复跑） |
| `reports/sprint4/build-logs/sim-events.txt` | `python script/build_cluster.py simulation` | 1 | `SimTaskOrchestratorClusterStateTest.java:[70/94/212,32] reference to solve is ambiguous`；BUILD FAILURE（16:04:52Z） | `BUG-SIM-0401` |
| `reports/sprint4/build-logs/sim-events2.txt` | 同上 | 0 | `Tests run: 132, Failures: 0, Errors: 0`；镜像 `sconnect/simulation:4.4.5` `sha256:8306a36f7c34…`（16:07:34Z） | `BUG-SIM-0401`（复跑） |
| `reports/sprint4/build-logs/gateway-final.txt` | `python script/build_cluster.py gateway` | 0 | 镜像 `sconnect/gateway:4.4.5` `sha256:11302c0ac453…` | — |
| `reports/sprint4/build-logs/web2.txt` | `pnpm -F webconsole build`（源码未改） | 0 | 构建成功；chunk > 2000 kB 告警 | — |
| `reports/sprint4/build-logs/image-ids.txt` | `docker image inspect --format ...` | 0 | 四个本地镜像 Tag 与 ID（见 §1），未推送 | — |

`reports/sprint4/stage4-logs/scope.txt` 明确：core 265 条与 simulation 132 条为**模块测试（含单元替身）**，**不是 397 条验收用例**；本报告不据此推断验收通过率、覆盖率或 E2E 结论。

## 7. 观察项（据实记录，未杜撰）

1. **静态用例库哈希与 `mapping.md` 登记值 3/3 不一致**：本回合实测三轨 sha256 见 §1 表，与 `reports/sprint4/mapping.md` §1 登记值均不同。`mapping.md` 的 `mapping=GO` 建立在当时哈希之上，当前文件内容已非该时点版本；本回合未运行 git、未读其他角色历史，无法判定变更来源与时点，已建 `BUG-QA-0004` 退回对账（本回合不改 `tests/`）。
2. `reports/sprint4/stage4-logs/gateway-probe2.txt` **不在** `stage4-logs/` 目录清单内（仅见 `gateway-probe1`、`gateway-probe3`）：probe2 是否执行无法从归档证据确认，记为证据缺口，未补造结论。
3. `discovery3.txt` 记录 `READY expected=3 elapsedMs=5763`（>5 s）：该探针为 Kafka 关闭、单 JVM 的离线探针，UC-12 / UC-13 的 ≤5 s 断言属 live 场景，故仅记观察项，不作合格 / 不合格判定。
4. 中间轮次日志（`topology-1`、`topology-2`、`topology-n3`、`topology-scale3`）保留于 `reports/sprint4/stage4-logs/`：`integration-topology-1-topology.txt` 为 `rc=1`（2 项 FAIL：`gateway` 镜像标签 `nginx:1.27-alpine`、`gateway`/`core`/`simulation-service` 只读 bind 挂载），default 轮已转为 `rc=0`（`bind_mounts={}`、`wrong_tag=[]`），见 `BUG-QA-0003`；`scale3` 轮 `rc=1` 见 `BUG-QA-0001`。这些轮次不属于「default + n3-final」两轮有效证据。

## 8. 门禁结论（不放行）

| 项 | 事实 |
| --- | --- |
| EC1 准入 | **未达成 / 不放行**：live 套件、跨 Core 登录 / 撤权 / WS / 故障切换、Kafka 负载下 live 伸缩、UC-01~10 全量复验、连续 3 轮 EC1 均未执行（`reports/sprint4/stage4-logs/scope.txt`） |
| EC2 准出 | **NO-GO**（`scope.txt` 记录） |
| 发布标签 | 无（`scope.txt` 记录）；镜像仅本地 ID，未推送 |
| 本轮可支持的最强结论 | 4.4.5 拓扑契约三轨在 default 轮与 3 副本 n3-final 轮全部 `rc=0`；离线夹具自检与组件探针见 §4/§5；**live 侧零结论、判不得放行** |

# Sprint 4（4.4.5）PowSyBl 集群回归测试用例（轨道 C — tester-reg-b）

> 版本：`v1.0`（Stage 2 测试先行，静态用例库，2026-12-30 冻结落盘，先于 `dev` 实现）
> 依据：`AGENTS.md`、`docs/02-requirements/sprint4-backlog.md`（§0、§2、§3、§5）、`docs/02-requirements/contracts/**`、`templates/交付与度量模板集.md`（第 1、2、3 节）
> 资产目录：`tests/qa-suite/regression-powsybl/`；入口 `run-sprint4.sh`（`--fixtures-only` / `--topology <compose-config.json>` / `--live`）；自检脚本 `sprint4/check_sprint4.py`（Python 3 标准库）；夹具 `fixtures/`（含 `manifest.json` 哈希清单）；只读复用 `ieee/` 与 `n1-sprint2/`
> **静态测试用例库声明（1:N 复用规范）**：本文件为可跨 Sprint 与多轮回归复用的静态测试用例库，**不承载任何瞬时执行状态或测试结果**；各版本、各轮次的执行结果与缺陷追溯统一落盘至 `reports/sprint4/test-runs/run-4.4.5-<round>.md`（模板集第 2.5 节，逐条携带 `TC ID`）。
> 容差口径：浮点断言使用绝对或相对容差 `1e-4`（满足其一即通过）；整数字段精确相等；求解器运行 `tolerance=1e-6`（`AC-D3` 冻结口径）；禁止字符串化精确比对。IEEE_14 AC 基线 `totalLossMw = 13.393272 ± 1e-4`。
> 编号规则：`TC-CLSIM-0001` ~ `TC-CLSIM-0006`（共 6 条，Sprint 4 轨道 C 起点，与 Sprint 1~3 的 `TC-REGB-*` 及 A/B 轨 `TC-CLINT-*`/`TC-CLREG-*` 全局无重复）。
> 运行环境依赖（`--live`）：`SC_BASE_URL`（默认 `http://127.0.0.1:28200`，仅经 Nginx 网关公开契约）、`SC_TOKEN`（仿真工程师 JWT，必填）；`SC_ADMIN_TOKEN`（可选）、`SC_EXPECT_REPLICAS`（默认 2）、`SC_SCALE_PROBE`（置 1 时执行容量边界探测）、`SC_TASK_TIMEOUT`、`REGB_S4_LOG_DIR`（证据归档目录）。未配置必填项的场景标注 `BLOCKED` 并非零退出；网络错误按失败处理，不计为预期红灯。

## 第 1 节 7 列标准测试用例表

| TC ID | 关联 UC / AC | 测试类型与方法 | 前置条件 | 测试步骤 / 输入 | 预期结果（可观测断言） | 优先级 |
| --- | --- | --- | --- | --- | --- | --- |
| TC-CLSIM-0001 | UC-12 MF、UC-14 MF；PBI-20/22；AC-20-1、AC-19-4、AC-21-5 | 回归 / 部署契约静态校验（等价类 + 边界） | 宿主导出 `docker compose config --format json`（仅 `services` 对象及 `image`/`deploy`/`ports`/`environment` 白名单/`volumes`/`container_name`/`command`，敏感字段已删）；本地夹具 `fixtures/topology-4.4.4.json` 与 `fixtures/topology-4.4.5.json` 可读 | 1) 执行 `run-sprint4.sh --topology <compose-config.json>`（只读该 JSON）；2) 分别以 `fixtures/topology-4.4.4.json` 与 `fixtures/topology-4.4.5.json` 演练入口；3) 执行 `run-sprint4.sh --fixtures-only` 复核夹具哈希与入口可执行性 | 必需服务名 `gateway`/`core`/`webconsole`/`simulation-service`/`sim-redis` 齐全；`simulation-service` 为单一可扩容服务名且 `deploy.replicas ≥ 2`（缺省 2）、`core`/`webconsole` 同样以 `deploy.replicas ≥ 2` 声明、无 `container_name`、无 `simulation-service-1/-2` 固定实例名；`core`/`webconsole`/`simulation-service`/`gateway` 无宿主 bind 挂载、无共享卷；`sim-redis` 可观测 `appendonly yes`（AOF）；镜像无 `:latest` 且 `sconnect/*` 固定 `4.4.5`；`4.4.4` 夹具输出带 `TC-CLSIM-0001` 的 `EXPECTED-MISSING` 明细并退出 1，`4.4.5` 夹具退出 0 | P0 |
| TC-CLSIM-0002 | UC-12 MF、UC-14 MF；PBI-20/22；AC-22-5、AC-20-3 | 功能 / 真实异步求精（等价类） | 网关 `SC_BASE_URL` 可达且 `SC_TOKEN` 为 `SIMULATION_ENGINEER` JWT；内置 `IEEE_14` 可实例化；集群处于 2 副本或故障注入（宿主 kill core-1 / 单 simulation 副本）后状态 | 1) `POST /api/simulation/models/built-in/IEEE_14/instantiate`；2) `POST /api/simulation/tasks` 提交 `taskType=LOAD_FLOW`、`parameters={"mode":"AC","tolerance":1e-6,"maxIterations":30}`；3) 轮询 `GET /api/simulation/tasks/{taskId}` 至终态；4) `GET /api/simulation/tasks/{taskId}/result` 并记录模型/结果哈希 | 受理返回 `202` 且最终 `status="SUCCEEDED"`、`progressPercent=100`；`loadFlow.converged=true`；`loadFlow.summary.totalLossMw` 与 `13.393272` 在 `1e-4` 内一致；`busCount=14`、`branchCount=20` 整数精确；`engine.solverName` 非空且非 `MOCK`/`STUB`；证据归档含 `modelSha256` 与结果字节 `sha256` | P0 |
| TC-CLSIM-0003 | UC-06 AF3、UC-14 MF；PBI-22；AC-22-5 | 回归 / 查询一致性与哈希溯源 | 已完成 TC-CLSIM-0002 的 `IEEE_14` AC 任务且结果可查询；`SC_TOKEN` 已配置 | 1) 连续两次 `GET /api/simulation/tasks/{taskId}/result` 计算 `sha256`；2) `GET /api/simulation/tasks/{taskId}` 核对状态与进度；3) 比对 `result.taskId`、`result.modelSha256` 与模型元数据；4) 若存在 `result.diagram` 则 `GET .../diagram?type=<type>` 比对 `sha256` | 两次结果正文 `sha256` 完全一致且已归档；任务详情 `status="SUCCEEDED"`、`progressPercent=100`；`result.taskId` 等于任务 ID；`result.modelSha256` 等于实例化模型 `sha256`；图引用与导出正文哈希一致；任一字段缺失或不一致输出实测值并关联 `BUG-SIM-*` | P1 |
| TC-CLSIM-0004 | UC-06 MF、UC-06 AF1、UC-14 AF4（PowSyBl 图形/SVG 子集，非全量覆盖）；PBI-22；AC-22-5、AC-17-2 | 安全 / SVG 零 XSS 与可复现（边界） | `SC_SIM_DIAGRAM_ENABLED=true`；`SC_TOKEN` 已配置；`IEEE_14` 可实例化 | 1) 提交 `LOAD_FLOW` AC（`generateDiagram=true`、`diagramType="SLD"`）两次同参任务；2) 再提交 `diagramType="NAD"` 任务；3) 对每份 SVG 扫描 `<script`、`on*=`、`javascript:`、`foreignObject` 并做 XML 解析；4) 每任务两次 `GET .../diagram?type=...` 计算 `sha256` 并比对 `result.diagram.sha256` | 每份 SVG 四类禁止模式命中数均为 `0`；XML 可解析且根元素为 `svg`；同一任务两次 `GET` 字节 `sha256` 一致并与 `result.diagram.sha256` 一致；两次独立 SLD 任务产物 `sha256` 完全一致（无时间戳/随机 ID 等易变内容）；模型/结果/图形哈希全部归档 | P0 |
| TC-CLSIM-0005 | UC-05 MF、UC-14 MF；PBI-22；AC-16-3、AC-22-5 | 回归 / N-1 40 故障真实结果与 `VariantManager` 复用 | `SC_TOKEN` 已配置；`n1-sprint2/ieee30-n1-40-contingencies.json`（40 条 `C-001..C-040`）与 `ieee/ieee30-ac-baseline.json` 可读；`IEEE_30` 可实例化 | 1) 实例化 `IEEE_30`；2) `POST /api/simulation/tasks` 提交 `taskType=N1_SECURITY_ANALYSIS`、`mode=AC`、`tolerance=1e-6`、`contingencies` 取夹具 40 条；3) 轮询至 `SUCCEEDED` 并 `GET .../result`；4) 核对场景集合、四状态计数、越限计数、`securityAnalysis.baseCase` 网损与基线 | 终态 `SUCCEEDED`；`securityAnalysis.contingencies` 长度 `40` 且 `contingencyId` 集合与夹具完全一致；`CONVERGED+NON_CONVERGED+ISLANDED+SKIPPED=40`（整数精确）；`summary.violationCount=len(violations)`；`baseCase` 的 `totalLossMw` 与 `IEEE_30 AC` 基线（`1e-4`）一致；结果规范化哈希与字节 `sha256` 归档；零 Mock/Stub | P0 |
| TC-CLSIM-0006 | UC-12 AF4、UC-13 AF4、UC-14 AF4；PBI-20/21/22；AC-20-2、AC-20-3、AC-21-4、AC-22-2、AC-22-4 | 回归 / 伸缩一致性、重复投递幂等与容量边界（Pairwise） | `SC_TOKEN` 已配置；`SC_EXPECT_REPLICAS` 默认 `2`（可设 `3`）；可选 `SC_SCALE_PROBE=1` 启用容量边界探测；故障注入条件：宿主脚本执行 2→3→2 伸缩或重复投递同一 `taskId` | 1) 以相同参数连续提交两个**不带** `Idempotency-Key` 的 `IEEE_14` AC 任务并比较规范化结果；2) 以同一 `Idempotency-Key` 与同载荷连续提交两次；3) 以 `SC_EXPECT_REPLICAS` 并发提交同载荷合法任务批次；4) 可选（`SC_SCALE_PROBE=1`）近同时提交 `replicas*12+1` 个合法任务探测容量上限 | 两次无键提交生成两个不同 `taskId`，均 `SUCCEEDED`，`loadFlow` 数值在 `1e-4` 内一致且规范化结果 `sha256` 相同；同键同载荷两次返回同一 `202` 与同一 `taskId`（仅 1 条任务）；并发批次受理数等于副本数且全部 `SUCCEEDED`、规范化结果 `sha256` 收敛为 1 个、无永久 `PENDING`；容量探测受理数 ≤ `replicas*12`、超容量返回 `429` + `SIM-429-001`、终态唯一无泄漏 | P0 |

## 第 2 节 UC (MF/AF) × TC 覆盖追溯矩阵

> 本轨（PowSyBl 回归）所辖增量路径与 Sprint 4 复验路径全部登记；手工操作/故障注入条件写入备注列。`覆盖状态` 取 `Covered / Gap / Blocked`，Sprint 4 冻结静态映射全部 `Covered`。

| UC | 路径 | 验收要点摘要 | 覆盖 TC ID | 覆盖状态 | 备注 / 缺陷 |
| --- | --- | --- | --- | --- | --- |
| UC-12 | MF | `simulation-service` 单一可扩容服务名（缺省 2 副本）、Docker DNS 健康实例、Kafka 消费组分摊、经网关真实潮流完成 | TC-CLSIM-0001, TC-CLSIM-0002, TC-CLSIM-0006 | Covered | 集群部署契约由 `--topology` 校验；真实求解经 `SC_BASE_URL=:28200` 网关；宿主 2→3→2 伸缩脚本为手工注入条件 |
| UC-12 | AF4 | 伸缩/重平衡期重复投递按 `taskId` 幂等，结果文件/告警/状态不重复 | TC-CLSIM-0006 | Covered | 故障注入：宿主伸缩 2→3→2 或重复投递同一 `taskId`；`SC_EXPECT_REPLICAS=3` 覆盖 3 副本；结果规范化哈希唯一 |
| UC-13 | AF4 | 跨节点并发提交/重试竞争下计数精确、终态唯一、无丢失更新；无键请求不被代理去重 | TC-CLSIM-0006 | Covered | 并发批次 + 无键双提交 + 同键幂等；可选 `SC_SCALE_PROBE=1` 探测 `replicas*12` 容量边界（`429` + `SIM-429-001`） |
| UC-14 | MF | Core 切换、故障重试、重复交付幂等后真实 AC/DC 潮流与 N-1 结果与 `4.4.4` 基线 `1e-4` 一致 | TC-CLSIM-0001, TC-CLSIM-0002, TC-CLSIM-0003, TC-CLSIM-0005 | Covered | 手工/故障注入：宿主停止 core-1 或单 simulation 副本后执行 `--live`；`IEEE_14 AC totalLossMw=13.393272±1e-4`；N-1 40 故障基线 |
| UC-14 | AF4 | 既有 UC-01~10 全量复验零退化（19 错误码、400/503/429 顺序、11 开关、真实告警、SVG/取消/上传） | TC-CLSIM-0002, TC-CLSIM-0003, TC-CLSIM-0004, TC-CLSIM-0005, TC-CLSIM-0006 | Covered | 三轨联合；本轨承担 PowSyBl 数值/图形/N-1/幂等子集，其余路径由 A/B 轨矩阵承接 |
| UC-04 | MF | AC/DC 潮流提交、收敛与结果展示 | TC-CLSIM-0002, TC-CLSIM-0003 | Covered | Sprint 1~3 回归复验：`IEEE_14` AC 数值与查询一致性；DC 数值沿用 `TC-REGB-097` |
| UC-05 | MF | N-1 批量扫描与越限清单 | TC-CLSIM-0005 | Covered | Sprint 2~3 回归复验：40 故障四状态与 `baseCase` 数值 |
| UC-06 | MF | SVG 消毒渲染与 ECharts 图表 | TC-CLSIM-0004 | Covered | Sprint 2~3 回归复验：SLD/NAD 导出与可复现 |
| UC-06 | AF1 | 含脚本 SVG 被消毒，零 XSS | TC-CLSIM-0004 | Covered | 禁止模式扫描 `<script`/`on*=`/`javascript:`/`foreignObject` |
| UC-06 | AF3 | 导出结果 JSON 与 SVG | TC-CLSIM-0003 | Covered | 结果 JSON 两次查询哈希一致、图引用哈希一致 |
| UC-02 | AF3 | 重复消费按 `taskId` 幂等 | TC-CLSIM-0006 | Covered | 同键同载荷同一 `taskId`；宿主机重复投递为故障注入条件 |
| UC-10 | MF | 强杀 1 副本后接管，MTTR ≤30s | TC-CLSIM-0002, TC-CLSIM-0005 | Covered | 故障注入：宿主 kill core-1 / 单 simulation 副本后执行 `--live`，被接管任务仍真实求解且数值基线一致 |

## 第 3 节 夹具与入口清单（离线可复现）

| 文件 | 用途 | 校验方式 |
| --- | --- | --- |
| `run-sprint4.sh` | 轨道 C Sprint 4 独立入口（`set -eu`，定位自身目录，调用 Python 3 标准库） | `bash -n` + `--fixtures-only` |
| `sprint4/check_sprint4.py` | `--fixtures-only` / `--topology` / `--live` 断言实现与证据归档 | `--fixtures-only` 覆盖静态库纯净度、全局 TC 唯一性、矩阵覆盖、夹具哈希、拓扑双夹具 |
| `fixtures/topology-4.4.4.json` | `4.4.4` 旧拓扑样本（`core`/单 `webconsole`/`simulation-service-1,2` 固定名、无网关、无 `sim-redis`） | `--topology` 输出带 `TC-CLSIM-0001` 的 `EXPECTED-MISSING` 并退出 1 |
| `fixtures/topology-4.4.5.json` | `4.4.5` 冻结拓扑样本（`gateway`/`core`/`webconsole`/`simulation-service` 均 `deploy.replicas`、`sim-redis` AOF、镜像 `4.4.5`） | `--topology` 退出 0 |
| `fixtures/manifest.json` | 夹具字节 `sha256` 与规范化 JSON `canonical_sha256` 清单 | `--fixtures-only` 逐文件比对 |
| `n1-sprint2/ieee30-n1-40-contingencies.json` | N-1 40 故障输入夹具（只读复用） | `--fixtures-only` 计数 = 40 |
| `ieee/ieee30-ac-baseline.json` | `IEEE_30 AC` 基线（`losses.activePowerMw`） | `--live` TC-CLSIM-0005 容差比对 |

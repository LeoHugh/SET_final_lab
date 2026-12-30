# Sprint 4（4.4.5）Stage 2 红灯先行执行结果表（1:N Test Run — TDD Red-Light）

> 模板依据：`templates/交付与度量模板集.md` 第 2.5 节（1:N 分离：静态用例库不带执行状态，本报告逐条携带 `TC ID`、来源用例文件与预期断言）。
> 诚实红线：本轮仅执行宿主编排器归档的离线夹具自检（`--fixtures-only`, rc=0）与 4.4.4 基线拓扑断言（`--topology`, rc=1 即有效 TDD 红灯）；全部 `--live` 用例均未执行，如实标为 `NOT_EXECUTED`。**4.4.4 为红灯参照版本**；以 `red-2` 最新证据为准，`red-1` 宿主遗漏 ec1 夹具挂载的失败记录原样保留。

## 1. 执行元数据

| 字段 | 内容 |
| --- | --- |
| Run ID | `RUN-4.4.5-REDLIGHT` |
| 目标版本 / 镜像 | 4.4.4 基线拓扑（导出 JSON 中 `sconnect/simulation:4.4.4`）；待测目标 `sconnect-4.4.5` |
| 执行轮次与性质 | `stage2-red-light`（红/绿灯脚本的夹具自检与拓扑红灯，非 live 业务测试） |
| 环境与拓扑 | 宿主导出 Git 4.4.4 原版 Compose 脱敏 JSON（14 服务，无 `gateway`/`simulation-service` 单一服务/`sim-redis`）+ 无网络 Python 容器 |
| 执行时间与汇总 | `2026-12-30`；`PASS=0 / FAIL=4 / SKIP=0 / BLOCKED=0 / NOT_EXECUTED=16`（共 20 条 Sprint 4 新增 TC） |
| 归档证据目录 | `reports/sprint4/red-light/`（`red-2.json` 及三轨 `red-2` 日志为最新有效证据；`red-1` 保留） |
| 夹具自检（非 TC 判定） | integration `--fixtures-only` rc=0（PASS=15 FAIL=0）；regression-sconnect `--fixtures-only` rc=0（含 `ec1-sample.xiidm present`）；regression-powsybl `--fixtures-only` rc=0（66 checks） |

## 2. 逐条测试执行结果表（8 列，显式携带静态用例引用）

| TC ID | 来源用例文件 | 用例摘要 / 预期断言（摘自用例库） | 本轮实际结果 | 判定 | 证据日志 / 退出码 | 关联 BUG ID | 备注 |
| --- | --- | --- | --- | :---: | --- | --- | --- |
| TC-CLINT-0001 | `tests/qa-suite/integration/test-cases-sprint4.md` | 拓扑仅 `gateway` 发布 28200，其余服务无宿主端口；`gateway`/四应用服务镜像固定 4.4.5 无 `:latest`；全停 503+`SIM-503-001` ≤2s | 4.4.4 拓扑断言失败：缺 `gateway`/`simulation-service`/`sim-redis`，3 项 FAIL；live 部分未执行 | `FAIL` | `reports/sprint4/red-light/integration-red-2-topology.txt` (`rc=1`)；夹具 `integration-red-2-fixtures-only.txt` (`rc=0`) | — | TDD 红灯预期；live NOT_EXECUTED |
| TC-CLINT-0002 | `tests/qa-suite/integration/test-cases-sprint4.md` | 20 次请求 `X-SC-Upstream` 去重集合 ≥2 且伪造头被覆盖；停 core-1 ≤5s 切换 | 未执行（仅 live） | `NOT_EXECUTED` | — | — | 待 Stage 4 集群 live |
| TC-CLINT-0003 | `tests/qa-suite/integration/test-cases-sprint4.md` | 存在单服务 `simulation-service` 且 `deploy.replicas=2`、无 `-1/-2` 固定名；`core`/`webconsole` 副本=2；`sim-redis` AOF；无 bind 共享卷；镜像 4.4.5 | 4.4.4 拓扑断言失败：缺 `simulation-service`/`sim-redis`，存在固定名 `simulation-service-1/-2`；3 项 FAIL | `FAIL` | `reports/sprint4/red-light/integration-red-2-topology.txt` (`rc=1`) | — | TDD 红灯预期；live NOT_EXECUTED |
| TC-CLINT-0004 | `tests/qa-suite/integration/test-cases-sprint4.md` | 同一 JWT 在两 core 均 200；篡改/缺失令牌 401+`SIM-401-001`；不回显令牌 | 未执行（仅 live） | `NOT_EXECUTED` | — | — | 待 Stage 4 集群 live |
| TC-CLINT-0005 | `tests/qa-suite/integration/test-cases-sprint4.md` | `CUSTOMER_USER` 403+`SIM-403-001`；跨租户 403+`SIM-403-002`；跨节点撤权 ≤5s 全部 403 | 未执行（仅 live） | `NOT_EXECUTED` | — | — | 待 Stage 4 集群 live |
| TC-CLINT-0006 | `tests/qa-suite/integration/test-cases-sprint4.md` | 100 并发提交受理数 ≤ `副本数×12`（24/36），拒绝均为 429+`SIM-429-001`，无 5xx | 未执行（仅 live） | `NOT_EXECUTED` | — | — | 待 Stage 4 集群 live |
| TC-CLINT-0007 | `tests/qa-suite/integration/test-cases-sprint4.md` | 同键同载荷 5 次仅 1 个 taskId；同键不同载荷 409+`SIM-409-001`；无键 10 次得 10 个不同 taskId；错误优先级 401→404→400→202 | 未执行（仅 live） | `NOT_EXECUTED` | — | — | 待 Stage 4 集群 live |
| TC-CLREG-0001 | `tests/qa-suite/regression-sconnect/test-cases-sprint4.md` | 拓扑含 `gateway`/`core`/`webconsole`/`simulation-service`/`sim-redis`；`deploy.replicas` 2/2/2；仅 28200 入站；镜像 4.4.5；AOF；无 bind 共享卷 | 4.4.4 拓扑断言失败 32 项（缺 `gateway`/`simulation-service`/`sim-redis`、固定名副本、旧镜像、宿主端口直连）；夹具自检 rc=0 | `FAIL` | `reports/sprint4/red-light/regression-sconnect-red-2-topology.txt` (`rc=1`)；夹具 `regression-sconnect-red-2-fixtures-only.txt` (`rc=0`) | — | TDD 红灯预期；red-1 ec1 挂载失败为宿主遗漏已修正 |
| TC-CLREG-0002 | `tests/qa-suite/regression-sconnect/test-cases-sprint4.md` | 经 28200 根路径/静态资源与 API 均 200；双实例 `X-SC-Upstream`；伪造头被覆盖；无令牌 401；内部端点 403/404 | 未执行（仅 live） | `NOT_EXECUTED` | — | — | 待 Stage 4 集群 live |
| TC-CLREG-0003 | `tests/qa-suite/regression-sconnect/test-cases-sprint4.md` | 跨 core 20 次 200 且 ≥2 实例 ID；篡改/无令牌 401；`CUSTOMER_USER` 403；跨租户 403+`SIM-403-002`；跨节点撤权 ≤5s 403 | 未执行（仅 live） | `NOT_EXECUTED` | — | — | 待 Stage 4 集群 live |
| TC-CLREG-0004 | `tests/qa-suite/regression-sconnect/test-cases-sprint4.md` | 经网关设备创建/凭据/遥测回读 200，`temperature=42±1e-4`；规则链/告警/计算字段/看板 200；`/healthz-web` 200；`/api/ws` 101 | 未执行（仅 live） | `NOT_EXECUTED` | — | — | 待 Stage 4 集群 live |
| TC-CLREG-0005 | `tests/qa-suite/regression-sconnect/test-cases-sprint4.md` | EC1 4.4.5 扩展：内置模型 200（14/30/118）；实例化 201；任务 `SUCCEEDED`、`totalLossMw=13.393272±1e-4`；内部端点 403/404；`CUSTOMER_USER` 403 | 未执行（仅 live；ec1 夹具清单在 red-2 `--fixtures-only` 校验 PASS） | `NOT_EXECUTED` | `reports/sprint4/red-light/regression-sconnect-red-2-fixtures-only.txt` (`rc=0`，仅夹具) | — | EC1 独立 `ec1/smoke.sh` 红灯本轮未执行 |
| TC-CLREG-0006 | `tests/qa-suite/regression-sconnect/test-cases-sprint4.md` | 单 webconsole/单仿真副本故障期间 200；全停时 503+`SIM-503-001` ≤2s、无侧效应、既有任务查询 200；恢复 ≤30s | 未执行（仅 live，依赖宿主注入故障命令） | `NOT_EXECUTED` | — | — | 待 Stage 4 集群 live |
| TC-CLREG-0007 | `tests/qa-suite/regression-sconnect/test-cases-sprint4.md` | 2→3→2 伸缩实例数 ≤30s 收敛，既有任务查询 200，缩容无第 3 实例残留 | 未执行（仅 live，依赖宿主注入伸缩命令） | `NOT_EXECUTED` | — | — | 待 Stage 4 集群 live |
| TC-CLSIM-0001 | `tests/qa-suite/regression-powsybl/test-cases-sprint4.md` | 拓扑需 5 服务齐全、`simulation-service` 单一可扩容名、`deploy.replicas≥2`、`sim-redis` AOF、镜像 4.4.5 无 `:latest`；4.4.4 夹具输出 10 项 EXPECTED-MISSING 且 rc=1，4.4.5 夹具 rc=0 | 4.4.4 拓扑断言失败 20 项 EXPECTED-MISSING；夹具自检 66 项 PASS（含 4.4.4 10 项缺失/4.4.5 通过） | `FAIL` | `reports/sprint4/red-light/regression-powsybl-red-2-topology.txt` (`rc=1`)；夹具 `regression-powsybl-red-2-fixtures-only.txt` (`rc=0`) | — | TDD 红灯预期；live NOT_EXECUTED |
| TC-CLSIM-0002 | `tests/qa-suite/regression-powsybl/test-cases-sprint4.md` | IEEE_14 AC 真实求解 `SUCCEEDED`，`converged=true`，`totalLossMw=13.393272±1e-4`，`busCount=14`/`branchCount=20`，`solverName` 非 MOCK/STUB | 未执行（仅 live） | `NOT_EXECUTED` | — | — | 待 Stage 4 集群 live |
| TC-CLSIM-0003 | `tests/qa-suite/regression-powsybl/test-cases-sprint4.md` | 两次结果正文 sha256 一致；`result.taskId`/`modelSha256` 与模型一致；图引用哈希与导出正文一致 | 未执行（仅 live） | `NOT_EXECUTED` | — | — | 待 Stage 4 集群 live |
| TC-CLSIM-0004 | `tests/qa-suite/regression-powsybl/test-cases-sprint4.md` | SVG 四类禁用模式命中 0、XML 可解析；同任务两次 GET sha256 一致；两次独立 SLD 任务产物 sha256 一致 | 未执行（仅 live） | `NOT_EXECUTED` | — | — | 待 Stage 4 集群 live |
| TC-CLSIM-0005 | `tests/qa-suite/regression-powsybl/test-cases-sprint4.md` | IEEE_30 N-1 40 故障 `SUCCEEDED`；contingencyId 集合与夹具一致；四状态计数和=40；`violationCount=len(violations)`；baseCase 与基线 1e-4 一致 | 未执行（仅 live） | `NOT_EXECUTED` | — | — | 待 Stage 4 集群 live |
| TC-CLSIM-0006 | `tests/qa-suite/regression-powsybl/test-cases-sprint4.md` | 无键两次得 2 个 taskId；同键同载荷同 taskId；并发受理数=副本数；超容量 429+`SIM-429-001`；规范化结果 sha256 唯一 | 未执行（仅 live） | `NOT_EXECUTED` | — | — | 待 Stage 4 集群 live |

## 3. 本轮说明

- 本轮 20 条 Sprint 4 新增 TC 中：4 条仅执行了离线拓扑断言并如期在 4.4.4 基线上失败（TDD 红灯有效证据），16 条 `--live` 用例全部 `NOT_EXECUTED`；无任何 `PASS` 结论。
- `red-2` 为最新权威证据：三轨 `--fixtures-only` 均 `rc=0`、三轨 `--topology` 均 `rc=1`。`red-1` 中 regression-sconnect `--fixtures-only` 因宿主遗漏 ec1 夹具挂载返回 `rc=1`，记录已保留，`red-2` 已修正为 `rc=0`。
- EC1 独立脚本 `tests/qa-suite/ec1/smoke.sh` 本轮未执行（未改动 4.4.4 资产，EC1 集群化扩展由 TC-CLREG-0005 在 Stage 4 执行）。
- 本记录仅用于 Stage 2 TDD 准入追溯，不代替 EC1/EC2 实际业务验证。

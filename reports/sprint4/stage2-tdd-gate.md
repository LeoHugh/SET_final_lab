# SConnect 4.4.5（Sprint 4）Stage 2 TDD 准入门禁报告

gate=NO-GO

> 范围：仅 Stage 2 TDD 测试先行准入门禁审计（静态用例库 + 红灯/夹具证据 + UC-11..14 Mapping），不代替 EC1/EC2，不代表任何实际业务验证。
> 编制：scrum-master（只读审计 `tests/qa-suite/`、`docs/02-requirements/`、`reports/sprint4/red-light/`；仅写 `reports/sprint4/`）。
> 报告模板：`templates/交付与度量模板集.md` 第 4 节三级报告体系。
> 审计命令：`python3 reports/sprint4/audit/stage2-tdd-audit.py --json reports/sprint4/audit/stage2-tdd-audit.json`（退出码 **1**，`gate=NO-GO`；stdout 归档 `reports/sprint4/audit/stage2-tdd-audit.stdout.log`）。

## 4.1 客观数据收集（事实与证据）

### 4.1.1 报告信息与交付清单

| 字段 | 内容 |
| --- | --- |
| Sprint / 版本 | Sprint 4 / 4.4.5（红灯参照版本 4.4.4） |
| 周期 | 2026-12-30（Stage 2 测试先行） |
| 负责人 | scrum-master |
| 门禁执行事实 | Stage 2 TDD 审计：**已执行**，命令 `python3 reports/sprint4/audit/stage2-tdd-audit.py --json reports/sprint4/audit/stage2-tdd-audit.json`，退出码 **1**，`findings`：CRITICAL **2** / MAJOR **1** / INFO **1**，脚本判定 `gate=NO-GO`。EC1：**未执行**；EC2：**未执行**（均不属 Stage 2 门禁）。 |
| 交付清单 | `reports/sprint4/audit/stage2-tdd-audit.py`（审计脚本）、`reports/sprint4/audit/stage2-tdd-audit.json`（原始 JSON）、`reports/sprint4/audit/stage2-tdd-audit.stdout.log`（完整 stdout）；`reports/sprint4/test-runs/run-4.4.5-redlight.md`（1:N 红灯 Test Run）；`reports/sprint4/stage2-tdd-gate.md`（本报告） |
| 红灯/夹具证据 | `reports/sprint4/red-light/` 共 14 个文件（三轨 × red-1/red-2 × fixtures-only/topology + `red-1.json`/`red-2.json`）；以 `red-2` 为最新权威证据，`red-1` 原失败记录保留 |

### 4.1.2 全库静态用例审计（12 文件，累计 Sprint 1..4）

采集命令同上（脚本自算，非人工清点）：

| 项 | 实算值 | 证据字段 |
| --- | --- | --- |
| 用例文件数 | 12（3 轨 × Sprint 1~4） | `files`、`global.files` |
| TC 总数 | **992**（Sprint1 320 + Sprint2 402 + Sprint3 250 + Sprint4 **20**） | `grand_total`、`sprint_totals` |
| Sprint 4 新增 | integration 7（`TC-CLINT-0001..0007`）+ regression-sconnect 7（`TC-CLREG-0001..0007`）+ regression-powsybl 6（`TC-CLSIM-0001..0006`）= **20** | `sprint_totals.sprint4` |
| 全局 TC ID 重号 | **0**（`duplicates=0`） | `global.dup_count` |
| 编号连续性（12 文件各前缀） | 全部 `continuous=true`（0 异常） | `global.continuity` |
| 严格 7 列（8 竖线、无裸竖线） | 992/992 行通过，`bad_width_rows=0`，12 文件均有 7 列表头 | `counts.bad_width_rows`、`files.*.bad_width` |
| TBD/TODO 占位 | 0 | `hygiene.*.tbd_todo` |
| 人工签表/审批字样 | 0（仅否定声明按语境排除） | `hygiene.*.signoff` |

### 4.1.3 1:N 静态用例库纯净度（瞬时执行状态扫描）

| 项 | 实算值 | 证据字段 |
| --- | --- | --- |
| 扫描文件数 | 12（全库） | `purity_1N.files_scanned` |
| 状态标记命中总行数 | **3**（`clean=false`） | `purity_1N.hits_total`、`hits` |
| 硬违规（库级瞬时执行状态声明） | **2**（CRITICAL） | `purity_1N.hard_violations` |
| 措辞命中（断言文本含“待执行原因”） | **1**（MAJOR） | `purity_1N.wording_hits` |
| Sprint 4 三份新用例库 | 0 命中（`待红灯/待执行/已通过` 均 0，无状态标签单元格） | 脚本 `hits` 无 sprint4 项 |

命中明细（可复查行号）：
1. `tests/qa-suite/regression-sconnect/test-cases-sprint2.md:81`（CRITICAL）：静态库说明行写入“全部用例状态 **待红灯 / 待执行**”。
2. `tests/qa-suite/regression-sconnect/test-cases-sprint3.md:225`（CRITICAL）：静态库统计行写入“执行状态：**Stage 2 测试先行 — 待红灯 / 待执行**”。
3. `tests/qa-suite/integration/test-cases-sprint2.md:298`（MAJOR）：预期结果列含“待执行原因”（语义为脚本输出契约，非库级状态声明，仍属应规范化字样）。

### 4.1.4 UC-11..14 MF/AF 追溯 Mapping（Sprint 4 三轨矩阵）

| 项 | 实算值 | 证据字段 |
| --- | --- | --- |
| 应覆盖路径 | **20**（UC-11..14 × MF/AF1..AF4） | `mapping_uc11_14.expected_paths` |
| 三轨合并 Covered | **20/20** | `mapping_uc11_14.covered_paths`、`covered` |
| Gap / Blocked | **0 / 0** | `gap_count`、`blocked_count` |
| 矩阵行数 / 状态 | integration 19 行、regression-sconnect 20 行、regression-powsybl 12 行，全部 `Covered` | `per_track.*.status_counter` |
| 悬空 TC 引用 / 未回链 TC | 0 / 0（三轨） | `per_track.*.dangling_count`、`unlinked_count` |
| Sprint 4 每 TC 至少回链 1 条 UC | 20/20 通过 | 脚本 `TC_NO_UC_BACKLINK` 无 finding |

### 4.1.5 红灯与夹具证据（`reports/sprint4/red-light/`，red-2 为最新权威）

| 日志文件 | 类型 | 记录 rc | 期望 | 判定 | 依据 |
| --- | --- | :---: | :---: | :---: | --- |
| `integration-red-2-fixtures-only.txt` | 夹具自检 | 0 | 0 | ok | `PASS=15 FAIL=0` |
| `integration-red-2-topology.txt` | 拓扑红灯 | 1 | 1 | ok | 3 项 FAIL，缺 `gateway`/`simulation-service`/`sim-redis` |
| `regression-sconnect-red-2-fixtures-only.txt` | 夹具自检 | 0 | 0 | ok | 含 `ec1-sample.xiidm present (1276 bytes)`、静态库纯净度 PASS |
| `regression-sconnect-red-2-topology.txt` | 拓扑红灯 | 1 | 1 | ok | `VERDICT = FAIL (failures=32)` |
| `regression-powsybl-red-2-fixtures-only.txt` | 夹具自检 | 0 | 0 | ok | `fixtures-only PASS (66 checks)`，4.4.4 夹具 10 项 EXPECTED-MISSING、4.4.5 夹具 PASS |
| `regression-powsybl-red-2-topology.txt` | 拓扑红灯 | 1 | 1 | ok | 20 项 EXPECTED-MISSING |
| `red-2.json` | 4.4.4 拓扑导出 | — | — | 有效 | 14 服务，含 `simulation-service-1/-2`，镜像 `sconnect/simulation:4.4.4`，无 `gateway`/`sim-redis` |
| `regression-sconnect-red-1-fixtures-only.txt` | 已知环境失败 | 1 | — | 保留记录 | 第 1 轮宿主遗漏 ec1 夹具挂载（`ec1 manifest missing`），red-2 已修正 rc=0（INFO） |

说明：EC1 独立脚本 `tests/qa-suite/ec1/smoke.sh` 红灯本轮 **未执行**（`standalone_smoke_redlight=NOT_EXECUTED`）；ec1 夹具清单由轨道 B `--fixtures-only` 覆盖，red-2 校验通过、red-1 失败记录保留。三轨 `red-1` 与 `red-2` 的拓扑导出 `red-1.json`/`red-2.json` 完全一致（14 服务、`sconnect/simulation:4.4.4`）。

## 4.2 客观数据分析（基线/阈值对比）

| 维度 | 核对项 | 目标 / 门槛 | 实算 | 状态 | 证据 |
| --- | --- | --- | --- | --- | --- |
| 流程 | 全局 TC ID 唯一 | duplicates = 0 | 0（992 条） | 达标 | `global.dup_count` |
| 流程 | 严格 7 列格式 | bad_width = 0 | 0 | 达标 | `counts.bad_width_rows` |
| 流程 | 1:N 纯净度 | 状态标记 = 0 | 命中 3 行（硬违规 2） | **不达标** | `purity_1N` |
| 流程 | UC-11..14 MF/AF 覆盖 | 20/20，Gap=0，Blocked=0 | 20/20，Gap 0，Blocked 0 | 达标 | `mapping_uc11_14` |
| 流程 | 三轨夹具 + 拓扑红灯（red-2） | 夹具 rc=0、拓扑 rc=1 | 3/3 轨均满足（6/6 日志） | 达标 | `red_light.logs` |
| 流程 | EC1 独立红灯 | 归档证据 | 未执行 | 未执行 | `red_light.ec1` |
| 代码/Bug/性能/团队 | 覆盖率、缺陷、P95、Token 等 | — | 未执行（Stage 2 无实现、无 live 执行；本轮不采集） | 未执行 | `reports/sprint4/metrics.json` 仅含 Stage 1/2 回合运行数据，未用于本门禁判定 |

关键偏差因果分析：

| 偏差项 | 客观影响 | 直接原因（证据指向） | 影响范围 | 关联责任角色 |
| --- | --- | --- | --- | --- |
| 静态用例库含瞬时执行状态（2 处 CRITICAL） | 违反 AGENTS.md 第 4 节 1:N 分离硬规则，`turn_guard.py` 可拦截，Stage 2 门禁阻断 | `regression-sconnect/test-cases-sprint2.md:81` 与 `test-cases-sprint3.md:225` 写入“待红灯 / 待执行”状态声明（历史遗留，Sprint 3 审计未覆盖纯净度检查） | Sprint 2/3 回归 A 静态库；不影响 Sprint 4 新库 | **tester-reg-a** |
| 断言文本含“待执行原因”字样（1 处 MAJOR） | 触碰字面状态标记，需规范化措辞 | `integration/test-cases-sprint2.md:298` 预期结果列以“待执行原因”描述脚本输出 | Sprint 2 集成静态库；不影响 Sprint 4 新库 | **tester-int** |
| EC1 独立红灯未执行 | 证据缺口（不阻断本门禁结论，但需登记） | 4.4.4 EC1 `smoke.sh` 为旧单网关拓扑且本轮未改，EC1 4.4.5 扩展由 TC-CLREG-0005 承担 | EC1 准入证据 | tester-reg-a（Stage 4 执行） |
| red-1 夹具 rc=1 | 已由 red-2 修正 | 第 1 轮宿主遗漏 ec1 夹具挂载，保留原失败记录后第 2 轮补齐 | 仅历史轮次记录 | 宿主编排器（已闭环） |

## 4.3 主观质量判定与过程改进

### 4.3.1 门禁判定

- **独立判定行：`gate=NO-GO`**
- 依据：审计脚本退出码 1，CRITICAL=2（1:N 纯净度硬违规 2 处）。Sprint 4 三轨 20 条新用例本身格式、编号、Mapping、夹具与拓扑红灯证据全部通过；阻断项为历史静态库（Sprint 2/3 回归 A）残留的瞬时执行状态声明，属测试资产合规缺陷，非业务实现问题。
- 复核放行条件（全部满足可重跑同一命令得出 `gate=GO`）：① `tester-reg-a` 删除 `regression-sconnect/test-cases-sprint2.md:81` 与 `test-cases-sprint3.md:225` 的状态声明，改为指向 `reports/<sprint>/test-runs/` 的静态表述；② `tester-int` 将 `integration/test-cases-sprint2.md:298`“待执行原因”改为“未执行原因（落盘字段）”；③ 重跑 `python3 reports/sprint4/audit/stage2-tdd-audit.py --json reports/sprint4/audit/stage2-tdd-audit.json` 退出码 0、`findings` 中 CRITICAL/MAJOR 均为 0。
- 本门禁与 `run-4.4.5-redlight.md` 一致：无任何 live 用例被声称通过，16 条 live TC 为 `NOT_EXECUTED`，4 条拓扑断言为预期红灯 `FAIL`；不代替 EC1/EC2。
- 本报告不含人工签表/审批栏位，全部结论附命令、退出码与可复查路径。

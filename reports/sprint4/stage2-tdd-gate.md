# SConnect 4.4.5（Sprint 4）Stage 2 TDD 准入门禁报告（复核）

gate=GO

> 范围：仅 Stage 2 TDD 测试先行准入门禁复核（静态用例库 1:N 纯净度 + UC-11..14 MF/AF Mapping + 三轨红灯/夹具证据）。不代替 EC1/EC2，不代表任何业务实现或 live 执行验证。
> 编制：scrum-master（只读审计 `tests/qa-suite/`、`docs/02-requirements/`、`reports/sprint4/red-light/`；仅写 `reports/sprint4/`）。模板：`templates/交付与度量模板集.md` 第 4 节三级报告体系。
> 复核命令：`python3 reports/sprint4/audit/stage2-tdd-audit.py --json reports/sprint4/audit/stage2-tdd-audit.json`（**退出码 0**，`gate=GO`）；stdout 归档 `reports/sprint4/audit/stage2-tdd-audit.stdout.log`。复用原程序未改动（`stage2-tdd-audit.py` sha256 `05dc07b549090868b1c0b43ab027a81003b6919f79fd816edf22378b82fe25e8`）。
> 初审原件保留：`reports/sprint4/stage2-tdd-gate-first.md`、`reports/sprint4/audit/stage2-tdd-audit-first.json`（sha256 `4bbd4ad0e2c7dfb7fa432675bba5ffcdc3249168f4f3557ceb382fbe6718b96f`）、`reports/sprint4/audit/stage2-tdd-audit-first.stdout.log`。

## 4.1 客观数据收集（事实与证据）

### 4.1.1 报告信息与门禁执行事实

| 字段 | 内容 |
| --- | --- |
| Sprint / 版本 | Sprint 4 / 4.4.5（红灯参照 4.4.4） |
| 周期 | 2026-12-30（Stage 2 初审 → 两测试角色整改 → scrum-master 复核） |
| 负责人 | scrum-master |
| 复核执行事实 | 复核命令 **已执行**，退出码 **0**；`findings`：CRITICAL **0** / MAJOR **0** / INFO **1**；脚本判定 `gate=GO`（`audit/stage2-tdd-audit.json`） |
| 初审对照（first 版） | `gate=NO-GO`，退出码 1，CRITICAL **2** / MAJOR **1** / INFO **1**，`purity_1N.hits_total=3`（hard 2 + wording 1） |
| EC1 / EC2 | **EC1：未执行；EC2：未执行**（均不属 Stage 2 门禁范围，本报告不放行 EC1/EC2） |
| 复核交付物 | `stage2-tdd-gate.md`（本报告）、`audit/stage2-tdd-audit.json`、`audit/stage2-tdd-audit.stdout.log`、`stage2-tdd-gate-first.md`、`audit/stage2-tdd-audit-first.json`、`audit/stage2-tdd-audit-first.stdout.log`；既有 `test-runs/run-4.4.5-redlight.md`（红灯 Test Run，1:N 独立文件） |

### 4.1.2 初审整改逐项核对（两测试角色已修复历史措辞）

| # | 初审 finding（first 版） | 责任角色 | 整改后实际内容（复核读取原文） | 复核结果 |
| --- | --- | --- | --- | --- |
| 1 | CRITICAL `PURITY_STATUS`：`regression-sconnect/test-cases-sprint2.md:81` 写“全部用例状态 **待红灯 / 待执行**” | tester-reg-a | 第 81 行改为“本轨范围内 **Gap = 0、Blocked = 0**；逐条执行结果按分轮 Test Run 报告记录（`reports/<sprint>/test-runs/run-<version>-<round>.md`，模板见模板集第 2.5 节）”，无任何瞬时状态字样 | **已闭环**（该行命中消失） |
| 2 | CRITICAL `PURITY_STATUS`：`regression-sconnect/test-cases-sprint3.md:225` 写“执行状态：**Stage 2 测试先行 — 待红灯 / 待执行**” | tester-reg-a | 第 225 行改为统计句 + “逐条执行结果见分轮…”静态表述，状态声明删除 | **已闭环** |
| 3 | MAJOR `PURITY_WORDING`：`integration/test-cases-sprint2.md:298` 预期结果列含“待执行原因” | tester-int | 第 298 行 `TC-SIMINT-374` 预期结果改为“以 `[FAIL]` + 尚未运行的原因 + 复测命令落盘”；角色整改日志 `agent-logs/s4-clarify-regression-assertion.log`（`rc=0`，仅改动该行，TC ID/关联 UC/步骤/断言未变，该字样出现次数 0） | **已闭环** |
| 4 | INFO `REDLIGHT_ROUND1_KNOWN`：`regression-sconnect-red-1-fixtures-only.txt` rc=1 | 宿主编排器 | 保留原失败记录不变，以 `red-2`（rc=0）为权威 | **按设计保留（INFO，不阻断）** |

复核依据字段：`purity_1N.files_scanned=12`、`hits_total=0`、`hard_violations=0`、`wording_hits=0`、`clean=true`；`findings` 仅剩 1 条 INFO。

### 4.1.3 静态用例库结构（12 文件，Sprint 1..4 累计）

| 项 | 实算值 | 证据字段 |
| --- | --- | --- |
| 文件数 / TC 总数 | 12 文件；**992** 条（Sprint1 320 + Sprint2 402 + Sprint3 250 + Sprint4 **20**） | `global.files`、`sprint_totals`、`grand_total` |
| Sprint 4 新增 | integration 7（`TC-CLINT-0001..0007`）+ regression-sconnect 7（`TC-CLREG-0001..0007`）+ regression-powsybl 6（`TC-CLSIM-0001..0006`）= **20** | `sprint_totals.sprint4` |
| 全局 TC ID 重号 | **0** | `global.dup_count` |
| 编号连续性 | 12 文件各前缀全部 `continuous=true` | `global.continuity` |
| 严格 7 列格式 | `bad_width_rows=0`，12 文件均有 7 列表头 | `counts.bad_width_rows`、`files.*.header_7col` |
| TBD/TODO、人工签表字样 | 0 / 0 | `hygiene.*` |

### 4.1.4 UC-11..14 MF/AF 追溯 Mapping（Sprint 4 三轨矩阵，20 条路径）

| 项 | 实算值 | 证据字段 |
| --- | --- | --- |
| 应覆盖路径 | **20**（UC-11/12/13/14 × MF、AF1、AF2、AF3、AF4） | `mapping_uc11_14.expected_paths` |
| 三轨合并 Covered | **20/20**；Gap **0**、Blocked **0** | `covered_paths`、`covered`、`gap_count`、`blocked_count` |
| 每轨 Sprint 4 TC 数 / 矩阵状态 | integration 7 条 / 19 行；regression-sconnect 7 条 / 20 行；regression-powsybl 6 条 / 12 行，全部 `Covered` | `per_track.*.s4_tc_rows`、`status_counter` |
| 悬空引用 / 未回链 TC | 0 / 0（三轨） | `per_track.*.dangling_count`、`unlinked_count` |
| 每条 S4 TC 回链 UC 路径 | 20/20 通过（无 `TC_NO_UC_BACKLINK` finding） | `findings` |

20 条路径明细见 `audit/stage2-tdd-audit.json` → `mapping_uc11_14.covered`（逐项 `UC-nn MF|AFk` 列表，本报告不复述以避免二次转抄偏差）。

### 4.1.5 三轨红灯与夹具证据（`reports/sprint4/red-light/`，以 red-2 为权威）

| 日志文件（12 份，3 轨 × red-1/2 × 2 类 + `red-1.json`/`red-2.json`） | 类型 | 记录 rc | 期望 | 判定 | 关键输出 |
| --- | --- | :---: | :---: | :---: | --- |
| `integration-red-2-fixtures-only.txt` | 夹具自检 | 0 | 0 | ok | `PASS=15 FAIL=0` |
| `integration-red-2-topology.txt` | 拓扑红灯 | 1 | 1 | ok | 缺 `gateway`/`sim-redis`/`simulation-service`（3 项 FAIL） |
| `regression-sconnect-red-2-fixtures-only.txt` | 夹具自检 | 0 | 0 | ok | 含 `ec1-sample.xiidm present`、静态库纯净度 PASS |
| `regression-sconnect-red-2-topology.txt` | 拓扑红灯 | 1 | 1 | ok | `VERDICT = FAIL (failures=32)` |
| `regression-powsybl-red-2-fixtures-only.txt` | 夹具自检 | 0 | 0 | ok | 66 checks；11 处 `EXPECTED-MISSING`（4.4.4 夹具缺口） |
| `regression-powsybl-red-2-topology.txt` | 拓扑红灯 | 1 | 1 | ok | 21 处 `EXPECTED-MISSING` |
| `regression-sconnect-red-1-fixtures-only.txt` | 已知环境失败 | 1 | 0 | 保留 | 第 1 轮宿主遗漏 ec1 夹具挂载（ec1 manifest missing），red-2 已修正 rc=0（INFO） |
| 其余 red-1 五份日志 | 同 red-2 | 与 red-2 同 | 同 | ok | 三轨 red-1/red-2 拓扑导出 `red-1.json`/`red-2.json` 一致（14 服务，`sconnect/simulation:4.4.4`，无 `gateway`/`sim-redis`） |

EC1 相关：`standalone_smoke_redlight=NOT_EXECUTED`（EC1 独立 `tests/qa-suite/ec1/smoke.sh` 红灯本轮未跑）；`ec1_fixture_present_red2=true`；`ec1_manifest_missing_round1_preserved=true`（round1 rc=1 / round2 rc=0）。

### 4.1.6 宿主边界报警说明（Windows 日志文件名冒号）

- 事件：一次宿主侧回合/日志边界检查曾报警，原因为宿主落盘的日志文件名包含 `:`（Windows 保留字符），并非内容越界或角色写入越界。
- 处置：宿主机已将日志文件改名后重新校验通过。
- 本工作区可复查事实：`reports/sprint4/agent-logs/s4-qa-reg-a-host-log.log` 存在、0 字节（mtime 2026-12-30 14:51），无其他残留文件；宿主侧报警原文不在本角色挂载/可写范围内，**故本报告不将其作为任何门禁证据引用**，仅作过程记录。

## 4.2 客观数据分析

| 维度 | 核对项 | 门槛 | 实算（复核） | 状态 | 证据 |
| --- | --- | --- | --- | --- | --- |
| 流程 | 1:N 静态库纯净度 | 状态命中 0 | 0（12 文件，clean=true） | 达标 | `purity_1N` |
| 流程 | TC ID 唯一 / 7 列格式 | 0 / 0 | 0（992 条）/ 0 | 达标 | `global.dup_count`、`counts.bad_width_rows` |
| 流程 | UC-11..14 路径覆盖 | 20/20，Gap=0，Blocked=0 | 20/20，0，0 | 达标 | `mapping_uc11_14` |
| 流程 | 三轨夹具 rc=0 + 拓扑红灯 rc=1（red-2） | 3/3 轨满足 | 6/6 日志满足 | 达标 | `red_light.logs` |
| 流程 | red-1 已知失败闭环 | 有修正轮次 | red-2 rc=0；原记录保留 | 闭环 | `red_light.ec1` |
| 流程 | 审计结论 | CRITICAL=0 且 MAJOR=0 | CRITICAL 0 / MAJOR 0 / INFO 1，退出码 0 | 达标 | `counts`、`gate` |
| 流程 | EC1 独立 `smoke.sh` 红灯 | 归档证据 | 未执行 | 未执行 | `red_light.ec1` |

关键偏差对比（初审 → 复核）：

| 偏差项 | 初审 | 复核 | 直接原因（证据指向） | 责任角色 |
| --- | --- | --- | --- | --- |
| 静态库瞬时执行状态 2 处 CRITICAL | 命中 | 0 命中 | 两行说明文字改为指向分轮 Test Run 的静态表述 | tester-reg-a（已整改） |
| 断言文本“待执行原因”1 处 MAJOR | 命中 | 0 命中 | 改为“尚未运行的原因”；`agent-logs/s4-clarify-regression-assertion.log` rc=0 | tester-int（已整改） |
| red-1 reg-a 夹具 rc=1 | 1 | 保留 | 宿主第 1 轮遗漏 ec1 夹具挂载，red-2 补齐；不阻断 | 宿主编排器（已闭环） |
| EC1 独立红灯未执行 | 未执行 | 未执行 | 4.4.5 EC1 扩展由 `TC-CLREG-0005` 承担，Stage 4 执行 | tester-reg-a（Stage 4） |

## 4.3 主观质量判定与过程改进

### 4.3.1 门禁判定

- **独立判定行：`gate=GO`**
- 依据：复核命令真实执行，退出码 0；`findings` CRITICAL=0、MAJOR=0、INFO=1；静态库 1:N 纯净度 12/12 文件 0 命中；20 条 UC-11..14 路径 20/20 Covered；三轨红灯与夹具条件（夹具 rc=0、拓扑红灯 rc=1）三轨全部满足；Sprint 4 三条用例库格式/编号/Mapping 全部通过。
- 不变项：`gate=GO` 仅限 Stage 2 测试先行准入条件，不宣称任何 live 用例通过。

### 4.3.2 未实测项（诚实登记，均不得视为通过）

| 未实测项 | 状态 | 原因 / 补测命令 |
| --- | --- | --- |
| 20 条 Sprint 4 live TC | `NOT_EXECUTED=16`、`FAIL=4`（4 条为 4.4.4 基线拓扑断言的**预期红灯** FAIL）、`PASS=0` | 无 4.4.5 运行集群；证据 `reports/sprint4/test-runs/run-4.4.5-redlight.md`（RUN-4.4.5-REDLIGHT）；Stage 4 由 tester-* 用 `bash tests/qa-suite/<track>/run-sprint4.sh --live` 执行 |
| EC1 独立 `smoke.sh` 红灯 | `NOT_EXECUTED` | 见 4.1.5；Stage 4 `tester-reg-a` 执行 |
| EC1 准入 / EC2 准出 | **未执行** | 阶段未到；按 `docs/03-process/流程与配置管理手册.md` 表 2 在 Stage 4/5 执行 |
| 覆盖率、静态扫描、缺陷、P95、Token 费用门禁项 | 未采集 | Stage 2 无实现与 live 运行；`reports/sprint4/metrics.json` 仅回合运行数据，未用于本门禁 |

### 4.3.3 过程改进（≤3 条）

1. 静态用例库新增/修改后应由编写角色自查 1:N 纯净度字样，避免在说明行写入瞬时状态（对应 4.2 偏差 1/2，责任：tester-*）。
2. 宿主日志文件名应避免 `:` 等 Windows 保留字符，落盘前规范化（对应 4.1.6，责任：宿主编排器）。
3. 保持初审/复核双份归档（`-first` 前缀）与同一审计脚本复跑，确保结论可逐项对账（已执行，本报告结构沿用）。

本报告不含人工签表/审批栏位；所有结论附命令、退出码与可复查路径。

# Sprint 1（4.4.2）Stage 2（TDD 测试先行）门禁审核报告

> 报告位置：`reports/sprint1/stage2-tdd-gate.md`
> 审核角色：`scrum-master`（流程与门禁）
> 审核日期：2026-12-23（UTC）｜轨迹：首轮 11:40 UTC（NO-GO）→ 退回修复 11:41 UTC → 复审 11:44 UTC（GO）
> 复审轨迹：首轮结论 **NO-GO**（D-1 轨道 B 2 行 9 列；D-2 轨道 C 优先级自报不符）→ `tester-reg-a`、`tester-reg-b` 修正落盘（相关文件 mtime `11:41:39 UTC`）→ 本轮 `scrum-master` 重跑独立核查脚本并复跑 2 条离线夹具（4.1.3 #5~#8，退出码均为 `0`），两项 100% 闭环 → 最终判定 **GO**。
> 核查输入：`docs/02-requirements/sprint1-backlog.md`（v1.0）；三轨用例集与脚本（`tests/qa-suite/integration/`、`regression-sconnect/`、`regression-powsybl/`、`ec1/`）；`reports/sprint1/red-light/*.log`（6 份）；`reports/sprint1/metrics.json`；`reports/sprint1/agent-logs/*.log`
> 写入边界：本次审核只写本文件；未修改 `tests/`、`deliverable/`、`docs/02-requirements/`；未执行 git 命令。
> 报告结构：按 `templates/交付与度量模板集.md` 第 4 节三级报告体系输出（4.1 客观数据收集 → 4.2 客观数据分析 → 4.3 主观质量判定与过程改进）。

---

## 4.1 客观数据收集（事实与证据，不做评价）

### 4.1.1 报告信息

| 字段 | 内容 |
| --- | --- |
| Sprint / 版本 | Sprint 1 / `4.4.2`（基线 `sconnect-4.4.1-SNAPSHOT`） |
| 阶段 | Stage 2 — TDD 测试先行门禁（用例 + 失败红灯脚本先于 `dev` 实现落盘） |
| 周期 | 2026-12-23（Stage 1 冻结 10:30 UTC；Stage 2 三轨资产 10:51 ~ 11:35 UTC） |
| 负责人 | `scrum-master` |
| 门禁执行事实 | EC1：未执行（EC1 属合入后准入门禁，Stage 2 不执行）；EC2：未执行（Sprint 1 准出门禁）。本次 Stage 2 门禁核查命令：`python3 /opt/data/profiles/scrum-master/cache/scratch/audit_stage2.py`，退出码 `0`，输出归档 `/opt/data/profiles/scrum-master/cache/scratch/audit_stage2.out`；另复跑 2 条离线夹具命令，退出码均为 `0`（见 4.1.7）；**复审命令**：`python3 /opt/data/profiles/scrum-master/cache/scratch/audit_stage2_recheck.py`，退出码 `0`，输出归档 `/opt/data/profiles/scrum-master/cache/scratch/audit_stage2_recheck.out`（`FAILURES=0`、`VERDICT=GO`） |
| 交付清单（Stage 2 落盘） | 需求输入：`docs/02-requirements/sprint1-backlog.md`；轨道 A：`tests/qa-suite/integration/{test-cases-sprint1.md,README.md,run.sh}`；轨道 B：`tests/qa-suite/regression-sconnect/{test-cases-sprint1.md,README.md,run.sh}`、`tests/qa-suite/ec1/{smoke.sh,smoke.ps1}`；轨道 C：`tests/qa-suite/regression-powsybl/{test-cases-sprint1.md,README.md,run.sh,compare_baseline.py}`；归档证据：`reports/sprint1/red-light/`（6 份日志）、`reports/sprint1/metrics.json`、`reports/sprint1/agent-logs/`（5 份运行日志） |
| 本阶段未产生 | `deliverable/` 实现代码与模块顶层 `test/` 单测（按闭环应由 Stage 3 `dev` 交付；当前工作区 `/workspace/deliverable` 不存在，符合“测试先行于实现”） |

### 4.1.2 原始度量采集表

| 维度 | 原始度量项 | 采集命令 / 工具 | 原始值 | 证据路径 | 未执行说明 |
| --- | --- | --- | --- | --- | --- |
| **代码** | 新增/修改业务代码行数、JaCoCo 覆盖率、静态扫描 Blocker/Critical、1:1 单测 | — | 未执行 | — | Stage 2 尚未进入实现，无业务代码与覆盖率数据 |
| **Bug** | 新增/修复/遗留数、Blocker/Critical 数、Detection Stage 分布 | — | 0（尚无缺陷单） | — | 执行阶段尚未开始，未提交 `BUG-*` 单 |
| **性能** | 登录/菜单、AC、N-1、SVG 的 P95；CPU/RAM 峰值 | — | 未执行 | — | 仅用例定义（`TC-SIMINT-125~128`、`TC-REGA-*` 待执行），无实测样本 |
| **流程** | TC 总数与编号唯一性；7 列格式符合率；6N+1/Pairwise/非连续边界核查；UC(MF/AF) 覆盖 Gap/Blocked；红灯日志退出码 | `python3` 统计脚本（见 4.1.3） | 三轨 TC 合计 320（唯一 320）；7 列符合 **320/320（100%，复审后）**；6N+1 37/37；Pairwise 二因子对 37/37；Sprint 1 路径 17/17 Covered，Gap=0，Blocked=0；6 份日志：2 份夹具 exit=0、4 份红灯 exit=1（无 124），复审 SHA-256 6/6 未变 | `reports/sprint1/red-light/*.log`；`/opt/data/profiles/scrum-master/cache/scratch/audit_stage2.out`；`/opt/data/profiles/scrum-master/cache/scratch/audit_stage2_recheck.out` | — |
| **团队** | 回合数、Token/费用、`max_turns` 截断、串行性 | `reports/sprint1/metrics.json` + `agent-logs` 首行 | **最新快照 7 回合**（Stage 1+2 交付 6 回合 + 首轮门禁 1 回合）；api 调用 106 次；input 770,600 / output 309,104 / cache_read 8,547,328 / reasoning 108,423 tokens；估算费用 USD 0.326694384；3 个 part1 回合 `EXIT=2`（api 调用 16 次，等于 `max_turns:16`），其后 part2 回合 `EXIT=0`；相邻回合间隔 105.9~782.7 s（无重叠，串行）；**修复轮（11:41 文件写入）与本轮复审尚未出现在 `metrics.json` 回合列表** | `reports/sprint1/metrics.json`；`reports/sprint1/agent-logs/*.log` | `metrics.json` 无截断标志字段，“截断次数”以 `agent-logs` 首行 `EXIT=2` 记 3 次（推断与 `max_turns=16` 上限一致，见 4.1.8） |

### 4.1.3 Stage 2 核查命令（真实执行）

| # | 命令 | 退出码 | 关键输出 / 证据 |
| --- | --- | --- | --- |
| 1 | `python3 /opt/data/profiles/scrum-master/cache/scratch/audit_stage2.py` | `0` | 三轨 TC 统计、编号唯一性、7 列格式、6N+1/Pairwise/非连续边界、UC×TC 矩阵合并、6 份日志解析、`metrics.json` 汇总；完整输出见 `/opt/data/profiles/scrum-master/cache/scratch/audit_stage2.out` |
| 2 | `bash tests/qa-suite/ec1/smoke.sh --fixtures-only` | `0` | `ec1-smoke: fixtures ok (10/10)`；输出归档 `/opt/data/profiles/scrum-master/cache/scratch/ec1-fixtures-recheck.log` |
| 3 | `REGB_LOG_DIR=/opt/data/profiles/scrum-master/cache/scratch/regb-logs bash tests/qa-suite/regression-powsybl/run.sh --group fixtures` | `0` | `VERIFY_MANIFEST PASS ... files=10 checks=65 failures=0`；`=== regb result=PASS exit=0`；输出归档 `/opt/data/profiles/scrum-master/cache/scratch/powsybl-fixtures-recheck.log` |
| 4 | `find /workspace -type d -path '*/src/test' \| wc -l` | `0` | 输出 `0`（当前工作区不存在 `src/test/`；`/workspace/deliverable` 当前不存在） |
| 5 | `python3 /opt/data/profiles/scrum-master/cache/scratch/audit_stage2_recheck.py`（**复审**） | `0` | `TOTAL TC=320 全局唯一=320 全局重复={}`；`7列合规合计 = 320/320`；三轨 `rows_not_7_cols=[]`；`FAILURES=0`；`VERDICT=GO`；输出归档 `/opt/data/profiles/scrum-master/cache/scratch/audit_stage2_recheck.out` |
| 6 | `bash tests/qa-suite/ec1/smoke.sh --fixtures-only`（**复审复跑**） | `0` | `ec1-smoke: fixtures ok (10/10)`；输出归档 `/opt/data/profiles/scrum-master/cache/scratch/ec1-fixtures-recheck-r2.log` |
| 7 | `REGB_LOG_DIR=/opt/data/profiles/scrum-master/cache/scratch/regb-logs-r2 bash tests/qa-suite/regression-powsybl/run.sh --group fixtures`（**复审复跑**） | `0` | `manifest: 10 files SHA-256 + topology counts verified`；`=== regb result=PASS exit=0`；输出归档 `/opt/data/profiles/scrum-master/cache/scratch/powsybl-fixtures-recheck-r2.log` |
| 8 | `find /workspace -newermt '-2 minutes' -type f`（复审复跑后仓库写入检查） | `0` | 无输出（复跑未在仓库内写入新文件） |

### 4.1.4 三轨用例集统计（7 列与编号唯一性）

| 轨道 | 用例文件 | TC 行数 | 编号范围 | 轨道内唯一 | 7 列格式合规 | 类型分布（测试类型首段） | 优先级实际分布 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| A `tester-int` | `tests/qa-suite/integration/test-cases-sprint1.md` | **227** | `TC-SIMINT-001` ~ `TC-SIMINT-227`（连续） | 227 | 227/227 | 功能 66 / 异常 49 / 边界 66 / 安全 41 / 性能 4 / 回归 1 | P0 154 / P1 73 |
| B `tester-reg-a` | `tests/qa-suite/regression-sconnect/test-cases-sprint1.md` | **48** | `TC-REGA-001`~`031`（31）+ `TC-EC1-001`~`017`（17） | 48 | **48/48（复审后；首轮 46/48，见 4.1.9 D-1）** | 回归 30 / 异常 1 / 冒烟 17 | P0 32 / P1 15 / P2 1 |
| C `tester-reg-b` | `tests/qa-suite/regression-powsybl/test-cases-sprint1.md` | **45** | `TC-REGB-001` ~ `TC-REGB-045`（连续） | 45 | 45/45 | 功能 17 / 边界 9 / 回归 16 / 异常 2 / 安全 1 | P0 34 / P1 11（与用例表/README 自报一致，复审确认） |
| **合计** | 三轨合并 | **320** | 四种前缀全局唯一（`TC-SIMINT` 227 / `TC-REGA` 31 / `TC-EC1` 17 / `TC-REGB` 45） | **320**（全局重复 = 0） | **320/320（100%，复审后）** | — | — |

补充核查事实：

- 全部 320 行 TC 的第 2 列均含 `UC-xx` 与 `PBI-0x` 回链（无未回链用例；无 `PBI-07+` 越界引用）。
- 全部 320 个 TC ID 符合 `TC-<模块>-<三位序号>` 正则；优先级列仅出现 `P0/P1/P2`（复审后无需还原错位行，320/320 行严格 7 列且有 0 个空单元格）。
- 三轨矩阵中引用的 TC ID 全部存在于用例表（悬空引用 = 0）。
- Track A 报 227 条与文件内分布表一致（A-1~A-14 共 128 + 6N+1 37 + 非连续/耦合 36 + 生命周期 6 + Pairwise 9 + PBI-01/门户 11 = 227）。

### 4.1.5 轨道 A 边界与组合核查（backlog §4.5）

| 核查项 | 要求 | 实测 | 结论依据 |
| --- | --- | --- | --- |
| `6N+1`（N=6） | 37 条 = 1 nominal + 6 变量 × 6 边界 | **37 条**（`TC-SIMINT-129` ~ `TC-SIMINT-165`）；6 个变量各命中 6/6 个边界值，无缺失（36/36） | 变量与取值：`tolerance`（5e-10/1e-9/1e-8/5e-3/1e-2/1.1e-2）、`maxIterations`（0/1/2/999/1000/1001）、`loadScale`（0.0/0.1/0.2/4.9/5.0/5.1）、`branchLoadingLimitPercent`（49.9/50.0/50.1/199.9/200.0/200.1）、`voltageLimits.minPu`（-0.1/0.001/0.01/0.94/1.04/2.0）、`voltageLimits.maxPu`（0.0/0.96/1.0/1.99/1.999/2.0）；`TC-SIMINT-129` 含全 nominal 基线与 `totalLossMw=13.393272` 断言；`maxIterations=1` 断言 `FAILED` + `SIM-422-001` |
| Pairwise 组合 | `mode × builtInCase × loadScale × generateDiagram` = `2×3×3×2` 覆盖全部二因子对 | **9 条**（`TC-SIMINT-208` ~ `TC-SIMINT-216`），解析出 9 组有效组合，覆盖全部 **37/37** 个二因子取值对 | 组合明细：AC/14/0.8/false、AC/30/1.0/true、AC/118/1.5/false、DC/14/1.0/false、DC/30/1.5/true、DC/118/0.8/true、AC/14/1.5/true、DC/30/0.8/false、AC/118/1.0/true |
| 非连续域与耦合隐藏边界 | `name / taskType / mode / slackBusId / modelId / caseCode / page·size / generateDiagram / adjustments / 耦合` | **36 条**（`TC-SIMINT-166` ~ `TC-SIMINT-201`），逐项命中：`name`（空串、纯空白、1/128/129 字符、中文 nominal）、`taskType`（`N1`→501、缺失→400、`OPF`→400）、`mode`（`DC`、缺失→400、`ACX`→400）、`slackBusId`（null、存在 ID、`NO_SUCH_BUS`→400、空串→400）、`modelId`（随机 UUID→404、软删除→404、非 UUID→400、跨租户 403）、`caseCode`（`IEEE_30`/`IEEE_118`→201、`IEEE_9`→404）、`page/size`（-1、0、0、1、100、101）、`generateDiagram=true` 忽略、`adjustments=[]`、耦合（`minPu==maxPu`、`minPu>maxPu`、`LOAD_FLOW+contingencies`、跨租户 `N1` 优先 `403`）全部命中 | 命中均 ≥1；`TC-SIMINT-196/197/198/199` 覆盖 4 类耦合边界 |

### 4.1.6 三轨合并后的 PBI-01~06 与 Sprint 1 UC(MF/AF) 覆盖

- Sprint 1 门禁路径集合（backlog §2.3 判定为“是/部分”的路径，共 **17 条**）：UC-01 MF/AF1/AF2/AF3；UC-02 MF/AF1/AF3；UC-03 MF/AF3；UC-04 MF/AF1/AF2/AF3；UC-07 MF/AF2；UC-08 MF/AF2。
- 合并三轨追溯矩阵（去重按“任一轮 Covered 即 Covered”）：**17/17 条路径 Covered，Gap = 0，Blocked = 0**。
- 矩阵状态统计（按三轨矩阵行合计）：`Covered` 24 行（A 17 + B 3 补强 UC-01 MF/UC-02 MF/UC-08 MF + C 4 补强 UC-02 MF/UC-03 MF/UC-04 MF/UC-04 AF2）；`N/A（非 Sprint 1 门禁）` 20 行（全部位于轨道 A，对应 Sprint 2/3 归属路径，均注明 Sprint 1 契约表现由 501/忽略行为 TC 覆盖）。
- 每路径覆盖来源（轨道路由）：
  - UC-01 MF：A + B；AF1/AF2/AF3：A
  - UC-02 MF：A + B + C；AF1/AF3：A
  - UC-03 MF：A + C；AF3：A
  - UC-04 MF：A + C；AF1/AF3：A；AF2：A + C
  - UC-07 MF/AF2：A
  - UC-08 MF：A + B；AF2：A
- PBI-01~06 覆盖（按用例第 2 列统计的不同 TC 引用数）：PBI-01 = 5、PBI-02 = 43、PBI-03 = 58、PBI-04 = 34、PBI-05 = 136、PBI-06 = 49（PBI-06 另由轨道 C 1 条 + 轨道 B 48 条构成），PBI-01~06 均有 TC 回链。

### 4.1.7 6 份归档日志核查（命令 / 退出码 / 耗时）

| 日志文件（`reports/sprint1/red-light/`） | 日志记录命令 | 退出码 | 耗时（s） | 类型与准出判据 | 事实摘录 |
| --- | --- | --- | --- | --- | --- |
| `ec1-fixtures.log` | `bash tests/qa-suite/ec1/smoke.sh --fixtures-only` | **0** | 5.83 | 夹具校验，必须 `exit=0` → 满足 | `ec1-smoke: fixtures ok (10/10)` |
| `powsybl-fixtures.log` | `bash tests/qa-suite/regression-powsybl/run.sh --group fixtures` | **0** | 4.97 | 夹具校验，必须 `exit=0` → 满足 | `files=10 checks=65 failures=0`；`=== regb result=PASS exit=0` |
| `tester-int-red.log` | `SIM_LOG_DIR=/tmp/simint-stage2-red SIM_REPO_ROOT=/workspace bash tests/qa-suite/integration/run.sh` | **1** | 24.61 | 红灯脚本，必须 `exit!=0` 且非 124 → 满足 | `通过: 7 失败: 102`；`RESULT: FAIL (exit 1)`；失败主因 `PRE core /actuator/health != 200 (got 000)` 及端点/服务未交付 |
| `tester-reg-a-red.log` | `bash tests/qa-suite/regression-sconnect/run.sh` | **1** | 69.06 | 红灯脚本 → 满足 | `rega-regression: 24 check(s) failed (group=all)`；B-1/B-2/B-5/B-6/B-8 服务不可达 `http=000`，B-7 缺 `psql`，B-3 `TC-REGA-013` 基线记录 `[ok]`，B-8 `TC-REGA-031` `[ok]` |
| `tester-reg-b-red.log` | `bash tests/qa-suite/regression-powsybl/run.sh` | **1** | 13.04 | 红灯脚本 → 满足 | `PASS=2 FAIL=8 SKIP=0`；`=== regb result=FAIL exit=1`；C-1/C-5 login `HTTP 000`，C-2 无内部 token，C-3/C-4 `pom.xml` 未挂载，C-6 离线自检通过 |
| `ec1-smoke-red.log` | `bash tests/qa-suite/ec1/smoke.sh` | **1** | 28.57 | 红灯脚本 → 满足 | `ec1-smoke: 13 check(s) failed:`；`ec1-smoke: wall-clock 24s, exit 1 (pipeline blocked)` |

补充事实：

- 6 份日志均含 `COMMAND` / `EXIT_CODE` / `ELAPSED_SEC` 三段；4 份红灯脚本 `EXIT_CODE` 均为 `1`，无 `124` 超时，耗时均 ≤ 180 s 上限（最大 69.06 s）。
- 本次审核复跑 2 条离线夹具命令（见 4.1.3 #2/#3）：退出码均为 `0`，耗时 0.05 s / 0.47 s；复跑后 `find /workspace -newermt '-3 minutes' -type f` 无输出，未在仓库内产生新文件。
- 说明：`reports/sprint1/agent-logs/stage2-tester-int.log` 第 116 行存在一条编写期的工具超时记录 `exit_code: 124`（`[Command timed out after 180s]`），但归档的 `tester-int-red.log` 是另一次完整红灯执行（`EXIT_CODE: 1`，`ELAPSED_SEC: 24.61`，含完整汇总）；归档红灯日志本身非 124。
- 说明：`tester-int-red.log` 记录 `A-13 仓库不存在 src/test/ 目录 :: hits=6`；当前 `/workspace` 实测 `find /workspace -type d -path '*/src/test'` 命中 `0`，该 `hits=6` 源于测试容器内 `$SIM_REPO_ROOT/deliverable` 挂载环境（当前工作区无 `deliverable`），列为 Stage 3 复跑观察项（D-4）。

### 4.1.8 运行度量（`reports/sprint1/metrics.json` 累计统计）

| 指标 | Stage 1（`ba`，1 回合） | Stage 2（`tester-*`，5 回合） | Stage 1+2 累计 |
| --- | --- | --- | --- |
| 回合数 | 1 | 5（`tester-int` 2 + `tester-reg-a` 2 + `tester-reg-b` 1） | **6** |
| `api_call_count` | 16 | 74 | **90** |
| `input_tokens` | 145,959 | 467,352 | **613,311** |
| `output_tokens` | 71,747 | 207,737 | **279,484** |
| `cache_read_tokens` | 1,411,712 | 5,307,136 | **6,718,848** |
| `reasoning_tokens` | 22,739 | 74,462 | **97,201** |
| `estimated_cost_usd` | 0.069177186 | 0.210666408 | **0.279843594**（约 USD 0.2798） |

- 分回合 `api_call_count`：`ba` 16；`tester-int-part1` 16；`tester-int-part2` 11；`tester-reg-a` 16；`tester-reg-a-part2` 15；`tester-reg-b` 16。
- `max_turns` 配置为 `16`（AGENTS.md §3）；`metrics.json` 未记录截断字段。`agent-logs` 首行记录：`stage2-tester-int.log` `EXIT=2`、`stage2-tester-reg-a.log` `EXIT=2`、`stage2-tester-reg-b.log` `EXIT=2`，对应 part1 回合 `api_call_count=16`（与上限一致）；随后 `stage2-tester-int-part2.log`、`stage2-tester-reg-a-part2.log` 均 `EXIT=0` 补齐交付。按日志事实计：`EXIT=2` 回合 3 次；是否由 `max_turns` 截断触发，`metrics.json` 无字段可证，标注为“推断”，不补造。
- 串行性：6 回合 `first_seen/last_seen` 区间依次为 `ba`(1798021486.95~1798021784.03) → `tester-int-part1`(1798022566.75~1798023027.58) → `tester-int-part2`(1798023133.44~1798023217.99) → `tester-reg-a`(1798023350.45~1798023526.78) → `tester-reg-a-part2`(1798023636.43~1798023796.09) → `tester-reg-b`(1798023944.82~1798024214.45)，相邻间隔 105.9~782.7 s，均 > 0，无重叠（单机串行，符合 AGENTS.md §3）。
- 边界记录：`metrics.json` 中 `tester-int-part2`、`tester-reg-a-part2` 的 `changed_files` 含 `reports/sprint1/metrics.json`，且两条记录 `boundary_ok=true`、`ci_ok=true`；按 AGENTS.md §3 由宿主机 `xcheck-turn` 采集度量，本报告仅记录 `metrics.json` 原始字段，不推断写入主体。

### 4.1.9 客观发现的偏差与缺漏（事实登记）

| 编号 | 偏差/缺漏事实 | 证据（路径:行 / 命令输出） | 违反条款 |
| --- | --- | --- | --- |
| **D-1** | 轨道 B 有 **2 行用例表不符合 7 列格式**：`TC-REGA-009`（文件第 23 行）预期结果含 `\|actual-42\|`，`TC-EC1-013`（文件第 63 行）预期结果含 `\|totalLossMw - 13.393272\|`，未转义的 `\|` 被解析为列分隔符，两行各被拆成 **9 列**，第 7 列错位为 `actual-42` / `totalLossMw - 13.393272`（真实优先级 `P0` 落到第 9 列） | `tests/qa-suite/regression-sconnect/test-cases-sprint1.md:23,63`；统计脚本输出 `rows_not_7_cols: [(23, 9), (63, 9)]` | backlog §4.1 #4 与模板第 1 节“7 列用例表”｜**复审闭环**：第 23/63 行改为 `abs(actual - 42)` / `abs(totalLossMw - 13.393272)`，复审脚本 `rows_not_7_cols=[]`、B 轨 48/48 行严格 7 列 |
| **D-2** | 轨道 C 自报优先级统计与表格实际不符：用例表第 60 行与 README 第 17 行写 `P0 = 26，P1 = 19，P2 = 0`，逐行统计实际为 `P0 = 34，P1 = 11，P2 = 0` | `tests/qa-suite/regression-powsybl/test-cases-sprint1.md:60`；`tests/qa-suite/regression-powsybl/README.md:17`；统计输出 `Counter({'P0': 34, 'P1': 11})` | 诚实红线（报告数字须与实测一致）/ 用例表统计一致性｜**复审闭环**：用例表第 60 行与 README 第 17 行均为 `P0 = 34，P1 = 11，P2 = 0`，与表内实测 `Counter({'P0': 34, 'P1': 11})` 一致，全文无 `P0 = 26` / `P1 = 19` 残留 |
| D-3 | 轨道 A `run.sh` 的 A-13 资源上限断言仅做 `mem_limit\|memory:` 关键字存在性检查（日志文本标注“需人工核对 ≤1.5GB”），未做数值化断言 `≤2 vCPU / ≤1.5GB`；`TC-SIMINT-122` 预期为数值判定 | `tests/qa-suite/integration/run.sh:1056`；`reports/sprint1/red-light/tester-int-red.log:122` | `TC-SIMINT-122` / NFR-02 断言可执行性（非本次门禁阻塞项，列为改进项） |
| D-4 | `tester-int-red.log` 的 A-13 `src/test` 命中 `hits=6` 与语义“仓库不存在 src/test/”相反；当前工作区实测命中 0，疑为沙箱 `deliverable` 挂载造成的误判/环境差异 | `reports/sprint1/red-light/tester-int-red.log:118`；`find /workspace -type d -path '*/src/test' \| wc -l` = 0 | 断言日志可读性（非本次门禁阻塞项，Stage 3 复跑需确认） |
| D-5 | 轨道 B README 第 107 行记录 `smoke.sh` 完整模式“wall-clock 0s”、第 108 行记录 `--fixtures-only` 在沙箱 `exit 1`；归档的 `ec1-fixtures.log` 为 `exit 0`、`ELAPSED_SEC 5.83`，`ec1-smoke-red.log` wall-clock 24s。差异可由执行环境不同（夹具未挂载 vs 挂载完整仓库）解释，但 README 未同时列出归档日志口径 | `tests/qa-suite/regression-sconnect/README.md:107-109`；`reports/sprint1/red-light/ec1-fixtures.log:2-3`；`reports/sprint1/red-light/ec1-smoke-red.log:64` | 证据口径一致性（非阻塞项） |

**复审闭环登记（2026-12-23 11:44 UTC）**：D-1、D-2 均由复审脚本 `audit_stage2_recheck.py`（exit `0`）逐项验证闭环——三轨 `rows_not_7_cols=[]`、`7列合规合计 = 320/320`、`FAILURES=0`、`VERDICT=GO`；轨道 C 两处自报（`test-cases-sprint1.md:60`、`README.md:17`）与实测 `P0=34 / P1=11 / P2=0` 完全一致。6 份归档日志 SHA-256 与首轮基线逐一比对 6/6 `SAME`，退出码分布 `exit0=2`（`ec1-fixtures.log`、`powsybl-fixtures.log`）+ `exit1=4`（`tester-int-red.log`、`tester-reg-a-red.log`、`tester-reg-b-red.log`、`ec1-smoke-red.log`），无 `124`。D-3/D-4/D-5 未在本轮处理，仍为非阻塞改进项。

---

## 4.2 客观数据分析（基线 / 阈值对比，定位偏差）

### 4.2.1 五维度量对比分析表

| 维度 | 关键度量 | 目标 / 基线 | 本 Sprint 实际（Stage 2） | 偏差 / 趋势（数据事实） | 状态（达标/风险/未执行） | 证据路径 |
| --- | --- | --- | --- | --- | --- | --- |
| **代码** | 覆盖率、静态扫描 Blocker/Critical、1:1 单测完成率 | 覆盖率 ≥75%；零 Blocker/Critical；1:1 = 100% | 未执行（无实现代码） | 不适用（Stage 2 仅测试先行资产） | 未执行 | — |
| **Bug** | 遗留缺陷、Blocker/Critical 数 | 遗留 Blocker/Critical = 0 | 0（尚无缺陷单） | 无偏差（执行尚未开始） | 达标（空基线） | — |
| **性能** | 登录/菜单、AC 潮流 P95；并发/429；资源峰值 | 手册表 5 阈值（500 ms / 2 s / 180 s 等） | 未执行（仅用例定义 `TC-SIMINT-125~128`、`TC-EC1-017`） | 无实测样本，不可判定 | 未执行 | `tests/qa-suite/integration/test-cases-sprint1.md` |
| **流程** | 三轨 TC 数与格式；6N+1 / Pairwise / 非连续边界；Sprint 1 UC(MF/AF) 覆盖；红灯脚本退出码 | TC 7 列 100%；6N+1 = 37；Pairwise 二因子全覆盖；Gap = 0、Blocked = 0；2 份夹具 exit=0、4 份红灯 exit!=0 非 124 | TC 320 条、全局唯一 320；7 列合规 **320/320 = 100%**（复审后）；6N+1 37/37 = 100%；Pairwise 37/37 = 100%；非连续/耦合 36 条全项命中；17/17 路径 Covered、Gap=0、Blocked=0；6/6 日志退出码符合判据（2×0，4×1，0×124）且 SHA-256 6/6 未变 | 首轮偏差 D-1（2 行 9 列）与 D-2（优先级自报 26/19 vs 34/11）均已在复审闭环；其余全部达标 | **达标（复审后）** | `audit_stage2.out`；`reports/sprint1/red-light/*.log` |
| **团队** | 回合数、Token/费用、截断、串行性 | 单机串行；`max_turns=16`；费用可追溯 | 6 回合（Stage1 1 + Stage2 5）；api 90 次；input 613,311 / output 279,484 tokens；cache_read 6,718,848；reasoning 97,201；费用 USD 0.279843594；相邻回合间隔 > 0 无重叠；`agent-logs` 3 个 part1 回合 `EXIT=2`（api 调用 16 = 上限），2 个 part2 回合 `EXIT=0` | 截断事实可追溯（3 次 `EXIT=2` 推断触达 `max_turns`，无字段直接证明）；串行执行达标 | 达标（附截断推断说明） | `reports/sprint1/metrics.json`；`reports/sprint1/agent-logs/*.log` |

### 4.2.2 关键偏差因果分析

| 偏差项 | 客观影响（度量/用例/缺陷） | 直接原因（证据指向） | 影响范围 | 关联 BUG / TC |
| --- | --- | --- | --- | --- |
| **D-1 轨道 B 两行 7 列格式破坏** | 7 列合规率 318/320（99.38%）；按 Markdown 表格解析，2 行各产生 9 列，优先级列错位；可能影响自动化解析/统计（如本次脚本最初将优先级识别为 `actual-42`、`totalLossMw - 13.393272`） | `TC-REGA-009` 第 23 行、`TC-EC1-013` 第 63 行预期结果列中的数学绝对值竖线未转义（`\|actual-42\|`、`\|totalLossMw - 13.393272\|`） | 轨道 B 2/48 行；不影响 TC 编号唯一性与覆盖链（仍可按编号回链） | `TC-REGA-009`、`TC-EC1-013`；无 `BUG-*` 单（属 Stage 2 文档缺陷，退回 `tester-reg-a` 修正） |
| **D-2 轨道 C 优先级统计自报不符** | 文件自报 P0=26/P1=19 与逐行实测 P0=34/P1=11 不一致（差 8 条）；影响度量取信与人工复核成本 | `test-cases-sprint1.md:60` 与 `README.md:17` 的统计行未随表格最终优先级同步 | 轨道 C 文档 2 处（表格内容本身 45 条格式正确） | 无 `BUG-*` 单（退回 `tester-reg-b` 修正统计或表格） |
| **D-3 A-13 资源上限断言未数值化** | `TC-SIMINT-122` 当前仅验证关键字存在，无法自动判定 `≤2 vCPU/≤1.5GB`；Stage 4 门禁可能漏检 | `run.sh:1056` `grep -Rqs "mem_limit\|memory:"` | 轨道 A A-13 1 项断言 | `TC-SIMINT-122`（改进项，非本次阻塞） |
| **D-4 A-13 src/test 日志语义矛盾** | 红灯日志记录 `hits=6` 而非 0，可能误导 Stage 3 复跑判读 | 沙箱 `$SIM_REPO_ROOT/deliverable` 挂载/目录差异；当前工作区实际 0 | 1 条日志输出 | 无 BUG（环境差异，Stage 3 需复跑确认） |
| **D-5 轨道 B README 实测记录与归档日志口径不一致** | README 的沙箱实测值（0s、fixtures exit 1）与归档日志（24s、5.83s、exit 0）并列时易混淆 | README 记录的是沙箱（夹具未挂载）执行；归档日志来自完整仓库宿主机执行 | 轨道 B 文档 3 行 | 无 BUG（补注环境口径即可，非阻塞） |

---

## 4.3 主观质量判定与过程改进

### 4.3.1 McCall 11 因子打分表（1–5 分，评分对象：Stage 2 测试资产质量，非实现代码）

| # | 因子 | 观察点 / 度量依据 | 权重 | 评分（1–5） | 证据与改进项 |
| --- | --- | --- | --- | --- | --- |
| 1 | 正确性 Correctness | 三轨契约断言与 backlog §3/§4 一致度；Gap/Blocked = 0 | 0.15 | 5 | 断言口径/错误码/容差与契约一致；D-2 优先级自报已在复审闭环（34/11/0 与实测一致） |
| 2 | 可靠性 Reliability | 红灯脚本退出码与阻断性；未测项如实标“待执行” | 0.12 | 4 | 4 份红灯均 exit=1 阻断；缺环境项记 `[FAIL]` 不造假 |
| 3 | 效率 Efficiency | 红灯耗时；执行环境依赖（psql/ss/mvn） | 0.12 | 4 | 红灯 13~69 s 快速失败；B-7 缺 `psql`、A-13 缺 `mvn` 记阻塞 |
| 4 | 完整性 Integrity | 6N+1 37 条、Pairwise 37 对、非连续/耦合 36 条、501/开关/判优覆盖 | 0.10 | 5 | 边界与优先级 P1~P6 全覆盖；D-1 格式破坏已在复审闭环（320/320 严格 7 列） |
| 5 | 可用性 Usability | 用例可读性、README 运行说明、环境变量表 | 0.06 | 4 | README 详尽；D-1/D-2 已闭环，D-5 环境口径仍待补注 |
| 6 | 可维护性 Maintainability | 编号连续、追溯矩阵齐全、脚本按组分批 | 0.10 | 4 | TC 编号连续、矩阵可回链；无悬空引用 |
| 7 | 灵活性 Flexibility | `--group` 分批、环境变量可覆盖、夹具隔离 | 0.05 | 4 | A/B/C 三轨脚本均支持分组与 `--list` |
| 8 | 可测试性 Testability | 用例可复现、红灯可重跑、离线夹具自检 | 0.10 | 5 | 2 条夹具命令本次复跑 exit 0；6 份日志可复查 |
| 9 | 可移植性 Portability | 端口/环境变量覆盖、LF 换行、跨平台入口（`smoke.ps1`） | 0.05 | 4 | 端口与镜像 Tag 可配置；`ec1` 提供 sh/ps1 |
| 10 | 复用性 Reusability | 三轨共享契约夹具、比较器复用 | 0.08 | 4 | `compare_baseline.py` 可复用；三轨 README/统计口径已同步（D-2 闭环） |
| 11 | 互操作性 Interoperability | OpenAPI/AsyncAPI 契约锚点、Kafka/WS 字段、XIIDM 基准 | 0.07 | 4 | A-3/A-10/A-11/A-12 与 C 轨数值基线锚点明确 |

- 加权平均：`Σ(权重×评分) = 4.35`（权重合计 = 1.00）；首轮同口径为 `3.96`，复审后因 D-1/D-2 闭环提升正确性/完整性/可用性/复用性各 1 分。

### 4.3.2 门禁、缺陷与下阶段行动

| 项 | 内容 |
| --- | --- |
| **门禁判定（最终）** | **GO（复审通过，放行进入 Stage 3：Slice 1 → Slice 2 → Slice 3 → Slice 4）**。复审依据：`python3 /opt/data/profiles/scrum-master/cache/scratch/audit_stage2_recheck.py`（exit `0`，输出 `FAILURES=0`、`VERDICT=GO`）实测——三轨 320 条 TC 全局唯一（`TC-SIMINT` 227 / `TC-REGA` 31 / `TC-EC1` 17 / `TC-REGB` 45）、**7 列严格合规 320/320（100%）**、三轨 `rows_not_7_cols=[]`、0 空单元格、0 CRLF；轨道 C 表内优先级 `P0=34 / P1=11 / P2=0` 与用例表第 60 行、README 第 17 行自报完全一致且无旧值残留；6 份归档日志 SHA-256 6/6 未变、退出码 2×0 + 4×1、无 124；两条离线夹具复跑 exit `0`，复跑未向仓库写入新文件。Sprint 1 17/17 路径 Covered（Gap=0、Blocked=0）、6N+1 37/37、Pairwise 37/37 与首轮核查一致 |
| **首轮判定（审计轨迹）** | **NO-GO（2026-12-23 11:40 UTC，已撤销）**。依据：`python3 .../audit_stage2.py`（exit `0`）首轮核查 7 列符合率 318/320（99.38%），轨道 B `TC-REGA-009`（第 23 行）与 `TC-EC1-013`（第 63 行）因未转义 `\|` 被解析为 9 列；轨道 C 自报优先级（P0=26/P1=19）与实测（P0=34/P1=11）不一致。两项均按退回清单由 `tester-reg-a`、`tester-reg-b` 修复并经本轮复审验证闭环，故首轮 NO-GO 撤销、改判 GO |
| **退回清单闭环情况** | 1) **`tester-reg-a`（已闭环）**：`tests/qa-suite/regression-sconnect/test-cases-sprint1.md` 第 23 行（`TC-REGA-009`）改为 `abs(actual - 42) ≤ 1e-4`、第 63 行（`TC-EC1-013`）改为 `abs(totalLossMw - 13.393272) ≤ 1e-4`，断言语义不变；复审实测 B 轨 48/48 行严格 7 列、`rows_not_7_cols=[]`（文件 mtime 11:41:39 UTC）。<br>2) **`tester-reg-b`（已闭环）**：`test-cases-sprint1.md:60` 与 `README.md:17` 优先级统计已同步为 `P0 = 34，P1 = 11，P2 = 0`，与表内实测一致，无 `P0 = 26` / `P1 = 19` 残留（文件 mtime 11:41:39 UTC）。<br>3) **复审（已完成）**：`audit_stage2_recheck.py` exit `0`、`FAILURES=0`、`VERDICT=GO`；归档日志未变且退出码达标，故改判 GO |
| **非阻塞改进项（建议随 Stage 3 处理）** | D-3：`integration/run.sh:1056` 将资源上限断言升级为数值解析（Compose `cpus/mem_limit` 解析后比较 `≤2 vCPU / ≤1.5GB`）；D-4：在挂载 `deliverable/` 的环境复跑确认 A-13 `src/test` 命中 0 且日志语义正确；D-5：在轨道 B README 中补注“沙箱无夹具 vs 完整仓库有夹具”的环境口径，避免与归档日志数字混淆 |
| **Stage 3 四个切片串行执行顺序（已解禁，自本 GO 生效）** | 按 `docs/02-requirements/sprint1-backlog.md` §1.2/§1.3，由 `dev` 单机串行执行：**Slice 1 角色与迁移**（PBI-01：幂等迁移 + `Authority.SIMULATION_ENGINEER` + 顶层 `test/` 单测；放行条件：迁移连续两次 exit 0）→ **Slice 2 仿真服务引擎与 Kafka**（PBI-03/04/05 服务端：`deliverable/productservices/src/pom.xml` `artifactId=simulation`、内置 IEEE 资源、`/internal/simulation/v1/**`、Kafka 闭环、共享存储；放行条件：独立 `mvn -B package` exit 0、`core` 依赖树无 `powsybl`、`/actuator/health=UP` 含 KLU 自检）→ **Slice 3 core 编排与鉴权代理**（PBI-02/03/04/05：12 路径、WS、状态机、本地消息表、501 Stub、RBAC/租户隔离；放行条件：12 路径返回码与错误码符合 OpenAPI）→ **Slice 4 webconsole 门户与单机部署接入**（PBI-02/06：`VITE_PORT=28100`、角色显隐、Compose 单副本 `sconnect/simulation:4.4.2`、EC1 冒烟无 `[skip]`；放行条件：EC1 冒烟全通）。每个切片完成后由 `scrum-master` 核对契约 Mapping，并保持 `dev` 不挂载 `tests/qa-suite/` 的公平性边界 |
| **风险与行动** | 风险 1（D-1 修复遗漏导致 7 列仍不达标）→ **已关闭**（复审 `rows_not_7_cols=[]`、320/320）→ 责任人 `tester-reg-a`；风险 2（D-2 统计再次不同步）→ **已关闭**（复审实测 34/11/0 与两处自报一致）→ 责任人 `tester-reg-b`；风险 3（Stage 3 环境依赖 `psql/ss/mvn` 与 `deliverable/` 挂载）→ 责任人 `scrum-master`/`tester-*` → 截止 Stage 3 首次执行 → 验证方式：真实环境变量清单与红灯复跑日志归档；风险 4（`max_turns=16` 导致 part1 回合 `EXIT=2`）→ 责任人 `scrum-master` → 截止 Stage 3 → 验证方式：`agent-logs` 首行与 `metrics.json` 对照记录，必要时按任务拆分回合 |

### 4.3.3 本次核查证据索引

- 首轮核查统计脚本：`/opt/data/profiles/scrum-master/cache/scratch/audit_stage2.py`（命令 `python3 ...`，退出码 `0`）
- 首轮统计输出：`/opt/data/profiles/scrum-master/cache/scratch/audit_stage2.out`
- **复审核查脚本**：`/opt/data/profiles/scrum-master/cache/scratch/audit_stage2_recheck.py`（命令 `python3 ...`，退出码 `0`，`FAILURES=0`、`VERDICT=GO`）
- **复审统计输出**：`/opt/data/profiles/scrum-master/cache/scratch/audit_stage2_recheck.out`
- **复审夹具复跑输出**：`/opt/data/profiles/scrum-master/cache/scratch/ec1-fixtures-recheck-r2.log`（exit `0`）、`/opt/data/profiles/scrum-master/cache/scratch/powsybl-fixtures-recheck-r2.log`（exit `0`）
- 夹具复跑输出：`/opt/data/profiles/scrum-master/cache/scratch/ec1-fixtures-recheck.log`（exit `0`）、`/opt/data/profiles/scrum-master/cache/scratch/powsybl-fixtures-recheck.log`（exit `0`）
- 归档日志：`reports/sprint1/red-light/{ec1-fixtures.log,powsybl-fixtures.log,tester-int-red.log,tester-reg-a-red.log,tester-reg-b-red.log,ec1-smoke-red.log}`
- 运行度量：`reports/sprint1/metrics.json`；运行日志：`reports/sprint1/agent-logs/*.log`
- 三轨用例与追溯矩阵：`tests/qa-suite/integration/test-cases-sprint1.md`、`tests/qa-suite/regression-sconnect/test-cases-sprint1.md`、`tests/qa-suite/regression-powsybl/test-cases-sprint1.md`
- 需求冻结输入：`docs/02-requirements/sprint1-backlog.md`（§4.1、§4.2~§4.6、§3.3）

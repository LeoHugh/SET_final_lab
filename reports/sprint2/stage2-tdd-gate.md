# SConnect 4.4.3（Sprint 2）Stage 2 TDD 测试先行门禁报告

> 报告模板：`templates/交付与度量模板集.md` 第 4 节（三级报告体系：4.1 客观数据收集 → 4.2 客观数据分析 → 4.3 主观质量判定与过程改进）。
> 编制：scrum-master（只读审计，未修改 `deliverable/`、`tests/`、`docs/02-requirements/`）。
> 报告生成时间（UTC）：2026-12-23T23:01:44Z

---

## 4.1 客观数据收集（事实与证据，不做评价）

### 4.1.1 报告信息

| 字段 | 内容 |
| --- | --- |
| Sprint / 版本 | Sprint 2 / 4.4.3（基线 4.4.1-SNAPSHOT → 4.4.4 GA） |
| 周期 | 2026-12-23（Stage 2 测试先行阶段，当日闭环） |
| 负责人 | scrum-master |
| 门禁执行事实 | Stage 2 TDD 门禁：**已执行**。命令 `python3 reports/sprint2/audit/stage2-tdd-audit.py --json reports/sprint2/audit/stage2-tdd-audit.json`，退出码 **0**，`findings=[]`，脚本输出 `gate=GO`。EC1：**未执行**（Stage 3 开发完成后执行）；EC2：**未执行**（Sprint 2 末执行）。 |
| 交付清单 | 用例资产 3 轨 6 文件（integration / regression-sconnect / regression-powsybl 的 sprint1+sprint2 用例集）；红灯/夹具脚本 4 份（`integration/run-sprint2.sh` 80,260 B、`regression-sconnect/run-sprint2.sh` 44,451 B、`regression-powsybl/run-sprint2.sh` 48,195 B、`ec1/smoke.sh` 44,763 B）；归档日志 8 份于 `reports/sprint2/red-light/`；审计脚本与原始 JSON 于 `reports/sprint2/audit/`。 |

### 4.1.2 原始度量采集表（代码 / Bug / 性能 / 流程 / 团队）

| 维度 | 原始度量项 | 采集命令 / 工具 | 原始值 | 证据路径 | 未执行说明 |
| --- | --- | --- | --- | --- | --- |
| **代码** | 新增/修改业务代码行数；JaCoCo 覆盖率；静态扫描 Blocker/Critical；1:1 单测完成清单；重复率/圈复杂度 | 构建与扫描命令 | 未执行 | — | Stage 2 仅测试先行资产，`deliverable/` 业务代码尚未开发（按手册固定闭环第 2 步先于第 3 步），代码类度量在 Stage 3 采集 |
| **Bug** | 新增/修复/遗留数；Blocker/Critical 数；Detection Stage 分布；平均/最大 Fix Time；缺陷逃逸率 | 缺陷单汇总 | 新增 0 / 关闭 0 / 遗留 0 | `reports/sprint2/audit/stage2-tdd-audit.json`（`findings=[]`） | 缺陷单状态口径在 Stage 3 首个 dev 回合后启用 |
| **性能** | 登录/菜单、AC、N-1、SVG 的 P95；并发排队与 429；CPU/RAM 峰值；MTTR | 压测/监控命令 | 未执行 | — | 无实现即无压测对象 |
| **流程** | EC1/EC2 命令与退出码；MF/AF 覆盖数与 Gap 数；PBI 完成率；会议/审批按时率 | 门禁记录、矩阵 | TDD 审计退出码 0；UC×TC Gap = 0；`all_s2_tc_linked=true` | `reports/sprint2/audit/stage2-tdd-audit.json`、`reports/sprint2/audit/stage2-tdd-audit.py` | EC1/EC2 未执行（见 4.3.2）；本流程不设人工审批环节，审批按时率不适用 |
| **团队** | 各 Profile 任务完成率；人类审批时长；Token/费用；`max_turns` 截断次数；阻塞升级次数 | 运行日志与 metrics | 14 回合、248 次 API 调用、输入 1,201,384 tok / 输出 495,503 tok、估算费用 $0.53（`cost_status=estimated`）；`boundary_ok=true`、`ci_ok=true` 全部 14 回合 | `reports/sprint2/metrics.json` | `metrics.json` 无 `max_turns` / 截断字段；最大 `api_call_count=20`，截断次数记为**未测量**（见 4.2.2 观察项） |

### 4.1.3 TDD 用例资产实算（三轨，Sprint 2 = 402 条）

采集命令：`python3 reports/sprint2/audit/stage2-tdd-audit.py --json reports/sprint2/audit/stage2-tdd-audit.json`（退出码 0，stdout 全量统计已归档为审计 JSON）。
说明：下表全部为脚本实算值，非人工清点。

| 轨道 | 文件 | 表行数 | TC 行数 | 首/尾编号 | P0 | P1 | P2 | 严格 7 列越界行 | 转义竖线 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| integration S2 | `tests/qa-suite/integration/test-cases-sprint2.md` | 414 | **297** | TC-SIMINT-228 / TC-SIMINT-524 | 218 | 79 | 0 | 0 | 0 |
| reg-a S2 | `tests/qa-suite/regression-sconnect/test-cases-sprint2.md` | 85 | **57** | TC-REGA-032 / TC-EC1-048 | 43 | 14 | 0 | 0 | 0 |
| reg-b S2 | `tests/qa-suite/regression-powsybl/test-cases-sprint2.md` | 62 | **48** | TC-REGB-046 / TC-REGB-093 | 33 | 15 | 0 | 0 | 0 |
| **Sprint 2 合计** | 3 文件 | — | **402** | — | **294** | **108** | **0** | **0** | **0** |

全局唯一性与编号连续性（脚本 `global` 段）：

| 项 | 实算值 | 证据字段 |
| --- | --- | --- |
| Sprint 1 合计（3 轨） | 320（integration 227 + reg-a 48 + reg-b 45） | `files.*-s1.tc_rows` |
| Sprint 1 + Sprint 2 合并总数 | **722** | `global.unique_ids_total` |
| 全局重号 | **0**（`duplicates={}`、`dup_count=0`） | `global.duplicates` |
| 编号连续性 | TC-SIMINT 1..227 / 228..524；TC-REGA 1..31 / 32..57；TC-REGB 1..45 / 46..93，`continuous=true` 全部 6 段 | `global.continuity` |
| 严格 7 列（零裸竖线） | 402/402 行 `bad_width=[]`，`escaped_pipe_in_tc_rows=0` | `files.*s2.bad_width` |
| TBD/TODO 占位 | 0 | `hygiene.*.tbd_todo=[]` |
| 人工签表 / 预填通过 | 节点/签表命中 0（`signoff=[]`），预填 PASS 行 0（`prefilled_pass_rows=[]`） | `hygiene.*` |

Sprint 2 设计法分布（integration 轨 297 条，脚本 `integration_sections` 25 个分组标题实算）：

| 分组 | 条数 | 编号区间 |
| --- | --- | --- |
| A-S2-1 ~ A-S2-18（业务垂直切片） | 9+11+6+10+8+9+6+10+8+9+10+9+9+8+9+9+5+3 = **148** | TC-SIMINT-228 ~ TC-SIMINT-375 |
| BVA S2-A（6N+1 数值域，N=6） | **37** | TC-SIMINT-376 ~ TC-SIMINT-412 |
| BVA S2-B（6N+1 长度/枚举/时间域，N=4） | **25** | TC-SIMINT-413 ~ TC-SIMINT-437 |
| 耦合隐藏边界（行级） | **23** | TC-SIMINT-438 ~ TC-SIMINT-460 |
| Pairwise 1 ~ Pairwise 4（上传 / N-1 / 图形与告警 / 取消与超时） | 16 × 4 = **64** | TC-SIMINT-461 ~ TC-SIMINT-524 |
| **合计** | **297** | — |

分组求和校验：148 + 37 + 25 + 23 + 64 = **297**，与 `files.integration-s2.tc_rows=297` 及 `sprint2_counts.integration-s2=297` 一致；审计 JSON `integration_sections` 共 25 个键（含 2 个非 TC 统计标题，已在上表剔除），无未归属用例。

### 4.1.4 追溯 Mapping（PBI → UC(MF/AF) → TC）

| 项 | 实算值 | 证据字段 |
| --- | --- | --- |
| Backlog 在范围内 UC×PBI 对 | 29 | `trace.backlog_in_scope_pairs` |
| Backlog 显式排除对 | 8 | `trace.backlog_excluded_pairs` |
| integration 矩阵行 / 覆盖对 / 排除对 | 37 / 29 / 8 | `trace.int_matrix_rows` / `int_covered_pairs` / `int_excluded_pairs` |
| reg-a 矩阵行 / reg-b 矩阵行 | 22 / 10 | `trace.rega_matrix_rows` / `trace.regb_matrix_rows` |
| Gap（契约有、用例无） | **0**（`gap_in=[]`） | `trace.gap_in` |
| 多余（用例有、契约无） | 0（`extra_in=[]`） | `trace.extra_in` |
| 悬空引用（TC→不存在的契约） | 0（`dangling=[]`） | `trace.dangling` |
| 未回链 TC（用例未被矩阵引用） | 0（`unlinked=[]`） | `trace.unlinked` |
| Sprint 3 泄漏（S2 文件引用 S3 契约） | 0（`s3_leak=[]`） | `trace.s3_leak` |
| S2 全量 TC 回链 | `all_s2_tc_linked=true`（**57/57** reg-a 用例全部在矩阵中被引用） | `trace.all_s2_tc_linked` |
| 用例数交叉校验（红灯日志声明 vs 脚本计数） | 297 vs 297，`match=true` | `cross_check` |
| 红灯/夹具脚本静态检查 | 4 份脚本 `bash -n` 退出码 0、`pure_lf=true`、CR 字节 0、无 `grep -R` 违规 | `scripts.*` |

### 4.1.5 归档红灯 / 夹具日志（8 份，`/workspace/reports/sprint2/red-light/`）

采集方式：审计脚本解析归档日志内记录的退出码与 `[PASS]`/`[FAIL]` 计数（`redlight.files`），`missing=[]`、`unexpected=[]`。**本次门禁未重跑红灯脚本**，以下退出码为归档日志记录值。

| 日志文件（相对 `reports/sprint2/red-light/`） | 类型 | 命令 | 记录退出码 | 期望 | PASS | FAIL | 判定 | 字节 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `ec1-fixtures.log` | 夹具自检 | `bash tests/qa-suite/ec1/smoke.sh --fixtures-only` | 0 | 0 | 11 | 0 | ok | 838 |
| `ec1-redlight.log` | 红灯 | `bash tests/qa-suite/ec1/smoke.sh` | 1 | 1 | 12 | 19 | ok | 4932 |
| `integration-fixtures.log` | 夹具自检 | `bash tests/qa-suite/integration/run-sprint2.sh --fixtures-only` | 0 | 0 | 24 | 0 | ok | 1531 |
| `integration-redlight.log` | 红灯 | `bash tests/qa-suite/integration/run-sprint2.sh --group A-S2-1,A-S2-5,A-S2-8,A-S2-11,A-S2-15` | 1 | 1 | 26 | 32 | ok | 8158 |
| `regression-powsybl-fixtures.log` | 夹具自检 | `bash tests/qa-suite/regression-powsybl/run-sprint2.sh --fixtures-only` | 0 | 0 | 3 | 0 | ok | 861 |
| `regression-powsybl-redlight.log` | 红灯 | `bash tests/qa-suite/regression-powsybl/run-sprint2.sh --group C-S2-1` | 1 | 1 | 3 | 2 | ok | 1033 |
| `regression-sconnect-fixtures.log` | 夹具自检 | `bash tests/qa-suite/regression-sconnect/run-sprint2.sh --fixtures-only` | 0 | 0 | 8 | 0 | ok | 724 |
| `regression-sconnect-redlight.log` | 红灯 | `bash tests/qa-suite/regression-sconnect/run-sprint2.sh --group B-S2-2` | 1 | 1 | 0 | 2 | ok | 725 |

口径说明：夹具自检（`--fixtures-only`）期望退出 0；红灯运行期望退出 1（`ok = (exit_code == expected)`），8/8 `ok=true`。

### 4.1.6 首审缺陷记录与闭环（共 1 项）

| 编号 | 首审发现（严重度） | 定位 | 修复动作 | 复核结果 |
| --- | --- | --- | --- | --- |
| SM-S2-STAGE2-001 | regression-sconnect `test-cases-sprint2.md` 第 2 节追溯矩阵漏回链 1 条 reg-a 用例 `TC-EC1-024`（Major，Mapping 缺链） | `tests/qa-suite/regression-sconnect/test-cases-sprint2.md` 第 2 节追溯矩阵 | tester-reg-a 于回合 `stage2-tester-reg-a-backlink-fix`（`reports/sprint2/metrics.json` 最后一次记录）补齐 `TC-EC1-024` 回链 | 复核通过：`regression-sconnect/test-cases-sprint2.md:86` 的 `UC-01 | MF` 行已含 `TC-EC1-024`；`trace.unlinked=[]`、`all_s2_tc_linked=true`；本轮审计 `findings=[]` |

复核命令与退出码：`python3 reports/sprint2/audit/stage2-tdd-audit.py --json reports/sprint2/audit/stage2-tdd-audit.json` → 退出码 0。

---

## 4.2 客观数据分析（基线/阈值对比，定位偏差）

### 4.2.1 五维度量对比分析表

| 维度 | 关键度量 | 目标 / 基线 | 本 Sprint 实际 | 偏差 / 趋势（数据事实） | 状态（达标/风险/未执行） | 证据路径 |
| --- | --- | --- | --- | --- | --- | --- |
| **代码** | 覆盖率、静态扫描 Blocker/Critical、1:1 单测完成率、复杂度/重复率 | 覆盖率 ≥75%；零 Blocker/Critical；1:1 = 100% | 未执行 | Stage 2 无业务代码落盘，指标不可测 | 未执行 | — |
| **Bug** | 遗留缺陷、Blocker/Critical 数、Fix Time、缺陷逃逸率 | 遗留 Blocker/Critical = 0 | 遗留 0（1 项 Major Mapping 缺链已闭环） | 首审 1 项 Major → 复核 0 项 | 达标 | `reports/sprint2/audit/stage2-tdd-audit.json` |
| **性能** | P95、并发/429、CPU/RAM 峰值、MTTR | 达标手册表 5 全部阈值 | 未执行 | 无实现即无压测对象 | 未执行 | — |
| **流程** | EC1/EC2 结果、MF/AF 覆盖率、Gap 数、PBI 完成率 | 覆盖率 100%；Gap = 0；EC1 真实执行 | UC×TC Gap = 0；在范围契约对 29/29 覆盖；排除对 8 显式登记；S2 402/402 TC 回链；TDD 审计退出码 0 | 覆盖率 100%，Gap 0，无缺链 | 达标 | `reports/sprint2/audit/stage2-tdd-audit.json`（`trace`、`hygiene`） |
| **团队** | Profile 完成率、审批时长、Token/费用、截断次数 | 串行执行；费用/截断可追溯 | 14 回合单机串行，5 个 Profile 参与，估算费用 $0.53，`boundary_ok/ci_ok` 全 true | 费用可追溯（`cost_status=estimated`）；`max_turns` 截断字段缺失 → 部分不可测 | 风险 | `reports/sprint2/metrics.json` |

用例资产关键核对项（均取自审计 JSON 实算，无人工判断）：

| 核对项 | 目标 | 实算 | 状态 |
| --- | --- | --- | --- |
| 三轨用例数 | 297 + 57 + 48 = 402 | 402 | 达标 |
| 合并唯一零重号 | 722 unique / 0 重号 | 722 / 0 | 达标 |
| 严格 7 列零裸竖线 | 402/402 | 402/402（`bad_width=[]`） | 达标 |
| TBD/TODO | 0 | 0 | 达标 |
| 人工签表 | 0 | 0（`signoff=[]`，`prefilled_pass_rows=[]`） | 达标 |
| 6N+1 边界 | S2-A=37、S2-B=25 | 37 / 25 | 达标 |
| 耦合隐藏边界 | 23 | 23 | 达标 |
| Pairwise | 64 | 16×4=64 | 达标 |
| UC×TC Gap | 0 | 0（`gap_in=[]`、`extra_in=[]`、`dangling=[]`、`unlinked=[]`） | 达标 |
| reg-a 全回链 | 57/57 | 57/57（`all_s2_tc_linked=true`） | 达标 |
| 编号连续性 | 跨 Sprint 续号 | 6 段 `continuous=true` | 达标 |
| 归档红灯/夹具日志 | 8 份，退出码符合期望 | 8/8 `ok=true` | 达标 |

### 4.2.2 关键偏差因果分析

| 偏差项 | 客观影响（度量/用例/缺陷） | 直接原因（证据指向） | 影响范围 | 关联 BUG / TC |
| --- | --- | --- | --- | --- |
| 首审 Mapping 缺链 | 1 条 reg-a 用例（TC-EC1-024）在第 2 节矩阵中无回链，`unlinked` 非空 | `regression-sconnect/test-cases-sprint2.md` 矩阵行漏列出该用例 | 追溯完整性（覆盖判定失真风险） | SM-S2-STAGE2-001 / TC-EC1-024；已闭环，复核 0 缺陷 |
| `metrics.json` 无 `max_turns`/截断字段 | 无法量化 16 回合上限命中情况；仅能从 `api_call_count` 最大值 20 侧面观察 | 采集脚本 `xcheck-turn` 未落该字段（usage 键集：`input_tokens`/`output_tokens`/`api_call_count`/`estimated_cost_usd`/…） | 流程可观测性（团队维度部分不可测） | 观察项 OBS-1 |
| `metrics.json` 标签重复与回合碎片 | `stage2-tester-reg-a-done` 出现 2 次、`stage2-tester-reg-b` 出现 2 次，14 回合中 reg-a 5 回合、reg-b 3 回合 | 同一 label 多次追加写入（重跑/续跑），`recorded_at_utc` 不同 | 费用归属与回合统计口径 | 观察项 OBS-2 |
| integration 红灯仅覆盖 5/24 分组 | `integration-redlight.log` 仅 `--group A-S2-1,A-S2-5,A-S2-8,A-S2-11,A-S2-15`（37+... 实跑 26 PASS / 32 FAIL），24 个测试分组标题中 19 组未在红灯阶段被实际执行 | 红灯抽样策略以分组为代表样本，受 `max_turns` 与单机串行约束 | 9 组 A-S2 余项 + BVA-A/B + 耦合边界 + Pairwise 1-4 的红灯证据缺口 | 观察项 OBS-3（建议 Stage 3 前补跑全分组红灯，命令：`bash tests/qa-suite/integration/run-sprint2.sh` 全量模式） |

---

## 4.3 主观质量判定与过程改进（判断与行动）

### 4.3.1 McCall 11 因子打分表（1–5 分，加权平均保留 2 位小数）

| # | 因子 | 观察点 / 度量依据 | 权重 | 评分（1–5） | 证据与改进项 |
| --- | --- | --- | --- | --- | --- |
| 1 | 正确性 Correctness | AC 验收通过率、回归通过率、缺陷密度 | 0.15 | 4 | 契约对 29/29 覆盖、Gap=0、用例 402/402 回链；验收与回归通过率待 Stage 3/EC1 实测（未执行） |
| 2 | 可靠性 Reliability | 求解成功率、HA/MTTR、故障恢复 | 0.12 | 3 | 无实现，不可测；用例已含 N-1 主链路与超时/取消 Pairwise（64 条）→ Stage 3 验证 |
| 3 | 效率 Efficiency | 各项 P95、CPU/内存占用、N-1 复用收益 | 0.12 | 3 | 无压测对象，未执行；性能验收条款已在 backlog 契约内（PBI 级） |
| 4 | 完整性 Integrity | 权限/租户校验、安全审计、输入校验覆盖 | 0.10 | 4 | 用例含 XXE/DOCTYPE/XInclude、恶意 SVG（script/onload/foreignObject/js-href）、畸形 XIIDM 夹具；权限经 core 鉴权契约在测 |
| 5 | 可用性 Usability | 统一登录/导航一致、空态与错误提示清晰度 | 0.06 | 3 | 仅有夹具与契约级用例，UI 空态/提示需 Stage 3 实测 |
| 6 | 可维护性 Maintainability | 模块边界、圈复杂度、静态扫描结果 | 0.10 | 4 | 4 份脚本 `bash -n` 退出码 0、纯 LF、无 `grep -R`；用例编号 6 段连续、零重号，可维护可审计 |
| 7 | 灵活性 Flexibility | 参数/格式扩展点、Stub 可替换性 | 0.05 | 4 | 夹具 manifest 驱动（`manifest.json`）+ `--fixtures-only`/`--group` 双模式，Stub 显式标注 |
| 8 | 可测试性 Testability | 1:1 单测、覆盖率≥75%、用例可复现性 | 0.10 | 5 | 402 条严格 7 列、跨 Sprint 续号零重号、0 TBD/TODO、0 人工签表；夹具自检 4/4 退出 0 可复现 |
| 9 | 可移植性 Portability | 干净环境 Compose 复现、JDK 25 跨平台 | 0.05 | 3 | 脚本纯 LF、无 Windows 依赖；容器内干净环境复现待 EC1 验证 |
| 10 | 复用性 Reusability | `VariantManager`/对象池/ACL 复用、重复代码率 | 0.08 | 4 | 夹具与分组模式复用，三轨共用编号/矩阵口径；代码级复用待 Stage 3 |
| 11 | 互操作性 Interoperability | Kafka 契约、REST/DTO、XIIDM/IEEE-CDF/MATPOWER 兼容 | 0.07 | 4 | 夹具覆盖 `.xiidm`/`.cdf`/`.m` 三格式与 IEEE 10 项基线（`TC-EC1-024` 已回链） |
| — | **加权平均** | 权重合计 1.00 | 1.00 | **3.75** | 计算式：Σ(w×s) = 0.60+0.36+0.36+0.40+0.18+0.40+0.20+0.50+0.15+0.32+0.28 = 3.75 |

### 4.3.2 门禁、缺陷与下阶段行动

| 项 | 内容 |
| --- | --- |
| 门禁判定 | **Stage 2 TDD 测试先行门禁：GO（通过）**。依据：`python3 reports/sprint2/audit/stage2-tdd-audit.py --json reports/sprint2/audit/stage2-tdd-audit.json`，退出码 0，`findings=[]`，脚本 `gate=GO`；首审唯一缺陷 SM-S2-STAGE2-001 已闭环并复核 0 缺陷。EC1：未执行（Stage 3 开发完成后按 `tests/qa-suite/ec1/smoke.sh` 执行）；EC2：未执行（Sprint 2 末执行）。**放行进入 Sprint 2 Stage 3 四个垂直切片开发。** |
| 缺陷汇总 | 新增 0 / 关闭 0 / 遗留 0（本 Stage 无代码缺陷单）；审计首审 1 项 Major（Mapping 缺链）→ 已闭环，复核中未复现。Blocker 0 / Critical 0。 |
| 风险与行动 | R1：integration 红灯仅覆盖 24 分组中的 5 组（OBS-3）→ tester-int → Stage 3 首个 dev 回合前 → 验证方式：全分组 `bash tests/qa-suite/integration/run-sprint2.sh` 归档日志 `FAIL` 非零且退出码 1。R2：`metrics.json` 缺 `max_turns` 截断字段（OBS-1）→ scrum-master → Stage 3 结束前 → 验证方式：`metrics.json` 出现截断计数键并可读到 0。R3：`metrics.json` label 重复（OBS-2）→ scrum-master → Stage 3 回合采集时 → 验证方式：每 label 唯一且费用归属可复核。 |
| 过程改进 | 1) 红灯必须覆盖全部测试分组或显式登记抽样理由与未覆盖清单（对应 4.2.2 OBS-3，可验收：归档日志列出覆盖分组数 = 24/24 或附排除清单）。2) 回合验尸脚本补齐 `max_turns` 与截断计数落盘，label 唯一化（对应 OBS-1/OBS-2，可验收：`metrics.json` 字段齐备且 label 无重复）。3) 契约矩阵回链核对在 tester 提交前自检（对应 SM-S2-STAGE2-001，可验收：`stage2-tdd-audit.py` 连续两轮 `unlinked=[]`）。 |

---

注：本报告全部结论均附命令、退出码与可复查路径；未执行项（EC1、EC2、性能压测、代码类度量、单测覆盖率、`max_turns` 截断测量）已明示。本流程以真实执行命令、退出码与归档日志为唯一放行依据，不设人工签字 / 签表 / 审批表环节。

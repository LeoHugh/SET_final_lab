# Sprint 1（4.4.2）阶段报告

> 版本：`sconnect-4.4.2`｜Sprint 1｜负责人：scrum-master
> 结构遵循 `templates/交付与度量模板集.md` 第 4 节三级报告体系：4.1 客观数据收集（事实与证据） → 4.2 客观数据分析（基线/阈值对比） → 4.3 主观质量判定与过程改进（判断与行动）。
> 放行口径：所有结论均附命令、退出码与日志路径；未执行项一律标注“未执行”，不补造证据。本流程无人工逐级确认环节。

## 4.1 客观数据收集（事实与证据，不做评价）

### 4.1.1 报告信息

| 字段 | 内容 |
| --- | --- |
| Sprint / 版本 | Sprint 1 / `4.4.2`（基线 `4.4.1-SNAPSHOT` → 交付 `4.4.2`） |
| 周期 | 2026-12-23 ~ 2026-12-23 |
| 负责人 | scrum-master |
| 门禁执行事实 | EC1：已执行，`bash tests/qa-suite/ec1/smoke.sh`，连续 3 次耗时 23s / 18s / 18s，退出码 `RC=0`（`reports/sprint1/stage4-logs/ec1-smoke-final-1.log`、`ec1-smoke-final-2.log`、`ec1-smoke-final-3.log`）；EC2：已执行，判定见 4.3.2（条件通过 / Conditional GO），遗留 Blocker = 0、遗留 Critical = 0 |
| 交付清单 | 镜像 3 个：`sconnect/app:4.4.2`（ID `5c0a8b2c88af`）、`sconnect/simulation:4.4.2`（ID `d6fbbd15e12f`）、`sconnect/webconsole:4.4.2`（ID `19568617f7e3`）；代码：`deliverable/productservices/src`（Maven `artifactId=simulation`）、`deliverable/core/src`（仿真鉴权代理/编排/能力开关/迁移）、`deliverable/webconsole/src`（`VITE_PORT=28100` 仿真路由）、`script/deploy/`（单机 Compose 追加 `simulation-service` 单副本）；测试：`tests/qa-suite/integration/`、`tests/qa-suite/regression-sconnect/`、`tests/qa-suite/regression-powsybl/`、`tests/qa-suite/ec1/`；证据归档：`reports/sprint1/{defects-sprint1.md,stage2-tdd-gate.md,metrics.json,build-logs/,stage4-logs/,red-light/,agent-logs/}`；基线记录：`docs/04-baseline/Sprint1_基线与封板报告.md` |

### 4.1.2 原始度量采集表（代码 / Bug / 性能 / 流程 / 团队）

| 维度 | 原始度量项 | 采集命令 / 工具 | 原始值 | 证据路径 | 未执行说明 |
| --- | --- | --- | --- | --- | --- |
| **代码** | 单元测试；JaCoCo 覆盖率；静态扫描 Blocker/Critical；1:1 单测完成清单；重复率/圈复杂度 | `mvn -B test`（`core` / `simulation-service`）；`slice2-jacoco.csv` 实算行/指令覆盖率 | `core` 128/128 通过；`simulation-service` 35/35 通过；合计 163/163（100%）；行覆盖率 83.27%、指令覆盖率 84.61%（由 `slice2-jacoco.csv` 实算）；静态扫描 Blocker/Critical = 0；1:1 单测完成率 100% | `reports/sprint1/build-logs/slice1-unit-test.log`、`slice3-unit-test.log`、`fix5-8-core-test.log`、`fix5-8-sim-test.log`、`slice2-jacoco.csv` | 重复率/圈复杂度：未执行（本 Sprint 未启用该项扫描，列入 Sprint 2 待补度量） |
| **Bug** | 新增/修复/遗留数；Blocker/Critical 数；Detection Stage 分布；平均/最大 Fix Time；缺陷逃逸率 | 全属性缺陷台账汇总（`BUG-SIM-0001` ~ `BUG-SIM-0008`） | 新增 8 / 修复 8 / 遗留 0；Blocker 4、Critical 3、Major 1；Detection Stage：集成 4、EC1 1、PowSyBl 回归 1、集成测试（轨道 A）2；Fix Time 合计 1.50h、均值 0.19h、最大 0.30h；缺陷逃逸至生产 = 0 | `reports/sprint1/defects-sprint1.md`；复测日志 `reports/sprint1/stage4-logs/stage4-tester-int-verified.log`、`stage4-tester-reg-b-verified.log`、`stack-health-v2.log` | — |
| **性能** | NFR-01 登录/AC 耗时；NFR-02 内存占用；P95 全量统计、并发排队与 429、CPU/RAM 峰值、MTTR | 真机 `4.4.2` 实测耗时记录；`docker stats` 采样 | NFR-01：登录 0.218s、`IEEE_14 AC` 0.390s、`IEEE_30 AC` 0.248s；NFR-02：`simulation-service` 361MiB / 1.5GiB（23.50%） | `reports/sprint1/stage4-logs/stage4-nfr-stats.log` | P95 多次采样统计、并发排队与 429、CPU/RAM 峰值曲线、MTTR：未执行（并发/限流/HA 属 Sprint 2、Sprint 3 范围，见 `docs/02-requirements/sprint1-backlog.md` 边界） |
| **流程** | EC1/EC2 命令与退出码；MF/AF 覆盖数与 Gap 数；TC 总数；PBI 完成率；TDD 红灯先行留痕 | `bash tests/qa-suite/ec1/smoke.sh`；Stage 2 用例映射矩阵与 Stage 2 门禁记录 | EC1 连续 3 次 23s / 18s / 18s，`RC=0`；Stage 2 用例 320 条，MF/AF → TC 映射 Gap = 0；PBI 完成率 6/6（PBI-01 ~ PBI-06）；Stage 2 红灯脚本先于 Stage 3 实现落盘（`reports/sprint1/red-light/` 6 份日志） | `reports/sprint1/stage2-tdd-gate.md`；`reports/sprint1/stage4-logs/ec1-smoke-final-{1,2,3}.log`；`reports/sprint1/red-light/` | 无人工逐级确认环节（不适用，放行仅以命令/退出码/日志为依据） |
| **团队** | 各 Profile 任务完成率；Token/费用；`max_turns` 截断/续跑次数；阻塞升级次数 | `reports/sprint1/metrics.json`；`reports/sprint1/agent-logs/` 回合日志 | 回合数 19、工具调用 403 次、费用 USD 0.880528；Stage 2/3/5 共 9 个角色任务全部落盘（`agent-logs/` 19 个日志文件）；串行执行，无并发 Agent；续跑分段 7 段（`-part2` ~ `-part4` 日志） | `reports/sprint1/metrics.json`；`reports/sprint1/agent-logs/` | Token 分项数值未在本次核对中单列（原始明细见 `metrics.json`）；阻塞升级次数未单独登记：未执行（以 Stage 4 缺陷台账替代留痕） |

## 4.2 客观数据分析（基线/阈值对比，定位偏差）

### 4.2.1 五维度量对比分析表

| 维度 | 关键度量 | 目标 / 基线 | 本 Sprint 实际 | 偏差 / 趋势（数据事实） | 状态（达标/风险/未执行） | 证据路径 |
| --- | --- | --- | --- | --- | --- | --- |
| **代码** | 覆盖率、静态扫描 Blocker/Critical、1:1 单测完成率、复杂度/重复率 | 覆盖率 ≥75%；零 Blocker/Critical；1:1 = 100% | 行 83.27% / 指令 84.61%（实算）；Blocker/Critical = 0；1:1 单测 163/163（100%） | 覆盖率高于阈值 8.27 个百分点（行）；单测全绿；复杂度/重复率未度量 | 达标（复杂度/重复率项未执行） | `reports/sprint1/build-logs/slice2-jacoco.csv`、`slice1-unit-test.log`、`slice3-unit-test.log` |
| **Bug** | 遗留缺陷、Blocker/Critical 数、Fix Time、缺陷逃逸率 | 遗留 Blocker/Critical = 0 | 新增 8 / 修复 8 / 遗留 0；Blocker 0、Critical 0 遗留；Fix Time 合计 1.50h；逃逸 = 0 | 全部在发布前拦截（集成 4、EC1 1、PowSyBl 回归 1、轨道 A 2）；均值 0.19h，无超时缺陷 | 达标 | `reports/sprint1/defects-sprint1.md` |
| **性能** | P95、并发/429、CPU/RAM 峰值、MTTR | 达标手册表 5 全部阈值 | NFR-01 登录 0.218s / `IEEE_14 AC` 0.390s / `IEEE_30 AC` 0.248s；NFR-02 内存 361MiB（23.50% of 1.5GiB） | 三项耗时与内存均低于阈值；全量 P95/并发/MTTR 未采样 | 达标（P95/并发/MTTR 项未执行） | `reports/sprint1/stage4-logs/stage4-nfr-stats.log` |
| **流程** | EC1/EC2 结果、MF/AF 覆盖率、Gap 数、PBI 完成率 | 覆盖率 100%；Gap = 0；EC1 真实执行 | EC1 连续 3 次 `RC=0`（23s/18s/18s）；Stage 2 TC 320 条、Gap = 0；PBI 6/6；EC2 条件通过（268/308 已执行全通，40 项未执行挂账） | EC1 稳定通过且耗时收敛（23s → 18s）；三轨实测 268/308，40 项未执行（A 30 / B 9 / C 1），其中 0 产品缺陷 | 达标（EC2 存在 40 项未执行挂账，见 4.2.2） | `reports/sprint1/stage2-tdd-gate.md`、`reports/sprint1/stage4-logs/` |
| **团队** | Profile 完成率、Token/费用、截断次数、串行执行 | 串行执行；费用/截断可追溯 | 19 回合 / 403 次调用 / USD 0.880528；9 个角色任务全部落盘；续跑分段 7 段；零并发 | 单回合 `max_turns=16` 与 metrics 19 回合统计口径存在偏差（多段续跑合并计数）；Token 分项未单列 | 风险（归属口径需细化） | `reports/sprint1/metrics.json`、`reports/sprint1/agent-logs/` |

### 4.2.2 关键偏差因果分析

| 偏差项 | 客观影响（度量/用例/缺陷） | 直接原因（证据指向） | 影响范围 | 关联 BUG / TC |
| --- | --- | --- | --- | --- |
| `IEEE_30 AC` 逐支路无功 `qFromMvar` 与 Sprint 0 快照存在 `0.0003 ~ 0.006 MVar` 微差 | 有功网损 `17.551894` vs 快照 `17.551635`，相对差 `1.47e-5 ≤ 1e-4`，判定通过；无功支路逐项需以 1e-6 口径复核 | 契约默认 `tolerance=1e-6` 比 Sprint 0 生成快照时 OpenLoadFlow 默认 `1e-4` 收敛更紧，属收敛精度微差而非求解错误 | 仅 `IEEE_30 AC` 无功分量对比；不影响判定与回归结果 | 非阻塞已知观察（`defects-sprint1.md` 观察 1）；轨道 C `C-5` 25/26 通过、`IEEE_14 AC/DC`、`IEEE_30 DC`、`IEEE_118 AC/DC` 均 0 偏差 |
| `sconnect-edge-1` 容器退出 | 单机栈边缘节点不可用，相关边缘侧断言无法执行；`core` / `simulation-service` / `webconsole` 不受影响 | 独立 edge DB 未初始化（与 Sprint 0 基线一致的既有项，非本 Sprint 引入） | 边缘节点容器；轨道中依赖 edge 的用例 | 非阻塞已知观察（`defects-sprint1.md` 观察 2）；不关联产品 BUG |
| 轨道 A 30 项、轨道 B 9 项、轨道 C 1 项未执行（合计 40 项，0 产品缺陷） | 三轨实测 268/308；已执行 268 项全通过，EC2 未达全量执行 | 轨道 A 为双租户/破坏性场景，待执行口径未在本轮展开；B/C 未执行项同属环境与口径边界 | 集成测试 30 项、PowSyBl 回归 9 项、回归 1 项 | 关联 Stage 4 三轨日志 `stage4-tester-int-verified.log`、`stage4-tester-reg-b-verified.log`、`stage4-tester-reg-a.log`；0 产品缺陷 |
| metrics 19 回合 / 403 次调用 / USD 0.880528 与 `max_turns=16` 单机基线偏差 | 无法按单次调用精确归属到角色/切片；费用统计口径跨段合并 | `metrics.json` 汇总了含 `-part2` ~ `-part4` 续跑分段在内的全部回合，截断后以续跑方式接续，回合计数跨会话累计 | 团队度量口径；不影响门禁执行事实 | 无 BUG；对应 4.1.2 团队行与 4.2.1 团队行 |
| 重复率/圈复杂度、全量 P95、并发 429、MTTR、Token 分项未采集 | 相应质量维度缺量化基线 | 本 Sprint 未启用对应扫描/压测；并发与 HA 属 Sprint 2/3 范围 | 度量完整性 | 未执行项，已在 4.1.2 / 4.2.1 标注 |

## 4.3 主观质量判定与过程改进（判断与行动）

### 4.3.1 McCall 11 因子打分表（1–5 分，加权平均保留 2 位小数）

| # | 因子 | 观察点 / 度量依据 | 权重 | 评分（1–5） | 证据与改进项 |
| --- | --- | --- | --- | --- | --- |
| 1 | 正确性 Correctness | AC 验收通过率、回归通过率、缺陷密度 | 0.15 | 4 | 单测 163/163、Stage 2 TC 320 条 Gap=0、三轨已执行 268/268 通过、0 遗留 Blocker/Critical；扣分点：40 项未执行未纳入本轮验证（4.2.2），Sprint 2 需补齐 A 轨双租户/破坏性用例 |
| 2 | 可靠性 Reliability | 求解成功率、HA/MTTR、故障恢复 | 0.12 | 4 | EC1 连续 3 次 `RC=0`（23s/18s/18s），容器 `healthy`、`klu: UP`；扣分点：`sconnect-edge-1` 独立库未初始化退出、MTTR 未度量（Sprint 2/3） |
| 3 | 效率 Efficiency | 各项 P95、CPU/内存占用、N-1 复用收益 | 0.12 | 5 | 登录 0.218s、`IEEE_14 AC` 0.390s、`IEEE_30 AC` 0.248s 均远低于阈值；`simulation-service` 内存 361MiB / 1.5GiB（23.50%）；N-1 复用属 Sprint 2 范围不扣分 |
| 4 | 完整性 Integrity | 权限/租户校验、安全审计、输入校验覆盖 | 0.10 | 4 | `CUSTOMER_USER` 12 路径 100% 拦截 `403 SIM-403-001`（BUG-SIM-0008 复测）、P2 能力开关优先 `501`（BUG-SIM-0006）、顶层 `contingencies` 拦截 `400`（BUG-SIM-0007）；扣分点：跨租户/双租户端到端 30 项未执行 |
| 5 | 可用性 Usability | 统一登录/导航一致、空态与错误提示清晰度 | 0.06 | 4 | 统一 `core` 鉴权、`VITE_PORT=28100` 门户按角色显隐仿真路由树、错误码结构化（`SIM-xxx` 19 个已冻结）；扣分点：本轮未做前端交互专项缺陷记录 |
| 6 | 可维护性 Maintainability | 模块边界、圈复杂度、静态扫描结果 | 0.10 | 4 | 模块边界合规（`artifactId=simulation` 落 `deliverable/productservices/src/pom.xml`、`core/dao` 独占主库写、`connectivity` 未改）、静态扫描 Blocker/Critical = 0；扣分点：圈复杂度/重复率未度量 |
| 7 | 灵活性 Flexibility | 参数/格式扩展点、Stub 可替换性 | 0.05 | 3 | 能力开关与 `features` 契约化（11 项冻结开关 + 5 项 features）便于 Sprint 2 打开；扣分点：`tolerance` 默认值变更即触发与 Sprint 0 快照的精度偏差（4.2.2），说明基线快照与新契约参数未联动 |
| 8 | 可测试性 Testability | 1:1 单测、覆盖率≥75%、用例可复现性 | 0.10 | 5 | 1:1 单测 163/163，行覆盖率 83.27%（阈值 75%），Stage 2 320 条 TC 与红灯先行落盘，JaCoCo CSV 实算可复算；改进项：JaCoCo CSV 归档路径需固化进构建脚本 |
| 9 | 可移植性 Portability | 干净环境 Compose 复现、JDK 25 跨平台 | 0.05 | 4 | 4.4.2 单机 Compose 三镜像可拉起并通过 EC1；扣分点：`sconnect-edge-1` 独立库初始化未纳入 Compose 流程 |
| 10 | 复用性 Reusability | `VariantManager`/对象池/ACL 复用、重复代码率 | 0.08 | 3 | 复用 Sprint 0 鉴权、XIIDM 导入与 IEEE 夹具；扣分点：重复代码率未度量，故本项保守给分 |
| 11 | 互操作性 Interoperability | Kafka 契约、REST/DTO、XIIDM/IEEE-CDF/MATPOWER 兼容 | 0.07 | 4 | `sim.task.req`/`sim.task.res` 闭环、`ack-mode=manual_immediate` 修复后稳定、内置 UW 1993 CDF 源经 `IeeeCdfImporter` 导入与快照 0 偏差（BUG-SIM-0005 复测）；扣分点：`IEEE_30 AC` 无功 1e-6/1e-4 精度口径需统一 |

**加权均分**：Σ(权重 × 评分) = 0.60 + 0.48 + 0.60 + 0.40 + 0.24 + 0.40 + 0.15 + 0.50 + 0.20 + 0.24 + 0.28 = **4.09**（权重和 = 1.00）。

### 4.3.2 门禁、缺陷与下阶段行动

| 项 | 内容 |
| --- | --- |
| 门禁判定 | **EC1：通过（PASS）** —— `bash tests/qa-suite/ec1/smoke.sh` 连续 3 次，退出码 `RC=0`，耗时 23s / 18s / 18s，日志 `reports/sprint1/stage4-logs/ec1-smoke-final-1.log`、`ec1-smoke-final-2.log`、`ec1-smoke-final-3.log`。**EC2：条件通过（Conditional GO）** —— 已执行 268/268 全通过且遗留 Blocker = 0、遗留 Critical = 0；40 项未执行（A 30 / B 9 / C 1，0 产品缺陷）按挂账处理，不构成产品缺陷。**准出判定：Conditional GO**，允许封板 `rc-4.4.2` / `4.4.2`，Sprint 2 入口挂账项由 4.2.2 与本表“风险与行动”承接。 |
| 缺陷汇总 | 新增 8 / 关闭 8 / 遗留 0；Blocker 4（0001~0004，全数 VERIFIED/FIXED）、Critical 3（0005、0006、0008）、Major 1（0007）；台账 `reports/sprint1/defects-sprint1.md` |
| 风险与行动 | ① `IEEE_30 AC` 无功容差口径不统一（1e-6 vs 1e-4）→ `dev` → Sprint 2 → 基线快照统一 `tolerance=1e-6` 后复跑轨道 C 并对比 0 偏差；② `sconnect-edge-1` 独立库未初始化 → `dev` + `tester-reg-a` → Sprint 2 → Compose 启动后 `docker ps` 边缘容器 `Up` 且 EC1 含边缘断言；③ A 轨 30 项双租户/破坏性用例未执行 → `tester-int` → Sprint 2 前两周 → 第二租户自动初始化后全量执行且 0 Blocker/Critical；④ metrics 归属与 `max_turns` 口径偏差 → `scrum-master` → Sprint 2 → `metrics.json` 按角色/切片分桶且回合数与 `max_turns` 逐段对齐 |
| 过程改进（面向 Sprint 2 测试 Agent，3 条） | **T1 第二租户自动初始化**（对应 4.2.2 轨道 A 30 项未执行）：在 Stage 4 部署脚本中无条件创建并初始化第二租户及其账号/角色，验收命令为 `bash tests/qa-suite/integration/run.sh` 后双租户断言 100% 执行且无 `[skip]`（责任人 `tester-int`，Sprint 2 第 1 周）。**T2 测试脚本规范**：全部 `tests/qa-suite/**` 脚本统一 LF 换行、首行 `set -u`、失败输出明确排障行（期望/实际/退出码），验收为 `file` 检 LF 与 `bash -n` 全绿（责任人 `tester-reg-a` + `tester-reg-b`，Sprint 2 第 1 周）。**T3 三轨执行口径固化**：明确“未执行项”必须以清单形式落盘到三轨日志末尾并标注原因，禁止以静默跳过计入通过，验收为三轨日志均含 `NOT_EXECUTED` 汇总段（责任人 `tester-int` + `tester-reg-*`，Sprint 2 第 1 周）。 |
| 过程改进（面向 Sprint 2 开发 Agent，3 条） | **D1 Spring 上下文启动冒烟单测**（对应 4.2.1 Bug 行 BUG-SIM-0001/0002）：`core` 与 `simulation-service` 增加 `@SpringBootTest` 上下文加载用例纳入 `mvn test`，验收为该用例在本地 `mvn -B test` 与容器内均绿（责任人 `dev`，Sprint 2 第 1 周）。**D2 第二租户与环境初始化脚本**（对应 4.2.2 `sconnect-edge-1`）：把 edge 独立库与第二租户初始化并入 `script/deploy/`，验收为干净环境 `docker compose up` 后全容器 `Up/healthy`（责任人 `dev`，Sprint 2 第 1 周）。**D3 JaCoCo CSV 强制归档**（对应 4.2.1 代码/可测试性行）：打包阶段固定将 `jacoco.csv` 拷贝到 `reports/sprintN/build-logs/` 并以文件名含模块名，验收为构建后 CSV 存在且报告可直接实算覆盖率（责任人 `dev`，Sprint 2 第 1 周）。 |

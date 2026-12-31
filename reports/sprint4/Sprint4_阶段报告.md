# Sprint 4 阶段报告（4.4.5 候选，负责人 鲁瑞特）

编写：scrum-master；最终门禁归档时点 2026-12-31。本文件顶部为最终实测记录，2026-12-30 原始版本原样附于文末并标注历史，过往阶段结论未改为通过。

## 0. 最新实测覆盖范围与结论摘要

- 当前构建：`08493fb`（最终产品提交）；负责人：鲁瑞特；版本候选 `4.4.5`，未打发布标签（EC2=NO-GO）。
- 最终镜像（`reports/sprint4/build-logs/images-final.txt`）：
  - `sconnect/gateway:4.4.5` = `sha256:37306806bdea61bdfd43edf07996f5098d5380ed102c111aead9e6515eb16f88`
  - `sconnect/app:4.4.5` = `sha256:0bdcaa1b1f3a0958e159ce196d82c1682fb91695689e3bcbcea3c41e4cc3ba4d`
  - `sconnect/simulation:4.4.5` = `sha256:93e843965f2a46547bc5b27000d1af79e12f312ebb61d0071b584d881b6a3454`
  - `sconnect/transport-http:4.4.5` = `sha256:56a5482a32a2190653f848df2d7e3c6d3176743ff95739b49b4adfdfa91bd4c9`
  - `sconnect/webconsole:4.4.5` = `sha256:55146b72f950d42cd389eeea0c40b13d7680280ab6c6bcc29b808f507a31f03c`
- 最终构建模块测试实测：Core `314/314`、Simulation `132/132`，无失败、无错误、无跳过（读取自 `reports/sprint4/stage4-logs/scope-live.txt` 第 4 条；测试替身仅用于单测）。
- 覆盖率实测：对照标签 `4.4.4`，JaCoCo **改动可执行行 1125/1460 = 77.05%**（命令 `python script/agents/orchestrator/changed_coverage.py`；汇总自 `reports/sprint4/build-logs/coverage-final.json`）。该文件共 30 个文件：可执行行合计 4152，已覆盖 3278（78.95%）；改动可执行行 1460，命中 1125。未覆盖改动行集中在 `SimulationWsEventBus.java`(63)、`SimulationOrchestrationService.java`(53)、`SharedStorageService.java`(44)、`SimulationClusterAdmissionService.java`(30)、`SimTaskStateStore.java`(30) 等。
- 实机 final 轮次（最终构建，单请求 HTTP 超时 18s，三轨 integration / regression-sconnect / regression-powsybl）：`index-final-{1..4}.json` 实测 **每轮 20 条 TC，4 轮共 80 条记录**：
  - final-1：19 PASS / 1 FAIL（`TC-CLSIM-0006` `POST /api/simulation/tasks` 网络超时，登记 `BUG-LIVE-008`），`regression-powsybl` rc=1；
  - final-2：20/20 PASS；
  - final-3：20/20 PASS；
  - final-4：20/20 PASS（三轨 rc=0）。
  - 合计 79 PASS / 1 FAIL；命令与退出码见 `reports/sprint4/stage4-logs/final-commands.txt`（含 `aggregate rc=1`、final-4 补充批次三轨 rc=0）；逐轮 Test Run 见 `reports/sprint4/test-runs/run-4.4.5-final-{1..4}.md`。
- 覆盖边界（诚实声明）：最终轮次仅覆盖这 20 条集群 TC 的 4 轮执行与所列专项探针（`check_cluster_ws.py`、`check_cluster_state.py --demo-faults`、`check_logout.py`）。**未实测**：旧版 UC-01 至 UC-10 的 37 条路径全量验收（与 Sprint 4 执行器非一一对应）、Edge 部署、旧版 4.4.4 EC1 全量脚本、全部写入故障窗口、大规模多宿主容灾、P95/压测/MTTR。

## 1. 对照流程与配置管理手册表 2：EC1 / EC2 核对

| 门禁 | 表 2 检查项 / 准出标准 | 本次实测证据 | 判定 |
| --- | --- | --- | --- |
| EC1 准入 | 基线打标（`4.4.1` Tag）、需求/契约冻结、环境与数据就绪、测试计划与红灯脚本就绪；OpenAPI/AsyncAPI 与 CI 校验通过；`4.4.1` 单机 Docker 冒烟通过；`tests/qa-suite/` 骨架存在 | 本回合未对 `4.4.1` Tag、契约/OpenAPI/AsyncAPI CI、`4.4.1` 单机冒烟执行核验命令，记“未执行”；实机栈已就绪并完成 final 四轮与专项探针；静态用例库与红灯记录存在（`tests/qa-suite/`、`test-runs/run-4.4.5-redlight.md`）。旧版完整 4.4.4 EC1 脚本依赖旧端口/容器名/镜像与 Edge，未对新版套用 | **未作全量 EC1 放行**（不声称全量 EC1 实测；历史 RED 记录不改） |
| EC2 准出 | 所有计划用例通过（失败 0）；P0/P1 缺陷 0；覆盖率/性能达标；报告含三级报告与证据 | 计划用例：final-1 有 1 FAIL（`BUG-LIVE-008`）；历史 UC-01..UC-10 37 条路径未全量执行；缺陷：P1 保留 `BUG-LIVE-005`（N-1 查询超时，曾于 verify-3 FAIL）、`BUG-LIVE-008`（保留观察）；覆盖：改动行 77.05%、全文件 78.95%；性能 P95/MTTR 未执行；本报告按模板第 4 节三级组织并附证据相对路径 | **EC2 = NO-GO，不打版本标签** |

说明：EC1 的 4 条检查项中仅“测试计划与红灯脚本、实机环境就绪”有直接实测支撑，其余项未执行，故不作 EC1 通过结论；EC2 四项准出标准均未全部满足。

## 4.1 客观数据收集（最终实测）

| 维度 | 原始度量项 | 采集命令 / 工具 | 原始值 | 证据路径 | 未执行说明 |
| --- | --- | --- | --- | --- | --- |
| **代码** | 模块单测；改动行覆盖率 | 宿主执行 Maven 测试与 `changed_coverage.py` | Core 314/314、Simulation 132/132；改动可执行行 1125/1460=77.05%；全文件 3278/4152=78.95% | `reports/sprint4/stage4-logs/scope-live.txt`；`reports/sprint4/build-logs/coverage-final.json` | 静态扫描复杂度/重复率未执行 |
| **Bug** | 台账条数；未关闭 P0/P1 | 缺陷台账汇总 | 唯一编号 17 条（原始 9 条 + `BUG-LIVE-001..008`）；历史 `BUG-ENV-0002` P0 记录 OPEN/BLOCKED 未改（本地阻塞已解除，repeat 三轨 rc=0）；P1 `BUG-LIVE-005/008` 保留观察 | `reports/sprint4/defects-sprint4.md` | 台账历史缺 Severity/Fix Time |
| **性能** | P95、并发、CPU/RAM、MTTR | - | 未执行 | - | 仅探针时延（历史记录） |
| **流程** | EC1/EC2；三轨 final 实机 | `final-commands.txt`；`verify_cluster.py live --faults --round final-*` | final-1 三轨 rc=0/0/1；final-2..4 三轨 rc=0；`aggregate rc=1`；20 TC × 4 轮 = 79 PASS / 1 FAIL | `reports/sprint4/stage4-logs/final-commands.txt`；`index-final-{1..4}.json`；`test-runs/run-4.4.5-final-{1..4}.md` | 旧版 37 路径验收、Edge、全量 EC1 未执行 |
| **团队** | 串行单 Agent；回合/费用 | `reports/sprint4/metrics.json` | 单机串行单 Agent；回合与费用字段因同一会话重复计费采样不作累计 | `reports/sprint4/metrics.json` | 费用/截断仅可追溯，不报固定总额 |

专项实测（历史与最终，均属抽样，不等同全量验收）：
- 双 Core 同序传递、跨租户隔离：`check_cluster_ws.py`（`stage4-logs/ws-live.txt`，早期联调构建）；
- IEEE 14/30/118 AC/DC 网损、停一台 Core、重启仿真 Redis 后幂等重放、登出：`stage4-logs/state3-live.txt` rc=0；
- 同秒登出四次：`stage4-logs/logout-live.txt` 四次均 `PASS`、rc=0（服务端签发 iat 秒数相同，旧令牌双节点 401 SIM-401-001，新令牌双节点 200）；
- Redis 重启首读：`stage4-logs/state3-live.txt` 中 “one Core and Redis restarted keyed attempt 202 elapsed 0.051 s / replay 202 same task same SHA256 True”；首次探针 `state-live.txt` 的 503 保留为历史失败记录。

历史夹具问题（`stage4-logs/previous-fixtures.txt`，如实保留）：
- `regression-powsybl bash run-sprint2.sh --fixtures-only rc=1`：IEEE 14/30/118 CDF 的 sha256 与 sizeBytes 均与 manifest 不符（manifest 按 CRLF 冻结，当前 Git 跟踪 LF 文件与 4.4.4 逐字节一致；当前大小 4664/9275/38416 vs manifest 4712/9360/38734），且 `[FAIL] missing 待红灯/待执行 status marker`（该旧版回归 B 仍强制静态用例库携带旧状态标记，与 1:N 分离规则冲突）。未修改历史用例或阈值；Sprint 3 回归 B 夹具 rc=0，Sprint 2/3 integration 与 regression-sconnect 夹具均 rc=0。该旧版结果不计入 4.4.5 验收。

## 4.2 客观数据分析（对照基线/阈值）

| 维度 | 关键度量 | 目标 / 基线 | 本 Sprint 实际 | 偏差 / 趋势 | 状态 | 证据路径 |
| --- | --- | --- | --- | --- | --- | --- |
| 代码 | 改动行覆盖率 | ≥75% | 77.05%（1125/1460）；全文件 78.95% | 改动行 +2.05pp 达标；未覆盖集中在 WS 事件总线/编排/共享存储 | 达标（静态扫描未执行） | `reports/sprint4/build-logs/coverage-final.json` |
| 代码 | 1:1 单测 | 100% | Core 314/314、Simulation 132/132 | 0 失败/错误/跳过 | 达标 | `stage4-logs/scope-live.txt` |
| Bug | 遗留 P0/P1 | 0 | 历史 P0 `BUG-ENV-0002` 记录仍 OPEN/BLOCKED（本地阻塞解除仅由 repeat rc=0 佐证）；P1 `BUG-LIVE-005`、`BUG-LIVE-008` 保留观察 | 未清零 | 风险 | `reports/sprint4/defects-sprint4.md` |
| 性能 | P95/MTTR | 手册表 5 | 未执行 | 无数据 | 未执行 | - |
| 流程 | 计划用例通过 | 失败 0 | 80 条记录 79 PASS / 1 FAIL（final-1 `TC-CLSIM-0006` 超时）；历史 37 路径未全量执行 | 失败 1；覆盖不完整 | 风险 | `index-final-{1..4}.json` |
| 流程 | EC1/EC2 | 真实执行、零失败 | EC1 未全量执行；EC2=NO-GO | 无放行证据 | 未通过 | `stage4-logs/scope-live.txt`、本报告 §1 |

偏差因果：
| 偏差项 | 客观影响 | 直接原因（证据指向） | 影响范围 | 关联 BUG/TC |
| --- | --- | --- | --- | --- |
| final-1 单条 FAIL | 计划用例失败数 1 | `POST /api/simulation/tasks` 客户端网络超时 18s，无法判断任务是否受理（`stage4-logs/regression-powsybl-live-final-1-live.txt`；`index-final-1.json`） | 该轮 regression-powsybl rc=1，aggregate rc=1 | `BUG-LIVE-008` / `TC-CLSIM-0006` |
| 旧版回归 B 夹具 rc=1 | 历史夹具不可复用 | manifest 按 CRLF 冻结 + 强制旧状态标记；现行 LF 与 4.4.4 一致（`previous-fixtures.txt`） | 仅历史 Sprint 2 回归 B 夹具 | `BUG-LIVE-005` 无关，见历史台账 |
| 覆盖率未覆盖改动行 | 275/1460 改动行未命中 | WS 事件总线、编排、共享存储、准入等路径依赖单测桩 | 可靠性证据偏弱 | 覆盖率报告 |

## 4.3 主观质量判定与过程改进

- McCall 11 因子：无验收通过率（37 路径未执行）、无 P95/MTTR，**不给加权总分**（避免以局部数据替代全量评分）。可用的局部观察：正确性有 79/80 实机 TC PASS；完整性有同秒登出双节点 401 与租户隔离探针；可测试性有 77.05% 改动行覆盖；可靠性有 Redis 重启幂等重放探针（抽样）。
- 门禁判定：**EC1 未作全量放行；EC2 = NO-GO；不打 4.4.5 发布标签**。
- 缺陷汇总：见 `reports/sprint4/defects-sprint4.md`（最终复测结论：`BUG-LIVE-006` PASS、`BUG-LIVE-007` 复测通过、`BUG-LIVE-005` 保留观察、`BUG-LIVE-008` 新登记保留观察）。
- 风险与行动：
  1. `BUG-LIVE-008` 网络超时根因未定位 → 责任人 dev/tester-* → Sprint 5 → 以单请求超时复测并与服务端受理日志比对；不把未定位超时归因于机器资源。
  2. `BUG-LIVE-005` N-1 轮询超时 → 持续观察并定位 → Sprint 5 → repeat 三轮 + timeout-readback 对照。
  3. 旧版回归 B 夹具与 1:N 分离冲突 → 保留历史不改，新版本按 Test Run 独立记录。
- 过程改进：①final 轮次增加区分“客户端超时/服务端受理”的观测（对应 final-1 偏差）；②覆盖率补齐 WS 事件总线与共享存储未命中改动行（对应 275 行未覆盖）；③EC1 全量脚本按新端口/容器名/镜像适配后再执行，禁止以旧脚本结果外推（对应 EC1 未执行）。

## 课程知识（两点，均附本次实测数字）

1. 等价类与可观测判据：同秒登出以服务端签发 `iat` 秒数判定“同秒”（四次 `login/logout same second by server iat True`），旧令牌双节点 401 SIM-401-001、新令牌双节点 200；首轮误用宿主钟与服务时钟比对已弃用，说明边界用例必须用被测系统内可观测判据而非近似计时（`stage4-logs/logout-live.txt`）。
2. 测试资产 1:N 分离：静态用例库只放规格，执行结果按 `run-<version>-<round>.md` 独立落盘。反例是旧版 Sprint 2 回归 B 仍强制 `待红灯/待执行` 状态标记，导致 `--fixtures-only` rc=1（`previous-fixtures.txt`）；本次未改历史用例，而是以 `index-final-*` + `run-4.4.5-final-*` 承载 80 条执行记录。

---

## 历史版本（2026-12-30 原始记录，原样保留、不改写）

> 以下内容为 2026-12-30 时点记录，其中 EC1 未执行、EC2=NO-GO、20 条用例 3 PASS/15 BLOCKED/2 NOT_EXECUTED 等结论均为历史事实，未改为通过。

# Sprint 4 阶段报告（4.4.5 候选，负责人 鲁瑞特）

编写：scrum-master；数据时点 2026-12-30。

## 4.1 客观数据收集
- 门禁：EC1 未执行（scope.txt：“No complete two-Core installation. EC1 not met.”），无命令、退出码、日志；EC2 未执行。
- 代码：Core 模块测试 265 通过 / 0 失败 rc=0（build-logs/core-final2.txt，含 unit doubles）；Simulation `mvn clean verify` 132 通过 / 0 失败 rc=0（sim-events2.txt）。均为模块测试，非验收用例。覆盖率、静态扫描、复杂度未执行。
- Bug：defects-sprint4.md 共 9 条 = P0×1（BUG-ENV-0002，OPEN/BLOCKED）、P1×7、P2×1；已修复/关闭 8 条，环境阻塞 1 条（BUG-ENV-0002）；BUG-QA-0004 已复核关闭：宿主补跑 reports/sprint4/audit/recheck.json（rc=0，GO，critical/major/duplicates/bad_width_rows 均为 0），已按 60882bb 与三轨提交 a65859d/71e99bd/c14bdd7 逐个比对旧/新 SHA-256 及两份报告，未更改历史 Test Run；台账未记 Severity、Fix Time。
- 性能：P95、压测、CPU/RAM、MTTR 未执行。仅探针时延：单 WebUI 20 请求 0.612s（gateway-probe3 rc=0）；READY 2→3 副本 5763ms、3→2 8ms、冷启 2 副本 1230ms（discovery3 rc=0）。
- 流程：`python script/cluster.py check` rc=0；`run_pipeline.py --sprints 4 --dry-run` rc=0；三轨 topology default 与 n3-final 各 6 项 rc=0；4.4.4 tag 三轨红灯 fixtures rc=0、topology rc=1（预期）。20 条用例实际完整判定（run-4.4.5-topology.md）：3 PASS（TC-CLINT-0003、TC-CLREG-0001、TC-CLSIM-0001）、15 BLOCKED、2 NOT_EXECUTED（TC-CLINT-0001/0002 拓扑子集通过但缺行为证据）。
- 团队：单机串行单 Agent；metrics.json 的回合与费用字段因同一会话重复计费采样不作累计，不给出固定总回合数与费用总额。边界告警：一次目录警告源于 Windows 日志标签冒号导致的非预期路径；另一次 Dev 将 2 个文件误放 src/test/，已移至 core/test 并重新检查通过；记录计数不能代表全部重试。

## 4.2 客观数据分析
| 维度 | 目标 | 实际 | 状态 |
| --- | --- | --- | --- |
| 代码 | 覆盖率≥75%；1:1=100% | 覆盖率未采集；模块测试 265+132 rc=0 | 未执行 |
| Bug | 遗留 Blocker/Critical=0 | 未关闭 P0 1 条；Severity 未记 | 风险 |
| 性能 | 手册表 5 阈值 | 无 P95/MTTR | 未执行 |
| 流程 | EC1 执行、Gap=0 | EC1 未执行；20 条用例 3 PASS / 15 BLOCKED / 2 NOT_EXECUTED | 风险 |
| 团队 | 串行、费用可追溯 | 串行；回合/费用未累计（同一会话重复计费采样）；边界告警已澄清、误放文件已修正 | 风险 |

因果：BUG-ENV-0002 → 全栈需已初始化基础设施、本地 xaccount（未配置）、宿主机资源余量不足 → live 套件与三轮 EC1 未执行。

## 4.3 主观判定
McCall 11 因子：无覆盖率、压测与验收通过率，11 项全部未评估，不赋分值，加权分未评估。
- 正确性/效率：探针佐证 IEEE 14 AC converged=true、iterationCount=3、totalLossMw=13.393272、violationCount=9（kafka3 rc=0）。
- 完整性：无 Core 时网关 503+SIM-503-001 且无上游头（gateway-probe3）。
- 互操作性：同一消费组两实例分区 [0,2]、两 worker 地址，重投返回同一终态响应（7868 字节为结果对象而非响应长度）。
- 其余因子（可靠性、可用性、可维护性、灵活性、可测试性、可移植性、复用性）无对应证据。
- 门禁：EC1 未执行；EC2=NO-GO。
- 改进：①补覆盖率与静态扫描采集；②缺陷台账补 Severity/Fix Time；③提交前跑 turn_guard 防误放文件/越界。

课程知识（实测数字）：
1. 等价类划分：discovery3 sameKey=true → reserved=1、hit=99、unique=1；sameKey=false → reserved=24、unique=24、full=76（限流 76%）。
2. 测试层级不可替代：组件探针（无 Core、Kafka off、单 JVM）非系统测试，live 项记 NOT_EXECUTED；探针仅 20 请求 10/10 分流。
3. 红灯先行：4.4.4 tag 三轨红灯 rc=1 → 4.4.5 rc=0，断言可失败。


# Sprint 2（4.4.3）阶段报告（三级报告体系）

> 模板依据：`templates/交付与度量模板集.md` 第 4 节（三级报告体系：**4.1 客观数据收集 → 4.2 客观数据分析 → 4.3 主观质量判定与过程改进**）。
> 诚实红线：本报告全部数据来自真实命令、退出码与归档日志；未执行项与偏差项均如实披露，无人工签表栏位。

---

## 4.1 客观数据收集（事实与证据，不做评价）

### 4.1.1 报告信息

| 字段 | 内容 |
| --- | --- |
| Sprint / 版本 | Sprint 2 / `4.4.3`（基线起点：`4.4.2` / `rc-4.4.2`） |
| 周期 | 2026-12-23 ~ 2026-12-24 |
| 负责人 | `scrum-master`（统筹收尾） |
| 门禁执行事实 | **Stage 2 TDD 门禁**：已执行，判定 **`GO`**（`reports/sprint2/stage2-tdd-gate.md`，402 条新增 TC / 累计 722 条全局唯一，`Gap=0`，4/4 夹具 exit 0 + 4/4 红灯 exit 1）；**EC1 准入冒烟**：已执行，连续 3 次 **`RC=0`**（`0 FAIL / 0 SKIP`，耗时 **8s / 7s / 8s ≤ 180s**，`reports/sprint2/stage4-logs/ec1-smoke-final-1..3.log`）；**EC2 准出评估**：已执行，判定 **Conditional GO**（详见 4.3.2） |
| 交付清单 | **需求与契约**：`docs/02-requirements/sprint2-backlog.md`（PBI-07~12、60 条 AC）；**代码**：`deliverable/productservices/`（+4,830/-142）、`deliverable/core/`（+3,250/-93）、`deliverable/webconsole/`（+1,189/-28）、`script/deploy/env/{core,simulation-service}.env`（7 开关翻转 + 4 保持 + 50 MB 上传上限）；**测试资产**：`tests/qa-suite/`（+8,685/-220，含 402 条新增 TC、19 个轨道 A 夹具、N-1 40 故障集与 `ec1/smoke.sh` E-1~E-10 升级）；**三镜像**：`sconnect/app:4.4.3`（`sha256:4b681eeee88b...`，5.23 GB）、`sconnect/simulation:4.4.3`（`sha256:6e12316ef272...`，609 MB）、`sconnect/webconsole:4.4.3`（`sha256:dc914d6570c3...`，137 MB）；**报告与基线**：`reports/sprint2/defects-sprint2.md`、`reports/sprint2/Sprint2_阶段报告.md`、`docs/04-baseline/Sprint2_基线与封板报告.md` |

### 4.1.2 原始度量采集表（代码 / Bug / 性能 / 流程 / 团队）

| 维度 | 原始度量项 | 采集命令 / 工具 | 原始值 | 证据路径 | 未执行说明 |
| --- | --- | --- | --- | --- | --- |
| **代码** | 新增/修改业务代码行数（`4.4.2..HEAD`） | `git diff 4.4.2..HEAD --shortstat` | `productservices`: 25 文件 +4,830/-142；`core`: 18 文件 +3,250/-93；`webconsole`: 7 文件 +1,189/-28；`connectivity`: 0 改动（diff 为空） | `git log 4.4.2..HEAD` | — |
| **代码** | 1:1 单元测试与前端构建 | `mvn -o test`（`productservices`/`core`）、`pnpm typecheck && vite build`（`webconsole`） | `productservices`: **108/108 PASS**；`core`: **200/200 PASS**（合计 **308/308 PASS**，0 失败/0 跳过）；`webconsole`: `typecheck` 0 错、`vite build` PASS（2m47s） | `reports/sprint2/build-logs/jacoco-simulation.csv`、Stage 3/4 构建记录 | — |
| **代码** | JaCoCo 覆盖率（`productservices`） | `mvn -o jacoco:report` + CSV 汇总 | 行覆盖 **85.14%**（1,576/1,851）；指令 **85.91%**（7,721/8,987）；分支 **71.46%**（561/785）；方法 **91.94%**（251/273） | `reports/sprint2/build-logs/jacoco-simulation.csv` | `core` 仿真子包独立 JaCoCo CSV、Sonar 重复率/圈复杂度未单跑（已通过 `xcheck-turn` 静态门禁） |
| **代码** | 静态边界与契约 CI | `script/xcheck-turn.ps1`（`contracts.sh` / `scripts.sh` / `naming.sh` / `ec1-fixtures`） | 37 轮次静态 CI 门禁 `contracts/scripts/naming/ec1-fixtures` 全 `exit 0`；`connectivity` 零改动；`simulation` 零 Postgres/Cassandra/Groovy 依赖；`core` 零 PowSyBl 直接依赖 | `reports/sprint2/metrics.json`、`reports/sprint2/stage4-logs/track-a-flags-final.log` | — |
| **Bug** | 新增/修复/遗留分布与 Fix Time | 缺陷台账汇总 | 新增产品/部署缺陷 **5** 条（`BUG-SIM-0009`~`0013`）；已修复复验关闭 **4** 条（Critical 1、Major 3）；遗留 **1** 条 Minor/P2（`BUG-SIM-0013`）；Blocker = **0**、Critical 遗留 = **0**；已修复 4 条平均 Fix Time = **0.16 h**（最大 0.23 h） | `reports/sprint2/defects-sprint2.md` | 缺陷逃逸率待 Sprint 3 回归闭环后统计 |
| **性能** | N-1 40 故障 P95、单故障增量、基础潮流 P95 | 轨道 C `C-S2-2`（n=20 实采） | Round 1: N-1 P95 = **4.822 s**，单故障增量 = **114.05 ms**，Base LF P95 = **0.260 s**；Round 2: N-1 P95 = **5.552 s**，单故障增量 = **108.17 ms**，Base LF P95 = **1.225 s** | `reports/sprint2/stage4-logs/track-c-round1.log`、`track-c-final.log` | — |
| **性能** | 核心查询 API P95（n=20） | 轨道 A `A-S2-17` | 内置模型列表 P95 = **17.4 ms**；任务检索列表 P95 = **16.8 ms**；EngineInfo P95 = **5.2 ms** | `reports/sprint2/stage4-logs/track-a-perf.log` | 并发排队与 429 限流（`SC_SIM_RATE_LIMIT_ENABLED=true`）、HA 强杀 MTTR 属 Sprint 3（`4.4.4` PBI-14/15），本 Sprint 未执行 |
| **性能** | 容器内存/CPU 峰值 | `docker stats --no-stream`（21 容器全栈运行中采样） | `simulation-service`: **363.1 MiB / 1.5 GiB（23.64%）**，CPU 0.47%；`core`: **1.792 GiB / 2 GiB（89.58%）**；`webconsole`: **17.11 MiB / 192 MiB（8.91%）**；`edge`: **1.158 GiB / 1.25 GiB（92.63%）** | `reports/sprint2/stage4-logs/docker-stats-final.log` | — |
| **流程** | EC1 冒烟与三轨实测 | `ec1/smoke.sh` × 3 + 轨道 A/B/C 脚本 | EC1 连续 3 次 **`RC=0`**（`0 FAIL / 0 SKIP`，8s/7s/8s）；轨道 A `A-S2-1`(11/11)、`A-S2-2`(9/9)、`A-S2-3`(4/4)、`A-S2-13`(10/10)、`A-S2-15`(11/11)、`A-S2-17`(3/3) 全绿；轨道 B `scenarios.py alarm` `exit 0`、`sconnect-edge-1` `200 UP` + `sconnect_edge` 95 表含 `public.queue`；轨道 C `C-S2-1`(9/9)、`C-S2-3`(10/10)、SLD/NAD 零 XSS 10/10 + 双跑 SHA-256 一致、§8.4 严重度 175/175 一致 | `reports/sprint2/stage4-logs/` 全量归档（16 份日志） | 双租户跨租户自动化（`admin@sconnect.org` 凭据对接）、Windows 宿主机双平台 SVG 结构比对、轨道 A `A-S2-4/6/7/8/10/11` 脚本入参补齐未全绿，详见 4.2.2 |
| **流程** | 用例规模与追溯覆盖 | `reports/sprint2/audit/stage2-tdd-audit.py` | 本 Sprint 新增 **402** 条 7 列标准 TC（A 297 / B 57 / C 48），累计 **722** 条全局唯一（0 重号），`UC × TC` `Gap = 0`；6/6 PBI（PBI-07~12）均已完成纵向切片合并 | `reports/sprint2/stage2-tdd-gate.md`、`docs/02-requirements/sprint2-backlog.md` | — |
| **团队** | Hermes Agent 轮次与 Token/费用 | `reports/sprint2/metrics.json`（37 条审计记录） | 串行单角色隔离执行（同角色热容器复用 + 切换即销毁）；共 **37** 轮次（`ba` 1、`dev` 21、`tester-int` 5、`tester-reg-a` 5、`tester-reg-b` 3、`scrum-master` 2）；Token：`input=3,120,547`、`output=1,080,468`、`cache_read=64,180,864`；累计估算费用 **USD 1.308905** | `reports/sprint2/metrics.json` | 后期 Stage 4 局部快速修复与 Stage 5 收尾由主控 Agent 直接执行，未产生额外 Hermes Flash 费用 |

---

## 4.2 客观数据分析（基线/阈值对比，定位偏差）

### 4.2.1 五维度量对比分析表

| 维度 | 关键度量 | 目标 / 基线 | 本 Sprint 实际 | 偏差 / 趋势（数据事实） | 状态（达标/风险/未执行） | 证据路径 |
| --- | --- | --- | --- | --- | --- | --- |
| **代码** | `productservices` 覆盖率、单测通过率、边界隔离 | 覆盖率 ≥75%（Sprint 2 目标 ≥80%）；1:1 单测 100%；`connectivity` 零修改 | 行覆盖 **85.14%** / 指令 **85.91%**；单测 **308/308（100%）**；`connectivity` diff = 0 | 较 Sprint 1（行 83.27%、单测 163 个）行覆盖 **+1.87 pct**、单测 **+145 个（+89.0%）** | **达标** | `reports/sprint2/build-logs/jacoco-simulation.csv` |
| **Bug** | 遗留缺陷级别、修复闭环率 | 遗留 Blocker = 0、Critical = 0 | 5 项缺陷关闭 4 项（80%）；Blocker = **0**、Critical 遗留 = **0**、遗留 Minor = **1**（`BUG-SIM-0013`） | 4/4 高优先级缺陷（含 1 条 Critical 竞态与 Sprint 1 挂账 #2 `edge`）全部在 Stage 4 内复验清零 | **达标** | `reports/sprint2/defects-sprint2.md` |
| **性能** | N-1 40 故障 P95、单故障增量、API P95、容器内存 | N-1 P95 ≤8s；单故障 ≤150ms；API P95 ≤800ms；`simulation` ≤1.5 GiB | N-1 P95 = **4.822–5.552 s**；单故障 = **108.17–114.05 ms**；API P95 = **5.2–17.4 ms**；`simulation` = **363.1 MiB（23.64%）** | N-1 P95 低于阈值 **30.6%–39.7%**；`VariantManager` 复用收益显著；`core`(89.6%) 与 `edge`(92.6%) 内存水位偏高需关注 | **达标（内存水位轻度关注）** | `reports/sprint2/stage4-logs/track-c-final.log`、`track-a-perf.log`、`docker-stats-final.log` |
| **流程** | EC1 连续 3 次、UC×TC Gap、PBI 完成率 | EC1 3/3 `RC=0` 且 ≤180s；Gap = 0；6/6 PBI 完成 | EC1 **3/3 `RC=0`**（`0 FAIL / 0 SKIP`，**8s / 7s / 8s**）；Gap = **0**；PBI **6/6（100%）** | EC1 较 Sprint 1（23s/18s/18s）在新增 E-3~E-9 7 项强断言下仍缩至 **7–8s**；但轨道 A/B/C 部分自动化子组仍有脚本入参/环境口径偏差（见 4.2.2） | **达标（带脚本挂账）** | `reports/sprint2/stage4-logs/ec1-smoke-final-1..3.log`、`stage2-tdd-gate.md` |
| **团队** | 串行隔离、容器启动开销、Token/费用可追溯 | 单角色容器隔离；费用与变更全记录 | 37 轮次 100% 串行隔离；引入同角色热容器复用后同角色连续轮次冷启动由 ~150s 降至 **0s**；总费用 **USD 1.308905** | 相比每轮重建容器显著降低等待耗时；Windows CRLF 换行与 Maven `-am` 误全编曾造成局部返工 | **达标** | `reports/sprint2/metrics.json` |

### 4.2.2 关键偏差因果分析

| 偏差项 | 客观影响（度量/用例/缺陷） | 直接原因（证据指向） | 影响范围 | 关联 BUG / TC |
| --- | --- | --- | --- | --- |
| N-1 空/重复故障集错误码偏细化 | 轨道 A `A-S2-5` 3 项断言返回 `400 SIM-400-001`（预期 `400 SIM-400-005`） | `SimulationParameterValidator` 仅对不存在设备抛 `SIM-400-005`，结构空集/重号复用了 `SIM-400-001` | 仅错误码子项语义，HTTP 400 拦截正常 | `BUG-SIM-0013` / `TC-SIMINT-312..325` |
| `IEEE_30 AC` 逐支路无功与 Sprint 0 快照偏差 | 轨道 C `C-S2-4` 报 16 条支路 `qFromMvar/qToMvar` 超 `1e-4`（`IEEE_30 DC` 0 偏差、`IEEE_14 AC` 0 偏差） | 承接 Sprint 1 挂账 #1：Sprint 0 冻结快照与 `tolerance=1e-6` 求解器配置口径未重建统一 | 仅影响 `IEEE_30 AC` 无功基线比对 | Sprint 1 挂账 #1 / `TC-REGB-060..066` |
| 轨道 A `A-S2-4/6/7/8/10/11` 与轨道 B `B-S2-1/2/5` 脚本口径差异 | 部分自动化子组在容器/宿主机单跑时出现脚本级 FAIL（如 `submit_task` 漏传 `"mode":"AC"`、子 shell `$CODE` 未外传、宿主机无 `psql`、双租户 `admin@sconnect.org` 凭据差异） | Stage 2 测试先行脚本与 Stage 3 冻结契约细节（如 `mode` 必填、`GridModelResponse.id`、`pageSize`）在首轮集成时存在局部契约偏差；同等功能链路已在 EC1（3/3 0 FAIL）与 `C-S2-1/3` 中独立实测通过 | 仅影响部分回归脚本自动化全绿率，无阻塞级产品缺陷 | `track-a-final.log`、`track-b-final.log` |
| `C-S2-2` 累计解析计数器与 `C-S2-6` Windows SVG 存档 | `C-S2-2` 报 `simulation.model.parse=23.0`（预期 1）；`C-S2-6` 缺 Windows 宿主机 SVG 对比目录 | `simulation.model.parse` 为进程级 Micrometer 累计 Counter（20 次 N-1 压测 + 前置 3 次 = 23，恰恰证明单次 40 故障 N-1 仅解析 1 次而非 41 次）；本次仅在 Linux 容器内执行了 SLD/NAD 零 XSS 与双跑 SHA-256 校验 | 度量口径解释与跨平台比对补齐 | `track-c-final.log` / `TC-REGB-056, 078` |
| `core`（89.6%）与 `edge`（92.6%）内存水位 | `docker stats` 显示接近各自容器限额（2 GiB / 1.25 GiB） | 21 容器全栈运行高强度压测后 JVM 堆占用接近 `-XX:MaxRAMPercentage=75` + 元空间开销 | 暂未 OOM，但 Sprint 3 并发/HA 压测需重点观测 | `docker-stats-final.log` |

---

## 4.3 主观质量判定与过程改进（判断与行动）

### 4.3.1 McCall 11 因子打分表（1–5 分，加权平均保留 2 位小数）

| # | 因子 | 观察点 / 度量依据 | 权重 | 评分（1–5） | 证据与改进项 |
| --- | --- | --- | --- | --- | --- |
| 1 | 正确性 Correctness | 6/6 PBI 落地、EC1 3/3 零失败零跳过、308/308 单测通过、175/175 越限分级一致；遗留 1 条 Minor `BUG-SIM-0013` | 0.15 | 4.2 | `ec1-smoke-final-1..3.log`、`track-c-final.log`；Sprint 3 补齐 `SIM-400-005` 细分 |
| 2 | 可靠性 Reliability | `BUG-SIM-0010` 告警竞态清零、孤岛/不收敛不中断扫描、`sconnect-edge-1` 恢复 `200 UP`、60s 超时与取消状态机完备；HA/MTTR 待 Sprint 3 | 0.12 | 4.3 | `ec1-smoke-final-1..3.log`、`edge-verify-final.log`；Sprint 3 验证双副本 HA 与强杀恢复 |
| 3 | 效率 Efficiency | N-1 40 故障 P95 = 4.82–5.55s（≤8s）、单故障 108ms（≤150ms）、API P95 5.2–17.4ms（≤800ms）、`simulation` 内存 23.6% | 0.12 | 4.7 | `track-c-final.log`、`track-a-perf.log`、`docker-stats-final.log` |
| 4 | 完整性 Integrity | XXE 9/9 拦截、20MB+1/P4 4/4 拦截、SLD/NAD 服务端 4 类零 XSS + 前端 DOMPurify、RBAC 403/401 完备 | 0.10 | 4.6 | `track-a-final.log`（`A-S2-2`、`A-S2-3`、`A-S2-9`）；Sprint 3 补全第二租户自动跨租户复测 |
| 5 | 可用性 Usability | 前端完成上传/工况调整/N-1/SLD+NAD/ECharts/取消与本地 JSON+SVG 导出，`typecheck` 0 错、`vite build` PASS | 0.06 | 4.2 | Slice 3 构建记录、`webconsole:4.4.3` 200 可达；Sprint 3 可补前端浏览器 E2E 截图 |
| 6 | 可维护性 Maintainability | 严格模块与写权限边界、`connectivity` 零改动、`core` 零 PowSyBl、`simulation` 零 DB/Groovy、全量 `--no-ff` 分支留痕 | 0.10 | 4.3 | `metrics.json`、`git log 4.4.2..HEAD`；Sprint 3 纳入 Sonar/圈复杂度扫描 |
| 7 | 灵活性 Flexibility | 3 种电网格式（XIIDM/IEEE_CDF/MATPOWER）实测上传通过，11 项 `SC_SIM_*` 开关 11/11 精确生效，`ALERT_STUB` 平滑切换 | 0.05 | 4.5 | `track-a-final.log`（`A-S2-1`）、`track-a-flags-final.log`（`A-S2-15`） |
| 8 | 可测试性 Testability | 722 条全局唯一 TC（Gap=0）、308/308 单测、JaCoCo 行 85.14% / 方法 91.94%、4/4 红灯先行归档 | 0.10 | 4.4 | `jacoco-simulation.csv`、`stage2-tdd-gate.md`、`red-light/`；Sprint 3 对齐测试脚本与 OpenAPI 细节 |
| 9 | 可移植性 Portability | Linux 无头字体（DejaVu）容器内验证、21 容器 Compose 全绿无 `:latest`；`sconnect_edge` 建表待纳入 `xinfra.sh seed` | 0.05 | 4.2 | `docker-stats-final.log`、`edge-verify-final.log`；Sprint 3 补 Windows 宿主机 SVG 对照 |
| 10 | 复用性 Reusability | `VariantManager` 单次解析复用实测达标、复用 SConnect 原生 `Alarm` 与 `PayloadSizeFilter`、测试夹具与基线脚本跨迭代复用 | 0.08 | 4.6 | `track-c-final.log`（`C-S2-2`）、`ec1-smoke-final-1..3.log` |
| 11 | 互操作性 Interoperability | OpenAPI/AsyncAPI 契约 CI 0 失败、Kafka 任务/结果/取消闭环、3 种行业电网格式互通、真实平台告警链路零串扰 | 0.07 | 4.4 | `engine-probe-final.log`、`track-b-final.log`（`scenarios.py alarm exit 0`） |

> **McCall 11 因子加权平均分**：`0.15×4.2 + 0.12×4.3 + 0.12×4.7 + 0.10×4.6 + 0.06×4.2 + 0.10×4.3 + 0.05×4.5 + 0.10×4.4 + 0.05×4.2 + 0.08×4.6 + 0.07×4.4` = **`4.40`**（较 Sprint 1 `4.09` 提升 **+0.31**）。

### 4.3.2 门禁、缺陷与下阶段行动

| 项 | 内容 |
| --- | --- |
| 门禁判定 | **EC1：PASS**（`bash tests/qa-suite/ec1/smoke.sh` 连续 3 次 `RC=0`，`0 FAIL / 0 SKIP`，耗时 8s / 7s / 8s ≤ 180s，`reports/sprint2/stage4-logs/ec1-smoke-final-1..3.log`）；**EC2：Conditional GO（允许封板 `rc-4.4.3` / `4.4.3`）**——6/6 PBI 交付、308/308 单测与 85.14% 行覆盖达标、N-1 与 API P95 全部优于阈值、遗留 Blocker=0 / Critical=0；剩余 1 条 Minor（`BUG-SIM-0013`）及若干脚本/环境对齐项以明确挂账单交接 Sprint 3 |
| 缺陷汇总 | 新增 5 条、已关闭 4 条（Critical 1：`BUG-SIM-0010`；Major 3：`BUG-SIM-0009`、`BUG-SIM-0011`、`BUG-SIM-0012`）、遗留 1 条（Minor 1：`BUG-SIM-0013`），详见 `reports/sprint2/defects-sprint2.md` |
| 风险与行动 | 1) **`BUG-SIM-0013` 细分错误码未对齐** → `dev` → Sprint 3 Slice 1 → 轨道 A `A-S2-5` 5/5 PASS；2) **`sconnect_edge` 建表依赖手工执行 DDL** → `dev` → Sprint 3 Slice 1 → 纳入 `script/xinfra.sh seed` 并在干净卷验证 `xcontainers up`；3) **`core`(89.6%) / `edge`(92.6%) 内存偏高** → `dev` + `tester-int` → Sprint 3 并发/HA 压测 → `docker stats` 压测全程零 OOM；4) **轨道 A/B/C 脚本局部口径偏差与 `IEEE_30 AC` 1e-6 基线快照** → `tester-int` / `tester-reg-a` / `tester-reg-b` → Sprint 3 Stage 2 → 三轨全组 `exit 0` |
| 过程改进 | 1) **契约字段自动校验前置（对应 4.2.2 脚本偏差）**：Stage 2 测试先行脚本的 DTO 字段与必选参数（如 `GridModelResponse.id`、`mode:"AC"`、`/api/alarms?pageSize`）在 TDD 门禁自动比对 `openapi-simulation.v1.json`，避免 Stage 4 返工；2) **Windows/Linux 统一纯 LF 与容器内 QA 执行（对应 4.2.1 团队偏差）**：在 `.gitattributes` 锁定 `tests/qa-suite/**/*.sh` 与 `fixtures-sprint2/*` 为 `eol=lf`，QA 统一在 `sconnect_net` 内运行，彻底杜绝 CRLF 脏文件与宿主机 `curl`/`psql` 缺失；3) **精准增量构建与热容器复用（对应 4.2.1 效率）**：保持同角色热容器复用，单模块热修使用 `mvn -pl <module>` 避免无谓 `-am` 全量重编 |

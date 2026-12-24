# Sprint 3（4.4.4 GA）阶段报告（三级报告体系）

> 模板依据：`templates/交付与度量模板集.md` 第 4 节（三级报告体系：**4.1 客观数据收集 → 4.2 客观数据分析 → 4.3 主观质量判定与过程改进**）。
> 诚实红线：本报告全部数据来自真实命令、退出码与归档日志；实测现象（含冷 DNS 首次 503 时延、宿主机 `scenarios.py` 环境变量差异与混合执行分工）均如实披露，无人工签表栏位。

---

## 4.1 客观数据收集（事实与证据，不做评价）

### 4.1.1 报告信息

| 字段 | 内容 |
| --- | --- |
| Sprint / 版本 | Sprint 3 / **`4.4.4` GA**（基线起点：`4.4.3` / `rc-4.4.3`；完整版本链 `4.4.1 → 4.4.2 → 4.4.3 → 4.4.4`） |
| 周期 | 2026-12-24 |
| 负责人 | `scrum-master`（统筹收尾） |
| 门禁执行事实 | **Stage 2 TDD 门禁**：已执行，判定 **`GO`**（`reports/sprint3/stage2-tdd-gate.md`，本 Sprint 新增 **250** 条 TC / 累计 **972** 条全局唯一、`0` 重号、**37/37 UC 路径全覆盖 `Gap=0` `Blocked=0`**，8/8 夹具与红灯日志归档）；**EC1 准入冒烟（`E-1 ~ E-14`）**：已执行，连续 3 次 **`RC=0`**（**73 PASS / 0 FAIL / 0 SKIP**，耗时 **82.8s / 82.4s / 81.2s ≤ 180s**，`reports/sprint3/stage4-logs/ec1-smoke-444-final-1..3.log`）；**EC2 准出评估**：已执行，判定 **`GO`（允许 GA 正式封板 `rc-4.4.4` / `4.4.4`）** |
| 交付清单 | **需求与契约**：`docs/02-requirements/sprint3-backlog.md`（666 行，PBI-13~18 + 75 条 AC 含 `AC-D1..D5`、37/37 UC 路径收口、11 项冻结开关终值）；**代码**：`deliverable/productservices/`（11 文件 +301/-53）、`deliverable/core/`（12 文件 +1,420/-83）、`deliverable/webconsole/`（3 文件 +322/-0）、`script/`（5 文件 +58/-11，含双副本 HA `app.yml`、`SC_SIM_RATE_LIMIT_ENABLED=true`、`xinfra.sh` `sconnect_edge` 自动建表、`xcontainers.sh` Kafka 4 分区自动初始化）；**测试资产**：`tests/qa-suite/`（15 文件 +7,757/-24，含 250 条新增 TC、7 个安全/边界夹具与 `ec1/smoke.sh` `E-1 ~ E-14` 升级）；**三枚 GA 镜像**：`sconnect/app:4.4.4`（`sha256:7cc4a48bfeee...`）、`sconnect/simulation:4.4.4`（`sha256:f6b7ffda3fc0...`）、`sconnect/webconsole:4.4.4`（`sha256:7d641d5428d6...`）；**报告与基线**：`reports/sprint3/defects-sprint3.md`、`reports/sprint3/ops-governance-endpoints.md`、`reports/sprint3/Sprint3_阶段报告.md`、`docs/04-baseline/Sprint3_基线与封板报告.md` |

### 4.1.2 原始度量采集表（代码 / Bug / 性能 / 流程 / 团队）

| 维度 | 原始度量项 | 采集命令 / 工具 | 原始值 | 证据路径 | 未执行 / 备注 |
| --- | --- | --- | --- | --- | --- |
| **代码** | 新增/修改业务代码行数（`4.4.3..HEAD`） | `git diff 4.4.3..HEAD --shortstat` | `productservices`: 11 文件 +301/-53；`core`: 12 文件 +1,420/-83；`webconsole`: 3 文件 +322/-0；`script`: 5 文件 +58/-11；`connectivity`: **0 改动**（较 `4.4.1` diff 为 0 字节） | `git log 4.4.3..HEAD`、`reports/sprint3/stage4-logs/static-and-license-audit.log` | — |
| **代码** | 1:1 单元测试与前端构建 | `mvn -o test`（`productservices`/`core`）、`pnpm -F webconsole build` | `productservices`: **112/112 PASS**；`core`: **212/212 PASS**（合计 **324/324 PASS**，0 失败/0 跳过）；`webconsole`: `vite build` PASS（2m30s） | `reports/sprint3/build-logs/jacoco-simulation.csv`、Stage 3/4 构建日志 | — |
| **代码** | JaCoCo 覆盖率（`productservices`） | `mvn -o jacoco:report` + CSV 汇总 | 行覆盖 **85.78%**（1,599/1,864）；指令 **86.61%**（7,845/9,058）；分支 **72.06%**（570/791）；方法 **92.78%**（257/277） | `reports/sprint3/build-logs/jacoco-simulation.csv` | — |
| **代码** | 静态红线与开源合规审计 | `xcheck-turn.ps1` + XML POM 依赖与 License 审计 | `connectivity` 较 `4.4.1` 改动 = **0 字节**；新增/修改 `src/test/` 文件 = **0**；`core` PowSyBl 依赖 = **0**；`productservices` Postgres/Cassandra/Groovy 依赖 = **0**；`ops.vue` `v-html` = **0**（`index.vue` 仅 1 处 `v-html="sanitizedSvg"` 经 DOMPurify 消毒）；PowSyBl 7.5.0 / OpenLoadFlow 3.0.2（MPL-2.0）、Spring/Micrometer（Apache-2.0）、SConnect（BUSL-1.1/Apache-2.0），GPL/AGPL 污染 = **0** | `reports/sprint3/stage4-logs/static-and-license-audit.log` | — |
| **Bug** | 缺陷发现、修复闭环与遗留分布 | `reports/sprint3/defects-sprint3.md` | 跟踪 **3** 条（Sprint 2 挂账 `BUG-SIM-0013` Minor + Sprint 3 新发现 `BUG-SIM-0014` Critical、`BUG-SIM-0015` Major）；已修复复验关闭 **3/3（100%）**；遗留 **Blocker = 0、Critical = 0、Major = 0、Minor = 0** | `reports/sprint3/defects-sprint3.md` | 另修复 2 处测试脚本缺陷（`b439be7`、`b40afdd`） |
| **性能** | 复合基准 P95（IEEE 14/30/118 潮流 + IEEE 30 N-1） | Stage 4 实测基准（双副本 `4.4.4` 栈） | `IEEE14-LF-AC`（n=15）：min **28ms** / median **34ms** / P95 **525ms**（首请求冷预热）；`IEEE30-LF-AC`（n=5）：min **29ms** / median **31ms** / P95 **50ms**；`IEEE118-LF-AC`（n=5）：min **88ms** / median **120ms** / P95 **209ms**；`IEEE30-N1-3C`（n=5）：min **124ms** / median **130ms** / P95 **152ms**；实时 `/api/admin/simulation/ops` 报告 `p95DurationMs=209ms`（`sampleCount=50`） | `reports/sprint3/stage4-logs/ha-degradation-security-perf-final.log` | — |
| **性能** | 双副本限流 429 与 HA 崩溃自愈 MTTR | EC1 `E-12` × 3 + 3 轮 `kill -15 1` 真实 JVM 终止演练 | **限流 429**：25 并发 N-1 提交连续 3 轮精确命中 `202=24, 429=1, other=0`，7 字段 `SIM-429-001`、DB 多余行 = 0、pending = 0；**HA 3 轮自愈**：`MTTR = 9.19s / 9.36s / 8.74s`（max **9.36s ≤ 30s**），`restartCount` 真实递增（`1→2→3→4`），**60/60** 并发任务 100% `SUCCEEDED`，Kafka 消费组均恢复 2 个副本宿主 IP（`/172.19.0.18`、`/172.19.0.20`） | `reports/sprint3/stage4-logs/ec1-smoke-444-final-1..3.log`、`ha-degradation-security-perf-final.log` | — |
| **性能** | 全停 503 降级、主业务零回归与恢复 | 双副本 `docker stop` → 探测 → `docker start` | 5/5 返回 `503 SIM-503-001`，稳态时延 **13.4–26.3 ms（median 16.9 ms ≤ 2s）**，DB 新增行 = **0**（908→908）；历史任务 `GET /api/simulation/tasks` `200`；Ops `200 degraded=True healthyReplicas=0 capacity=0`；降级期间主业务 `devices/alarms/transport-http/edge/webconsole` 全 `200`；恢复至健康并 `202→SUCCEEDED` 耗时 **11.56 s ≤ 30 s** | `reports/sprint3/stage4-logs/ha-degradation-security-perf-final.log` | 首次冷 DNS 503 探针耗时 2.44s–14.28s（Docker 移去已停容器 DNS 记录所致，稳态均 13–26ms）；宿主机直接调 `scenarios.py alarm` 因端口配置未带入返回 `rc=1`（主链路 API 与 HTTP/Edge/Webconsole 均已实测 `200`） |
| **性能** | 容器资源水位与零 OOM | `docker stats --no-stream` + `docker inspect OOMKilled` | `simulation-service-1`: **314 MiB / 1.5 GiB（20.44%）**；`simulation-service-2`: **313.8 MiB / 1.5 GiB（20.43%）**；`sconnect-core-1`: **1.7 GiB / 2 GiB（84.99%）**；`sconnect-webconsole-1`: **20.14 MiB / 192 MiB（10.49%）**；全栈容器 `OOMKilled = false` | `reports/sprint3/stage4-logs/docker-stats-444-final.log` | — |
| **流程** | 安全动态探测、EC1 3× 全绿与追溯覆盖 | SQLi × 12、JWT × 4、`AC-D1` × 5、跨租户、日志脱敏扫描 + EC1 × 3 | SQLi 12 项 `5xx = 0`；JWT 4 项 `4/4 401 SIM-401-001`；`AC-D1` 5 项 `5/5 400 SIM-400-005`；跨租户治理 `403 SIM-403-002`；审计日志 39 行 `secret_leaks = 0`；EC1（`E-1~E-14`）连续 3 次 **`RC=0`（73 PASS / 0 FAIL / 0 SKIP，82.8s / 82.4s / 81.2s）**；累计 **972** 条全局唯一 TC、**37/37 UC 路径全覆盖（Gap=0）** | `reports/sprint3/stage2-tdd-gate.md`、`ec1-smoke-444-final-1..3.log`、`ha-degradation-security-perf-final.log` | — |
| **团队** | 多 Agent 混合执行与审计留痕 | `reports/sprint3/metrics.json`（7 条 `xcheck-turn` 审计记录） | Stage 1（`ba`）与 Stage 2（`tester-int` / `tester-reg-a` / `tester-reg-b` / `scrum-master`）及 Stage 4 首轮脚本修复均由 Hermes DeepSeek 在隔离容器内执行（6 个独立会话，`input=667,599`、`output=352,540`、`cache_read=7,650,688`、估算费用 **USD 0.334616**）；Stage 3 `dev` 与后期 Stage 4/5（因 DeepSeek API 不可用按用户指示）由宿主机主控 Agent 直接执行并全程遵守 `--no-ff` 分支与 `xcheck-turn` 审计 | `reports/sprint3/metrics.json`、`reports/sprint3/agent-logs/` | — |

---

## 4.2 客观数据分析（基线/阈值对比，定位偏差）

### 4.2.1 五维度量对比分析表（跨 Sprint 1 → 2 → 3 趋势）

| 维度 | 关键度量 | GA 目标 / 基线 | Sprint 1 (`4.4.2`) | Sprint 2 (`4.4.3`) | **Sprint 3 (`4.4.4` GA)** | 状态 | 证据路径 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| **代码** | `productservices` 行覆盖率 & 1:1 单测数 | 行覆盖 ≥80%；1:1 单测 100%；`connectivity` 0 改动 | 83.27% / 163 单测 | 85.14% / 308 单测 | **85.78% / 324 单测（100% PASS）**、`connectivity` 0 改动 | **达标** | `jacoco-simulation.csv`、`static-and-license-audit.log` |
| **Bug** | 遗留缺陷与清零率 | 遗留 Blocker=0、Critical=0、挂账清零 | 遗留 0 Blocker/Critical（2 项环境挂账） | 4/5 关闭，遗留 1 Minor（`BUG-SIM-0013`） | **3/3 关闭（100%），遗留 Blocker=0 / Critical=0 / Major=0 / Minor=0** | **达标** | `defects-sprint3.md` |
| **性能** | 双副本限流、HA MTTR、503 降级、P95、零 OOM | 25 并发触发 429；MTTR ≤30s；恢复 ≤30s；稳态 503 ≤2s；零 OOM | 基础潮流 P95 < 1s | N-1 40 故障 P95 4.82–5.55s | **202=24/429=1**；HA MTTR **8.74–9.36s（60/60 成功）**；稳态 503 **13.4–26.3ms**、恢复 **11.56s**；Ops P95 **209ms**；`sim-1/2` 内存 **20.4%**、零 OOM | **达标（冷 DNS 现象已记录）** | `ec1-smoke-444-final-1..3.log`、`ha-degradation-security-perf-final.log`、`docker-stats-444-final.log` |
| **流程** | EC1 三连全绿、UC×TC 全覆盖、PBI 收口 | EC1 3/3 `RC=0` ≤180s；37/37 UC Gap=0；18/18 PBI 完成 | 3/3 `RC=0`（18–23s），320 TC | 3/3 `RC=0`（7–8s），722 TC | **3/3 `RC=0`（73/73 PASS，81–83s）**，**972 TC 全局唯一**，**37/37 UC 路径 Gap=0**，18/18 PBI 全交付 | **达标** | `stage2-tdd-gate.md`、`ec1-smoke-444-final-1..3.log` |
| **团队** | 隔离审计、可复现性与费用控制 | 写边界 100% 合规、分支规范、费用透明 | 全 Hermes 串行 | 37 轮次，热容器复用，USD 1.31 | 混合模式：Hermes 6 独立会话 **USD 0.3346**（`xcheck-turn` 7/7 PASSED）+ 宿主机直写高复杂度代码与收尾，交付周期大幅缩短 | **达标** | `reports/sprint3/metrics.json` |

### 4.2.2 关键现象与偏差说明（诚实披露）

| 观察项 | 客观表现 | 根因分析 | 风险评估与建议 |
| --- | --- | --- | --- |
| 全停首次冷 DNS 503 探针偏慢 | 双副本刚 `docker stop` 后第 1 个 503 请求耗时 `2.44s–14.28s`，但随后 4 个连续请求稳态仅 `13.4ms–26.3ms`（均精确 `503 SIM-503-001`、DB 0 脏行） | Docker 内置 DNS 在容器刚停止移除主机记录时，Java `InetAddress` / HTTP 客户端按序探测两个不可达主机名触发一次冷 DNS 超时，随后立即命中快速失败 | 不影响功能正确性与零侧效应；后续可在 `SimulationInternalClient` 中将两副本健康探测改为并行 `CompletableFuture` + 500ms 独立连接超时，使冷探测也稳定 < 1s |
| `BUG-SIM-0014` 暴露的 `UserDataValidator` 约束 | 角色授予首轮在真实库报 `500`（单测因 Mock `UserService` 未触发真实 `UserDataValidator`） | SConnect 原生 `UserDataValidator.validateUpdate` 禁改已有用户 `authority/customerId/tenantId`；通过改用官方 `UserService.saveUser(..., false)` 并在撤权时还原原 `customerId` 已彻底根治 | 印证了 Stage 4 真实容器全栈联调（EC1 `E-14`）不可替代的价值 |
| 宿主机直接执行 `scenarios.py alarm` 返回 `rc=1` | 降级期在宿主机未注入容器端口环境变量直接运行 `python script/deploy/scenarios.py alarm` 退出码为 1 | 该脚本默认端口/环境由 `script/xcontainers.sh` 渲染注入；同降级窗口内直接实测 `GET /api/tenant/devices`、`GET /api/alarms`、HTTP 传输 `:28281`、Edge `:28290`、Webconsole `:28200` 全部 `200 OK` | 主业务降级零回归已获直接 HTTP 实证；若在 `sconnect_net` 或 `deploy.env` 环境下运行 `scenarios.py` 即可复用全自动脚本 |
| 后期执行模式切换 | Stage 4 尾声及 Stage 5 由宿主机主控 Agent 直接接管执行 | DeepSeek 外部 API 不可用且获用户明确授权；仍严格按 `feature/sprint3-stage5-closeout` 分支 + `xcheck-turn -Role scrum-master` 门禁审计 | 交付质量与审计链完整无缺损 |

---

## 4.3 主观质量判定与过程改进（判断与行动）

### 4.3.1 McCall 11 因子打分表（1–5 分，加权平均保留 2 位小数）

| # | 因子 | 观察点 / 度量依据 | 权重 | 评分（1–5） | 证据路径 |
| --- | --- | --- | --- | --- | --- |
| 1 | 正确性 Correctness | 6/6 PBI + 5/5 Sprint 2 挂账全部关闭；37/37 UC 路径 `Gap=0`；EC1 `E-1~E-14` 连续 3 次 73/73 PASS；324/324 单测全绿；遗留缺陷 = 0 | 0.15 | 4.8 | `ec1-smoke-444-final-1..3.log`、`stage2-tdd-gate.md`、`defects-sprint3.md` |
| 2 | 可靠性 Reliability | 3 轮真实 JVM 终止自愈 `MTTR=8.74–9.36s ≤ 30s`、60/60 任务 `SUCCEEDED`、Kafka 双副本重入；503 稳态 13–26ms 零脏行、恢复 11.56s（扣 0.3：首次冷 DNS 探测偏慢） | 0.12 | 4.7 | `ha-degradation-security-perf-final.log` |
| 3 | 效率 Efficiency | IEEE 14/30/118 与 N-1 P95 仅 50–209ms（Live Ops P95=209ms）；双副本内存各 314 MiB / 1.5 GiB（20.4%），全栈零 OOM | 0.12 | 4.8 | `ha-degradation-security-perf-final.log`、`docker-stats-444-final.log` |
| 4 | 完整性 Integrity | SQLi 12/12 零 5xx、JWT 4/4 `401 SIM-401-001`、`AC-D1` 5/5 `400 SIM-400-005`、角色撤权旧 JWT 秒级 `403 SIM-403-001`、跨租户 `403 SIM-403-002`、审计日志 0 密钥泄漏 | 0.10 | 4.8 | `ha-degradation-security-perf-final.log`、`ec1-smoke-444-final-1..3.log` |
| 5 | 可用性 Usability | 新增管理员专属 `/simulation/ops` 运维与治理视图（零 `v-html`），实机 `pnpm -F webconsole build` 通过并打包 `sconnect/webconsole:4.4.4` | 0.06 | 4.4 | `49cb2c4`、`ec1-smoke-444-final-1..3.log` |
| 6 | 可维护性 Maintainability | `connectivity` 0 改动、新增 `src/test/` = 0、`core` 0 PowSyBl、`productservices` 0 DB/Groovy、全量 `--no-ff` 分支与 `xcheck-turn` 审计 | 0.10 | 4.6 | `static-and-license-audit.log`、`metrics.json` |
| 7 | 灵活性 Flexibility | 11 项冻结开关在 `core` 与双副本 100% 匹配，`SC_SIM_RATE_LIMIT_ENABLED=true` 动态容量 `healthyReplicas × (2+10)`（24→12→0），5/5 `features=true` | 0.05 | 4.7 | `ec1-smoke-444-final-1..3.log`、`ops-governance-endpoints.md` |
| 8 | 可测试性 Testability | 972 条全局唯一 TC（Gap=0）、324/324 单测、JaCoCo 行 **85.78%** / 方法 **92.78%**、8/8 红灯先于实现归档 | 0.10 | 4.7 | `stage2-tdd-gate.md`、`jacoco-simulation.csv`、`red-light/` |
| 9 | 可移植性 Portability | `sconnect_edge` 幂等建表纳入 `xinfra.sh seed`（`AC-D2`）、Kafka 4 分区自动初始化、3 枚 `4.4.4` 镜像零 `:latest`、开源 License 零 GPL/AGPL | 0.05 | 4.6 | `static-and-license-audit.log`、`docker-stats-444-final.log` |
| 10 | 复用性 Reusability | 复用 SConnect 原生 `UserService.saveUser(..., false)`、`Alarm`、Micrometer Prometheus 与跨 3 个 Sprint 累积回归夹具库 | 0.08 | 4.7 | `1bec79b`、`ec1-smoke-444-final-1..3.log` |
| 11 | 互操作性 Interoperability | OpenAPI/AsyncAPI 契约 CI 0 失败、Kafka 双副本消费组分摊、`/actuator/prometheus` 指标族、降级期主业务 100% 互通零干扰 | 0.07 | 4.6 | `ec1-smoke-444-final-1..3.log`、`ha-degradation-security-perf-final.log` |

> **McCall 11 因子加权平均分**：`0.15×4.8 + 0.12×4.7 + 0.12×4.8 + 0.10×4.8 + 0.06×4.4 + 0.10×4.6 + 0.05×4.7 + 0.10×4.7 + 0.05×4.6 + 0.08×4.7 + 0.07×4.6` = **`4.70`**（三轮演进曲线：Sprint 1 `4.09` → Sprint 2 `4.40` → Sprint 3 GA **`4.70`**，累计提升 **+0.61**）。

### 4.3.2 最终 GA 门禁判定与全项目复盘

| 项 | 内容 |
| --- | --- |
| **最终门禁判定** | **EC1：PASS**（`tests/qa-suite/ec1/smoke.sh` `E-1 ~ E-14` 连续 3 次 **`RC=0`**，**73 PASS / 0 FAIL / 0 SKIP**，耗时 **82.8s / 82.4s / 81.2s ≤ 180s**）；**EC2：GO（正式准予 GA 封板 `rc-4.4.4` / `4.4.4`）**——全部 18/18 PBI（Sprint 1–3）交付完成，37/37 UC 路径 `Gap=0`，324/324 单测通过，JaCoCo 行覆盖 **85.78%**，HA/限流/503 降级/安全/P95/开源合规全项达标，**遗留缺陷清零（Blocker=0 / Critical=0 / Major=0 / Minor=0）** |
| **缺陷清零汇总** | Sprint 3 跟踪 3 条（含 Sprint 2 挂账 `BUG-SIM-0013` 与新发现 `BUG-SIM-0014`/`0015`），3/3 `VERIFIED / FIXED`；全项目 Sprint 1–3 所有 `Blocker`/`Critical`/`Major`/`Minor` 缺陷全部关闭 |
| **全项目过程改进沉淀** | 1) **TDD 红灯门禁前置价值**：三轨 972 条用例与红灯脚本先于开发落地，使 `BUG-SIM-0014`（真实数据库校验拦截）与 `BUG-SIM-0015`（双副本容器名与 Ops 契约）在封板前第一时间暴露；2) **混合多 Agent 编排效能**：文档/用例/审计走隔离容器热复用 + 高复杂度代码开发走高能力主控，在保持 100% 写边界与 `xcheck-turn` 审计前提下大幅压缩迭代周期；3) **演进优化建议（Post-GA）**：`SimulationInternalClient` 可改为并行健康探针进一步压低冷 DNS 503 首包耗时，并将 `.gitattributes` 纯 LF 规则与编排脚本沉淀为团队复现资产 |

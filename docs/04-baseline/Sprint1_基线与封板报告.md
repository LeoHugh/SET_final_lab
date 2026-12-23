# Sprint 1（4.4.2）基线与封板报告

> 基线版本：`sconnect-4.4.2`（Tag：`rc-4.4.2`）｜基线来源：Sprint 0 封板 `4.4.1-SNAPSHOT`｜封板日期：2026-12-23｜负责人：scrum-master
> 封板结论：**Conditional GO（允许封板）**。EC1 连续 3 次通过（`RC=0`），遗留 Blocker = 0、遗留 Critical = 0；Stage 4 三轨实测已执行 268/268 全通过，40 项未执行（A 30 / B 9 / C 1，0 产品缺陷）以挂账项形式交接 Sprint 2。本封板全程以真实命令、退出码与归档日志为依据，无人工逐级确认环节。
> 详细度量、对比与评分见 `reports/sprint1/Sprint1_阶段报告.md`；缺陷全量台账见 `reports/sprint1/defects-sprint1.md`。

## 1. 封板基线范围与结论

| 项 | 内容 |
| --- | --- |
| 基线版本 | `4.4.2`（Sprint 1 交付版本；版本链 `4.4.1-SNAPSHOT` → `4.4.2` → `4.4.3` → `4.4.4`） |
| 覆盖 PBI | PBI-01 ~ PBI-06（角色与迁移、统一登录/零旁路鉴权、仿真任务异步闭环、内置 IEEE 算例、AC/DC 稳态潮流与结果查询、单机 Docker 与 EC1 接入） |
| 准入前置 | 依赖 Sprint 0 封板基线：`4.4.1` 单机 Docker 启动与冒烟、OpenAPI/AsyncAPI 与 `SC_SIM_*` 契约 CI 校验、PowSyBl 7.5.0 锁定与 IEEE 14/30/118 基准快照 |
| 准出判定 | EC1：通过（3/3，`RC=0`，23s / 18s / 18s）；EC2：条件通过（Conditional GO） |
| 遗留缺陷 | Blocker = 0、Critical = 0；8 条缺陷全部 `VERIFIED / FIXED`（详见 `reports/sprint1/defects-sprint1.md`） |
| McCall 加权均分 | 4.09（11 因子，权重和 1.00） |

## 2. 代码与测试交付清单

### 2.1 代码交付

| 模块 / 路径 | 交付内容 | 边界约束核验 |
| --- | --- | --- |
| `deliverable/productservices/src/pom.xml` | 仿真服务模块（Maven `artifactId=simulation`，服务/Compose 名 `simulation-service`，镜像 `sconnect/simulation:4.4.2`）；内置 IEEE 14/30/118 算例资产、`BuiltInCaseDescriptor`、`/internal/simulation/v1/**`、`/actuator/health`、Kafka 消费者/生产者、`SharedStorage` 结果写入 | 未建 `deliverable/productservices/simulation-service/`；不直连 PostgreSQL/Cassandra；未启用 Groovy 脚本 |
| `deliverable/core/src` | `/api/simulation/**` 12 个路径鉴权代理、JWT 与租户过滤、`SIMULATION_ENGINEER` 角色与幂等迁移、任务落库与状态机（`PENDING/RUNNING/SUCCEEDED/FAILED/TIMEOUT/CANCELLED`）、本地消息表投递、`/api/ws` `SIMULATION_TASK_STATUS` 推送、能力开关拦截（`501 SIM-501-001`） | 主库写操作仍仅经 `core/dao`；`deliverable/connectivity/` 未修改 |
| `deliverable/webconsole/src` | `VITE_PORT=28100`；仿真路由树按角色显隐；仿真模型/任务/结果页；Stub 能力页按契约隐藏 | Nginx/Vite 仅代理 `/api` 与 `/api/ws` 至 `core`，无仿真旁路 |
| `script/deploy/` | 单机 Compose 追加 `simulation-service`（单副本）；`simulation-service.env` 导出 `SPRING_KAFKA_BOOTSTRAP_SERVERS` | `deliverable/edgeruntime/` 既有行为未变更 |

### 2.2 测试交付

| 测试资产 | 位置 | 规模 / 结果 |
| --- | --- | --- |
| 单元测试（1:1） | 模块顶层 `test/`（`core`、`simulation-service`） | `core` 128/128、`simulation-service` 35/35，合计 163/163 通过；行覆盖率 83.27% / 指令 84.61%（`slice2-jacoco.csv` 实算） |
| 验收/集成测试 | `tests/qa-suite/integration/` | Stage 2 用例基线 320 条（MF/AF → TC 映射 Gap = 0，见 `reports/sprint1/stage2-tdd-gate.md`）；轨道 A 实测 206 通过 / 30 未执行 |
| SConnect 回归 | `tests/qa-suite/regression-sconnect/` | 轨道 C 实测 39 / 40（1 项未执行） |
| PowSyBl 回归 | `tests/qa-suite/regression-powsybl/` | 轨道 B 实测 23 / 32（9 项未执行） |
| EC1 冒烟 | `tests/qa-suite/ec1/smoke.sh`（含仿真断言，无 `[skip]`） | 连续 3 次通过，23s / 18s / 18s，`RC=0` |
| 红灯先行留痕 | `tests/qa-suite/` 与 `reports/sprint1/red-light/` | 6 份红灯脚本日志，先于 Stage 3 实现落盘 |

## 3. 镜像交付（4.4.2）

| 镜像 | 镜像 ID（本地 tag 对应 ID） | 用途 | 构建日志 |
| --- | --- | --- | --- |
| `sconnect/app:4.4.2` | `5c0a8b2c88af` | `core` + `connectivity` + `edgeruntime` 运行时镜像 | `reports/sprint1/stage4-logs/fix5-8-app-docker.log` |
| `sconnect/simulation:4.4.2` | `d6fbbd15e12f` | `simulation-service`（PowSyBl 求解引擎） | `reports/sprint1/stage4-logs/fix5-8-sim-docker.log` |
| `sconnect/webconsole:4.4.2` | `19568617f7e3` | 前端门户（`VITE_PORT=28100`） | `reports/sprint1/build-logs/slice4-webconsole-image.log` |

> 上表为 `docker images` 短 ID（封板核对口径）。完整 `sha256:` digest 未在本次核对中单列，复查命令：`docker image inspect --format '{{.Id}}' <镜像>`。

## 4. 冻结开关与 features 快照（4.4.2）

### 4.1 11 项冻结开关（`docs/02-requirements/contracts/simulation-flags.defaults.env`）

| # | 开关 | 4.4.2 冻结值 | Sprint 2（4.4.3）目标值 |
| --- | --- | --- | --- |
| 1 | `SC_SIM_CUSTOM_MODEL_ENABLED` | `false` | `true` |
| 2 | `SC_SIM_ADJUSTMENTS_ENABLED` | `false` | `true` |
| 3 | `SC_SIM_N1_ENABLED` | `false` | `true` |
| 4 | `SC_SIM_DIAGRAM_ENABLED` | `false` | `true` |
| 5 | `SC_SIM_CANCEL_ENABLED` | `false` | `true` |
| 6 | `SC_SIM_TIMEOUT_ENABLED` | `false` | `true` |
| 7 | `SC_SIM_ALERT_STUB` | `true` | `false` |
| 8 | `SC_SIM_RATE_LIMIT_ENABLED` | `false` | 保持 `false`（Sprint 3 `4.4.4` 置 `true`） |
| 9 | `SC_SIM_MAX_CONCURRENT` | `2` | 保持 `2`（单副本基线） |
| 10 | `SC_SIM_QUEUE_CAPACITY` | `10` | 保持 `10` |
| 11 | `SC_SIM_TASK_TIMEOUT_SECONDS` | `60` | 保持 `60` |

### 4.2 5 项 features（`GET /internal/simulation/v1/engine` 与 `CapabilityFlags`）

| # | feature | 4.4.2 值 | 依据 |
| --- | --- | --- | --- |
| 1 | `customModelUpload` | `false` | 对应 `SC_SIM_CUSTOM_MODEL_ENABLED=false`（PBI-07 属 Sprint 2） |
| 2 | `loadFlow` | `true` | Sprint 1 核心能力（AC/DC 稳态潮流） |
| 3 | `n1SecurityAnalysis` | `false` | 对应 `SC_SIM_N1_ENABLED=false`（PBI-09 属 Sprint 2） |
| 4 | `diagram` | `false` | 对应 `SC_SIM_DIAGRAM_ENABLED=false`（PBI-10 属 Sprint 2） |
| 5 | `cancel` | `false` | 对应 `SC_SIM_CANCEL_ENABLED=false`（PBI-12 属 Sprint 2） |

## 5. 已验证门禁命令与证据路径

| 门禁 | 命令 | 退出码 / 结果 | 证据路径 |
| --- | --- | --- | --- |
| 契约 CI | `bash script/check/contracts.sh` | exit 0（Sprint 0 封板基线） | Sprint 0 基线与封板报告区块 2 |
| 单元测试 | `mvn -B test`（`core`、`simulation-service`） | 163/163 通过 | `reports/sprint1/build-logs/slice1-unit-test.log`、`slice3-unit-test.log`、`fix5-8-core-test.log`、`fix5-8-sim-test.log` |
| 覆盖率实算 | `slice2-jacoco.csv` 汇总 | 行 83.27% / 指令 84.61% | `reports/sprint1/build-logs/slice2-jacoco.csv` |
| 单机栈拉起 | 4.4.2 三镜像 `docker compose` 启动 | 全部 `healthy`，`klu: UP`，`core` `{"status":"UP"}` | `reports/sprint1/stage4-logs/stack-health-v2.log`、`xcontainers-up-v2.log` |
| EC1（连续 3 次） | `bash tests/qa-suite/ec1/smoke.sh` | `RC=0` × 3，23s / 18s / 18s | `reports/sprint1/stage4-logs/ec1-smoke-final-1.log`、`ec1-smoke-final-2.log`、`ec1-smoke-final-3.log` |
| NFR-01 / NFR-02 实测 | 耗时实测与 `docker stats` 采样 | 登录 0.218s、`IEEE_14 AC` 0.390s、`IEEE_30 AC` 0.248s；`simulation-service` 361MiB / 1.5GiB（23.50%） | `reports/sprint1/stage4-logs/stage4-nfr-stats.log` |
| 轨道 A（集成） | tester-int 三轨脚本（修复后复测） | 206 通过 / 30 未执行（0 产品缺陷） | `reports/sprint1/stage4-logs/stage4-tester-int-verified.log` |
| 轨道 B（PowSyBl 回归） | tester-reg-b 复测 | 23 通过 / 9 未执行（0 产品缺陷） | `reports/sprint1/stage4-logs/stage4-tester-reg-b-verified.log` |
| 轨道 C（SConnect 回归） | tester-reg-a 回归 | 39 通过 / 1 未执行（0 产品缺陷） | `reports/sprint1/stage4-logs/stage4-tester-reg-a.log` |
| Stage 2 TDD 门禁 | 用例映射矩阵与红灯先行核对 | 320 条 TC，Gap = 0 | `reports/sprint1/stage2-tdd-gate.md`、`reports/sprint1/red-light/` |
| 缺陷闭环 | 缺陷台账与复测记录 | 8/8 `VERIFIED / FIXED`，遗留 Blocker/Critical = 0 | `reports/sprint1/defects-sprint1.md` |
| 度量归档 | `metrics.json` | 19 回合 / 403 次调用 / USD 0.880528（串行，无并发） | `reports/sprint1/metrics.json` |

## 6. 进入 Sprint 2（`4.4.3`）的交接清单与挂账项

### 6.1 交接清单

| # | 交接项 | 内容 | 承接方 | 验收方式 |
| --- | --- | --- | --- | --- |
| 1 | 基线版本 | 从 `4.4.2`/`rc-4.4.2` 起算，目标 `4.4.3` | 全角色 | 版本号只读递增，构建产物 Tag 对应 |
| 2 | 契约快照 | `docs/02-requirements/contracts/`（OpenAPI 3.0.3 / AsyncAPI 2.6.0 / 11 项 `SC_SIM_*` 默认值 / 8 个 v1 夹具）为 Sprint 2 唯一接口真相源 | `ba` + `dev` | `bash script/check/contracts.sh` exit 0 |
| 3 | 能力开关切换基线 | 按第 4.1 节目标值开启 `CUSTOM_MODEL / ADJUSTMENTS / N1 / DIAGRAM / CANCEL / TIMEOUT`，置 `ALERT_STUB=false` | `dev` | `GET /internal/simulation/v1/engine` 返回的 5 项 features 与开关一致 |
| 4 | 测试资产 | 320 条 TC 基线、三轨脚本、EC1 冒烟脚本与红灯先行约定 | `tester-int` / `tester-reg-a` / `tester-reg-b` | Stage 2 用例矩阵在新契约下 Gap = 0 |
| 5 | 度量与证据归档路径 | `reports/sprint2/{build-logs,stage4-logs,red-light,agent-logs}` 与 `metrics.json` | `scrum-master` | 每阶段门禁结论附命令 + 退出码 + 日志路径 |
| 6 | 工具链与运行基线 | `hermes-dev:4.4`、`script/xagent.{ps1,sh}`（`max_turns: 16`，单机串行）、镜像固定 tag（禁用 `latest`） | 全角色 | 启动日志留痕 |
| 7 | 已知观察继承 | `IEEE_30 AC` 容差口径统一为 `1e-6`；`sconnect-edge-1` 独立库初始化 | `dev` | 见 6.2 挂账项 1、2 |

### 6.2 挂账项（Sprint 1 遗留，Sprint 2 跟踪）

| # | 挂账项 | 事实依据 | 责任方 | 关闭判定 |
| --- | --- | --- | --- | --- |
| 1 | `IEEE_30 AC` 逐支路无功与 Sprint 0 `1e-4` 快照存在微差 | 契约默认 `tolerance=1e-6` 更紧（有功网损相对差 `1.47e-5 ≤ 1e-4` 通过）；`defects-sprint1.md` 观察 1 | `dev` + `tester-reg-b` | 基线快照统一 `1e-6` 重建并复跑轨道 B 得到 0 偏差 |
| 2 | `sconnect-edge-1` 因独立 edge DB 未初始化退出（与 Sprint 0 一致） | `defects-sprint1.md` 观察 2；Sprint 0 基线与封板报告区块 2 已知观察 | `dev` | `docker compose up` 后边缘容器 `Up` 且 EC1 含边缘断言 |
| 3 | 轨道 A 30 项 / 轨道 B 9 项 / 轨道 C 1 项未执行（合计 40 项，0 产品缺陷） | 三轨实测 268/308；轨道 A 属双租户/破坏性待执行口径 | `tester-int` / `tester-reg-a` / `tester-reg-b` | 第二租户自动初始化后全量执行，未执行项以 `NOT_EXECUTED` 清单显式落盘 |
| 4 | metrics 回合归属与 `max_turns=16` 口径偏差 | 19 回合 / 403 次调用 / USD 0.880528 跨续跑分段累计（`-part2` ~ `-part4` 共 7 段） | `scrum-master` | `metrics.json` 按角色/切片分桶，回合数与 `max_turns` 逐段对齐 |
| 5 | 重复率/圈复杂度、全量 P95、并发排队与 429、MTTR、Token 分项未采集 | 4.1.2 标注为“未执行” | `dev` + `scrum-master` | Sprint 2 对应阶段补齐采集命令与归档路径 |

**封板结论**：`sconnect-4.4.2`（`rc-4.4.2`）三镜像、代码与测试资产、冻结开关与 features 快照已归档并通过 EC1 连续 3 次验证，遗留 Blocker/Critical = 0，满足 Conditional GO 封板条件；未执行 40 项与 2 项已知观察以挂账项交接 Sprint 2（`4.4.3`）。

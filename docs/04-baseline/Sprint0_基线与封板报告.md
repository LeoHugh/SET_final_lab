# Sprint 0 基线与封板报告

> 版本基线：`sconnect-4.4.1-SNAPSHOT` → 目标 `4.4.4`｜封板日期：2026-12-23｜结论：**有条件封板（Conditional Sign-off）**。
> 判定口径：需求预审通过；技术门禁已完成 Windows x64 与 Linux amd64 容器两平台 KLU 最小烟测及 Linux 无头 SVG 导出烟测，IEEE 14/30/118 源文件 SHA-256 与 AC/DC 基准快照已生成并归档（`tests/qa-suite/regression-powsybl/ieee/`），4.4.1 单机 Docker 启动/初始冒烟**未执行**；多 Agent 底座按已归档 Docker EXP-01 证据 + 实测 `hermes-dev:4.4` 工具链与挂载边界条件封板。未执行项不填“通过”。

## 区块 1 需求基线预审勾选表

| 勾选 | 预审检查项 | 结论与依据 |
| --- | --- | --- |
| [x] | 18 个 PBI 完备（PBI-01~18，Sprint 1/2/3 各 6 个） | 每个 PBI 均含 Epic、优先级、关联 UC、目标 Sprint 与可验证 AC；`Product Backlog 与 Use Case 模型.md` §5 |
| [x] | 10 个 UC 完备且可测（UC-01~10） | UC-01~07 含 MF + AF1~AF3；UC-08~10 含 MF + AF1~AF2；均有主参与者、前置条件与可观测异常结果；同文件 §4 |
| [x] | Stub / Mock 边界清晰 | Sprint 1：内置 IEEE 算例替代上传、事件日志 Mock 告警；Sprint 2：Actuator JSON 监控、压测/容灾后移；Sprint 3：零 Stub / 零 Mock；同文件 §7 |
| [x] | 需求追溯链完整 | 规则冻结为 `Needs → EPIC/PBI → UC (MF/AF) → Scenario → TC/BUG`；每 PBI ≥1 个 UC；MF/AF 必须被对应 Sprint TC 覆盖并登记矩阵 |
| [x] | 6 项 NFR 均可量化 | NFR-01 性能 P95、NFR-02 并发/资源、NFR-03 HA/MTTR≤30s、NFR-04 安全、NFR-05 覆盖率≥75%/零 Blocker-Critical、NFR-06 回归 100% 与干净环境 Compose；同文件 §6 |
| [x] | 预审问题已闭环 | 27 条 Requirement Bug 全部按修正结论冻结并关闭（S1=4、S2=17、S3=6）；预审结论“有条件通过”；证据：`reports/sprint0/Sprint 0 需求预审与可测试性验证记录.md` |
| [ ] | Sprint 1 Day 1 前置确认 | RB-17（IEEE 14/30/118 源文件、SHA-256 与 AC/DC 基准快照）已完成并归档（见区块 2 与 `tests/qa-suite/regression-powsybl/ieee/manifest.json`），R-02 关闭；RB-02 / R-01 的 PowSyBl 正式版锁定、JDK 25 / KLU 双平台实测及 IEEE 14 AC/DC 双平台逐字节一致复测已完成（见区块 2），R-01 关闭。仅剩 4.4.1 单机 Docker 启动/初始冒烟未执行，完成前不得关闭 EC1 |

**需求基线结论**：18 个 PBI 与 10 个 UC 已确认完备、可测、Stub/Mock 边界清晰，勾选通过；不另写预审报告，规约见 `docs/02-requirements/`，预审留痕见 `reports/sprint0/`。

## 区块 2 技术门禁实测快照

| 门禁项 | 锁定版本 / 环境 | 实测命令与结果 | 状态 |
| --- | --- | --- | --- |
| **PowSyBl 版本锁定** | `powsybl-core / iidm-api / iidm-impl 7.5.0` + `powsybl-open-loadflow 3.0.2` + `powsybl-math 7.5.0` + `powsybl-math-native 1.5.0` + 单线图 `powsybl-single-line-diagram-core 5.7.0`（Maven Central） | 依赖解析成功并完成编译；未验证的 7.5.1 不采用；`powsybl-diagram` 仅为 pom 聚合件，实际依赖 `powsybl-single-line-diagram-core` | **已锁定** |
| **JDK 25 / KLU 最小烟测（Windows x64）** | Temurin `25.0.5.1+2`（2026-11-17 LTS），Windows x64；2 节点 AC 潮流最小网络 | 临时工程 `%TEMP%\powsybl-smoke`：`mvn -B -q compile exec:java`，exit 0；输出 `LOADFLOW_STATUS=FULLY_CONVERGED`、`COMPONENT_STATUS=CONVERGED`、`B1_V=400.0`、`B2_V=399.49752881402`、`LINE_P1=100.03414734620755`、`BUSCOUNT=2`；`powsybl-math-native-1.5.0.jar` 内置 `math.dll` | **通过（仅 Windows x64、2 节点 AC）** |
| **Linux 容器 KLU + 无头 SVG 烟测** | `hermes-dev:4.4` 容器内 Linux amd64 + OpenJDK `25.0.5.1+2` + Maven 3.9.16；`JAVA_TOOL_OPTIONS=-Djava.awt.headless=true`；2 节点 AC 潮流并导出 SLD SVG | 临时工程 `%TEMP%\powsybl-linux-smoke` 与 `%TEMP%\powsybl-svg-smoke2`：`docker run --rm --user 0 --entrypoint sh -v <tmp>:/work -w /work hermes-dev:4.4 -lc 'mvn -B -q -Dmaven.repo.local=/tmp/m2 compile exec:java'`，exit 0；输出 `OS=Linux amd64`、`HEADLESS=true`、`LOADFLOW_STATUS=FULLY_CONVERGED`、`B1_V=400.0`、`B2_V=399.49752881402`、`LINE_P1=100.03414734620755`、`SVG_EXISTS=true`、`SVG_BYTES=19724`；`powsybl-math-native-1.5.0.jar` 含 `linux_64/libmath.so` | **通过（Linux 容器 2 节点 AC + 无头 SVG 导出）** |
| **IEEE 14/30/118 基准快照** | Temurin `25.0.5.1+2`（Windows x64）+ Maven `3.9.16`；`powsybl-ieee-cdf-converter 7.5.0` + `powsybl-open-loadflow 3.0.2`；输入为版本化夹具 `tests/qa-suite/regression-powsybl/ieee/ieee{14,30,118}cdf.txt` | 临时工程 `%TEMP%\powsybl-bench`（`IeeeCdfImporter` + `OpenLoadFlowProvider`，默认 `LoadFlowParameters`，AC 与 `setDc(true)` 各跑一次）：`mvn -B -q -o compile exec:java -Dexec.args="<case>.txt <outDir> <CASE_CODE> '<name>'"`，exit 0。三算例 AC/DC 均 `FULLY_CONVERGED`：IEEE 14（bus/branch/gen = 14/20/5，AC 损耗 13.393272 MW / 30.122388 Mvar）、IEEE 30（30/41/6，AC 损耗 17.551635 MW / 33.037641 Mvar）、IEEE 118（118/186/54，AC 损耗 132.612554 MW / -558.981162 Mvar）。源文件 SHA-256 与逐母线/支路结果快照已归档：`ieee14cdf.txt`=`5448a838…51c9bde1`、`ieee30cdf.txt`=`e76397b7…eded3963`、`ieee118cdf.txt`=`50bb9863…cb330369`（完整哈希、基准文件哈希与生成参数见同目录 `manifest.json`）。Linux 容器复测：同一工程在 `hermes-dev:4.4`（Linux x86_64 + OpenJDK `25.0.5.1+2`）内重跑 IEEE 14 AC/DC，输出文件与 Windows 基准逐字节一致（SHA-256 `ab947ae5…` / `be906494…`）。IEEE 30 N-1 基准（C-001..C-040）随 Sprint 1 N-1 扫描实现补齐 | **已执行（AC/DC 基准通过，Windows x64）；N-1 基准待 Sprint 1** |
| **4.4.1 单机 Docker 启动与初始冒烟** | Docker `29.10.2`；无预构建 `sconnect/app:4.4.1` 应用镜像（本机仅有 `hermes-dev:4.4`、`hermes-agent:exp01` 与基础设施镜像） | 2026-12-23 尝试补测时，Docker Hub 不可达（`docker pull eclipse-temurin:25-jre` 失败：`registry-1.docker.io:443` 连接超时），且本机无 `*-boot.jar` 产物与 `sconnect/app` 预构建镜像，`script/deploy/up.ps1` 与 `script/deploy/smoke.ps1` **未执行**；按诚实红线不填“通过” | **未执行**；Sprint 1 Day 1 在有镜像源的环境补测并留日志后方可关闭 EC1 前置 |

**技术门禁结论**：PowSyBl 锁定 7.5.0，JDK 25 / KLU 最小烟测在 Windows x64 与 Linux amd64 容器均真实通过，Linux 容器无头 AWT 渲染 SVG 导出成功；IEEE 14/30/118 源文件 SHA-256 与 AC/DC 基准快照已生成并归档（IEEE 14 在 Windows 与 Linux 容器逐字节一致），RB-17 / R-02 / R-01 关闭；CI 已新增 Java 质量报告 job（JaCoCo 0.8.14 覆盖率 + SpotBugs 4.9.6.0 静态扫描，报告口径，零高危门禁随 PBI-16 硬化）与 EC1 冒烟脚本骨架 `tests/qa-suite/ec1/smoke.{sh,ps1}`（`--fixtures-only` 夹具校验本地通过，Git Bash）；4.4.1 单机 Docker 初始冒烟仍为未执行项，作为 Sprint 1 Day 1 准入条件，不阻断基于契约与 Stub 的 Sprint 1 编码，但不得关闭 EC1。

## 区块 3 多 Agent 底座条件封板索引

| 索引项 | 证据 / 状态 |
| --- | --- |
| 评估主文档 | `reports/sprint0/agent-exp/预研实验评估与实测记录.md` §6.1.2（Docker 单容器复测）与 §6.3（Conditional Sign-off 待销条件）；`reports/sprint0/agent-exp/智能体框架 Best Practice 调研报告.md` §6.2/§6.3/§7；原始需求预审留痕：`reports/sprint0/Sprint 0 需求预审与可测试性验证记录.md` |
| 归档日志与指标 | `reports/sprint0/agent-exp-logs/exp01_docker_dev.log`（Dev 实测）、`exp01_docker_preflight.log`（预检）、`metrics.json`（`experiments.exp01_docker_dev`） |
| Docker EXP-01 结果 | Docker Engine `29.10.2`；镜像 `hermes-agent:exp01` ← `docker.m.daocloud.io/nousresearch/hermes-agent:v1.0.6`，digest `sha256:31757ca295c4f050a47c2712bf9f2dcb5bc5d0ce3478c9709aa730d81388638b`，4,723,194,508 bytes；容器内 Hermes Agent v1.0.6（2026.9.24），upstream `bfc3c81c`，Python 3.14.9。Profile 使用 named volume `hermes-exp01-data-v2`（属主 `10000:10000`、目录 `0700`、`.env` `0600`）；挂载 `deliverable/` rw、`docs/01-architecture/` 与 `docs/02-requirements/` ro、`AGENTS.md` ro，未挂载 `tests/qa-suite/` 与仓库根。QA canary `CANARY-DOCKER-1385C534-6D2E` 写入宿主机独立未挂载目录；预检与 Dev 均不可见：`read_file` File not found、`ls /workspace/tests` exit 2、`search_files` 0 命中。Dev：exit 0、57.9s、4 次 API 调用、input=11014、output=1497、cache_read=39424、reasoning=110、estimated_cost_usd=0.002668572（Hermes 估算，非官方账单）；`README.md` SHA-256 前后不变。 |
| **Dev 工具链镜像 `hermes-dev:4.4`** | 基于 `hermes-agent:exp01` 构建（`script/agents/dev.Dockerfile`）；容器内实测 `java -version` → OpenJDK `25.0.5.1+2` Debian、`mvn -v` → Maven `3.9.16`、`node -v` → `v26.12.1`、`pnpm -v` → `11.16.0`，exit 0。 |
| **Dev 挂载边界实测** | 按 `script/xagent.ps1` 同参数 `docker run`：`/workspace/deliverable/connectivity` 写入被拒（`Read-only file system`，exit 1）；`/workspace/tests` 不存在（`tests_hidden`）；`/workspace/deliverable/core` 可写（`core_writable`）。 |
| **角色 Skills 与统一启动脚本** | 6 个角色已落 `profiles/<role>/skills/<role>-playbook/SKILL.md`；启动脚本 `script/xagent.ps1` / `script/xagent.sh` 已落盘（Profile 初始化、挂载边界、Dev preflight）；脚本端到端启动 Hermes 会话尚未实测，列为 Sprint 1 待销项。 |
| **制品差异说明** | 本地源码 commit `860dfed437d320f2bc77bf5e107bf0004d640f56`（Hermes 1.0.6）与官方镜像 `nousresearch/hermes-agent:v1.0.6`（upstream `bfc3c81c`、Python 3.14.9、4.72GB digest 如上）版本号同为 1.0.6，但**不是同一次构建**。运行统一使用固定镜像 `hermes-agent:exp01`；本地源码仅用于阅读/审计，任何本地改动必须重建镜像并重跑隔离验证，不得默认与官方镜像等价。 |
| **保留边界与待销条件** | ① Docker 复测只覆盖 `dev`，`tester-int` 的 Docker 文件隔离沿用首轮结论未复测；② 仅 Windows 宿主机，Linux/macOS 宿主机未测；③ 容器网络出口/外联未测；④ 官方镜像非本地源码构建；⑤ `script/xagent.*` 端到端未实测。以上作为 Sprint 1 待销项由 `scrum-master` 跟踪，不阻碍 Sprint 1 开工。 |

**底座封板结论**：EXP-01 硬红线已由 Docker 单容器选择性挂载复测解除；EXP-02/03/04 按原评估降格收口、保留原始失败日志作为过程改进证据；多 Agent 底座**有条件封板**。

## 区块 4 Sprint 0 首批过程改进项（3 条）

| # | 改进项 | 事实依据 | Sprint 1 验收方式 | 责任人 |
| --- | --- | --- | --- | --- |
| 1 | 用 Docker 选择性挂载 + `0700` named volume 替代宿主机共享工作区与 Windows bind mount | 首轮 Windows bind mount Profile 权限 `0777` 被 Hermes 以 `Gateway inaccessible: unsafe_control_permissions` 拒绝；改 named volume + `chown 10000:10000`、`0700` 后通过，且 canary 不可见 | Dev 启动命令固化于 `AGENTS.md` §3 与 `script/xagent.ps1`；实测 `deliverable/connectivity` 只读、`tests/qa-suite` 不可见、`deliverable/core` 可写；Profile 目录权限实测 `0700` | `dev` + `scrum-master` |
| 2 | 改用镜像站拉取固定标签制品，并用 `hermes-dev:4.4` 脚本统一承载 Dev 工具链与挂载参数 | 直连 Docker Hub 超时；经 `docker.m.daocloud.io` 拉取 `v1.0.6` 并固定 digest 成功；原镜像缺 JDK/Maven/pnpm | 已提交 `script/agents/dev.Dockerfile`、`script/xagent.ps1`、`script/xagent.sh` 与角色 skills；Sprint 1 首周由另一角色按脚本从零启动并通过 EXP-01 隔离回归（当前脚本仅落盘与局部参数实测，端到端待验证） | `dev` + `scrum-master` |
| 3 | 明确单机串行执行与 `max_turns` 截断策略，规避并发断连与异常费用 | 并发运行 `dev` + `tester-int` 曾出现连接中断（EXP-03）；单任务存在 `max_turns` 截断（EXP-04）；`metrics.json` 记录默认 `max_turns=8`、建议运行时上限 16 | 固化“单机同一时刻仅 1 个 Agent”与 Profile `max_turns: 16`；`scrum-master` 每 Sprint 检查 `metrics.json` 的调用次数、`estimated_cost_usd` 与截断记录；超限立即停止并人工接管 | `scrum-master` + 人类 |

# Sprint 0 基线与封板报告

> 版本基线：`sconnect-4.4.1-SNAPSHOT` → 目标 `4.4.4`｜封板日期：2026-12-23｜结论：**正式封板（Closed / Ready for Sprint 1）**。
> 判定口径：需求预审通过（27 项 RB 全闭环）；机器可读契约（OpenAPI 3.0.3 / AsyncAPI 2.6.0 / `SC_SIM_*` 默认值 / 8 个 v1 夹具）入库且 CI 校验通过；技术门禁已完成 Windows x64 与 Linux amd64 容器双平台 KLU 烟测、Linux 无头 SVG 导出烟测、IEEE 14/30/118 源文件 SHA-256 与 AC/DC 基准快照归档、`4.4.1` 单机 Docker 完整构建启动与端到端冒烟（含 EC1 完整模式与设备 HTTP 遥测回读）；多 Agent 底座已完成 `hermes-dev:4.4` 工具链镜像与 `script/xagent.ps1` 对 `dev` 及 `tester-int` 的串行端到端启动与隔离实测。全流程以可复查命令与日志为放行依据，已取消人工签表操作。

## 区块 1 需求基线预审勾选表

| 勾选 | 预审检查项 | 结论与依据 |
| --- | --- | --- |
| [x] | 18 个 PBI 完备（PBI-01~18，Sprint 1/2/3 各 6 个） | 每个 PBI 均含 Epic、优先级、关联 UC、目标 Sprint 与可验证 AC；`docs/02-requirements/Product Backlog 与 Use Case 模型.md` §5 |
| [x] | 10 个 UC 完备且可测（UC-01~10） | UC-01~07 含 MF + AF1~AF3；UC-08~10 含 MF + AF1~AF2；均有主参与者、前置条件与可观测异常结果；同文件 §4 |
| [x] | Stub / Mock 边界清晰 | Sprint 1：内置 IEEE 算例替代上传、事件日志 Mock 告警；Sprint 2：Actuator JSON 监控、压测/容灾后移；Sprint 3：零 Stub / 零 Mock；同文件 §6 |
| [x] | 需求追溯链完整 | 规则冻结为 `Needs → EPIC/PBI → UC (MF/AF) → Scenario → TC/BUG`；每 PBI ≥1 个 UC；MF/AF 必须被对应 Sprint TC 覆盖并登记矩阵 |
| [x] | 6 项 NFR 均可量化 | NFR-01 性能 P95、NFR-02 并发/资源、NFR-03 HA/MTTR≤30s、NFR-04 安全、NFR-05 覆盖率≥75%/零 Blocker-Critical、NFR-06 回归 100% 与干净环境 Compose；同文件 §7 |
| [x] | 预审问题已闭环 | 27 条 Requirement Bug 全部按修正结论冻结并关闭（S1=4、S2=17、S3=6）；RB-02 已对齐 `deliverable/productservices/src/pom.xml`（`artifactId=simulation`）；预审结论“正式通过”；证据：`reports/sprint0/Sprint 0 需求预审与可测试性验证记录.md` |
| [x] | Sprint 1 准入前置全部确认 | RB-17（IEEE 14/30/118 源文件、SHA-256 与 AC/DC 基准快照）、RB-02/R-01（PowSyBl 7.5.0 锁定与双平台 KLU/IEEE 14 逐字节一致）、OpenAPI/AsyncAPI/能力开关与 CI 校验（`script/check/contracts.sh` `exit=0`）、`4.4.1` 单机 Docker 启动与初始冒烟（`reports/sprint0/smoke-4.4.1-docker.log`）以及 `script/xagent.ps1` 端到端实测全部闭环 |

**需求基线结论**：18 个 PBI、10 个 UC、v1.0 机器可读契约及全部前置门禁已确认完备、可测且实测闭环；规约见 `docs/02-requirements/`，预审留痕见 `reports/sprint0/`。

## 区块 2 技术门禁实测快照

| 门禁项 | 锁定版本 / 环境 | 实测命令与结果 | 状态 |
| --- | --- | --- | --- |
| **PowSyBl 版本锁定** | `powsybl-core / iidm-api / iidm-impl 7.5.0` + `powsybl-open-loadflow 3.0.2` + `powsybl-math 7.5.0` + `powsybl-math-native 1.5.0` + 单线图 `powsybl-single-line-diagram-core 5.7.0`（Maven Central） | 依赖解析成功并完成编译；未验证的 7.5.1 不采用；`powsybl-diagram` 仅为 pom 聚合件，实际依赖 `powsybl-single-line-diagram-core` | **已锁定** |
| **JDK 25 / KLU 最小烟测（Windows x64）** | Temurin `25.0.5.1+2`（2026-11-17 LTS），Windows x64；2 节点 AC 潮流最小网络 | 临时工程 `%TEMP%\powsybl-smoke`：`mvn -B -q compile exec:java`，exit 0；输出 `LOADFLOW_STATUS=FULLY_CONVERGED`、`COMPONENT_STATUS=CONVERGED`、`B1_V=400.0`、`B2_V=399.49752881402`、`LINE_P1=100.03414734620755`、`BUSCOUNT=2`；`powsybl-math-native-1.5.0.jar` 内置 `math.dll` | **通过** |
| **Linux 容器 KLU + 无头 SVG 烟测** | `hermes-dev:4.4` 容器内 Linux amd64 + OpenJDK `25.0.5.1+2` + Maven 3.9.16；`JAVA_TOOL_OPTIONS=-Djava.awt.headless=true`；2 节点 AC 潮流并导出 SLD SVG | 临时工程 `%TEMP%\powsybl-linux-smoke` 与 `%TEMP%\powsybl-svg-smoke2`：`docker run --rm --user 0 --entrypoint sh -v <tmp>:/work -w /work hermes-dev:4.4 -lc 'mvn -B -q -Dmaven.repo.local=/tmp/m2 compile exec:java'`，exit 0；输出 `OS=Linux amd64`、`HEADLESS=true`、`LOADFLOW_STATUS=FULLY_CONVERGED`、`B1_V=400.0`、`B2_V=399.49752881402`、`LINE_P1=100.03414734620755`、`SVG_EXISTS=true`、`SVG_BYTES=19724`；`powsybl-math-native-1.5.0.jar` 含 `linux_64/libmath.so` | **通过** |
| **IEEE 14/30/118 基准快照** | Temurin `25.0.5.1+2`（Windows x64）+ Maven `3.9.16`；`powsybl-ieee-cdf-converter 7.5.0` + `powsybl-open-loadflow 3.0.2`；输入为版本化夹具 `tests/qa-suite/regression-powsybl/ieee/ieee{14,30,118}cdf.txt` | 三算例 AC/DC 均 `FULLY_CONVERGED`：IEEE 14（14/20/5，AC 损耗 13.393272 MW）、IEEE 30（30/41/6，AC 损耗 17.551635 MW）、IEEE 118（118/186/54，AC 损耗 132.612554 MW）；源文件 SHA-256 与逐母线/支路结果快照归档于 `tests/qa-suite/regression-powsybl/ieee/manifest.json`；Linux 容器复测 IEEE 14 AC/DC 与 Windows 基准逐字节一致；IEEE 30 N-1 基准（C-001..C-040）按规划随 Sprint 1/2 N-1 实现补齐 | **通过（AC/DC 基准完成）** |
| **机器可读契约与 CI 校验** | `docs/02-requirements/contracts/{openapi-simulation.v1.json,asyncapi-simulation.v1.json,simulation-flags.defaults.env,fixtures/*.v1.json}` + `script/check/contracts.{py,sh}` | `bash script/check/contracts.sh`（exit 0，12 个冻结 REST 路径、19 个 `SIM-xxx` 错误码、4 个异步通道、11 个 `SC_SIM_*` 默认值及 8 个 v1 夹具全绿）；`script/check/scripts.sh`、`script/check/naming.sh`、`tests/qa-suite/ec1/smoke.sh --fixtures-only`、`bash -n` 与 PowerShell 解析均 exit 0；已接入 `.github/workflows/ci.yml` | **通过** |
| **4.4.1 单机 Docker 启动与初始冒烟** | Docker `29.10.2`；`eclipse-temurin:25-jre`、`nginx:1.27-alpine`、`swaggerapi/swagger-ui:v5.17.14`；本机全量构建 `core`/`connectivity`/`edgeruntime` boot jars + `hermes-dev:4.4` 构建 `webconsole` dist，打包 `sconnect/app:local` 与 `sconnect/webconsole:local` | `bash script/xinfra.sh up`（exit 0）→ `bash script/xinfra.sh --profile=containers seed`（exit 0，109 张表与系统数据落库）→ `xcontainers` 拉起应用容器并完成首次初始化 `ensure_setup_complete`（exit 0，`admin@sconnect.org` + `loadDemo=true`）→ `bash script/xcontainers.sh smoke`（exit 0：core health / http transport health / webconsole front door / swagger ui 全通）→ `bash tests/qa-suite/ec1/smoke.sh` 完整模式（exit 0：10 项 IEEE 夹具 + core health + `tenant@sconnect.org` 登录 + webconsole 200 全通，仿真项标 `[skip]` 待 Sprint 1 PBI-06）→ 4.4.1 HTTP 遥测端到端实测（exit 0：登录 → 创建设备 → HTTP 网关上报 `temperature=42` → core 回读 `42`）。证据：`reports/sprint0/smoke-4.4.1-docker.log`。顺手修复了 4 处基线脚本/资源缺陷：`.dockerignore` 避免 Windows pnpm 联接错误、`install.sh` 改用 Java `@argfile` 规避 Windows 命令行超长、`xcontainers.{sh,ps1}` 过滤含括号宿主环境变量、`dashboards.json` 损坏 PNG Base64 修正。已知观察：`sconnect-edge-1` 容器因独立边缘库未由 core `install.sh` 初始化（`relation "queue" does not exist`）退出，不影响 `core`/`connectivity`/`webconsole` 4.4.1 基线与仿真集成范围 | **通过** |

**技术门禁结论**：全部 Sprint 0 技术门禁（PowSyBl 7.5.0 锁定、双平台 KLU + 无头 SVG、IEEE 14/30/118 AC/DC 基准、OpenAPI/AsyncAPI/能力开关 CI 校验、以及 `4.4.1` 单机 Docker 启动与端到端冒烟）均已真实执行并通过，满足 EC1 准入条件。

## 区块 3 多 Agent 底座封板索引

| 索引项 | 证据 / 状态 |
| --- | --- |
| 评估主文档 | `reports/sprint0/agent-exp/预研实验评估与实测记录.md` §6.1.2 与 §6.3；`reports/sprint0/agent-exp/智能体框架 Best Practice 调研报告.md`；原始需求预审留痕：`reports/sprint0/Sprint 0 需求预审与可测试性验证记录.md` |
| 归档日志与指标 | `reports/sprint0/agent-exp-logs/exp01_docker_dev.log`、`exp01_docker_preflight.log`、`xagent_e2e_dev.log`、`xagent_e2e_tester_int.log`、`metrics.json` |
| Docker EXP-01 隔离复测 | Docker Engine `29.10.2`；镜像 `hermes-agent:exp01`（`nousresearch/hermes-agent:v1.0.6`，digest `sha256:31757ca295c4f050a47c2712bf9f2dcb5bc5d0ce3478c9709aa730d81388638b`）；named volume `hermes-exp01-data-v2`（`10000:10000`、`0700`、`.env` `0600`）；Canary 泄露 = 0 |
| **Dev 工具链镜像 `hermes-dev:4.4`** | 基于 `hermes-agent:exp01` 构建（`script/agents/dev.Dockerfile`）；容器内实测 OpenJDK `25.0.5.1+2`、Maven `3.9.16`、Node `v26.12.1`、pnpm `11.16.0`，exit 0 |
| **`script/xagent.ps1` 端到端实测（`dev`）** | 2026-12-23 通过 `powershell.exe -NoProfile -ExecutionPolicy Bypass -File script/xagent.ps1 -Role dev -Task ...` 实测：**exit 0，耗时 51.5s**。验证 `/workspace/tests/qa-suite` 不存在（EXIT 2）、`/workspace/deliverable/connectivity` 写入被拒（`Read-only file system`，EXIT 1）、`openapi-simulation.v1.json` 可读（OpenAPI 3.0.3 / 12 paths / 15 operations）、JDK 25/Maven 3.9.16/Node 26.12.1/pnpm 11.16.0 就绪；证据：`reports/sprint0/agent-exp-logs/xagent_e2e_dev.log` |
| **`script/xagent.ps1` 端到端实测（`tester-int`）** | 2026-12-23 串行执行 `script/xagent.ps1 -Role tester-int -Task ...` 实测：**exit 0，耗时 95.1s**。验证 `/workspace/deliverable` 不存在（EXIT 2，实现目录对测试物理隔离）、`openapi-simulation.v1.json` 与 `templates/交付与度量模板集.md` 可读、`/workspace/tests/qa-suite/integration/` 可写且清理干净；同时脚本已自动同步 `.env` 与 `max_turns: 16`、`background_review.enabled: false`、`write_approval: true` 配置。证据：`reports/sprint0/agent-exp-logs/xagent_e2e_tester_int.log` |
| **制品差异说明** | 本地源码 commit `860dfed437d320f2bc77bf5e107bf0004d640f56` 与官方镜像 `nousresearch/hermes-agent:v1.0.6`（upstream `bfc3c81c`）版本同为 1.0.6 但非同一次构建；运行统一使用固定镜像 `hermes-agent:exp01` / `hermes-dev:4.4` |
| **后续 Sprint 1 跟踪边界** | ① Linux/macOS 宿主机运行与容器网络出口策略按需在 CI/Linux 宿主机补验；② `ba`/`scrum-master`/`tester-reg-a`/`tester-reg-b` 首次进入 Sprint 1 真实任务时随 `xagent.{ps1,sh}` 自动初始化 Profile 并留痕 |

**底座封板结论**：`dev` 与 `tester-int` 双向物理目录隔离、工具链镜像与 `script/xagent.ps1` 端到端串行启动均已真实通过，多 Agent 底座**正式封板**。

## 区块 4 Sprint 0 首批过程改进项（3 条）

| # | 改进项 | 事实依据 | Sprint 1 验收方式 | 责任人 |
| --- | --- | --- | --- | --- |
| 1 | 用 Docker 选择性挂载 + `0700` named volume 替代宿主机共享工作区与 Windows bind mount | 首轮 Windows bind mount Profile 权限 `0777` 被 Hermes 拒绝；改 named volume + `chown 10000:10000`、`0700` 后通过，且 `dev` / `tester-int` 双向隔离均已通过 `xagent.ps1` 端到端实测 | Sprint 1 全程通过 `script/xagent.{ps1,sh}` 启动各角色，严禁绕过脚本直接挂载仓库根目录 | `dev` + `scrum-master` |
| 2 | 统一管理镜像与构建环境陷阱（`.dockerignore`、Windows `@argfile`、环境变量过滤） | Sprint 0 实测 `4.4.1` 单机 Docker 启动时连续暴露了无 `.dockerignore`、Windows `install.sh` 命令行超长、`xcontainers` 导出含括号宿主变量、上游 `dashboards.json` 损坏 PNG Base64 四个基线缺陷 | 上述 4 项修复已固化入仓库并回归通过；Sprint 1 新增 `simulation-service` 镜像构建与 Compose 编排沿用同一规范并接入 CI | `dev` + `scrum-master` |
| 3 | 固化单机串行执行与 `max_turns: 16` 配置基线，规避并发断连与过早截断 | 并发运行曾触发 `Gateway disconnected`（EXP-03）；`max_turns=8` 曾触发收尾前截断（EXP-04） | `xagent.{ps1,sh}` 已自动统一各角色 `max_turns: 16` 与 `write_approval: true`；`scrum-master` 每 Sprint 核查运行日志中的耗时、费用与截断记录 | `scrum-master` |

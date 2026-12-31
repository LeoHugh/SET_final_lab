> [Sprint 4 · 鲁瑞特的多实例仿真改造](SPRINT4.md) 包含 4.4.5 候选版、双 Core 实测、三轨回归及复现步骤。EC2 尚未放行。下文保留原版的说明。

# SConnect × PowSyBl 多 Agent 自动化软件工程流水线复现指南

本文档面向课程教师与助教，说明如何**将最初的课程作业文档与原始 `sconnect-4.4.1` 起始仓库喂入本多 Agent 工程框架**，自动驱动 6 个容器物理隔离角色完成 **Sprint 0 → Sprint 1（`4.4.2`）→ Sprint 2（`4.4.3`）→ Sprint 3（`4.4.4` GA）** 的端到端研发、测试、门禁审计与封板。

---

## 1. 流水线架构与交付清单

本框架采用 **「角色人格定义 + Docker 物理写边界隔离 + 端到端编排器 + 回合门禁审计」** 四层架构：

| 组件 | 路径 | 职责 |
| --- | --- | --- |
| 协作总章程与红线 | `AGENTS.md` | 定义 Git 分支（`feature/*` / `fix/*` + `--no-ff`）、TDD 红灯先行、零 `src/test/`、`connectivity/` 零改动、无人工签表与诚实红线 |
| 标准化交付模板 | `templates/交付与度量模板集.md` | 7 列用例、UC×TC 追溯矩阵、全属性缺陷单、三级阶段报告、McCall 11 因子评分表 |
| 6 个隔离角色定义 | `profiles/{ba,dev,tester-int,tester-reg-a,tester-reg-b,scrum-master}/` | 每个角色独立的 `SOUL.md` 与 `skills/` |
| 容器隔离运行时 | `script/xagent.{ps1,sh}`、`script/agents/dev.Dockerfile` | 精确 Bind Mount + `HERMES_WRITE_SAFE_ROOT`：测试角色完全不挂载 `deliverable/`（物理黑盒），`dev` 挂载 `connectivity/` 为只读 |
| 回合质检门禁 | `script/xcheck-turn.{ps1,sh}`、`script/check/turn_guard.py`、`script/check/*` | 每轮 Agent 完成后自动审计写边界、**静态用例库 1:N 纯净度（禁止混入执行状态）**、静态契约、脚本配对、命名规范与 Token 成本 |
| **端到端总编排器** | `script/agents/orchestrator/{run_pipeline.py,hermes_runner.py,prompts.py,generate_test_run.py}` | 接收 `--assignment-dir`（初始作业目录）与 `--repo`（初始 `4.4.1` 仓库），自动推进 4 个 Sprint 的全部 5 个 Stage，并在 Stage 4 自动循环联调、输出 1:N 带 `TC ID` 的 Test Run 执行结果表直至 EC1 三连全绿 |
| 脱敏模型配置模板 | `script/agents/.env.example` | 支持全角色统一模型，或为 `dev` 单独路由更强的编码模型 |
| 一键打包导出脚本 | `script/agents/export-submission.py` | 一键导出不含任何 API Key / 数据库口令的干净提交包与 SHA-256 清单 |

---

## 2. 环境与前置准备

### 2.1 宿主机要求
- **操作系统**：Windows 11（Docker Desktop + WSL2，建议 `.wslconfig` 内存 ≥ 20 GB）或 Linux / macOS（内存 ≥ 16 GB）
- **工具**：Docker（含 Compose v2）、Git、Python 3.10+

### 2.2 准备基础 Agent 镜像（2 枚，全部基于公开镜像，无需传输大体积 tar 包）
1. 拉取公开的基础 Hermes 镜像 `nousresearch/hermes-agent:v1.0.6` 并打上本地约定标签 `hermes-agent:exp01`：
   ```bash
   # 官方源：
   docker pull nousresearch/hermes-agent:v1.0.6
   docker tag nousresearch/hermes-agent:v1.0.6 hermes-agent:exp01

   # 国内镜像加速（二选一）：
   docker pull docker.m.daocloud.io/nousresearch/hermes-agent:v1.0.6
   docker tag docker.m.daocloud.io/nousresearch/hermes-agent:v1.0.6 hermes-agent:exp01
   ```
2. 基于 `hermes-agent:exp01` 构建开发角色工具链镜像 `hermes-dev:4.4`（含 JDK 25、Maven 3.9.16、pnpm 11.16.0）：
   ```bash
   docker build -f script/agents/dev.Dockerfile -t hermes-dev:4.4 .
   ```
> 其余基础设施与运行时基础镜像（`postgres:16-alpine`、`cassandra:4.1`、`apache/kafka:3.9.0`、`redis:7-alpine`、`zookeeper:3.9`、`eclipse-temurin:25-jre`、`nginx:1.27-alpine`、`python:3.12-slim`）均为公开官方镜像，Docker 会自动拉取。

### 2.3 配置大模型 API Key（脱敏槽位）
复制模板并填入自己的 API Key（支持 DeepSeek、OpenAI、OpenRouter、Anthropic、Gemini 等）：
```bash
cp script/agents/.env.example script/agents/.env
# 编辑 script/agents/.env，填写 LLM_PROVIDER / LLM_MODEL / LLM_API_KEY
# 可选：取消注释 DEV_LLM_* 为 dev 角色单独配置更强的编码模型
```

---

## 3. 喂入初始作业并运行复现

假设：
- 复现者准备好的初始作业要求目录放在：`<ASSIGNMENT_DIR>`（可选，本提交包本身不含任何课程讲义或录音）
- 原始未修改的 SConnect `4.4.1` 起始仓库放在目录：`<STARTER_REPO>`

### 第 1 步：零费用预检（`--dry-run`）
校验 Git 仓库、Docker 守护进程、双 Agent 镜像、作业目录、模型配置，并打印完整 Sprint 0–3 执行 DAG（不发起任何 LLM 调用、不修改仓库）：
```bash
python script/agents/orchestrator/run_pipeline.py \
  --repo "<STARTER_REPO>" \
  --assignment-dir "<ASSIGNMENT_DIR>" \
  --env-file script/agents/.env \
  --dry-run
```

### 第 2 步：启动端到端全流程（Sprint 0 → Sprint 3 / `4.4.4` GA）
加 `--bootstrap-harness` 会自动把 `AGENTS.md`、`templates/`、`profiles/` 与 `script/` 门禁脚本注入干净的 `4.4.1` 起始仓库，然后按严格单角色串行隔离模式依次跑完：
- **Stage 1（`ba`）**：读取 `/workspace/assignment/` 与既有契约，冻结 `sprintN-backlog.md`；
- **Stage 2（`tester-int` / `tester-reg-a` / `tester-reg-b` → `scrum-master`）**：三轨 TDD 用例与红灯脚本先于代码落盘，SM 审计并签发 `stage2-tdd-gate.md`（`GO`）；
- **Stage 3（`dev`）**：黑盒实现纵向切片与 1:1 单元测试（热容器复用零冷启动，每个切片独立 `feature/*` 分支 `--no-ff` 合并）；
- **Stage 4（Docker 联调 + 有界自修复循环）**：运行 EC1 门禁（`E-1 ~ E-14`），若失败则自动将真实日志回喂 `dev` 在 `fix/*` 分支修复并重跑，直至连续 3 次 `RC=0`；
- **Stage 5（`scrum-master`）**：基于真实日志输出缺陷台账、三级阶段报告（含 McCall 11 因子）与封板基线，并打不可变 Tag（`4.4.1 → rc-4.4.2/4.4.2 → rc-4.4.3/4.4.3 → rc-4.4.4/4.4.4`）。

```bash
python script/agents/orchestrator/run_pipeline.py \
  --repo "<STARTER_REPO>" \
  --assignment-dir "<ASSIGNMENT_DIR>" \
  --env-file script/agents/.env \
  --bootstrap-harness \
  --sprints 0,1,2,3
```
> 提示：也支持分阶段执行，例如仅跑单个 Sprint：`--sprints 1` 或 `--sprints 2,3`。

### 第 3 步：验证最终产物
流水线完成后，可直接在 `<STARTER_REPO>` 中启动 `4.4.4` 全栈并跑独立验收：
```bash
bash script/xinfra.sh up
APP_IMAGE=sconnect/app:4.4.4 \
WEBCONSOLE_IMAGE=sconnect/webconsole:4.4.4 \
SIMULATION_IMAGE=sconnect/simulation:4.4.4 \
bash script/xcontainers.sh up --seed

# 运行完整 4.4.4 EC1 准入冒烟（E-1 ~ E-14）
bash tests/qa-suite/ec1/smoke.sh
```

---

## 4. 一键打包提交物给老师

在当前仓库根目录执行导出脚本，会自动剔除真实 `.env`、`xaccount`、`__pycache__` 等敏感或缓存文件，并生成 `MANIFEST.sha256` 校验清单：

```bash
# 仅打包代码框架与文档（超轻量纯文本，约 38 个文件，无需任何镜像 tar 包）
python script/agents/export-submission.py --out ../sconnect-agent-factory-submission --force
```

---

## 5. 关于大模型非确定性与参考基线（Golden Reference）的说明

1. **过程与门禁等价复现**：由于大语言模型生成具有概率随机性，重新喂入原始作业后产出的代码在局部变量名、注释措辞或 Git Commit SHA 上不会逐字节相同；但在 `AGENTS.md`、冻结契约、`xcheck-turn` 写边界审计与 TDD/EC1/HA/安全硬门禁的约束下，流水线**可稳定复现同等架构边界、全部 18 个 PBI 能力、37/37 UC 覆盖与全绿门禁结论**。
2. **参考基线对照**：随提交附带的已完成仓库（`4.4.1 → 4.4.2 → 4.4.3 → 4.4.4`，`main` 最新封板 Tag `4.4.4`）以及 `reports/sprint{1,2,3}/` 全量归档日志，可作为本次流水线完整实跑的 Golden Reference 对照验收。
3. **本组实际运行说明**：在 Sprint 1–2 全程及 Sprint 3 Stage 1–2，全部角色由 Hermes + DeepSeek 在隔离容器内运行；在 Sprint 3 Stage 3 及后期因外部 DeepSeek API 额度/可用性受限，`dev` 与收尾阶段切换为高能力主控模型直接执行（仍严格遵守 `--no-ff` 分支与 `xcheck-turn` 审计）。本编排器已通过 `DEV_LLM_*` 环境变量将该“高低模型路由”模式原生标准化，任何复现者只需在 `.env` 中配置任意兼容模型即可全自动跑通。

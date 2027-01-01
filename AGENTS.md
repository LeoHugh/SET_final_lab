# AGENTS.md — SConnect × PowSyBl 团队硬规则

> 适用于全部人类与 Agent。与任何长篇文档冲突时，以本文件 + 各 Profile 的 `SOUL.md` 为准。
> 基线：Sprint 0 封板（2026-12-23），原交付路径 `sconnect-4.4.1-SNAPSHOT → 4.4.4`。Sprint 4 目标为 `4.4.5`，只有通过 EC1/EC2 才能打发布标签。

## 1. 构建与代码基线（硬约束）

- 工具链：JDK 25（Temurin 25.0.5.1）、Maven 3.9.16、Spring Boot 3.5.15、Vue 3.5.41、Vite 8.2.2、Node ≥ 24.16.0。
- 模块布局：遵循 `doc/modules.md` 与 `doc/naming.md`；新增仿真服务直接落 `deliverable/productservices/src/pom.xml`（Maven `artifactId=simulation`，服务/Compose 名 `simulation-service`，镜像 `sconnect/simulation:<version>`），禁止新建 `deliverable/productservices/simulation-service/`；所有测试位于模块顶层 `test/`，仓库不存在 `src/test/`。
- 前端统一 `VITE_PORT=28100`；所有 `/api/simulation/**` 必须经 `core` 鉴权代理，禁止 Nginx 旁路。
- **禁止修改 `deliverable/connectivity/`**；不得改变 `deliverable/edgeruntime/` 既有行为。
- 主库仅允许 `core/dao` 写入；`simulation-service` 不得直连 PostgreSQL / Cassandra；禁止启用 PowSyBl Groovy 脚本。
- 版本只读：`4.4.1-SNAPSHOT`（基线）→ `4.4.2`（Sprint 1）→ `4.4.3`（Sprint 2）→ `4.4.4`（Sprint 3 / GA）。

- Sprint 4 集群配置放在 `deliverable/productservices/config/cluster/`。宿主编排器负责注入环境、构建、运行和证据归档。开发角色仍然不能写 `script/` 或读取 QA 文件，测试角色看不到 `deliverable/`。密钥由仓库外配置经标准输入注入角色卷，不进入命令行或交付包。

- **测试拓扑是交付验收维度（Sprint 3 补测起生效）**：`1 WebUI × 1 core × 2 仿真副本` 只证明「单入口串行化之后」的正确性，不能证明多入口并发下的正确性。凡涉及共享状态（在飞计数 / 限流容量、告警去重、任务终态写入、角色权限、WS 进度推送）的验收，必须同时给出 `2 WebUI × 2 core × 2 仿真副本` 拓扑下的用例。多实例拓扑由**测试侧 overlay** 编排（`tests/qa-suite/integration/topology/compose.topo-multi.yml`，随用例资产走），**不得为此修改 `script/deploy/` 下的编排文件，也不得修改冻结契约基线**；契约缺项（限流容量的作用域是全局还是每实例、入口幂等键）由 `ba` 在 `docs/02-requirements/` 补齐后再由 `dev` 实现。

## 2. 角色写入边界

| Profile | 只允许写 | 禁止 |
| --- | --- | --- |
| `ba` | `docs/02-requirements/` | 任何代码、测试、其他 docs |
| `dev` | `deliverable/`（`connectivity` 除外）及模块顶层 `test/`（仅 1:1 单元测试） | `tests/qa-suite/`、`connectivity`、`docs/02-requirements/` |
| `tester-int` | `tests/qa-suite/integration/` | `deliverable/`、`docs/02-requirements/` |
| `tester-reg-a` | `tests/qa-suite/regression-sconnect/`、`tests/qa-suite/ec1/` | `deliverable/`、融合测试目录 |
| `tester-reg-b` | `tests/qa-suite/regression-powsybl/` | `deliverable/`、融合测试目录 |
| `scrum-master` | `reports/`、`docs/04-baseline/`（基线与门禁记录） | `deliverable/`、`tests/`、`docs/02-requirements/` |

- 写入边界由启动脚本的挂载参数**物理强制**（`connectivity` 只读、各角色仅挂载自己的可写目录），不能只靠 Prompt 约束。
- Profile 源文件：`profiles/<role>/SOUL.md` 与 `profiles/<role>/skills/<skill>/SKILL.md`；启动脚本同步到 Profile：`/opt/data/profiles/<role>/`（属主 `10000:10000`，Profile 目录 `0700`，SOUL 与 `.env` `0600`）。
- 产物格式一律引用 `templates/交付与度量模板集.md` 第 X 节；流程、门禁、分支与生命周期一律引用 `docs/03-process/流程与配置管理手册.md`。

## 3. Agent 镜像与挂载命令

- Dev 镜像：`hermes-dev:4.4`（`script/agents/dev.Dockerfile`，基于 `hermes-agent:exp01`，叠加 JDK 25、Maven 3.9.16、Node ≥24.16.0 与 pnpm）；`hermes-agent:exp01` 实测无 Java/Maven/pnpm，不得直接用于 Dev 构建。禁止使用 `latest`。
- 统一启动：`powershell -ExecutionPolicy Bypass -File script/xagent.ps1 -Role dev -Task "<任务描述>"`（Linux/macOS：`bash script/xagent.sh -r dev -t "<任务描述>"`）；其他角色同理，脚本按角色生成最小挂载集合、初始化 Profile（`max_turns: 16`）并为 `dev` 挂载持久化 Maven 缓存卷 `sconnect-dev-m2`（`/opt/data/.m2`），为 `tester-*` 启用 `host.docker.internal`。
- 回合验尸与 Git 保护：首次克隆/开工前运行 `script/xgit-init.{ps1,sh}` 启用 `script/git-hooks/pre-commit`（拦截直接在 `main` 提交与 `src/test/` 误建）；每个 Hermes 回合结束后在宿主机运行 `script/xcheck-turn.{ps1,sh} -Role <role> -Sprint <sprint> -Label <label>` 自动验越界、跑静态 CI 并采集 `metrics.json`。
- Profile 必须使用 named volume `hermes-exp01-data-v2` 挂到 `/opt/data`：属主 `10000:10000`、Profile 目录 `0700`、`.env` `0600`；**禁止 Windows bind mount 作为 Profile**。
- Dev 只读挂载 `docs/`、`templates/`、`AGENTS.md` 与 `deliverable/connectivity/`；可写挂载 `deliverable/`；**不挂载 `tests/qa-suite/`**；不挂载仓库根目录。等价命令如下（在仓库根执行）：

```powershell
$REPO = (Get-Location).Path
docker run --rm --name hermes-dev `
  --mount "type=volume,source=hermes-exp01-data-v2,target=/opt/data" `
  --mount "type=bind,source=$REPO\deliverable,target=/workspace/deliverable" `
  --mount "type=bind,source=$REPO\deliverable\connectivity,target=/workspace/deliverable/connectivity,readonly" `
  --mount "type=bind,source=$REPO\docs,target=/workspace/docs,readonly" `
  --mount "type=bind,source=$REPO\templates,target=/workspace/templates,readonly" `
  --mount "type=bind,source=$REPO\AGENTS.md,target=/workspace/AGENTS.md,readonly" `
  --workdir /workspace `
  hermes-dev:4.4 hermes -p dev -z "<任务描述>" --yolo
```

- 首次初始化 Profile（只做一次）：`docker run --rm -v hermes-exp01-data-v2:/opt/data hermes-agent:exp01 sh -lc "mkdir -p /opt/data/profiles/dev && chown -R 10000:10000 /opt/data && chmod 700 /opt/data/profiles/dev"`；启动脚本负责把 `SOUL.md` 与 `skills/` 同步进该目录。
- 单机同一时刻只运行 1 个 Agent（串行），避免并发断连与异常费用。

## 4. 测试先行的串行流转与质量门禁

- 固定闭环（逻辑测试先行，物理仍单机串行）：
  1. `ba` 冻结需求/契约 →
  2. `tester-*` 按契约先编写测试用例与**失败红灯脚本**（Dev 不可见 `tests/qa-suite/`） →
  3. `dev` 按契约实现 + 1:1 单元测试 →
  4. `scrum-master` 核对契约 Mapping →
  5. `tester-*` 执行测试/回归、提交缺陷 →
  6. `dev` 修复缺陷 →
  7. `scrum-master` 核对 EC1 / EC2 并出报告。
- 上游产物未齐不得启动下游；第 2 步用例与红灯脚本必须先于第 3 步落盘；测试失败退回 `dev`；`scrum-master` 只按 `docs/03-process/流程与配置管理手册.md` 表 2 核对 EC1 / EC2，不代替测试执行。
- 阶段门禁点：需求/架构基线 → EC1 准入 → Sprint 评审 / EC2 准出 → 发布封板；所有门禁以真实执行命令、退出码与归档日志为放行依据（不设人工签表环节）。
- **测试资产 1:N 分离硬规则（用例库与执行结果彻底解耦）**：
  - **静态测试用例库**（`tests/qa-suite/**/test-cases-*.md`）是跨 Sprint/多轮回归复用的长期资产，**严禁在用例表或文件头写入任何瞬时执行状态或测试结果**（如 `待红灯`、`待执行`、`已通过`、`PASS`/`FAIL` 状态标签）；由 `script/check/turn_guard.py` 在回合门禁自动拦截。
  - **动态测试执行结果（Test Run）** 必须按「版本 + 执行轮次」独立落盘至 `reports/<sprint>/test-runs/run-<version>-<round>.md`（模板见 `templates/交付与度量模板集.md` 第 2.5 节），且**每条执行记录必须显式携带对应的 `TC ID`、来源用例文件、预期断言、本轮实测结果、判定（`PASS/FAIL/SKIP/BLOCKED/NOT_EXECUTED`）、证据日志路径与关联 `BUG ID`**，形成清晰的 `1 条用例 : N 轮执行结果` 追溯关系。

- **测试拓扑硬规则**：部署拓扑是一个测试维度，不是性能参数。`1×1`（1 WebUI × 1 core × 2 副本）、`1×2`、`2×2`（2 WebUI × 2 core × 2 副本）三种拓扑必须各自有用例；EC1 / EC2 报告必须显式声明本次执行的拓扑覆盖，**缺少拓扑覆盖不得判定 EC 通过**。
  - 现有 `<= 200 ms 间隔` 的「近同时」提交只覆盖到达时间相邻，不覆盖真实并发；拓扑维度用例须用无间隔并发提交（多会话同时发出）复验容量边界（如容量 24 的第 24/25 个请求）。
  - 多实例拓扑用例**不纳入 EC1 冒烟**（保持 `<= 180 s` 预算），只进 Sprint 全量回归；执行入口为 `tests/qa-suite/integration/harness-multitopology.sh --topology multi`。
  - 拓扑维度用例在当前实现上红灯时，按缺陷闭环登记 `BUG-<模块>-<四位序号>`，**禁止修改断言或收窄拓扑迁就实现**；环境不具备（无 2 core 编排能力）时，执行记录如实写 `BLOCKED` 并附补测命令。

## 5. 诚实红线

- **未执行命令严禁声称通过。** 结论必须附命令、退出码与关键输出；未执行就写“未执行”，并注明原因与补测命令。
- 不得用 Stub/Mock 结果冒充真实求解；Stub/Mock 必须显式标注并限定在对应 Sprint 边界，Sprint 3 零 Mock。
- 不得伪造日志、哈希、覆盖率、截图或签署；引用证据必须给可复查路径。

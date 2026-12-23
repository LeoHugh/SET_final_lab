# Sprint 1（4.4.2）轨道 A — 集成与契约测试（tester-int）

目录内容：

| 文件 | 作用 |
| --- | --- |
| `test-cases-sprint1.md` | Sprint 1 轨道 A 标准用例表（7 列，`TC-SIMINT-001` ~ `TC-SIMINT-227`）+ 第 2 节 `UC(MF/AF) × TC` 追溯矩阵（Sprint 1 Gap = 0） |
| `run.sh` | 对应上述用例的可执行红灯/回归脚本（`--list` / `--group <A-1..A-14\|BVA\|all>`） |
| `README.md` | 本文件：用例分布、运行说明、Stage 2 红灯验证记录 |
| `.gitkeep` | 目录占位（目录本身必须存在但不要求有运行产物） |

> 写入边界：本目录是 `tester-int` 唯一可写目录；脚本不修改 `deliverable/`、`docs/02-requirements/`、
> `deliverable/connectivity/`。运行产物（`simint-logs/`、`*.log`）一律不入库——用 `SIM_LOG_DIR`
> 指定仓库外的临时目录，默认落在 `${TMPDIR:-/tmp}/simint-logs`。

## 1. 用例分布统计（TC-SIMINT-001 ~ TC-SIMINT-227，合计 227 条）

| 分组 | 用例数 | TC 编号区间 |
| --- | --- | --- |
| A-1 OpenAPI 契约与响应 schema 校验（12 paths / 15 operations） | 7 | TC-SIMINT-001 ~ TC-SIMINT-007 |
| A-2 状态机（PENDING → RUNNING → SUCCEEDED/FAILED，终态不可回退） | 9 | TC-SIMINT-008 ~ TC-SIMINT-016 |
| A-3 Kafka 契约（sim.task.req / sim.task.res，Key=taskId，schemaVersion=1.0，<1MB） | 8 | TC-SIMINT-017 ~ TC-SIMINT-024 |
| A-4 幂等与重复消费（按 taskId 幂等、不重复求解/写库/告警） | 4 | TC-SIMINT-025 ~ TC-SIMINT-028 |
| A-5 模型校验与哈希（SIM-400-003，objectKey 路径穿越拒绝） | 4 | TC-SIMINT-029 ~ TC-SIMINT-032 |
| A-6 错误码与 HTTP 映射（Sprint 1 可达 SIM-xxx 逐项触发；错误信封格式） | 17 | TC-SIMINT-033 ~ TC-SIMINT-049 |
| A-7 RBAC 矩阵（契约 §7.2：4 角色 × 端点组） | 20 | TC-SIMINT-050 ~ TC-SIMINT-069 |
| A-8 租户隔离（跨租户 403 SIM-403-002；列表按租户过滤） | 6 | TC-SIMINT-070 ~ TC-SIMINT-075 |
| A-9 能力开关（11 项）、Stub 501 清单（5 行）与判定优先级 P1~P6 | 19 | TC-SIMINT-076 ~ TC-SIMINT-094 |
| A-10 内部端点（/internal/simulation/v1/**，X-Internal-Token，Sprint 1 仅 3 端点） | 8 | TC-SIMINT-095 ~ TC-SIMINT-102 |
| A-11 WebSocket 推送（/api/ws SIMULATION_TASK_STATUS，与 REST 一致） | 4 | TC-SIMINT-103 ~ TC-SIMINT-106 |
| A-12 SC_SIM_ALERT_STUB=true 越限 Mock 事件（§3.5 规则 1~9，16 字段） | 8 | TC-SIMINT-107 ~ TC-SIMINT-114 |
| A-13 存储与构建依赖隔离（共享存储路径、独立构建、依赖树、镜像 Tag、目录约束） | 10 | TC-SIMINT-115 ~ TC-SIMINT-124 |
| A-14 性能（NFR-01：登录+菜单 P95 ≤ 500ms；IEEE_14/30 AC 端到端 P95 ≤ 2s） | 4 | TC-SIMINT-125 ~ TC-SIMINT-128 |
| 6N+1 鲁棒边界（N=6，37 条 = 1 条全 nominal 基线 + 6 变量 × 6 边界值） | 37 | TC-SIMINT-129 ~ TC-SIMINT-165 |
| 非连续域等价类与耦合隐藏边界（name / taskType / mode / slackBusId / modelId / caseCode / page·size / generateDiagram / adjustments / 耦合） | 36 | TC-SIMINT-166 ~ TC-SIMINT-201 |
| 模型生命周期与分页（UC-03 AF3 逻辑软删除与历史追溯） | 6 | TC-SIMINT-202 ~ TC-SIMINT-207 |
| Pairwise 多参数组合（mode × builtInCase × loadScale × generateDiagram，2×3×3×2 覆盖全部二因子对） | 9 | TC-SIMINT-208 ~ TC-SIMINT-216 |
| PBI-01 角色与迁移（UC-08）与统一登录/动态导航（UC-01 门户） | 11 | TC-SIMINT-217 ~ TC-SIMINT-227 |
| **合计** | **227** | TC-SIMINT-001 ~ TC-SIMINT-227 |

口径说明：

- `A-1 ~ A-14` 分组共 128 条（7+9+8+4+4+17+20+6+19+8+4+8+10+4），加 6N+1（37）、非连续/耦合（36）、
  生命周期（6）、Pairwise（9）、PBI/统一登录（11）后合计 **227 条**，编号连续不重复。
- 设计方法：等价类划分、6N+1 鲁棒边界（N=6：tolerance / maxIterations / loadScale /
  branchLoadingLimitPercent / voltageLimits.minPu / voltageLimits.maxPu）、Pairwise 组合；
  每条用例覆盖 MF 与 AF1~AF3 中至少一条 UC 路径。
- Sprint 1 门禁路径 17 条（UC-01 MF/AF1/AF2/AF3、UC-02 MF/AF1/AF3、UC-03 MF/AF3、UC-04 MF/AF1/AF2/AF3、
  UC-07 MF/AF2、UC-08 MF/AF2）→ **全部 Covered，Gap = 0，Blocked = 0**（明细见
  `test-cases-sprint1.md` 第 2 节矩阵与 §2.1 追溯统计）。
- Sprint 2/3 路径（如 TIMEOUT、上传、N-1、SVG、取消、限流、UC-09/UC-10）在 Sprint 1 标 N/A，
  仅验证其 Sprint 1 契约表现（`501` + `SIM-501-001`、`generateDiagram=true` 被忽略、不触发 `TIMEOUT`）。

## 2. `run.sh` 运行说明

约定：每项断言输出 `[ok]` 或 `[FAIL]`；任一 `[FAIL]` 时打印失败清单并以 **非零退出码（1）** 退出，
全部通过才 `RESULT: PASS (exit 0)`；参数错误退出码 2。缺少服务/凭据/转储的断言一律记 `[FAIL]` 并标注
「待执行」，**绝不记为通过**（AGENTS.md §5 诚实红线）。

### 2.1 基本用法

```bash
cd /workspace/tests/qa-suite/integration

# 只列出分组名
bash run.sh --list
# A-1 A-2 A-3 A-4 A-5 A-6 A-7 A-8 A-9 A-10 A-11 A-12 A-13 A-14 BVA all

# 跑单个分组（A-1..A-14 或 BVA），日志放仓库外
SIM_LOG_DIR=/tmp/simint-red bash run.sh --group A-1

# 跑全部
SIM_LOG_DIR=/tmp/simint-full bash run.sh --group all
```

- `--group <A-1..A-14|BVA|all>`：分组执行；脚本总是先跑 preflight（工具检查 + `core /actuator/health`
  + 四个角色登录），再进分组。
- `--list`：打印分组名后立即退出（exit 0，不创建日志目录）。
- `-h|--help`：打印 `run.sh` 头部说明。
- 未知参数/未知分组：退出码 2。

### 2.2 环境变量（全部）

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `SIM_CORE_URL` | `http://localhost:28280` | core 网关地址（dev 部署：`http://localhost:28180`） |
| `SIM_FRONTEND_URL` | `http://localhost:28200` | 前端入口（dev `VITE_PORT=28100`） |
| `SIM_INTERNAL_URL` | `http://localhost:28193` | simulation-service 内部端点（A-10） |
| `SIM_INTERNAL_TOKEN` | 空 | 内部端点 `X-Internal-Token`（A-10/A-9 features） |
| `SIM_ENGINEER_USER` / `SIM_ENGINEER_PASS` | 空 | `SIMULATION_ENGINEER` 账号 |
| `SIM_CUSTOMER_USER` / `SIM_CUSTOMER_PASS` | 空 | `CUSTOMER_USER` 账号（A-6/A-7 403 用例） |
| `SIM_TENANT_USER` / `SIM_TENANT_PASS` | 空 | `TENANT_ADMIN` 或跨租户第二租户账号（A-6/A-7/A-8） |
| `SIM_SYSADMIN_USER` / `SIM_SYSADMIN_PASS` | 空 | 可选，`SYS_ADMIN` 账号（A-7 行） |
| `SIM_REPO_ROOT` | 脚本上三级目录 | 静态检查根（A-13/A-9 开关核对/A-10 明文扫描） |
| `SIM_STORAGE_DIR` | 空 | 共享存储目录（A-5/A-6/A-13 篡改与哈希复核） |
| `SIM_CORE_LOG` | 空 | core 结构化日志文件（A-12 Mock 事件） |
| `SIM_KAFKA_DUMP_DIR` | 空 | Kafka 消费转储目录（A-3/A-4），内含 `sim.task.req.jsonl` / `sim.task.res.jsonl`（A-4 另需 `dup-taskids.txt`） |
| `SIM_ALLOW_DISRUPTIVE` | `0` | 置 `1` 才允许停止服务类破坏性用例（A-6 `SIM-503-001`） |
| `SIM_LOG_DIR` | `${TMPDIR:-/tmp}/simint-logs` | 证据日志目录；**不写入仓库**。脚本在此生成 `_simint_assert.py`、`curl.err` 与各 `*.json` 响应体 |

### 2.3 服务端口

| 端口 | 组件 | 备注 |
| --- | --- | --- |
| 28100 | 前端（webconsole，`VITE_PORT=28100`） | 统一登录/动态导航入口 |
| 28180 | core（dev 部署） | 通过 `SIM_CORE_URL` 覆盖 |
| 28280 | core（默认，`SIM_CORE_URL` 默认值） | 所有 `/api/simulation/**` 经 core 鉴权代理 |
| 28193 | simulation-service 内部端点（`SIM_INTERNAL_URL` 默认值） | 仅 `/internal/simulation/v1/**` |

### 2.4 Sprint 1 的 11 项 `SC_SIM_*` 默认开关

来源：`docs/02-requirements/contracts/simulation-flags.defaults.env`（A-9 静态逐项核对与运行期
`EngineInfo.features` 校验均以此为准）。

| # | 开关 | Sprint 1 默认值 |
| --- | --- | --- |
| 1 | `SC_SIM_CUSTOM_MODEL_ENABLED` | `false` |
| 2 | `SC_SIM_ADJUSTMENTS_ENABLED` | `false` |
| 3 | `SC_SIM_N1_ENABLED` | `false` |
| 4 | `SC_SIM_DIAGRAM_ENABLED` | `false` |
| 5 | `SC_SIM_CANCEL_ENABLED` | `false` |
| 6 | `SC_SIM_TIMEOUT_ENABLED` | `false` |
| 7 | `SC_SIM_ALERT_STUB` | `true` |
| 8 | `SC_SIM_RATE_LIMIT_ENABLED` | `false` |
| 9 | `SC_SIM_MAX_CONCURRENT` | `2` |
| 10 | `SC_SIM_QUEUE_CAPACITY` | `10` |
| 11 | `SC_SIM_TASK_TIMEOUT_SECONDS` | `60` |

对应 Sprint 1 契约表现：上传 / adjustments / N-1 / diagram / cancel 均 `501` + `SIM-501-001`；
`generateDiagram=true` 被忽略不报 501；`SC_SIM_TIMEOUT_ENABLED=false` 时任务不被置 `TIMEOUT`。

## 3. Stage 2 红灯验证（真实执行记录）

目的：在 `dev` 尚未交付（4.4.1 基线、`core` 未运行）时，确认 `run.sh` 能**快速真实红灯退出**，
且不在仓库内遗留 `simint-logs` 目录。以下命令均在 `/workspace/tests/qa-suite/integration` 下真实执行。

### 3.1 语法检查

```bash
bash -n /workspace/tests/qa-suite/integration/run.sh
```

实测退出码：`0`（无语法错误）。

### 3.2 A-1 分组红灯（含日志目录外置）

```bash
SIM_LOG_DIR=/tmp/simint-red bash /workspace/tests/qa-suite/integration/run.sh --group A-1
```

实测结果（本机无 `core` 运行）：

- 退出码：`1`；耗时约 `1s`（`curl` 加 `--connect-timeout 3` 后连接被拒即返回，`got 000`）。
- 关键输出：
  - `[ok] PRE 工具 curl 可用` / `[ok] PRE 工具 python3 可用`
  - `[FAIL] PRE core /actuator/health != 200 (got 000) :: 服务未运行（4.4.1 基线预期红灯）`
  - 汇总行：`分组: A-1  通过: 2  失败: 22`，末行 `RESULT: FAIL (exit 1)`
- 证据日志全部落在 `/tmp/simint-red/`（`_simint_assert.py`、`curl.err`），
  仓库内 `/workspace/tests/qa-suite/integration/` 只剩 `run.sh`、`test-cases-sprint1.md`、`README.md`、`.gitkeep`，
  **无 `simint-logs` 目录**，也无 `baseline-red-4.4.1.log`（临时运行产物已清除，不再入库）。

### 3.3 其它实测记录

```bash
bash /workspace/tests/qa-suite/integration/run.sh --list
# 输出: A-1 A-2 A-3 A-4 A-5 A-6 A-7 A-8 A-9 A-10 A-11 A-12 A-13 A-14 BVA all   exit 0
```

```bash
SIM_CORE_URL=http://127.0.0.1:28280 bash /workspace/tests/qa-suite/integration/run.sh --group BVA
# exit 1（未取得 modelId，BVA 记 [FAIL] 待执行）；默认日志目录落在 ${TMPDIR}/simint-logs（仓库外）
```

### 3.4 Stage 2 → Stage 3 的后续口径

- 上述红灯为**基线预期**：`dev` 交付 4.4.2 后，由 `tester-int` 以真实环境变量（四个账号 JWT、
  `SIM_INTERNAL_TOKEN`、`SIM_STORAGE_DIR`、`SIM_KAFKA_DUMP_DIR`、`SIM_CORE_LOG`）重跑 `--group all`，
  按 `templates/交付与度量模板集.md` 第 3 节登记全属性缺陷单（`BUG-<模块>-<四位序号>`）。
- 任何未实际执行或缺少必需环境的断言一律保留 `[FAIL]` + 「待执行」，不得改预期迁就实现（AGENTS.md §5）。

## 4. Sprint 2（4.4.3）Stage 2 交接摘要

> 本节为 Sprint 2 轨道 A（`run-sprint2.sh`）Stage 2 落盘记录；第 1~3 节 Sprint 1 原文保留不动。

### 4.1 交付物

| 文件 | 作用 |
| --- | --- |
| `test-cases-sprint2.md` | Sprint 2 用例表：**297 条**，`TC-SIMINT-228` ~ `TC-SIMINT-524`，7 列标准格式，编号连续；含第 2 节 `UC(MF/AF) × TC` 追溯矩阵 |
| `run-sprint2.sh` | 对应执行器：分组 `A-S2-1` ~ `A-S2-18`；支持 `--fixtures-only` / `--group <A-S2-N[,A-S2-M|a..b]>` / `--list` / `--help` |
| `fixtures-sprint2/` | **19 个夹具** + `manifest.json`（记录每个夹具 `file` / `sha256` / `sizeBytes`，由 `--fixtures-only` 逐项复核）+ `generate_fixtures.py` 生成器 |

夹具构成：`sample-valid.xiidm` / `sample-valid.cdf` / `sample-valid.m`（三格式正例）、`synthetic-200.xiidm`（规模与 6N+1/孤岛）、
`adjustments-valid.json` / `adjustments-invalid.json`、`contingencies-valid.json` / `contingencies-islanding.json` /
`contingencies-invalid.json`、`xxe-doctype.xiidm` / `xxe-param.xiidm` / `xxe-xinclude.xiidm` / `xxe-doctype.cdf`（4 类 XXE/DOCTYPE）、
`malformed.xiidm` / `empty.xiidm`、4 类恶意 SVG（`malicious-svg-script.svg` / `malicious-svg-onload.svg` /
`malicious-svg-js-href.svg` / `malicious-svg-foreignobject.svg`）。

写入边界：脚本只写 `$SIM_LOG_DIR`（默认 `${TMPDIR:-/tmp}/simint-s2-logs`，仓库外）与本目录；不改 `deliverable/`、
`docs/02-requirements/`、`deliverable/connectivity/`。

### 4.2 第二租户自动初始化（`init_tenant_b`，A-S2-14 跨租户 403 前置）

- 优先使用外部提供的 `SIM_TENANT_B_TOKEN`（非空则跳过初始化，直接作为租户 B JWT）。
- 否则用预检取得的 `SYS_ADMIN` JWT：`POST /api/tenant` 创建 `tenant-b`（失败/已存在时 `GET /api/tenant` 按名称复用），
  再 `POST /api/user` 创建 `sim-b@sconnect.org`（角色 `SIMULATION_ENGINEER`，`tenantId` 指向 tenant-b），
  从创建响应或 `GET /api/user/{id}` 取 `activationLink` 并调用 `POST /api/noauth/activate`（回退 GET 激活链接），
  最后用 `SIM_TENANT_B_USER` / 默认口令 `simulation` 登录取得 `TOK_B`。
- 全过程写入 `$SIM_LOG_DIR/tenant-b-init.log`；任一环节失败则 A-S2-14 记 `[FAIL]`（不跳过、不伪造通过）。

### 4.3 Stage 2 真实执行记录（2026-12-23，本机无 core/simulation-service 运行）

在 `/workspace/tests/qa-suite/integration` 下依次真实执行：

```bash
bash -n /workspace/tests/qa-suite/integration/run-sprint2.sh
# 退出码 0（无语法错误）

bash /workspace/tests/qa-suite/integration/run-sprint2.sh --fixtures-only
# 退出码 0；[i] 夹具校验 通过=24 失败=0；夹具校验汇总: PASS=24  FAIL=0；RESULT: PASS (exit 0)
# 覆盖：manifest.json 合法且 19 项、19 个夹具 SHA-256+sizeBytes 一致、synthetic-200.xiidm load>=200 且 line>=200、
#       4 类恶意 SVG + 4 类 XXE/DOCTYPE 载荷、用例表 297 行 7 列连续 228..524、脚本纯 LF 且 bash -n 通过、
#       无大写 grep -R、Sprint 1 存量 227 条基线完整

SIM_LOG_DIR=/tmp/simint-s2-smoke bash /workspace/tests/qa-suite/integration/run-sprint2.sh --group A-S2-1
# 退出码 1（真实红灯）；日志落在 /tmp/simint-s2-smoke（fixtures-only.log / curl.err / login-*.hdr / _simint_s2.py）
# 关键输出：--------- 分组 A-S2-1 --------- / 组 A-S2-1 结果: ok=0 fail=10 /
#           Sprint 2 集成测试汇总: PASS=26  FAIL=17 / RESULT: FAIL (exit 1)
# 红灯原因（如实）：core /actuator/health、simulation-service /actuator/health、webconsole 均不可达（got 000），
#   四个角色登录失败，上传返回 000（期望 201），无 modelId 故 GET /models/{modelId} 记「待执行」。
```

### 4.4 本轮修正（脚本内，均为测试侧）

1. 自定义数组变量 `GROUPS` 全量改名 `SEL_GROUPS`（与 bash 只读内置数组 `GROUPS` 冲突，会污染脚本状态）；
   文件保持纯 LF（CR 字节数 = 0）。
2. `write_pyhelper()` 中 Python 断言助手分发由 `CMDS[sys.argv[1]](sys.argv)` 修正为 `CMDS[sys.argv[1]](sys.argv[1:])`：
   原写法把命令名本身当作第一个参数，导致所有 `pyv` 断言（如 `verify_model` / `cases` / `p95`）报
   `missing file: <命令名>` 的假失败。修正后以 `_simint_s2.py cases ...` 复测返回 297（Sprint 2）/ 227（Sprint 1），
   `taskid` / `eq` / `features_true` 在合成 JSON 上返回正确值（退出码 0）。

### 4.5 Stage 3 待办口径

`dev` 交付 4.4.3 且服务就绪后，以真实环境变量（`SIM_INTERNAL_TOKEN`、`SIM_STORAGE_DIR`、第二租户凭据或
`SIM_TENANT_B_TOKEN`）重跑 `bash run-sprint2.sh`（全量 A-S2-1 ~ A-S2-18），任一组失败即退回 `dev`，
并按 `templates/交付与度量模板集.md` 第 3 节登记全属性缺陷单；未执行或缺环境的断言保持 `[FAIL]` +「待执行」，
不得改预期迁就实现（AGENTS.md §5）。

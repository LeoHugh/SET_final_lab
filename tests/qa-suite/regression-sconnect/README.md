# tester-reg-a 回归与 EC1 冒烟资产说明

> 归属：`tester-reg-a`；写入边界：`tests/qa-suite/regression-sconnect/` 与 `tests/qa-suite/ec1/`。
> 依据：`docs/02-requirements/sprint1-backlog.md` §4.3、`docs/03-process/流程与配置管理手册.md` 表 2、`templates/交付与度量模板集.md` 第 1/2/3 节。
> 阶段状态：Stage 2 测试先行已落盘；`4.4.1` 原功能回归与 EC1 冒烟断言对运行中服务的完整执行留待 Sprint 1 联调 / 门禁阶段，未执行项不写“通过”。

## 1. 资产清单

| 文件 | 用途 |
| --- | --- |
| `tests/qa-suite/regression-sconnect/test-cases-sprint1.md` | 第 1 节 7 列标准用例表（`TC-REGA-001~031` + `TC-EC1-001~017`）与第 2 节 UC × TC 覆盖追溯矩阵 |
| `tests/qa-suite/regression-sconnect/run.sh` | `4.4.1` 原功能回归执行脚本（组 `B-1~B-8`，支持 `--group` / `--list`） |
| `tests/qa-suite/regression-sconnect/README.md` | 本说明：用例分布、运行命令、环境变量、实测命令与退出码 |
| `tests/qa-suite/ec1/smoke.sh` | EC1 准入冒烟门禁（完整模式 `E-1~E-9` 真实阻断断言；`--fixtures-only` 严格夹具校验） |
| `tests/qa-suite/ec1/smoke.ps1` | Windows 入口，转发 `smoke.sh`（支持 `-FixturesOnly`） |

## 2. 用例分布统计（Gap = 0）

| 分类 | 编号范围 | 数量 | 对应契约/门禁 |
| --- | --- | --- | --- |
| B-1 认证与账号 | `TC-REGA-001 ~ TC-REGA-005` | 5 | `4.4.1` 登录/JWT/三角色/负向/管理侧账号 |
| B-2 设备与遥测 | `TC-REGA-006 ~ TC-REGA-010` | 5 | 设备创建、凭证、HTTP 遥测 `temperature=42` 回读、时序窗口 |
| B-3 协议接入与只读保护 | `TC-REGA-011 ~ TC-REGA-014` | 4 | HTTP/MQTT/CoAP/LwM2M/SNMP 冒烟与 `connectivity` 只读保护 |
| B-4 规则链与平台告警 | `TC-REGA-015 ~ TC-REGA-017` | 3 | 规则链、告警、告警规则/计算字段列表 |
| B-5 看板前端与原 WS | `TC-REGA-018 ~ TC-REGA-022` | 5 | webconsole 前门/healthz/`/api` 代理、看板、`/api/ws` 101 |
| B-6 边缘与后台服务 | `TC-REGA-023 ~ TC-REGA-025` | 3 | `edgeruntime`、`integration-executor`、`report` |
| B-7 数据库与初始化 | `TC-REGA-026 ~ TC-REGA-028` | 3 | 109 张表基线、迁移幂等、种子数据 |
| B-8 部署入口与健康检查 | `TC-REGA-029 ~ TC-REGA-031` | 3 | core health、Swagger UI、`xcontainers.sh smoke` 入口 |
| EC1 冒烟 `E-1~E-9` | `TC-EC1-001 ~ TC-EC1-017` | 17 | 环境/镜像、既有基线、仿真角色登录、内置列表、实例化、AC 潮流闭环、结果容差、越权 `SIM-403-001`、汇总与耗时 |
| **合计** | `TC-REGA-001~031` + `TC-EC1-001~017` | **48** | **Gap = 0，Blocked = 0** |

EC1 扩展点对应关系：`E-1` = `TC-EC1-001~004`（4）；`E-2` = `TC-EC1-005~007`（3）；`E-3` = `TC-EC1-008`（1）；`E-4` = `TC-EC1-009`（1）；`E-5` = `TC-EC1-010`（1）；`E-6` = `TC-EC1-011~012`（2）；`E-7` = `TC-EC1-013~014`（2）；`E-8` = `TC-EC1-015`（1）；`E-9` = `TC-EC1-016~017`（2）。

## 3. 运行命令

### 3.1 `4.4.1` 原功能回归（`run.sh`）

```bash
bash tests/qa-suite/regression-sconnect/run.sh                  # 运行全部组 B-1 ~ B-8
bash tests/qa-suite/regression-sconnect/run.sh --group B-2      # 只运行指定组
bash tests/qa-suite/regression-sconnect/run.sh --list           # 列出组与 TC 编号
```

- 退出码：`0` = 全部检查通过；`1` = 任一检查失败（阻断流水线）；`2` = 参数错误。
- 日志：默认写入 `${TMPDIR:-/tmp}/rega-logs/regression-<timestamp>.log`，响应临时体在脚本结束自动删除，不在仓库目录留临时文件。
- 只读复用：`script/deploy/scenarios.py`（如 `alarm` / `rulechain` 场景）与时序查询端点仅只读引用，不修改原脚本。

### 3.2 EC1 冒烟（`ec1/smoke.sh` 与 `ec1/smoke.ps1`）

```bash
bash tests/qa-suite/ec1/smoke.sh                 # 完整模式 E-1 ~ E-9（真实阻断断言，无 [skip]）
bash tests/qa-suite/ec1/smoke.sh --fixtures-only # 仅严格校验 10 项 IEEE 夹具
powershell -ExecutionPolicy Bypass -File tests/qa-suite/ec1/smoke.ps1            # Windows 转发 smoke.sh
powershell -ExecutionPolicy Bypass -File tests/qa-suite/ec1/smoke.ps1 -FixturesOnly
```

- `--fixtures-only` 为**严格校验**：检查 `$repo_root/tests/qa-suite/regression-powsybl/ieee` 下 10 个文件（`manifest.json`、`ieee14cdf.txt`、`ieee30cdf.txt`、`ieee118cdf.txt`、`ieee14-ac-baseline.json`、`ieee14-dc-baseline.json`、`ieee30-ac-baseline.json`、`ieee30-dc-baseline.json`、`ieee118-ac-baseline.json`、`ieee118-dc-baseline.json`），目录缺失或任一文件缺失一律 `[FAIL]` 并 `exit 1`，绝不静默 `exit 0`。
- 完整模式 `E-1~E-9` 全部为阻断断言：鉴权请求头同时携带 `X-Authorization: Bearer <jwt>` 与 `Authorization: Bearer <jwt>`；`curl` 统一 `--connect-timeout 3 --max-time 10`；JSON 解析优先 `python3`（无 `python3` 时回退轻量正则/`awk`/`base64`）；响应临时文件由 `mktemp` 建在 `${TMPDIR:-/tmp}` 并在 `EXIT` trap 中清理。
- 完整模式 `E-9` 统计 wall-clock，超过 `180s` 记 `[FAIL]`，任一失败打印失败数与失败项清单并 `exit 1`。

### 3.3 环境变量

`run.sh`：

| 环境变量 | 默认值 | 说明 |
| --- | --- | --- |
| `REGA_CORE_URL` | `http://localhost:28280` | core 基地址（dev 为 `28180`） |
| `REGA_FRONTEND_URL` | `http://localhost:28200` | webconsole 基地址 |
| `REGA_TENANT_USER` / `REGA_TENANT_PASS` | `tenant@sconnect.org` / `tenant` | 租户管理员账号 |
| `REGA_SYSADMIN_USER` / `REGA_SYSADMIN_PASS` | `admin@sconnect.org` / `admin` | 系统管理员账号 |
| `REGA_CUSTOMER_USER` / `REGA_CUSTOMER_PASS` | `customer@sconnect.org` / `customer` | 普通用户账号 |
| `REGA_LOG_DIR` | `${TMPDIR:-/tmp}/rega-logs` | 日志与连接层基线目录 |
| `REGA_HTTP_TRANSPORT_URL` | `http://localhost:28281` | connectivity HTTP 传输 |
| `REGA_SWAGGER_URL` | `http://localhost:28288` | Swagger UI |
| `REGA_EDGE_URL` | `http://localhost:28290` | edgeruntime |
| `REGA_EXECUTOR_URL` | `http://localhost:28291` | integration-executor |
| `REGA_REPORT_URL` | `http://localhost:28292` | report 服务 |
| `REGA_MQTT_HOST` / `REGA_MQTT_PORT` | `127.0.0.1` / `28260` | MQTT 监听（dev 为 `1883`） |
| `REGA_COAP_PORT` / `REGA_LWM2M_PORT` / `REGA_SNMP_PORT` | `5683` / `5685` / `1620` | UDP 协议监听 |
| `REGA_PG_HOST` / `REGA_PG_PORT` / `REGA_PG_DB` / `REGA_PG_USER` / `REGA_PG_PASS` | `localhost` / `28250` / `sconnect` / `postgres` / `postgres` | PostgreSQL 主库 |
| `REGA_MIGRATE_CMD` | 空（未设置则 `TC-REGA-027` 失败） | B-7 迁移幂等命令（连续执行两次均须 exit 0） |
| `REGA_CONNECTIVITY_BASELINE` | `$REGA_LOG_DIR/connectivity-baseline.sha256` | 连接层只读保护哈希基线文件 |

`ec1/smoke.sh`（`smoke.ps1` 继承同名环境变量）：

| 环境变量 | 默认值 | 说明 |
| --- | --- | --- |
| `EC1_CORE_URL` | `http://localhost:28280` | core 基地址 |
| `EC1_FRONTEND_URL` | `http://localhost:28200` | webconsole 基地址 |
| `EC1_HTTP_TRANSPORT_URL` | `http://localhost:28281` | connectivity HTTP 传输 health |
| `EC1_TENANT_USER` / `EC1_TENANT_PASSWORD` | `tenant@sconnect.org` / `tenant` | 租户账号（`E-2`） |
| `EC1_SIM_USER` / `EC1_SIM_PASSWORD` | `simulation@sconnect.org` / `simulation` | `SIMULATION_ENGINEER` 账号（`E-3`） |
| `EC1_CUSTOMER_USER` / `EC1_CUSTOMER_PASSWORD` | `customer@sconnect.org` / `customer` | `CUSTOMER_USER` 账号（`E-8`） |
| `EC1_SIM_HEALTH_URL` | 空 | simulation-service health URL；未设置且 docker 不可用时 `E-1` 明确 `[FAIL]`，docker 可用时回退容器健康检查 |
| `EC1_IEEE_FIXTURES_DIR` | `$repo/tests/qa-suite/regression-powsybl/ieee` | 夹具目录覆盖（默认即宿主机完整仓库路径） |

## 4. 实测记录（本容器真实执行，命令 + 退出码）

> 环境说明：本轨沙箱容器**刻意未挂载** `tests/qa-suite/regression-powsybl/`（属 `tester-reg-b` 写入边界），且无运行中的 SConnect 服务；因此 `--fixtures-only` 与完整模式在本容器均按设计真实红灯 `exit 1`。`--fixtures-only` 的绿灯（10/10）由宿主机 CI 与 `script/xcheck-turn` 在挂载完整仓库后执行验证；本容器仅用临时目录做脚本逻辑自测（不写入仓库）。

| # | 命令 | 退出码 | 关键输出 / 说明 |
| --- | --- | --- | --- |
| 1 | `chmod +x /workspace/tests/qa-suite/regression-sconnect/run.sh /workspace/tests/qa-suite/ec1/smoke.sh` | `0` | 两个脚本均为可执行（`run.sh` `-rwxr-xr-x`，`smoke.sh` `-rwxrwxrwx`） |
| 2 | `bash -n /workspace/tests/qa-suite/regression-sconnect/run.sh` | `0` | 语法检查通过，无输出 |
| 3 | `bash -n /workspace/tests/qa-suite/ec1/smoke.sh` | `0` | 语法检查通过，无输出 |
| 4 | `bash /workspace/tests/qa-suite/regression-sconnect/run.sh --list` | `0` | 列出 `B-1 ~ B-8` 与 `all` 共 9 行组清单（`B-1` 认证与账号 … `B-8` 部署入口与健康检查） |
| 5 | `bash /workspace/tests/qa-suite/ec1/smoke.sh` | `1` | 完整模式 13 项 `[FAIL]`，wall-clock `0s`（首次实测 `1s`），输出失败项清单并 `exit 1`；失败项覆盖 `E-1`（core/connectivity/simulation health）、`E-2`（夹具目录未挂载 + core/login/webconsole）、`E-3`、`E-4~E-7`（依赖阻断）、`E-8`、`E-9` 计时通过（`[ok] E-9 wall-clock 0s <= 180s`） |
| 6 | `bash /workspace/tests/qa-suite/ec1/smoke.sh --fixtures-only` | `1` | 严格校验红灯：`[FAIL] fixtures IEEE fixtures directory missing: /workspace/tests/qa-suite/regression-powsybl/ieee`，`ec1-smoke: 1 check(s) failed (fixtures-only)` |
| 7 | 临时目录自测（`EC1_IEEE_FIXTURES_DIR=<mktemp>` 放 10 个占位文件后执行 `smoke.sh --fixtures-only`） | `0` | 逻辑绿灯：`ec1-smoke: fixtures ok (10/10)`；删除其中 1 个文件后重跑退出码 `1`（`[FAIL] ... ieee118-dc-baseline.json` 缺失），验证“任一缺失即 FAIL” |
| 8 | `find /workspace -name 'ec1-smoke-body.*' -o -name 'last-body-*' -o -name '*.tmp'` | `0` | 无输出：仓库内无残留临时文件 |
| 9 | `grep -c $'\r'`（`run.sh`、`smoke.sh`、`smoke.ps1`、`test-cases-sprint1.md`） | `0` | 四个文件 CR 计数均为 `0`（纯 LF） |

**待办（需运行中服务，本容器未执行）**：在部署好 `4.4.2` 单机 Docker 堆栈的宿主机上执行完整回归 `bash tests/qa-suite/regression-sconnect/run.sh` 与 EC1 冒烟 `bash tests/qa-suite/ec1/smoke.sh`（连续 3 次均须 `exit 0` 且单次 wall-clock ≤ `180s`，见 `AC-06-3`），并归档命令、退出码、日志路径与 `deliverable/connectivity/` 基线哈希；届时按 `templates/交付与度量模板集.md` 第 3 节登记缺陷单（Detection Stage 标“回归”或“EC1”），退化立即退回 `dev`。


---

# Sprint 2（4.4.3）Stage 2 交接摘要

> 归属：`tester-reg-a`；写入目录：`tests/qa-suite/regression-sconnect/`、`tests/qa-suite/ec1/`。
> 基线：`sconnect-4.4.2` → `sconnect-4.4.3`；用例与追溯矩阵见同目录 `test-cases-sprint2.md`（7 列标准表 + 第 2 节覆盖矩阵）。
> 本摘要不修改 Sprint 1 既有资产与结论，仅追加 Sprint 2 测试先行交付与自检实测记录。

## 1. Sprint 2 新增用例（57 条，连续编号、无重号）

| 编号段 | 条数 | 归属组 / 冒烟阶段 | 覆盖内容 |
| --- | --- | --- | --- |
| `TC-REGA-032 ~ TC-REGA-036` | 5 | `B-S2-1` | 4.4.1 原功能累积零退化回归（认证/账号、设备/HTTP 遥测、协议监听与 `connectivity/` 只读保护、规则链/告警/看板/WS、后台服务与数据库迁移幂等） |
| `TC-REGA-037 ~ TC-REGA-049` | 13 | `B-S2-2` / `B-S2-3` | 4.4.2 仿真基线回归（`SIMULATION_ENGINEER` 登录与角色、内置算例 `IEEE_14/30/118`、`IEEE_14` 实例化与 AC/DC 潮流数值基线、任务分页、`/api/ws` 101、`CUSTOMER_USER` 403 `SIM-403-001`、跨租户 403 `SIM-403-002`、篡改/缺失令牌 401 `SIM-401-001`、四角色矩阵）与累积汇总（退出码/日志/连接层基线哈希） |
| `TC-REGA-050 ~ TC-REGA-051` | 2 | `B-S2-4` | `ec1/smoke.sh` 连续 3 次 `exit 0` 与每次 wall-clock `<= 180s` |
| `TC-REGA-052 ~ TC-REGA-053` | 2 | `B-S2-5` | `sconnect-edge-1` 容器 `running`/`healthy`、边缘健康 `200 UP`、`sconnect_edge` 独立库表数 `>= 1` 且 `public.queue` 存在、`smoke.sh` 含边缘健康断言 |
| `TC-REGA-054 ~ TC-REGA-057` | 4 | `B-S2-6` | `SC_SIM_ALERT_STUB=false` 下原规则链/告警/计算字段 200、只读复用 `script/deploy/scenarios.py alarm`（exit 0）、越限任务新增告警数 `== violations` 长度且 `> 0`、告警可追溯 `taskId`/`violationId` 且原设备告警不串扰、无 Mock 告警落点 |
| `TC-EC1-018 ~ TC-EC1-048` | 31 | `E-1 ~ E-10` | EC1 冒烟扩展（服务与 KLU 自检、4.4.3 镜像与无 latest、11 项夹具、统一登录与 RBAC、引擎能力发现、上传模型闭环、N-1 3 故障、SVG 零 XSS、终态取消 `409 SIM-409-001`、真实越限告警 1:1、汇总退出码与 180s 时限） |

合计新增 **57 条**（`TC-REGA-032 ~ TC-REGA-057` 共 26 条 + `TC-EC1-018 ~ TC-EC1-048` 共 31 条），已登记 `test-cases-sprint2.md` 第 2 节覆盖矩阵（UC-01~UC-07、PBI-06/07/09/10/11/12）。

## 2. `ec1/smoke.sh` 升级要点（E-1 ~ E-10）

- `--fixtures-only`：严格校验 `tests/qa-suite/regression-powsybl/ieee` 下 10 项 IEEE 夹具（`ieee{14,30,118}cdf.txt`、`ieee{14,30,118}-{ac,dc}-baseline.json`、`manifest.json`）与 `tests/qa-suite/ec1/fixtures/ec1-sample.xiidm`（存在、`1 <= sizeBytes <= 5120`），任一缺失或体积非法即 `[FAIL]` + `exit 1`。
- `E-1`：`core`、`connectivity` HTTP 传输、`webconsole`、`edge` 健康；`simulation-service` 健康含 **KLU 自检**（`EC1_SIM_HEALTH_URL` 或 docker 容器 health/exec 探测）；docker 运行镜像必须含 `sconnect/simulation:4.4.3` 且无 `:latest`/未打标签镜像。
- `E-2`：11 项夹具；`tenant@sconnect.org` 登录；`webconsole` 200；`SIMULATION_ENGINEER` 登录（默认 `sim@sconnect.org/simulation`，支持 `EC1_SIM_USER` / `EC1_SIM_PASSWORD` 覆盖，JWT 含角色）；`GET /api/simulation/models/built-in` 含 `IEEE_14/30/118`；实例化 `IEEE_14`；AC 潮流 `totalLossMw=13.393272 ± 1e-4`；`CUSTOMER_USER` 越权 `403 + SIM-403-001`。
- `E-3`：`GET /internal/simulation/v1/engine`（`EC1_SIM_INTERNAL_URL` + `EC1_INTERNAL_TOKEN`），校验 `serviceVersion=4.4.3` 且 `features` 恰含 `customModelUpload`、`loadFlow`、`n1SecurityAnalysis`、`diagram`、`cancel` 五字段全 `true`；任一未提供则输出 `[skip]` 并以健康检查（含 KLU）回退。
- `E-4`：`POST /api/simulation/models` 上传 `ec1-sample.xiidm`（`file` + `name=ec1-sample`）→ `201`，`sourceType=UPLOAD`，响应 `sha256` 与本地文件字节实算一致。
- `E-5`：以上传模型提交 `LOAD_FLOW/AC` → `202` 轮询至 `SUCCEEDED`，任务详情 `modelSourceType=UPLOAD`。
- `E-6`：实例化 `IEEE_30` 并取潮流支路前 3 条 `branchId`，提交 `N1_SECURITY_ANALYSIS`（`C-001/C-002/C-003` 三条 `BRANCH` 故障）→ `202` 至 `SUCCEEDED`，`contingencyCount=3`。
- `E-7`：`generateDiagram=true` + `diagramType=SLD` 任务 `SUCCEEDED` 后 `GET .../diagram?type=SLD` → `200`、`Content-Type: image/svg+xml`、非空、含 `<svg>`，不含 `<script` / `onload=` / `javascript:` / `foreignObject`。
- `E-8`：对已 `SUCCEEDED` 任务 `POST .../cancel` → `409 + SIM-409-001`，且任务状态仍为 `SUCCEEDED`（终态不可回退）。
- `E-9`：提交 `branchLoadingLimitPercent=50.0` 越限任务至 `SUCCEEDED`；对比提交前后 `GET /api/alarms` 告警集合，新增告警数等于结果 `violations` 长度且 `> 0`，已有告警无删除/修改。
- `E-10`：汇总 PASS/FAIL 与失败项清单，总耗时 `<= 180s`；全过 `exit 0`，任一失败 `exit 1` 阻断流水线；所有临时文件落 `${TMPDIR:-/tmp}` 并由 EXIT trap 清理。

## 3. `run-sprint2.sh` 说明

- 严格使用变量 `SEL_GROUPS`（不使用 `GROUPS`）；递归检索一律小写 `grep -r --exclude-dir=node_modules --exclude-dir=.pnpm-store --exclude-dir=dist --exclude-dir=target --exclude-dir=.git`；日志落 `${TMPDIR:-/tmp}/rega-s2-logs/sprint2-<timestamp>.log`，退出码记录落同目录 `exit-codes-<timestamp>.txt`。
- `--fixtures-only`：校验 `test-cases-sprint2.md` 所有 TC 行均为 7 列、`TC-REGA-032..057`（26 条）与 `TC-EC1-018..048`（31 条）连续无重号、`ec1-sample.xiidm` 含 `iidm:network`、`ec1/smoke.sh` 与 `run-sprint2.sh` 纯 LF + `bash -n` 通过 + 无大写递归 grep 标志；全过 `exit 0`，否则 `exit 1`。
- 支持 `--group B-S2-1 .. B-S2-6` 与默认全量：`B-S2-1` 调 `run.sh` 全量 4.4.1 回归；`B-S2-2` 执行 4.4.2 仿真基线 API 断言（未就绪必真实红灯）；`B-S2-3` 累积汇总（退出码/日志/`deliverable/connectivity` 哈希）；`B-S2-4` 调 `ec1/smoke.sh` 连续 3 次（每次 `exit 0` 且 `<= 180s`）；`B-S2-5` 复核 `sconnect-edge-1` 容器/健康/`sconnect_edge` 库；`B-S2-6` 在 `SC_SIM_ALERT_STUB=false` 下复核原告警链路隔离并只读复用 `script/deploy/scenarios.py alarm`。
- 诚实红线：沙箱/未就绪环境不做任何跳过式假绿，服务不可达或 4.4.2 基线未通过一律真实 `[FAIL]` + `exit 1`。

## 4. 自检实测结果（本容器真实执行）

> 环境：轨道 B 沙箱无运行中的 SConnect 4.4.3 服务与 Docker daemon，且未挂载 `tests/qa-suite/regression-powsybl/`（属 `tester-reg-b` 写入边界），故完整模式与依赖 IEEE 夹具的检查按设计真实红灯。

| # | 命令 | 退出码 | 关键输出 |
| --- | --- | --- | --- |
| 1 | `bash -n /workspace/tests/qa-suite/ec1/smoke.sh` | `0` | 语法检查通过，无输出 |
| 2 | `bash -n /workspace/tests/qa-suite/regression-sconnect/run-sprint2.sh` | `0` | 语法检查通过，无输出 |
| 3 | `bash /workspace/tests/qa-suite/regression-sconnect/run-sprint2.sh --fixtures-only` | `0` | `test-cases-sprint2.md 7-column TC rows and continuous ids (TC-REGA-032..057=26 TC-EC1-018..048=31)`；`ec1-sample.xiidm contains iidm:network (1276 bytes)`；`smoke.sh` 与 `run-sprint2.sh` 均 `pure LF (0 CR bytes)`、`bash -n ok`、`no uppercase recursive grep flag`；`run-sprint2: fixtures-only self-check passed` |
| 4 | `bash /workspace/tests/qa-suite/ec1/smoke.sh --fixtures-only` | `1` | `[FAIL] fixtures IEEE fixtures directory missing: /workspace/tests/qa-suite/regression-powsybl/ieee`；`[ok] fixtures ec1-sample.xiidm present (1276 bytes, within 1..5120)`；严格阻断 `exit 1` |
| 5 | `bash /workspace/tests/qa-suite/ec1/smoke.sh` | `1` | 完整模式真实红灯，wall-clock `6s`（`[ok] E-10 wall-clock 6s <= 180s`），失败项覆盖 E-1~E-9（服务/容器/镜像/KLU/夹具与 API 依赖阻断），汇总 `ec1-smoke: wall-clock 6s, exit 1 (pipeline blocked)` |
| 6 | 字节检查（两个脚本 CR 计数与大写递归 grep 正则扫描） | `0` | `smoke.sh` 与 `run-sprint2.sh` CR 计数均为 `0`（纯 LF），未匹配大写递归 grep 标志；`run-sprint2.sh` 可执行（`-rwxr-xr-x`），`smoke.sh` 可执行（`-rwxrwxrwx`） |

**交接待办（需运行中 4.4.3 单机 Docker 堆栈与完整仓库挂载，本容器未执行）**：
1. 在部署好 `4.4.3` 堆栈的宿主机执行 `bash tests/qa-suite/regression-sconnect/run-sprint2.sh`，记录日志 `${TMPDIR:-/tmp}/rega-s2-logs/` 与退出码，要求全组通过（`exit 0`）；
2. 执行 `bash tests/qa-suite/ec1/smoke.sh` 连续 3 次，要求每次 `exit 0` 且 wall-clock `<= 180s`；
3. 实测失败项按 `templates/交付与度量模板集.md` 第 3 节全属性缺陷单登记，`Detection Stage` 标“回归”或“EC1”，发现退化立即退回 `dev` 修复后复测。

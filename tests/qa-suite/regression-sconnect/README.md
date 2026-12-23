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

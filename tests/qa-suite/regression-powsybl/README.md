# PowSyBl 回归套件（Sprint 1 / 4.4.2 — tester-reg-b，轨道 C）

> 目录：`tests/qa-suite/regression-powsybl/`
> 依据：`docs/02-requirements/sprint1-backlog.md`（§4.4/§4.6/§5）、`templates/交付与度量模板集.md`（第 1、2 节）、`AGENTS.md`
> 写入边界：本目录根下新增文件；`ieee/` 为 Sprint 0 冻结基准（10 个文件），**只读，不在本 Sprint 修改**。

## 1. 产物与用例统计

| 文件 | 说明 |
| --- | --- |
| `test-cases-sprint1.md` | 第 1 节 7 列用例表（`TC-REGB-001` ~ `TC-REGB-045`）+ 第 2 节 UC×TC 覆盖矩阵与 PBI 映射 |
| `compare_baseline.py` | 通用 `1e-4` 绝对/相对容差比较器、整数精确校验、升序校验、DC nullable 校验、越差证据输出、`--verify-manifest`；并含 builtin/model/engine/task-engine/health/nonconvergence 载荷校验与 C-6 自检 |
| `run.sh` | 红灯/回归执行脚本（`--group fixtures|C-1|C-2|C-3|C-4|C-5|C-6|all`、`--list`） |
| `README.md` | 本文件 |
| `ieee/`（只读） | 3 个 IEEE CDF 源 + 6 个 AC/DC 基线 JSON + `manifest.json` = 10 个冻结夹具 |

用例统计：共 **45** 条（P0 = 26，P1 = 19，P2 = 0）。
- C-1 内置算例身份/拓扑/哈希 + manifest：`TC-REGB-001..007`（7）
- C-2 引擎版本声明：`TC-REGB-008..010`（3）
- C-3 KLU 原生库与无头环境：`TC-REGB-011..014`（4）
- C-4 依赖与构建隔离：`TC-REGB-015..018`（4）
- C-5 AC/DC 数值基线 + 不收敛：`TC-REGB-019..043`（25）
- C-6 失败追溯证据：`TC-REGB-044..045`（2）

覆盖矩阵：UC-02 MF、UC-03 MF、UC-04 MF、UC-04 AF2 四行均 `Covered`；PBI-03/04/05/06 均 `Covered`；本轨 Sprint 1 `Gap = 0`、`Blocked = 0`。
范围说明：**N-1（`C-001..C-040`、`VariantManager` 复用）与 SLD/NAD SVG 零 XSS 回归属 Sprint 2（PBI-09/PBI-10），不在 Sprint 1 门禁内**，待 Sprint 2 启用后在本目录补充用例。

## 2. 容差与断言口径（冻结）

- 浮点：`|actual - expected| <= 1e-4` **或** `|actual - expected| / |expected| <= 1e-4`，满足其一即通过；禁止字符串化比对、禁止 round/floor 后比较。
- 整数：`busCount`、`branchCount`、`generatorCount`、`violationCount`、`contingencyCount`、`failedContingencyCount` 精确相等且为 JSON integer（`14` 而非 `14.0`）。
- 迭代：`iterationCount` 不锁定具体值；AC 断言 `1 <= iterationCount <= maxIterations`，DC 断言 `0 <= iterationCount <= maxIterations`（`ieee*-dc-baseline.json` 冻结 `iterationCount=0`）。
- 排序：`buses` 按 `busId` 严格升序、`branches` 按 `branchId` 严格升序且 ID 集合与基线完全相同。
- DC nullable：`voltageKv`/`voltagePu`/`angleDeg` 与 `qFromMvar`/`qToMvar` 字段必须存在，允许为 `null`；`angleDeg`、`pFromMw`/`pToMw`、网损仍按 `1e-4` 比对。
- 已知基线边界：Sprint 0 冻结快照未逐支路存储 `loadingPercent`（仅存 `p1Mw/q1Mvar/p2Mw/q2Mvar/lossPMw`），比较器校验该字段必存在、AC 为非负数且与流量自洽，并在日志注明无冻结期望值（见 TC-REGB-042）；共享存储字节级哈希需配置 `REGB_SHARED_STORAGE_DIR`，未配置时记 `[SKIP]`，绝不写通过。
- 数值基线固定值：`IEEE_14` AC loss `13.393272` / gen `272.393272` / load `259.0`；`IEEE_30` AC loss `17.551635` / gen `300.951635` / load `283.4`；`IEEE_118` AC loss `132.612554`；DC 网损 `0`；`maxIterations=1` + AC 必须 `FAILED` + `SIM-422-001` / `MAX_ITERATION_REACHED`，`GET .../result` 返回 `409` + `SIM-409-001`。

## 3. 运行方式

```bash
# 冻结夹具校验（离线，必须 exit 0）
bash tests/qa-suite/regression-powsybl/run.sh --group fixtures

# 列出分组
bash tests/qa-suite/regression-powsybl/run.sh --list

# 单组执行（对运行中的 4.4.2 服务；无服务时数秒内红灯 exit 1）
REGB_INTERNAL_TOKEN=<token> bash tests/qa-suite/regression-powsybl/run.sh --group C-1

# 全量 C-1~C-6（含 fixtures）
REGB_INTERNAL_TOKEN=<token> bash tests/qa-suite/regression-powsybl/run.sh

# 仅比较器（单结果 vs 冻结快照）
python3 tests/qa-suite/regression-powsybl/compare_baseline.py \
  --compare-result /path/result.json \
  --baseline tests/qa-suite/regression-powsybl/ieee/ieee14-ac-baseline.json \
  --case IEEE_14 --mode AC --trace-id <traceId> --result-path /path/result.json
```

`run.sh` 中所有 curl 统一 `--connect-timeout 3 --max-time 10`；`core` 请求同时携带 `X-Authorization: Bearer` 与 `Authorization: Bearer`；内部端点携带 `X-Internal-Token`。日志与响应产物写入 `${REGB_LOG_DIR:-${TMPDIR:-/tmp}/regb-logs}`（仓库内不留临时文件）。

## 4. 环境变量

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `REGB_CORE_URL` | `http://localhost:28280` | `core` 基地址（容器 demo；本地 dev 为 `28180`） |
| `REGB_INTERNAL_URL` | `http://localhost:28193` | `simulation-service` 内部地址（`/internal/simulation/v1/engine`、`/actuator/health`） |
| `REGB_INTERNAL_TOKEN` | 空 | `X-Internal-Token`；未设置时 C-2 直接 FAIL（不伪造） |
| `REGB_SIM_USER` / `REGB_SIM_PASS` | `tenant@sconnect.org` / `tenant` | 需具备 `SIMULATION_ENGINEER` 角色的登录账号（可覆盖为种子账号） |
| `REGB_REPO_ROOT` | 脚本上三级（`/workspace`） | C-3/C-4 静态检查根（`deliverable/` 未挂载时如实 FAIL/阻塞） |
| `REGB_LOG_DIR` | `${TMPDIR:-/tmp}/regb-logs` | 日志、响应 JSON、结果 JSON 归档目录 |
| `REGB_SHARED_STORAGE_DIR` | 空 | 可选共享存储根；配置后校验 `model.xiidm`/`result.json` 字节级 SHA-256 与 `resultSha256` |
| `REGB_TASK_TIMEOUT` | `60` | 单任务轮询超时秒数 |
| `REGB_POLL_INTERVAL` | `1` | 轮询间隔秒数 |

## 5. 实测记录（步骤 5，真实执行）

执行环境：本容器（WSL，`/workspace`，无运行中的 `4.4.2` core/simulation-service，`deliverable/` 未挂载），时间 2026-12-23 UTC。以下为真实命令、退出码与关键输出（日志位于 `${TMPDIR:-/tmp}/regb-logs`，即 `/opt/data/profiles/tester-reg-b/cache/scratch/regb-logs`）。

| # | 命令 | 退出码 | 关键输出 |
| --- | --- | --- | --- |
| 1 | `chmod +x /workspace/tests/qa-suite/regression-powsybl/run.sh /workspace/tests/qa-suite/regression-powsybl/compare_baseline.py` | `0` | 无输出 |
| 2 | `bash -n /workspace/tests/qa-suite/regression-powsybl/run.sh` | `0` | 无输出（语法检查通过） |
| 3 | `python3 -m py_compile /workspace/tests/qa-suite/regression-powsybl/compare_baseline.py` | `0` | 无输出（编译通过；`__pycache__` 已清理，仓库内无残留） |
| 4 | `bash /workspace/tests/qa-suite/regression-powsybl/run.sh --group fixtures` | `0` | `VERIFY_MANIFEST PASS dir=/workspace/tests/qa-suite/regression-powsybl/ieee files=10 checks=65 failures=0`；`[PASS] fixtures frozen ieee/ manifest: 10 files SHA-256 + topology counts verified`；`=== regb result=PASS exit=0` |
| 5 | `bash /workspace/tests/qa-suite/regression-powsybl/run.sh`（无运行中 4.4.2 服务） | `1` | `PASS=2 FAIL=8 SKIP=0`；`=== regb result=FAIL exit=1`，耗时约 0.67 s。失败项：C-1 `POST /api/auth/login -> HTTP 000`（core 不可达）及 C-1 跳过；C-2 `REGB_INTERNAL_TOKEN is not set`；C-3 `GET http://localhost:28193/actuator/health -> HTTP 000` 与 `deliverable/productservices/src/pom.xml not found`；C-4 `pom.xml not found`；C-5 login `HTTP 000` 及跳过；通过项：fixtures manifest（10 文件/65 检查）与 C-6 离线证据自检（`MISMATCH path=buses[VL10_0].voltagePu actual=1.060985 expected=1.050985 diff=0.01 traceId=SELFTEST-REGB-C6 resultPath=...`） |

补充离线自检（真实执行，非 Mock 求解）：`compare_baseline.compare_result` 对由冻结基线构造的 6 组（`IEEE_14/30/118` × AC/DC）合成结果比对，输出 `IEEE_14 AC mismatches= 0`、`IEEE_14 DC mismatches= 0`、`IEEE_30 AC mismatches= 0`、`IEEE_30 DC mismatches= 0`、`IEEE_118 AC mismatches= 0`、`IEEE_118 DC mismatches= 0`、`OFFLINE_POSITIVE_SANITY OK`（退出码 0）。该自检仅验证比较器本身无假阳性，**不代表任何 4.4.2 服务求解结果**；所有在线断言当前状态为“待红灯/待执行”，须在 `dev` 交付 4.4.2 服务后以 `REGB_INTERNAL_TOKEN=... bash run.sh` 重新执行并归档日志。

## 6. 冻结夹具 SHA-256（`ieee/`，只读复核，2026-12-23 实测）

| 文件 | SHA-256 |
| --- | --- |
| `ieee14cdf.txt` | `5448a83877c914b5bc8f3afaf7d723a9a14a18fcea942a70f7b2a9d051c9bde1` |
| `ieee30cdf.txt` | `e76397b725fc494be2c5d94aa8e64cd7014271a9bf66c53d517828f3eded3963` |
| `ieee118cdf.txt` | `50bb9863f6194cbb48c3dd8e65b09f87f5c8d174d59b7209c1fd9060cb330369` |
| `ieee14-ac-baseline.json` | `ab947ae59043ab05d395bc918b7fdf641f0bf2f2dfff421d633d3bc569ec46d7` |
| `ieee14-dc-baseline.json` | `be906494bf02679dfd3a9f0626960b6d7ce8bb6206436617eec153c71f78071e` |
| `ieee30-ac-baseline.json` | `16332cd7fd206daf8cfb0946eb397e82e3171ceb96e4df000038ff826f02de66` |
| `ieee30-dc-baseline.json` | `d6eb74afd2353c49010f02586a858fa887b1cfb68397efb46bb90c3228296e64` |
| `ieee118-ac-baseline.json` | `842c5c7613c2148756b288326315d31c6904ff5d521742ded9c154c06de5e4a8` |
| `ieee118-dc-baseline.json` | `23d8f889052a543994faad45e58d90b2481aedb7a8916047472dc1802974e54f` |
| `manifest.json` | `c4c216f4c1ddd3b187e774788b747c2da59f04a585df8928f506ecf084e1d55e` |

## 7. 缺陷登记口径

在线执行出现超容差或字段/版本/依赖违规时，按 `compare_baseline.py` 输出的 `MISMATCH path= actual= expected= diff= traceId= resultPath=`（及 `run.sh` 日志路径）作为证据，按 `templates/交付与度量模板集.md` 第 3 节全属性缺陷单登记为 `BUG-<模块>-<四位序号>`，`Detection Stage` 填写“PowSyBl 回归”。当前 Stage 2 尚未对运行中 4.4.2 服务执行在线用例，无新增缺陷单。

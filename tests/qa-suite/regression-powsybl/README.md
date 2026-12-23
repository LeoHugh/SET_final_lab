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

用例统计：共 **45** 条（P0 = 34，P1 = 11，P2 = 0）。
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

## 8. Sprint 2（4.4.3）Stage 2 交接摘要（2026-12-23，tester-reg-b）

### 8.1 新增测试用例（48 条）

- 文件：`tests/qa-suite/regression-powsybl/test-cases-sprint2.md`（保留 Sprint 1 `test-cases-sprint1.md` 原文，未改动）。
- 编号区间：`TC-REGB-046` ~ `TC-REGB-093`，共 **48** 条（P0 = 33，P1 = 15，P2 = 0），全部按 `templates/交付与度量模板集.md` 第 1 节 7 列标准表输出，状态为“待红灯 / 待执行”（Stage 2 测试先行，先于 `dev` 实现落盘）。
- 分组：`C-S2-1` 10 条（046..055，N-1 40 故障/孤岛/基态不收敛/引擎元数据/引用完整性）、`C-S2-2` 7 条（056..062，解析次数=1、40:1、P95、`VariantManager` 复用与变体生命周期）、`C-S2-3` 8 条（063..070，SLD/NAD 生成、diagram 端点语义、零 XSS、确定性 SHA-256、导出可复现）、`C-S2-4` 5 条（071..075，`tolerance=1e-6` 重建口径与 `1e-4` 断言、AC/DC 边界）、`C-S2-5` 6 条（076..081，§8.4 三类越限 × 三档 severity 重算）、`C-S2-6` 4 条（082..085，无头 AWT/字体/双平台节点结构）、`C-S2-7` 5 条（086..090，上传 XIIDM/CDF/MATPOWER 与 N-1 数值基线）、`C-S2-8` 3 条（091..093，Sprint 1 未执行项复跑与 `NOT_EXECUTED` 显式清单）。
- 第 2 节覆盖矩阵：10 行 UC 路径（UC-02 MF、UC-03 MF、UC-04 MF/AF2/AF3、UC-05 MF/AF2、UC-06 MF/AF1/AF3）全部 `Covered`，`Gap = 0`、`Blocked = 0`，48 条用例全部回链至少一条 UC 路径。Stage 2 自查中发现 48 行曾为 8 列（多出分组列 `C-S2-x`），已把分组并入第 2 列（`关联 UC / AC` 末尾附 `（组 C-S2-x）`）统一为 7 列，用例内容与断言未改写。

### 8.2 Sprint 2 新增夹具构造说明（`n1-sprint2/`）

- `n1-sprint2/ieee30-n1-40-contingencies.json`：以 `ieee/ieee30-ac-baseline.json` 的 41 条真实支路 ID 为来源，按基线支路顺序取前 40 条构造 `C-001..C-040`（第 41 条 `T28-27-1` 排除），全部 `elementType=BRANCH`、`elementId` 唯一且存在；用于 `N1_SECURITY_ANALYSIS` 40 故障扫描、变体复用（解析次数=1，40:1）与性能 P95 断言。
- `n1-sprint2/ieee30-n1-islanding.json`：由 `ieee/ieee30-ac-baseline.json` 的 41 条支路端点连接度（`bus1`/`bus2` 出现次数）确定性推导，度 = 1 的终端母线为 `VL11_0`、`VL13_0`、`VL26_0`，对应 3 条径向支路 `L9-11-1`、`L12-13-1`、`L25-26-1`，构造 `ISO-001..ISO-003` 三条孤岛故障；预期 `status=ISLANDED`、`iterationCount=null`、`violationCount=0`、`violationIds=[]`，其余故障继续扫描（AC-09-5）。夹具内记录完整 `construction` 方法与基线 SHA-256。
- `n1-sprint2/verify_sprint2.py`：离线校验器，提供 `--verify-fixtures`（夹具/用例/脚本/恶意 SVG 4 类载荷检测自检）、`--check-n1-result`、`--check-svg`。

### 8.3 本回合脚本修复（`run-sprint2.sh`）

- `svg_diagram_task` 输出由 `TAB` 改为空格分隔（`printf '%s %s'`），`group_c_s2_3` / `group_c_s2_6` 移除已不存在的 `DGM_LAST_SVG` 全局读取，统一 `res_pair="$(svg_diagram_task ...)"` + `read -r tid svg <<< "$res_pair"`，并补 `-z "$svg"` 空值判定。
- `group_c_s2_8` 第 961 行 `grep -c -E '^\s*[-|]\s*TC'` 改为 POSIX `'^[[:space:]]*[-|][[:space:]]*TC'`。
- 文件纯 LF（CR 字节 = 0），权限 `-rwxr-xr-x`（`chmod +x`）。

### 8.4 第 2 步三条自检命令（真实执行，2026-12-23 UTC）

执行环境：本容器（WSL，`/workspace`，无运行中 `4.4.3` 服务，`REGB_INTERNAL_TOKEN` 未设置）。日志位于 `/opt/data/profiles/tester-reg-b/cache/scratch/regb-s2-logs/`。

| # | 命令 | 退出码 | 关键输出 |
| --- | --- | --- | --- |
| 1 | `bash -n /workspace/tests/qa-suite/regression-powsybl/run-sprint2.sh` | `0` | 无输出（语法检查通过） |
| 2 | `python3 /workspace/tests/qa-suite/regression-powsybl/n1-sprint2/verify_sprint2.py --verify-fixtures` | `0` | `VERIFY_SPRINT2 mode=verify-fixtures checks_passed=72 failures=0`；`VERIFY_SPRINT2 result=PASS failures=0`；含 10 个冻结 `ieee/` 文件 SHA-256/拓扑计数、40 故障与 3 孤岛夹具自洽、7 列 48 条用例、脚本检查、SVG 4 类恶意载荷检出 |
| 3 | `bash /workspace/tests/qa-suite/regression-powsybl/run-sprint2.sh --fixtures-only` | `0` | `PASS=3 FAIL=0 SKIP=0`；`=== regb-s2 result=PASS exit=0`；日志 `.../s2-fixtures-20261223T191251Z.log` |

诚实声明：以上仅为 Stage 2 离线夹具/脚本/校验器自检，**不代表任何 4.4.3 服务真实求解结果**；`C-S2-1..C-S2-8` 在线断言仍为“待红灯 / 待执行”，待 `dev` 交付 4.4.3 服务后以 `REGB_INTERNAL_TOKEN=... bash run-sprint2.sh` 真实执行并归档证据；当前无新增缺陷单，无 Mock/Stub 求解结果。

### 8.5 资产哈希（SHA-256，本回合实测）

| 文件 | SHA-256 |
| --- | --- |
| `run-sprint2.sh` | `4f4fcb24060ebd96899c949de07cf840551bb1f48ab70c3666babb3dd9fcfa32` |
| `test-cases-sprint2.md` | `719863f3eca85ccc7e7069139281a9c2f6a7f9998e7571945156798adcc910da` |
| `n1-sprint2/verify_sprint2.py` | `1b112fd90261f02643954b2065093ab0be8322fef1c350e6cf89f3f7f5d91aa9` |
| `n1-sprint2/ieee30-n1-40-contingencies.json` | `ecc3f1e27b43784818ccfcf99dfd403edc92ae9b87bbf17510da590cf90155dc` |
| `n1-sprint2/ieee30-n1-islanding.json` | `90c9d1e56cd10df6c42a75825d08d2649b32a54944074ef1bd3ac53f8870c376` |

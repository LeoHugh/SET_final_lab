# SConnect 4.4.5（Sprint 4）Stage 3 契约 Mapping 静态复核

mapping=GO

> 范围：仅 PBI→UC(MF/AF)→TC 的**静态**映射核对（读 `docs/02-requirements/sprint4-backlog.md`、`reports/sprint4/stage2-tdd-gate.md`、`reports/sprint4/audit/stage2-tdd-audit.json` 与三轨 `test-cases-sprint4.md`）。不核对运行证据、不代替 EC1/EC2、**不宣称任何 live 用例已通过**。
> 编制：scrum-master（只写 `reports/sprint4/mapping.md`；未改 `tests/`、`docs/`、`deliverable/`）。
> 判定口径：模板集第 2 节 —— 每条 UC MF/AF 一行、`覆盖 TC ID` 必须是同轨第 1 节用例表内编号、`覆盖状态 ∈ {Covered/Gap/Blocked}`、Gap=0 且 Blocked=0、每条 TC 至少回链 1 条 UC 路径。

## 1. 复核输入与执行事实

| 字段 | 内容 |
| --- | --- |
| 复核时间 | 2026-12-30 16:22 UTC |
| 复核命令 | `python3 /opt/data/profiles/scrum-master/cache/scratch/s4_mapping_check.py`（只读解析三轨用例表 + 矩阵表 + audit JSON） |
| 退出码 / 判定 | **RC=0**；脚本输出 `verdict=GO`；stdout 归档 `/opt/data/profiles/scrum-master/cache/scratch/s4_mapping_check.json`（sha256 `36808e4407331358008f53d435b4a8bec708d68ed66bb36aac2d4ccedaae689b`） |
| 脚本 | `/opt/data/profiles/scrum-master/cache/scratch/s4_mapping_check.py`（sha256 `5c5bd30131dff943671024eca690a00ca12813da5c3571015d8ca12d9002b551`，角色私有暂存区，未落入受版本控制目录） |

| 输入文件 | sha256 |
| --- | --- |
| `docs/02-requirements/sprint4-backlog.md` | `54b61ca893e788086665f805f11e0b1161e6a18a23ecc14394a6cc8c6063e0b9` |
| `reports/sprint4/stage2-tdd-gate.md` | `a0454e2dcdcc64d845d5d1a96125db5a8a0bcfae08da3c8cdea2ab4f8f989cb3` |
| `reports/sprint4/audit/stage2-tdd-audit.json` | `b53b679a0f38f1290b5ef9872b3cb5345381c830f6e280ead3792bb7e194fe1c` |
| `tests/qa-suite/integration/test-cases-sprint4.md` | `b82bed25c2f22bb6b700efd68b690c42ef721c54fe492bb921d4437c93aad906` |
| `tests/qa-suite/regression-sconnect/test-cases-sprint4.md` | `a11b1a8a2ead2fcfd943bc7bfbe3cbd4767771bf3fd86bdce531db7885e1d605` |
| `tests/qa-suite/regression-powsybl/test-cases-sprint4.md` | `c02d41d7034ea62437a6f551e4da51063a70b72e330c89610c0f5e08266f3260` |

## 2. UC-11..14 MF/AF × 三轨 TC 静态映射（20 行，矩阵归属）

| UC | 路径 | 验收要点摘要（源自 backlog §3） | 轨道 A 集成 `TC-CLINT-*` | 轨道 B 回归A `TC-CLREG-*` | 轨道 C 回归B `TC-CLSIM-*` | 覆盖状态 | 备注（双向回链观察） |
| --- | --- | --- | --- | --- | --- | --- | --- |
| UC-11 | MF | 经 28200 登录并访问根路径/`/api`/WS；分发至 webconsole×2 与 core×2；`X-SC-Upstream` 可观测且脱敏 | `TC-CLINT-0001`, `TC-CLINT-0002`, `TC-CLINT-0003` | `TC-CLREG-0001`, `TC-CLREG-0002`, `TC-CLREG-0003`, `TC-CLREG-0004` | — | Covered | 两轨均有 TC 关联列显式回链 UC-11 MF |
| UC-11 | AF1 | 单 webconsole 停止，根路径由另一切换返回 200；静态资源与导航一致 | `TC-CLINT-0003` | `TC-CLREG-0006` | — | Covered | 轨道 A 仅拓扑前置、轨道 B `TC-CLREG-0006` 端到端；双向一致 |
| UC-11 | AF2 | core-1 停止，网关 ≤5 s 切 core-2；JWT 仍有效；`X-SC-Upstream` 变为 core-2 | `TC-CLINT-0002`, `TC-CLINT-0004` | — | — | Covered |  |
| UC-11 | AF3 | 两 core 均不可用 → 网关 `503` + `SIM-503-001`，不泄露内部地址/令牌；恢复自动可用 | `TC-CLINT-0001` | — | — | Covered |  |
| UC-11 | AF4 | 伪造 `X-SC-Upstream`/`tenantId`/角色被忽略或覆盖；无/篡改 JWT `401` + `SIM-401-001` | `TC-CLINT-0002`, `TC-CLINT-0004` | `TC-CLREG-0002`, `TC-CLREG-0003` | — | Covered | 轨道 B `TC-CLREG-0002` 仅矩阵归属（其关联列写 UC-11 AF1/UC-11 MF） |
| UC-12 | MF | DNS 返回健康副本；同步调用选健康实例；Kafka 消费组分摊；真实潮流完成 | `TC-CLINT-0003` | `TC-CLREG-0001`, `TC-CLREG-0005`, `TC-CLREG-0007` | `TC-CLSIM-0001`, `TC-CLSIM-0002`, `TC-CLSIM-0006` | Covered | 轨道 B `TC-CLREG-0005` 与轨道 C `TC-CLSIM-0006` 仅矩阵归属（见 §4 观测 2/3） |
| UC-12 | AF1 | 2→3→2 伸缩：地址/成员/容量 24→36→24 收敛，任务 0 丢失、新任务成功率 100% | `TC-CLINT-0006` | `TC-CLREG-0007` | — | Covered | 轨道 A 侧 `TC-CLINT-0006` 仅矩阵归属（其关联 UC 列未含 UC-12 AF1）；轨道 B `TC-CLREG-0007` 双向一致 |
| UC-12 | AF2 | 单仿真副本停止/恢复：≤5 s 摘除与重新入组，存活副本接管未确认任务，无永久 PENDING | `TC-CLINT-0003`, `TC-CLINT-0006` | `TC-CLREG-0006` | — | Covered | 轨道 A 侧 `TC-CLINT-0003`/`0006` 仅矩阵归属；轨道 B `TC-CLREG-0006` 双向一致 |
| UC-12 | AF3 | 同步健康实例耗尽：快速失败 `503` + `SIM-503-001`（≤2 s），不写库不发消息；无键 POST 不自动重放 | `TC-CLINT-0001`, `TC-CLINT-0007` | — | — | Covered | **反向回链缺失**：矩阵归属 `TC-CLINT-0001` / `TC-CLINT-0007`，两条 TC 的关联 UC 列未写 UC-12 AF3（见 §4 观测 1） |
| UC-12 | AF4 | 伸缩/重平衡期重复投递：同 `taskId` 幂等，结果文件/告警/状态不重复 | — | — | `TC-CLSIM-0006` | Covered |  |
| UC-13 | MF | 跨 core 登录与请求；撤权/角色/租户共享；Redis 原子全局限流；显式幂等；AOF；DB outbox | `TC-CLINT-0003`, `TC-CLINT-0004`, `TC-CLINT-0006`, `TC-CLINT-0007` | — | — | Covered | `TC-CLINT-0007` 仅矩阵归属；轨道 B `TC-CLREG-0001` 声明 UC-13 MF 但轨道 B 矩阵未列该行（归属由轨道 A 承担） |
| UC-13 | AF1 | 任一节点撤 `SIMULATION_ENGINEER` 后另一节点 ≤5 s 全仿真端点 `403` + `SIM-403-001`；跨租户 `403` + `SIM-403-002` | `TC-CLINT-0005` | `TC-CLREG-0003` | — | Covered |  |
| UC-13 | AF2 | 同键同载荷返回原响应/原 taskId；同键不同载荷 `409` + `SIM-409-001`；未带键不去重 | `TC-CLINT-0007` | — | — | Covered |  |
| UC-13 | AF3 | Redis 不可用/原子失败：fail-closed `503` + `SIM-503-001`，不落库、不超额放行；AOF 恢复后可续 | `TC-CLINT-0003`, `TC-CLINT-0006` | — | — | Covered | `TC-CLINT-0003` 仅矩阵归属 |
| UC-13 | AF4 | 跨节点并发提交/取消/重试竞争：计数精确、终态唯一、无丢失更新；无键请求不被代理去重 | `TC-CLINT-0006`, `TC-CLINT-0007` | — | `TC-CLSIM-0006` | Covered | 轨道 A 侧 `TC-CLINT-0006`/`0007` 仅矩阵归属；轨道 C `TC-CLSIM-0006` 双向一致 |
| UC-14 | MF | Core 切换、故障重试、重复交付幂等后真实潮流/N-1 结果与基线一致 | `TC-CLINT-0002`, `TC-CLINT-0004`, `TC-CLINT-0007` | — | `TC-CLSIM-0001`, `TC-CLSIM-0002`, `TC-CLSIM-0003`, `TC-CLSIM-0005` | Covered | 轨道 A 侧 `TC-CLINT-0002`/`0004`/`0007` 仅矩阵归属；轨道 C 四条 TC 双向一致 |
| UC-14 | AF1 | core-1 宕机：带幂等键重试只 1 个任务；无键新请求为独立任务；跨节点会话与查询可用 | `TC-CLINT-0004`, `TC-CLINT-0007` | — | — | Covered | `TC-CLINT-0004` 仅矩阵归属 |
| UC-14 | AF2 | 全部仿真副本停止：`503` + `SIM-503-001` ≤2 s；无 DB/Kafka 侧效应；主业务 100% 正常；恢复 ≤30 s 入组 | `TC-CLINT-0001`, `TC-CLINT-0003` | `TC-CLREG-0006` | — | Covered | 轨道 A 侧 `TC-CLINT-0001`/`0003` 仅矩阵归属；轨道 B `TC-CLREG-0006` 双向一致 |
| UC-14 | AF3 | 容量饱和/队列满：受理端 `429` + `SIM-429-001`；执行端 `QUEUE_FULL`；60 s 超时 `TIMEOUT` + `SIM-408-001` | `TC-CLINT-0006`, `TC-CLINT-0007` | — | — | Covered | `TC-CLINT-0007` 仅矩阵归属 |
| UC-14 | AF4 | 既有 UC-01~10 全量复验（19 错误码、400/503/429 顺序、11 开关、真实告警、SVG/取消/上传）零退化 | `TC-CLINT-0001`, `TC-CLINT-0004`, `TC-CLINT-0005`, `TC-CLINT-0007` | `TC-CLREG-0004`, `TC-CLREG-0005` | `TC-CLSIM-0002`, `TC-CLSIM-0003`, `TC-CLSIM-0004`, `TC-CLSIM-0005`, `TC-CLSIM-0006` | Covered | 轨道 A/B/C 多条仅矩阵归属（三轨联合路径，矩阵为归属权威） |

三轨 Sprint 4 用例总量 **20**：A 轨 `TC-CLINT-0001..0007`（7）、B 轨 `TC-CLREG-0001..0007`（7）、C 轨 `TC-CLSIM-0001..0006`（6），编号均在同轨用例表内可解析。

## 3. 逐项统计与对账（实算）

| 核对项 | 门槛 | 实算值 | 状态 | 数据来源字段 |
| --- | --- | --- | --- | --- |
| UC-11..14 应覆盖路径 | 20 | 20 | — | `checks.expected_paths` |
| 矩阵 Covered 路径（三轨并集） | 20/20 | 20/20 | 达标 | `checks.matrix_covered_paths` |
| Gap / Blocked | 0 / 0 | 0 / 0（`checks.gap` 为空） | 达标 | `checks.gap`、audit `blocked_count` |
| 悬空 TC 引用（矩阵指向表外 TC） | 0 | 0 | 达标 | `checks.dangling` |
| 无 UC 回链的 TC | 0 | 0 | 达标 | `checks.unlinked_no_uc` |
| 矩阵覆盖状态非法值 | 0 | 0 | 达标 | `checks.bad_status_rows` |
| 关联 UC 列显式回链（强口径） | 参考 | 19/20（缺 `UC-12 AF3`） | 观察项 | `checks.declared_covered_paths` |
| 与 audit JSON 一致性 | Covered 集合相同 | `audit_covers_set_equals_recomputed=true`；audit `gate=GO`；audit 20/20、gap 0、blocked 0 | 一致 | `audit_crosscheck` |
| Sprint 4 TC 总数对账 | 一致 | audit `sprint4_tcs_total=20` = 复算 20 | 一致 | `audit_crosscheck` |
| 1:N 静态库瞬时状态字样 | 0 | 中文状态词（待红灯/待执行/已通过/未执行）命中 0；`PASS` 命中 4 全为 `*_PASSWORD` 变量名子串（`PASSWORD` 出现 4 次）；`FAIL` 0 | 达标 | `purity_scan` |

audit `per_track.s4_tc_rows` = 7/7/6（= 各轨 Sprint 4 用例表行数）；本脚本 `declared_s4`（关联列显式写 UC-11..14 的条数）= 7/6/5，差异 2 条即下述观测 2/3。

## 4. 观测项（静态文本回链缺口，非阻断，不改变 mapping 判定）

1. `UC-12 AF3`（同步健康实例耗尽 `503` + `SIM-503-001` ≤2 s、不写库不发消息、无键不自动重放）只有矩阵归属（轨道 A 矩阵行 → `TC-CLINT-0001`、`TC-CLINT-0007`），这两条 TC 的关联 UC 列分别写的是 `UC-11.MF/UC-11.AF3/UC-01.MF` 与 `UC-13.AF2/UC-14.AF1/UC-04.AF1`。断言文本实质上存在（`TC-CLINT-0001` 全停提交 503+`SIM-503-001` ≤2 s；`TC-CLINT-0007` 无键语义；`TC-CLREG-0006` 全停无侧效应），缺的是 TC 关联列的显式 UC-12 AF3 标记。建议责任：`tester-int`，在下一轮用例库维护中补 `UC-12.AF3` 到关联列（静态用例库，不在本回合修改）。
2. `TC-CLREG-0005` 被轨道 B 矩阵归属 `UC-12 MF`、`UC-14 AF4`，但其关联 UC 列仅列 `UC-01/02/03/04`。建议责任：`tester-reg-a` 补注。
3. `TC-CLSIM-0004` 被轨道 C 矩阵归属 `UC-14 AF4`，但其关联 UC 列仅列 `UC-06 MF/AF1`。建议责任：`tester-reg-b` 补注。

上述 3 项为「矩阵归属 → TC 关联列」单向不对称，不产生 Gap/Blocked/悬空引用，模板集第 2 节硬约束（Gap=0、Blocked=0、每 TC 至少回链 1 条 UC 路径）全部满足，故不挂起本道门禁。

## 5. 运行证据边界（明确区分，未复核、未执行）

| 项 | 本回合状态 | 说明 / 出处 |
| --- | --- | --- |
| 三轨 Sprint 4 live TC 执行 | **未执行** | 本回合只做静态映射；不运行 `run-sprint4.sh --live`，不产生任何 Test Run |
| Stage 2 红灯 Test Run | 引用（非本回合复核） | `reports/sprint4/test-runs/run-4.4.5-redlight.md`，`stage2-tdd-gate.md` §4.3.2 登记 `NOT_EXECUTED=16 / FAIL=4（预期红灯）/ PASS=0` |
| EC1 准入 / EC2 准出 | **未执行** | 阶段未到，按 `docs/03-process/流程与配置管理手册.md` 表 2 在 Stage 4/5 执行 |
| 覆盖率 / 静态扫描 / 缺陷 / P95 | 未采集 | 不属本道门禁 |

本报告不含任何 live 通过声明；`mapping=GO` 仅表示静态用例映射链路完整。

## 6. 判定

mapping=GO

依据：复核脚本 RC=0；UC-11..14 共 20 条 MF/AF 路径在矩阵层 20/20 Covered，Gap=0、Blocked=0，悬空 TC 引用 0，无 UC 回链 TC 0；三轨 Sprint 4 用例 20 条（7/7/6）全部唯一可解析；与 `reports/sprint4/audit/stage2-tdd-audit.json`（`gate=GO`、20/20、`sprint4_tcs_total=20`）一致；静态库无瞬时执行状态字样。不变项：本判定不含任何 live 执行结论，EC1/EC2 仍为未执行；§4 三条反向回链缺口以观测项退回对应 `tester-*` 维护。

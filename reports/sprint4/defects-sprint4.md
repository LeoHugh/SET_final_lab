# S4 精简缺陷台账（4.4.5-topology）
来源：`reports/sprint4/test-runs/run-4.4.5-topology.md` BUG- 行末250字符；不改测试结论，未测保持 BLOCKED/NOT_EXECUTED，未伪造签字/放行。
合计 9 条：已修复/关闭 8 条，环境阻塞 1 条（BUG-ENV-0002）。

| ID | 复现与现象 | 预期 vs 实测 | 证据 | 优先级 | 状态 | 责任 |
|---|---|---|---|---|---|---|
| BUG-QA-0004 | 三轨用例库 sha256 与 mapping 登记不一致 | 期望一致；实测3/3异 | run L18/L113;mapping §1;audit/recheck.json | P1 | 已复核关闭：宿主补跑 recheck.json rc=0、GO，critical/major/duplicates/bad_width_rows 均 0，按 60882bb 与三轨提交 a65859d/71e99bd/c14bdd7 逐个比对旧/新 SHA-256 及两份报告，历史 Test Run 未改 | 三轨tester+SM |
| BUG-QA-0001 | scale3硬编码副本2致rc=1 | 期望3副本；实测rc=1 | run L37/L116 | P1 | 已修复：n3-final rc=0 | tester-reg-a |
| BUG-QA-0003 | gateway镜像tag/只读bind挂载 | 期望rc=0；实测原轮rc=1 | run L116 | P2 | 已修复：default rc=0 | tester-reg-a |
| BUG-GW-0001 | 连接超时前20请求504 | 期望代理正常；实测504,rc=1 | run L84-85 | P1 | 已修复：复跑rc=0,无Core503 | dev |
| BUG-ENV-0001 | Kafka堆未调优fatal LogManager | 期望可用；实测Timeout,rc=1 | kafka1→kafka2/3.txt | P1 | 已修复：rc=0 | 宿主 |
| BUG-ENV-0002 | live双Core/令牌/故障注入栈缺失 | 期望live实测；实测BLOCKED/NOT_EXECUTED | run L30-49;scope.txt | P0 | OPEN/BLOCKED，未测不得放行 | 宿主+tester-* |
| BUG-CORE-0001 | outbox幂等用例失败 | 期望0失败；实测251/1,rc=1 | core-consistency→recheck | P1 | 已修复：rc=0,251/0/0 | dev-core |
| BUG-CORE-0002 | 编译cannot find symbol taskId() | 期望成功；实测失败rc=1 | core-final→final2 | P1 | 已修复：rc=0,265/0/0 | dev-core |
| BUG-SIM-0401 | solve引用歧义编译失败 | 期望成功；实测失败rc=1 | sim-events→events2 | P1 | 已修复：rc=0,132/0/0 | dev-sim |

## 联调追踪表（4.4.5 复核追加）

> 说明：上方「S4 精简缺陷台账（4.4.5-topology）」为最早台账，保留为历史、不覆盖。本表仅据真实日志与索引登记，不虚构验收；现场修复验收需后续 gate 按真实命令与退出码复核，本表不构成 EC1/EC2 放行结论。
> 回读校验：`reports/sprint4/test-runs/run-4.4.5-{verify-1..3,repeat-1..3,repeat-n3}.md` 对 `reports/sprint4/stage4-logs/index-对应轮次.json` 逐条核对 TC 行（8 列、ID/来源/判定/日志/rc），行数 20/20/20/20/20/20/13、不一致 0；`verify-3` 的 `TC-CLSIM-0005` FAIL 保留，未改内容。

| 缺陷 ID | 现象 / 根因线索 | 本轮证据（日志 / 命令 / 退出码） | 复核状态 | 后续动作 |
| --- | --- | --- | --- | --- |
| BUG-ENV-0002 | live 双 Core / 令牌 / 故障注入栈缺失 | `reports/sprint4/stage4-logs/repeat-commands.txt`：三轮 live 均 `rc=0`、`aggregate rc=0`、三副本 Healthy；`index-repeat-1..3.json` 各 20 条实测（对应 Test Run `run-4.4.5-repeat-1..3.md`） | 本地阻塞解除；最早台账的 BLOCKED/NOT_EXECUTED 为历史记录，不改写，亦非放行结论 | 现场环境由后续 gate 复核 |
| BUG-LIVE-001 | 规则引擎误加载（`TC-CLREG-0004` 遥测回读不匹配） | `stage4-logs/diagnostic/regression-sconnect-live-r3-live.txt`：`FAIL telemetry_readback ... observed=[]`、`rc=1`；修后 `stage4-logs/regression-sconnect-live-repeat-3-live.txt` `rc=0`，`index-repeat-3.json` 中 `TC-CLREG-0004` PASS | 修复后回归通过，待后续 gate 验收 | 现场复测并归档 |
| BUG-LIVE-002 | WebUI / webconsole 故障切换失败 | 同上 r3 日志：`FAIL webconsole_failover: stop-on requests bad=1`、`rc=1`；修后 `regression-sconnect-live-repeat-3-live.txt` `rc=0`，repeat-3 `TC-CLREG-0006` PASS | 修复后回归通过，待后续 gate 验收 | 现场复测并归档 |
| BUG-LIVE-003 | 全仿真停机降级耗时 2.46s 超阈值 | 同上 r3 日志：`FAIL all_sim_stop_degrade ... elapsed=2.46s`、`rc=1`；修后 `regression-sconnect-live-repeat-3-live.txt` `rc=0`，repeat-3 `TC-CLREG-0006` PASS | 修复后回归通过，待后续 gate 验收 | 现场复测并归档 |
| BUG-LIVE-004 | 回归 B 漏算静态项（5/6 TC PASS） | `stage4-logs/diagnostic/regression-powsybl-live-p5-live.txt`：`rc=1`、`[SUMMARY] live FAIL (5/6 TC PASS)`；修后 `stage4-logs/regression-powsybl-live-repeat-3-live.txt` `rc=0`，`TC-CLSIM-0001` PASS（`index-repeat-3.json`） | 修复后回归通过，待后续 gate 验收 | 静态项纳入后续 gate 复核 |
| BUG-LIVE-005 | N-1 查询超时（`TC-CLSIM-0005` verify-3 FAIL） | `run-4.4.5-verify-3.md` 保留 FAIL（`regression-powsybl-live-verify-3-live.txt` L41 timed out，`rc=1`）；`stage4-logs/timeout-readback.txt` 补读 200 SUCCEEDED；`index-repeat-1..3.json` 中 `TC-CLSIM-0005` PASS、`rc=0` | 保留观察：repeat 三轮通过但根因未确定；不回改 verify-3 结论 | 持续观察，后续 gate 定根因 |
| BUG-LIVE-006 | 同秒注销无效（AC-21-1 违反） | `stage4-logs/logout-before.txt`：注销后 1.1s 同凭证双节点仍 HTTP 200；间隔 1.5s 时双节点返回 401 SIM-401-001 | 待最终复测 | 后续 gate 复测并归档 |
| BUG-LIVE-007 | redis 重启后首次读 503 | `stage4-logs/state-live.txt`：`RuntimeError: idempotency continuity: 503`、首轮实测 `rc=1`；客户重启后校验另行归档 | 待最终复测 | 后续 gate 复测并归档 |

## 最终门禁复测追加（4.4.5 最终构建 08493fb，2026-12-31）

> 上方两表（最早 9 条台账 + 联调追踪表）原样保留为历史，不改写旧行。本节仅追加最终实测复测结论，依据均为真实日志；本表不构成 EC1/EC2 放行结论（EC2=NO-GO，不打标签）。

| ID | 标题 / 复现与现象 | 最终复测实测结果 | 证据（相对路径） | 判定 / 状态 | 后续 |
| --- | --- | --- | --- | --- | --- |
| BUG-LIVE-006 | 同秒登出无效（AC-21-1 违反）：早期 `logout-before.txt` 登出后 1.1s 同凭证双节点仍 200 | `check_logout.py` 最终构建四次尝试（logout 分布 172.20.0.17/.16 交替）：四次均 `login/logout same second by server iat True`、`fresh session id differs True`、logout 200；登出后旧令牌双节点均 `401 SIM-401-001`，新会话双节点均 200；末行 `PASS`、`rc=0` | `reports/sprint4/stage4-logs/logout-live.txt` | 最终复测通过（4/4 尝试） | 保留 `run-4.4.5-final-*` 证据；历史 `logout-before.txt` 失败记录不改 |
| BUG-LIVE-007 | 重启仿真 Redis 后首读 503：早期 `state-live.txt` `RuntimeError: idempotency continuity: 503`、rc=1 | 最终 `check_cluster_state.py --demo-faults`：`Simulation Redis appendonly=yes`，停 Core-1 后 20 次读全 200；`one Core keyed attempt 202 elapsed 0.042s`、`one Core replay HTTP 202 same task ... same SHA256 True`；`one Core and Redis restarted keyed attempt 202 elapsed 0.051s` 后 `replay HTTP 202 same task aa5fdad4-145f-42c7-9de1-ba0a66bf1ff4 same SHA256 True upstream 172.20.0.16:28280`，末行 `rc=0`；IEEE 14/30/118 AC/DC 六项网损对比均 status=PASS | `reports/sprint4/stage4-logs/state3-live.txt` | 最终复测通过（重启后首读回 202、无 503） | 历史 `state-live.txt` 503 保留；专项抽样，不代表所有写入故障窗口已覆盖 |
| BUG-LIVE-005 | N-1 查询超时（`TC-CLSIM-0005` 在 verify-3 FAIL）：`stage4-logs/regression-powsybl-live-verify-3-live.txt` L41 timed out、rc=1 | 保留 FAIL 原记录不改；`stage4-logs/timeout-readback.txt` 补读 200 SUCCEEDED；`index-repeat-{1..3}.json` 中 `TC-CLSIM-0005` PASS、rc=0；最终 final-2/3/4 中该 TC 均 PASS（final-1 的 FAIL 为 `TC-CLSIM-0006`，与此条无关） | `reports/sprint4/test-runs/run-4.4.5-verify-3.md`；`reports/sprint4/stage4-logs/regression-powsybl-live-verify-3-live.txt`；`reports/sprint4/stage4-logs/index-final-{2,3,4}.json` | 保留观察（曾 N-1 轮询超时；repeat 与 final-2..4 通过但根因未确定） | 不回改 verify-3；持续观察，后续 gate 定位根因 |
| BUG-LIVE-008 | `TC-CLSIM-0006` final-1 `POST /api/simulation/tasks` 客户端网络超时（18s 单请求超时） | `index-final-1.json`：`[FAIL] TC-CLSIM-0006 可扩展性/幂等校验失败: network error POST /api/simulation/tasks: <urlopen error timed out>`，`rc=1`，`regression-powsybl-live-final-1-live.txt`；final-2/3/4 中 `TC-CLSIM-0006` 均 PASS、rc=0；无法推断该次任务是否被服务端受理 | `reports/sprint4/stage4-logs/index-final-1.json`；`reports/sprint4/stage4-logs/regression-powsybl-live-final-1-live.txt`；`reports/sprint4/stage4-logs/final-commands.txt` | NEW / 保留观察（不归因为机器资源，未复现） | 后续 gate 增加服务端受理比对后复测 |

台账口径说明：原始 9 条 + 联调/最终 `BUG-LIVE-001..008` 共 17 条唯一编号（`BUG-ENV-0002` 在两表中重复出现，计 1 条）。此前历史记录中 `BUG-ENV-0002` 的 OPEN/BLOCKED 与 `BUG-LIVE-006/007` 的“待最终复测”均为历史状态，不修改；最终复测结论以本节为准。未测项（旧版 UC-01..UC-10 的 37 条路径、Edge、全量 EC1、全部写入故障窗口）保持未测，未虚构通过。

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

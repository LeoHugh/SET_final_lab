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

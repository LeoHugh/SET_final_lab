# Sprint 4 阶段报告（4.4.5 候选，负责人 鲁瑞特）

编写：scrum-master；数据时点 2026-12-30。

## 4.1 客观数据收集
- 门禁：EC1 未执行（scope.txt：“No complete two-Core installation. EC1 not met.”），无命令、退出码、日志；EC2 未执行。
- 代码：Core 模块测试 265 通过 / 0 失败 rc=0（build-logs/core-final2.txt，含 unit doubles）；Simulation `mvn clean verify` 132 通过 / 0 失败 rc=0（sim-events2.txt）。均为模块测试，非验收用例。覆盖率、静态扫描、复杂度未执行。
- Bug：defects-sprint4.md 共 9 条 = P0×1（BUG-ENV-0002，OPEN/BLOCKED）、P1×7、P2×1；已修复/关闭 8 条，环境阻塞 1 条（BUG-ENV-0002）；BUG-QA-0004 已复核关闭：宿主补跑 reports/sprint4/audit/recheck.json（rc=0，GO，critical/major/duplicates/bad_width_rows 均为 0），已按 60882bb 与三轨提交 a65859d/71e99bd/c14bdd7 逐个比对旧/新 SHA-256 及两份报告，未更改历史 Test Run；台账未记 Severity、Fix Time。
- 性能：P95、压测、CPU/RAM、MTTR 未执行。仅探针时延：单 WebUI 20 请求 0.612s（gateway-probe3 rc=0）；READY 2→3 副本 5763ms、3→2 8ms、冷启 2 副本 1230ms（discovery3 rc=0）。
- 流程：`python script/cluster.py check` rc=0；`run_pipeline.py --sprints 4 --dry-run` rc=0；三轨 topology default 与 n3-final 各 6 项 rc=0；4.4.4 tag 三轨红灯 fixtures rc=0、topology rc=1（预期）。20 条用例实际完整判定（run-4.4.5-topology.md）：3 PASS（TC-CLINT-0003、TC-CLREG-0001、TC-CLSIM-0001）、15 BLOCKED、2 NOT_EXECUTED（TC-CLINT-0001/0002 拓扑子集通过但缺行为证据）。
- 团队：单机串行单 Agent；metrics.json 的回合与费用字段因同一会话重复计费采样不作累计，不给出固定总回合数与费用总额。边界告警：一次目录警告源于 Windows 日志标签冒号导致的非预期路径；另一次 Dev 将 2 个文件误放 src/test/，已移至 core/test 并重新检查通过；记录计数不能代表全部重试。

## 4.2 客观数据分析
| 维度 | 目标 | 实际 | 状态 |
| --- | --- | --- | --- |
| 代码 | 覆盖率≥75%；1:1=100% | 覆盖率未采集；模块测试 265+132 rc=0 | 未执行 |
| Bug | 遗留 Blocker/Critical=0 | 未关闭 P0 1 条；Severity 未记 | 风险 |
| 性能 | 手册表 5 阈值 | 无 P95/MTTR | 未执行 |
| 流程 | EC1 执行、Gap=0 | EC1 未执行；20 条用例 3 PASS / 15 BLOCKED / 2 NOT_EXECUTED | 风险 |
| 团队 | 串行、费用可追溯 | 串行；回合/费用未累计（同一会话重复计费采样）；边界告警已澄清、误放文件已修正 | 风险 |

因果：BUG-ENV-0002 → 全栈需已初始化基础设施、本地 xaccount（未配置）、宿主机资源余量不足 → live 套件与三轮 EC1 未执行。

## 4.3 主观判定
McCall 11 因子：无覆盖率、压测与验收通过率，11 项全部未评估，不赋分值，加权分未评估。
- 正确性/效率：探针佐证 IEEE 14 AC converged=true、iterationCount=3、totalLossMw=13.393272、violationCount=9（kafka3 rc=0）。
- 完整性：无 Core 时网关 503+SIM-503-001 且无上游头（gateway-probe3）。
- 互操作性：同一消费组两实例分区 [0,2]、两 worker 地址，重投返回同一终态响应（7868 字节为结果对象而非响应长度）。
- 其余因子（可靠性、可用性、可维护性、灵活性、可测试性、可移植性、复用性）无对应证据。
- 门禁：EC1 未执行；EC2=NO-GO。
- 改进：①补覆盖率与静态扫描采集；②缺陷台账补 Severity/Fix Time；③提交前跑 turn_guard 防误放文件/越界。

课程知识（实测数字）：
1. 等价类划分：discovery3 sameKey=true → reserved=1、hit=99、unique=1；sameKey=false → reserved=24、unique=24、full=76（限流 76%）。
2. 测试层级不可替代：组件探针（无 Core、Kafka off、单 JVM）非系统测试，live 项记 NOT_EXECUTED；探针仅 20 请求 10/10 分流。
3. 红灯先行：4.4.4 tag 三轨红灯 rc=1 → 4.4.5 rc=0，断言可失败。

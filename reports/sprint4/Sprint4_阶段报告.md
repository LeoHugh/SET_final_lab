# Sprint 4 阶段报告（4.4.5 候选，负责人 鲁瑞特）

编写：scrum-master；数据时点 2026-12-30。

## 4.1 客观数据收集
- 门禁：EC1 未执行（scope.txt：“No complete two-Core installation. EC1 not met.”），无命令、退出码、日志；EC2 未执行。
- 代码：Core 模块测试 265 通过 / 0 失败 rc=0（build-logs/core-final2.txt，含 unit doubles）；Simulation `mvn clean verify` 132 通过 / 0 失败 rc=0（sim-events2.txt）。均为模块测试，非验收用例。覆盖率、静态扫描、复杂度未执行。
- Bug：defects-sprint4.md 共 9 条 = P0×1（BUG-ENV-0002，OPEN/BLOCKED）、P1×7、P2×1；已修复 7，P1 待复测 1（BUG-QA-0004，三轨用例库 sha256 3/3 与 mapping 登记不一致）；台账未记 Severity、Fix Time。
- 性能：P95、压测、CPU/RAM、MTTR 未执行。仅探针时延：单 WebUI 20 请求 0.612s（gateway-probe3 rc=0）；READY 2→3 副本 5763ms、3→2 8ms、冷启 2 副本 1230ms（discovery3 rc=0）。
- 流程：`python script/cluster.py check` rc=0；`run_pipeline.py --sprints 4 --dry-run` rc=0；三轨 topology default 与 n3-final 各 6 项 rc=0；红灯轮（4.4.4 tag）fixtures rc=0、三轨 topology rc=1（预期）。20 条用例仅 5 条（TC-CLINT-0001..0003、TC-CLREG-0001、TC-CLSIM-0001）有输出，其余 15 条 NOT_EXECUTED/BLOCKED。
- 团队：metrics.json 26 回合，estimated_cost 0.5776 USD（估算值），boundary_ok=false 1 次（tester-reg-a 跨目录写）。

## 4.2 客观数据分析
| 维度 | 目标 | 实际 | 状态 |
| --- | --- | --- | --- |
| 代码 | 覆盖率≥75%；1:1=100% | 覆盖率未采集；模块测试 265+132 rc=0 | 未执行 |
| Bug | 遗留 Blocker/Critical=0 | 未关闭 P0 1 条；Severity 未记 | 风险 |
| 性能 | 手册表 5 阈值 | 无 P95/MTTR | 未执行 |
| 流程 | EC1 执行、Gap=0 | EC1 未执行；15/20 用例未执行 | 风险 |
| 团队 | 串行、费用可追溯 | 串行；费用为估算；1 次越界 | 风险 |

因果：BUG-ENV-0002 → 全栈需已初始化基础设施、本地 xaccount（未配置）、宿主机资源余量不足 → live 套件与三轮 EC1 未执行。

## 4.3 主观判定
McCall 11 因子：无覆盖率、压测与验收通过率，11 项全部未评估，不赋分值，加权分未评估。
- 正确性/效率：探针佐证 IEEE 14 AC converged=true、iterationCount=3、totalLossMw=13.393272、violationCount=9（kafka3 rc=0）。
- 完整性：无 Core 时网关 503+SIM-503-001 且无上游头（gateway-probe3）。
- 互操作性：双消费组分区 [0,2]、两 worker 地址，重投返回同一终态响应（7868 字节）。
- 其余因子（可靠性、可用性、可维护性、灵活性、可测试性、可移植性、复用性）无对应证据。
- 门禁：EC1 未执行；EC2 未执行（NO-GO）。
- 改进：①补覆盖率与静态扫描采集；②缺陷台账补 Severity/Fix Time；③提交前跑 turn_guard 防越界。

课程知识（实测数字）：
1. 等价类划分：discovery3 sameKey=true → reserved=1、hit=99、unique=1；sameKey=false → reserved=24、unique=24、full=76（限流 76%）。
2. 测试层级不可替代：组件探针（无 Core、Kafka off、单 JVM）非系统测试，live 项记 NOT_EXECUTED；探针仅 20 请求 10/10 分流。
3. 红灯先行：4.4.4 tag 三轮 rc=1 → 4.4.5 rc=0，断言可失败。

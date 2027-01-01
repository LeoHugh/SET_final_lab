# Sprint 1 测试复核执行记录

模板：`templates/交付与度量模板集.md` 第 2.5 节。

| 字段 | 内容 |
| --- | --- |
| Run ID | RUN-4.4.2-TEST-REVIEW |
| 目标版本 / 镜像 | Sprint 1（4.4.2）测试资产；未部署或执行本轮 4.4.2 镜像验收 |
| 分支 / 起点 | feature/sprint1-test-review / 5c2d97fccb1a4ecb3c2e055e127504442f80e743 |
| 轮次与性质 | 测试工具离线自检、现有证据审计；当前资产含后续 Sprint 变更 |
| 环境 | 宿主 Python 3 标准库；工具单测显式使用替身/合成载荷；未运行求解器 |
| 汇总口径 | 本表 11 条：PASS=6 / FAIL=1 / NOT_EXECUTED=4；其中工具自检 6 条对应 12 个 unittest 方法，不能计为产品 TC 实机通过 |

| TC ID | 来源用例文件 | 用例摘要 / 预期断言 | 本轮实际结果 | 判定 | 证据日志 / 退出码 | 关联 BUG ID | 备注 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| TC-S1PERF-001 | tests/qa-suite/integration/test-cases-sprint1-tools.md | 有效样本数、P95 与边界值处理 | 统计/坏样本/失败样本 3 个方法通过 | PASS | reports/sprint1/test-review-logs/performance-green.txt；rc=0 | — | 工具自检 |
| TC-S1PERF-002 | tests/qa-suite/integration/test-cases-sprint1-tools.md | 完整链路、新 token 与错误拒绝 | 链路、无效响应、传输异常 3 个方法通过 | PASS | reports/sprint1/test-review-logs/performance-green.txt；rc=0 | — | 显式替身，不是 HTTP 实机 |
| TC-S1PERF-003 | tests/qa-suite/integration/test-cases-sprint1-tools.md | 失败终态、超时与无敏感证据 | 终态、超时、采集证据 3 个方法通过 | PASS | reports/sprint1/test-review-logs/performance-green.txt；rc=0 | — | 显式替身，不执行求解 |
| TC-S1NUM-001 | tests/qa-suite/regression-powsybl/test-cases-sprint1-tools.md | 容差与类型等价类 | 容差测试通过 | PASS | reports/sprint1/test-review-logs/comparator-green.txt；rc=0 | — | 不改变容差 |
| TC-S1NUM-002 | tests/qa-suite/regression-powsybl/test-cases-sprint1-tools.md | 非有限数值拒绝 | 修复前 3 子用例失败；修复后均通过 | PASS | reports/sprint1/test-review-logs/comparator-red.txt；rc=1 → comparator-green.txt；rc=0 | — | 复核发现 S1-R03 |
| TC-S1NUM-003 | tests/qa-suite/regression-powsybl/test-cases-sprint1-tools.md | 必填汇总字段不可静默缺失 | 修复前失败，修复后字段定位断言通过 | PASS | reports/sprint1/test-review-logs/comparator-red.txt；rc=1 → comparator-green.txt；rc=0 | — | 合成最小 DC 输入 |
| TC-REGB-006 | tests/qa-suite/regression-powsybl/test-cases-sprint1.md | 冻结源文件与快照身份 | 65 项检查中 6 项失败：3 个 CDF 源的 SHA-256 与 sizeBytes 不符 | FAIL | reports/sprint1/test-review-logs/fixture-manifest.txt；rc=1 | — | S1-R08；未改 manifest/源文件 |
| TC-SIMINT-125 | tests/qa-suite/integration/test-cases-sprint1.md | 登录首屏 API 完整链路 P95 ≤500ms | 本轮未启动 4.4.2 实机验收或设置业务凭据 | NOT_EXECUTED | —；命令未执行 | — | 补测 run.sh --group A-14；浏览器渲染另测 |
| TC-SIMINT-126 | tests/qa-suite/integration/test-cases-sprint1.md | IEEE14 AC 20 次成功样本 P95 ≤2s | 同上，无实机样本 | NOT_EXECUTED | —；命令未执行 | — | 补测 run.sh --group A-14 |
| TC-SIMINT-127 | tests/qa-suite/integration/test-cases-sprint1.md | IEEE30 AC 20 次成功样本 P95 ≤2s | 同上，无实机样本 | NOT_EXECUTED | —；命令未执行 | — | 补测 run.sh --group A-14 |
| TC-SIMINT-128 | tests/qa-suite/integration/test-cases-sprint1.md | 4 个任务成功且无 OOM，记录 RSS | 原脚本仍为明确的未实现采样项；本轮未执行 | NOT_EXECUTED | —；命令未执行 | — | 不将未实现项转为成功 |

历史档案一致性审计不是新的产品 TC：`python3 -B reports/sprint1/audit-test-evidence.py` rc=1，6 条 finding，见 `test-review-logs/archive-audit.txt`。全部历史 Test Run 原样保留。

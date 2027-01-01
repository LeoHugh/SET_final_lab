# Sprint 1 测试复核运行说明

测试规格按 `templates/交付与度量模板集.md` 第 1、2 节，执行记录按第 2.5 节。

离线自检（替身仅用于验证测试工具，不能作为真实业务通过证据）：

```bash
python3 -B -m unittest discover -s tests/qa-suite/integration -p test_sprint1_performance.py -v
python3 -B -m unittest discover -s tests/qa-suite/regression-powsybl -p test_sprint1_comparator.py -v
```

真实 API 性能采样：先准备冻结的 4.4.2 单副本环境，按既有方式在环境注入 `SIM_ENGINEER_USER`、`SIM_ENGINEER_PASS`，可设置 `SIM_CORE_URL` 和 `SIM_LOG_DIR`，再执行：

```bash
python3 -B tests/qa-suite/integration/sprint1_performance.py
# 或运行原分组；该分组仍因未完成的 TC-SIMINT-128 明确阻断
bash tests/qa-suite/integration/run.sh --group A-14
```

每轮创建 `perf-<时间戳>` 独立子目录，按 TC 保存 20 次尝试；HTTP 错误、失败终态、缺样本或超限均非零。登录样本是 API 链路而非浏览器渲染；潮流计时是收到 202 至观察到 SUCCEEDED，轮询间隔 50ms，结果包含轮询观察开销。缺少采样前置条件也非零，日志只写异常类型，不保存口令或 token。

原 `run.sh` 其他分组与 TC-SIMINT-128 尚有历史未完成项，本次修复不代表全量 Sprint 1 转绿。详细复核与补测清单见 `reports/sprint1/Sprint1_测试遗漏复核与课堂知识对应.md`。

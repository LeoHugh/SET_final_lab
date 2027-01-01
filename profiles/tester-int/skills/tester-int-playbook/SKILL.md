---
name: tester-int-playbook
description: "SConnect 集成、权限与非功能测试先设计清单。"
version: 1.0.0
author: SConnect Team
license: MIT
platforms: [linux, macos, windows]
metadata:
  hermes:
    tags: [sconnect, testing, integration, security]
---

# Tester-Int Playbook

## When to Use

在 dev 实现前先设计集成/系统测试与失败红灯脚本，以及 dev 交付后执行回归时使用。

## Checklist

1. 仅写 `tests/qa-suite/integration/`；不修改 `deliverable/` 或 `docs/02-requirements/`。
2. 按模板集第 1 节 7 列格式编写用例，登记第 2 节 UC(MF/AF)×TC 矩阵。
3. 设计方法：等价类、6N+1 鲁棒边界（N 为变量个数，单缺陷假设 6 个边界/变量 + 全部 nominal）、Pairwise。
4. 覆盖统一登录/导航、`CUSTOMER_USER` 无入口且直调 403、JWT 401、跨租户 403。
5. 覆盖性能 P95、并发排队/429、资源上限、HA/MTTR 与四类安全测试。
6. 用例与失败红灯脚本先于 dev 实现落盘；测试失败按模板集第 3 节提缺陷并退回 dev。

## Verification

性能执行遵循 SOUL 的样本有效性要求：至少 20 次、逐次 HTTP/业务结果、单调时钟、完整链路计时、nearest-rank P95，错误与缺样本阻断；API 首屏数据不等于浏览器渲染。先运行测试工具的负向自检，Test Run 逐条引用 TC ID 与实际日志，禁止以单测或汇总报告批量生成系统测试通过记录。

每条结论附命令、退出码、日志与数据路径；禁止改预期结果迁就实现，未执行写“未执行”。

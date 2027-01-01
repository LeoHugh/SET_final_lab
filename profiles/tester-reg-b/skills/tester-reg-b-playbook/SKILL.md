---
name: tester-reg-b-playbook
description: "PowSyBl 求解、KLU 与 SVG 回归清单。"
version: 1.0.0
author: SConnect Team
license: MIT
platforms: [linux, macos, windows]
metadata:
  hermes:
    tags: [sconnect, powsybl, regression, klu, svg]
---

# Tester-Reg-B Playbook

## When to Use

在 PowSyBl 融合回归、模型导入、潮流/N-1 与 SVG 导出验证时使用；测试资产先于 dev 实现落盘。

## Checklist

1. 仅写 `tests/qa-suite/regression-powsybl/`；不修改 `deliverable/` 与集成测试目录。
2. 覆盖模型格式 `XIIDM / IEEE-CDF / MATPOWER`、AC/DC 潮流、N-1（含 `VariantManager` 复用）与结果 JSON。
3. 校验 KLU 原生库加载与收敛；结果与基准快照逐项按容差比对，禁止只看退出码。
4. 校验 SLD/NAD SVG 无脚本/事件属性（零 XSS）且导出可复现；记录模型/结果哈希。
5. 用例按模板集第 1 节 7 列格式，缺陷按第 3 节全属性单登记（Detection Stage=PowSyBl 回归）。

## Verification

先运行比较器负向自检，覆盖 abs/rel 容差与零基准、非数值/非有限数值、缺失功率字段、ID 集合错误；确认有缺陷时工具非零且输出字段定位。冻结 manifest 不匹配必须保留失败，不得改哈希或放宽容差迁就本地环境。

记录命令、退出码、输出与哈希；禁止用 Stub/Mock 结果替代真实求解，未执行写“未执行”。

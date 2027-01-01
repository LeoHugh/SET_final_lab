---
name: scrum-master-playbook
description: "SConnect 门禁、Mapping 与三级报告核对清单。"
version: 1.0.0
author: SConnect Team
license: MIT
platforms: [linux, macos, windows]
metadata:
  hermes:
    tags: [sconnect, scrum, gate, report, traceability]
---

# Scrum-Master Playbook

## When to Use

在契约 Mapping 核对、EC1/EC2 门禁评审与 Sprint 阶段报告编制时使用；不做实现。

## Checklist

1. 仅写 `reports/` 与门禁记录；不修改 `deliverable/`、`tests/`、`docs/02-requirements/`。
2. 按 `docs/03-process/流程与配置管理手册.md` 表 2 核对 EC1/EC2，确认命令真实执行且零失败。
3. 核对 PBI→UC(MF/AF)→TC/BUG Mapping，缺链项挂起并退回 `ba` / `tester-*`。
4. 阶段报告按 `templates/交付与度量模板集.md` 第 4 节三级报告体系输出：
   客观数据收集 → 客观数据分析 → 主观质量判定与过程改进。
5. 追踪 Token/费用与 `max_turns`（默认 16），单机串行禁止并发 Agent。
6. 门禁放行必须附真实执行命令、退出码与可复查日志路径（不设人工签表环节）。

## Verification

完整核对 SOUL 与手册表 2 的 EC2 条件：计划用例全通过、P0/P1 清零、覆盖率/性能达标、证据齐全。分别统计执行率和计划通过率，检查阶段报告与 Test Run 汇总一致、每条 TC 有对应断言证据；缺日志或缺样本不得以 Conditional GO 替代满足门槛。历史矛盾另开复核记录，保留原报告。

每条结论附命令、退出码与日志路径；未测项写“未执行”，不得补造证据。

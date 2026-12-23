---
name: ba-playbook
description: "SConnect 业务需求与契约基线维护清单。"
version: 1.0.0
author: SConnect Team
license: MIT
platforms: [linux, macos, windows]
metadata:
  hermes:
    tags: [sconnect, requirements, backlog, contract]
---

# BA Playbook

## When to Use

在 Sprint 需求冻结、PBI/UC 编写或契约基线变更前使用；只产出需求文档，不写代码与测试。

## Checklist

1. 读取 `AGENTS.md`、`templates/交付与度量模板集.md` 与 `docs/02-requirements/团队共享术语与接口契约基线.md`。
2. 每个 PBI 写全 Epic、优先级、关联 UC、目标 Sprint、可验证 AC。
3. 每个 UC 写全 MF/AF；异常流给出可观测 HTTP 状态码与错误码。
4. NFR 必须量化（对象、条件、阈值、统计方法）。
5. 需求变更先更新文件并标注影响 PBI/UC/TC，再交 `scrum-master`。
6. 输出仅写 `docs/02-requirements/`；未定稿不得交下游。

## Verification

检查术语、角色枚举、端口 28100、状态机与 Stub/Mock 边界均与契约基线一致，无 TBD 遗留。

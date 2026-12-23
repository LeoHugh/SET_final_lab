---
name: tester-reg-a-playbook
description: "SConnect 原功能回归与 EC1 冒烟执行清单。"
version: 1.0.0
author: SConnect Team
license: MIT
platforms: [linux, macos, windows]
metadata:
  hermes:
    tags: [sconnect, regression, smoke, ec1]
---

# Tester-Reg-A Playbook

## When to Use

在基线回归、EC1 准入冒烟与发布前 SConnect 原功能回归时使用；测试资产先于 dev 实现落盘。

## Checklist

1. 仅写 `tests/qa-suite/regression-sconnect/` 与 `tests/qa-suite/ec1/`；不修改 `deliverable/` 与融合测试目录。
2. 回归范围：设备接入、遥测、规则链、告警、登录、基础接口与原有控制台。
3. EC1 冒烟（手册表 2）：容器健康 + 登录 + `SIMULATION_ENGINEER` 入口 + IEEE 14 AC 潮流端到端。
4. EC1 脚本一键执行、秒级完成；优先只读复用 `script/test/` 与 `script/deploy/scenarios.py`。
5. 任一步失败必须非零退出并阻断后续流水线；记录基线哈希。
6. 用例按模板集第 1 节 7 列格式，缺陷按第 3 节全属性单登记（Detection Stage=回归/EC1）。

## Verification

记录每条命令、退出码、日志与模型/结果哈希；发现退化立即退回 dev，未执行不得写“通过”。

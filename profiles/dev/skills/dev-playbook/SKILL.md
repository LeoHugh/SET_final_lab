---
name: dev-playbook
description: "SConnect 开发实现、目录规范与自检清单。"
version: 1.0.0
author: SConnect Team
license: MIT
platforms: [linux, macos, windows]
metadata:
  hermes:
    tags: [sconnect, development, java, powsybl]
---

# Dev Playbook

## When to Use

在实现契约功能、修复缺陷或准备提交自检时使用；不得读取或修改 `tests/qa-suite/`。

## Checklist

1. 先读契约与架构，按契约实现而非按测试实现。
2. 仿真服务代码落 `deliverable/productservices/src`（`artifactId=simulation`），不新建 `simulation-service/` 目录。
3. 单元测试放模块顶层 `deliverable/<module>/test/`（仓库无 `src/test/`），业务类与测试类 1:1。
4. 不修改 `deliverable/connectivity/`；不改变 `edgeruntime/` 既有行为。
5. 所有 `/api/simulation/**` 经 `core` 鉴权；服务不直连主库；禁用 PowSyBl Groovy。
6. N-1 复用 `VariantManager` 与现有 ACL 对象，禁止循环内重复解析模型或 `new` 大对象。
7. 前端端口统一 `VITE_PORT=28100`。

## Verification

按 SOUL 的白盒要求记录复合条件、短路、异常、循环边界与对应单测；单独报告行/分支/复杂度。1:1 测试类数量不能证明结构覆盖，单元替身不能作为系统验收证据。

提交前运行模块构建与单元测试并记录命令、退出码与摘要；不得用 Mock 结果冒充真实求解，未执行写“未执行”。

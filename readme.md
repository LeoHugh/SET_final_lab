> [Sprint 4 · 鲁瑞特的多实例仿真改造](SPRINT4.md) 包含 4.4.5 候选版、双 Core 实测、三轨回归及复现步骤。EC2 尚未放行。下文保留原版的说明。

# SConnect × PowSyBl（`4.4.4` GA）

> Project identifier: **`sconnect`** (repository folder, image and Compose project names).
> Display name: **SConnect**（融合 LF Energy PowSyBl `7.5.0` + OpenLoadFlow `3.0.2` 电力系统仿真平台，发布链 `4.4.1 → 4.4.2 → 4.4.3 → 4.4.4`）。

## SConnect 4.4.4 GA 快速构建与 Docker 启动指南

> **文档分工说明**：
> - 本文档（`readme.md`）介绍如何**拉取本仓库源码、自动拉取公开依赖/基础镜像、构建并运行已完成的 `4.4.4` GA 系统**；
> - 若需**喂入最初的课程作业与 `4.4.1` 起始代码、从零复现多 Agent 自动化开发流水线**，请阅读 [REPRODUCE.md](REPRODUCE.md)。

### 1. 环境与上游依赖说明（无需手动准备第三方源码）
- **宿主机要求**：Docker（含 Compose v2，内存建议 ≥ 16 GB；Windows WSL2 建议 `.wslconfig` ≥ 20 GB）、JDK 25、Maven 3.9+、Node 20+ / pnpm 11.16.0、Git Bash（Windows）。
- **Java / 电力仿真依赖**：PowSyBl `7.5.0`、OpenLoadFlow `3.0.2`、Micrometer Prometheus 等均已在 `pom.xml` 中精确锁死版本，执行 Maven 构建时自动从中央仓库拉取。
- **Docker 基础与基础设施镜像**：`eclipse-temurin:25-jre`、`nginx:1.27-alpine`、`postgres:16-alpine`、`cassandra:4.1`、`apache/kafka:3.9.0`、`redis:7-alpine`、`zookeeper:3.9`、`axllent/mailpit:v1.20` 均为 Docker Hub 公开官方镜像，启动/构建时自动拉取。

### 2. 一键克隆、构建并启动 `4.4.4` 双副本全栈

```bash
# 1) 克隆仓库（含 4.4.1 ~ 4.4.4 完整版本标签）
git clone https://github.com/LeoHugh/SET_final_lab.git sconnect
cd sconnect

# 2) 初始化账号配置文件（不要把含真实口令的 xaccount 提交到 Git）
cp script/xaccount.example script/xaccount
# 按需编辑 script/xaccount，确认 SC_ADMIN_EMAIL / SC_ADMIN_PASSWORD / INFRA_PG_PASSWORD 已填写

# 3) 编译全部模块（SConnect 平台 + PowSyBl 仿真引擎 + Webconsole 前端）
bash script/build-source.sh
mvn -f deliverable/productservices/src/pom.xml -DskipTests package

# 4) 构建 3 枚 4.4.4 业务镜像（禁用 :latest）
docker build -f script/deploy/image/app.Dockerfile -t sconnect/app:4.4.4 .
docker build -f deliverable/productservices/src/Dockerfile -t sconnect/simulation:4.4.4 deliverable/productservices/src
docker build -f script/deploy/image/webconsole.Dockerfile -t sconnect/webconsole:4.4.4 .

# 5) 启动基础设施层 + 4.4.4 应用与双副本仿真服务（首次启动加 --seed 自动建库并灌入 Demo 数据）
bash script/xinfra.sh up
APP_IMAGE=sconnect/app:4.4.4 \
WEBCONSOLE_IMAGE=sconnect/webconsole:4.4.4 \
SIMULATION_IMAGE=sconnect/simulation:4.4.4 \
bash script/xcontainers.sh up --seed
```
> 后续日常重启（数据卷已保留）无需再加 `--seed`，直接运行 `bash script/xinfra.sh up` 与 `APP_IMAGE=... bash script/xcontainers.sh up` 即可；关闭时运行 `bash script/xcontainers.sh down && bash script/xinfra.sh down`。

### 3. 访问入口、测试账号与自动化验收
- **Web 前端控制台**：`http://localhost:28200`（Swagger API 文档：`http://localhost:28288`，核心后端：`http://localhost:28280`）
  - 仿真工程师（`SIMULATION_ENGINEER`，`/simulation` 完整建模/潮流/N-1/图形/告警体验）：`sim@sconnect.org` / `simulation`
  - 租户管理员（`TENANT_ADMIN`，`/simulation/ops` 双副本监控与角色治理 + 原有 IoT 功能）：`tenant@sconnect.org` / `tenant`
  - 系统管理员（`SYS_ADMIN`）：`admin@sconnect.org` / 见 `script/xaccount` 中的 `SC_ADMIN_PASSWORD`
  - 普通客户（`CUSTOMER_USER`，可用于测试越权拦截与在线角色授予/撤销）：`customer@sconnect.org` / `customer`
- **一键运行 4.4.4 EC1 全链路冒烟门禁（`E-1 ~ E-14`，73 项断言）**：
  ```bash
  bash tests/qa-suite/ec1/smoke.sh
  ```

---

## Project definition

This repository is a **refactor of the ThingsBoard 4.4.1 Professional Edition (PE)
codebase** into a self-owned, license-free product:

- the commercial licensing layer is removed (see `doc/principles.md`);
- the application is rebuilt as five independently buildable, testable, and
  deployable modules (`core`, `connectivity`, `webconsole`, `edgeruntime`,
  `productservices`);
- the original Angular web interface is **replaced by an open-source Vue
  project** (`webconsole`, Vben-based), which stays the only UI of the product.

### Core objective

**Full parity with ThingsBoard in both functionality and performance.** Every
PE capability that is kept must behave like the original, and the runtime must
meet or beat the original platform's performance figures; anything intentionally
dropped is documented instead of silently degrading.

The scale for this claim is [`doc/parity.md`](doc/parity.md): one row per PE
capability with its API, UI and verification status. A capability counts as done
only when its row points at evidence that runs.

An IoT platform organized into five independently buildable, testable, and deployable modules.

## Modules

| Module | Responsibility |
|---|---|
| `core` | Platform core, storage, rule engine, query service, migration, background workers, integration executor and plugins |
| `connectivity` | Protocol gateways (HTTP, MQTT, CoAP, LwM2M, SNMP) and the MQTT client library |
| `webconsole` | Vue 3 web console |
| `edgeruntime` | On-site runtime with local database, offline queue, cloud synchronization |
| `productservices` | External service adapters: update, analytics, marketplace, cloud |

## Repository layout

```text
deliverable/      five modules
doc/              global documentation and assistant process notes
script/           cross-module orchestration only
release/          generated source archive, ignored by git
LICENSE           BUSL-1.1 full text
LICENSES          Apache-2.0 full text
.tmp/             temporary assistant workspace, ignored by git
```

## Module layout

Every module contains:

```text
config/    external runtime configuration templates
doc/       module documentation
script/    run.sh, run.ps1, build, package, deploy
src/       production source code
test/      all test code, test scripts, fixtures
```

`webconsole` and `edgeruntime` also contain `web/`.
Modules that need drivers, connections, or plugins also contain `connectivity/`.

## Development

Each module can run independently in development mode:

```bash
cd deliverable/core
./script/run.sh
```

Windows:

```powershell
cd deliverable\core
.\script\run.ps1
```

## Build

One command builds every deployable artifact from a clean tree:

```bash
script/build-source.sh        # Linux, WSL, macOS
script\build-source.ps1       # Windows
```

It writes the boot jars under `deliverable/**/target/` and the console bundle to
`deliverable/webconsole/src/apps/console/dist`. Prerequisites and the OS-packaging
switch are in `doc/build-from-source.md`.

Create the source archive with:

```bash
script/release-package.sh     # -> release/sconnect-<version>.zip
```

## Documentation

Start with `doc/principles.md`, then `doc/requirements.md`, `doc/naming.md`,
`doc/architecture.md`, `doc/modules.md`, `doc/deployment.md`,
`doc/deployment-distributed.md` (the cluster plan), and
`doc/build-from-source.md` (clean build and source archive). `.old` reference
trees are no longer part of the repository; the upstream baseline used by the
parity suite lives in `script/test/parity-baseline.json`.

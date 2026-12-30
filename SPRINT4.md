# Sprint 4 · 从局部拆分到多实例电网仿真

负责人为鲁瑞特。起点是 SConnect × PowSyBl 4.4.4，候选版本为 4.4.5。代码、用例、角色审计和组件验证已经落盘。**EC1 尚未满足，EC2 为 NO-GO。未打发布标签。**

[需求与验收标准](docs/02-requirements/sprint4-backlog.md) · [测试先行门禁](reports/sprint4/stage2-tdd-gate.md) · [用例映射](reports/sprint4/mapping.md) · [执行记录](reports/sprint4/test-runs/run-4.4.5-topology.md) · [缺陷台账](reports/sprint4/defects-sprint4.md) · [阶段报告](reports/sprint4/Sprint4_阶段报告.md) · [基线记录](docs/04-baseline/Sprint4_基线与封板报告.md)

## 课堂演示可以从一次重复提交讲起

同一用户点两次“运行仿真”，网关可能把两个请求分给不同的 Core。如果去重记录和剩余名额各自在进程内维护，两个请求都可能获准。Sprint 4 的验收问题是这次用户操作最终产生了几个任务、占用了几个名额、生成了几份结果。这个例子能把并发正确性和服务可用性分开讲清楚。

```mermaid
flowchart LR
  U[浏览器] --> G["Nginx 网关 / LB<br/>127.0.0.1:28200"]
  G -->|页面| W["WebUI × 2"]
  G -->|API 与 WebSocket| C["Core × 2<br/>鉴权与任务管理"]
  C -->|健康检查与同步请求| S["Simulation × N<br/>PowSyBl"]
  C -->|事务写入任务和待发消息| P[(PostgreSQL)]
  C -->|sim.task.req| K[Kafka]
  K -->|消费组| S
  S -->|sim.task.res| K
  K -->|状态回写| C
  C <--> R[("仿真 Redis / AOF")]
  S <--> R
  C <--> A[("SConnect Redis")]
  D[Docker DNS] -.-> G
  D -.-> C
```

- [Compose 与网关](deliverable/productservices/config/cluster/)使用 Docker Compose 服务名注册、Docker 内置 DNS 发现。网关动态解析 WebUI 和 Core。Core 发现仿真地址后另做 HTTP 健康检查。服务发现与健康检查是两步。Compose 单机部署仍有宿主机和单网关故障风险。
- Core 放行前校验身份、模型、参数和服务健康。携带 `Idempotency-Key` 时按租户、用户、路由和键区分，载荷摘要冲突返回 409。Redis Lua 原子判断容量，默认每个健康仿真副本可容纳 2 个并行任务和 10 个排队任务。未携带键时每次提交独立。
- PostgreSQL 使用唯一约束、任务与 outbox 同事务、带行锁的补投。发送与写回状态之间宕机仍可能重复投递，仿真服务按任务 ID 认领和重放已完成的结果。不能据此声称 Kafka 端到端恰好一次。Redis 幂等绑定有效期 24 小时，数据库唯一映射会继续保留，未实现按 24 小时自动回收数据库记录。
- 模型、结果和图形对象由隔离的仿真 Redis 保存。取消标记、任务视图、终态和领取权跨实例可见。Core 用 Redis 发布订阅转发租户事件。本地 WebSocket 连接、求解线程和短期健康缓存仍属于各自进程。发布订阅不提供离线重放，断线后要重新查询任务状态。
- 业务请求经 Core 鉴权，仿真服务没有宿主端口和主库账户。部署复用原有 SConnect 基础设施。保留原单机模式，`connectivity` 和 `edgeruntime` 源码无改动。当前集群入口仅编排网关、WebUI、Core、Simulation 与 Redis，旧版独立传输服务、Edge 等外围服务的联合回归仍待补做。

## 可以复查的结果

| 证据 | 实测 | 范围 |
| --- | --- | --- |
| [Core](reports/sprint4/build-logs/core-final2.txt) 与 [Simulation](reports/sprint4/build-logs/sim-events2.txt) | 265 + 132 项，失败、错误、跳过均为 0 | Core 仅选取相关测试，Simulation 执行 Maven verify，包含使用替身的单元测试 |
| [网关故障演练](reports/sprint4/stage4-logs/gateway-probe4.txt) | 前 20 次首页请求各分 10 次，停一个 WebUI 后 20 次均成功，重启重新分流。无 Core 时返回 503 和 SIM-503-001 | 真实 WebUI、网关与 Redis，未启 Core |
| [发现与并发](reports/sprint4/stage4-logs/discovery3.txt) | 同一个客户端识别 2→3→2。100 次同键准入得到 1 次预留与 99 次命中。100 次无键有 24 次预留、76 次满额 | 实际仿真容器、Redis、一个 JVM 中的两个准入服务对象。未测 HTTP 提交，关闭 Kafka |
| [跨进程存储](reports/sprint4/stage4-logs/cross-node1.txt) | Core 写入、Simulation 校验并回写、另一 Core 读取并删除 | 三个独立 JVM，使用二进制测试数据 |
| [真实潮流及重投](reports/sprint4/stage4-logs/kafka3.txt) | 两个实际消费者各自分区。IEEE 14 节点交流潮流 3 次迭代收敛，网损 13.393272 MW，重复投递得到相同终态并校验结果对象 | 独立单 broker、两仿真副本、Redis，绕过网页和 Core |
| [PostgreSQL](reports/sprint4/stage4-logs/postgres1.txt) | 竞争同键后只有一个任务和一条 outbox。两个并发事务各领取 10 条消息，提前重领 0 条，超时后可恢复 20 条 | 真实数据库、Core DAO 与 Spring 事务，未启动整个应用 |
| [三轨证据](reports/sprint4/stage4-logs/) | 4.4.4 三轨按预期报错，4.4.5 默认 2 副本和指定 3 副本均通过 | 离线夹具和 Compose 拓扑，不能替代 live 验收 |

本轮 20 条验收用例中，3 条通过、15 条受阻、2 条未执行。其中两条集成用例虽然拓扑断言通过，仍缺少完整行为验证。测试角色补充了映射字段，宿主已按提交逐一核对三份文件哈希，复跑[静态审计](reports/sprint4/audit/recheck.json)通过。

缺少完整 SConnect 账户和已初始化业务环境，本机余量不足以并行容纳双 Core 及整套依赖。本轮未测跨 Core 登录、登出撤权、租户隔离、WebSocket 实际收件、运行中 Core 故障切换、带负载伸缩时的 Kafka 重平衡与 UC-01 至 UC-10 全量回归。请以 [证据范围](reports/sprint4/stage4-logs/scope.txt) 为准。

## 复跑方式

拿到 Git 交付包后，可在包所在目录执行以下命令。已经在本地项目目录的同学可跳过这一步。

```powershell
git clone -b main ./Sprint4-4.4.5.bundle SET_final_lab_sprint4
Set-Location SET_final_lab_sprint4
```

在 Git 工作区根目录运行。以下命令面向 PowerShell，依赖 Python 3.10 及以上、Git Bash 和 Docker Desktop 的 Linux 容器。代码归档解压目录缺少 Git 元数据时，请优先使用附带的 Git bundle 克隆。常规测试与部署无需 DeepSeek 密钥。

### 先检查配置与三轨测试

```powershell
python script/cluster.py check
python script/agents/orchestrator/verify_cluster.py red --round local-red
python script/agents/orchestrator/verify_cluster.py topology --round local-default
$env:SIM_REPLICAS = '3'
python script/agents/orchestrator/verify_cluster.py topology --round local-n3
Remove-Item Env:SIM_REPLICAS
```

红灯检查读取 Git 标签 4.4.4，期望三轨拓扑各自以 1 退出，宿主确认系断言失败后整体返回 0。拓扑测试仅将白名单 JSON 与对应测试目录挂入隔离容器，夹具按固定默认配置执行。使用新的轮次名称保留既有证据。

### 构建与独立探针

这台机器已经有 [四个本地镜像](reports/sprint4/build-logs/image-ids.txt) 和两个编译卷。重新构建时默认使用 `hermes-dev:4.4`，本机实际用的是单独的 Linux 构建镜像，包含 JDK 25、Maven 3.9.16、Node 24 和 pnpm 11.16.0。首次构建需要访问 Maven、npm 和镜像仓库。

```powershell
$env:SC_BUILD_IMAGE = 'sconnect/sprint4-toolchain:4.4.5'
python script/cluster.py build
python script/check/cross_node_probe.py
python script/check/postgres_smoke.py
python script/check/discovery_smoke.py
python script/check/kafka_smoke.py
```

换机没有本地构建镜像时，可使用仓库的 `hermes-dev:4.4` 并去掉上面的环境变量赋值。构建脚本只发送 Git 跟踪的应用文件。Core 临时聚合构建加入 netty-mqtt，并仅在 Linux 临时副本中去掉 Windows winsw 依赖和缺失的 DAO 测试分类包。构建卷为 `sc4-reactor`、`sc4-worker` 和 `sconnect-dev-m2` 等。各部分在本机分步构建验证，未从清空缓存的机器上跑完整的一键安装。

单独演练网关时，先确认本机 28200 端口空闲，然后运行 `python script/check/cluster_smoke.py`。探针会创建独立网络和临时 Compose 项目，在其中停止一个 WebUI，结束后清理本轮项目与测试卷。

### 启动业务集群与后续验收

使用独立的课程环境。将 `script/xaccount.example` 复制为本地的 `script/xaccount`，按模板配置业务账号和数据库凭据。不要把模型 API Key 填到这里。使用已有环境前备份数据库，停用同网络上的旧应用以免 Docker DNS 名称冲突。`--infra` 使用原 `containers` 环境并为缓存开启 AOF，`--seed` 会对空库运行安装器并完成首次业务初始化。启动和扩容会创建或增加 Kafka 分区，缩容不减少分区数。

```powershell
python script/cluster.py up --infra --seed --replicas 2
python script/cluster.py status
python script/cluster.py scale --replicas 3
python script/cluster.py scale --replicas 2
```

已有初始化的基础设施时，用 `python script/cluster.py up --replicas 2`。入口为 [本机网关](http://127.0.0.1:28200/)。运行 live 前，在本地会话提供 `SC_TOKEN`、`SC_ADMIN_TOKEN`、`SC_OTHER_TOKEN`、`SC_TENANT_TOKEN` 和 `SC_MODEL_ID` 等对应测试账号令牌与模型编号。使用测试租户，保留每轮日志。部署涉及真实数据库写入，未在当前电脑执行上述整套命令。

```powershell
python script/agents/orchestrator/verify_cluster.py live --round local-1
python script/cluster.py down
```

`down` 只停止此次应用集群并保留数据卷，基础设施独立管理。需要连续三轮 EC1、补齐历史回归、故障演练和 EC2 独立审计才可评估发布。

## Agent 过程

六个 Hermes 角色使用独立 Docker 挂载并串行执行。BA 冻结需求，三轨测试先落盘，Scrum Master 复核红灯。Dev 只见交付目录、契约与模板。宿主负责运行隔离容器、构建、收集脱敏证据、管理分支和合并。本次按角色分段调用 Hermes 与回合检查，未将流水线 dry-run 计作实际运行。轮次上限、初审退回、测试目录违规和编译失败的修复痕迹保留在 Git 记录、[度量数据](reports/sprint4/metrics.json) 和各轮日志中。度量可能重复采集同一会话累计值，不能直接加总当作 API 账单。

```powershell
python script/agents/orchestrator/run_pipeline.py --repo . --sprints 4 --dry-run
git log --oneline --first-parent 4.4.4..main
```

课堂上可结合“旧版红灯与新版通过”说明回归测试和测试先行，用“两个节点竞争同一配额”说明边界值与并发测试，再用“消费者重投”和“停一个 WebUI”对比幂等性和可用性。静态用例、动态执行结果和阶段准出结论分别保存，同一用例允许多轮执行。

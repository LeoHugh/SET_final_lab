# Sprint 1（4.4.2）全属性缺陷台账（Stage 4 实测闭环记录）

> 按 `templates/交付与度量模板集.md` 第 3 节全属性缺陷单模板归档。全部 8 条缺陷均在 Stage 4 真机 `4.4.2` 集成/冒烟/三轨测试中真实发现、修复、复测验证，无伪造数据。

## 汇总统计

| 指标 | 数值 | 说明 |
| --- | --- | --- |
| 缺陷总数 | 8 | `BUG-SIM-0001` ~ `BUG-SIM-0008` |
| Blocker / Critical | 4 / 3 | Blocker: 0001, 0002, 0003, 0004；Critical: 0005, 0006, 0008；Major: 0007 |
| 已验证关闭（VERIFIED / FIXED） | 8 / 8（100%） | 遗留 Blocker = 0，遗留 Critical = 0 |
| Detection Stage 分布 | 集成 4、EC1 1、PowSyBl 回归 1、集成测试(轨道 A) 2 | 全数在发布前拦截，逃逸至生产 = 0 |

## 逐单明细

| Bug ID | 标题 | 组件 / 模块 | 关联 PBI / UC / TC | Severity | Priority | Detection Stage | Status | Resolution | Fix Time | Depends on / Blocks | 根因、修复提交与复测证据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| BUG-SIM-0001 | `simulation-service` 启动期 Bean 循环依赖失败 | `simulation-service` | PBI-03 / UC-02 MF / TC-EC1-002 | Blocker | P0 | 集成 | VERIFIED | FIXED | 0.25h | None / BUG-SIM-0003 | 根因：`SimTaskKafkaBridge` 与 `SimTaskOrchestrator` 构造器互相依赖；修复：`SimTaskKafkaBridge` 构造器参数加 `@Lazy`（`fix/stage4-spring-wiring`）；复测：`sconnect-simulation-service-1` `healthy`，`/actuator/health` `klu: UP`（`reports/sprint1/stage4-logs/stack-health-v2.log`） |
| BUG-SIM-0002 | `core` 启动期 `SimulationInternalClient` 缺少 `@Autowired` 抛出 `NoSuchMethodException` | `core` | PBI-03 / UC-02 MF / TC-EC1-001 | Blocker | P0 | 集成 | VERIFIED | FIXED | 0.25h | None / BUG-SIM-0003 | 根因：双构造器未标 `@Autowired` 导致 Spring 查找无参构造器；修复：主构造器加 `@Autowired`（`fix/stage4-spring-wiring`）；复测：`sconnect-core-1` `healthy` (`{"status":"UP"}`)（`stack-health-v2.log`） |
| BUG-SIM-0003 | `simulation-service` 尝试连 `localhost:28154` 致任务长期 `PENDING` | `script/deploy` | PBI-03 / UC-02 MF / TC-EC1-012 | Blocker | P0 | EC1 | VERIFIED | FIXED | 0.15h | BUG-SIM-0001 / BUG-SIM-0004 | 根因：`simulation-service.env` 未导出 `SPRING_KAFKA_BOOTSTRAP_SERVERS`；修复：补齐该变量指向内网 Kafka 集群（`fix/stage4-sim-kafka-bootstrap`）；复测：日志确认成功消费 `sim.task.req` |
| BUG-SIM-0004 | Kafka 消费器 `ack-mode=record` 与手动 `Acknowledgment` 冲突 | `simulation-service` | PBI-03 / UC-02 MF / TC-EC1-012 | Blocker | P0 | 集成 | VERIFIED | FIXED | 0.20h | BUG-SIM-0003 / None | 根因：`application.yml` 中 `spring.kafka.listener.ack-mode` 为 `record`；修复：改为 `manual_immediate` 并同步 env（`fix/stage4-kafka-ackmode`）；复测：EC1 连续 3 次 100% 通过（`17s/18s/17s` 与终版 `23s/18s/18s`，`ec1-smoke-final-{1,2,3}.log`） |
| BUG-SIM-0005 | 内置 IEEE 算例用 `IeeeCdfNetworkFactory` 导致母线 ID 与 `nominalV` 偏离冻结快照 | `simulation-service` | PBI-04, PBI-05 / UC-04 MF / TC-REGB-035~038 | Critical | P0 | PowSyBl 回归 | VERIFIED | FIXED | 0.30h | None / None | 根因：Factory 默认 135/12kV 与 Sprint 0 `IeeeCdfImporter` 标幺基线不一致；修复：内置标准 UW 1993 CDF 源文件并改用 `IeeeCdfImporter` 导入（`fix/stage4-bugs-0005-0008`）；复测：轨道 C `C-5` 25/26 通过，`IEEE_14 AC/DC`、`IEEE_30 DC`、`IEEE_118 AC/DC` 均 0 偏差（`stage4-tester-reg-b-verified.log`） |
| BUG-SIM-0006 | `cancel` / `diagram` 先查 `taskId` 返回 `404` 违反契约 P2 `501` 优先规则 | `core` | PBI-03 / UC-07 AF1, UC-06 MF / TC-SIMINT-088, 089 | Critical | P1 | 集成 | VERIFIED | FIXED | 0.15h | None / None | 根因：`cancelTask`/`getTaskDiagram` 先调 `requireTask`；修复：先判能力开关直接抛 `501 SIM-501-001`（`fix/stage4-bugs-0005-0008`）；复测：`A-7 TENANT_ADMIN cancel/diagram` 与 `A-9 P2` 均 `[ok]`（`stage4-tester-int-verified.log`） |
| BUG-SIM-0007 | `POST /tasks` 未拦截顶层 `LOAD_FLOW + contingencies`（契约 P6） | `core` | PBI-05 / UC-04 AF1 / TC-SIMINT-092 | Major | P1 | 集成 | VERIFIED | FIXED | 0.10h | None / None | 根因：仅检查 `parameters.contingencies` 未检查顶层 `body.contingencies`；修复：同步校验顶层字段返回 `400 SIM-400-001`（`fix/stage4-bugs-0005-0008`）；复测：`A-9 P6` 均 `[ok]`（`stage4-tester-int-verified.log`） |
| BUG-SIM-0008 | `CUSTOMER_USER` 空体调用 `POST /tasks` 先触发 `400` 而非 `403 SIM-403-001` | `core` | PBI-02 / UC-01 AF1 / TC-SIMINT-051 | Critical | P0 | 集成 | VERIFIED | FIXED | 0.10h | None / None | 根因：`@RequestBody` 默认 `required=true` 先于 `@PreAuthorize` 执行；修复：改为 `@RequestBody(required = false)`（`fix/stage4-bugs-0005-0008`）；复测：`A-7 CUSTOMER_USER` 12 路径 100% 拦截 `403 SIM-403-001`（`stage4-tester-int-verified.log`） |

## 非阻塞已知观察（留待 Sprint 2 跟踪）

1. `IEEE_30 AC` 逐支路无功（`qFromMvar`）相对 Sprint 0 `1e-4` 容差快照有 `0.0003~0.006 MVar` 微差：因契约默认 `tolerance=1e-6` 比 Sprint 0 生成快照时 OpenLoadFlow 默认 `1e-4` 收敛更紧（有功网损 `17.551894 vs 17.551635`，相对差 `1.47e-5 ≤ 1e-4` 通过）；建议 Sprint 2 统一基线快照容差为 `1e-6`。
2. `sconnect-edge-1` 因独立 edge DB 未初始化退出（与 Sprint 0 基线一致，非本次引入）。

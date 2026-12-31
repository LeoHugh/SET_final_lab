# Sprint 4 基线与封板报告（4.4.5 候选，负责人 鲁瑞特）

编写：scrum-master；最终门禁归档 2026-12-31。**EC2 = NO-GO，4.4.5 未封板、不打发布标签。** 2026-12-30 原始记录原样附于文末并标注历史，过往结论未改为通过。

## 最终基线事实（最新实测）

- 当前构建：`08493fb`（最终产品提交）；负责人：鲁瑞特；候选版本 `4.4.5`；无发布 tag；镜像见 `reports/sprint4/build-logs/images-final.txt`（本地构建，未 push registry）。
- 最终镜像（`sconnect/*:4.4.5`）：
  | 镜像 | 本地镜像 ID |
  | --- | --- |
  | sconnect/gateway:4.4.5 | sha256:37306806bdea61bdfd43edf07996f5098d5380ed102c111aead9e6515eb16f88 |
  | sconnect/app:4.4.5 | sha256:0bdcaa1b1f3a0958e159ce196d82c1682fb91695689e3bcbcea3c41e4cc3ba4d |
  | sconnect/simulation:4.4.5 | sha256:93e843965f2a46547bc5b27000d1af79e12f312ebb61d0071b584d881b6a3454 |
  | sconnect/transport-http:4.4.5 | sha256:56a5482a32a2190653f848df2d7e3c6d3176743ff95739b49b4adfdfa91bd4c9 |
  | sconnect/webconsole:4.4.5 | sha256:55146b72f950d42cd389eeea0c40b13d7680280ab6c6bcc29b808f507a31f03c |
- 最终构建测试实测：Core `314/314`、Simulation `132/132`，0 失败/0 错误/0 跳过（`reports/sprint4/stage4-logs/scope-live.txt` 第 4 条；测试替身仅用于单测）。
- 覆盖率实测：改动可执行行 `1125/1460 = 77.05%`，全文件 `3278/4152 = 78.95%`（30 文件；`python script/agents/orchestrator/changed_coverage.py`，`reports/sprint4/build-logs/coverage-final.json`）。
- 实机 final 四轮（最终构建，18s 单请求超时，三轨）：`index-final-1..4.json` 各 20 条，共 80 条记录 = **79 PASS / 1 FAIL**；final-1 `TC-CLSIM-0006` `POST /api/simulation/tasks` 超时（`BUG-LIVE-008`，保留观察），final-2/3/4 各 20/20 PASS；`final-commands.txt` 记录 `aggregate rc=1`，final-4 补充批次三轨 rc=0。
- 专项实测（抽样）：`logout-live.txt` 同秒登出四次 PASS、rc=0；`state3-live.txt` 停 Core-1 后 20 读全 200、重启 Core+Redis 后幂等重放 202 同 task 同 SHA256、IEEE 14/30/118 AC/DC 网损 status=PASS、rc=0。

## 对照流程手册表 2 的门禁结论

| 门禁 | 表 2 准出标准要点 | 实测 | 判定 |
| --- | --- | --- | --- |
| EC1 准入 | 基线打标、契约冻结、环境与数据就绪、测试计划与红灯脚本就绪、OpenAPI/AsyncAPI CI、4.4.1 单机冒烟、`tests/qa-suite/` 骨架 | 环境与实机栈就绪、红灯与 Test Run 记录存在；`4.4.1` Tag/OpenAPI/AsyncAPI CI/4.4.1 单机冒烟 本回合未执行核验命令；旧版 4.4.4 完整 EC1 脚本未对新版套用 | 未作全量 EC1 放行（不声称全量 EC1 实测） |
| EC2 准出 | 计划用例失败 0；P0/P1=0；覆盖率/性能达标；三级报告与证据 | 计划用例仍有 1 FAIL（`BUG-LIVE-008`）；旧版 37 路径未全量执行；P1 `BUG-LIVE-005`、`BUG-LIVE-008` 保留观察，历史 P0 `BUG-ENV-0002` 记录 OPEN/BLOCKED 未改；覆盖率达标（77.05%≥75%），性能 P95/MTTR 未执行；三级报告见 `reports/sprint4/Sprint4_阶段报告.md` | **NO-GO** |

## 缺陷与未决风险（最终）

1. 台账 `reports/sprint4/defects-sprint4.md`：唯一编号 17 条（原始 9 条 + `BUG-LIVE-001..008`；`BUG-ENV-0002` 两表重复计 1）。最终复测：`BUG-LIVE-006` 同秒登出 4/4 PASS、`BUG-LIVE-007` 重启 Redis 首读回 202（无 503）通过；`BUG-LIVE-005` 曾 verify-3 N-1 轮询超时，保留观察（repeat/final-2..4 通过但根因未确定）；`BUG-LIVE-008` 新登记保留观察。
2. 未执行/未覆盖：旧版 UC-01 至 UC-10 的 37 条路径全量验收、Edge 部署、旧版 4.4.4 EC1 全量脚本、全部写入故障窗口、大规模多宿主容灾、P95/压测/MTTR、静态扫描复杂度/重复率。
3. 历史夹具问题如实保留（`reports/sprint4/stage4-logs/previous-fixtures.txt`）：`regression-powsybl run-sprint2.sh --fixtures-only rc=1`，IEEE 14/30/118 CDF sha256 与 sizeBytes 与 CRLF 冻结 manifest 不符（现行 LF 与 4.4.4 逐字节一致），且强制 `待红灯/待执行` 旧状态标记；未改历史用例或阈值。该旧版结果不计入 4.4.5 验收。

## 补测与封板前置条件

1) 对 `BUG-LIVE-008` 增加服务端受理比对后复测 `TC-CLSIM-0006`，并对 `BUG-LIVE-005` 定位 N-1 轮询超时根因；2) 将 EC1 检查项（4.4.1 Tag、契约/OpenAPI/AsyncAPI CI、4.4.1 单机冒烟、红灯脚本、qa-suite 骨架）按新版端口/容器名/镜像逐项真实执行并归档命令与退出码；3) 补齐旧版 37 路径对应关系、P95/MTTR 与静态扫描；4) 仅在 EC1 全量真实执行且零失败、EC2 全部准出标准满足后，再评审是否打 `4.4.5` 标签（当前禁止）。

## 课程知识（两点）

1. 可观测判据优于近似计时：同秒登出以服务端 `iat` 秒数判定（`logout-live.txt` 四次 `same second by server iat True`），首轮误用宿主钟/服务时钟比对已废弃；边界用例必须在被测系统内取可观察量。
2. 1:N 分离与诚实归档：静态用例库只保留规格，执行结果按 `run-<version>-<round>.md` 独立记录；旧版回归 B 因强制状态标记 rc=1（`previous-fixtures.txt`），本次不改历史用例，仅以 `index-final-*` + `run-4.4.5-final-*` 记录 79 PASS/1 FAIL，未测项写“未执行”。

---

## 历史版本（2026-12-30 原始记录，原样保留、不改写）

# Sprint 4 基线与封板报告（4.4.5 候选）

编写：scrum-master；2026-12-30。4.4.5 未封板，无发布标签（tag）。

EC2=NO-GO

## 基线事实
- 版本状态：候选 4.4.5；未封板；无 tag；四个镜像仅本地构建，未 push registry（build-logs/image-ids.txt，rc=0）。
- 工具链镜像：sconnect/sprint4-toolchain:4.4.5。
- 门禁：EC1 未执行（live 双 Core 与三轮连续 EC1 未执行）；EC2=NO-GO。
- 缺陷：defects-sprint4.md 共 9 条，已修复/关闭 8 条，环境阻塞 1 条（BUG-ENV-0002）；BUG-QA-0004 已复核关闭（audit/recheck.json：rc=0、GO，critical/major/duplicates/bad_width_rows 均为 0，按 60882bb 与三轨提交 a65859d/71e99bd/c14bdd7 比对旧/新 SHA-256 及两份报告，历史 Test Run 未改）。

| 镜像 | 本地镜像 ID |
| --- | --- |
| sconnect/gateway:4.4.5 | sha256:11302c0ac45386001cf5f30bd75f4891b53eb9f9cd4c50ab8d11817dbc69236d |
| sconnect/app:4.4.5 | sha256:19812f3b56ade9b5bcc2945c91ce64644adf45b9e689cebca84dec6b153d60fa |
| sconnect/simulation:4.4.5 | sha256:8306a36f7c34cbd79504ed7ec63dfeca0e013e1453d7a6e34e3c758403851944 |
| sconnect/webconsole:4.4.5 | sha256:8681c602b6e1c6c72ec4ebd91372769a50ef8859ac14a424b6dfe47a0b69e393 |

## 未决风险
1. BUG-ENV-0002（P0，OPEN/BLOCKED）：无 live 双 Core/令牌/故障注入栈，UC01..10、登录/撤销/WS/故障切换、Kafka 负载下伸缩全未测。
2. 无 EC1 真实执行证据，三轮连续 EC1 未执行。
3. BUG-QA-0004（P1）：已复核关闭（audit/recheck.json rc=0、GO；见基线事实）。
4. 覆盖率、静态扫描、P95、MTTR 未采集；缺陷台账缺 Severity。

## 补测步骤
1) 初始化 SConnect 基础设施，配置本地 xaccount、认证账号与模型 ID，按 SPRINT4.md 启动全栈集群（compose，双 Core 双 webconsole）。
2) 执行 live 套件：登录/角色撤销/WS/故障切换、Kafka 负载下伸缩、UC01..10。
3) 连续三轮 EC1，每轮落独立 reports/sprint4/test-runs/run-4.4.5-<round>.md，记录命令、退出码、日志路径。
4) 补 JaCoCo 与 P95/MTTR 采集；仅 EC1 零失败后重审 EC2 并考虑打标签。

## 课程知识
1. 探针 rc=0 不能折算验收：postgres1 仅证明 1 binding/1 task/1 outbox 与 FOR UPDATE SKIP LOCKED 下 10+10 任务无提前回收、租约到期回收 20（未见 live 启动）。
2. 1:N 分离：静态用例库不带执行状态，结果按 run-<version>-<round>.md 独立归档（现有 run-4.4.5-redlight、run-4.4.5-topology）。


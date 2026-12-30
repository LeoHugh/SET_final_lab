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

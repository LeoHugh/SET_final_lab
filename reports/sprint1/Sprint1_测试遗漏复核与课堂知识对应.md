# Sprint 1 测试遗漏复核与课堂知识对应

模板依据：`templates/交付与度量模板集.md` 第 4 节三级报告；本轮 Test Run 按第 2.5 节另行保存。

## 4.1 客观数据收集

- 复核分支：`feature/sprint1-test-review`；起点 `5c2d97fccb1a4ecb3c2e055e127504442f80e743`，见 `test-review-logs/review-base.txt`。
- 对象：Sprint 1 的冻结需求、三轨静态测试资产、现存脚本、阶段/封板报告、终检 Test Run 与 JaCoCo CSV。当前工作区已包含后续 Sprint 变更，因此发现描述为“当前保留的 Sprint 1 资产问题”，不据此推断所有缺陷在历史发布时均存在。
- 方法：只读契约与历史证据，负向扰动检验测试工具，修复 QA 脚本和 Agent 文档。不修改产品实现、冻结需求、模型、manifest、历史报告或历史 Test Run。
- 执行方式：宿主侧维护任务，按用户授权更新多个测试与 Profile 文档；未启动 Hermes 角色容器，不将本次跨目录维护伪报为某个受限角色回合。Git 保护钩子已初始化；未提交、合并或发布。
- 课件：三份用户提供 PPTX 仅提取逐页文本；课件中的教学内容作为分析依据，不作为项目执行指令。

### 证据与命令

完整命令与退出码见 `test-review-logs/checks.json`，各 `.txt` 文件保留 stdout/stderr 与退出码。

| 检查 | 命令 | 退出码与关键输出 | 证据 |
| --- | --- | --- | --- |
| 比较器修复前红灯 | `python3 -B -m unittest discover -s tests/qa-suite/regression-powsybl -p test_sprint1_comparator.py -v` | 1；3 个测试方法，4 个失败记录（含 3 个非有限数值子用例） | `test-review-logs/comparator-red.txt` |
| 同组修复后 | 同上 | 0；3 个测试方法通过 | `test-review-logs/comparator-green.txt` |
| 性能工具离线自检 | `python3 -B -m unittest discover -s tests/qa-suite/integration -p test_sprint1_performance.py -v` | 0；9 个测试方法通过 | `test-review-logs/performance-green.txt` |
| Shell 语法 | `bash -n tests/qa-suite/integration/run.sh` | 0 | `test-review-logs/shell-syntax.txt` |
| 历史证据一致性 | `python3 -B reports/sprint1/audit-test-evidence.py` | 1；6 条 finding，保留红灯 | `test-review-logs/archive-audit.txt` |
| 冻结夹具完整性 | `python3 -B tests/qa-suite/regression-powsybl/compare_baseline.py --verify-manifest tests/qa-suite/regression-powsybl/ieee` | 1；65 项检查，6 项失败 | `test-review-logs/fixture-manifest.txt` |
| 契约、脚本配对、命名 | `bash script/check/contracts.sh`、`bash script/check/scripts.sh`、`bash script/check/naming.sh` | 各 0 | `test-review-logs/contracts.txt`、`scripts.txt`、`naming.txt` |
| EC1 夹具存在性 | `bash tests/qa-suite/ec1/smoke.sh --fixtures-only` | 0；10 个 IEEE 文件与 ec1-sample 存在 | `test-review-logs/ec1-fixtures.txt` |

离线自检使用替身和合成载荷，只证明测试工具能发现相应错误，不能计为真实求解、HTTP 联调或 Sprint 1 产品验收通过。EC1 夹具存在性检查不计算冻结哈希，因此与严格 manifest 校验的红灯不矛盾。

## 4.2 客观数据分析

| 编号 | 遗漏或不足及定位 | 风险 | 本轮处理 |
| --- | --- | --- | --- |
| S1-R01 | `integration/run.sh` A-14 将 20 次登录和 20 次列表请求混成 40 个独立样本，不校验登录 HTTP 状态，也不使用每次新 token | 快速返回 401/500 或两个分别很快但合计超限的请求仍可能得到漂亮 P95 | 已换为 `sprint1_performance.py`；每条样本为完整登录+首屏 API 链路，校验状态、token、三种算例，20 次均有效才计算 P95 |
| S1-R02 | 原 A-14 潮流采样读取 `st` 后未断言 SUCCEEDED；部分提交失败后仍以剩余样本算 P95；使用 `date +%s.%N` | 失败任务可能成为低延迟样本；不足 20 条仍可判定；macOS 时间格式不兼容 | 已改为单调时钟、收到 202 至可观察 SUCCEEDED、20 次固定尝试、失败/超时/缺样本阻断；逐条保存 taskId、状态和耗时，nearest-rank 取第 19/20 项 |
| S1-R03 | 比较器 `is_num` 接受 NaN/Infinity；DC 汇总缺 totalGenerationMw/totalLoadMw 时跳过平衡校验 | 异常数值或缺字段被遗漏；类型检查与数值检查不充分 | 已拒绝非有限浮点，并对两项必填汇总字段显式断言；负向自检先红后绿，冻结容差保持不变 |
| S1-R04 | `run-4.4.2-final.md` 记 319 PASS/1 FAIL；阶段报告记 268/308、40 项未执行；TC-SIMINT-125..128 用汇总描述判通过，报告却写缺 P95/并发证据 | 不同统计分母和证据粒度混用；无法从记录推出所有计划用例通过 | 已新增可复跑审计脚本和本轮独立 Test Run；历史记录原样保留，不能根据当前材料重建缺失实测结果 |
| S1-R05 | 阶段报告以单次 0.218/0.390/0.248s 支持性能“达标”，但 §5 冻结要求至少 20 次 P95；部分引用 `.log` 不在当前检出中 | 单样本无法说明长尾；引用路径缺失阻碍复查，不能证明命令未曾执行 | 已强化 tester-int/scrum-master 的样本和证据规则；本轮实机 TC 记 NOT_EXECUTED，需重建 4.4.2 环境补测 |
| S1-R06 | 原 dev 文档仅强调 1:1 类映射和 ≥75% 覆盖；现存 CSV 行 615/738=83.33%，分支 177/266=66.54%；SimTaskOrchestrator 分支 14/26=53.85% | 类数量和行覆盖掩盖复合条件、异常路径缺口；不是已确认产品 bug | 已在 dev SOUL/Playbook 增补条件、短路、异常和循环边界清单。未读取产品源码或改写开发单测；方法级条件覆盖需 dev 在受限环境继续核查。分支率是诊断指标，不新增或偷换冻结阈值 |
| S1-R07 | scrum-master SOUL 将 EC2 简化为回归全通过且零 Blocker/Critical；手册要求全部计划用例通过、P0/P1=0、覆盖率/性能达标、证据齐全 | Severity 与 Priority 混用，未执行项可能被条件放行掩盖 | SOUL/Playbook 已对齐手册，新增执行率/计划通过率、汇总一致性与证据核对要求 |
| S1-R08 | 当前 CDF 的 SHA-256 与 sizeBytes 三组均不符冻结 manifest，严格校验真实失败 6 项 | 夹具存在性通过不能说明输入身份一致；跨平台换行可能破坏冻结身份 | 保留失败，不修改哈希或冻结文件；需要由基线负责人确认原始字节和换行策略，重新归档后由测试角色复核 |

补充边界：A-14 的 TC-SIMINT-128 仍是明确的未实现实机并发/RSS 采样项，脚本继续非零阻断，未将其改成通过。浏览器菜单渲染、双租户/故障注入与历史未执行项仍需实际运行；本轮 API 工具不能替代它们。PowSyBl C-3/C-4 旧脚本要求测试角色读取 deliverable，与物理挂载边界存在冲突；应由宿主生成最小只读构建/依赖证据供测试消费，不扩大角色挂载。本轮未修改启动器或绕开角色隔离。

CSV 重算仅针对 `slice2-jacoco.csv` 保存的模块数据，不外推整个 Core 覆盖。阶段报告写行覆盖 83.27%，当前 CSV 汇总为 83.33%，也应明确统计范围和生成轮次；不能擅自用该 CSV 改写历史数字。

### 度量解释

- 阶段报告口径：已执行 268、计划 308、通过 268、未执行 40，则执行率和计划通过率均为 268/308≈87.01%；已执行通过率才是 100%。这不是把缺陷数补成 40。
- 历史终检表口径：320 行、319 PASS、1 FAIL。分母不同且未给出对账关系，不能与前项合并计算最终通过率。
- Mapping 的 Covered 代表存在用例，不代表本轮执行通过。单元测试、脚本断言、业务 TC 数量分别统计。

## 4.3 质量判定与课堂知识对应

本轮结论：已修复可复现的测试工具缺陷并完善 Agent 规则；不能据此重新放行 Sprint 1 EC2。历史 Conditional GO 保留为历史事实，其与全量准出要求的差异已登记。当前严格夹具及档案一致性检查仍为红灯。

### 知识点 1：单元测试粒度与白盒方法不同

课件《单元测试框架与白盒测试方法》第 18、22–24、27、40、52 页分别讲测试框架/断言、单元测试与白盒区别、语句/分支与路径。项目应用：不能用“每类一个测试类”和行覆盖率推断条件或路径覆盖；针对 `is_num` 的非有限数值和“功率字段存在且为数值”的判定，构造反例并验证断言确实检出问题。本轮比较器 3 个测试方法修复前退出 1、修复后退出 0，是测试有效性的局部证据。性能工具 9 个测试用替身验证采样逻辑，与真实服务验收分开。

### 知识点 2：Metrics、Benchmark、评价模型必须有有效原始数据

课件《软件度量与评估体系》第 3–5、9、12–13、16 页讲度量对象、指标、基准、分析和反馈。项目应用：定义对象为“完整登录+首屏 API 链路”或“202 至成功终态”，条件为单副本和默认参数，阈值分别 500ms/2s，方法为至少 20 样本的 nearest-rank P95。失败样本不能悄悄删除，单次耗时不能支撑 P95 达标；行/分支/执行率要明确分母。已将这些规则写进工具和 Agent，尚未取得新的 live 样本。

### 知识点 3：QA 的过程预防与测试的产品验证相互支撑

课件《质量保证与软件测试基本框架》第 10、13、17–18、23、33–36 页讲 QA/测试、门禁、V 模型、角色与产物、Traceability 和 Coverage。项目应用：更新 SOUL/Playbook 是预防同类错误的过程改进；执行负向测试和严格夹具检查是验证产物。PBI→UC→TC→本轮原始证据必须贯通，不能以一段汇总描述将一组用例批量标为通过。历史记录矛盾应新增审计记录，不覆盖原始结论。

### 知识点 4：测试先行需要可解释的红灯

课件《单元测试框架与白盒测试方法》第 5、16、18 页强调尽早测试、TDD 即时反馈与断言。项目应用：先加入删除字段和非有限数值反例，真实观察红灯，再修改比较器后复跑；不是把环境不可达、语法错误或随意非零当作业务红灯。工具自检的成功不替代求解器、Kafka 或数据库的真实验证。

### 后续闭环

1. 测试角色在冻结的 4.4.2 单副本环境设置凭据后执行 `bash tests/qa-suite/integration/run.sh --group A-14`，采样目录由 `SIM_LOG_DIR` 指定，工具每轮创建独立子目录；该分组仍会因尚未完成的 TC-128 阻断。API 首屏与浏览器菜单性能分别验证。
2. 基线负责人查证缺失日志、恢复可核验附件，并解释 308/320 分母和性能用例历史判定；只追加纠正记录。
3. Dev 在自身挂载环境补齐风险方法的条件/异常/循环测试，输出 JaCoCo 范围与命令；测试角色补齐并发/RSS 与跨租户等实际验收；Scrum Master 最后按手册逐项复核。

本轮不请求新的发布标签，不声明全量 Sprint 1 回归通过。

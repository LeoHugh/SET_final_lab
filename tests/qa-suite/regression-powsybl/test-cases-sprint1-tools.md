# Sprint 1 数值比较器自检规格

模板：`templates/交付与度量模板集.md` 第 1、2 节。以下仅验证比较器，不作为真实求解通过证据。

| TC ID | 关联 UC / AC | 测试类型与方法 | 前置条件 | 测试步骤 / 输入 | 预期结果（可观测断言） | 优先级 |
| --- | --- | --- | --- | --- | --- | --- |
| TC-S1NUM-001 | UC-04 MF；PBI-05；TC-REGB-019/029 | 边界 / 等价类 | Python 3 标准库 | 执行 `test_sprint1_comparator.py`；构造绝对/相对容差、零基准、超差、布尔/字符串/null | 容差内接受；超差与伪数值拒绝；不改变冻结容差 | P1 |
| TC-S1NUM-002 | UC-04 MF；PBI-05；TC-REGB-040/042 | 异常 / 非有限数值 | Python 3 标准库 | 执行同文件；向数值类型判断分别传入 NaN、正/负 Infinity | 三种值均拒绝作为合法数值，避免 nullable/负载率校验误放行 | P1 |
| TC-S1NUM-003 | UC-04 MF；PBI-05；TC-REGB-029 | 异常 / 删除字段扰动 | Python 3 标准库 | 执行同文件；构造最小 DC 比较输入，分别删除 totalGenerationMw 和 totalLoadMw | 完整输入无差异；删除任一字段均报告准确的 summary 字段路径，不能静默跳过平衡校验 | P1 |

| UC | 路径 | 验收要点摘要 | 覆盖 TC ID | 覆盖状态 | 备注 / 缺陷 |
| --- | --- | --- | --- | --- | --- |
| UC-04 | MF | 容差、数值类型与功率字段比较器自检 | TC-S1NUM-001, TC-S1NUM-002, TC-S1NUM-003 | Covered | 不修改冻结模型、快照或历史 Test Run |

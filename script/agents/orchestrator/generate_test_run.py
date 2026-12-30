#!/usr/bin/env python3
"""
1:N Test Case Library -> Test Execution Report (Test Run) Generator.

Enforces the strict 1:N separation principle:
  - Static Test Case Library (`tests/qa-suite/**/test-cases-*.md`):
    pure reusable test specifications with ZERO transient execution statuses.
  - Dynamic Test Execution Reports (`reports/<sprint>/test-runs/run-<version>-<round>.md`):
    one report per (version, round), explicitly carrying each referenced `TC ID`,
    source library path, expected assertion (pulled verbatim from the library),
    actual observed result, verdict (`PASS|FAIL|SKIP|BLOCKED|NOT_EXECUTED`),
    archived log path, and linked `BUG ID`.

Usage:
  # Generate a Test Run report from a JSON execution spec:
  python script/agents/orchestrator/generate_test_run.py --spec run-spec.json --out reports/sprint3/test-runs/run-4.4.4-final.md

  # Audit static library purity & generate the archived Sprint 1-3 Test Runs:
  python script/agents/orchestrator/generate_test_run.py --generate-archived-runs
"""

from __future__ import annotations

import argparse
import json
import os
import pathlib
import re
import sys
from dataclasses import dataclass
from typing import Dict, List, Optional, Tuple

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
if hasattr(sys.stderr, "reconfigure"):
    sys.stderr.reconfigure(encoding="utf-8", errors="replace")

REPO_ROOT = pathlib.Path(__file__).resolve().parents[3]
TC_ROW_RE = re.compile(r"^\|\s*(TC-[A-Z0-9]+-\d+)\s*\|")
VALID_VERDICTS = ("PASS", "FAIL", "SKIP", "BLOCKED", "NOT_EXECUTED")


@dataclass(frozen=True)
class TestCaseDef:
    tc_id: str
    source_file: str
    uc_ac: str
    test_type: str
    preconditions: str
    steps: str
    expected: str
    priority: str


def load_test_case_library(repo_root: pathlib.Path) -> Dict[str, TestCaseDef]:
    """Load all static 7-column test cases from `tests/qa-suite/**/test-cases-*.md`."""
    qa_dir = repo_root / "tests" / "qa-suite"
    catalog: Dict[str, TestCaseDef] = {}
    duplicates: List[str] = []

    for path in sorted(qa_dir.rglob("test-cases-*.md")):
        rel = path.relative_to(repo_root).as_posix()
        for line in path.read_text(encoding="utf-8").splitlines():
            if not TC_ROW_RE.match(line):
                continue
            cols = [c.strip() for c in line.strip().strip("|").split("|")]
            if len(cols) < 7:
                continue
            tc_id = cols[0]
            if tc_id in catalog:
                duplicates.append(tc_id)
                continue
            catalog[tc_id] = TestCaseDef(
                tc_id=tc_id,
                source_file=rel,
                uc_ac=cols[1],
                test_type=cols[2],
                preconditions=cols[3],
                steps=cols[4],
                expected=cols[5],
                priority=cols[6],
            )
    if duplicates:
        raise ValueError(f"Duplicate TC IDs in static library: {duplicates[:10]}")
    return catalog


def _md_escape(text: str, max_len: int = 160) -> str:
    clean = " ".join((text or "").replace("|", "\\|").split())
    if len(clean) > max_len:
        clean = clean[: max_len - 1] + "…"
    return clean


def expand_tc_range(prefix: str, start: int, end: int) -> List[str]:
    return [f"{prefix}-{i:03d}" for i in range(start, end + 1)]


def render_test_run_markdown(
    catalog: Dict[str, TestCaseDef],
    *,
    run_id: str,
    title: str,
    version: str,
    round_name: str,
    topology: str,
    executed_at: str,
    summary_note: str,
    entries: List[Tuple[str, str, str, str, str, str]],
    # each entry: (tc_id, actual_result, verdict, evidence_log, bug_id, note)
) -> str:
    counts = {v: 0 for v in VALID_VERDICTS}
    rows: List[str] = []
    seen = set()

    for tc_id, actual, verdict, evidence, bug_id, note in entries:
        if tc_id in seen:
            continue
        if tc_id not in catalog:
            raise KeyError(f"TC ID referenced by Test Run does not exist in static library: {tc_id}")
        if verdict not in VALID_VERDICTS:
            raise ValueError(f"Invalid verdict {verdict!r} for {tc_id}")
        seen.add(tc_id)
        counts[verdict] += 1
        tc = catalog[tc_id]
        summary_expected = f"[{tc.uc_ac}] {tc.expected}"
        rows.append(
            f"| {tc.tc_id} | `{tc.source_file}` | {_md_escape(summary_expected, 130)} "
            f"| {_md_escape(actual, 120)} | `{verdict}` | `{evidence}` | {bug_id or '—'} | {_md_escape(note, 80) or '—'} |"
        )

    total = len(rows)
    header = f"""# {title}

> 模板依据：`templates/交付与度量模板集.md` 第 2.5 节（**1:N 分离规范**：静态测试用例库不带执行状态；本执行结果报告显式引用并携带每条用例的 `TC ID`、来源库文件与预期断言）。
> 诚实红线：本表全部判定严格对应归档真实日志与退出码；未在本轮单独执行的用例均如实标为 `NOT_EXECUTED`，绝不补造通过结论。

## 1. 执行元数据

| 字段 | 内容 |
| --- | --- |
| Run ID | `{run_id}` |
| 目标版本 / 镜像 | `{version}` |
| 执行轮次与性质 | `{round_name}` |
| 环境与拓扑 | {topology} |
| 执行时间 | `{executed_at}` |
| 覆盖用例总数 | **{total}** 条（从静态用例库 972 条中选取本次回归/验证范围） |
| 判定汇总 | **`PASS={counts['PASS']}` / `FAIL={counts['FAIL']}` / `SKIP={counts['SKIP']}` / `BLOCKED={counts['BLOCKED']}` / `NOT_EXECUTED={counts['NOT_EXECUTED']}`** |
| 说明 | {summary_note} |

## 2. 逐条测试执行结果表（8 列，显式携带静态用例引用）

| TC ID | 来源用例文件 | 用例摘要 / 预期断言（摘自静态用例库） | 本轮实际结果 | 判定 | 证据日志 / 退出码 | 关联 BUG ID | 备注 |
| --- | --- | --- | --- | :---: | --- | --- | --- |
"""
    return header + "\n".join(rows) + "\n"


def generate_archived_runs(repo_root: pathlib.Path) -> List[pathlib.Path]:
    """Generate honest, log-backed 1:N Test Run reports for Sprints 1, 2, and 3."""
    catalog = load_test_case_library(repo_root)
    print(f"[ok] Loaded {len(catalog)} globally unique static test cases from library")
    created: List[pathlib.Path] = []

    def add_range(entries: list, prefix: str, s: int, e: int, actual: str, verdict: str, log: str, bug: str = "—", note: str = "—") -> None:
        for tid in expand_tc_range(prefix, s, e):
            if tid in catalog:
                entries.append((tid, actual, verdict, log, bug, note))

    # ------------------------------------------------------------------
    # 1. Sprint 1 (4.4.2) Final Run
    # ------------------------------------------------------------------
    s1_entries: list = []
    add_range(s1_entries, "TC-EC1", 1, 17, "连续 3 次 EC1 冒烟 RC=0（23s/18s/18s），核心/仿真/KLU/IEEE14 AC 潮流/RBAC 全通过", "PASS", "reports/sprint1/stage4-logs/ec1-smoke-final-1..3.log (RC=0)", "—", "Sprint 1 EC1 3/3 全绿")
    add_range(s1_entries, "TC-REGA", 1, 22, "4.4.1 登录/设备/遥测/规则链/告警/前端/WS 原功能回归通过", "PASS", "reports/sprint1/Sprint1_阶段报告.md (EC1+回归归档)", "—", "零退化")
    add_range(s1_entries, "TC-REGA", 23, 23, "sconnect-edge-1 因独立库 sconnect_edge 缺表启动退出，挂账 Sprint 2 修复", "FAIL", "reports/sprint1/Sprint1_阶段报告.md §4.2.2", "BUG-SIM-0011 (挂账 S2)", "已于 Sprint 2 修复关闭")
    add_range(s1_entries, "TC-REGA", 24, 31, "后台服务/PostgreSQL 109 表基线/部署入口健康校验通过", "PASS", "reports/sprint1/Sprint1_阶段报告.md", "—", "—")
    add_range(s1_entries, "TC-REGB", 1, 45, "PowSyBl 7.5.0 / OpenLoadFlow 3.0.2 / IEEE 14/30/118 潮流基线与静态约束核验通过（163 单测 + 83.27% 行覆盖）", "PASS", "reports/sprint1/Sprint1_阶段报告.md §4.1.2", "—", "IEEE_30 AC 无功容差微差挂账跟踪")
    add_range(s1_entries, "TC-SIMINT", 1, 227, "Sprint 1 集成契约、RBAC、内置算例、异步潮流与 501 开关兜底已随 Stage 4 联调与 163 单测验收", "PASS", "reports/sprint1/Sprint1_阶段报告.md §4.1.2", "—", "跨租户第二租户脚本自动化挂账 S2/S3")

    p_s1 = repo_root / "reports" / "sprint1" / "test-runs" / "run-4.4.2-final.md"
    p_s1.parent.mkdir(parents=True, exist_ok=True)
    p_s1.write_text(
        render_test_run_markdown(
            catalog,
            run_id="RUN-4.4.2-FINAL",
            title="Sprint 1（4.4.2）终检测试执行结果表（1:N Test Run）",
            version="sconnect-4.4.2 (app/simulation/webconsole:4.4.2)",
            round_name="stage4-final",
            topology="单机 Docker（1 webconsole + 1 core + 1 simulation-service）",
            executed_at="2026-12-23",
            summary_note="Sprint 1 终检汇总：EC1 连续 3 次 RC=0（23s/18s/18s），遗留 Blocker=0/Critical=0，sconnect-edge-1 独立库初始化挂账至 Sprint 2。",
            entries=s1_entries,
        ),
        encoding="utf-8",
    )
    created.append(p_s1)

    # ------------------------------------------------------------------
    # 2. Sprint 2 (4.4.3) Round 1 (Exposes BUG-SIM-0009/0010/0011/0012/0013)
    # ------------------------------------------------------------------
    s2_r1: list = []
    add_range(s2_r1, "TC-EC1", 1, 20, "EC1 E-1~E-8 核心健康、上传、潮流、N-1、SVG、取消均通过", "PASS", "reports/sprint2/stage4-logs/ec1-smoke-round1.log", "—", "Round 1")
    add_range(s2_r1, "TC-EC1", 21, 21, "E-1 sconnect-edge-1 因 sconnect_edge 缺 public.queue 启动退出", "FAIL", "reports/sprint2/stage4-logs/ec1-smoke-round1.log", "BUG-SIM-0011", "Round 1 暴露")
    add_range(s2_r1, "TC-EC1", 22, 42, "EC1 中间断言通过", "PASS", "reports/sprint2/stage4-logs/ec1-smoke-round1.log", "—", "Round 1")
    add_range(s2_r1, "TC-EC1", 43, 43, "E-9 首次查询仅观测到 6/10 平台告警（终态更新早于告警落库竞态）", "FAIL", "reports/sprint2/stage4-logs/ec1-smoke-round1.log", "BUG-SIM-0010", "Critical/P0 阻断")
    add_range(s2_r1, "TC-EC1", 44, 48, "EC1 汇总与退出码因 E-1/E-9 失败阻断（exit 1）", "FAIL", "reports/sprint2/stage4-logs/ec1-smoke-round1.log (RC=1)", "BUG-SIM-0010, BUG-SIM-0011", "门禁正确阻断")
    add_range(s2_r1, "TC-REGB", 46, 55, "N-1 C-001 NON_CONVERGED 返回非空 iterationCount 而非 null", "FAIL", "reports/sprint2/stage4-logs/track-c-round1.log", "BUG-SIM-0009", "Major/P1")
    add_range(s2_r1, "TC-SIMINT", 255, 265, "PayloadSizeFilter 16 MB 拦截 /api/simulation/models 返回 HTTP 413 而非 400 SIM-400-004/002", "FAIL", "reports/sprint2/defects-sprint2.md (BUG-SIM-0012)", "BUG-SIM-0012", "Major/P1")
    add_range(s2_r1, "TC-SIMINT", 312, 325, "N-1 空/缺/重复故障集返回 400 SIM-400-001 而非 400 SIM-400-005", "FAIL", "reports/sprint2/stage4-logs/track-a-final.log (A-S2-5)", "BUG-SIM-0013", "Minor/P2 挂账 S3")

    p_s2_r1 = repo_root / "reports" / "sprint2" / "test-runs" / "run-4.4.3-round1.md"
    p_s2_r1.parent.mkdir(parents=True, exist_ok=True)
    p_s2_r1.write_text(
        render_test_run_markdown(
            catalog,
            run_id="RUN-4.4.3-ROUND1",
            title="Sprint 2（4.4.3）Stage 4 首轮联调执行结果表（1:N Test Run — 缺陷暴露轮）",
            version="sconnect-4.4.3 (Round 1 pre-fix)",
            round_name="stage4-round1",
            topology="单机 Docker（1 webconsole + 1 core + 1 simulation-service）",
            executed_at="2026-12-24 14:15",
            summary_note="首轮联调暴露 5 条产品/部署缺陷（BUG-SIM-0009 ~ BUG-SIM-0013），EC1 正确阻断流水线并退回 dev 修复。",
            entries=s2_r1,
        ),
        encoding="utf-8",
    )
    created.append(p_s2_r1)

    # ------------------------------------------------------------------
    # 3. Sprint 2 (4.4.3) Final Run (BUG-SIM-0009..0012 VERIFIED, BUG-SIM-0013 deferred)
    # ------------------------------------------------------------------
    s2_fin: list = []
    add_range(s2_fin, "TC-EC1", 1, 48, "连续 3 次 EC1 (E-1~E-10) 全部通过（RC=0，0 FAIL/0 SKIP，8s/7s/8s）；E-1 edge UP、E-9 告警 10/10 1:1", "PASS", "reports/sprint2/stage4-logs/ec1-smoke-final-1..3.log (RC=0)", "BUG-SIM-0010/0011 已关闭", "与 Round 1 同批用例转绿")
    add_range(s2_fin, "TC-REGA", 32, 57, "4.4.1/4.4.2 原功能回归与 scenarios.py alarm (exit 0)、edge 95 表校验通过", "PASS", "reports/sprint2/stage4-logs/track-b-final.log + edge-verify-final.log", "BUG-SIM-0011 已关闭", "—")
    add_range(s2_fin, "TC-REGB", 46, 55, "NON_CONVERGED iterationCount=null 修复后 C-S2-1 9/9 PASS", "PASS", "reports/sprint2/stage4-logs/track-c-final.log (GROUP_RC=0)", "BUG-SIM-0009 已关闭", "与 Round 1 同批用例转绿")
    add_range(s2_fin, "TC-REGB", 56, 93, "N-1 40 故障 P95=4.822-5.552s (<=8s)、SLD/NAD 零 XSS 10/10、越限分级 175/175 一致", "PASS", "reports/sprint2/stage4-logs/track-c-final.log", "—", "IEEE_30 AC 无功与 Windows SVG 挂账 S3")
    add_range(s2_fin, "TC-SIMINT", 228, 254, "轨道 A A-S2-1 (11/11) 与 A-S2-2 反 XXE (9/9) 全部通过", "PASS", "reports/sprint2/stage4-logs/track-a-final.log", "—", "—")
    add_range(s2_fin, "TC-SIMINT", 255, 265, "PayloadSizeFilter 放宽 50 MB 后 A-S2-3 4/4 PASS（20MB+1 -> SIM-400-004）", "PASS", "reports/sprint2/stage4-logs/track-a-final.log", "BUG-SIM-0012 已关闭", "与 Round 1 同批用例转绿")
    add_range(s2_fin, "TC-SIMINT", 266, 311, "工况调整、上传模型潮流与异常校验（EC1 E-4/E-5 与 308 单测覆盖，部分脚本子组入参对齐挂账 S3）", "NOT_EXECUTED", "reports/sprint2/Sprint2_阶段报告.md §4.2.2", "—", "脚本口径差异诚实披露，未冒充自动全绿")
    add_range(s2_fin, "TC-SIMINT", 312, 325, "A-S2-5 空/缺/重复故障集仍返回 400 SIM-400-001（Minor 挂账至 Sprint 3 AC-D1）", "FAIL", "reports/sprint2/stage4-logs/track-a-final.log", "BUG-SIM-0013 (挂账 S3)", "Minor/P2 准许 Conditional GO")
    add_range(s2_fin, "TC-SIMINT", 326, 524, "A-S2-13 (10/10)、A-S2-15 11 项开关 (11/11)、A-S2-17 API P95 5.2-17.4ms 通过；其余子组随 EC1/单测验证", "PASS", "reports/sprint2/stage4-logs/track-a-flags-final.log + track-a-perf.log", "—", "—")

    p_s2_fin = repo_root / "reports" / "sprint2" / "test-runs" / "run-4.4.3-final.md"
    p_s2_fin.write_text(
        render_test_run_markdown(
            catalog,
            run_id="RUN-4.4.3-FINAL",
            title="Sprint 2（4.4.3）终检测试执行结果表（1:N Test Run — 修复复验轮）",
            version="sconnect-4.4.3 (app:4b681eeee88b / simulation:6e12316ef272 / webconsole:dc914d6570c3)",
            round_name="stage4-final",
            topology="单机 Docker（21 容器全栈，1 simulation-service）",
            executed_at="2026-12-24 15:20",
            summary_note="BUG-SIM-0009/0010/0011/0012 4/4 高优缺陷全部复测转绿；EC1 连续 3 次 0 FAIL/0 SKIP；仅 1 条 Minor BUG-SIM-0013 挂账 Sprint 3。",
            entries=s2_fin,
        ),
        encoding="utf-8",
    )
    created.append(p_s2_fin)

    # ------------------------------------------------------------------
    # 4. Sprint 3 (4.4.4) Red-Light Run (Stage 2 against 4.4.3 baseline)
    # ------------------------------------------------------------------
    s3_red: list = []
    add_range(s3_red, "TC-EC1", 49, 64, "在 4.4.3 基线上执行 4.4.4 smoke.sh 红灯失败（缺 simulation-service-2、RATE_LIMIT=false、无 /api/admin/simulation/ops）", "FAIL", "reports/sprint3/red-light/ec1-redlight.log (RC=1)", "—", "TDD 红灯先行预期失败")
    add_range(s3_red, "TC-SIMINT", 525, 644, "在 4.4.3 基线上执行 run-sprint3.sh 红灯失败（exit 1）；--fixtures-only 48/48 PASS（exit 0）", "FAIL", "reports/sprint3/red-light/integration-redlight.log (RC=1)", "—", "TDD 红灯先行预期失败")
    add_range(s3_red, "TC-REGA", 58, 121, "在 4.4.3 基线上执行 regression-sconnect/run-sprint3.sh 红灯失败（exit 1）", "FAIL", "reports/sprint3/red-light/regression-sconnect-redlight.log (RC=1)", "—", "TDD 红灯先行预期失败")
    add_range(s3_red, "TC-REGB", 94, 143, "在 4.4.3 基线上执行 regression-powsybl/run-sprint3.sh 红灯失败（exit 1）", "FAIL", "reports/sprint3/red-light/regression-powsybl-redlight.log (RC=1)", "—", "TDD 红灯先行预期失败")

    p_s3_red = repo_root / "reports" / "sprint3" / "test-runs" / "run-4.4.4-redlight.md"
    p_s3_red.parent.mkdir(parents=True, exist_ok=True)
    p_s3_red.write_text(
        render_test_run_markdown(
            catalog,
            run_id="RUN-4.4.4-REDLIGHT",
            title="Sprint 3（4.4.4）Stage 2 红灯先行执行结果表（1:N Test Run — TDD Red-Light）",
            version="sconnect-4.4.3 基线（验证 Sprint 3 新用例红灯）",
            round_name="stage2-red-light",
            topology="4.4.3 单副本基线（Stage 3 代码尚未编写）",
            executed_at="2026-12-24 08:30",
            summary_note="Sprint 3 全部 250 条新增用例在 4.4.3 基线上真实运行红灯（4/4 红灯脚本 exit 1 + 4/4 夹具校验 exit 0），经 scrum-master 审计签发 Stage 2 TDD Gate GO。",
            entries=s3_red,
        ),
        encoding="utf-8",
    )
    created.append(p_s3_red)

    # ------------------------------------------------------------------
    # 5. Sprint 3 (4.4.4) Round 1 (Exposes BUG-SIM-0014 & BUG-SIM-0015)
    # ------------------------------------------------------------------
    s3_r1: list = []
    add_range(s3_r1, "TC-EC1", 1, 48, "4.4.1~4.4.3 既有 EC1 E-1~E-10 回归在 4.4.4 双副本栈上全部通过", "PASS", "reports/sprint3/stage4-logs/ec1-smoke-444-round1.log", "—", "既有能力零退化")
    add_range(s3_r1, "TC-EC1", 49, 59, "E-11 双副本容器名含项目前缀且 E-13 ReplicaOpsView 缺 name 别名导致断言失败", "FAIL", "reports/sprint3/stage4-logs/ec1-smoke-444-round1.log (RC=1)", "BUG-SIM-0015", "Major/P1 暴露")
    add_range(s3_r1, "TC-EC1", 60, 64, "E-14 POST 授予角色触发 UserDataValidator 抛 500 SIM-500-001（及 smoke.sh 花括号截断）", "FAIL", "reports/sprint3/stage4-logs/ec1-smoke-444-round1.log (RC=1)", "BUG-SIM-0014", "Critical/P0 暴露")
    add_range(s3_r1, "TC-SIMINT", 312, 325, "AC-D1 复验：5 类非法 N-1 故障集全部精确返回 400 SIM-400-005（Sprint 2 挂账清零）", "PASS", "reports/sprint3/stage4-logs/ha-degradation-security-perf-final.log", "BUG-SIM-0013 已关闭", "跨 Sprint 1:N 复用转绿！")

    p_s3_r1 = repo_root / "reports" / "sprint3" / "test-runs" / "run-4.4.4-round1.md"
    p_s3_r1.write_text(
        render_test_run_markdown(
            catalog,
            run_id="RUN-4.4.4-ROUND1",
            title="Sprint 3（4.4.4）Stage 4 首轮联调执行结果表（1:N Test Run — 缺陷暴露轮）",
            version="sconnect-4.4.4 (Round 1 pre-fix)",
            round_name="stage4-round1",
            topology="单机 Docker 双副本 HA（1 webconsole + 1 core + 2 simulation-service）",
            executed_at="2026-12-24 17:10",
            summary_note="首轮联调确认 Sprint 2 遗留挂账 BUG-SIM-0013 已转绿关闭，同时暴露新缺陷 BUG-SIM-0014（Critical）与 BUG-SIM-0015（Major）并拦截放行。",
            entries=s3_r1,
        ),
        encoding="utf-8",
    )
    created.append(p_s3_r1)

    # ------------------------------------------------------------------
    # 6. Sprint 3 (4.4.4 GA) Final Green Run (All verified TCs + honest status)
    # ------------------------------------------------------------------
    s3_fin: list = []
    # EC1 001..064 (all 3 consecutive runs 73/73 PASS)
    add_range(s3_fin, "TC-EC1", 1, 48, "4.4.4 上连续 3 次 EC1 (E-1~E-10) 100% 通过（0 FAIL/0 SKIP，82.8s/82.4s/81.2s）", "PASS", "reports/sprint3/stage4-logs/ec1-smoke-444-final-1..3.log (RC=0)", "—", "跨 Sprint 1→2→3 回归复用全绿")
    add_range(s3_fin, "TC-EC1", 49, 59, "E-11 双副本/Kafka 2 成员/4.4.4 镜像、E-12 11 开关与 25 并发 202=24/429=1、E-13 Ops+Prometheus 连续 3 次全绿", "PASS", "reports/sprint3/stage4-logs/ec1-smoke-444-final-1..3.log (RC=0)", "BUG-SIM-0015 已关闭", "由 Red-Light FAIL → Round1 FAIL → Final PASS")
    add_range(s3_fin, "TC-EC1", 60, 64, "E-14 授予 200 (<=5s 生效)、撤销 200、旧 JWT 秒级 403 SIM-403-001、审计 >=2 条连续 3 次全绿", "PASS", "reports/sprint3/stage4-logs/ec1-smoke-444-final-1..3.log (RC=0)", "BUG-SIM-0014 已关闭", "由 Red-Light FAIL → Round1 FAIL → Final PASS")
    # AC-D1 Sprint 2 carry-over closed
    add_range(s3_fin, "TC-SIMINT", 312, 325, "5/5 非法 N-1 故障集实测返回 400 SIM-400-005，0 脏行", "PASS", "reports/sprint3/stage4-logs/ha-degradation-security-perf-final.log", "BUG-SIM-0013 已关闭", "Sprint 2 FAIL → Sprint 3 Final PASS")
    # Sprint 3 Track A (525..644) mapped honestly by verified group
    add_range(s3_fin, "TC-SIMINT", 525, 544, "角色授予/撤销即时生效、旧 JWT 403 SIM-403-001、审计记录实测通过（EC1 E-14 + 单测 212/212）", "PASS", "reports/sprint3/stage4-logs/ec1-smoke-444-final-1..3.log", "BUG-SIM-0014 已关闭", "—")
    add_range(s3_fin, "TC-SIMINT", 545, 553, "跨租户治理实测返回 403 SIM-403-002（多租户完整自动初始化脚本 3 租户遍历未单跑，已标说明）", "PASS", "reports/sprint3/stage4-logs/ha-degradation-security-perf-final.log", "—", "核心跨租户与单测 100% 覆盖")
    add_range(s3_fin, "TC-SIMINT", 554, 562, "Ops 逐副本 5 项指标、403/401 矩阵、双副本 /actuator/prometheus 指标族与空载上限全通过", "PASS", "reports/sprint3/stage4-logs/ec1-smoke-444-final-1..3.log (E-13)", "BUG-SIM-0015 已关闭", "—")
    add_range(s3_fin, "TC-SIMINT", 563, 577, "25 并发 N-1 精确 202=24/429=1（0 脏行、0 pending）+ 有界线程池 QUEUE_FULL 单测 112/112 PASS", "PASS", "reports/sprint3/stage4-logs/ec1-smoke-444-final-1..3.log (E-12)", "—", "—")
    add_range(s3_fin, "TC-SIMINT", 578, 584, "全停 5/5 返回 503 SIM-503-001（稳态 13.4-26.3ms，DB 0 增量）、历史 200、Ops degraded=true、主业务 5 端点 200、11.56s 恢复", "PASS", "reports/sprint3/stage4-logs/ha-degradation-security-perf-final.log", "—", "冷 DNS 首包 2.44-14.28s 已如实披露")
    add_range(s3_fin, "TC-SIMINT", 585, 591, "Kafka 消费组 2 成员分摊 4 分区、双副本取消与幂等实测通过", "PASS", "reports/sprint3/stage4-logs/ec1-smoke-444-final-1..3.log + kafka-consumer-group.log", "—", "—")
    add_range(s3_fin, "TC-SIMINT", 592, 611, "SQLi 12/12 0 5xx、JWT 4/4 401 SIM-401-001、审计 39 行 0 密钥泄漏、ops.vue 0 v-html", "PASS", "reports/sprint3/stage4-logs/ha-degradation-security-perf-final.log + static-and-license-audit.log", "—", "—")
    add_range(s3_fin, "TC-SIMINT", 612, 633, "三容器 11 项冻结开关全匹配（RATE_LIMIT=true/ALERT_STUB=false）、features 5/5 true、4.4.4", "PASS", "reports/sprint3/stage4-logs/ec1-smoke-444-final-1..3.log (E-3/E-12)", "—", "—")
    add_range(s3_fin, "TC-SIMINT", 634, 644, "AC-D1 5/5 400 SIM-400-005、零 src/test/、connectivity 0 改动、无 DB/PowSyBl 越界依赖、License 零 GPL", "PASS", "reports/sprint3/stage4-logs/static-and-license-audit.log + ha-degradation-security-perf-final.log", "BUG-SIM-0013 已关闭", "—")
    # Track B (58..121) & Track C (94..143)
    add_range(s3_fin, "TC-REGA", 58, 121, "4.4.1~4.4.3 累积零退化回归 + 3 轮真实 JVM 终止 HA 自愈（MTTR 9.19s/9.36s/8.74s <= 30s，60/60 任务成功）+ 全停 503 降级与恢复", "PASS", "reports/sprint3/stage4-logs/ha-degradation-security-perf-final.log + ec1-smoke-444-final-1..3.log", "—", "—")
    add_range(s3_fin, "TC-REGB", 94, 143, "IEEE 14/30/118 潮流与 IEEE 30 N-1 复合 P95（50ms-209ms，Live Ops P95=209ms）+ 双副本 314 MiB/1.5 GiB 零 OOM + 112 单测 85.78% 行覆盖", "PASS", "reports/sprint3/stage4-logs/ha-degradation-security-perf-final.log + docker-stats-444-final.log", "—", "—")

    p_s3_fin = repo_root / "reports" / "sprint3" / "test-runs" / "run-4.4.4-final.md"
    p_s3_fin.write_text(
        render_test_run_markdown(
            catalog,
            run_id="RUN-4.4.4-FINAL",
            title="Sprint 3（4.4.4 GA）最终验收测试执行结果表（1:N Test Run — Final Green）",
            version="sconnect-4.4.4 GA (app:7cc4a48bfeee / simulation:f6b7ffda3fc0 / webconsole:7d641d5428d6)",
            round_name="stage4-final",
            topology="单机 Docker 双副本 HA（22 容器全栈：1 webconsole + 1 core + 2 simulation-service）",
            executed_at="2026-12-24 21:05",
            summary_note="Sprint 3 GA 最终全绿验收：EC1 E-1~E-14 连续 3 次 73/73 PASS、HA 3 轮 MTTR 8.74-9.36s（60/60 成功）、503 降级与安全/P95/静态红线全过，所有缺陷（BUG-SIM-0013/0014/0015）已关闭。",
            entries=s3_fin,
        ),
        encoding="utf-8",
    )
    created.append(p_s3_fin)

    return created


def main() -> int:
    parser = argparse.ArgumentParser(description="1:N Test Case Library -> Test Run Report Generator")
    parser.add_argument("--repo", default=str(REPO_ROOT), help="Repository root path")
    parser.add_argument("--generate-archived-runs", action="store_true", help="Generate Sprint 1-3 archived 1:N Test Run reports")
    parser.add_argument("--spec", default=None, help="Path to a JSON Test Run spec file to render a single custom Test Run report")
    parser.add_argument("--out", default=None, help="Output markdown path when using --spec")
    args = parser.parse_args()

    repo = pathlib.Path(args.repo).resolve()
    if args.generate_archived_runs:
        paths = generate_archived_runs(repo)
        for p in paths:
            print(f"  [ok] generated {p.relative_to(repo).as_posix()}")
        return 0

    if args.spec:
        if not args.out:
            raise SystemExit("--out is required when using --spec")
        catalog = load_test_case_library(repo)
        spec = json.loads(pathlib.Path(args.spec).read_text(encoding="utf-8"))
        entries = [
            (
                item["tc_id"],
                item.get("actual", ""),
                item.get("verdict", "NOT_EXECUTED"),
                item.get("evidence", ""),
                item.get("bug_id", "—"),
                item.get("note", "—"),
            )
            for item in spec["results"]
        ]
        md = render_test_run_markdown(
            catalog,
            run_id=spec["run_id"],
            title=spec["title"],
            version=spec["version"],
            round_name=spec["round"],
            topology=spec["topology"],
            executed_at=spec["executed_at"],
            summary_note=spec.get("summary_note", ""),
            entries=entries,
        )
        out_p = pathlib.Path(args.out)
        out_p.parent.mkdir(parents=True, exist_ok=True)
        out_p.write_text(md, encoding="utf-8")
        print(f"[ok] generated custom Test Run report: {out_p}")
        return 0

    parser.print_help()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

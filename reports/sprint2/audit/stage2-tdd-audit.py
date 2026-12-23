#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
SConnect 4.4.3 (Sprint 2) Stage 2 TDD 测试先行门禁 — 独立审计脚本 (scrum-master)
只读：tests/qa-suite/**, docs/02-requirements/sprint2-backlog.md, reports/sprint2/red-light/*.log
输出：stdout 关键统计 + JSON 汇总（--json <path>）
"""
import json
import os
import re
import subprocess
import sys
from collections import Counter, OrderedDict

WS = "/workspace"
QA = os.path.join(WS, "tests/qa-suite")
FILES = OrderedDict([
    ("integration-s1", os.path.join(QA, "integration/test-cases-sprint1.md")),
    ("integration-s2", os.path.join(QA, "integration/test-cases-sprint2.md")),
    ("rega-s1", os.path.join(QA, "regression-sconnect/test-cases-sprint1.md")),
    ("rega-s2", os.path.join(QA, "regression-sconnect/test-cases-sprint2.md")),
    ("regb-s1", os.path.join(QA, "regression-powsybl/test-cases-sprint1.md")),
    ("regb-s2", os.path.join(QA, "regression-powsybl/test-cases-sprint2.md")),
])
SCRIPTS = OrderedDict([
    ("integration", os.path.join(QA, "integration/run-sprint2.sh")),
    ("regression-sconnect", os.path.join(QA, "regression-sconnect/run-sprint2.sh")),
    ("regression-powsybl", os.path.join(QA, "regression-powsybl/run-sprint2.sh")),
    ("ec1-smoke", os.path.join(QA, "ec1/smoke.sh")),
])
REDLIGHT = os.path.join(WS, "reports/sprint2/red-light")
BACKLOG = os.path.join(WS, "docs/02-requirements/sprint2-backlog.md")

TC_ID_RE = re.compile(r"^(TC-[A-Z0-9]+-\d+)$")
TC_PREFIX_RE = re.compile(r"^(TC-[A-Z0-9]+)-(\d+)$")

report = {}
findings = []   # (severity, code, detail)


def add_finding(sev, code, detail):
    findings.append({"severity": sev, "code": code, "detail": detail})


def read(path):
    with open(path, "rb") as f:
        raw = f.read()
    return raw


# ---------------------------------------------------------------- 1. 列结构 / 编号
def split_cells(line):
    """按 | 切分 markdown 表格行，保留原始竖线计数信息"""
    s = line.strip()
    return s


def audit_files():
    out = {}
    global_seen = {}   # tc_id -> [files]
    for tag, path in FILES.items():
        raw = read(path)
        text = raw.decode("utf-8", errors="replace")
        lines = text.split("\n")
        cr = raw.count(b"\r")
        pipe_rows = [ln for ln in lines if ln.lstrip().startswith("|")]
        tc_rows = []
        bad_wide = []
        escaped_pipe = 0
        sep_rows = 0
        for i, ln in enumerate(lines, 1):
            if not ln.lstrip().startswith("|"):
                continue
            cells = ln.strip().strip("|").split("|")
            first = cells[0].strip() if cells else ""
            raw_pipes = ln.count("|")
            if re.match(r"^[-\s|]+$", ln.strip()):
                sep_rows += 1
                continue
            if TC_ID_RE.match(first):
                m = TC_PREFIX_RE.match(first)
                prio = cells[-1].strip() if len(cells) >= 7 else "?<COLS:%d>" % len(cells)
                tc = {
                    "id": first,
                    "prefix": m.group(1),
                    "num": int(m.group(2)),
                    "pipes": raw_pipes,
                    "cols": len(cells),
                    "prio": prio,
                    "uc": cells[1].strip() if len(cells) > 1 else "",
                    "line": i,
                    "esc_pipe": ln.count("\\|"),
                    "text": ln,
                }
                tc_rows.append(tc)
                if raw_pipes != 8 or len(cells) != 7:
                    bad_wide.append({"line": i, "id": first, "pipes": raw_pipes, "cols": len(cells)})
                escaped_pipe += ln.count("\\|")
                global_seen.setdefault(first, []).append((tag, i))
        # 未转义竖线：TC 行之外也要检查是否出现 7 列错位
        out[tag] = {
            "path": path,
            "bytes": len(raw),
            "cr_bytes": cr,
            "total_lines": len(lines),
            "table_rows": len(pipe_rows),
            "sep_rows": sep_rows,
            "tc_rows": len(tc_rows),
            "bad_width": bad_wide,
            "escaped_pipe_in_tc_rows": escaped_pipe,
            "first_id": tc_rows[0]["id"] if tc_rows else None,
            "last_id": tc_rows[-1]["id"] if tc_rows else None,
            "prio": Counter([t["prio"] for t in tc_rows]),
            "prefixes": Counter([t["prefix"] for t in tc_rows]),
            "_tc": tc_rows,
        }
    # 全局唯一 / 连续
    dup = {k: v for k, v in global_seen.items() if len(v) > 1}
    cont = {}
    for tag in FILES:
        rows = out[tag]["_tc"]
        if not rows:
            continue
        nums = [r["num"] for r in rows if r["prefix"] == rows[0]["prefix"]]
        seq = nums == list(range(nums[0], nums[0] + len(nums)))
        cont[tag] = {
            "prefix": rows[0]["prefix"],
            "range": "%d..%d" % (nums[0], nums[-1]),
            "count": len(nums),
            "continuous": seq,
        }
    out["_global"] = {
        "duplicates": {k: v for k, v in dup.items()},
        "dup_count": len(dup),
        "continuity": cont,
        "unique_ids_total": len(global_seen),
    }
    return out, global_seen


# ---------------------------------------------------------------- 2. 分组统计（Sprint 2 集成轨）
def section_stats(path, sections):
    """按 ### 标题切段，统计段内 TC 行数与优先级分布"""
    text = read(path).decode("utf-8", errors="replace")
    lines = text.split("\n")
    idx = []
    for i, ln in enumerate(lines):
        m = re.match(r"^#{3}\s+(.*)$", ln.strip())
        if m:
            idx.append((i, m.group(1).strip()))
    res = OrderedDict()
    for name in sections:
        hit = [i for i, t in idx if t.startswith(name)]
        if not hit:
            res[name] = None
            continue
        start = hit[0]
        nxt = [i for i, t in idx if i > start]
        end = nxt[0] if nxt else len(lines)
        ids = []
        prios = []
        for ln in lines[start:end]:
            cells = ln.strip().strip("|").split("|")
            if cells and TC_ID_RE.match(cells[0].strip()):
                ids.append(cells[0].strip())
                prios.append(cells[-1].strip())
        res[name] = {"count": len(ids), "first": ids[0] if ids else None,
                     "last": ids[-1] if ids else None, "prio": Counter(prios)}
    return res


# ---------------------------------------------------------------- 3. 追溯矩阵 vs backlog §2.3
def parse_matrix(path):
    text = read(path).decode("utf-8", errors="replace")
    lines = text.split("\n")
    rows = []
    in_matrix = False
    for ln in lines:
        s = ln.strip()
        if s.startswith("## 2.") or s.startswith("## 第 2 节"):
            in_matrix = True
            continue
        if in_matrix and s.startswith("## ") and "追溯" not in s:
            in_matrix = False
        if in_matrix and s.startswith("|"):
            cells = [c.strip() for c in s.strip("|").split("|")]
            if len(cells) == 6 and re.match(r"^(UC-\d{2}|PBI-\d{2})$", cells[0]):
                tcs = re.findall(r"TC-[A-Z0-9]+-\d+", cells[3].replace("`", ""))
                rows.append({"uc": cells[0], "path": cells[1].replace("`", "").strip(),
                             "tcs": tcs, "status": cells[4], "note": cells[5]})
    return rows


def parse_backlog_23(path):
    lines = read(path).decode("utf-8", errors="replace").split("\n")
    rows = []
    take = False
    for ln in lines:
        s = ln.strip()
        if s.startswith("### 2.3"):
            take = True
            continue
        if take and s.startswith("### "):
            break
        if take and s.startswith("|"):
            cells = [c.strip() for c in s.strip("|").split("|")]
            if len(cells) == 4 and re.match(r"^UC-\d{2}$", cells[0]):
                rows.append({"uc": cells[0], "paths": cells[1], "accept": cells[2], "note": cells[3]})
    return rows


def expand_pairs(rows):
    """把 backlog §2.3 的 (UC, 路径) 行展开为 (UC, 路径) 对，并标注 in/out"""
    pairs = []
    for r in rows:
        ps = [p.strip().strip("*").strip("（）()") for p in r["paths"].split("/")]
        ps = [p.split("（")[0].strip() for p in ps if p.strip()]
        excl = "否" in r["accept"]
        for p in ps:
            pairs.append({"uc": r["uc"], "path": p, "excluded": excl,
                          "accept": r["accept"], "note": r["note"]})
    return pairs


# ---------------------------------------------------------------- 4. 红线 / 签字
def audit_text_hygiene():
    pats = {
        "TBD_TODO": re.compile(r"\b(TBD|TODO|FIXME|XXX)\b|待补充|待定待补"),
        "signoff": re.compile(r"签字|签表|审批表|签署栏|审核人|批准人|会签|验收人签"),
    }
    res = {}
    for tag, path in FILES.items():
        if not tag.endswith("-s2"):
            continue
        text = read(path).decode("utf-8", errors="replace")
        hits = {}
        for k, rx in pats.items():
            hs = [(i, ln.strip()) for i, ln in enumerate(text.split("\n"), 1) if rx.search(ln)]
            hits[k] = hs
        status_bad = []
        pending_declaration = ("待红灯" in text and "待执行" in text)
        # 任何用例行若出现“通过/ PASS”作为状态则记为疑似预填
        for i, ln in enumerate(text.split("\n"), 1):
            s = ln.strip()
            if s.startswith("|"):
                cells = [c.strip() for c in s.strip("|").split("|")]
                if cells and TC_ID_RE.match(cells[0]):
                    last2 = " ".join(cells[-2:])
                    if re.search(r"状态\s*[:：]\s*(通过|PASS|Passed)|结果\s*[:：]\s*(通过|PASS)", last2):
                        status_bad.append((i, cells[0]))
        res[tag] = {"tbd_todo": hits["TBD_TODO"], "signoff": hits["signoff"],
                    "declares_pending": pending_declaration, "prefilled_pass_rows": status_bad}
    return res


# ---------------------------------------------------------------- 5. 红灯日志
def audit_redlight():
    exp_fixtures = {"integration-fixtures.log", "regression-sconnect-fixtures.log",
                    "regression-powsybl-fixtures.log", "ec1-fixtures.log"}
    exp_red = {"integration-redlight.log", "regression-sconnect-redlight.log",
               "regression-powsybl-redlight.log", "ec1-redlight.log"}
    res = {"files": {}, "missing": [], "unexpected": []}
    present = set(os.listdir(REDLIGHT))
    res["missing"] = sorted((exp_fixtures | exp_red) - present)
    res["unexpected"] = sorted(present - (exp_fixtures | exp_red))
    for fn in sorted(present & (exp_fixtures | exp_red)):
        p = os.path.join(REDLIGHT, fn)
        txt = read(p).decode("utf-8", errors="replace")
        m = re.search(r"^EXIT_CODE=(\d+)$", txt, re.M)
        code = int(m.group(1)) if m else None
        cmd = ""
        cm = re.search(r"^\$ (.+)$", txt, re.M)
        if cm:
            cmd = cm.group(1)
        res["files"][fn] = {
            "exit_code": code,
            "kind": "fixtures-only" if fn.endswith("-fixtures.log") else "red-light",
            "expected": 0 if fn.endswith("-fixtures.log") else 1,
            "ok": (code == (0 if fn.endswith("-fixtures.log") else 1)),
            "bytes": os.path.getsize(p),
            "command": cmd,
            "fail_count": len(re.findall(r"^\s*\[FAIL\]", txt, re.M)),
            "pass_count": len(re.findall(r"^\s*\[(ok|PASS)\]", txt, re.M)),
            "has_RESULT": bool(re.search(r"RESULT: (PASS|FAIL)", txt)),
        }
    return res


# ---------------------------------------------------------------- 6. 脚本规范
def audit_scripts():
    res = {}
    for name, path in SCRIPTS.items():
        raw = read(path)
        txt = raw.decode("utf-8", errors="replace")
        lines = txt.split("\n")
        cr = raw.count(b"\r")
        # bash -n
        p = subprocess.run(["bash", "-n", path], capture_output=True, text=True)
        groups_hits = [(i, ln.strip()[:120]) for i, ln in enumerate(lines, 1)
                       if re.search(r"^\s*(export\s+|declare\s+(-\w+\s+)?|readonly\s+)?GROUPS\s*=", ln)]
        groups_any = [(i, ln.strip()[:120]) for i, ln in enumerate(lines, 1)
                      if re.search(r"\$\{?GROUPS\b", ln)]
        grepR = []
        for i, ln in enumerate(lines, 1):
            for m in re.finditer(r"\bgrep\b[^\n]*", ln):
                seg = m.group(0)
                if re.search(r"(^|\s)-[A-Za-z]*R[A-Za-z]*\b", seg) or re.search(r"(^|\s)--recursive\b", seg) or re.search(r"\s-[A-Za-z]*r[A-Za-z]*R", seg):
                    grepR.append((i, seg.strip()[:160]))
        res[name] = {
            "path": path,
            "bytes": len(raw),
            "cr_bytes": cr,
            "pure_lf": cr == 0,
            "bash_n": p.returncode,
            "bash_n_stderr": p.stderr.strip()[:300],
            "groups_assign": groups_hits,
            "groups_deref": groups_any,
            "grep_capital_R": grepR,
        }
    return res


def main():
    global report
    files, seen = audit_files()
    for tag in list(FILES.keys()):
        if files[tag]["bad_width"]:
            add_finding("CRITICAL", "COL_WIDTH",
                        "%s: %d 行不是 7 列 / 8 竖线: %s" % (tag, len(files[tag]["bad_width"]), files[tag]["bad_width"][:5]))
    g = files["_global"]
    if g["dup_count"]:
        add_finding("CRITICAL", "DUP_ID", "重号: %s" % json.dumps(g["duplicates"], ensure_ascii=False)[:500])
    for tag, c in g["continuity"].items():
        if not c["continuous"]:
            add_finding("CRITICAL", "NON_CONTIG", "%s 编号不连续: %s" % (tag, c))

    s2_total = {t: files[t]["tc_rows"] for t in files if t.endswith("-s2") and t != "_global"}
    fixtures_by_id = {}   # 兼容
    # 集成轨分组统计
    secs = ["A-S2-%d" % i for i in range(1, 19)] + [
        "BVA S2-A", "BVA S2-B", "耦合隐藏边界",
        "Pairwise 1", "Pairwise 2", "Pairwise 3", "Pairwise 4"]
    sec = section_stats(FILES["integration-s2"], secs)

    # 追溯矩阵
    mx_int = parse_matrix(FILES["integration-s2"])
    mx_rega = parse_matrix(FILES["rega-s2"])
    mx_regb = parse_matrix(FILES["regb-s2"])
    bl = parse_backlog_23(BACKLOG)
    pairs = expand_pairs(bl)
    bl_in = {(p["uc"], p["path"]) for p in pairs if not p["excluded"]}
    bl_out = {(p["uc"], p["path"]) for p in pairs if p["excluded"]}

    int_in = {(r["uc"], r["path"]) for r in mx_int if not r["status"].startswith("排除")}
    int_out = {(r["uc"], r["path"]) for r in mx_int if r["status"].startswith("排除")}
    gap_in = sorted(bl_in - int_in)
    extra_in = sorted(int_in - bl_in)
    out_mismatch = sorted((int_out ^ bl_out))
    if gap_in:
        add_finding("CRITICAL", "TRACE_GAP", "集成轨缺失 Sprint2 范围 UC 路径: %s" % gap_in)
    if extra_in:
        add_finding("MAJOR", "TRACE_EXTRA", "集成轨多出 backlog §2.3 未列路径: %s" % extra_in)
    if out_mismatch:
        add_finding("MAJOR", "TRACE_OUT_MISMATCH", "Sprint3 排除路径与 backlog 不一致: %s" % out_mismatch)

    # 矩阵引用的 TC 是否真实存在；用例是否全部回链
    int_ids = {t["id"] for t in files["integration-s2"]["_tc"]}
    rega_ids = {t["id"] for t in files["rega-s2"]["_tc"]}
    regb_ids = {t["id"] for t in files["regb-s2"]["_tc"]}
    alls2 = int_ids | rega_ids | regb_ids
    mx_refs = set()
    dangling = []
    for r in mx_int + mx_rega + mx_regb:
        for t in r["tcs"]:
            mx_refs.add(t)
            if t not in alls2 and t not in seen:
                dangling.append(t)
    if dangling:
        add_finding("CRITICAL", "TRACE_DANGLING", "矩阵引用不存在的 TC: %s" % sorted(set(dangling))[:20])
    unlinked = sorted(alls2 - mx_refs)
    if unlinked:
        add_finding("MAJOR", "TRACE_UNLINKED", "用例未被任何矩阵行回链: %s (n=%d)" % (unlinked[:20], len(unlinked)))

    # Sprint 3 排除路径是否被 Sprint 2 用例当验收目标引用
    s3_hits = []
    for nm, ids in (("integration-s2", int_ids), ("rega-s2", rega_ids), ("regb-s2", regb_ids)):
        for t in files[nm]["_tc"]:
            uc_cell = t["uc"]
            for uc, p in bl_out:
                if re.search(r"%s\s*%s" % (re.escape(uc), re.escape(p)), uc_cell):
                    s3_hits.append((nm, t["id"], uc, p))
    if s3_hits:
        add_finding("CRITICAL", "S3_LEAK", "Sprint 2 用例把 Sprint 3 排除路径当验收目标: %s" % s3_hits[:10])

    hygiene = audit_text_hygiene()
    for tag, h in hygiene.items():
        if h["tbd_todo"]:
            add_finding("CRITICAL", "TBD_TODO", "%s 含 TBD/TODO: %s" % (tag, h["tbd_todo"][:3]))
        if h["signoff"]:
            add_finding("CRITICAL", "SIGNON", "%s 含签字/审批字样: %s" % (tag, h["signoff"][:3]))
        if not h["declares_pending"]:
            add_finding("MAJOR", "NO_PENDING_DECL", "%s 未声明 待红灯/待执行" % tag)
        if h["prefilled_pass_rows"]:
            add_finding("CRITICAL", "PREFILLED_PASS", "%s 预填通过: %s" % (tag, h["prefilled_pass_rows"][:5]))

    red = audit_redlight()
    for fn, r in red["files"].items():
        if not r["ok"]:
            add_finding("CRITICAL", "REDLIGHT_EXIT", "%s EXIT_CODE=%s 期望 %s" % (fn, r["exit_code"], r["expected"]))
    if red["missing"]:
        add_finding("CRITICAL", "REDLIGHT_MISSING", "缺日志: %s" % red["missing"])

    scr = audit_scripts()
    for name, s in scr.items():
        if s["cr_bytes"]:
            add_finding("CRITICAL", "CR_LF", "%s 含 %d 个 CR 字节" % (name, s["cr_bytes"]))
        if s["bash_n"] != 0:
            add_finding("CRITICAL", "BASH_N", "%s bash -n 失败: %s" % (name, s["bash_n_stderr"]))
        if s["groups_assign"]:
            add_finding("CRITICAL", "GROUPS_RO", "%s 误用只读变量 GROUPS 赋值: %s" % (name, s["groups_assign"][:3]))
        if s["grep_capital_R"]:
            add_finding("MAJOR", "GREP_R", "%s 使用大写 grep -R: %s" % (name, s["grep_capital_R"][:3]))

    # 与红灯日志断言的一致性交叉核对
    fx_log = read(os.path.join(REDLIGHT, "integration-fixtures.log")).decode("utf-8", errors="replace")
    m = re.search(r"用例行数 = (\d+)", fx_log)
    log_claim = int(m.group(1)) if m else None
    cross = {"log_claims_int_tc": log_claim, "script_count_int_tc": files["integration-s2"]["tc_rows"],
             "match": log_claim == files["integration-s2"]["tc_rows"]}

    report = {
        "files": {k: {kk: (dict(vv) if isinstance(vv, Counter) else vv)
                      for kk, vv in v.items() if kk != "_tc"} for k, v in files.items() if k != "_global"},
        "global": g,
        "sprint2_counts": s2_total,
        "sprint2_total": sum(s2_total.values()),
        "integration_sections": {k: (None if v is None else
                                     {"count": v["count"], "first": v["first"], "last": v["last"],
                                      "prio": dict(v["prio"])}) for k, v in sec.items()},
        "trace": {
            "backlog_in_scope_pairs": len(bl_in),
            "backlog_excluded_pairs": len(bl_out),
            "int_matrix_rows": len(mx_int),
            "int_covered_pairs": len(int_in),
            "int_excluded_pairs": len(int_out),
            "rega_matrix_rows": len(mx_rega),
            "regb_matrix_rows": len(mx_regb),
            "gap_in": gap_in, "extra_in": extra_in, "out_mismatch": out_mismatch,
            "dangling": sorted(set(dangling)), "unlinked": unlinked,
            "s3_leak": s3_hits,
            "all_s2_tc_linked": len(alls2 - mx_refs) == 0,
        },
        "hygiene": hygiene,
        "redlight": red,
        "scripts": scr,
        "cross_check": cross,
        "findings": findings,
        "gate": "GO" if not [f for f in findings if f["severity"] in ("CRITICAL", "MAJOR")] else "NO-GO",
    }
    out = report
    print(json.dumps(out, ensure_ascii=False, indent=2))
    if "--json" in sys.argv:
        p = sys.argv[sys.argv.index("--json") + 1]
        with open(p, "w", encoding="utf-8") as f:
            json.dump(out, f, ensure_ascii=False, indent=2)


if __name__ == "__main__":
    main()

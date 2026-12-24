#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
SConnect 4.4.4 (Sprint 3) Stage 2 TDD 测试先行门禁 — 独立审计脚本 (scrum-master)
只读：tests/qa-suite/**/test-cases-sprint{1,2,3}.md、docs/02-requirements/sprint3-backlog.md、
      reports/sprint3/red-light/*.log
输出：stdout JSON 汇总；--json <path> 同时落盘
"""
import json
import os
import re
import sys
from collections import Counter, OrderedDict

WS = "/workspace"
QA = os.path.join(WS, "tests/qa-suite")
TRACK_FILES = OrderedDict([
    ("integration", ["test-cases-sprint1.md", "test-cases-sprint2.md", "test-cases-sprint3.md"]),
    ("regression-sconnect", ["test-cases-sprint1.md", "test-cases-sprint2.md", "test-cases-sprint3.md"]),
    ("regression-powsybl", ["test-cases-sprint1.md", "test-cases-sprint2.md", "test-cases-sprint3.md"]),
])
TRACK_DIRS = OrderedDict([
    ("integration", "integration"),
    ("regression-sconnect", "regression-sconnect"),
    ("regression-powsybl", "regression-powsybl"),
])
BACKLOG = os.path.join(WS, "docs/02-requirements/sprint3-backlog.md")
REDLIGHT = os.path.join(WS, "reports/sprint3/red-light")

TC_ID_RE = re.compile(r"^(TC-[A-Z0-9]+-\d+)$")
TC_PREFIX_RE = re.compile(r"^(TC-[A-Z0-9]+)-(\d+)$")
UC_ROW_RE = re.compile(r"^UC-\d{2}$")
PBI_ROW_RE = re.compile(r"^PBI-\d{2}$")

findings = []


def add_finding(sev, code, detail):
    findings.append({"severity": sev, "code": code, "detail": detail})


def read_text(path):
    with open(path, "rb") as f:
        raw = f.read()
    return raw, raw.decode("utf-8", errors="replace")


def is_sep(line):
    return bool(re.match(r"^[-\s|:]+$", line.strip()))


# ---------------------------------------------------------------- 1. 文件 / 列结构 / 编号
def audit_files():
    out = OrderedDict()
    global_seen = {}          # tc_id -> [(file_tag, line)]
    for track, names in TRACK_FILES.items():
        for sprint_idx, name in enumerate(names, 1):
            tag = "%s-s%d" % (track, sprint_idx)
            path = os.path.join(QA, TRACK_DIRS[track], name)
            raw, text = read_text(path)
            lines = text.split("\n")
            tc_rows = []
            bad_width = []
            table_rows = 0
            header_seen = 0
            for i, ln in enumerate(lines, 1):
                if not ln.lstrip().startswith("|"):
                    continue
                table_rows += 1
                if is_sep(ln):
                    continue
                stripped = ln.strip()
                cells = stripped.strip("|").split("|")
                first = cells[0].strip()
                if first == "TC ID":
                    header_seen += 1
                    if len(cells) != 7:
                        add_finding("CRITICAL", "HEADER_WIDTH",
                                    "%s:%d 表头不是 7 列 (cols=%d): %s" % (tag, i, len(cells), stripped[:120]))
                if not TC_ID_RE.match(first):
                    continue
                m = TC_PREFIX_RE.match(first)
                raw_pipes = stripped.count("|")
                # 未转义裸竖线检测：去掉转义 \| 后统计
                esc = stripped.count("\\|")
                eff = stripped.replace("\\|", "")
                eff_pipes = eff.count("|")
                tc = {
                    "id": first,
                    "prefix": m.group(1),
                    "num": int(m.group(2)),
                    "line": i,
                    "cols": len(cells),
                    "raw_pipes": raw_pipes,
                    "esc_pipes": esc,
                    "eff_pipes": eff_pipes,
                    "uc": cells[1].strip() if len(cells) > 1 else "",
                    "type": cells[2].strip() if len(cells) > 2 else "",
                    "prio": cells[6].strip() if len(cells) >= 7 else "?<COLS:%d>" % len(cells),
                }
                tc_rows.append(tc)
                if len(cells) != 7 or eff_pipes != 8:
                    bad_width.append({"line": i, "id": first, "cols": len(cells),
                                      "raw_pipes": raw_pipes, "eff_pipes": eff_pipes})
                global_seen.setdefault(first, []).append((tag, i))
            out[tag] = {
                "path": path,
                "bytes": len(raw),
                "cr_bytes": raw.count(b"\r"),
                "total_lines": len(lines),
                "table_rows": table_rows,
                "header_7col_count": header_seen,
                "tc_rows": len(tc_rows),
                "bad_width": bad_width,
                "first_id": tc_rows[0]["id"] if tc_rows else None,
                "last_id": tc_rows[-1]["id"] if tc_rows else None,
                "prio": dict(Counter(t["prio"] for t in tc_rows)),
                "prefixes": dict(Counter(t["prefix"] for t in tc_rows)),
                "_tc": tc_rows,
            }
    # 全局唯一 / 连续性（按文件）
    dup = {k: v for k, v in global_seen.items() if len(v) > 1}
    cont = OrderedDict()
    for tag, d in out.items():
        rows = d["_tc"]
        if not rows:
            cont[tag] = {"count": 0, "continuous": None}
            continue
        by_prefix = OrderedDict()
        for r in rows:
            by_prefix.setdefault(r["prefix"], []).append(r["num"])
        parts = []
        ok = True
        for p, nums in by_prefix.items():
            seq = nums == list(range(nums[0], nums[0] + len(nums)))
            ok = ok and seq
            parts.append({"prefix": p, "first": nums[0], "last": nums[-1],
                          "count": len(nums), "continuous": seq})
        cont[tag] = parts
        if not ok:
            add_finding("CRITICAL", "NON_CONTIG", "%s 编号不连续: %s" % (tag, parts))
    out["_global"] = {
        "duplicates": dup,
        "dup_count": len(dup),
        "unique_ids_total": len(global_seen),
        "continuity": cont,
        "all_ids": sorted(global_seen.keys()),
    }
    return out, global_seen


# ---------------------------------------------------------------- 2. 矩阵解析
def parse_matrix(path):
    """解析第 2 节 UC (MF/AF) × TC 矩阵，返回行列表。"""
    _, text = read_text(path)
    lines = text.split("\n")
    rows = []
    in_matrix = False
    for i, ln in enumerate(lines, 1):
        s = ln.strip()
        if re.match(r"^##\s*(第\s*2\s*节|2\.)", s):
            in_matrix = True
            continue
        if in_matrix and re.match(r"^##\s+", s):
            in_matrix = False
        if not in_matrix or not s.startswith("|"):
            continue
        if is_sep(s):
            continue
        cells = [c.strip() for c in s.strip("|").split("|")]
        if len(cells) != 6:
            continue
        key = cells[0].strip()
        if not (UC_ROW_RE.match(key) or PBI_ROW_RE.match(key)):
            continue
        tcs = re.findall(r"TC-[A-Z0-9]+-\d+", cells[3].replace("`", ""))
        rows.append({
            "line": i, "key": key,
            "kind": "UC" if UC_ROW_RE.match(key) else "PBI",
            "path": cells[1].replace("`", "").strip(),
            "summary": cells[2].strip(),
            "tcs": tcs,
            "status": cells[4].strip(),
            "note": cells[5].strip(),
        })
    return rows


def expand_path_spec(spec):
    """展开 'UC-08 MF/AF1/AF2；UC-09 ...' 形式的路径声明"""
    pairs = []
    for raw_seg in re.split(r"[；;]", spec):
        seg = raw_seg.strip()
        if not seg:
            continue
        # 去掉括号说明
        seg = re.sub(r"（[^）]*）", "", seg)
        seg = re.sub(r"\([^)]*\)", "", seg)
        # 可能是 'UC-09 AF2、UC-10 MF/AF1/AF2' 形式
        for sub in re.split(r"[、]", seg):
            sub = sub.strip().rstrip("。.")
            m = re.search(r"(UC-\d{2})\s+(.+)$", sub)
            if not m:
                continue
            uc = m.group(1)
            tail = m.group(2).strip()
            tail = re.split(r"[\s，,]+", tail)[0]
            for tok in tail.split("/"):
                tok = tok.strip()
                if re.match(r"^(MF|AF\d+)$", tok):
                    pairs.append((uc, tok))
    return pairs


def parse_backlog_42_paths():
    """从 sprint3-backlog.md §4.1 解析 37 条 MF/AF 路径"""
    _, text = read_text(BACKLOG)
    lines = text.split("\n")
    pairs = []
    take = False
    for ln in lines:
        s = ln.strip()
        if s.startswith("### 4.1"):
            take = True
            continue
        if take and s.startswith("### "):
            break
        if take and s.startswith("|") and not is_sep(s):
            cells = [c.strip() for c in s.strip("|").split("|")]
            if len(cells) >= 5 and UC_ROW_RE.match(cells[0]):
                pairs.append((cells[0], cells[1].strip()))
    return pairs


def parse_backlog_track_scope():
    """从 sprint3-backlog.md §5.2/5.3/5.4 解析各轨声明的覆盖 UC 路径"""
    _, text = read_text(BACKLOG)
    lines = text.split("\n")
    scope = {}
    cur = None
    for ln in lines:
        s = ln.strip()
        m = re.match(r"^### 5\.([234])\s", s)
        if m:
            cur = {"2": "integration", "3": "regression-sconnect", "4": "regression-powsybl"}[m.group(1)]
            continue
        if s.startswith("### 5."):
            cur = None
            continue
        if cur and "覆盖的 UC 路径" in s:
            spec = s.split("：", 1)[1] if "：" in s else s.split(":", 1)[1]
            scope[cur] = sorted(set(expand_path_spec(spec)))
    return scope


# ---------------------------------------------------------------- 3. 红灯日志
def audit_redlight():
    exp = OrderedDict([
        ("integration-fixtures.log", 0),
        ("integration-redlight.log", 1),
        ("regression-sconnect-fixtures.log", 0),
        ("regression-sconnect-redlight.log", 1),
        ("regression-powsybl-fixtures.log", 0),
        ("regression-powsybl-redlight.log", 1),
        ("ec1-fixtures.log", 0),
        ("ec1-redlight.log", 1),
    ])
    res = {"files": OrderedDict(), "missing": [], "unexpected": [], "expected_count": len(exp)}
    present = sorted(os.listdir(REDLIGHT)) if os.path.isdir(REDLIGHT) else []
    res["missing"] = sorted(set(exp) - set(present))
    res["unexpected"] = sorted(set(present) - set(exp))
    for fn, want in exp.items():
        if fn not in present:
            continue
        p = os.path.join(REDLIGHT, fn)
        raw, txt = read_text(p)
        m = re.search(r"^#?\s*EXIT_CODE\s*[:=]\s*(\d+)\s*$", txt, re.M)
        code = int(m.group(1)) if m else None
        cm = re.search(r"^#\s*CMD:\s*(.+)$", txt, re.M) or re.search(r"^\$ (.+)$", txt, re.M)
        res["files"][fn] = {
            "exit_code": code,
            "expected_exit": want,
            "ok": code == want,
            "kind": "fixtures-only" if fn.endswith("-fixtures.log") else "red-light",
            "bytes": len(raw),
            "cr_bytes": raw.count(b"\r"),
            "command": cm.group(1).strip() if cm else "",
            "pass_markers": len(re.findall(r"^\s*(?:\[ok\]|\[PASS\])", txt, re.M)),
            "fail_markers": len(re.findall(r"^\s*\[FAIL\]", txt, re.M)),
            "has_result_line": bool(re.search(r"RESULT:\s*(PASS|FAIL)|result=(PASS|FAIL)", txt)),
        }
        if not res["files"][fn]["ok"]:
            add_finding("CRITICAL", "REDLIGHT_EXIT",
                        "%s EXIT_CODE=%s 期望 %s" % (fn, code, want))
    if res["missing"]:
        add_finding("CRITICAL", "REDLIGHT_MISSING", "缺日志: %s" % res["missing"])
    if res["unexpected"]:
        add_finding("MAJOR", "REDLIGHT_UNEXPECTED", "多余文件: %s" % res["unexpected"])
    return res


# ---------------------------------------------------------------- 4. 文本卫生
def audit_hygiene():
    pats = {
        "tbd_todo": re.compile(r"\b(TBD|TODO|FIXME|XXX)\b|待补充|待定待补"),
        "signoff": re.compile(r"签字|签表|审批表|签署栏|审核人|批准人|会签|验收人签"),
    }
    neg = re.compile(r"(不设|不得|禁止|无|不|非|无需|没有)")
    res = OrderedDict()
    for track, names in TRACK_FILES.items():
        path = os.path.join(QA, TRACK_DIRS[track], names[2])
        _, text = read_text(path)
        hits = {"tbd_todo": [], "signoff": [], "signoff_negated_ignored": []}
        for i, ln in enumerate(text.split("\n"), 1):
            if pats["tbd_todo"].search(ln):
                hits["tbd_todo"].append((i, ln.strip()[:120]))
            for m in pats["signoff"].finditer(ln):
                pre = ln[max(0, m.start() - 12):m.start()]
                rec = (i, ln.strip()[:120])
                if neg.search(pre):
                    hits["signoff_negated_ignored"].append(rec)
                else:
                    hits["signoff"].append(rec)
        res[track] = hits
        if hits["tbd_todo"]:
            add_finding("CRITICAL", "TBD_TODO", "%s 含 TBD/TODO: %s" % (track, hits["tbd_todo"][:3]))
        if hits["signoff"]:
            add_finding("CRITICAL", "SIGNON", "%s 含签字/审批字样: %s" % (track, hits["signoff"][:3]))
    return res


def main():
    files, seen = audit_files()
    g = files["_global"]

    if g["dup_count"]:
        add_finding("CRITICAL", "DUP_ID", "全局重号 %d 个: %s" % (g["dup_count"], sorted(g["duplicates"].keys())[:20]))

    # 列结构（全部 9 文件）
    width_summary = OrderedDict()
    for tag in [k for k in files if k != "_global"]:
        d = files[tag]
        width_summary[tag] = {"tc_rows": d["tc_rows"], "bad_width": len(d["bad_width"]),
                              "header_7col": d["header_7col_count"]}
        if d["bad_width"]:
            add_finding("CRITICAL", "COL_WIDTH",
                        "%s: %d 行不是严格 7 列/8 竖线: %s" % (tag, len(d["bad_width"]), d["bad_width"][:5]))
        if d["header_7col_count"] < 1:
            add_finding("CRITICAL", "NO_7COL_HEADER", "%s 未找到 7 列标准表头" % tag)

    # Sprint 3 三轨统计
    s3_counts = OrderedDict()
    for track in TRACK_FILES:
        tag = "%s-s3" % track
        d = files[tag]
        rows = d["_tc"]
        ranges = []
        by_p = OrderedDict()
        for r in rows:
            by_p.setdefault(r["prefix"], []).append(r["num"])
        for p, nums in by_p.items():
            ranges.append({"prefix": p, "first": "TC-%s-%03d" % (p.replace("TC-", ""), nums[0]) if False else "%s" % p,
                           "min": nums[0], "max": nums[-1], "count": len(nums),
                           "continuous": nums == list(range(nums[0], nums[0] + len(nums)))})
        s3_counts[track] = {
            "tag": tag, "tc_rows": d["tc_rows"], "first": d["first_id"], "last": d["last_id"],
            "prio": d["prio"], "prefixes": d["prefixes"], "ranges": ranges,
            "bad_width": len(d["bad_width"]),
        }
    s3_total = sum(v["tc_rows"] for v in s3_counts.values())

    # 期望区间核验
    expected_ranges = {
        "TC-SIMINT": (525, 644),
        "TC-REGA": (58, 121),
        "TC-EC1": (49, 64),
        "TC-REGB": (94, 143),
    }
    s3_ids_by_prefix = {}
    for track in TRACK_FILES:
        for r in files["%s-s3" % track]["_tc"]:
            s3_ids_by_prefix.setdefault(r["prefix"], []).append(r["num"])
    range_check = OrderedDict()
    for p, (lo, hi) in expected_ranges.items():
        nums = sorted(s3_ids_by_prefix.get(p, []))
        want = list(range(lo, hi + 1))
        ok = nums == want
        range_check[p] = {"expected": "%d..%d" % (lo, hi), "expected_count": len(want),
                          "actual_count": len(nums),
                          "actual": "%d..%d" % (nums[0], nums[-1]) if nums else None,
                          "contiguous_complete": ok}
        if not ok:
            add_finding("CRITICAL", "RANGE_MISMATCH",
                        "%s 期望 %d..%d (%d 条)，实得 %s (%d 条)" %
                        (p, lo, hi, len(want), range_check[p]["actual"], len(nums)))

    # Sprint 1/2/3 计数
    sprint_totals = OrderedDict()
    for s in (1, 2, 3):
        per = {t: files["%s-s%d" % (t, s)]["tc_rows"] for t in TRACK_FILES}
        sprint_totals["sprint%d" % s] = {"per_track": per, "total": sum(per.values())}
    grand_total = sum(v["total"] for v in sprint_totals.values())

    # ---------------------------------------------------------- 矩阵核验
    bl_paths = parse_backlog_42_paths()
    bl_set = set((u, p) for u, p in bl_paths)
    track_scope = parse_backlog_track_scope()

    matrix_res = OrderedDict()
    union_uc = set()
    all_s3_ids = set(r["id"] for t in TRACK_FILES for r in files["%s-s3" % t]["_tc"])
    for track in TRACK_FILES:
        path = os.path.join(QA, TRACK_DIRS[track], "test-cases-sprint3.md")
        rows = parse_matrix(path)
        own_ids = set(r["id"] for r in files["%s-s3" % track]["_tc"])
        uc_rows = [r for r in rows if r["kind"] == "UC"]
        pbi_rows = [r for r in rows if r["kind"] == "PBI"]
        pairs = set((r["key"], r["path"]) for r in uc_rows)
        union_uc |= pairs
        not_covered = [{"line": r["line"], "key": r["key"], "path": r["path"], "status": r["status"]}
                       for r in rows if r["status"] != "Covered"]
        gap_word = [{"line": r["line"], "key": r["key"], "path": r["path"], "status": r["status"]}
                    for r in rows if re.search(r"Gap|Blocked|排除|未覆盖|Pending", r["status"])]
        dangling_same = []
        dangling_global = []
        refs = set()
        for r in rows:
            for t in r["tcs"]:
                refs.add(t)
                if t not in own_ids:
                    dangling_same.append({"line": r["line"], "tc": t, "file": track})
                if t not in seen:
                    dangling_global.append({"line": r["line"], "tc": t})
        unlinked = sorted(own_ids - refs)
        declared = set(tuple(x) for x in track_scope.get(track, []))
        missing_declared = sorted(declared - pairs)
        matrix_res[track] = {
            "matrix_rows": len(rows),
            "uc_rows": len(uc_rows),
            "pbi_rows": len(pbi_rows),
            "uc_pairs_covered": len(pairs),
            "status_counter": dict(Counter(r["status"] for r in rows)),
            "not_covered_rows": not_covered,
            "gap_blocked_rows": gap_word,
            "refs_total": len(refs),
            "dangling_refs_same_file": dangling_same[:20],
            "dangling_refs_global": dangling_global[:20],
            "dangling_count": len(dangling_global),
            "unlinked_tcs": unlinked,
            "unlinked_count": len(unlinked),
            "declared_scope": sorted(list(declared)),
            "declared_scope_count": len(declared),
            "missing_declared_paths": missing_declared,
            "_pairs": sorted(list(pairs)),
        }
        if not_covered:
            add_finding("CRITICAL", "MATRIX_NOT_COVERED",
                        "%s 矩阵存在非 Covered 行: %s" % (track, not_covered[:5]))
        if gap_word:
            add_finding("CRITICAL", "MATRIX_GAP",
                        "%s 矩阵存在 Gap/Blocked/排除 行: %s" % (track, gap_word[:5]))
        if dangling_global or dangling_same:
            add_finding("CRITICAL", "TRACE_DANGLING",
                        "%s 矩阵引用不存在 TC: same_file=%s global=%s" %
                        (track, dangling_same[:5], dangling_global[:5]))
        if unlinked:
            add_finding("MAJOR", "TRACE_UNLINKED",
                        "%s 有 %d 条 TC 未被矩阵回链: %s" % (track, len(unlinked), unlinked[:10]))
        if missing_declared:
            add_finding("CRITICAL", "SCOPE_GAP",
                        "%s 未覆盖 backlog §5 声明范围内的路径: %s" % (track, missing_declared))
        # §4.1 之外的多余路径（提示级）
        extra = sorted(pairs - bl_set)
        matrix_res[track]["pairs_not_in_4_1"] = extra

    # 37 条 MF/AF 全量覆盖
    all_37 = bl_set
    covered_37 = union_uc & all_37
    gap_37 = sorted(all_37 - union_uc)
    extra_37 = sorted(union_uc - all_37)
    if len(all_37) != 37:
        add_finding("MAJOR", "BACKLOG_4_1_COUNT",
                    "backlog §4.1 解析出 %d 条路径（期望 37）" % len(all_37))
    if gap_37:
        add_finding("CRITICAL", "GAP_37",
                    "三轨合并仍缺 UC 路径 (%d): %s" % (len(gap_37), gap_37))
    coverage_37 = {
        "backlog_4_1_paths": len(all_37),
        "union_covered_paths": len(covered_37),
        "gap_count": len(gap_37),
        "gap": gap_37,
        "union_extra_not_in_4_1": extra_37,
        "covered_paths_by_uc": dict(Counter(u for u, _ in sorted(covered_37))),
        "all_37_covered": len(gap_37) == 0 and len(all_37) == 37,
    }

    # ---------------------------------------------------------- 红灯 / 卫生
    red = audit_redlight()
    hygiene = audit_hygiene()

    # 三轨 TC 总数、每轨全覆盖
    raw_report = {
        "files": {k: {kk: vv for kk, vv in v.items() if kk != "_tc"} for k, v in files.items() if k != "_global"},
        "global": {k: v for k, v in g.items() if k != "all_ids"},
        "sprint_totals": sprint_totals,
        "grand_total": grand_total,
        "sprint3": {
            "per_track": s3_counts,
            "total": s3_total,
            "range_check": range_check,
        },
        "matrix": {k: {kk: vv for kk, vv in v.items() if kk != "_pairs"} for k, v in matrix_res.items()},
        "coverage_37": coverage_37,
        "redlight": red,
        "hygiene": hygiene,
        "width_summary": width_summary,
        "findings": findings,
        "gate": "GO" if not [f for f in findings if f["severity"] in ("CRITICAL", "MAJOR")] else "NO-GO",
    }
    print(json.dumps(raw_report, ensure_ascii=False, indent=2))
    if "--json" in sys.argv:
        p = sys.argv[sys.argv.index("--json") + 1]
        with open(p, "w", encoding="utf-8") as f:
            json.dump(raw_report, f, ensure_ascii=False, indent=2)


if __name__ == "__main__":
    main()

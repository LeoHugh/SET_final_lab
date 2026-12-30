#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
SConnect 4.4.5 (Sprint 4) Stage 2 TDD 准入门禁 — 独立审计脚本 (scrum-master)
只读：tests/qa-suite/**/test-cases-*.md（累计 Sprint 1..4）、docs/02-requirements/sprint4-backlog.md、
      reports/sprint4/red-light/*
输出：stdout JSON 汇总；--json <path> 同时落盘；gate=GO 才 exit 0，否则 exit 1
"""
import json
import os
import re
import sys
from collections import Counter, OrderedDict

WS = "/workspace"
QA = os.path.join(WS, "tests/qa-suite")
TRACKS = OrderedDict([
    ("integration", "integration"),
    ("regression-sconnect", "regression-sconnect"),
    ("regression-powsybl", "regression-powsybl"),
])
SPRINTS = (1, 2, 3, 4)
BACKLOG = os.path.join(WS, "docs/02-requirements/sprint4-backlog.md")
REDLIGHT = os.path.join(WS, "reports/sprint4/red-light")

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


def audit_files():
    out = OrderedDict()
    seen = {}
    for track, subdir in TRACKS.items():
        for s in SPRINTS:
            tag = "%s-s%d" % (track, s)
            path = os.path.join(QA, subdir, "test-cases-sprint%d.md" % s)
            raw, text = read_text(path)
            lines = text.split("\n")
            rows = []
            bad_width = []
            header_seen = 0
            for i, ln in enumerate(lines, 1):
                if not ln.lstrip().startswith("|"):
                    continue
                if is_sep(ln):
                    continue
                cells = ln.strip().strip("|").split("|")
                first = cells[0].strip()
                if first == "TC ID":
                    header_seen += 1
                    if len(cells) != 7:
                        add_finding("CRITICAL", "HEADER_WIDTH",
                                    "%s:%d 表头非 7 列 (cols=%d)" % (tag, i, len(cells)))
                if not TC_ID_RE.match(first):
                    continue
                m = TC_PREFIX_RE.match(first)
                eff = ln.strip().replace("\\|", "").count("|")
                rows.append({
                    "id": first, "prefix": m.group(1), "num": int(m.group(2)),
                    "line": i, "cols": len(cells), "prio": cells[6].strip() if len(cells) >= 7 else "?",
                })
                if len(cells) != 7 or eff != 8:
                    bad_width.append({"line": i, "id": first, "cols": len(cells), "eff_pipes": eff})
                seen.setdefault(first, []).append((tag, i))
            out[tag] = {
                "path": path, "bytes": len(raw), "cr_bytes": raw.count(b"\r"),
                "total_lines": len(lines), "header_7col": header_seen,
                "tc_rows": len(rows), "bad_width": bad_width,
                "first": rows[0]["id"] if rows else None,
                "last": rows[-1]["id"] if rows else None,
                "prio": dict(Counter(r["prio"] for r in rows)),
                "prefixes": dict(Counter(r["prefix"] for r in rows)),
                "_tc": rows,
            }
    dup = {k: v for k, v in seen.items() if len(v) > 1}
    if dup:
        add_finding("CRITICAL", "DUP_ID", "全局重号 %d 个: %s" % (len(dup), sorted(dup)[:20]))
    cont = OrderedDict()
    for tag, d in out.items():
        byp = OrderedDict()
        for r in d["_tc"]:
            byp.setdefault(r["prefix"], []).append(r["num"])
        parts = []
        for p, nums in byp.items():
            seq = nums == list(range(nums[0], nums[0] + len(nums)))
            parts.append({"prefix": p, "min": nums[0], "max": nums[-1],
                          "count": len(nums), "continuous": seq})
            if not seq:
                add_finding("CRITICAL", "NON_CONTIG", "%s %s 编号不连续: %s" % (tag, p, nums))
        cont[tag] = parts
        if d["bad_width"]:
            add_finding("CRITICAL", "COL_WIDTH", "%s: %d 行非严格 7 列: %s" %
                        (tag, len(d["bad_width"]), d["bad_width"][:5]))
        if d["header_7col"] < 1:
            add_finding("CRITICAL", "NO_7COL_HEADER", "%s 无 7 列标准表头" % tag)
    out["_global"] = {
        "files": len(TRACKS) * len(SPRINTS),
        "duplicates": dup, "dup_count": len(dup),
        "unique_ids_total": len(seen), "continuity": cont,
    }
    return out, seen


def audit_purity():
    """1:N 静态用例库纯净度：全库 12 文件扫描瞬时执行状态标记"""
    literal_re = re.compile(r"待红灯|待执行|已通过|已失败|待回归")
    cell_re = re.compile(r"\|\s*(PASS|FAIL|SKIP|BLOCKED|NOT_EXECUTED)\s*\|")
    exec_decl_re = re.compile(r"执行状态|全部用例状态|状态\s*\*\*待")
    hits = []
    hard = 0
    wording = 0
    for track, subdir in TRACKS.items():
        for s in SPRINTS:
            tag = "%s-s%d" % (track, s)
            path = os.path.join(QA, subdir, "test-cases-sprint%d.md" % s)
            _, text = read_text(path)
            for i, ln in enumerate(text.split("\n"), 1):
                kind = None
                if literal_re.search(ln) or cell_re.search(ln):
                    kind = "hard" if (exec_decl_re.search(ln) or cell_re.search(ln) or s == 4) else "wording"
                if kind:
                    rec = {"file": tag, "line": i, "kind": kind, "excerpt": ln.strip()[:160]}
                    hits.append(rec)
                    if kind == "hard":
                        hard += 1
                        add_finding("CRITICAL", "PURITY_STATUS",
                                    "%s:%d 静态用例库含瞬时执行状态声明: %s" %
                                    (tag, i, rec["excerpt"]))
                    else:
                        wording += 1
                        add_finding("MAJOR", "PURITY_WORDING",
                                    "%s:%d 静态用例库含状态字样(语义为脚本输出契约): %s" %
                                    (tag, i, rec["excerpt"]))
    return {"files_scanned": len(TRACKS) * len(SPRINTS), "hits_total": len(hits),
            "hard_violations": hard, "wording_hits": wording, "hits": hits,
            "clean": len(hits) == 0}


def parse_matrix(path):
    _, text = read_text(path)
    rows = []
    in_matrix = False
    for i, ln in enumerate(text.split("\n"), 1):
        s = ln.strip()
        if re.match(r"^##\s*(第\s*2\s*节|2\.)", s) or re.match(r"^##\s*第\s*2\s*节", s):
            in_matrix = True
            continue
        if in_matrix and re.match(r"^##\s+\S", s) and not re.match(r"^###", s):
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
        rows.append({"line": i, "key": key, "kind": "UC" if UC_ROW_RE.match(key) else "PBI",
                     "path": cells[1].replace("`", "").strip(),
                     "tcs": tcs, "status": cells[4].strip(), "note": cells[5].strip()})
    return rows


def audit_mapping(files, seen):
    expected_paths = set()
    for uc in ("UC-11", "UC-12", "UC-13", "UC-14"):
        for p in ("MF", "AF1", "AF2", "AF3", "AF4"):
            expected_paths.add((uc, p))
    union = {}
    per_track = OrderedDict()
    for track, subdir in TRACKS.items():
        tag = "%s-s4" % track
        path = os.path.join(QA, subdir, "test-cases-sprint4.md")
        rows = parse_matrix(path)
        own_ids = set(r["id"] for r in files[tag]["_tc"])
        uc_rows = [r for r in rows if r["kind"] == "UC"]
        pairs = [(r["key"], r["path"]) for r in uc_rows if (r["key"], r["path"]) in expected_paths]
        for r in uc_rows:
            k = (r["key"], r["path"])
            if k in expected_paths:
                union.setdefault(k, {"tcs": [], "statuses": [], "track": track})
                union[k]["tcs"].extend(r["tcs"])
                union[k]["statuses"].append(r["status"])
        not_covered = [r for r in rows if r["status"] != "Covered" and r["key"] in ("UC-11", "UC-12", "UC-13", "UC-14")]
        gap_blocked = [r for r in rows if re.search(r"Gap|Blocked|待覆盖", r["status"]) and r["key"] in ("UC-11", "UC-12", "UC-13", "UC-14")]
        refs = set()
        dangling = []
        for r in rows:
            for t in r["tcs"]:
                refs.add(t)
                if t not in seen:
                    dangling.append({"line": r["line"], "tc": t})
        unlinked = sorted(own_ids - refs)
        if not_covered:
            add_finding("CRITICAL", "MATRIX_NOT_COVERED", "%s 非 Covered 行: %s" % (track, not_covered[:5]))
        if gap_blocked:
            add_finding("CRITICAL", "MATRIX_GAP", "%s Gap/Blocked 行: %s" % (track, gap_blocked[:5]))
        if dangling:
            add_finding("CRITICAL", "TRACE_DANGLING", "%s 悬空引用: %s" % (track, dangling[:5]))
        if unlinked:
            add_finding("MAJOR", "TRACE_UNLINKED", "%s 未回链 TC: %s" % (track, unlinked))
        per_track[track] = {
            "matrix_rows": len(rows), "uc_rows": len(uc_rows),
            "status_counter": dict(Counter(r["status"] for r in rows)),
            "covered_paths_uc11_14": sorted("%s %s" % p for p in pairs),
            "not_covered_rows": len(not_covered), "gap_blocked_rows": len(gap_blocked),
            "dangling_count": len(dangling), "unlinked_count": len(unlinked),
            "s4_tc_rows": files[tag]["tc_rows"],
        }
    covered = []
    gap = []
    blocked = []
    for k in sorted(expected_paths):
        if k in union and union[k]["tcs"] and all(st == "Covered" for st in union[k]["statuses"]):
            covered.append("%s %s" % k)
        elif k in union and any(re.search(r"Blocked", st) for st in union[k]["statuses"]):
            blocked.append("%s %s" % k)
        else:
            gap.append("%s %s" % k)
    # 每个 Sprint4 TC 至少回链一条 UC 路径
    for track in TRACKS:
        tag = "%s-s4" % track
        own = set(r["id"] for r in files[tag]["_tc"])
        path = os.path.join(QA, TRACKS[track], "test-cases-sprint4.md")
        rows = parse_matrix(path)
        ref = set(t for r in rows if r["kind"] == "UC" for t in r["tcs"])
        un = sorted(own - ref)
        if un:
            add_finding("CRITICAL", "TC_NO_UC_BACKLINK", "%s TC 未回链 UC 路径: %s" % (tag, un))
    if gap:
        add_finding("CRITICAL", "UC_GAP", "UC-11..14 路径缺口 %d: %s" % (len(gap), gap))
    if blocked:
        add_finding("CRITICAL", "UC_BLOCKED", "UC-11..14 Blocked %d: %s" % (len(blocked), blocked))
    return {
        "expected_paths": len(expected_paths),
        "covered_paths": len(covered), "covered": covered,
        "gap_count": len(gap), "gap": gap,
        "blocked_count": len(blocked), "blocked": blocked,
        "per_track": per_track,
        "sprint4_tcs_total": sum(per_track[t]["s4_tc_rows"] for t in TRACKS),
    }


def audit_redlight():
    exp_rc = {
        "fixtures-only": 0, "topology": 1,
    }
    res = OrderedDict()
    for track in ("integration", "regression-sconnect", "regression-powsybl"):
        for rnd in ("red-1", "red-2"):
            for kind, want in exp_rc.items():
                fn = "%s-%s-%s.txt" % (track, rnd, kind)
                p = os.path.join(REDLIGHT, fn)
                if not os.path.isfile(p):
                    add_finding("CRITICAL", "REDLIGHT_MISSING", "缺红灯/夹具日志: %s" % fn)
                    res[fn] = {"present": False, "expected_rc": want}
                    continue
                raw, txt = read_text(p)
                m = re.search(r"rc=(\d+)", txt.split("\n")[0] if txt else "")
                rc = int(m.group(1)) if m else None
                ok = rc == want
                res[fn] = {
                    "present": True, "rc": rc, "expected_rc": want, "ok": ok,
                    "bytes": len(raw),
                    "fail_markers": len(re.findall(r"\[FAIL\]|\[fixtures\] FAIL", txt)),
                    "expected_missing": len(re.findall(r"EXPECTED-MISSING", txt)),
                    "pass_markers": len(re.findall(r"\[PASS\]", txt)),
                }
                if not ok:
                    if fn == "regression-sconnect-red-1-fixtures-only.txt" and "ec1 manifest missing" in txt:
                        res[fn]["known_round1_host_mount_miss"] = True
                        res[fn]["superseded_by"] = "red-2"
                        add_finding("INFO", "REDLIGHT_ROUND1_KNOWN",
                                    "%s rc=%s：第1轮宿主遗漏 ec1 夹具挂载，已保留原失败记录并在 red-2 修正（以 red-2 为准）" % (fn, rc))
                    else:
                        add_finding("CRITICAL", "REDLIGHT_RC",
                                    "%s rc=%s 期望 %s" % (fn, rc, want))
    # 拓扑导出 JSON 与 ec1 夹具证据
    topo = {}
    for rnd in ("red-1", "red-2"):
        p = os.path.join(REDLIGHT, "%s.json" % rnd)
        if os.path.isfile(p):
            data = json.loads(read_text(p)[1])
            svcs = data.get("services", {})
            topo[rnd] = {
                "present": True, "services": sorted(svcs.keys()),
                "service_count": len(svcs),
                "simulation_images": sorted(set(v.get("image", "") for k, v in svcs.items() if k.startswith("simulation"))),
                "has_gateway": "gateway" in svcs, "has_sim_redis": "sim-redis" in svcs,
            }
        else:
            topo[rnd] = {"present": False}
            add_finding("CRITICAL", "TOPOLOGY_EXPORT_MISSING", "缺 %s.json" % rnd)
    ec1 = {"standalone_smoke_redlight": "NOT_EXECUTED"}
    try:
        _, t2 = read_text(os.path.join(REDLIGHT, "regression-sconnect-red-2-fixtures-only.txt"))
        _, t1 = read_text(os.path.join(REDLIGHT, "regression-sconnect-red-1-fixtures-only.txt"))
        ec1 = {
            "standalone_smoke_redlight": "NOT_EXECUTED",
            "ec1_fixture_present_red2": bool(re.search(r"ec1-sample\.xiidm present", t2)),
            "ec1_manifest_missing_round1_preserved": bool(re.search(r"ec1 manifest missing|ec1-sample\.xiidm missing", t1)),
            "round1_rc": int(re.search(r"rc=(\d+)", t1.split("\n")[0]).group(1)) if re.search(r"rc=(\d+)", t1.split("\n")[0]) else None,
            "round2_rc": int(re.search(r"rc=(\d+)", t2.split("\n")[0]).group(1)) if re.search(r"rc=(\d+)", t2.split("\n")[0]) else None,
        }
    except Exception as e:
        add_finding("CRITICAL", "EC1_EVIDENCE", "ec1 夹具证据读取失败: %s" % e)
    return {"logs": res, "topology_export": topo, "ec1": ec1,
            "rounds_present": sorted(set(k.rsplit("-", 2)[0] for k in res)),
            "latest_round": "red-2"}


def audit_hygiene():
    pats = {
        "tbd_todo": re.compile(r"\b(TBD|TODO|FIXME|XXX)\b|待补充|待定待补"),
        "signoff": re.compile(r"签字|签表|审批表|签署栏|审核人|批准人|会签|验收人签"),
    }
    neg = re.compile(r"(不设|不得|禁止|无|不|非|无需|没有)")
    res = OrderedDict()
    for track, subdir in TRACKS.items():
        for s in SPRINTS:
            tag = "%s-s%d" % (track, s)
            path = os.path.join(QA, subdir, "test-cases-sprint%d.md" % s)
            _, text = read_text(path)
            hits = {"tbd_todo": [], "signoff": []}
            for i, ln in enumerate(text.split("\n"), 1):
                if pats["tbd_todo"].search(ln):
                    hits["tbd_todo"].append((i, ln.strip()[:100]))
                for m in pats["signoff"].finditer(ln):
                    pre = ln[max(0, m.start() - 12):m.start()]
                    if not neg.search(pre):
                        hits["signoff"].append((i, ln.strip()[:100]))
            res[tag] = hits
            if hits["tbd_todo"]:
                add_finding("CRITICAL", "TBD_TODO", "%s 含 TBD/TODO: %s" % (tag, hits["tbd_todo"][:3]))
            if hits["signoff"]:
                add_finding("CRITICAL", "SIGNON", "%s 含签表字样: %s" % (tag, hits["signoff"][:3]))
    return res


def main():
    files, seen = audit_files()
    g = files["_global"]
    purity = audit_purity()
    mapping = audit_mapping(files, seen)
    red = audit_redlight()
    hygiene = audit_hygiene()

    sprint_totals = OrderedDict()
    for s in SPRINTS:
        per = {t: files["%s-s%d" % (t, s)]["tc_rows"] for t in TRACKS}
        sprint_totals["sprint%d" % s] = {"per_track": per, "total": sum(per.values())}
    grand_total = sum(v["total"] for v in sprint_totals.values())

    critical = [f for f in findings if f["severity"] == "CRITICAL"]
    major = [f for f in findings if f["severity"] == "MAJOR"]
    gate = "GO" if not critical and not major else "NO-GO"
    report = {
        "generated_by": "reports/sprint4/audit/stage2-tdd-audit.py",
        "scope": "SConnect 4.4.5 Sprint 4 Stage 2 TDD Gate (TDD 准入审计，不代替 EC1/EC2)",
        "files": {k: {kk: vv for kk, vv in v.items() if kk != "_tc"}
                  for k, v in files.items() if k != "_global"},
        "global": g,
        "sprint_totals": sprint_totals,
        "grand_total": grand_total,
        "purity_1N": purity,
        "mapping_uc11_14": mapping,
        "red_light": red,
        "hygiene": hygiene,
        "findings": findings,
        "counts": {"critical": len(critical), "major": len(major),
                   "duplicates": g["dup_count"],
                   "bad_width_rows": sum(len(v["bad_width"]) for k, v in files.items()
                                         if k != "_global")},
        "gate": gate,
    }
    print(json.dumps(report, ensure_ascii=False, indent=2))
    if "--json" in sys.argv:
        p = sys.argv[sys.argv.index("--json") + 1]
        with open(p, "w", encoding="utf-8") as f:
            json.dump(report, f, ensure_ascii=False, indent=2)
    sys.exit(0 if gate == "GO" else 1)


if __name__ == "__main__":
    main()

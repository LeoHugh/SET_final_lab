#!/usr/bin/env python3
"""Sprint 2 (4.4.3) PowSyBl regression verifier (tester-reg-b, track C).

Pure Python standard library. Three verifiers:

  --verify-fixtures        frozen ieee/ fixtures (10 files, SHA-256, topology), n1-sprint2
                           contingency element ids, test-cases-sprint2.md 7-column table with
                           contiguous TC-REGB-046+, run-sprint2.sh pure-LF/forbidden-pattern
                           checks, and an offline detector self-test for --check-svg.
  --check-n1-result FILE   N-1 result self-consistency (four-count sum, violationId derivation,
                           violationIds references, summary fields) and section 8.4 severity
                           recomputation (BRANCH_OVERLOAD / BUS_UNDER_VOLTAGE / BUS_OVER_VOLTAGE).
  --check-svg FILE [--second FILE2]
                           zero-XSS scan (<script, on*=, javascript:, foreignObject), well-formed
                           SVG with >=1 non-empty <text> and no empty <text>, and optional
                           two-run SHA-256 determinism.

Exit code 0 on pass, 1 on any failed check, 2 on usage error. Every check prints PASS/FAIL/INFO
with the concrete observed value; nothing is inferred from a bare exit code.
"""
import argparse
import hashlib
import json
import os
import re
import sys
import tempfile
import xml.etree.ElementTree as ET

HERE = os.path.dirname(os.path.abspath(__file__))
SUITE = os.path.dirname(HERE)
DEFAULT_IEEE = os.path.join(SUITE, "ieee")
DEFAULT_N1 = HERE
DEFAULT_CASES = os.path.join(SUITE, "test-cases-sprint2.md")
DEFAULT_SCRIPT = os.path.join(SUITE, "run-sprint2.sh")

PASSED = 0
FAILED = 0
FAILURES = []


def ok(msg):
    global PASSED
    PASSED += 1
    print("[PASS] " + msg)


def bad(msg):
    global FAILED
    FAILED += 1
    FAILURES.append(msg)
    print("[FAIL] " + msg)


def info(msg):
    print("[INFO] " + msg)


def check(cond, pass_msg, fail_msg):
    if cond:
        ok(pass_msg)
        return True
    bad(fail_msg)
    return False


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


# ===========================================================================
# 1. --verify-fixtures
# ===========================================================================
def verify_ieee(ieee_dir):
    manifest_path = os.path.join(ieee_dir, "manifest.json")
    if not os.path.isfile(manifest_path):
        bad("ieee/manifest.json missing at %s" % manifest_path)
        return None
    files = sorted(os.listdir(ieee_dir))
    expected_files = {
        "ieee14cdf.txt", "ieee30cdf.txt", "ieee118cdf.txt",
        "ieee14-ac-baseline.json", "ieee14-dc-baseline.json",
        "ieee30-ac-baseline.json", "ieee30-dc-baseline.json",
        "ieee118-ac-baseline.json", "ieee118-dc-baseline.json",
        "manifest.json",
    }
    check(set(files) == expected_files and len(files) == 10,
          "ieee/ contains exactly the 10 frozen files",
          "ieee/ file set mismatch: got %d files %s" % (len(files), sorted(files)))

    manifest = json.load(open(manifest_path, encoding="utf-8"))
    check(isinstance(manifest.get("tolerance"), dict)
          and "1e-4" in str(manifest["tolerance"].get("numeric", "")),
          "manifest tolerance numeric declares 1e-4",
          "manifest tolerance.numeric does not declare 1e-4: %r" % manifest.get("tolerance"))

    manifest_sha = sha256_file(manifest_path)
    info("manifest.json sha256=%s" % manifest_sha)

    for case in manifest.get("cases", []):
        src = os.path.join(ieee_dir, case["sourceFile"])
        if not os.path.isfile(src):
            bad("missing source file %s" % case["sourceFile"])
            continue
        got = sha256_file(src)
        check(got == case["sourceSha256"],
              "%s sha256 matches manifest (%s)" % (case["sourceFile"], got[:16]),
              "%s sha256 mismatch: actual=%s manifest=%s" % (case["sourceFile"], got, case["sourceSha256"]))
        check(os.path.getsize(src) == case["sourceSizeBytes"],
              "%s sizeBytes=%d matches manifest" % (case["sourceFile"], case["sourceSizeBytes"]),
              "%s sizeBytes mismatch: actual=%d manifest=%d"
              % (case["sourceFile"], os.path.getsize(src), case["sourceSizeBytes"]))
        for mode in ("AC", "DC"):
            bl = case["baselines"][mode]
            bp = os.path.join(ieee_dir, bl["file"])
            if not os.path.isfile(bp):
                bad("missing baseline %s" % bl["file"])
                continue
            bsha = sha256_file(bp)
            check(bsha == bl["sha256"],
                  "%s sha256 matches manifest (%s)" % (bl["file"], bsha[:16]),
                  "%s sha256 mismatch: actual=%s manifest=%s" % (bl["file"], bsha, bl["sha256"]))
            data = json.load(open(bp, encoding="utf-8"))
            check(data.get("caseCode") == case["caseCode"]
                  and data.get("network", {}).get("busCount") == case["busCount"]
                  and data.get("network", {}).get("branchCount") == case["branchCount"]
                  and len(data.get("buses", [])) == case["busCount"]
                  and len(data.get("branches", [])) == case["branchCount"],
                  "%s topology counts bus=%d branch=%d consistent"
                  % (bl["file"], case["busCount"], case["branchCount"]),
                  "%s topology counts inconsistent with manifest" % bl["file"])
            check(data.get("analysis") == mode,
                  "%s analysis=%s" % (bl["file"], mode),
                  "%s analysis field=%r expected %s" % (bl["file"], data.get("analysis"), mode))
    return manifest


def verify_n1_fixtures(n1_dir, ieee_dir):
    bl_path = os.path.join(ieee_dir, "ieee30-ac-baseline.json")
    if not os.path.isfile(bl_path):
        bad("ieee30-ac-baseline.json missing; cannot verify n1-sprint2 ids")
        return
    bl = json.load(open(bl_path, encoding="utf-8"))
    branch_ids = [b["id"] for b in bl["branches"]]
    branch_set = set(branch_ids)
    check(len(branch_ids) == 41, "IEEE_30 baseline exposes 41 real branch ids",
          "IEEE_30 baseline branch count=%d expected 41" % len(branch_ids))

    # ---- 40 contingencies ----
    p40 = os.path.join(n1_dir, "ieee30-n1-40-contingencies.json")
    if not os.path.isfile(p40):
        bad("missing %s" % p40)
    else:
        d = json.load(open(p40, encoding="utf-8"))
        cs = d.get("contingencies", [])
        ids = [c.get("contingencyId") for c in cs]
        elems = [c.get("elementId") for c in cs]
        want_ids = ["C-%03d" % i for i in range(1, 41)]
        check(d.get("contingencyCount") == 40 and len(cs) == 40,
              "40-contingency fixture count=40", "40-contingency fixture count=%r" % d.get("contingencyCount"))
        check(ids == want_ids,
              "contingencyId sequence is C-001..C-040 contiguous",
              "contingencyId sequence invalid: first=%r last=%r len=%d" % (ids[:1], ids[-1:], len(ids)))
        check(len(set(ids)) == len(ids), "contingencyId values unique", "duplicate contingencyId present")
        check(all(c.get("elementType") == "BRANCH" for c in cs),
              "all 40 contingency elementType=BRANCH",
              "non-BRANCH elementType found: %r" % sorted({c.get("elementType") for c in cs}))
        missing = [e for e in elems if e not in branch_set]
        check(not missing,
              "all 40 elementId exist in IEEE_30 baseline branches",
              "elementId not in IEEE_30 baseline: %r" % missing)
        check(elems == branch_ids[:40],
              "element order equals baseline branches[0..39] (41st excluded: %s)" % (branch_ids[40:] or "none"),
              "element order differs from baseline branches[0..39]")
        check(len(set(elems)) == 40, "40 elementId values unique", "duplicate elementId in 40-set")

    # ---- islanding ----
    piso = os.path.join(n1_dir, "ieee30-n1-islanding.json")
    if not os.path.isfile(piso):
        bad("missing %s" % piso)
    else:
        iso = json.load(open(piso, encoding="utf-8"))
        cs = iso.get("contingencies", [])
        check(len(cs) >= 1 and iso.get("contingencyCount") == len(cs),
              "islanding fixture count=%d self-consistent" % len(cs),
              "islanding fixture count mismatch: %r vs %d" % (iso.get("contingencyCount"), len(cs)))
        degree = {}
        for b in bl["branches"]:
            for bus in (b["bus1"], b["bus2"]):
                degree[bus] = degree.get(bus, 0) + 1
        by_id = {b["id"]: b for b in bl["branches"]}
        exp_by_id = {e["contingencyId"]: e for e in iso.get("expectations", [])}
        for c in cs:
            eid = c.get("elementId")
            cid = c.get("contingencyId")
            if eid not in by_id:
                bad("islanding elementId %r not in IEEE_30 baseline branches" % eid)
                continue
            b = by_id[eid]
            deg1 = degree[b["bus1"]]
            deg2 = degree[b["bus2"]]
            radial = deg1 == 1 or deg2 == 1
            check(radial,
                  "islanding %s elementId=%s is radial (terminal bus degree 1)" % (cid, eid),
                  "islanding %s elementId=%s is not radial (deg %s=%d, %s=%d)"
                  % (cid, eid, b["bus1"], deg1, b["bus2"], deg2))
            exp = exp_by_id.get(cid, {})
            islanded = exp.get("islandedBusId")
            terminal_is_deg1 = (islanded == b["bus1"] and deg1 == 1) or (islanded == b["bus2"] and deg2 == 1)
            check(terminal_is_deg1,
                  "islanding %s islandedBusId=%s has baseline degree 1" % (cid, islanded),
                  "islanding %s islandedBusId=%r wrong or not degree 1" % (cid, islanded))
            check(exp.get("expectedStatus") == "ISLANDED"
                  and exp.get("expectedIterationCount") is None
                  and exp.get("expectedViolationCount") == 0
                  and exp.get("expectedViolationIds") == [],
                  "islanding %s expectation ISLANDED/null/0/[] recorded" % cid,
                  "islanding %s expectation fields incomplete" % cid)
            check(c.get("elementType") == "BRANCH",
                  "islanding %s elementType=BRANCH" % cid,
                  "islanding %s elementType=%r" % (cid, c.get("elementType")))
        check(bool(iso.get("construction")),
              "islanding fixture records construction method", "islanding fixture missing construction text")


def parse_md_table_rows(path):
    """Return list of (line_no, cells) for markdown table rows in the first table (section 1)."""
    lines = open(path, encoding="utf-8").read().splitlines()
    rows = []
    in_sec1 = False
    for idx, line in enumerate(lines, start=1):
        if line.startswith("## 第 1 节"):
            in_sec1 = True
            continue
        if in_sec1 and line.startswith("## 第 2 节"):
            break
        if in_sec1 and line.startswith("| TC-REGB-"):
            rows.append((idx, line))
    return rows, lines


def verify_cases(cases_path):
    if not os.path.isfile(cases_path):
        bad("missing test case file %s" % cases_path)
        return
    text = open(cases_path, encoding="utf-8").read()
    lines = text.splitlines()

    # header check: exactly 7 columns
    header = "| TC ID | 关联 UC / AC | 测试类型与方法 | 前置条件 | 测试步骤 / 输入 | 预期结果（可观测断言） | 优先级 |"
    check(header in lines, "7-column header present and exact",
          "7-column header missing/mismatched in %s" % cases_path)

    rows, _ = parse_md_table_rows(cases_path)
    check(len(rows) > 0, "section 1 table contains TC-REGB- rows", "section 1 table has no TC-REGB- rows")
    if not rows:
        return

    ids = []
    bad_shape = []
    empty_cells = []
    bad_prio = []
    for lineno, line in rows:
        parts = line.split("|")
        # "| c1 | c2 | ... | c7 |" -> ['', c1..c7, '']
        cells = [c.strip() for c in parts[1:-1]]
        if len(cells) != 7 or line.count("|") != 8:
            bad_shape.append((lineno, len(cells), line.count("|")))
            continue
        tid = cells[0]
        ids.append(tid)
        if any(c == "" for c in cells):
            empty_cells.append((lineno, tid, [i + 1 for i, c in enumerate(cells) if c == ""]))
        if cells[6] not in ("P0", "P1", "P2"):
            bad_prio.append((lineno, tid, cells[6]))
        if not re.match(r"^TC-REGB-\d{3}$", tid):
            bad_shape.append((lineno, "bad-id", tid))

    check(not bad_shape,
          "all %d section-1 rows are 7-column with TC-REGB-NNN ids" % len(rows),
          "rows with wrong column shape: %r" % bad_shape[:5])
    check(not empty_cells,
          "no empty cells in section-1 table",
          "rows with empty cells: %r" % empty_cells[:5])
    check(not bad_prio,
          "priority column only P0/P1/P2",
          "invalid priorities: %r" % bad_prio[:5])

    nums = [int(t.split("-")[-1]) for t in ids if re.match(r"^TC-REGB-\d{3}$", t)]
    expected = list(range(46, 46 + len(nums)))
    check(nums == expected,
          "TC ids contiguous starting TC-REGB-046: %s..%s (%d cases)"
          % (ids[0] if ids else "", ids[-1] if ids else "", len(nums)),
          "TC id sequence not contiguous from 046: got %r" % nums[:10])
    check(len(set(ids)) == len(ids), "TC ids unique", "duplicate TC ids present")

    forbidden = ["TBD", "TODO", "待补", "待定"]
    hits = [w for w in forbidden if w in text]
    check(not hits, "no TBD/TODO placeholders in test cases",
          "placeholder markers present: %r" % hits)
    check(("待红灯" in text) or ("待执行" in text),
          "status marked 待红灯 / 待执行 (not claimed executed)",
          "missing 待红灯/待执行 status marker")
    check("人工签" not in text and "签字" not in text,
          "no manual sign-off table in test cases",
          "manual sign-off wording found")

    # section 2 matrix: every row must be Covered and Gap=0 declared
    sec2_start = next((i for i, l in enumerate(lines) if l.startswith("## 第 2 节")), None)
    if sec2_start is None:
        bad("section 2 (UC x TC matrix) missing")
        return
    sec2 = "\n".join(lines[sec2_start:])
    matrix_rows = [l for l in lines[sec2_start:] if l.startswith("| UC-")]
    not_covered = []
    covered_tcs = set()
    for l in matrix_rows:
        cells = [c.strip() for c in l.split("|")[1:-1]]
        if len(cells) < 6:
            not_covered.append((l[:40], "bad-shape"))
            continue
        if cells[4] != "Covered":
            not_covered.append((cells[0] + " " + cells[1], cells[4]))
        for t in re.findall(r"TC-REGB-\d{3}", cells[3]):
            covered_tcs.add(t)
    check(len(matrix_rows) > 0, "section 2 matrix has %d UC path rows" % len(matrix_rows),
          "section 2 matrix has no '| UC-' rows")
    check(not not_covered and "待覆盖" not in sec2,
          "all section-2 rows Covered, no 待覆盖/Gap",
          "rows not Covered / 待覆盖 present: %r" % not_covered)
    missing_links = sorted(set(ids) - covered_tcs)
    check(not missing_links,
          "every TC links back to at least one UC path in section 2",
          "TCs missing from section 2 matrix: %r" % missing_links)
    info("section2_rows=%d distinct_TC_linked=%d TC_total=%d" % (len(matrix_rows), len(covered_tcs), len(ids)))


def verify_script(script_path):
    if not os.path.isfile(script_path):
        bad("missing runner script %s" % script_path)
        return
    raw = open(script_path, "rb").read()
    check(b"\r" not in raw, "run-sprint2.sh is pure LF (no CR bytes)",
          "run-sprint2.sh contains %d CR bytes" % raw.count(b"\r"))
    text = raw.decode("utf-8")
    check(text.startswith("#!/usr/bin/env bash"), "run-sprint2.sh has bash shebang",
          "run-sprint2.sh missing bash shebang")
    check(not re.search(r"^\s*GROUPS=", text, re.M),
          "GROUPS variable not assigned (SEL_GROUPS used instead)",
          "script assigns GROUPS variable (bash special var)")
    check("SEL_GROUPS" in text, "SEL_GROUPS variable present", "SEL_GROUPS variable missing")
    check(not re.search(r"grep\s+-R", text),
          "no uppercase grep -R in run-sprint2.sh",
          "uppercase grep -R found in run-sprint2.sh")
    check("regb-s2-logs" in text, "logs default to ${TMPDIR:-/tmp}/regb-s2-logs",
          "log dir ${TMPDIR:-/tmp}/regb-s2-logs not referenced")
    for grp in ["C-S2-%d" % i for i in range(1, 9)]:
        if grp not in text:
            bad("group %s not handled in run-sprint2.sh" % grp)
    if all(("C-S2-%d" % i) in text for i in range(1, 9)):
        ok("all 8 groups C-S2-1..C-S2-8 referenced in run-sprint2.sh")
    check("--fixtures-only" in text, "--fixtures-only mode present", "--fixtures-only mode missing")
    check(os.access(script_path, os.X_OK), "run-sprint2.sh is executable (chmod +x)",
          "run-sprint2.sh not executable")


# ---- svg checks shared by self-test and --check-svg ----
EVENT_ATTR_RE = re.compile(r"(?<![\w-])on[a-z]{3,}\s*=", re.IGNORECASE)


def svg_scan(text):
    """Return dict of detector hit counts + parsed structure info."""
    low = text.lower()
    res = {
        "script_tag": low.count("<script"),
        "foreign_object": low.count("<foreignobject"),
        "javascript_proto": low.count("javascript:"),
        "event_attr": len(EVENT_ATTR_RE.findall(text)),
        "hits": [],
    }
    if res["script_tag"]:
        res["hits"].append("<script x%d" % res["script_tag"])
    if res["foreign_object"]:
        res["hits"].append("foreignObject x%d" % res["foreign_object"])
    if res["javascript_proto"]:
        res["hits"].append("javascript: x%d" % res["javascript_proto"])
    if res["event_attr"]:
        res["hits"].append("on*= x%d" % res["event_attr"])
    return res


def svg_structure(text):
    out = {"xml_ok": False, "root": None, "text_total": 0, "text_nonempty": 0, "text_empty": 0,
           "node_count": 0, "tag_set": []}
    try:
        root = ET.fromstring(text.encode("utf-8") if isinstance(text, str) else text)
    except Exception as exc:
        out["error"] = str(exc)
        return out
    out["xml_ok"] = True
    out["root"] = root.tag
    tags = []
    for el in root.iter():
        local = el.tag.split("}")[-1]
        tags.append(local)
        if local == "text":
            out["text_total"] += 1
            content = "".join(el.itertext()).strip()
            if content:
                out["text_nonempty"] += 1
            else:
                out["text_empty"] += 1
    out["node_count"] = len(tags)
    out["tag_set"] = sorted(set(tags))
    return out


def check_svg_file(path, second=None):
    if not os.path.isfile(path):
        bad("svg file missing: %s" % path)
        return
    raw = open(path, "rb").read()
    text = raw.decode("utf-8", errors="replace")
    sha = hashlib.sha256(raw).hexdigest()
    info("svg=%s bytes=%d sha256=%s" % (path, len(raw), sha))

    scan = svg_scan(text)
    check(scan["script_tag"] == 0, "no <script in svg", "svg contains <script x%d" % scan["script_tag"])
    check(scan["event_attr"] == 0, "no on*= event attributes in svg",
          "svg contains %d on*= event attribute(s)" % scan["event_attr"])
    check(scan["javascript_proto"] == 0, "no javascript: URI in svg",
          "svg contains javascript: x%d" % scan["javascript_proto"])
    check(scan["foreign_object"] == 0, "no <foreignObject> in svg",
          "svg contains <foreignObject> x%d" % scan["foreign_object"])

    st = svg_structure(text)
    check(st["xml_ok"], "svg is well-formed XML (nodes=%d)" % st["node_count"],
          "svg is not well-formed XML: %s" % st.get("error"))
    if st["xml_ok"]:
        check(st["root"] is not None and st["root"].split("}")[-1] == "svg",
              "svg root element is <svg>", "svg root element is %r" % st["root"])
        check(st["text_total"] >= 1, "svg has >=1 <text> element (total=%d)" % st["text_total"],
              "svg has 0 <text> elements")
        check(st["text_empty"] == 0, "no empty <text> elements (non-empty=%d)" % st["text_nonempty"],
              "svg has %d empty <text> element(s)" % st["text_empty"])
        check(st["text_nonempty"] >= 1, "at least one non-empty <text> label",
              "no non-empty <text> label")

    if second:
        if not os.path.isfile(second):
            bad("second svg missing: %s" % second)
        else:
            raw2 = open(second, "rb").read()
            sha2 = hashlib.sha256(raw2).hexdigest()
            info("svg2=%s bytes=%d sha256=%s" % (second, len(raw2), sha2))
            check(sha == sha2 and raw == raw2,
                  "two runs deterministic: identical SHA-256 %s" % sha,
                  "two runs differ: sha1=%s sha2=%s bytes_equal=%s" % (sha, sha2, raw == raw2))


def svg_detector_selftest():
    """Offline self-test: detector must pass a safe SVG and flag all 4 malicious patterns."""
    tmp = tempfile.mkdtemp(prefix="regb-s2-svgself-")
    safe = os.path.join(tmp, "safe.svg")
    with open(safe, "w", encoding="utf-8", newline="\n") as f:
        f.write('<?xml version="1.0" encoding="UTF-8"?>\n'
                '<svg xmlns="http://www.w3.org/2000/svg" width="100" height="50">'
                '<text x="5" y="20">VL1_0 1.05 pu</text></svg>\n')
    scan = svg_scan(open(safe, encoding="utf-8").read())
    st = svg_structure(open(safe, encoding="utf-8").read())
    check(not scan["hits"] and st["xml_ok"] and st["text_nonempty"] == 1 and st["text_empty"] == 0,
          "svg detector self-test: safe SVG yields 0 hits, 1 non-empty <text>",
          "svg detector self-test: safe SVG misclassified hits=%r st=%r" % (scan["hits"], st))

    evil_cases = {
        "<script": '<svg xmlns="http://www.w3.org/2000/svg"><text>x</text><script>alert(1)</script></svg>',
        "onload=": '<svg xmlns="http://www.w3.org/2000/svg" onload="alert(1)"><text>x</text></svg>',
        "javascript:": '<svg xmlns="http://www.w3.org/2000/svg"><text>x</text><a href="javascript:alert(1)">a</a></svg>',
        "foreignObject": '<svg xmlns="http://www.w3.org/2000/svg"><text>x</text><foreignObject><div>hi</div></foreignObject></svg>',
    }
    all_detected = True
    for label, payload in evil_cases.items():
        s = svg_scan(payload)
        if not s["hits"]:
            all_detected = False
            bad("svg detector self-test: payload %s NOT detected" % label)
    check(all_detected,
          "svg detector self-test: all 4 malicious payload classes detected (script/on*/javascript:/foreignObject)",
          "svg detector self-test: at least one malicious payload missed")

    print("[INFO] self-test artifacts under %s" % tmp)


def cmd_verify_fixtures(args):
    info("verify-fixtures ieee=%s n1=%s cases=%s script=%s"
         % (args.ieee_dir, args.n1_dir, args.cases, args.script))
    verify_ieee(args.ieee_dir)
    verify_n1_fixtures(args.n1_dir, args.ieee_dir)
    verify_cases(args.cases)
    verify_script(args.script)
    svg_detector_selftest()


# ===========================================================================
# 2. --check-n1-result
# ===========================================================================
BRANCH_OVERLOAD = "BRANCH_OVERLOAD"
BUS_UNDER = "BUS_UNDER_VOLTAGE"
BUS_OVER = "BUS_OVER_VOLTAGE"
SEV_BOUND_TOL = 1e-9

VALID_STATUS = {"CONVERGED", "NON_CONVERGED", "ISLANDED", "SKIPPED"}
VALID_SEV = {"CRITICAL", "MAJOR", "MINOR", "WARNING", "INDETERMINATE"}


def recompute_severity(vtype, value, limit):
    """Section 8.4 mapping. Returns (severity, metric, metric_desc)."""
    if vtype == BRANCH_OVERLOAD:
        excess = (value - limit) / limit * 100.0
        if excess >= 20.0 - SEV_BOUND_TOL:
            sev = "CRITICAL"
        elif excess >= 5.0 - SEV_BOUND_TOL:
            sev = "MAJOR"
        elif excess > 0.0:
            sev = "MINOR"
        else:
            sev = "NONE"
        return sev, excess, "excessRatio=%.6f%%" % excess
    if vtype in (BUS_UNDER, BUS_OVER):
        dev = (limit - value) if vtype == BUS_UNDER else (value - limit)
        if dev >= 0.05 - SEV_BOUND_TOL:
            sev = "CRITICAL"
        elif dev >= 0.02 - SEV_BOUND_TOL:
            sev = "MAJOR"
        elif dev > 0.0:
            sev = "MINOR"
        else:
            sev = "NONE"
        return sev, dev, "deviationPu=%.6f" % dev
    return None, None, "unknown violation type"


def obj_get(d, *paths):
    """Return first present value among dotted paths."""
    for p in paths:
        cur = d
        found = True
        for key in p.split("."):
            if isinstance(cur, dict) and key in cur:
                cur = cur[key]
            else:
                found = False
                break
        if found:
            return cur
    return None


def cmd_check_n1_result(args):
    path = args.check_n1_result
    if not os.path.isfile(path):
        bad("result file missing: %s" % path)
        return
    try:
        r = json.load(open(path, encoding="utf-8"))
    except Exception as exc:
        bad("result file is not valid JSON: %s" % exc)
        return
    info("n1 result=%s" % path)

    sa = r.get("securityAnalysis")
    if not isinstance(sa, dict):
        bad("securityAnalysis object missing (top-level keys=%r)" % sorted(r.keys()))
        return
    if r.get("taskType") is not None:
        check(r.get("taskType") == "N1_SECURITY_ANALYSIS",
              "taskType=N1_SECURITY_ANALYSIS",
              "taskType=%r expected N1_SECURITY_ANALYSIS" % r.get("taskType"))
    check("mode" in sa and sa["mode"] in ("AC", "DC"),
          "securityAnalysis.mode=%r" % sa.get("mode"),
          "securityAnalysis.mode invalid: %r" % sa.get("mode"))
    bc = sa.get("baseCase") or {}
    check(bc.get("converged") is True and isinstance(bc.get("iterationCount"), int),
          "baseCase.converged=true iterationCount=%r" % bc.get("iterationCount"),
          "baseCase invalid: %r" % bc)
    if "loadFlow" in r and isinstance(r["loadFlow"], dict):
        lf = r["loadFlow"]
        if isinstance(lf.get("converged"), bool):
            check(lf["converged"] is True,
                  "loadFlow.converged=true (base case consistent)",
                  "loadFlow.converged=%r != true" % lf.get("converged"))

    summ = sa.get("summary") or {}
    conts = sa.get("contingencies") or []
    viols = r.get("violations") or []

    counts = {k: summ.get(k) for k in ("contingencyCount", "convergedCount", "nonConvergedCount",
                                       "islandedCount", "skippedCount", "violationCount")}
    non_int = [k for k, v in counts.items() if not isinstance(v, int) or isinstance(v, bool)]
    check(not non_int, "summary counts are JSON integers",
          "summary counts not integer: %r" % {k: counts[k] for k in non_int})

    check(summ.get("contingencyCount") == len(conts),
          "summary.contingencyCount=%r equals len(contingencies)=%d" % (summ.get("contingencyCount"), len(conts)),
          "contingencyCount %r != len(contingencies) %d" % (summ.get("contingencyCount"), len(conts)))

    four = sum(v for v in (counts["convergedCount"], counts["nonConvergedCount"],
                           counts["islandedCount"], counts["skippedCount"])
               if isinstance(v, int))
    check(four == counts["contingencyCount"],
          "four-state sum=%d equals contingencyCount=%r" % (four, counts["contingencyCount"]),
          "four-state sum %d != contingencyCount %r (converged=%r nonConverged=%r islanded=%r skipped=%r)"
          % (four, counts["contingencyCount"], counts["convergedCount"],
             counts["nonConvergedCount"], counts["islandedCount"], counts["skippedCount"]))

    # recompute status counts from contingencies
    recomputed = {"CONVERGED": 0, "NON_CONVERGED": 0, "ISLANDED": 0, "SKIPPED": 0}
    bad_status = []
    for c in conts:
        st = c.get("status")
        if st in recomputed:
            recomputed[st] += 1
        else:
            bad_status.append((c.get("contingencyId"), st))
    check(not bad_status, "all contingency status values in enum",
          "invalid contingency status: %r" % bad_status[:5])
    check(recomputed["CONVERGED"] == counts["convergedCount"]
          and recomputed["NON_CONVERGED"] == counts["nonConvergedCount"]
          and recomputed["ISLANDED"] == counts["islandedCount"]
          and recomputed["SKIPPED"] == counts["skippedCount"],
          "per-contingency status tally matches summary counts %r" % recomputed,
          "status tally %r != summary %r" % (recomputed, counts))

    # failedContingencyCount wherever declared
    failed = obj_get(r, "result.summary.failedContingencyCount", "summary.failedContingencyCount")
    if failed is not None:
        exp_failed = counts["nonConvergedCount"] + counts["islandedCount"]
        check(failed == exp_failed,
              "failedContingencyCount=%r equals nonConvergedCount+islandedCount=%d" % (failed, exp_failed),
              "failedContingencyCount=%r != nonConvergedCount+islandedCount=%d" % (failed, exp_failed))
    else:
        info("failedContingencyCount not present in this payload (Kafka summary field); skipped")

    check(summ.get("violationCount") == len(viols),
          "summary.violationCount=%r equals len(violations)=%d" % (summ.get("violationCount"), len(viols)),
          "summary.violationCount=%r != len(violations)=%d" % (summ.get("violationCount"), len(viols)))

    # violationIds derivation / uniqueness / references / ordering
    v_by_id = {}
    dup_ids = []
    for v in viols:
        vid = v.get("violationId")
        if vid in v_by_id:
            dup_ids.append(vid)
        v_by_id[vid] = v
    check(not dup_ids, "violationId values unique (%d violations)" % len(viols),
          "duplicate violationId: %r" % dup_ids[:5])

    bad_derivation = []
    for v in viols:
        vid = v.get("violationId")
        phase = v.get("phase")
        cid = v.get("contingencyId")
        if phase == "BASE_CASE":
            if cid is not None:
                bad_derivation.append((vid, "BASE_CASE with non-null contingencyId"))
            token = "BASE"
        elif phase == "CONTINGENCY":
            if not cid:
                bad_derivation.append((vid, "CONTINGENCY with null contingencyId"))
            token = cid or ""
        else:
            bad_derivation.append((vid, "phase=%r" % phase))
            continue
        expect = "%s:%s:%s:%s" % (phase, token, v.get("type"), v.get("elementId"))
        if vid != expect:
            bad_derivation.append((vid, "expected " + expect))
    check(not bad_derivation,
          "every violationId derivable as {phase}:{contingencyId|BASE}:{type}:{elementId}",
          "violationId derivation failures: %r" % bad_derivation[:5])

    def sort_key(v):
        return (v.get("phase") or "", v.get("contingencyId") or "", v.get("violationId") or "")
    check(viols == sorted(viols, key=sort_key),
          "violations ordered by phase -> contingencyId -> violationId",
          "violations not in stable ascending phase/contingencyId/violationId order")

    # per-contingency references
    bad_cnt = []
    missing_refs = []
    for c in conts:
        ids = c.get("violationIds")
        if not isinstance(ids, list):
            bad_cnt.append((c.get("contingencyId"), "violationIds not list"))
            continue
        if c.get("violationCount") != len(ids):
            bad_cnt.append((c.get("contingencyId"), "violationCount=%r len(ids)=%d"
                            % (c.get("violationCount"), len(ids))))
        for vid in ids:
            if vid not in v_by_id:
                missing_refs.append((c.get("contingencyId"), vid))
        if c.get("status") == "ISLANDED":
            if c.get("violationCount") != 0 or ids != [] or c.get("iterationCount") is not None:
                bad_cnt.append((c.get("contingencyId"),
                                "ISLANDED must have iterationCount=null violationCount=0 violationIds=[]"))
        if c.get("status") in ("NON_CONVERGED", "SKIPPED") and c.get("iterationCount") is not None:
            bad_cnt.append((c.get("contingencyId"), "%s must have iterationCount=null" % c.get("status")))
    check(not bad_cnt, "per-contingency violationCount=len(violationIds), ISLANDED/NON_CONVERGED constraints hold",
          "per-contingency count/state violations: %r" % bad_cnt[:5])
    check(not missing_refs, "all contingency violationIds resolve to top-level violations",
          "dangling violationIds: %r" % missing_refs[:5])

    # section 8.4 severity recompute
    sev_bad = []
    sev_checked = 0
    type_checked = {"BRANCH_OVERLOAD": 0, "BUS_UNDER_VOLTAGE": 0, "BUS_OVER_VOLTAGE": 0}
    for v in viols:
        vtype = v.get("type")
        value = v.get("value")
        limit = v.get("limit")
        got = v.get("severity")
        if got not in VALID_SEV:
            sev_bad.append((v.get("violationId"), "severity=%r invalid enum" % got))
            continue
        if not isinstance(value, (int, float)) or not isinstance(limit, (int, float)):
            if vtype in (BRANCH_OVERLOAD, BUS_UNDER, BUS_OVER) and (value is not None and limit is not None):
                sev_bad.append((v.get("violationId"), "value/limit not numeric"))
            continue
        if vtype not in (BRANCH_OVERLOAD, BUS_UNDER, BUS_OVER):
            sev_bad.append((v.get("violationId"), "unknown violation type %r" % vtype))
            continue
        exp_sev, metric, desc = recompute_severity(vtype, float(value), float(limit))
        sev_checked += 1
        type_checked[vtype] += 1
        if diff_out_of_range(metric, vtype) or exp_sev == "NONE":
            sev_bad.append((v.get("violationId"), "value/limit does not actually violate (%s)" % desc))
            continue
        if got != exp_sev:
            sev_bad.append((v.get("violationId"),
                            "severity=%s expected %s (%s, value=%r limit=%r)"
                            % (got, exp_sev, desc, value, limit)))
        # unit sanity
        unit = v.get("unit")
        exp_unit = "%" if vtype == BRANCH_OVERLOAD else "p.u."
        if unit != exp_unit:
            sev_bad.append((v.get("violationId"), "unit=%r expected %r" % (unit, exp_unit)))
    check(not sev_bad,
          "section 8.4 severity recomputation matches %d violations (BRANCH=%d UNDER=%d OVER=%d)"
          % (sev_checked, type_checked[BRANCH_OVERLOAD], type_checked[BUS_UNDER], type_checked[BUS_OVER]),
          "severity recomputation mismatches: %r" % sev_bad[:5])
    if not viols:
        info("violations array empty: severity recomputation trivially satisfied (0 violations)")

    # summary max/min consistency when per-scenario numeric maxima are present
    per_max = [c.get("maxLoadingPercent") for c in conts
               if c.get("status") == "CONVERGED" and isinstance(c.get("maxLoadingPercent"), (int, float))]
    if per_max and isinstance(summ.get("maxLoadingPercent"), (int, float)):
        exp_max = max(per_max)
        tol = max(1e-4, abs(exp_max) * 1e-4)
        check(abs(summ["maxLoadingPercent"] - exp_max) <= tol,
              "summary.maxLoadingPercent=%r equals max over converged scenarios=%r" % (summ["maxLoadingPercent"], exp_max),
              "summary.maxLoadingPercent=%r != recomputed max=%r" % (summ["maxLoadingPercent"], exp_max))
    else:
        info("per-scenario maxLoadingPercent not present; summary max cross-check skipped (structure per 8.3)")

    per_min = [c.get("minVoltagePu") for c in conts
               if c.get("status") == "CONVERGED" and isinstance(c.get("minVoltagePu"), (int, float))]
    if per_min and isinstance(summ.get("minVoltagePu"), (int, float)):
        exp_min = min(per_min)
        tol = max(1e-4, abs(exp_min) * 1e-4)
        check(abs(summ["minVoltagePu"] - exp_min) <= tol,
              "summary.minVoltagePu=%r equals min over converged scenarios=%r" % (summ["minVoltagePu"], exp_min),
              "summary.minVoltagePu=%r != recomputed min=%r" % (summ["minVoltagePu"], exp_min))
    else:
        info("per-scenario minVoltagePu not present; summary min cross-check skipped (structure per 8.3)")

    # optional: order/ids match the request contingency fixture
    if args.contingencies:
        try:
            req = json.load(open(args.contingencies, encoding="utf-8"))
            req_cs = req.get("contingencies", req if isinstance(req, list) else [])
            req_ids = [c["contingencyId"] for c in req_cs]
            req_elems = [c["elementId"] for c in req_cs]
            got_ids = [c.get("contingencyId") for c in conts]
            got_elems = [c.get("elementId") for c in conts]
            check(got_ids == req_ids,
                  "contingency order matches request (%d ids)" % len(req_ids),
                  "contingency order mismatch: result=%r request=%r" % (got_ids[:5], req_ids[:5]))
            check(got_elems == req_elems,
                  "contingency elementId order matches request",
                  "elementId order mismatch: result=%r request=%r" % (got_elems[:5], req_elems[:5]))
        except Exception as exc:
            bad("cannot read --contingencies fixture: %s" % exc)


def diff_out_of_range(metric, vtype):
    """True if the value/limit pair does not actually constitute a violation."""
    if metric is None:
        return True
    if vtype == BRANCH_OVERLOAD:
        return metric <= 0.0
    return metric <= 0.0


# ===========================================================================
# main
# ===========================================================================
def main():
    ap = argparse.ArgumentParser(description="Sprint 2 (4.4.3) PowSyBl regression verifier")
    ap.add_argument("--verify-fixtures", action="store_true",
                    help="verify frozen ieee/ fixtures, n1-sprint2 ids, test cases and runner script")
    ap.add_argument("--ieee-dir", default=DEFAULT_IEEE)
    ap.add_argument("--n1-dir", default=DEFAULT_N1)
    ap.add_argument("--cases", default=DEFAULT_CASES)
    ap.add_argument("--script", default=DEFAULT_SCRIPT)
    ap.add_argument("--check-n1-result", metavar="RESULT_JSON", default=None,
                    help="check N-1 result self-consistency and section 8.4 severity recomputation")
    ap.add_argument("--contingencies", metavar="CONTINGENCIES_JSON", default=None,
                    help="optional request contingency set to compare order/ids against")
    ap.add_argument("--check-svg", metavar="SVG", default=None,
                    help="check zero-XSS, non-empty <text>, and optionally two-run determinism")
    ap.add_argument("--second", metavar="SVG2", default=None,
                    help="second SVG file for determinism SHA-256 comparison")
    args = ap.parse_args()

    modes = sum([bool(args.verify_fixtures), bool(args.check_n1_result), bool(args.check_svg)])
    if modes == 0:
        ap.print_help()
        return 2
    if modes > 1:
        print("ERROR: choose exactly one of --verify-fixtures / --check-n1-result / --check-svg",
              file=sys.stderr)
        return 2

    if args.verify_fixtures:
        cmd_verify_fixtures(args)
    elif args.check_n1_result:
        cmd_check_n1_result(args)
    elif args.check_svg:
        check_svg_file(args.check_svg, args.second)

    print("VERIFY_SPRINT2 mode=%s checks_passed=%d failures=%d"
          % ("verify-fixtures" if args.verify_fixtures else
             ("check-n1-result" if args.check_n1_result else "check-svg"), PASSED, FAILED))
    if FAILED > 0:
        print("VERIFY_SPRINT2 result=FAIL failures=%d" % FAILED)
        return 1
    print("VERIFY_SPRINT2 result=PASS failures=0")
    return 0


if __name__ == "__main__":
    sys.exit(main())

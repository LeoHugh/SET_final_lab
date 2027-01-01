#!/usr/bin/env python3
"""PowSyBl regression comparator and frozen-fixture verifier (tester-reg-b).

Numeric rule (sprint1-backlog.md §4.4): |actual-expected| <= 1e-4 OR
|actual-expected|/|expected| <= 1e-4. Integer fields are compared exactly.
Bus/branch arrays must be strictly ascending by busId/branchId. DC nullable
fields (voltageKv/voltagePu/angleDeg, q flows) must exist but may be null.

Exit codes: 0 = all checks pass, 1 = at least one check failed,
2 = usage / IO error.
"""

import argparse
import hashlib
import json
import math
import os
import re
import sys
import tempfile

TOL = 1e-4
SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
DEFAULT_IEEE_DIR = os.path.join(SCRIPT_DIR, "ieee")
SHA256_RE = re.compile(r"^[0-9a-f]{64}$")

FROZEN_COUNTS = {
    "IEEE_14": (14, 20, 5),
    "IEEE_30": (30, 41, 6),
    "IEEE_118": (118, 186, 54),
}

# Frozen AC summary expectations (sprint1-backlog.md §4.4 / AC-05-1..3).
EXPECTED_AC_SUMMARY = {
    "IEEE_14": {
        "totalGenerationMw": 272.393272,
        "totalLoadMw": 259.0,
        "totalLossMw": 13.393272,
    },
    "IEEE_30": {
        "totalGenerationMw": 300.951635,
        "totalLoadMw": 283.4,
        "totalLossMw": 17.551635,
    },
    "IEEE_118": {
        "totalLossMw": 132.612554,
    },
}

EXPECTED_ENGINE = {
    "powsyblVersion": "7.5.0",
    "solverName": "open-loadflow",
    "solverVersion": "3.0.2",
    "jvmVersion": "25",
}

EXPECTED_FEATURES = {
    "customModelUpload": False,
    "loadFlow": True,
    "n1SecurityAnalysis": False,
    "diagram": False,
    "cancel": False,
}


class Report:
    def __init__(self):
        self.passed = 0
        self.failed = 0
        self.lines = []

    def ok(self, msg):
        self.passed += 1
        self.lines.append("PASS " + msg)
        print("PASS " + msg)

    def fail(self, msg):
        self.failed += 1
        self.lines.append("FAIL " + msg)
        print("FAIL " + msg)

    def check(self, cond, ok_msg, fail_msg):
        if cond:
            self.ok(ok_msg)
        else:
            self.fail(fail_msg)
        return cond


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def load_json(path):
    with open(path, "r", encoding="utf-8") as fh:
        return json.load(fh)


def is_int(v):
    return isinstance(v, int) and not isinstance(v, bool)


def is_num(v):
    return (isinstance(v, (int, float)) and not isinstance(v, bool)
            and (not isinstance(v, float) or math.isfinite(v)))


def numbers_match(actual, expected, tol=TOL):
    """Return (match, diff). abs OR rel tolerance per §4.4."""
    if expected is None:
        return actual is None, None
    if actual is None:
        return False, None
    if not is_num(actual):
        return False, None
    diff = float(actual) - float(expected)
    if abs(diff) <= tol:
        return True, diff
    if float(expected) != 0.0 and abs(diff) / abs(float(expected)) <= tol:
        return True, diff
    return False, diff


def fmt_num(v):
    if v is None:
        return "null"
    if isinstance(v, bool):
        return "true" if v else "false"
    if is_num(v):
        return repr(float(v)) if isinstance(v, float) else str(v)
    return json.dumps(v, ensure_ascii=False)


def mismatch_line(path, actual, expected, diff, trace_id, result_path):
    return (
        "MISMATCH path=%s actual=%s expected=%s diff=%s traceId=%s resultPath=%s"
        % (
            path,
            fmt_num(actual),
            fmt_num(expected),
            fmt_num(diff) if diff is not None else "n/a",
            trace_id if trace_id else "<none>",
            result_path if result_path else "<none>",
        )
    )


def make_mismatch(store, path, actual, expected, message, trace_id, result_path, diff=None):
    if diff is None and is_num(actual) and is_num(expected):
        diff = float(actual) - float(expected)
    item = {
        "path": path,
        "actual": actual,
        "expected": expected,
        "diff": diff,
        "traceId": trace_id,
        "resultPath": result_path,
        "message": message,
    }
    store.append(item)
    print(mismatch_line(path, actual, expected, diff, trace_id, result_path))
    print("  reason: " + message)


# ---------------------------------------------------------------------------
# frozen fixture manifest verification
# ---------------------------------------------------------------------------
def cmd_verify_manifest(ieee_dir, manifest_path=None):
    rep = Report()
    ieee_dir = os.path.abspath(ieee_dir)
    mpath = manifest_path or os.path.join(ieee_dir, "manifest.json")

    if not os.path.isdir(ieee_dir):
        rep.fail("manifest: ieee dir missing: " + ieee_dir)
        print("VERIFY_MANIFEST FAIL dir=%s checks=%d failures=%d" % (ieee_dir, rep.passed + rep.failed, rep.failed))
        return 1
    if not os.path.isfile(mpath):
        rep.fail("manifest: manifest.json missing: " + mpath)
        return 1

    manifest = load_json(mpath)
    cases = manifest.get("cases", [])
    expected_files = {"manifest.json"}
    for c in cases:
        expected_files.add(c.get("sourceFile"))
        for mode in ("AC", "DC"):
            b = (c.get("baselines") or {}).get(mode) or {}
            if b.get("file"):
                expected_files.add(b["file"])

    actual_files = set(os.listdir(ieee_dir))
    missing = sorted(f for f in expected_files if f not in actual_files)
    extra = sorted(f for f in actual_files if f not in expected_files)
    rep.check(not missing, "manifest: all declared fixture files present (%d)" % len(expected_files),
              "manifest: missing files: %s" % ",".join(missing))
    rep.check(not extra, "manifest: no unexpected files in ieee/", "manifest: unexpected files: %s" % ",".join(extra))
    rep.check(len(expected_files) == 10,
              "manifest: frozen fixture set size == 10 (3 sources + 6 baselines + manifest.json)",
              "manifest: frozen fixture set size != 10 (got %d)" % len(expected_files))

    msha = sha256_file(mpath)
    rep.ok("manifest: manifest.json sha256=%s (recording 10th frozen file hash)" % msha)

    rep.check(len(cases) == 3, "manifest: declares 3 IEEE cases", "manifest: expected 3 cases, got %d" % len(cases))

    for c in cases:
        code = c.get("caseCode")
        frozen = FROZEN_COUNTS.get(code)
        counts = (c.get("busCount"), c.get("branchCount"), c.get("generatorCount"))
        if frozen:
            rep.check(counts == frozen,
                      "manifest: %s topology counts %s/%s/%s frozen" % ((code,) + counts),
                      "manifest: %s topology counts %s != frozen %s" % (code, counts, frozen))
        else:
            rep.fail("manifest: unknown caseCode %r" % (code,))

        src = os.path.join(ieee_dir, c.get("sourceFile", ""))
        if not os.path.isfile(src):
            rep.fail("manifest: %s source missing %s" % (code, c.get("sourceFile")))
        else:
            rep.check(sha256_file(src) == c.get("sourceSha256"),
                      "manifest: %s source sha256 matches (%s)" % (code, c.get("sourceFile")),
                      "manifest: %s source sha256 mismatch (%s)" % (code, c.get("sourceFile")))
            rep.check(os.path.getsize(src) == c.get("sourceSizeBytes"),
                      "manifest: %s source sizeBytes=%s" % (code, c.get("sourceSizeBytes")),
                      "manifest: %s source sizeBytes mismatch (actual=%d expected=%s)"
                      % (code, os.path.getsize(src), c.get("sourceSizeBytes")))

        for mode in ("AC", "DC"):
            meta = (c.get("baselines") or {}).get(mode)
            if not meta:
                rep.fail("manifest: %s missing %s baseline metadata" % (code, mode))
                continue
            bpath = os.path.join(ieee_dir, meta.get("file", ""))
            if not os.path.isfile(bpath):
                rep.fail("manifest: %s %s baseline file missing %s" % (code, mode, meta.get("file")))
                continue
            rep.check(sha256_file(bpath) == meta.get("sha256"),
                      "manifest: %s %s baseline sha256 matches (%s)" % (code, mode, meta.get("file")),
                      "manifest: %s %s baseline sha256 mismatch (%s)" % (code, mode, meta.get("file")))
            try:
                data = load_json(bpath)
            except Exception as exc:  # noqa: BLE001
                rep.fail("manifest: %s %s baseline unreadable: %s" % (code, mode, exc))
                continue
            rep.check(data.get("caseCode") == code and data.get("analysis") == mode,
                      "manifest: %s %s baseline identity matches" % (code, mode),
                      "manifest: %s %s baseline identity mismatch (caseCode=%r analysis=%r)"
                      % (code, mode, data.get("caseCode"), data.get("analysis")))
            rep.check(data.get("sourceSha256") == c.get("sourceSha256"),
                      "manifest: %s %s baseline sourceSha256 matches manifest" % (code, mode),
                      "manifest: %s %s baseline sourceSha256 differs from manifest" % (code, mode))
            net = data.get("network") or {}
            b_counts = (net.get("busCount"), net.get("branchCount"), net.get("generatorCount"))
            rep.check(b_counts == counts,
                      "manifest: %s %s baseline network counts match manifest %s/%s/%s"
                      % ((code, mode) + counts),
                      "manifest: %s %s baseline network counts %s != manifest %s"
                      % (code, mode, b_counts, counts))
            buses = data.get("buses") or []
            branches = data.get("branches") or []
            rep.check(len(buses) == c.get("busCount") and len(branches) == c.get("branchCount"),
                      "manifest: %s %s baseline rows buses=%d branches=%d match manifest"
                      % (code, mode, len(buses), len(branches)),
                      "manifest: %s %s baseline row counts buses=%d branches=%d != %s/%s"
                      % (code, mode, len(buses), len(branches), c.get("busCount"), c.get("branchCount")))
            bus_ids = [b.get("id") for b in buses]
            br_ids = [b.get("id") for b in branches]
            rep.check(len(set(bus_ids)) == len(bus_ids) and len(set(br_ids)) == len(br_ids),
                      "manifest: %s %s baseline bus/branch ids unique" % (code, mode),
                      "manifest: %s %s baseline duplicate bus/branch ids" % (code, mode))
            rep.check(data.get("ok") is True and data.get("status") == "FULLY_CONVERGED",
                      "manifest: %s %s baseline converged snapshot intact" % (code, mode),
                      "manifest: %s %s baseline status=%r ok=%r" % (code, mode, data.get("status"), data.get("ok")))
            comps = data.get("componentStatuses") or [{}]
            rep.check(comps[0].get("iterationCount") == meta.get("iterationCount"),
                      "manifest: %s %s baseline iterationCount=%s matches manifest" % (code, mode, meta.get("iterationCount")),
                      "manifest: %s %s baseline iterationCount=%r != manifest %r"
                      % (code, mode, comps[0].get("iterationCount"), meta.get("iterationCount")))
            if mode == "AC":
                losses = (data.get("losses") or {}).get("activePowerMw")
                mloss = meta.get("activePowerLossMw")
                rep.check(losses is not None and mloss is not None and abs(float(losses) - float(mloss)) <= 1e-9,
                          "manifest: %s AC activePowerLossMw=%s matches manifest" % (code, mloss),
                          "manifest: %s AC activePowerLossMw=%r != manifest %r" % (code, losses, mloss))

    print("VERIFY_MANIFEST %s dir=%s files=%d checks=%d failures=%d"
          % ("PASS" if rep.failed == 0 else "FAIL", ieee_dir, len(actual_files),
             rep.passed + rep.failed, rep.failed))
    return 0 if rep.failed == 0 else 1


# ---------------------------------------------------------------------------
# numeric result comparison
# ---------------------------------------------------------------------------
def compare_result(result, baseline, case_code, mode, max_iterations=30,
                  trace_id="", result_path=""):
    """Compare API SimulationResult against frozen baseline snapshot.

    Returns list of mismatch dicts (each carrying actual/expected/diff/
    traceId/resultPath). Prints MISMATCH evidence lines to stdout.
    """
    mismatches = []

    def bad(path, actual, expected, message, diff=None):
        make_mismatch(mismatches, path, actual, expected, message, trace_id, result_path, diff)

    if not isinstance(result, dict) or not isinstance(result.get("loadFlow"), dict):
        bad("loadFlow", None, "object", "result JSON has no loadFlow object")
        return mismatches

    # top-level envelope
    if result.get("schemaVersion") != "1.0":
        bad("schemaVersion", result.get("schemaVersion"), "1.0", "schemaVersion must be 1.0")
    if result.get("taskType") != "LOAD_FLOW":
        bad("taskType", result.get("taskType"), "LOAD_FLOW", "taskType must be LOAD_FLOW")

    lf = result["loadFlow"]
    if lf.get("mode") != mode:
        bad("loadFlow.mode", lf.get("mode"), mode, "loadFlow.mode must equal requested mode")
    if lf.get("converged") is not True:
        bad("loadFlow.converged", lf.get("converged"), True, "loadFlow.converged must be true")

    ic = lf.get("iterationCount")
    if not is_int(ic):
        bad("loadFlow.iterationCount", ic, "integer", "iterationCount must be an integer")
    else:
        lo = 1 if mode == "AC" else 0
        if ic < lo or ic > max_iterations:
            bad("loadFlow.iterationCount", ic, "[%d,%d]" % (lo, max_iterations),
                "iterationCount outside [%d,maxIterations]" % lo)

    summary = lf.get("summary") or {}
    net = baseline.get("network") or {}
    exp_bus_count = net.get("busCount")
    exp_branch_count = net.get("branchCount")

    for key, expected in (("busCount", exp_bus_count), ("branchCount", exp_branch_count)):
        actual = summary.get(key)
        if not is_int(actual):
            bad("loadFlow.summary." + key, actual, expected, key + " must be an exact integer")
        elif actual != expected:
            bad("loadFlow.summary." + key, actual, expected, key + " must equal baseline count exactly")

    # losses vs baseline losses.activePowerMw
    exp_loss = (baseline.get("losses") or {}).get("activePowerMw")
    act_loss = summary.get("totalLossMw")
    ok, diff = numbers_match(act_loss, exp_loss)
    if not ok:
        bad("loadFlow.summary.totalLossMw", act_loss, exp_loss,
            "totalLossMw exceeds 1e-4 abs/rel tolerance vs baseline losses.activePowerMw", diff)

    # AC frozen generation/load expectations + power balance
    if mode == "AC" and case_code in EXPECTED_AC_SUMMARY:
        for key, expected in EXPECTED_AC_SUMMARY[case_code].items():
            actual = summary.get(key)
            ok, diff = numbers_match(actual, expected)
            if not ok:
                bad("loadFlow.summary." + key, actual, expected,
                    "%s exceeds 1e-4 abs/rel tolerance vs frozen %s baseline" % (key, case_code), diff)
    gen = summary.get("totalGenerationMw")
    load = summary.get("totalLoadMw")
    for key in ("totalGenerationMw", "totalLoadMw"):
        if not is_num(summary.get(key)):
            bad("loadFlow.summary." + key, summary.get(key), "finite number",
                "power balance operand must be present and finite")
    if is_num(gen) and is_num(load) and is_num(act_loss):
        balance_err = abs((float(gen) - float(load)) - float(act_loss))
        allowed = TOL * max(1.0, abs(float(gen)))
        if balance_err > allowed:
            bad("loadFlow.summary.powerBalance", float(gen) - float(load), act_loss,
                "totalGenerationMw - totalLoadMw must equal totalLossMw (err=%g > %g)"
                % (balance_err, allowed), float(gen) - float(load) - float(act_loss))

    # ---- buses ----
    buses = lf.get("buses")
    baseline_buses = baseline.get("buses") or []
    base_bus_by_id = {b.get("id"): b for b in baseline_buses}
    if not isinstance(buses, list):
        bad("loadFlow.buses", None, "array", "buses must be an array")
        buses = []
    else:
        ids = [b.get("busId") if isinstance(b, dict) else None for b in buses]
        if any(i is None for i in ids):
            bad("loadFlow.buses[].busId", ids, "all busId present", "every bus must carry busId")
        else:
            if ids != sorted(ids):
                bad("loadFlow.buses[].busId", ids, sorted(ids), "buses must be ascending by busId")
            if len(set(ids)) != len(ids):
                bad("loadFlow.buses[].busId", "duplicates", "unique", "duplicate busId detected")
            missing = sorted(set(base_bus_by_id) - set(ids))
            extra = sorted(set(ids) - set(base_bus_by_id))
            if missing:
                bad("loadFlow.buses", "missing", missing, "baseline buses missing from result")
            if extra:
                bad("loadFlow.buses", extra, "no extra buses", "result contains buses not in baseline")
        if is_int(exp_bus_count) and len(buses) != exp_bus_count:
            bad("loadFlow.buses.length", len(buses), exp_bus_count, "bus count mismatch")

        for b in buses:
            if not isinstance(b, dict):
                bad("loadFlow.buses[]", b, "object", "bus entry must be object")
                continue
            bid = b.get("busId")
            base = base_bus_by_id.get(bid)
            if base is None:
                continue
            for req in ("voltageKv", "voltagePu", "angleDeg"):
                if req not in b:
                    bad("buses[%s].%s" % (bid, req), "<missing>", "present",
                        "required bus field %s must exist (may be null in DC)" % req)
            mapping = (("voltageKv", "vKv"), ("voltagePu", "vPu"), ("angleDeg", "angleDeg"))
            for rfield, bfield in mapping:
                if rfield not in b:
                    continue
                actual = b.get(rfield)
                expected = base.get(bfield)
                if expected is None:
                    # DC nullable: key must exist; null or numeric both tolerated
                    if actual is not None and not is_num(actual):
                        bad("buses[%s].%s" % (bid, rfield), actual, "null or number",
                            "nullable field must be null or number")
                    continue
                ok, diff = numbers_match(actual, expected)
                if not ok:
                    bad("buses[%s].%s" % (bid, rfield), actual, expected,
                        "bus %s.%s exceeds 1e-4 tolerance vs baseline %s" % (bid, rfield, bfield), diff)
            if "nominalKv" in b and "nominalVKv" in base:
                ok, diff = numbers_match(b.get("nominalKv"), base.get("nominalVKv"))
                if not ok:
                    bad("buses[%s].nominalKv" % bid, b.get("nominalKv"), base.get("nominalVKv"),
                        "nominalKv exceeds 1e-4 tolerance", diff)

    # ---- branches ----
    branches = lf.get("branches")
    base_branches = baseline.get("branches") or []
    base_br_by_id = {b.get("id"): b for b in base_branches}
    if not isinstance(branches, list):
        bad("loadFlow.branches", None, "array", "branches must be an array")
        branches = []
    else:
        ids = [b.get("branchId") if isinstance(b, dict) else None for b in branches]
        if any(i is None for i in ids):
            bad("loadFlow.branches[].branchId", ids, "all branchId present",
                "every branch must carry branchId")
        else:
            if ids != sorted(ids):
                bad("loadFlow.branches[].branchId", ids, sorted(ids),
                    "branches must be ascending by branchId")
            if len(set(ids)) != len(ids):
                bad("loadFlow.branches[].branchId", "duplicates", "unique",
                    "duplicate branchId detected")
            missing = sorted(set(base_br_by_id) - set(ids))
            extra = sorted(set(ids) - set(base_br_by_id))
            if missing:
                bad("loadFlow.branches", "missing", missing, "baseline branches missing from result")
            if extra:
                bad("loadFlow.branches", extra, "no extra branches",
                    "result contains branches not in baseline")
        if is_int(exp_branch_count) and len(branches) != exp_branch_count:
            bad("loadFlow.branches.length", len(branches), exp_branch_count, "branch count mismatch")

        for br in branches:
            if not isinstance(br, dict):
                bad("loadFlow.branches[]", br, "object", "branch entry must be object")
                continue
            brid = br.get("branchId")
            base = base_br_by_id.get(brid)
            if base is None:
                continue
            for req in ("pFromMw", "qFromMvar", "pToMw", "qToMvar", "loadingPercent"):
                if req not in br:
                    bad("branches[%s].%s" % (brid, req), "<missing>", "present",
                        "required branch field %s must exist" % req)
            mapping = (
                ("pFromMw", "p1Mw"),
                ("qFromMvar", "q1Mvar"),
                ("pToMw", "p2Mw"),
                ("qToMvar", "q2Mvar"),
            )
            for rfield, bfield in mapping:
                if rfield not in br:
                    continue
                actual = br.get(rfield)
                expected = base.get(bfield)
                if expected is None:
                    if actual is not None and not is_num(actual):
                        bad("branches[%s].%s" % (brid, rfield), actual, "null or number",
                            "nullable field must be null or number")
                    continue
                ok, diff = numbers_match(actual, expected)
                if not ok:
                    bad("branches[%s].%s" % (brid, rfield), actual, expected,
                        "branch %s.%s exceeds 1e-4 tolerance vs baseline %s"
                        % (brid, rfield, bfield), diff)
            # branch active loss self-consistency: pFrom + pTo == baseline lossPMw
            pf, pt = br.get("pFromMw"), br.get("pToMw")
            exp_loss_p = base.get("lossPMw")
            if is_num(pf) and is_num(pt) and exp_loss_p is not None:
                computed = float(pf) + float(pt)
                ok, diff = numbers_match(computed, exp_loss_p)
                if not ok:
                    bad("branches[%s].lossPMw" % brid, computed, exp_loss_p,
                        "branch loss pFromMw+pToMw exceeds 1e-4 tolerance vs baseline lossPMw", diff)
            lp = br.get("loadingPercent")
            if "loadingPercent" in br:
                if lp is None:
                    if mode == "AC":
                        bad("branches[%s].loadingPercent" % brid, None, "number >= 0",
                            "AC loadingPercent must not be null")
                elif not is_num(lp):
                    bad("branches[%s].loadingPercent" % brid, lp, "number",
                        "loadingPercent must be number or null")
                elif float(lp) < 0:
                    bad("branches[%s].loadingPercent" % brid, lp, ">= 0",
                        "loadingPercent must be non-negative")
                elif base.get("loadingPercent") is not None:
                    ok, diff = numbers_match(lp, base.get("loadingPercent"))
                    if not ok:
                        bad("branches[%s].loadingPercent" % brid, lp, base.get("loadingPercent"),
                            "loadingPercent exceeds 1e-4 tolerance", diff)
            for rf, bf in (("fromBusId", "bus1"), ("toBusId", "bus2")):
                if rf in br and base.get(bf) is not None and br.get(rf) != base.get(bf):
                    bad("branches[%s].%s" % (brid, rf), br.get(rf), base.get(bf),
                        "%s must equal baseline %s" % (rf, bf))

    return mismatches


def cmd_compare(args):
    if not args.compare_result or not args.baseline:
        print("ERROR: --compare-result and --baseline are required", file=sys.stderr)
        return 2
    try:
        result = load_json(args.compare_result)
    except Exception as exc:  # noqa: BLE001
        print("ERROR: cannot read result JSON %s: %s" % (args.compare_result, exc), file=sys.stderr)
        return 2
    try:
        baseline = load_json(args.baseline)
    except Exception as exc:  # noqa: BLE001
        print("ERROR: cannot read baseline JSON %s: %s" % (args.baseline, exc), file=sys.stderr)
        return 2

    case_code = args.case or baseline.get("caseCode")
    mode = args.mode or baseline.get("analysis")
    mismatches = compare_result(
        result, baseline, case_code, mode,
        max_iterations=args.max_iterations,
        trace_id=args.trace_id or "",
        result_path=args.result_path or args.compare_result,
    )
    if mismatches:
        print("COMPARE_FAIL case=%s mode=%s mismatches=%d traceId=%s resultPath=%s"
              % (case_code, mode, len(mismatches), args.trace_id or "<none>",
                 args.result_path or args.compare_result))
        return 1
    lf = result.get("loadFlow", {})
    print("COMPARE_PASS case=%s mode=%s buses=%d branches=%d totalLossMw=%s traceId=%s resultPath=%s"
          % (case_code, mode, len(lf.get("buses") or []), len(lf.get("branches") or []),
             fmt_num((lf.get("summary") or {}).get("totalLossMw")),
             args.trace_id or "<none>", args.result_path or args.compare_result))
    return 0


# ---------------------------------------------------------------------------
# endpoint payload checkers
# ---------------------------------------------------------------------------
def cmd_check_builtin(args):
    rep = Report()
    doc = load_json(args.check_builtin)
    manifest = load_json(args.manifest)
    cases = doc if isinstance(doc, list) else (doc.get("items") if isinstance(doc, dict) else None)
    if not isinstance(cases, list):
        rep.fail("builtin: response is not an array of BuiltInCaseDescriptor")
        return 1
    rep.check(len(cases) == 3, "builtin: exactly 3 BuiltInCaseDescriptor entries",
              "builtin: expected 3 entries, got %d" % len(cases))
    by_code = {c.get("caseCode"): c for c in cases if isinstance(c, dict)}
    rep.check(set(by_code) == {"IEEE_14", "IEEE_30", "IEEE_118"},
              "builtin: caseCodes == {IEEE_14, IEEE_30, IEEE_118}",
              "builtin: unexpected caseCodes %s" % sorted(by_code))
    for code, (bc, brc, gc) in FROZEN_COUNTS.items():
        c = by_code.get(code)
        if not c:
            rep.fail("builtin: %s missing" % code)
            continue
        counts = (c.get("busCount"), c.get("branchCount"), c.get("generatorCount"))
        rep.check(counts == (bc, brc, gc),
                  "builtin: %s topology counts %d/%d/%d exact" % (code, bc, brc, gc),
                  "builtin: %s topology counts %s != %d/%d/%d" % (code, counts, bc, brc, gc))
        rep.check(c.get("format") == "XIIDM", "builtin: %s format=XIIDM" % code,
                  "builtin: %s format=%r != XIIDM" % (code, c.get("format")))
        sha = c.get("sha256")
        rep.check(isinstance(sha, str) and SHA256_RE.match(sha) is not None,
                  "builtin: %s sha256 is 64-char lowercase hex" % code,
                  "builtin: %s sha256 invalid: %r" % (code, sha))
        size = c.get("sizeBytes")
        rep.check(is_int(size) and 1 <= size <= 20971520,
                  "builtin: %s sizeBytes=%s within [1,20971520]" % (code, size),
                  "builtin: %s sizeBytes invalid: %r" % (code, size))
    print("CHECK_BUILTIN %s checks=%d failures=%d" %
          ("PASS" if rep.failed == 0 else "FAIL", rep.passed + rep.failed, rep.failed))
    return 0 if rep.failed == 0 else 1


def cmd_check_model(args):
    rep = Report()
    doc = load_json(args.check_model)
    manifest = load_json(args.manifest)
    case_code = args.case or doc.get("builtInCase")
    rep.check(doc.get("sourceType") == "BUILT_IN",
              "model: sourceType=BUILT_IN", "model: sourceType=%r != BUILT_IN" % doc.get("sourceType"))
    rep.check(doc.get("builtInCase") == case_code,
              "model: builtInCase=%s" % case_code,
              "model: builtInCase=%r != %s" % (doc.get("builtInCase"), case_code))
    rep.check(doc.get("format") == "XIIDM",
              "model: format=XIIDM", "model: format=%r != XIIDM" % doc.get("format"))
    rep.check(doc.get("deleted") is False,
              "model: deleted=false", "model: deleted=%r != false" % doc.get("deleted"))
    tid, mid = doc.get("tenantId"), doc.get("id")
    expected_key = "simulation/models/%s/%s/model.xiidm" % (tid, mid)
    rep.check(doc.get("objectKey") == expected_key,
              "model: objectKey=%s" % expected_key,
              "model: objectKey=%r != %s" % (doc.get("objectKey"), expected_key))
    frozen = FROZEN_COUNTS.get(case_code)
    if frozen:
        counts = (doc.get("busCount"), doc.get("branchCount"), doc.get("generatorCount"))
        rep.check(counts == frozen,
                  "model: %s counts %s match frozen" % (case_code, counts),
                  "model: %s counts %s != frozen %s" % (case_code, counts, frozen))
    sha = doc.get("sha256")
    rep.check(isinstance(sha, str) and SHA256_RE.match(sha) is not None,
              "model: sha256 format valid",
              "model: sha256 invalid: %r" % (sha,))
    print("CHECK_MODEL %s checks=%d failures=%d" %
          ("PASS" if rep.failed == 0 else "FAIL", rep.passed + rep.failed, rep.failed))
    return 0 if rep.failed == 0 else 1


def cmd_check_engine(args):
    rep = Report()
    doc = load_json(args.check_engine)
    for key, expected in EXPECTED_ENGINE.items():
        rep.check(doc.get(key) == expected, "engine: %s=%s" % (key, expected),
                  "engine: %s=%r != %s" % (key, doc.get(key), expected))
    if "serviceVersion" in doc:
        rep.check(doc.get("serviceVersion") == "4.4.2",
                  "engine: serviceVersion=4.4.2",
                  "engine: serviceVersion=%r != 4.4.2" % doc.get("serviceVersion"))
    fmts = doc.get("supportedFormats") or []
    rep.check("XIIDM" in fmts, "engine: supportedFormats contains XIIDM",
              "engine: supportedFormats=%r lacks XIIDM" % (fmts,))
    features = doc.get("features") or {}
    rep.check(set(features) == set(EXPECTED_FEATURES),
              "engine: features has exactly 5 frozen boolean keys",
              "engine: features keys %s != %s" % (sorted(features), sorted(EXPECTED_FEATURES)))
    for k, v in EXPECTED_FEATURES.items():
        rep.check(features.get(k) is v, "engine: features.%s=%s" % (k, str(v).lower()),
                  "engine: features.%s=%r != %s" % (k, features.get(k), str(v).lower()))
    print("CHECK_ENGINE %s checks=%d failures=%d" %
          ("PASS" if rep.failed == 0 else "FAIL", rep.passed + rep.failed, rep.failed))
    return 0 if rep.failed == 0 else 1


def cmd_check_task_engine(args):
    rep = Report()
    doc = load_json(args.check_task_engine)
    status = doc.get("status")
    rep.check(status in ("SUCCEEDED", "FAILED"),
              "task-engine: terminal status=%s" % status,
              "task-engine: status=%r is not terminal" % (status,))
    engine = doc.get("engine")
    if not isinstance(engine, dict) and isinstance(doc.get("result"), dict):
        engine = doc["result"].get("engine")
    if not isinstance(engine, dict):
        rep.fail("task-engine: engine object missing on terminal task")
    else:
        for key, expected in EXPECTED_ENGINE.items():
            rep.check(engine.get(key) == expected, "task-engine: %s=%s" % (key, expected),
                      "task-engine: %s=%r != %s" % (key, engine.get(key), expected))
    print("CHECK_TASK_ENGINE %s checks=%d failures=%d" %
          ("PASS" if rep.failed == 0 else "FAIL", rep.passed + rep.failed, rep.failed))
    return 0 if rep.failed == 0 else 1


def cmd_check_health(args):
    rep = Report()
    raw = open(args.check_health, "r", encoding="utf-8", errors="replace").read()
    try:
        doc = json.loads(raw)
    except Exception as exc:  # noqa: BLE001
        rep.fail("health: response is not valid JSON: %s" % exc)
        print("CHECK_HEALTH FAIL checks=%d failures=%d" % (rep.passed + rep.failed, rep.failed))
        return 1
    rep.check(doc.get("status") == "UP", "health: status=UP",
              "health: status=%r != UP" % doc.get("status"))
    rep.check("klu" in raw.lower(),
              "health: KLU native self-check indicator present",
              "health: payload lacks KLU self-check indicator")
    rep.check("UnsatisfiedLinkError" not in raw,
              "health: no UnsatisfiedLinkError",
              "health: UnsatisfiedLinkError present in health payload")
    print("CHECK_HEALTH %s checks=%d failures=%d" %
          ("PASS" if rep.failed == 0 else "FAIL", rep.passed + rep.failed, rep.failed))
    return 0 if rep.failed == 0 else 1


def cmd_check_nonconvergence(args):
    rep = Report()
    doc = load_json(args.check_nonconvergence)
    rep.check(doc.get("status") == "FAILED", "nonconvergence: status=FAILED",
              "nonconvergence: status=%r != FAILED" % doc.get("status"))
    rep.check(doc.get("progressPercent") == 100,
              "nonconvergence: progressPercent=100",
              "nonconvergence: progressPercent=%r != 100" % doc.get("progressPercent"))
    rep.check(doc.get("result") is None, "nonconvergence: result=null",
              "nonconvergence: result must be null")
    err = doc.get("error") or {}
    rep.check(err.get("code") == "SIM-422-001",
              "nonconvergence: error.code=SIM-422-001",
              "nonconvergence: error.code=%r != SIM-422-001" % err.get("code"))
    rep.check(err.get("reason") == "MAX_ITERATION_REACHED",
              "nonconvergence: error.reason=MAX_ITERATION_REACHED",
              "nonconvergence: error.reason=%r != MAX_ITERATION_REACHED" % err.get("reason"))
    rep.check(err.get("retryable") is False,
              "nonconvergence: error.retryable=false",
              "nonconvergence: error.retryable=%r != false" % err.get("retryable"))
    if args.result_http_code is not None:
        rep.check(str(args.result_http_code) == "409",
                  "nonconvergence: GET /result returns 409",
                  "nonconvergence: GET /result returned %s != 409" % args.result_http_code)
    if args.result_error:
        body = load_json(args.result_error)
        rep.check(body.get("simulationErrorCode") == "SIM-409-001",
                  "nonconvergence: result error simulationErrorCode=SIM-409-001",
                  "nonconvergence: result error simulationErrorCode=%r != SIM-409-001"
                  % body.get("simulationErrorCode"))
    print("CHECK_NONCONVERGENCE %s checks=%d failures=%d" %
          ("PASS" if rep.failed == 0 else "FAIL", rep.passed + rep.failed, rep.failed))
    return 0 if rep.failed == 0 else 1


# ---------------------------------------------------------------------------
# C-6 evidence format self-test (offline, real execution)
# ---------------------------------------------------------------------------
def cmd_self_test_evidence(args):
    ieee_dir = args.ieee_dir or DEFAULT_IEEE_DIR
    baseline = load_json(os.path.join(ieee_dir, "ieee14-ac-baseline.json"))
    buses = sorted(
        [
            {
                "busId": b["id"],
                "nominalKv": b.get("nominalVKv"),
                "voltageKv": b.get("vKv"),
                "voltagePu": b.get("vPu"),
                "angleDeg": b.get("angleDeg"),
            }
            for b in baseline["buses"]
        ],
        key=lambda x: x["busId"],
    )
    branches = sorted(
        [
            {
                "branchId": br["id"],
                "fromBusId": br["bus1"],
                "toBusId": br["bus2"],
                "pFromMw": br["p1Mw"],
                "qFromMvar": br["q1Mvar"],
                "pToMw": br["p2Mw"],
                "qToMvar": br["q2Mvar"],
                "loadingPercent": 1.0,
            }
            for br in baseline["branches"]
        ],
        key=lambda x: x["branchId"],
    )
    result = {
        "schemaVersion": "1.0",
        "taskId": "00000000-0000-4000-8000-000000000000",
        "taskType": "LOAD_FLOW",
        "modelId": "11111111-1111-4111-8111-111111111111",
        "modelSha256": "0" * 64,
        "generatedAt": "2026-12-23T00:00:00Z",
        "engine": dict(EXPECTED_ENGINE),
        "loadFlow": {
            "mode": "AC",
            "converged": True,
            "iterationCount": 3,
            "summary": {
                "totalGenerationMw": 272.393272,
                "totalLoadMw": 259.0,
                "totalLossMw": 13.393272,
                "busCount": 14,
                "branchCount": 20,
            },
            "buses": buses,
            "branches": branches,
        },
        "securityAnalysis": None,
        "violations": [],
        "diagram": None,
    }
    # Perturb one bus voltage beyond 1e-4 tolerance to trigger evidence output.
    result["loadFlow"]["buses"][0]["voltagePu"] = float(result["loadFlow"]["buses"][0]["voltagePu"]) + 0.01
    tmpdir = tempfile.mkdtemp(prefix="regb-selftest-")
    rpath = os.path.join(tmpdir, "perturbed-result.json")
    with open(rpath, "w", encoding="utf-8") as fh:
        json.dump(result, fh, indent=2)

    mismatch = compare_result(
        result, baseline, "IEEE_14", "AC", 30,
        trace_id="SELFTEST-REGB-C6", result_path=rpath,
    )
    keys = ("actual=", "expected=", "diff=", "traceId=SELFTEST-REGB-C6", "resultPath=" + rpath)
    all_present = bool(mismatch) and all(
        all(k in mismatch_line(m["path"], m["actual"], m["expected"], m["diff"],
                               "SELFTEST-REGB-C6", rpath) for k in keys)
        for m in mismatch
    )
    rep = Report()
    rep.check(bool(mismatch), "c6-selftest: perturbed result produced >=1 mismatch",
              "c6-selftest: perturbation was not detected")
    rep.check(all_present, "c6-selftest: evidence contains actual/expected/diff/traceId/resultPath",
              "c6-selftest: evidence line missing required fields")
    print("SELF_TEST_EVIDENCE %s mismatchLines=%d" %
          ("PASS" if rep.failed == 0 else "FAIL", len(mismatch)))
    return 0 if rep.failed == 0 else 1


# ---------------------------------------------------------------------------
def build_parser():
    p = argparse.ArgumentParser(description="PowSyBl regression comparator (tester-reg-b)")
    g = p.add_mutually_exclusive_group(required=True)
    g.add_argument("--verify-manifest", nargs="?", const="", default=None,
                   help="verify frozen ieee/ directory (optionally pass dir)")
    g.add_argument("--compare-result", help="SimulationResult JSON returned by API")
    g.add_argument("--check-builtin", help="GET /api/simulation/models/built-in JSON")
    g.add_argument("--check-model", help="POST instantiate / GET model JSON")
    g.add_argument("--check-engine", help="GET /internal/simulation/v1/engine JSON")
    g.add_argument("--check-task-engine", help="terminal task JSON")
    g.add_argument("--check-health", help="GET /actuator/health JSON")
    g.add_argument("--check-nonconvergence", help="terminal FAILED task JSON (maxIterations=1)")
    g.add_argument("--self-test-evidence", action="store_true",
                   help="C-6 offline evidence format self-test")

    p.add_argument("--baseline")
    p.add_argument("--case")
    p.add_argument("--mode", choices=["AC", "DC"])
    p.add_argument("--max-iterations", type=int, default=30)
    p.add_argument("--trace-id", default="")
    p.add_argument("--result-path", default="")
    p.add_argument("--manifest", default=os.path.join(DEFAULT_IEEE_DIR, "manifest.json"))
    p.add_argument("--ieee-dir", default=DEFAULT_IEEE_DIR)
    p.add_argument("--result-error", default="")
    p.add_argument("--result-http-code", default=None)
    return p


def main(argv=None):
    args = build_parser().parse_args(argv)
    if args.verify_manifest is not None:
        ieee_dir = args.verify_manifest or args.ieee_dir or DEFAULT_IEEE_DIR
        return cmd_verify_manifest(ieee_dir, args.manifest if args.manifest != os.path.join(DEFAULT_IEEE_DIR, "manifest.json") else None)
    if args.compare_result:
        return cmd_compare(args)
    if args.check_builtin:
        return cmd_check_builtin(args)
    if args.check_model:
        return cmd_check_model(args)
    if args.check_engine:
        return cmd_check_engine(args)
    if args.check_task_engine:
        return cmd_check_task_engine(args)
    if args.check_health:
        return cmd_check_health(args)
    if args.check_nonconvergence:
        return cmd_check_nonconvergence(args)
    if args.self_test_evidence:
        return cmd_self_test_evidence(args)
    return 2


if __name__ == "__main__":
    sys.exit(main())

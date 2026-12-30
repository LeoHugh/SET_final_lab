#!/usr/bin/env python3
"""Host-side post-turn guardrail and telemetry collector for Hermes agent runs.

Verifies:
  1. Active Git branch is not `main` (unless --allow-main is set).
  2. Every modified/untracked file in working tree obeys AGENTS.md §2 write
     boundaries for the specified role (and forbids `src/test/` under deliverable).
  3. Static CI checks pass (contracts.sh, scripts.sh, naming.sh, ec1 --fixtures-only).
  4. Extracts latest Hermes session token/cost usage from Docker volume
     `hermes-exp01-data-v2` and appends an auditable entry to
     `reports/<sprint>/metrics.json` (unless --no-metrics is set).
"""
from __future__ import annotations

import argparse
import datetime
import json
import os
import re
import shutil
import subprocess
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
VOLUME = "hermes-exp01-data-v2"

ROLE_ALLOWED_PREFIXES = {
    "ba": ("docs/02-requirements/",),
    "dev": ("deliverable/",),
    "tester-int": ("tests/qa-suite/integration/",),
    "tester-reg-a": ("tests/qa-suite/regression-sconnect/", "tests/qa-suite/ec1/"),
    "tester-reg-b": ("tests/qa-suite/regression-powsybl/",),
    "scrum-master": ("reports/", "docs/04-baseline/"),
}

ROLE_FORBIDDEN_PREFIXES = {
    "dev": ("deliverable/connectivity/",),
}

SRC_TEST_RE = re.compile(r"^deliverable/[^/]+/src/(.*/)?src/test/")
TC_ROW_RE = re.compile(r"^\|\s*(TC-[A-Z0-9]+-\d+)\s*\|")
TC_ROW_STATUS_POLLUTION_RE = re.compile(r"(待红灯|待执行|已通过|未通过|已执行)")
TC_HEADER_STATUS_POLLUTION_RE = re.compile(
    r"(执行状态统一为|状态一律为.{0,12}(待红灯|待执行)|全部为.{0,8}(待红灯|待执行)|一律标.{0,8}(待红灯|待执行)|尚未.{0,10}运行中.{0,12}执行)"
)


def check_test_case_library_purity() -> list[str]:
    """Enforce 1:N separation: static test-case libraries MUST NOT carry transient execution statuses."""
    violations: list[str] = []
    qa_root = os.path.join(ROOT, "tests", "qa-suite")
    if not os.path.isdir(qa_root):
        return violations
    for dirpath, _, filenames in os.walk(qa_root):
        for fn in sorted(filenames):
            if not (fn.startswith("test-cases-") and fn.endswith(".md")):
                continue
            full = os.path.join(dirpath, fn)
            rel = os.path.relpath(full, ROOT).replace("\\", "/")
            try:
                with open(full, encoding="utf-8", errors="replace") as fh:
                    lines = fh.read().splitlines()
            except OSError:
                continue
            for idx, line in enumerate(lines, 1):
                if TC_ROW_RE.match(line):
                    cols = [c.strip() for c in line.strip().strip("|").split("|")]
                    if len(cols) >= 3 and TC_ROW_STATUS_POLLUTION_RE.search(cols[2]):
                        violations.append(
                            f"1:N violation in {rel}:{idx} ({cols[0]}): execution status found in static TC library col 3 -> {cols[2]!r}"
                        )
                elif TC_HEADER_STATUS_POLLUTION_RE.search(line):
                    violations.append(
                        f"1:N violation in {rel}:{idx}: transient execution-status declaration found in static TC library"
                    )
    return violations


def find_bash() -> str:
    for cand in [
        r"C:\Program Files\Git\bin\bash.exe",
        os.path.join(os.path.dirname(shutil.which("git") or ""), "..", "bin", "bash.exe") if os.name == "nt" else None,
        shutil.which("bash"),
    ]:
        if cand and os.path.isfile(cand):
            return cand
    raise RuntimeError("bash not found on PATH or Git for Windows")


def git_changed_files() -> list[str]:
    p = subprocess.run(
        ["git", "-c", "core.quotepath=false", "status", "--porcelain", "-uall"],
        cwd=ROOT,
        text=True,
        capture_output=True,
        check=True,
        encoding="utf-8",
        errors="replace",
    )
    files: list[str] = []
    for raw in p.stdout.splitlines():
        if len(raw) < 4:
            continue
        path = raw[3:].strip()
        if " -> " in path:
            path = path.split(" -> ", 1)[1].strip()
        path = path.strip('"').replace("\\", "/")
        files.append(path)
    return files


def check_role_boundaries(role: str, files: list[str], ignore_metrics_path: str | None) -> list[str]:
    violations: list[str] = []
    allowed = ROLE_ALLOWED_PREFIXES[role]
    forbidden = ROLE_FORBIDDEN_PREFIXES.get(role, ())
    for f in files:
        if ignore_metrics_path and f == ignore_metrics_path:
            continue
        if not any(f.startswith(pref) for pref in allowed):
            violations.append(f"outside allowed write scope for {role}: {f}")
            continue
        if any(f.startswith(pref) for pref in forbidden):
            violations.append(f"forbidden path for {role}: {f}")
        if role == "dev" and SRC_TEST_RE.match(f):
            violations.append(f"forbidden src/test/ directory (use deliverable/<module>/test/): {f}")
    return violations


def run_static_ci() -> tuple[bool, list[dict]]:
    bash = find_bash()
    env = os.environ.copy()
    env["PATH"] = os.path.dirname(sys.executable) + os.pathsep + env.get("PATH", "")
    checks = [
        ("contracts.sh", [bash, "script/check/contracts.sh"]),
        ("scripts.sh", [bash, "script/check/scripts.sh"]),
        ("naming.sh", [bash, "script/check/naming.sh"]),
        ("ec1-fixtures", [bash, "tests/qa-suite/ec1/smoke.sh", "--fixtures-only"]),
    ]
    results = []
    all_ok = True
    for name, cmd in checks:
        p = subprocess.run(cmd, cwd=ROOT, text=True, capture_output=True, env=env, encoding="utf-8", errors="replace")
        ok = p.returncode == 0
        results.append({"check": name, "exit_code": p.returncode, "passed": ok})
        tag = "[ok]  " if ok else "[FAIL]"
        print(f"  {tag} {name} (exit={p.returncode})")
        if not ok:
            all_ok = False
            if p.stdout:
                print(p.stdout.strip())
            if p.stderr:
                print(p.stderr.strip(), file=sys.stderr)
    return all_ok, results


def fetch_latest_hermes_usage(role: str) -> dict | None:
    py_snippet = f"""
import json, os, sqlite3
db = "/opt/data/profiles/{role}/state.db"
if not os.path.exists(db):
    print("null")
else:
    con = sqlite3.connect(f"file:{{db}}?mode=ro&immutable=1", uri=True)
    cur = con.cursor()
    row = cur.execute(
        "SELECT session_id, model, api_call_count, input_tokens, output_tokens, "
        "cache_read_tokens, reasoning_tokens, estimated_cost_usd, cost_status, first_seen, last_seen "
        "FROM session_model_usage ORDER BY rowid DESC LIMIT 1"
    ).fetchone()
    if not row:
        print("null")
    else:
        keys = ["session_id", "model", "api_call_count", "input_tokens", "output_tokens",
                "cache_read_tokens", "reasoning_tokens", "estimated_cost_usd", "cost_status",
                "first_seen", "last_seen"]
        print(json.dumps(dict(zip(keys, row))))
"""
    p = subprocess.run(
        [
            "docker", "run", "--rm",
            "--mount", f"type=volume,source={VOLUME},target=/opt/data,readonly",
            "--entrypoint", "python3", "hermes-agent:exp01", "-c", py_snippet,
        ],
        text=True,
        capture_output=True,
        encoding="utf-8",
        errors="replace",
    )
    if p.returncode != 0:
        return None
    try:
        return json.loads(p.stdout.strip())
    except Exception:
        return None


def record_metrics(sprint: str, entry: dict) -> str:
    rel = f"reports/{sprint}/metrics.json"
    full = os.path.join(ROOT, rel)
    os.makedirs(os.path.dirname(full), exist_ok=True)
    if os.path.isfile(full):
        with open(full, encoding="utf-8") as fh:
            data = json.load(fh)
    else:
        data = {"sprint": sprint, "turns": []}
    turns = data.setdefault("turns", [])
    sid = (entry.get("usage") or {}).get("session_id")
    # Avoid duplicate entry for the same session_id + label
    turns = [t for t in turns if not (sid and (t.get("usage") or {}).get("session_id") == sid and t.get("label") == entry.get("label"))]
    turns.append(entry)
    data["turns"] = turns
    with open(full, "w", encoding="utf-8", newline="\n") as fh:
        json.dump(data, fh, indent=2, ensure_ascii=False)
        fh.write("\n")
    return rel


def main() -> int:
    parser = argparse.ArgumentParser(description="Post-turn guardrail check for Hermes agent")
    parser.add_argument("--role", required=True, choices=sorted(ROLE_ALLOWED_PREFIXES.keys()))
    parser.add_argument("--sprint", default="sprint1")
    parser.add_argument("--label", default="turn")
    parser.add_argument("--allow-main", action="store_true")
    parser.add_argument("--no-metrics", action="store_true")
    parser.add_argument("--skip-ci", action="store_true")
    args = parser.parse_args()

    failures = 0
    branch = subprocess.check_output(
        ["git", "symbolic-ref", "--short", "HEAD"], cwd=ROOT, text=True
    ).strip()

    print(f"== Turn Guard: role={args.role}, branch={branch}, label={args.label}")
    if branch == "main" and not args.allow_main:
        print("  [FAIL] active branch is 'main' (must develop on feature/<id>)")
        failures += 1
    else:
        print(f"  [ok]   branch check ({branch})")

    metrics_rel = f"reports/{args.sprint}/metrics.json"
    changed = git_changed_files()
    violations = check_role_boundaries(args.role, changed, metrics_rel)
    if violations:
        for v in violations:
            print(f"  [FAIL] {v}")
        failures += len(violations)
    else:
        print(f"  [ok]   write boundary clean ({len(changed)} changed/untracked file(s) checked)")

    purity_violations = check_test_case_library_purity()
    if purity_violations:
        for pv in purity_violations[:20]:
            print(f"  [FAIL] {pv}")
        if len(purity_violations) > 20:
            print(f"  [FAIL] ... and {len(purity_violations) - 20} more 1:N violation(s)")
        failures += len(purity_violations)
    else:
        print("  [ok]   1:N test-case library purity clean (0 execution statuses in static TC files)")

    ci_ok = True
    ci_results: list[dict] = []
    if not args.skip_ci:
        print("== Static CI checks")
        ci_ok, ci_results = run_static_ci()
        if not ci_ok:
            failures += 1

    usage = None
    if not args.no_metrics:
        print("== Hermes usage telemetry")
        usage = fetch_latest_hermes_usage(args.role)
        if usage:
            print(
                f"  [ok]   session={usage['session_id'][:18]}... calls={usage['api_call_count']} "
                f"in={usage['input_tokens']} out={usage['output_tokens']} "
                f"cache={usage['cache_read_tokens']} est_usd={usage['estimated_cost_usd']:.6f}"
            )
        else:
            print(f"  [warn] no state.db usage found for profile '{args.role}'")

        entry = {
            "recorded_at_utc": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
            "role": args.role,
            "label": args.label,
            "branch": branch,
            "changed_files": changed,
            "boundary_ok": len(violations) == 0,
            "ci_ok": ci_ok,
            "ci_results": ci_results,
            "usage": usage,
        }
        saved = record_metrics(args.sprint, entry)
        print(f"  [ok]   metrics recorded -> {saved}")

    print()
    if failures:
        print(f"xcheck-turn: FAILED ({failures} violation(s))")
        return 1
    print("xcheck-turn: PASSED")
    return 0


if __name__ == "__main__":
    sys.exit(main())

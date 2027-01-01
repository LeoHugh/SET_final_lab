"""Reproduce Sprint 1 archival inconsistencies without rewriting historical runs."""
from collections import Counter
import csv
import json
from pathlib import Path


def main():
    root = Path(__file__).resolve().parents[2]
    run = root / "reports/sprint1/test-runs/run-4.4.2-final.md"
    stage = root / "reports/sprint1/Sprint1_阶段报告.md"
    rows = []
    for line in run.read_text().splitlines():
        if line.startswith("| TC-"):
            rows.append([cell.strip().strip("`") for cell in line.strip("|").split("|")])
    counts = Counter(row[4] for row in rows)
    findings = []
    if counts["PASS"] == 319 and "268/308" in stage.read_text():
        findings.append("Test Run has 319 PASS / 1 FAIL, stage report says 268/308 and 40 unexecuted; scopes are not reconciled")
    for row in rows:
        if row[0] in {"TC-SIMINT-125", "TC-SIMINT-126", "TC-SIMINT-127", "TC-SIMINT-128"} and row[4] == "PASS":
            findings.append(row[0] + ": historical PASS cites aggregate report, while stage report explicitly lists missing P95/concurrency measurements")
    missing = "reports/sprint1/stage4-logs/stage4-tester-int-verified.log"
    if not (root / missing).is_file():
        findings.append("Referenced evidence absent from checkout: " + missing)
    coverage = {}
    with (root / "reports/sprint1/build-logs/slice2-jacoco.csv").open() as stream:
        jacoco = list(csv.DictReader(stream))
    for key in ("LINE", "BRANCH"):
        covered = sum(int(row[key + "_COVERED"]) for row in jacoco)
        missed = sum(int(row[key + "_MISSED"]) for row in jacoco)
        coverage[key] = {"covered": covered, "missed": missed, "percent": 100 * covered / (covered + missed)}
    print(json.dumps({"scope": "archival consistency only; not live acceptance",
                      "run_rows": len(rows), "counts": counts, "coverage": coverage,
                      "findings": findings}, ensure_ascii=False, indent=2))
    return int(bool(findings))


if __name__ == "__main__":
    raise SystemExit(main())

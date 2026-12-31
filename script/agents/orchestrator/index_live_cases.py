"""Collect per-case links from freshly captured Sprint 4 logs. No pass by absence of failure."""

from pathlib import Path
import json, re
import sys

root = Path("reports/sprint4/stage4-logs")
tracks = {"CLINT": ("integration", 7), "CLREG": ("regression-sconnect", 7), "CLSIM": ("regression-powsybl", 6)}


def collect(label):
    result = []
    for prefix, (track, size) in tracks.items():
        log = root / f"{track}-live-{label}-live.txt"
        top = root / f'{track}-topology-{label.split("-")[0]}-topology.txt'
        if not log.is_file():
            continue
        for n in range(1, size + 1):
            tc = f"TC-{prefix}-{n:04d}"
            p = top if prefix == "CLREG" and n == 1 else log
            data = p.read_text(encoding="utf8").splitlines()
            evidence = [
                (i, x.strip())
                for i, x in enumerate(data, 1)
                if tc in x
                and re.search(
                    r"\[(PASS|FAIL|BLOCKED|SKIP)\]|\] (PASS|FAIL|BLOCKED|SKIP)\b|(?:VERDICT|SUMMARY) = ", x
                )
            ]
            failed = [
                (i, x)
                for i, x in evidence
                if re.search(r"\[(FAIL|SKIP|BLOCKED)\]|\] (FAIL|SKIP|BLOCKED)\b|= (FAIL|BLOCKED|SKIP)\b", x)
            ]
            passed = [(i, x) for i, x in evidence if "PASS" in x]
            if not passed and not failed:
                raise ValueError((tc, p))
            verdict = "FAIL" if failed else "PASS"
            hits = failed if failed else passed
            result.append(
                dict(
                    tc=tc,
                    verdict=verdict,
                    log=p.as_posix(),
                    rc=int(data[0].split("rc=")[-1]),
                    lines=[i for i, x in evidence],
                    actual=[x for i, x in hits],
                    source=f"tests/qa-suite/{track}/test-cases-sprint4.md",
                )
            )
    return result


if __name__ == "__main__":
    for label in sys.argv[1:]:
        cases = collect(label)
        size = 13 if label.endswith("-n3") else 20
        if len(cases) != size:
            raise ValueError("missing data for " + label)
        print(label, len(cases), [r["tc"] for r in cases if r["verdict"] != "PASS"])
        (root / ("index-" + label + ".json")).write_text(
            json.dumps(cases, indent=2, ensure_ascii=False) + "\n", encoding="utf8", newline="\n"
        )

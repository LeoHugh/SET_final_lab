"""Measure changed executable lines against tag 4.4.4 in both Maven reports."""

import argparse
import json
from pathlib import Path
import subprocess
import re

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--output", default="reports/sprint4/build-logs/coverage-live.json")
args = parser.parse_args()


def out(*args):
    return subprocess.check_output(args, encoding="utf8").strip()


import xml.etree.ElementTree as ET

records = {}
for module, vol, root in [
    ("core", "sc4-reactor", "/src/deliverable/core/src/application"),
    ("productservices", "sc4-worker", "/src/deliverable/productservices/src"),
]:
    xml = subprocess.check_output(
        [
            "docker",
            "run",
            "--rm",
            "--network",
            "none",
            "-v",
            vol + ":/src:ro",
            "python:3.12-slim",
            "cat",
            root + "/target/site/jacoco/jacoco.xml",
        ]
    )

    tree = ET.fromstring(xml)
    files = out("git", "diff", "--name-only", "4.4.4", "--", "deliverable/" + module).splitlines()
    for path in files:
        if "/src/main/java/" not in path or not path.endswith(".java"):
            continue
        pkg, clsname = path.split("/src/main/java/")[-1].rsplit("/", 1)
        element = tree.find(f".//package[@name='{pkg}']/sourcefile[@name='{clsname}']")
        if element is None:
            raise SystemExit("No JaCoCo data for " + path)
        change = out("git", "diff", "-U0", "4.4.4", "--", path)
        changed = set()
        for a, b in re.findall(r"^@@ -[\d,]+ \+(\d+)(?:,(\d+))? @@", change, re.M):
            changed.update(range(int(a), int(a) + int(b or "1")))
        lines = {int(x.get("nr")): int(x.get("ci")) > 0 for x in element.findall("line")}
        n = [k for k in lines if k in changed]
        hit = sum(lines[k] for k in n)
        records[path] = dict(
            executableLines=len(lines),
            coveredLines=sum(lines.values()),
            changedExecutable=len(n),
            changedHit=hit,
            missed=[k for k in n if not lines[k]],
        )
        print(clsname[:-5], hit, "/", len(n), sum(lines.values()), "/", len(lines))
for name in ["core", "productservices", ""]:
    rr = [x for k, x in records.items() if ("/" + name + "/" in k or not name)]
    print(
        name,
        {
            k: sum(i[k] for i in rr)
            for k in ["changedHit", "changedExecutable", "coveredLines", "executableLines"]
        },
    )
Path(args.output).write_text(json.dumps(records, indent=2) + "\n", encoding="utf8", newline="\n")

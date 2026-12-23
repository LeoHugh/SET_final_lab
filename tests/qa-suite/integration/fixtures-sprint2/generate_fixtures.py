#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Generate Sprint 2 (4.4.3) static QA fixtures for tester-int (track A).

Location: tests/qa-suite/integration/fixtures-sprint2/
Pure Python standard library only. Deterministic output (no timestamps / random seeds).
Oversize 20MB / 20MB+1 files are NOT stored here: run-sprint2.sh generates them at
runtime under ${TMPDIR:-/tmp}/simint-s2-logs so no large binaries enter the repository.
"""
import hashlib
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))

IIDM_NS = "http://www.powsybl.org/schema/iidm/1_6"
CASE_DATE = "2026-01-01T00:00:00.000+00:00"
SENTINEL = "__SIMINT_XSS_SENTINEL__"

MANIFEST_ROLES = {}


def w(rel, data, role):
    path = os.path.join(HERE, rel)
    mode = "wb" if isinstance(data, (bytes, bytearray)) else "w"
    if mode == "wb":
        with open(path, "wb") as f:
            f.write(data)
    else:
        with open(path, "w", encoding="utf-8", newline="\n") as f:
            f.write(data)
    MANIFEST_ROLES[rel] = role


# --------------------------------------------------------------------------
# XIIDM builders
# --------------------------------------------------------------------------
def xiidm_network(net_id, substations_xml, lines_xml, extra_xml="", header_extra=""):
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        + header_extra
        + '<iidm:network xmlns:iidm="%s" id="%s" caseDate="%s" forecastDistance="0" sourceFormat="qa-sprint2">\n' % (IIDM_NS, net_id, CASE_DATE)
        + substations_xml
        + lines_xml
        + extra_xml
        + "</iidm:network>\n"
    )


def vl_xml(vl_id, buses, loads, gens):
    parts = ['    <iidm:voltageLevel id="%s" name="%s" nominalV="138.0" topologyKind="BUS_BREAKER">\n' % (vl_id, vl_id)]
    parts.append("      <iidm:busBreakerTopology>\n")
    for b in buses:
        parts.append('        <iidm:bus id="%s" name="%s"/>\n' % (b, b))
    parts.append("      </iidm:busBreakerTopology>\n")
    for lid, bus, p0, q0 in loads:
        parts.append('      <iidm:load id="%s" name="%s" loadType="UNDEFINED" p0="%.4f" q0="%.4f" bus="%s" connectableBus="%s"/>\n' % (lid, lid, p0, q0, bus, bus))
    for gid, bus, target_p, target_v in gens:
        parts.append(
            '      <iidm:generator id="%s" name="%s" energySource="OTHER" minP="0.0" maxP="200.0" '
            'voltageRegulatorOn="true" targetP="%.4f" targetV="%.4f" bus="%s" connectableBus="%s">\n'
            '        <iidm:minMaxReactiveLimits minQ="-999.0" maxQ="999.0"/>\n'
            "      </iidm:generator>\n" % (gid, gid, target_p, target_v, bus, bus)
        )
    parts.append("    </iidm:voltageLevel>\n")
    return "".join(parts)


def substation_xml(sid, vl):
    return '  <iidm:substation id="%s" name="%s">\n%s  </iidm:substation>\n' % (sid, sid, vl)


def line_xml(lid, b1, b2, vl, r="0.01", x="0.05", b="0.001"):
    return (
        '  <iidm:line id="%s" name="%s" r="%s" x="%s" g1="0.0" b1="%s" g2="0.0" b2="%s" '
        'bus1="%s" connectableBus1="%s" voltageLevelId1="%s" bus2="%s" connectableBus2="%s" voltageLevelId2="%s"/>\n'
        % (lid, lid, r, x, b, b, b1, b1, vl, b2, b2, vl)
    )


def build_sample_xiidm():
    # 4 buses, 3 loads, 1 generator, 3 lines (all IDs stable for fixture assertions)
    buses = ["B-1", "B-2", "B-3", "B-4"]
    loads = [("LOAD-1", "B-2", 10.0, 3.0), ("LOAD-2", "B-3", 12.0, 4.0), ("LOAD-3", "B-4", 8.0, 2.0)]
    gens = [("GEN-1", "B-1", 32.0, 1.02)]
    sub = substation_xml("S-1", vl_xml("VL-1", buses, loads, gens))
    lines = "".join([
        line_xml("LINE-1", "B-1", "B-2", "VL-1"),
        line_xml("LINE-2", "B-2", "B-3", "VL-1"),
        line_xml("LINE-3", "B-3", "B-4", "VL-1"),
    ])
    return xiidm_network("qa-sample-valid", sub, lines)


def build_synthetic_200_xiidm():
    """>=200 LOAD (200) and >=200 LINE/BRANCH (200 ring lines + 1 radial line)."""
    n = 200
    buses = ["B-%03d" % i for i in range(1, n + 1)] + ["B-RADIAL"]
    loads = [("LOAD-%03d" % i, "B-%03d" % i, 1.0, 0.3) for i in range(1, n + 1)]
    gens = [("GEN-%03d" % i, "B-%03d" % i, 25.0, 1.02) for i in range(1, 5)]
    sub = substation_xml("S-200", vl_xml("VL-200", buses, loads, gens))
    lines = []
    for i in range(1, n):
        lines.append(line_xml("LINE-%03d" % i, "B-%03d" % i, "B-%03d" % (i + 1), "VL-200", r="0.005", x="0.02"))
    lines.append(line_xml("LINE-%03d" % n, "B-%03d" % n, "B-001", "VL-200", r="0.005", x="0.02"))
    # Radial branch: removing it islands B-RADIAL (used by contingencies-islanding.json)
    lines.append(line_xml("LINE-RADIAL-1", "B-001", "B-RADIAL", "VL-200", r="0.004", x="0.015"))
    return xiidm_network("qa-synthetic-200", sub, "".join(lines))


# --------------------------------------------------------------------------
# IEEE CDF sample (fixed-column record layout)
# --------------------------------------------------------------------------
def build_sample_cdf():
    # Base MVA + counts (buses=4, load buses=2, generator buses=1, branches=3)
    out = []
    out.append("QA SAMPLE 4-BUS CDF (Sprint 2 fixture)")
    out.append("%8.2f%4d%4d%4d%4d%4d%4d%4d%4d%4d" % (100.00, 4, 2, 1, 3, 0, 0, 0, 0, 1))
    # bus: number, name, type, Vm, Va, Pd, Qd, Pg, Qg, baseKV, VmDesired, Qmax, Qmin, controlled bus
    bus_rows = [
        (1, "BUS 1", 3, 1.040, 0.00, 0.00, 0.00, 32.00, 0.00, 138.000, 1.040, 999.90, -999.90, 1),
        (2, "BUS 2", 2, 1.020, 0.00, 10.00, 3.00, 12.00, 0.00, 138.000, 1.020, 999.90, -999.90, 2),
        (3, "BUS 3", 1, 1.000, 0.00, 12.00, 4.00, 0.00, 0.00, 138.000, 1.000, 0.00, 0.00, 0),
        (4, "BUS 4", 1, 1.000, 0.00, 8.00, 2.00, 0.00, 0.00, 138.000, 1.000, 0.00, 0.00, 0),
    ]
    for (num, name, btype, vm, va, pd, qd, pg, qg, kv, vmd, qmax, qmin, vcb) in bus_rows:
        out.append(
            "%4d %-13s%3d%7.3f%8.2f%9.2f%9.2f%8.2f%8.2f%8.3f%7.3f%9.2f%9.2f%7d"
            % (num, name, btype, vm, va, pd, qd, pg, qg, kv, vmd, qmax, qmin, vcb)
        )
    # branch: tap bus, z bus, r, x, b, tap, shift, rateA, rateB, rateC
    branch_rows = [
        (1, 2, 0.0100, 0.0500, 0.0020, 0.0, 0.0, 100, 100, 100),
        (2, 3, 0.0100, 0.0500, 0.0020, 0.0, 0.0, 100, 100, 100),
        (3, 4, 0.0100, 0.0500, 0.0020, 0.0, 0.0, 100, 100, 100),
    ]
    for (fb, tb, r, x, b, tap, shift, ra, rb, rc) in branch_rows:
        out.append(
            "%4d%5d%10.5f%10.5f%10.5f%10.4f%10.3f%8.1f%8.1f%8.1f"
            % (fb, tb, r, x, b, tap, shift, ra, rb, rc)
        )
    out.append("END OF DATA")
    return "\n".join(out) + "\n"


# --------------------------------------------------------------------------
# MATPOWER .m sample (v2 case format)
# --------------------------------------------------------------------------
def build_sample_matpower():
    return "\n".join([
        "function mpc = sample_valid",
        "mpc.version = '2';",
        "mpc.baseMVA = 100;",
        "mpc.bus = [",
        "\t1\t3\t0\t0\t0\t0\t1\t1.040\t0\t138\t1\t1.1\t0.9;",
        "\t2\t2\t10\t3\t0\t0\t1\t1.020\t0\t138\t1\t1.1\t0.9;",
        "\t3\t1\t12\t4\t0\t0\t1\t1.000\t0\t138\t1\t1.1\t0.9;",
        "\t4\t1\t8\t2\t0\t0\t1\t1.000\t0\t138\t1\t1.1\t0.9;",
        "];",
        "mpc.gen = [",
        "\t1\t32\t0\t999\t-999\t1.040\t100\t1\t200\t0;",
        "\t2\t12\t0\t999\t-999\t1.020\t100\t1\t200\t0;",
        "];",
        "mpc.branch = [",
        "\t1\t2\t0.01\t0.05\t0.002\t100\t100\t100\t0\t0\t1\t-360\t360;",
        "\t2\t3\t0.01\t0.05\t0.002\t100\t100\t100\t0\t0\t1\t-360\t360;",
        "\t3\t4\t0.01\t0.05\t0.002\t100\t100\t100\t0\t0\t1\t-360\t360;",
        "];",
        "",
    ])


# --------------------------------------------------------------------------
# XXE / malformed payloads
# --------------------------------------------------------------------------
def build_xxe_doctype_xiidm():
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<!DOCTYPE iidm:network [\n'
        '  <!ENTITY xxe SYSTEM "file:///etc/hostname">\n'
        ']>\n'
        '<iidm:network xmlns:iidm="%s" id="qa-xxe-doctype" caseDate="%s" forecastDistance="0" sourceFormat="qa-sprint2">\n'
        '  <iidm:substation id="S-XXE" name="&xxe;">\n'
        '    <iidm:voltageLevel id="VL-XXE" name="VL-XXE" nominalV="138.0" topologyKind="BUS_BREAKER">\n'
        '      <iidm:busBreakerTopology>\n'
        '        <iidm:bus id="B-1" name="&xxe;"/>\n'
        '      </iidm:busBreakerTopology>\n'
        '      <iidm:load id="LOAD-1" name="LOAD-1" loadType="UNDEFINED" p0="10.0" q0="3.0" bus="B-1" connectableBus="B-1"/>\n'
        '    </iidm:voltageLevel>\n'
        '  </iidm:substation>\n'
        '</iidm:network>\n' % (IIDM_NS, CASE_DATE)
    )


def build_xxe_param_xiidm():
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<!DOCTYPE iidm:network [\n'
        '  <!ENTITY %% xxe SYSTEM "http://127.0.0.1:9/simint-xxe-param.dtd">\n'
        '  %%xxe;\n'
        ']>\n'
        '<iidm:network xmlns:iidm="%s" id="qa-xxe-param" caseDate="%s" forecastDistance="0" sourceFormat="qa-sprint2">\n'
        '  <iidm:substation id="S-XXE" name="xxe-param">\n'
        '    <iidm:voltageLevel id="VL-XXE" name="VL-XXE" nominalV="138.0" topologyKind="BUS_BREAKER">\n'
        '      <iidm:busBreakerTopology>\n'
        '        <iidm:bus id="B-1" name="B-1"/>\n'
        '      </iidm:busBreakerTopology>\n'
        '      <iidm:load id="LOAD-1" name="LOAD-1" loadType="UNDEFINED" p0="10.0" q0="3.0" bus="B-1" connectableBus="B-1"/>\n'
        '    </iidm:voltageLevel>\n'
        '  </iidm:substation>\n'
        '</iidm:network>\n' % (IIDM_NS, CASE_DATE)
    )


def build_xxe_xinclude_xiidm():
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<iidm:network xmlns:iidm="%s" xmlns:xi="http://www.w3.org/2001/XInclude" '
        'id="qa-xxe-xinclude" caseDate="%s" forecastDistance="0" sourceFormat="qa-sprint2">\n'
        '  <iidm:substation id="S-XXE" name="xxe-xinclude">\n'
        '    <iidm:voltageLevel id="VL-XXE" name="VL-XXE" nominalV="138.0" topologyKind="BUS_BREAKER">\n'
        '      <iidm:busBreakerTopology>\n'
        '        <iidm:bus id="B-1" name="B-1"/>\n'
        '      </iidm:busBreakerTopology>\n'
        '      <iidm:load id="LOAD-1" name="LOAD-1" loadType="UNDEFINED" p0="10.0" q0="3.0" bus="B-1" connectableBus="B-1"/>\n'
        '    </iidm:voltageLevel>\n'
        '  </iidm:substation>\n'
        '  <xi:include href="file:///etc/hostname" parse="text"/>\n'
        '</iidm:network>\n' % (IIDM_NS, CASE_DATE)
    )


def build_xxe_doctype_cdf():
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<!DOCTYPE cdf [\n'
        '  <!ENTITY xxe SYSTEM "http://127.0.0.1:9/simint-xxe-cdf">\n'
        ']>\n'
        '<cdf>&xxe;</cdf>\n'
    )


def build_malformed_xiidm():
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<iidm:network xmlns:iidm="%s" id="qa-malformed" caseDate="%s" forecastDistance="0" sourceFormat="qa-sprint2">\n'
        '  <iidm:substation id="S-1" name="truncated">\n'
        '    <iidm:voltageLevel id="VL-1" name="VL-1" nominalV="138.0" topologyKind="BUS_BREAKER">\n'
        '      <iidm:busBreakerTopology>\n'
        '        <iidm:bus id="B-1" name="B-1"/>\n' % (IIDM_NS, CASE_DATE)
    )


# --------------------------------------------------------------------------
# Malicious SVG payloads (4 classes, zero-XSS sentinel)
# --------------------------------------------------------------------------
def svg_wrap(body, attrs=""):
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" '
        'width="400" height="300" viewBox="0 0 400 300"%s>\n'
        '  <title>simint malicious svg fixture</title>\n'
        '  <rect x="10" y="10" width="120" height="40" fill="#ddeeff" stroke="#334455"/>\n'
        '  <text x="20" y="35" font-size="12">Bus-1</text>\n'
        '%s\n'
        '</svg>\n' % (attrs, body)
    )


def build_malicious_svgs():
    script = svg_wrap(
        '  <script type="text/javascript">window.%s=\'executed\';</script>\n'
        '  <text x="20" y="80" font-size="10">script payload</text>' % SENTINEL
    )
    onload = svg_wrap(
        '  <text x="20" y="80" font-size="10">onload payload</text>',
        attrs=' onload="window.%s=\'executed\'"' % SENTINEL,
    )
    js_href = svg_wrap(
        '  <a xlink:href="javascript:window.%s=\'executed\'">\n'
        '    <text x="20" y="80" font-size="10">js href payload</text>\n'
        '  </a>\n'
        '  <image x="200" y="20" width="60" height="40" href="javascript:window.%s=\'executed\'"/>' % (SENTINEL, SENTINEL)
    )
    foreign = svg_wrap(
        '  <foreignObject x="10" y="100" width="220" height="80">\n'
        '    <body xmlns="http://www.w3.org/1999/xhtml">\n'
        '      <script type="text/javascript">window.%s=\'executed\';</script>\n'
        '      <p>foreignObject payload</p>\n'
        '    </body>\n'
        '  </foreignObject>' % SENTINEL
    )
    return script, onload, js_href, foreign


# --------------------------------------------------------------------------
# JSON fixtures (parameters objects for POST /api/simulation/tasks)
# --------------------------------------------------------------------------
BASE_PARAMS = {
    "mode": "AC",
    "tolerance": 1e-6,
    "maxIterations": 30,
    "loadScale": 1.0,
    "voltageLimits": {"minPu": 0.95, "maxPu": 1.05},
    "branchLoadingLimitPercent": 100.0,
    "generateDiagram": False,
    "diagramType": "SLD",
}


def params(**over):
    d = json.loads(json.dumps(BASE_PARAMS))
    d.update(over)
    return d


def build_adjustments_valid():
    return params(adjustments=[
        {"elementType": "LOAD", "elementId": "LOAD-001", "targetPMw": 11.0, "targetQMvar": None},
        {"elementType": "GENERATOR", "elementId": "GEN-001", "targetPMw": 45.0, "targetQMvar": 10.0},
    ])


def build_adjustments_invalid():
    # Primary defect: targetPMw above frozen maximum 10000 (AC-08-1, OpenAPI maximum=10000)
    return params(adjustments=[
        {"elementType": "LOAD", "elementId": "LOAD-001", "targetPMw": 10000.1, "targetQMvar": None},
    ])


def build_contingencies_valid():
    return params(taskTypeHint="N1_SECURITY_ANALYSIS", contingencies=[
        {"contingencyId": "C-001", "elementId": "LINE-001", "elementType": "BRANCH"},
        {"contingencyId": "C-002", "elementId": "LINE-002", "elementType": "BRANCH"},
        {"contingencyId": "C-003", "elementId": "LINE-003", "elementType": "BRANCH"},
    ])


def build_contingencies_invalid():
    # Duplicate contingencyId (SIM-400-005) across two different elements
    return params(taskTypeHint="N1_SECURITY_ANALYSIS", contingencies=[
        {"contingencyId": "C-DUP", "elementId": "LINE-001", "elementType": "BRANCH"},
        {"contingencyId": "C-DUP", "elementId": "LINE-002", "elementType": "BRANCH"},
    ])


def build_contingencies_islanding():
    # Removing the radial branch LINE-RADIAL-1 islands B-RADIAL (UC-05 AF2)
    d = params(taskTypeHint="N1_SECURITY_ANALYSIS", contingencies=[
        {"contingencyId": "C-ISLAND", "elementId": "LINE-RADIAL-1", "elementType": "BRANCH"},
        {"contingencyId": "C-001", "elementId": "LINE-001", "elementType": "BRANCH"},
    ])
    return d


# --------------------------------------------------------------------------
# Main
# --------------------------------------------------------------------------
def main():
    w("sample-valid.xiidm", build_sample_xiidm(), "合法 XIIDM（4 母线 / 3 负荷 / 1 发电机 / 3 线路）")
    w("sample-valid.cdf", build_sample_cdf(), "合法 IEEE CDF（4 母线 / 3 支路）")
    w("sample-valid.m", build_sample_matpower(), "合法 MATPOWER v2 .m（4 母线 / 3 支路）")
    w("synthetic-200.xiidm", build_synthetic_200_xiidm(),
      "合成 XIIDM（200 LOAD + 200 环网 LINE + 1 径向 LINE-RADIAL-1，用于 199/200 边界与孤岛故障）")
    w("xxe-doctype.xiidm", build_xxe_doctype_xiidm(), "XXE：DOCTYPE 外部实体（file:///etc/hostname）")
    w("xxe-param.xiidm", build_xxe_param_xiidm(), "XXE：参数实体（http://127.0.0.1:9/simint-xxe-param.dtd）")
    w("xxe-xinclude.xiidm", build_xxe_xinclude_xiidm(), "XXE：XInclude（file:///etc/hostname）")
    w("xxe-doctype.cdf", build_xxe_doctype_cdf(), "XXE：CDF 载荷 DOCTYPE 外部实体")
    w("malformed.xiidm", build_malformed_xiidm(), "畸形/截断 XIIDM（解析失败，期望 SIM-400-003）")
    w("empty.xiidm", b"", "0 字节文件（期望 SIM-400-003）")
    script, onload, js_href, foreign = build_malicious_svgs()
    w("malicious-svg-script.svg", script, "恶意 SVG：<script> 注入（哨兵 __SIMINT_XSS_SENTINEL__）")
    w("malicious-svg-onload.svg", onload, "恶意 SVG：onload 事件属性注入")
    w("malicious-svg-js-href.svg", js_href, "恶意 SVG：javascript: href 注入")
    w("malicious-svg-foreignobject.svg", foreign, "恶意 SVG：foreignObject 内嵌脚本注入")
    w("adjustments-valid.json", json.dumps(build_adjustments_valid(), ensure_ascii=False, indent=2) + "\n",
      "adjustments 正样例（1 LOAD + 1 GENERATOR，targetQMvar=null 与数值）")
    w("adjustments-invalid.json", json.dumps(build_adjustments_invalid(), ensure_ascii=False, indent=2) + "\n",
      "adjustments 负样例（targetPMw=10000.1 超出 [-10000,10000]，期望 SIM-400-001）")
    w("contingencies-valid.json", json.dumps(build_contingencies_valid(), ensure_ascii=False, indent=2) + "\n",
      "N-1 合法故障集（3 条 BRANCH：LINE-001..003）")
    w("contingencies-invalid.json", json.dumps(build_contingencies_invalid(), ensure_ascii=False, indent=2) + "\n",
      "N-1 非法故障集（重复 contingencyId，期望 SIM-400-005）")
    w("contingencies-islanding.json", json.dumps(build_contingencies_islanding(), ensure_ascii=False, indent=2) + "\n",
      "N-1 孤岛故障集（LINE-RADIAL-1 + LINE-001，期望 ISLANDED 标注不中断扫描）")

    files = []
    for rel in sorted(MANIFEST_ROLES):
        path = os.path.join(HERE, rel)
        data = open(path, "rb").read()
        files.append({
            "file": rel,
            "role": MANIFEST_ROLES[rel],
            "sizeBytes": len(data),
            "sha256": hashlib.sha256(data).hexdigest(),
        })
    manifest = {
        "fixtureSet": "sprint2-4.4.3",
        "generatedBy": "generate_fixtures.py (deterministic, stdlib only)",
        "note": "20MB / 20MB+1 oversize files are generated at runtime by run-sprint2.sh under ${TMPDIR:-/tmp}/simint-s2-logs, not committed.",
        "files": files,
    }
    with open(os.path.join(HERE, "manifest.json"), "w", encoding="utf-8", newline="\n") as f:
        f.write(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n")

    for item in files:
        print("%-32s %9d  %s" % (item["file"], item["sizeBytes"], item["sha256"][:16]))
    print("manifest.json written (%d fixture files)" % len(files))
    return 0


if __name__ == "__main__":
    sys.exit(main())

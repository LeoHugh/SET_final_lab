#!/usr/bin/env python3
"""Minimal standalone verification for gateway 502/504 -> 503 JSON mapping.

Checks the committed nginx.conf without requiring nginx, docker, or network.
"""
import json
import re
import sys
from pathlib import Path


def extract_block(src: str, header: str) -> str:
    idx = src.find(header)
    if idx < 0:
        raise AssertionError(f"missing block: {header}")
    if src.find(header, idx + 1) >= 0:
        raise AssertionError(f"duplicate block: {header}")
    brace = src.find("{", idx + len(header))
    if brace < 0:
        raise AssertionError(f"missing '{{' for block: {header}")
    depth = 0
    for pos in range(brace, len(src)):
        if src[pos] == "{":
            depth += 1
        elif src[pos] == "}":
            depth -= 1
            if depth == 0:
                return src[brace + 1:pos]
    raise AssertionError(f"unbalanced block: {header}")


def main() -> int:
    conf = Path(__file__).resolve().parent.parent / "config" / "cluster" / "nginx.conf"
    src = conf.read_text(encoding="utf-8")
    normalized = " ".join(src.split())

    for header in ("location = /api", "location /api/"):
        block = extract_block(src, header)
        directive = "error_page 502 504 =503 @api_upstream_unavailable;"
        assert directive in block, f"{header}: missing {directive}"

    named = extract_block(src, "location @api_upstream_unavailable")
    assert "default_type application/json;" in named, "named location must emit JSON"
    m = re.search(r"return\s+503\s+'([^']+)'\s*;", named)
    assert m, "named location must return HTTP 503 with a JSON body"
    payload = json.loads(m.group(1))
    assert payload.get("code") == "SIM-503-001", f"unexpected code: {payload}"
    assert set(payload) <= {"code", "message"}, f"unexpected fields: {payload}"
    body = m.group(1)
    assert not re.search(r"\b\d{1,3}(?:\.\d{1,3}){3}\b", body), "body leaks IP"
    assert not re.search(r"(token|bearer|password|secret|authorization)", body, re.I), \
        "body leaks sensitive info"

    assert "proxy_intercept_errors on" not in src, \
        "must not intercept upstream business 4xx/503 responses"
    error_pages = re.findall(r"error_page\s+([^;]+);", normalized)
    assert error_pages and all(e.startswith("502 504 =503 ") for e in error_pages), \
        f"unexpected error_page mapping: {error_pages}"
    assert "proxy_next_upstream error timeout http_502 http_504;" in normalized, \
        "retry policy must be preserved"
    assert "proxy_next_upstream_tries 2;" in normalized, "retry tries must be preserved"
    assert "proxy_next_upstream_timeout 2s;" in normalized, "retry timeout must be preserved"
    assert "upstream simulation" not in src and "simulation-service" not in src, \
        "single entry: no direct simulation upstream allowed"

    # /internal and /internal/ must be rejected by the gateway itself (404), before the
    # WebUI catch-all, so internal endpoints can never leak through location /.
    root = re.search(r"\blocation\s+/\s*\{", src)
    assert root, "missing root location / block"
    for header in ("location = /internal", "location ^~ /internal/"):
        block = extract_block(src, header)
        stripped = " ".join(re.sub(r"#[^\n]*", "", block).split())
        assert stripped == "return 404;", \
            f"{header}: must only return 404 (got {stripped!r})"
        assert src.find(header) < root.start(), \
            f"{header}: must be declared before location /"
        assert "proxy_pass" not in block, f"{header}: must not proxy to any upstream"

    print("PASS: /api and /api/ map gateway 502/504 to 503 JSON SIM-503-001; "
          "/internal and /internal/ return 404 before location /")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except AssertionError as exc:
        print(f"FAIL: {exc}")
        sys.exit(1)

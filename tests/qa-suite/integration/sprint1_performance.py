"""Sprint 1 API performance checks; no credentials or response bodies in evidence.

TC-SIMINT-125 measures login + first-screen API, not browser rendering.
TC-SIMINT-126/127 measure receipt of 202 to observable SUCCEEDED.
"""
import json
import math
import os
from pathlib import Path
import time
from urllib.request import Request, urlopen


def p95(samples):
    if len(samples) < 20:
        raise ValueError("at least 20 samples required")
    if any(type(x) not in (int, float) or not math.isfinite(x) or x < 0 for x in samples):
        raise ValueError("samples must be finite nonnegative seconds")
    return sorted(samples)[math.ceil(0.95 * len(samples)) - 1]


def evaluate(records, limit):
    if len(records) != 20 or any(r.get("status") != "SUCCEEDED" for r in records):
        raise ValueError("20 successful samples required; failed samples cannot be dropped")
    value = p95([r["seconds"] for r in records])
    if value > limit:
        raise ValueError("P95 %.6fs exceeds %.6fs" % (value, limit))
    return value


def request(core, path, token="", payload=None, expected=200):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
        headers["X-Authorization"] = "Bearer " + token
    data = None if payload is None else json.dumps(payload).encode()
    req = Request(core + path, data=data, headers=headers)
    with urlopen(req, timeout=10) as response:
        if response.status != expected:
            raise ValueError("unexpected HTTP status")
        return json.load(response)


def login_sample(core, user, password):
    start = time.monotonic()
    auth = request(core, "/api/auth/login", payload={"username": user, "password": password})
    token = auth.get("token")
    if not isinstance(token, str) or not token:
        raise ValueError("login returned no token")
    cases = request(core, "/api/simulation/models/built-in", token)
    if not isinstance(cases, list) or not {"IEEE_14", "IEEE_30", "IEEE_118"}.issubset(
        {c.get("caseCode") for c in cases if isinstance(c, dict)}
    ):
        raise ValueError("first-screen API missing built-in cases")
    return {"status": "SUCCEEDED", "seconds": time.monotonic() - start}


def task_sample(core, token, model):
    task = request(core, "/api/simulation/tasks", token, {
        "name": "sprint1-performance", "taskType": "LOAD_FLOW", "modelId": model,
        "parameters": {"mode": "AC"},
    }, expected=202)
    start = time.monotonic()
    from uuid import UUID
    tid = str(UUID(task["id"]))
    deadline = start + 60
    while time.monotonic() < deadline:
        view = request(core, "/api/simulation/tasks/" + tid, token)
        status = view.get("status")
        if status in ("SUCCEEDED", "FAILED", "TIMEOUT", "CANCELLED"):
            return {"status": status, "seconds": time.monotonic() - start, "taskId": tid}
        if status not in ("PENDING", "RUNNING"):
            raise ValueError("unknown task status")
        time.sleep(0.05)
    raise TimeoutError("task poll deadline exceeded")


def collect(sample, limit, output):
    records = []
    for i in range(20):
        try:
            record = sample()
        except Exception as exc:
            # Exception text may contain URLs or credentials. Store type only.
            record = {"status": "ERROR", "errorType": type(exc).__name__}
        record["sample"] = i + 1
        records.append(record)
        Path(output).write_text(json.dumps(records, indent=2) + "\n", encoding="utf-8")
    return evaluate(records, limit)


def main():
    core = os.environ.get("SIM_CORE_URL", "http://localhost:28280").rstrip("/")
    output = Path(os.environ.get("SIM_LOG_DIR", "/tmp/simint-logs")) / ("perf-" + str(time.time_ns()))
    output.mkdir(parents=True, exist_ok=True)
    user, password = os.environ["SIM_ENGINEER_USER"], os.environ["SIM_ENGINEER_PASS"]
    failed = False
    for tc, case in (("TC-SIMINT-125", None), ("TC-SIMINT-126", "IEEE_14"),
                     ("TC-SIMINT-127", "IEEE_30")):
        path = output / (tc + "-samples.json")
        try:
            if case is None:
                sample = lambda: login_sample(core, user, password)
                limit = 0.5
            else:
                token = request(core, "/api/auth/login", payload={"username": user, "password": password})["token"]
                model = request(core, "/api/simulation/models/built-in/" + case + "/instantiate",
                                token, {}, expected=201)["id"]
                sample = lambda: task_sample(core, token, model)
                limit = 2.0
            value = collect(sample, limit, path)
            print("[ok] %s P95=%.6fs samples=20 evidence=%s" % (tc, value, path))
        except Exception as exc:
            failed = True
            print("[FAIL] %s errorType=%s evidence=%s" % (tc, type(exc).__name__, path))
    return int(failed)


if __name__ == "__main__":
    raise SystemExit(main())

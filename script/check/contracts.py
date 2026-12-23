#!/usr/bin/env python3
"""Validate frozen v1.0 simulation contracts, capability flags, and v1 fixtures.

Uses Python standard library only so it runs identically on local Windows/Linux
and GitHub Actions without extra pip dependencies.
"""
from __future__ import annotations

import json
import os
import re
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
CONTRACTS_DIR = os.path.join(ROOT, "docs", "02-requirements", "contracts")
OPENAPI_PATH = os.path.join(CONTRACTS_DIR, "openapi-simulation.v1.json")
ASYNCAPI_PATH = os.path.join(CONTRACTS_DIR, "asyncapi-simulation.v1.json")
FLAGS_PATH = os.path.join(CONTRACTS_DIR, "simulation-flags.defaults.env")
FIXTURES_DIR = os.path.join(CONTRACTS_DIR, "fixtures")

EXPECTED_REST_PATHS = {
    "/api/simulation/models/built-in",
    "/api/simulation/models/built-in/{caseCode}/instantiate",
    "/api/simulation/models",
    "/api/simulation/models/{modelId}",
    "/api/simulation/tasks",
    "/api/simulation/tasks/{taskId}",
    "/api/simulation/tasks/{taskId}/cancel",
    "/api/simulation/tasks/{taskId}/result",
    "/api/simulation/tasks/{taskId}/diagram",
    "/internal/simulation/v1/engine",
    "/internal/simulation/v1/tasks/{taskId}/status",
    "/internal/simulation/v1/tasks/{taskId}/cancel",
}

EXPECTED_ERROR_CODES = {
    "SIM-400-001", "SIM-400-002", "SIM-400-003", "SIM-400-004", "SIM-400-005",
    "SIM-401-001", "SIM-403-001", "SIM-403-002",
    "SIM-404-001", "SIM-404-002", "SIM-404-003",
    "SIM-408-001", "SIM-409-001", "SIM-422-001", "SIM-429-001",
    "SIM-500-001", "SIM-501-001", "SIM-503-001", "SIM-503-002",
}

EXPECTED_FLAGS = {
    "SC_SIM_CUSTOM_MODEL_ENABLED": "false",
    "SC_SIM_ADJUSTMENTS_ENABLED": "false",
    "SC_SIM_N1_ENABLED": "false",
    "SC_SIM_DIAGRAM_ENABLED": "false",
    "SC_SIM_CANCEL_ENABLED": "false",
    "SC_SIM_TIMEOUT_ENABLED": "false",
    "SC_SIM_ALERT_STUB": "true",
    "SC_SIM_RATE_LIMIT_ENABLED": "false",
    "SC_SIM_MAX_CONCURRENT": "2",
    "SC_SIM_QUEUE_CAPACITY": "10",
    "SC_SIM_TASK_TIMEOUT_SECONDS": "60",
}

EXPECTED_CHANNELS = {
    "sim.task.req",
    "sim.task.res",
    "/api/ws#SIMULATION_TASK_STATUS",
    "internal.ruleengine.simulation-violation",
}

UUID_RE = re.compile(r"^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
SHA256_RE = re.compile(r"^[0-9a-f]{64}$")

failures: list[str] = []


def check(cond: bool, msg: str) -> None:
    if cond:
        print(f"  [ok]   {msg}")
    else:
        print(f"  [FAIL] {msg}")
        failures.append(msg)


def load_json(path: str) -> dict:
    with open(path, encoding="utf-8") as fh:
        return json.load(fh)


def validate_required_fields(obj: dict, required: list[str], label: str) -> None:
    missing = [k for k in required if k not in obj]
    check(not missing, f"{label}: all required fields present ({len(required)} checked)" if not missing else f"{label}: missing {missing}")


def main() -> int:
    print("== OpenAPI v1.0")
    openapi = load_json(OPENAPI_PATH)
    check(openapi.get("openapi") == "3.0.3", "openapi version == 3.0.3")
    paths = set(openapi.get("paths", {}).keys())
    check(paths == EXPECTED_REST_PATHS, f"all {len(EXPECTED_REST_PATHS)} frozen REST paths match")
    schemas = openapi.get("components", {}).get("schemas", {})
    err_codes = set(schemas.get("SimulationErrorCode", {}).get("enum", []))
    check(err_codes == EXPECTED_ERROR_CODES, f"all {len(EXPECTED_ERROR_CODES)} frozen SIM-xxx error codes match")
    statuses = schemas.get("SimulationTaskStatus", {}).get("enum", [])
    check(statuses == ["PENDING", "RUNNING", "SUCCEEDED", "FAILED", "TIMEOUT", "CANCELLED"], "SimulationTaskStatus enum frozen")

    print("== AsyncAPI v1.0")
    asyncapi = load_json(ASYNCAPI_PATH)
    check(asyncapi.get("asyncapi") == "2.6.0", "asyncapi version == 2.6.0")
    channels = set(asyncapi.get("channels", {}).keys())
    check(channels == EXPECTED_CHANNELS, f"all {len(EXPECTED_CHANNELS)} async channels match")
    messages = asyncapi.get("components", {}).get("messages", {})
    for msg_name in ["SimTaskRequestMessage", "SimTaskResponseMessage", "SimulationTaskStatusEvent", "SimulationViolationEvent"]:
        check(msg_name in messages, f"message schema {msg_name} defined")

    print("== Capability flags & concurrency defaults")
    parsed_flags: dict[str, str] = {}
    with open(FLAGS_PATH, encoding="utf-8") as fh:
        for raw in fh:
            line = raw.strip()
            if not line or line.startswith("#"):
                continue
            k, v = line.split("=", 1)
            parsed_flags[k.strip()] = v.strip()
    check(parsed_flags == EXPECTED_FLAGS, f"all {len(EXPECTED_FLAGS)} SC_SIM_* defaults match frozen baseline")

    print("== Contract v1 fixtures")
    fixture_checks = [
        ("sim-task-req.loadflow-ac.v1.json", messages["SimTaskRequestMessage"]["payload"]["required"]),
        ("sim-task-res.succeeded.v1.json", messages["SimTaskResponseMessage"]["payload"]["required"]),
        ("sim-task-res.failed.not-converged.v1.json", messages["SimTaskResponseMessage"]["payload"]["required"]),
        ("simulation-result.loadflow.v1.json", schemas["SimulationResult"]["required"]),
        ("simulation-result.n1.v1.json", schemas["SimulationResult"]["required"]),
        ("error.sim-400-001.v1.json", schemas["SimulationErrorResponse"]["required"]),
        ("ws-task-status.running.v1.json", messages["SimulationTaskStatusEvent"]["payload"]["required"]),
        ("event.simulation-violation.v1.json", messages["SimulationViolationEvent"]["payload"]["required"]),
    ]
    for fname, req_fields in fixture_checks:
        fpath = os.path.join(FIXTURES_DIR, fname)
        check(os.path.isfile(fpath), f"fixture present: {fname}")
        if not os.path.isfile(fpath):
            continue
        data = load_json(fpath)
        validate_required_fields(data, req_fields, fname)
        if "taskId" in data:
            check(bool(UUID_RE.match(data["taskId"])), f"{fname}: taskId is lowercase UUID")
        if "modelSha256" in data:
            check(bool(SHA256_RE.match(data["modelSha256"])), f"{fname}: modelSha256 is 64-hex SHA-256")
        if fname == "sim-task-req.loadflow-ac.v1.json":
            check(bool(SHA256_RE.match(data["model"]["sha256"])), f"{fname}: model.sha256 is 64-hex SHA-256")
            check(".." not in data["model"]["objectKey"] and not data["model"]["objectKey"].startswith("/"), f"{fname}: objectKey safe relative path")
        if fname == "sim-task-res.failed.not-converged.v1.json":
            check(data["status"] == "FAILED" and data["error"]["code"] == "SIM-422-001", f"{fname}: FAILED + SIM-422-001")
        if fname == "error.sim-400-001.v1.json":
            check(data["simulationErrorCode"] in EXPECTED_ERROR_CODES, f"{fname}: frozen error code")

    print()
    if failures:
        print(f"contracts-check: {len(failures)} check(s) failed")
        return 1
    print("contracts-check: all contract checks passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())

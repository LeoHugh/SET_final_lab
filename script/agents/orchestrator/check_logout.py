"""Exercise logout in the same clock second as login. Use local demo accounts only."""

from run_demo_cluster import call, login
import base64, json


def new_token():
    return login("sim@sconnect.org", "simulation")


def parse(t):
    part = t.split(".")[1]
    return json.loads(base64.urlsafe_b64decode(part + "=" * (-len(part) % 4)))


def denied(t):
    seen = set()
    for i in range(16):
        code, addr, data = call("/api/simulation/tasks?pageSize=5&page=0", t)
        seen.add((addr, code, data.get("simulationErrorCode")))
    print("old session after logout", sorted(seen), flush=True)
    assert len(seen) == 2 and all((c, e) == (401, "SIM-401-001") for _, c, e in seen)


same_second = 0
for i in range(4):
    t = new_token()
    issued = parse(t)["iat"]
    rc, loggedout, _ = call("/api/auth/logout", t, method="POST")
    fresh = new_token()
    # Logout was sandwiched between these two server-issued timestamps.
    now = parse(fresh)["iat"]
    same_second += int(issued == now)
    print(
        "attempt",
        i,
        "logout status",
        rc,
        loggedout,
        "login/logout same second by server iat",
        issued == now,
        "fresh session id differs",
        parse(t)["sessionId"] != parse(fresh)["sessionId"],
        flush=True,
    )
    assert rc == 200 and parse(t)["sessionId"] != parse(fresh)["sessionId"]
    denied(t)
    ok = {call("/api/simulation/tasks?pageSize=5&page=0", fresh)[:2] for _ in range(12)}
    print("new session", sorted(ok), flush=True)
    assert len(ok) == 2 and all(c == 200 for c, _ in ok)
assert same_second > 0, "no same-second pair observed"
print("PASS")

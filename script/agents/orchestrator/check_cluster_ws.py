"""Probe live cross-Core notification order without putting a JWT in the URL.
Run only for the local seeded demo cluster, with websockets 15+ installed.
"""

import json
import time
import uuid
from run_demo_cluster import call, create_model, creds, login, provision, submit
from websockets.sync.client import connect
import contextlib


def check_ws(token, other_token):
    model = create_model(token)
    with contextlib.ExitStack() as stack:

        def opened(t):
            ws = stack.enter_context(
                connect("ws://127.0.0.1:28200/api/ws", open_timeout=6, close_timeout=2, proxy=None)
            )
            node = ws.response.headers.get("X-SC-Upstream")
            ws.send(json.dumps({"authCmd": {"cmdId": 1, "token": t}, "cmds": []}))
            return node, ws

        sockets = {}
        for i in range(10):
            node, ws = opened(token)
            sockets[node] = ws
            if len(sockets) == 2:
                break
        assert len(sockets) == 2 and None not in sockets, "Need both nodes"
        _, other = opened(other_token)
        time.sleep(1)
        code, source, task = submit(token, model, uuid.uuid4().hex)
        assert code == 202, code
        tid = task["id"]
        print("WebSocket /api/ws connections across two Core nodes. HTTP submit:", code, source, "task", tid)
        time.sleep(3)
        seq = []
        for node, ws in [*sockets.items(), ("other tenant", other)]:
            states = []
            deadline = time.monotonic() + 4
            while time.monotonic() < deadline:
                try:
                    raw = ws.recv(timeout=0.8)
                except TimeoutError:
                    break
                evt = json.loads(raw)
                if evt.get("taskId") == tid:
                    states.append(evt.get("status"))
            print("node", node, "task events", states, flush=True)
            seq.append(states)
        rc, node, body = call("/api/simulation/tasks/" + tid, token)
        print("HTTP task readback", rc, node, body.get("status"))
        assert rc == 200 and body.get("status") == "SUCCEEDED"
        assert seq[0] and seq[0] == seq[1] and not seq[2] and seq[0].count("SUCCEEDED") == 1
        print("PASS same ordered sequence, single final status, isolated tenant")


if __name__ == "__main__":
    cfg = provision()["engineerB"]
    check_ws(creds()["SC_TOKEN"], login(cfg["email"], cfg["password"]))

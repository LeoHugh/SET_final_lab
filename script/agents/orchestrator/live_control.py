"""Allow listed fault controls for the Sprint 4 tests. No Docker socket enters a test container."""

from pathlib import Path
import subprocess
import sys
import threading
import time
import tempfile

CLIENT = """import sys,time
from pathlib import Path
req=Path('/control/request')
res=Path('/control/answer')
res.unlink(missing_ok=True)
tmp=req.with_suffix('.tmp')
tmp.write_text(' '.join(sys.argv[1:]))
tmp.replace(req)
for _ in range(1150):
    if res.exists():
        print(res.read_text(),flush=True)
        sys.exit(0 if res.read_text().startswith('OK') else 1)
    time.sleep(.1)
sys.exit('fault control timeout')
"""
COMMANDS = {
    "SC_WEB_STOP_CMD": "web stop",
    "SC_WEB_START_CMD": "web start",
    "SC_SIM1_STOP_CMD": "one stop",
    "SC_SIM1_START_CMD": "one start",
    "SC_SIM_STOP_CMD": "all stop",
    "SC_SIM_START_CMD": "all start",
    "SC_SIM_SCALE_CMD": "scale {replicas}",
    "SC_CORE_STOP_CMD": "cores stop",
    "SC_CORE_START_CMD": "cores start",
}
TARGETS = {
    "web": ["webconsole-1"],
    "one": ["simulation-service-1"],
    "all": ["simulation-service-1", "simulation-service-2"],
    "cores": ["core-1", "core-2"],
}


class LiveControl:
    def __init__(self, root, log):
        self.root = root
        self.log = log
        self.tmp = tempfile.TemporaryDirectory()
        self.p = Path(self.tmp.name)
        self.finish = threading.Event()
        self.stopped = set()
        self.scaled = False
        self.thread = threading.Thread(target=self.serve, daemon=True)

    def __enter__(self):
        (self.p / "request.py").write_text(CLIENT, encoding="utf8")
        self.thread.start()
        return self

    def flags(self):
        flags = ["--mount", f"type=bind,source={self.p},target=/control"]
        for k, v in COMMANDS.items():
            flags += ["-e", k + "=python /control/request.py " + v]
        return flags

    def act(self, cmd):
        if cmd in ("scale 3", "scale 2"):
            self.scaled = True
            self.execute([sys.executable, "script/cluster.py", "scale", "--replicas", cmd[-1]])
            self.scaled = cmd[-1] != "2"
        else:
            group, op = cmd.split()
            if group not in TARGETS or op not in ["start", "stop"]:
                raise ValueError("invalid request")
            names = ["sconnect445-" + name for name in TARGETS[group]]
            if op == "stop":
                self.stopped.add(group)
                self.execute(["docker", "stop", "-t", "8", *names])
            else:
                self.execute(["docker", "start", *names])
                if group != "web":
                    for _ in range(75):
                        info = self.execute(
                            ["docker", "inspect", "--format", "{{.State.Health.Status}}", *names]
                        )
                        if all(x == "healthy" for x in info.strip().splitlines()):
                            break
                        time.sleep(1)
                    else:
                        raise TimeoutError()
                self.stopped.discard(group)

    def execute(self, cmd):
        r = subprocess.run(
            cmd, cwd=self.root, timeout=105, capture_output=True, text=True, encoding="utf8", errors="replace"
        )
        if r.returncode:
            raise RuntimeError("command failed")
        return r.stdout

    def serve(self):
        req = self.p / "request"
        while not self.finish.wait(0.1):
            if not req.is_file() or req.is_symlink():
                continue
            cmd = req.read_text()[:30]
            req.unlink()
            if cmd not in {"scale 3", "scale 2", *COMMANDS.values()} or "{" in cmd:
                continue
            start = time.monotonic()
            try:
                self.act(cmd)
                reply = "OK " + cmd
            except Exception as ex:
                reply = "ERROR " + cmd + " " + type(ex).__name__
            with self.log.open("a", encoding="utf8", newline="\n") as f:
                f.write(f"{reply} elapsed={time.monotonic()-start:.3f}s\n")
            temp = self.p / "response.tmp"
            temp.write_text(reply)
            temp.replace(self.p / "answer")

    def __exit__(self, *args):
        self.finish.set()
        self.thread.join(125)
        for group in list(self.stopped):
            self.act(group + " start")
        if self.scaled:
            self.act("scale 2")
        self.tmp.cleanup()

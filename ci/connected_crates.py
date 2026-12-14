"""Run the connected-player crate fixture on a fresh loopback-only Paper 26.3 server."""
import hashlib
import json
import pathlib
import shutil
import socket
import subprocess
import sys
import time
import urllib.request
import uuid

source = pathlib.Path(sys.argv[1]).resolve()
root = pathlib.Path(sys.argv[2]).resolve()
probe = pathlib.Path(sys.argv[3]).resolve()
HERE = pathlib.Path(__file__).resolve().parent
CLIENT = HERE / "connected-client"
PLAYER = "ODQCrateProbe"
CASES = {"single": 1, "other-id": 0, "fast-name": 1, "batch": 4,
         "cancelled": 0, "aborted-no-rewards": 0, "duplicate-delivery": 1}

def require(condition, msg):
    if not condition:
        raise RuntimeError(msg)

def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

def log(path):
    return path.read_text(encoding="utf-8", errors="replace") if path.exists() else ""

def wait(process, path, marker, timeout, server_log=None):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        content = log(path)
        failures = content + (log(server_log) if server_log else "")
        require("ODQ_CRATE_FAIL" not in failures and "ODQ_WIRE_FAIL" not in failures,
                "Fixture failure: inspect console logs")
        if marker in content:
            return
        require(process.poll() is None, "Process exited before " + marker)
        time.sleep(0.5)
    raise RuntimeError("Timed out waiting for " + marker)

def terminate(process):
    if process is not None and process.poll() is None:
        process.terminate()
        try:
            process.wait(timeout=15)
        except subprocess.TimeoutExpired:
            process.kill()
            process.wait()

def download(project, target):
    url = f"https://hangar.papermc.io/api/v1/projects/ViaVersion/{project}/versions/5.12.3/PAPER/download"
    with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "ODailyQuests-isolated-crate-CI"}), timeout=90) as response:
        target.write_bytes(response.read())

require(not root.exists(), "Refusing to reuse server state")
build = json.loads((source / "paper-build.json").read_text())
require(build["channel"] == "STABLE", "Connected fixture requires stable Paper")
plugins = root / "plugins"
plugins.mkdir(parents=True)
for artifact in (source / "plugins").glob("*.jar"):
    shutil.copyfile(artifact, plugins / artifact.name)
shutil.copyfile(source / "paper.jar", root / "paper.jar")
shutil.copyfile(probe, plugins / "ODQCrateRuntimeProbe.jar")
for project in ("ViaVersion", "ViaBackwards"):
    download(project, plugins / (project + ".jar"))
# Reuse only the location of the provider's generated batch settings, not its data.
settings = list((source / "plugins").rglob("crates.batch.yml"))
require(len(settings) == 1, "Expected exactly one generated provider batch settings file")
target = root / settings[0].relative_to(source)
target.parent.mkdir(parents=True, exist_ok=True)
target.write_text("max_batch_size: 20\ntrigger_in_fast_mode_only: true\nfast_mode_show_selection: false\n")
(root / "eula.txt").write_text("eula=true\n")
# Keep the offline server loopback-only AND whitelist only the disposable client.
# Match Java UUID.nameUUIDFromBytes("OfflinePlayer:" + name).
offline_id = str(uuid.UUID(bytes=hashlib.md5(("OfflinePlayer:" + PLAYER).encode()).digest(), version=3))
(root / "whitelist.json").write_text(json.dumps([{"uuid": offline_id, "name": PLAYER}]) + "\n")
with socket.socket() as sock:
    sock.bind(("127.0.0.1", 0))
    port = sock.getsockname()[1]
(root / "server.properties").write_text(
    f"server-ip=127.0.0.1\nserver-port={port}\nonline-mode=false\n"
    "white-list=true\nenforce-whitelist=true\nenforce-secure-profile=false\nlevel-type=minecraft:flat\ngenerate-structures=false\n"
    "max-players=1\nspawn-protection=0\nview-distance=2\nsimulation-distance=2\n"
    "pause-when-empty-seconds=-1\nenable-rcon=false\nenable-query=false\n"
)
server_path, client_path = root / "server.console.log", root / "client.console.log"
inputs = {p.name: sha(p) for p in [root / "paper.jar", *plugins.glob("*.jar")]}
server = client = None
with server_path.open("wb") as sout, client_path.open("wb") as cout:
    try:
        server = subprocess.Popen(["java", "-Dodq.connected.crate.probe=true", "-Xms512M", "-Xmx2G",
                                   "-jar", "paper.jar", "--nogui"], cwd=root, stdin=subprocess.PIPE,
                                  stdout=sout, stderr=subprocess.STDOUT)
        wait(server, server_path, "Done (", 420)
        require("Starting minecraft server version 26.3" in log(server_path), "Wrong Paper version")
        client = subprocess.Popen(["node", str(CLIENT / "client.js"), str(port)], cwd=CLIENT,
                                  stdin=subprocess.PIPE, stdout=cout, stderr=subprocess.STDOUT)
        wait(client, client_path, "ODQ_WIRE_LOGIN 1.21.11", 90, server_path)
        # Match the stable marker prefix, not its human-readable explanatory suffix.
        # The receipt checks ODQ_CRATE_COMPLETION_PASS separately before accepting the run.
        wait(server, server_path, "ODQ_CRATE_PASS", 120)
        client.stdin.write(b"quit\n")
        client.stdin.flush()
        require(client.wait(timeout=30) == 0, "Wire client failed")
        wait(server, server_path, "ODQ_CRATE_QUIT", 30)
        server.stdin.write(b"stop\n")
        server.stdin.flush()
        require(server.wait(timeout=90) == 0, "Server failed to stop")
    finally:
        terminate(client)
        terminate(server)
        # Preserve logs as artifacts and expose useful diagnostics even on early failure.
        print('--- connected server console (tail) ---', flush=True)
        print('\n'.join(log(server_path).splitlines()[-100:]), flush=True)
        print('--- connected client console ---', flush=True)
        print(log(client_path), flush=True)
s, c = log(server_path), log(client_path)
for name, progress in CASES.items():
    require(s.count(f"ODQ_CRATE_CASE {name} PASS advancement={progress} ") == 1,
            "Missing/duplicate case: " + name)
for marker in ("ODQ_CRATE_JOIN ", "ODQ_CRATE_QUIT", "ODQ_CRATE_PASS", "ODQ_CRATE_COMPLETION_PASS"):
    require(s.count(marker) == 1, "Missing/duplicate marker " + marker)
require(c.count("ODQ_WIRE_LOGIN 1.21.11") == 1 and c.count("ODQ_WIRE_QUIT") == 1, "Missing wire lifecycle")
require("ODQ_CRATE_FAIL" not in s and "ExcellentCrates v7 quest hook failed" not in s
        and "ODQ_WIRE_FAIL" not in c, "Unexpected hook or fixture error")
require(all(sha(p) == inputs[p.name] for p in [root / "paper.jar", *plugins.glob("*.jar")]
            if p.name in inputs), "Input artifact changed")
(root / "receipt.json").write_text(json.dumps({
    "status": "PASS", "source": subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip(),
    "server": "Paper 26.3", "excellentcrates": "7.3.0", "wire": "1.21.11 via ViaVersion/ViaBackwards 5.12.3",
    "cases": CASES, "inputs_sha256": inputs, "server_log_sha256": sha(server_path),
    "client_log_sha256": sha(client_path), "client_lock_sha256": sha(CLIENT / "package-lock.json"),
    "scope": "Real connected player, provider-invoked opening pipeline, command reward completed once, cancelled and stale quest completions rejected, and a controlled duplicate-completion processor; no native 26.4 client or GUI click certification."
}, indent=2) + "\n")
print("PASS: connected-player ExcellentCrates 7.3 native pipeline progression")

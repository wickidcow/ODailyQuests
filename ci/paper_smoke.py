"""Real-server startup/Doctor smoke; does not assert connected-player quest progression."""
import pathlib
import queue
import re
import subprocess
import sys
import threading
import time

root = pathlib.Path(sys.argv[1]).resolve()
crates = sys.argv[2]
paper = sys.argv[3] if len(sys.argv) > 3 else None
(root / "eula.txt").write_text("eula=true\n")
(root / "server.properties").write_text(
    "server-ip=127.0.0.1\nserver-port=25575\n"
    "online-mode=true\nenable-rcon=false\nenable-query=false\n"
    "view-distance=3\nsimulation-distance=3\n"
    "level-type=minecraft:flat\ngenerate-structures=false\n"
    "spawn-protection=0\n"
)
expected = (
    "ExcellentCrates hook: not installed/enabled" if crates == "none"
    else "ExcellentCrates hook: v6 legacy event (" + crates + ")"
    if crates.startswith("6.") else
    "ExcellentCrates hook: v7 pipeline executor (" + crates + ")"
)
messages = queue.Queue()
proc = subprocess.Popen(
    ["java", "-Xms512M", "-Xmx2G", "-jar", "paper.jar", "--nogui"],
    cwd=root, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
    stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace", bufsize=1,
)
ansi = re.compile(r"\x1b\[[0-?]*[ -/]*[@-~]|§.")

def read_output():
    with (root / "console.log").open("w", encoding="utf-8") as log:
        for raw in proc.stdout:
            log.write(raw)
            log.flush()
            line = ansi.sub("", raw).strip()
            print(line, flush=True)
            messages.put(line)
    messages.put(None)

reader = threading.Thread(target=read_output, daemon=True)
reader.start()
seen = []

def wait_for(predicate, seconds):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        try:
            line = messages.get(timeout=min(1, max(0.01, deadline - time.monotonic())))
        except queue.Empty:
            if proc.poll() is not None:
                raise RuntimeError("Server exited prematurely")
            continue
        if line is None:
            raise RuntimeError("Server output closed")
        seen.append(line)
        if predicate(line):
            return line
    raise RuntimeError("Timed out waiting for expected server output")

def command(value):
    proc.stdin.write(value + "\n")
    proc.stdin.flush()

try:
    wait_for(lambda line: 'Done (' in line and 'For help' in line, 600)
    if paper and not any(line.endswith("Starting minecraft server version " + paper) for line in seen):
        raise RuntimeError("Server did not report the exact requested Minecraft version: " + paper)
    command("dqadmin doctor")
    actual = wait_for(lambda line: "ExcellentCrates hook: " in line, 60)
    if expected not in actual:
        raise RuntimeError(f"Unexpected ExcellentCrates hook; expected {expected}, got {actual}")
    # Verify the entire Doctor command completes and the process remains alive.
    wait_for(lambda line: "-------------------------------" in line, 20)
    command("version ODailyQuests")
    version_source = (pathlib.Path(__file__).resolve().parent.parent / "build.gradle").read_text(encoding="utf-8")
    expected_version = re.search(r'^version = "([^"]+)"', version_source, re.MULTILINE).group(1)
    wait_for(lambda line: "ODailyQuests version " + expected_version in line, 30)
    if any(re.search(r"Error occurred while enabling ODailyQuests|ExcellentCrates quest hook could not register|Disabling ODailyQuests", line) for line in seen):
        raise RuntimeError("Plugin enable/hook failure found in console")
    command("stop")
    if proc.wait(timeout=90) != 0:
        raise RuntimeError("Server did not stop cleanly")
    print("PASS: real-server startup, Doctor and expected hook state", flush=True)
finally:
    if proc.poll() is None:
        try:
            command("stop")
            proc.wait(timeout=30)
        except (OSError, subprocess.TimeoutExpired):
            proc.kill()
            proc.wait(timeout=10)
    reader.join(timeout=5)

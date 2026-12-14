"""Loopback-only two-client Folia region and progression restart fixture.

Never reuses production data. Uses an isolated world, offline UUIDs, a strict
whitelist and the same plugin artifact as the Paper/Purpur/Folia build smoke.
"""
import hashlib
import json
import pathlib
import re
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
storage = sys.argv[4] if len(sys.argv) > 4 else "SQLite"
require_storage = storage in ("SQLite", "YAML", "MySQL")
if not require_storage:
    raise ValueError("Fixture storage must be SQLite, YAML or MySQL")
client_dir = pathlib.Path(__file__).resolve().parent / "connected-client"
names = ("ODQRegionA", "ODQRegionB")
load_names = tuple("ODQLoad0" + str(i) for i in range(10)) if storage == "SQLite" else ()
players = {}
procs = []
inputs = {}

def require(value, message):
    if not value:
        raise RuntimeError(message)

def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

def content(path):
    return path.read_text(encoding="utf-8", errors="replace") if path.exists() else ""

def wait(process, filename, marker, limit, all_logs=()):
    deadline = time.monotonic() + limit
    while time.monotonic() < deadline:
        logs = [content(filename), *(content(f) for f in all_logs)]
        require(all("ODQ_FOLIA_FAIL" not in line and "ODQ_WIRE_FAIL" not in line
                    for line in logs), "Region fixture signaled failure; inspect uploaded logs")
        if marker in logs[0]:
            return
        require(process.poll() is None, "Process exited before " + marker)
        time.sleep(0.35)
    raise RuntimeError("Timed out waiting for " + marker)

def end(process):
    if process is None or process.poll() is not None:
        return
    process.terminate()
    try:
        process.wait(timeout=15)
    except subprocess.TimeoutExpired:
        process.kill()
        process.wait()

def download(project, filename):
    url = f"https://hangar.papermc.io/api/v1/projects/ViaVersion/{project}/versions/5.12.3/PAPER/download"
    with urllib.request.urlopen(urllib.request.Request(
            url, headers={"User-Agent": "ODailyQuests-isolated-folia-probe/1.0"}), timeout=90) as response:
        filename.write_bytes(response.read())

def player_uuid(name):
    return str(uuid.UUID(bytes=hashlib.md5(("OfflinePlayer:" + name).encode()).digest(), version=3))

require(not root.exists(), "Refusing to reuse existing Folia test world")
require(source.resolve() != root, "Source and destination must be separate")
plugins = root / "plugins"
plugins.mkdir(parents=True)
(root / "clients").mkdir()
shutil.copyfile(source / "paper.jar", root / "paper.jar")
jar = list((source / "plugins").glob("ODailyQuests-*.jar"))
require(len(jar) == 1, "Exactly one candidate plugin JAR is required")
shutil.copyfile(jar[0], plugins / jar[0].name)
shutil.copyfile(probe, plugins / "ODQFoliaRegionProbe.jar")
vault = source / "plugins" / "VaultUnlocked.jar"
require(vault.is_file(), "Official pinned VaultUnlocked plugin missing from fixture")
shutil.copyfile(vault, plugins / "VaultUnlocked.jar")
if storage != "SQLite":
    # Use the same pinned client dependencies from the preceding SQLite case
    # rather than redownloading two large JARs or picking newer versions.
    previous = root.parent / "connected-folia-sqlite" / "plugins"
    for project in ("ViaVersion", "ViaBackwards"):
        source_jar = previous / (project + ".jar")
        require(source_jar.is_file(), "Missing pinned client dependency from SQLite case")
        shutil.copyfile(source_jar, plugins / source_jar.name)
    # The repository's bundled defaults are the server's own config fixture.
    bundled = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/config.yml"
    text = bundled.read_text(encoding="utf-8")
    require(text.count('storage_mode: "SQLite"') == 1,
            "Unexpected default storage mode in bundled config")
    config_file = plugins / "ODailyQuests" / "config.yml"
    config_file.parent.mkdir(parents=True, exist_ok=True)
    text = text.replace('storage_mode: "SQLite"', 'storage_mode: "' + storage + '"')
    if storage == "MySQL":
        # These are disposable loopback-only CI values, never player/production credentials.
        fixture_values = (
            ('name: "MyDatabase"', 'name: "odq_test"'),
            ('user: "admin"', 'user: "odq_test"'),
            ('password: "1234"', 'password: "ci_only_test"'),
            ('port: 3306', 'port: 13306'),
        )
        for existing, new in fixture_values:
            require(text.count(existing) == 1, "Unexpected MySQL config structure: " + existing)
            text = text.replace(existing, new)
    config_file.write_text(text, encoding="utf-8")
else:
    for project in ("ViaVersion", "ViaBackwards"):
        download(project, plugins / (project + ".jar"))
# Activate paid-reroll testing in all three disposable storage modes,
# never in production. Keep the normal bundled quest/menu defaults.
config_file = plugins / "ODailyQuests" / "config.yml"
if not config_file.is_file():
    config_file.parent.mkdir(parents=True, exist_ok=True)
    default_config = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/config.yml"
    shutil.copyfile(default_config, config_file)
configured = config_file.read_text(encoding="utf-8")
require("reroll_cost:" not in configured,
        "Unexpected reroll_cost defaults: inspect fixture before overriding")
config_file.write_text(configured + "\nreroll_cost:\n  enabled: true\n"
                       "  type: MONEY\n  amount: 7.0\n", encoding="utf-8")
inputs = {file.name: sha(file) for file in [root / "paper.jar", *plugins.glob("*.jar")]}
(root / "input-sha256.txt").write_text("".join(
    f"{digest}  {filename}\n" for filename, digest in sorted(inputs.items())), encoding="utf-8")
(root / "eula.txt").write_text("eula=true\n")
(root / "whitelist.json").write_text(json.dumps(
    [{"uuid": player_uuid(name), "name": name}
     for name in (*names, *load_names)]) + "\n")
with socket.socket() as listener:
    listener.bind(("127.0.0.1", 0))
    port = listener.getsockname()[1]
(root / "server.properties").write_text(
    f"server-ip=127.0.0.1\nserver-port={port}\nonline-mode=false\n"
    "white-list=true\nenforce-whitelist=true\nenforce-secure-profile=false\n"
    "max-players=20\nspawn-protection=0\nview-distance=2\nsimulation-distance=2\n"
    # Native GUI reconnect tests must not be invalidated by a slime killing
    # a fixture player on Folia's flat spawn. This is not production tuning.
    "difficulty=peaceful\nspawn-monsters=false\nspawn-animals=false\n"
    "level-type=minecraft:flat\ngenerate-structures=false\n"
    "pause-when-empty-seconds=-1\nenable-rcon=false\nenable-query=false\n"
)

def launch_server(phase):
    log_path = root / (phase + "-server.console.log")
    output = log_path.open("wb")
    process = subprocess.Popen(
        ["java", "-Dodq.connected.folia.probe=true", "-Dodq.folia.phase=" + phase,
         "-Xms512M", "-Xmx2G", "-jar", "paper.jar", "--nogui"],
        cwd=root, stdin=subprocess.PIPE, stdout=output, stderr=subprocess.STDOUT)
    procs.append(process)
    return process, output, log_path

def run_bounded_region_load(server, server_log):
    # A and B remain connected. Ten more clients occupy remote Folia owner
    # regions; tick measurement starts after *all* have clicked their quest
    # GUIs. It is a smoke baseline rather than a production TPS benchmark.
    extra = []
    for name in load_names:
        path = root / "clients" / ("load-" + name + ".log")
        output = path.open("wb")
        client = subprocess.Popen(
            ["node", str(client_dir / "client.js"), str(port), name],
            cwd=client_dir, stdin=subprocess.PIPE,
            stdout=output, stderr=subprocess.STDOUT)
        procs.append(client)
        extra.append((name, client, output, path))
        wait(client, path, "ODQ_WIRE_LOGIN 1.21.11 " + name, 90, (server_log,))
        wait(client, path, "ODQ_WIRE_READY " + name + " loaded=true", 45, (server_log,))
    paths = tuple(item[3] for item in extra)
    for name, client, output, path in extra:
        wait(server, server_log, "ODQ_FOLIA_LOAD_CLICK_PASS " + name, 120, paths)
        wait(server, server_log, "ODQ_FOLIA_LOAD_PASS " + name + " ticks=80", 180, paths)
    # Keep all 12 clients online for all regions' full sample window.
    for name, client, output, path in extra:
        client.stdin.write(b"quit\n")
        client.stdin.flush()
    for name, client, output, path in extra:
        require(client.wait(timeout=40) == 0, "Load client did not quit cleanly: " + name)
        output.close()
        require("ODQ_WIRE_QUIT " + name in content(path),
                "Load client wire shutdown missing " + name)
        wait(server, server_log, "ODQ_FOLIA_LOAD_QUIT " + name, 60)
    print("PASS: 12 concurrent Folia players, 10 region tick probes, "
          "real GUI close clicks, 80 samples per probe", flush=True)

def start_clients(phase, cycle, server_log):
    clients = []
    for name in names:
        path = root / "clients" / f"{phase}-{cycle}-{name}.log"
        output = path.open("wb")
        client = subprocess.Popen(
            ["node", str(client_dir / "client.js"), str(port), name],
            cwd=client_dir, stdin=subprocess.PIPE, stdout=output, stderr=subprocess.STDOUT)
        procs.append(client)
        clients.append((name, client, output, path))
        # Folia may count pending login handshakes while checking slot limits.
        # Authenticate each player before opening the next disposable connection.
        wait(client, path, "ODQ_WIRE_LOGIN 1.21.11 " + name, 90, (server_log,))
        wait(client, path, "ODQ_WIRE_READY " + name + " loaded=true", 45, (server_log,))
    stage = "restart" if phase == "restart" else ("initial" if cycle == 1 else "reconnect")
    # The clients click the actual Close slot in ODailyQuests' window. The
    # plugin listener, not this controller, must report that Bukkit received it.
    for name in names:
        wait(server, server_log, "ODQ_FOLIA_GUI_CLICK_PASS " + stage + " " + name, 120,
             tuple(item[3] for item in clients))
    if stage == "initial":
        targets = {}
        for name in names:
            marker = "ODQ_FOLIA_MINE_READY initial " + name
            wait(server, server_log, marker, 120, tuple(item[3] for item in clients))
            hits = re.findall(re.escape(marker) + r" (-?\d+) (-?\d+) (-?\d+)", content(server_log))
            require(len(hits) == 1, "Missing/duplicate world-block target for " + name)
            targets[name] = hits[0]
        # Both remote region clients issue genuine Minecraft digging packets.
        for name, client, output, path in clients:
            line = "dig " + " ".join(targets[name]) + "\n"
            client.stdin.write(line.encode("ascii"))
            client.stdin.flush()
        for name in names:
            wait(server, server_log, "ODQ_FOLIA_MINE_PASS initial " + name, 120,
                 tuple(item[3] for item in clients))

        # The disposable GET quest appears in the same easy category slot.
        # Do not synthesize QuestCompletedEvent: send a real inventory-click.
        for name, client, output, path in clients:
            wait(server, server_log, "ODQ_FOLIA_CLAIM_READY initial " + name, 120,
                 tuple(item[3] for item in clients))
            wait(client, path, "ODQ_WIRE_GUI_READY " + name + " count=2", 90,
                 (server_log,))
            client.stdin.write(b"click 11\n")
            client.stdin.flush()
            wait(server, server_log, "ODQ_FOLIA_CLAIM_PASS initial " + name, 120,
                 tuple(item[3] for item in clients))

        # Open the real reroll choice GUI by player command; click one quest,
        # then click the first quest in the newly opened selection menu.
        for name, client, output, path in clients:
            wait(server, server_log, "ODQ_FOLIA_REROLL_READY initial " + name, 120,
                 tuple(item[3] for item in clients))
            wait(client, path, "ODQ_WIRE_GUI_READY " + name + " count=3", 90,
                 (server_log,))
            client.stdin.write(b"click 11\n")
            client.stdin.flush()
            wait(client, path, "ODQ_WIRE_GUI_READY " + name + " count=4", 90,
                 (server_log,))
            client.stdin.write(b"click 10\n")
            client.stdin.flush()
            wait(server, server_log, "ODQ_FOLIA_REROLL_PASS initial " + name, 120,
                 tuple(item[3] for item in clients))

        # Every player is switched from the earlier creative-mode mining test
        # to SURVIVAL; the test-only plugin places one real OAK_LOG in a vanilla
        # 3x3 workbench recipe and opens it. The client must click the RESULT.
        # Attempt 1 is intentionally cancelled and must consume nothing.
        # Attempt 2 must produce four planks, 4 CRAFT quest progress and one
        # console reward, with original quest data restored before persistence.
        for name, client, output, path in clients:
            wait(server, server_log, "ODQ_FOLIA_CRAFT_READY initial " + name, 120,
                 tuple(item[3] for item in clients))
            # Windows 1=quests, 2=GET, 3=reroll choice, 4=reroll selection,
            # 5=quest menu reopened after reroll, 6=vanilla workbench.
            wait(client, path, "ODQ_WIRE_GUI_READY " + name + " count=6", 90,
                 (server_log,))
            client.stdin.write(b"craft\n")
            client.stdin.flush()
            wait(server, server_log, "ODQ_FOLIA_CRAFT_CANCEL_PASS initial " + name, 120,
                 tuple(item[3] for item in clients))
            client.stdin.write(b"craft\n")
            client.stdin.flush()
            wait(server, server_log, "ODQ_FOLIA_CRAFT_PASS initial " + name, 120,
                 tuple(item[3] for item in clients))

        # VaultUnlocked runs as a real installed plugin and the CI-only
        # Economy service records each transaction. A native GET quest-menu
        # click must deposit $12.50 exactly once after the prior $7 reroll.
        for name, client, output, path in clients:
            wait(server, server_log, "ODQ_FOLIA_MONEY_READY initial " + name, 120,
                 tuple(item[3] for item in clients))
            wait(client, path, "ODQ_WIRE_GUI_READY " + name + " count=7", 90,
                 (server_log,))
            client.stdin.write(b"click 11\n")
            client.stdin.flush()
            # A definite Vault FAILURE must leave the quest incomplete and
            # reopen an unchanged GET menu without crediting any totals.
            wait(server, server_log, "ODQ_FOLIA_MONEY_RETRY_READY initial " + name, 120,
                 tuple(item[3] for item in clients))
            wait(client, path, "ODQ_WIRE_GUI_READY " + name + " count=8", 90,
                 (server_log,))
            client.stdin.write(b"click 11\n")
            client.stdin.flush()
            wait(server, server_log, "ODQ_FOLIA_MONEY_PASS initial " + name, 120,
                 tuple(item[3] for item in clients))
    for name in names:
        wait(server, server_log, "ODQ_FOLIA_PASS " + stage + " " + name, 120,
             tuple(item[3] for item in clients))
    if stage == "initial" and storage == "SQLite":
        run_bounded_region_load(server, server_log)
    for name, client, output, path in clients:
        client.stdin.write(b"quit\n")
        client.stdin.flush()
    for name, client, output, path in clients:
        require(client.wait(timeout=40) == 0, "Client did not end cleanly: " + name)
        output.close()
        require("ODQ_WIRE_QUIT " + name in content(path), "Client quit missing: " + name)
    marker_count = cycle if phase == "initial" else 1
    for name in names:
        deadline = time.monotonic() + 45
        while time.monotonic() < deadline:
            if content(server_log).count("ODQ_FOLIA_QUIT " + name) >= marker_count:
                break
            require(server.poll() is None, "Folia exited before all player quits")
            time.sleep(0.35)
        else:
            raise RuntimeError("Server quit event missing: " + name)

def stop_server(server, output, server_log):
    server.stdin.write(b"stop\n")
    server.stdin.flush()
    require(server.wait(timeout=90) == 0, "Folia did not stop cleanly")
    output.close()
    require("Stopping server" in content(server_log), "Folia shutdown marker missing")

server = None
try:
    server, output, log_path = launch_server("initial")
    wait(server, log_path, "Done (", 420)
    require("Starting minecraft server version 26.3" in content(log_path),
            "Wrong Folia Minecraft version")
    start_clients("initial", 1, log_path)
    # This reconnect happens right after both logout saves were queued.
    start_clients("initial", 2, log_path)
    stop_server(server, output, log_path)

    server, output, log_path = launch_server("restart")
    wait(server, log_path, "Done (", 420)
    start_clients("restart", 1, log_path)
    stop_server(server, output, log_path)

    for phase, stages in (("initial", ("initial", "reconnect")), ("restart", ("restart",))):
        server_log = content(root / (phase + "-server.console.log"))
        for stage in stages:
            for name in names:
                require(server_log.count("ODQ_FOLIA_PASS " + stage + " " + name) == 1,
                        "Missing or duplicate " + phase + " " + stage + " " + name)
        for name in names:
            require(server_log.count("ODQ_FOLIA_GUI_PASS " + phase + " " + name) == 1,
                    "The real player command did not open its quests GUI for " + name)
        for stage in stages:
            for name in names:
                require(server_log.count("ODQ_FOLIA_GUI_CLICK_PASS " + stage + " " + name) == 1,
                        "No genuine GUI Close click for " + name + " in stage " + stage)
        if phase == "initial":
            for name in names:
                require(server_log.count("ODQ_FOLIA_MINE_PASS initial " + name) == 1,
                        "No genuine block break progression for " + name)
                require(server_log.count("ODQ_FOLIA_CLAIM_PASS initial " + name) == 1,
                        "GET quest was not completed by one genuine inventory click for " + name)
                require(server_log.count("ODQ_FOLIA_REWARD " + name + " count=1") == 1,
                        "One GET quest command reward was not delivered exactly once for " + name)
                require(server_log.count("ODQ_FOLIA_REROLL_CHOICE_CLICK initial " + name) == 1,
                        "One-quest reroll choice was not clicked through the network")
                require(server_log.count("ODQ_FOLIA_REROLL_SELECT_CLICK initial " + name) == 1,
                        "Quest-to-reroll was not clicked through the network")
                require(server_log.count("ODQ_FOLIA_REROLL_PASS initial " + name) == 1,
                        "One successful daily reroll was not observed for " + name)
                require(server_log.count("ODQ_FOLIA_CRAFT_CANCEL_PASS initial " + name) == 1,
                        "Cancelled workbench result click consumed input or changed progression")
                require(server_log.count("ODQ_FOLIA_CRAFT_PASS initial " + name) == 1,
                        "Survival workbench click did not complete the CRAFT quest exactly once")
                require(server_log.count("ODQ_FOLIA_CRAFT_REWARD " + name + " count=1") == 1,
                        "Survival crafting command reward was not delivered exactly once")
                require(server_log.count("ODQ_FOLIA_CRAFT_COMPLETION initial " + name + " count=1") == 1,
                        "Survival crafting completion event did not fire exactly once")
                require(server_log.count("ODQ_FOLIA_VAULT_WITHDRAW_REJECT_PASS initial " + name) == 1,
                        "Rejected Vault reroll withdrawal changed money or allowance")
                require(server_log.count("ODQ_FOLIA_VAULT_REROLL_PASS initial " + name) == 1,
                        "Paid reroll did not withdraw seven currency units exactly once")
                require(server_log.count("ODQ_FOLIA_MONEY_RETRY_READY initial " + name) == 1,
                        "Rejected MONEY reward was not safely claimable again")
                require(server_log.count("ODQ_FOLIA_MONEY_PASS initial " + name) == 1,
                        "Actual GET money reward failed or deposited more than once")
        require("ODQ_FOLIA_FAIL" not in server_log, "Region probe detected failure")
        for line in server_log.splitlines():
            require("IllegalStateException: Asynchronous" not in line
                    and "AsyncCatcher" not in line
                    and "Thread failed main thread check" not in line,
                    "Folia reported unsafe thread access")
    for file in [root / "paper.jar", *plugins.glob("*.jar")]:
        require(sha(file) == inputs[file.name], "Input JAR was modified: " + file.name)
    load_baseline = {}
    if storage == "SQLite":
        initial_log = content(root / "initial-server.console.log")
        for name in load_names:
            matches = re.findall(
                re.escape("ODQ_FOLIA_LOAD_PASS " + name)
                + r" ticks=80 p95_ms=([0-9.]+) max_ms=([0-9.]+)",
                initial_log)
            require(len(matches) == 1,
                    "Missing or duplicate region latency metrics for " + name)
            require(initial_log.count("ODQ_FOLIA_LOAD_CLICK_PASS " + name) == 1,
                    "Missing native GUI Close click for load player " + name)
            require(initial_log.count("ODQ_FOLIA_LOAD_QUIT " + name) == 1,
                    "Load client did not cleanly quit " + name)
            load_baseline[name] = {
                "p95_tick_interval_ms": float(matches[0][0]),
                "max_tick_interval_ms": float(matches[0][1])
            }
    receipt = {
        "status": "PASS",
        "source_sha": subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip(),
        "server": "Folia 26.3", "storage": storage,
        "wire": "two 1.21.11 clients via ViaVersion/ViaBackwards 5.12.3",
        "players": names, "region_separation_blocks": 4096,
        "bounded_load": {
            "simultaneous_connected_players": 12 if storage == "SQLite" else 0,
            "extra_region_clients": len(load_names),
            "samples_per_region": 80 if storage == "SQLite" else 0,
            "measurements": load_baseline,
            "scope": "Entity-owner scheduler tick intervals only; not global TPS "
                     "or measured production capacity"
        },
        "stages": ["initial", "rapid-reconnect", "restart"],
        "checks": ["entity-region ownership", "different Folia regions",
                   "network GUI Close click", "network creative block dig + real BREAK quest progress",
                   "network GET quest click + exactly one command reward",
                   "network reroll choice + one-quest selection with daily limit",
                   "native SURVIVAL workbench craft result: cancelled first click + successful second click",
                   "four OAK_PLANKS and exactly one CRAFT quest command reward",
                   "VaultUnlocked 2.21.0 with test-only Economy service",
                   "rejected reroll withdrawal preserves money and daily limit",
                   "successful paid reroll withdraws exactly 7.0",
                   "rejected GET MONEY reward preserves quest and all totals",
                   "genuine retry GET money claim deposits exactly 12.5 once",
                   "advancement", "reroll counts", "lifetime totals",
                   "category totals", "clean player and server shutdown",
                   "SQLite-only bounded 12-player region tick baseline"],
        "inputs_sha256": inputs,
        "logs_sha256": {
            file.name: sha(file) for file in root.rglob("*.log")
        },
        "scope": "Disposable offline loopback Folia and actual connected wire clients; "
                 "native GUI close, temporary GET quest claim, reroll, STONE block-dig "
                 "and survival OAK_LOG-to-OAK_PLANKS crafting result packets trigger real "
                 "handlers; the first craft is intentionally cancelled and the second succeeds. "
                 "All temporary quest assignments are restored before persistence. "
                 "The Vault plugin is genuine, but its economy service is a disposable "
                 "CI provider, not a third-party economy account database. "
                 "Does not certify other economy providers or 26.4 Folia."
    }
    (root / "receipt.json").write_text(json.dumps(receipt, indent=2) + "\n")
    print("PASS: two connected Folia players, distant regions, rapid reconnect and " + storage + " restart")
finally:
    for process in reversed(procs):
        end(process)
    for file in sorted(root.glob("*-server.console.log")):
        print("--- " + file.name + " (tail) ---", flush=True)
        print("\n".join(content(file).splitlines()[-65:]), flush=True)
    for file in sorted((root / "clients").glob("*.log")):
        print("--- " + file.name + " ---", flush=True)
        print(content(file), flush=True)

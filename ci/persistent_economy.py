"""Isolated Paper 1.21.11 + classic/modern Vault + actual persisted economy.

Tests real Vault MONEY reroll charges, insufficient funds, quest payouts, and
a clean server restart against EssentialsX or OpenEco. Uses only fresh loopback-only players.
Never touches any production data, persistent runner directory, or credentials.
"""
import hashlib
import json
import pathlib
import shutil
import socket
import subprocess
import sys
import time
import uuid

source = pathlib.Path(sys.argv[1]).resolve()
root = pathlib.Path(sys.argv[2]).resolve()
probe = pathlib.Path(sys.argv[3]).resolve()
vault_variant = sys.argv[4] if len(sys.argv) > 4 else "unlocked"
if vault_variant not in ("unlocked", "classic", "standalone"):
    raise ValueError("Vault variant must be unlocked, classic or standalone")
vault_jar = {"unlocked": "VaultUnlocked.jar", "classic": "Vault.jar",
             "standalone": None}[vault_variant]
economy_kind = sys.argv[5] if len(sys.argv) > 5 else "essentials"
if economy_kind not in ("essentials", "openeco", "xconomy", "xmoney"):
    raise ValueError("Unknown or non-approved disposable economy provider")
if (vault_variant == "standalone") != (economy_kind == "xmoney"):
    raise ValueError("xMoney must provide its own Vault API with no separate bridge JAR")
economy_jar = {
    "essentials": "EssentialsX.jar",
    "openeco": "OpenEco.jar",
    "xconomy": "XConomy.jar",
    "xmoney": "xMoney.jar",
}[economy_kind]
client_dir = pathlib.Path(__file__).resolve().parent / "connected-client"
player_name = "ODQEcoProbe"
output_logs = {}
processes = []


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def read(path):
    return path.read_text(encoding="utf-8", errors="replace") if path.is_file() else ""


def wait(proc, logfile, marker, seconds, extras=()):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        logs = (read(logfile), *(read(extra) for extra in extras))
        require(all("ODQ_ECON_FAIL" not in s and "ODQ_WIRE_FAIL" not in s for s in logs),
                "A fixture or real economy provider failed; inspect uploaded logs")
        if marker in logs[0]:
            return
        require(proc.poll() is None, "Fixture process exited before " + marker)
        time.sleep(0.4)
    raise RuntimeError("Timed out waiting for " + marker)


def stop_process(proc):
    if proc is None or proc.poll() is not None:
        return
    proc.terminate()
    try:
        proc.wait(timeout=15)
    except subprocess.TimeoutExpired:
        proc.kill()
        proc.wait()


require(not root.exists(), "Refusing to reuse prior economy test data")
require(source != root, "Source and test directories must differ")
root.mkdir(parents=True)
plugins = root / "plugins"
plugins.mkdir()
(root / "clients").mkdir()
shutil.copyfile(source / "paper.jar", root / "paper.jar")
for jar in (source / "plugins").glob("*.jar"):
    shutil.copyfile(jar, plugins / jar.name)
require(len(list(plugins.glob("ODailyQuests-*.jar"))) == 1,
        "Expected exactly one 3.0.16 candidate")
require((plugins / economy_jar).is_file(),
        "The selected official real economy plugin is missing: " + economy_kind)
if vault_jar is not None:
    require((plugins / vault_jar).is_file(),
            "Selected standalone Vault bridge is missing: " + vault_variant)
require(sum(p.is_file() for p in (plugins / "EssentialsX.jar",
                                  plugins / "OpenEco.jar",
                                  plugins / "XConomy.jar",
                                  plugins / "xMoney.jar")) == 1,
        "Exactly one real economy plugin is allowed in the isolated fixture")
require(sum(p.is_file() for p in (plugins / "VaultUnlocked.jar", plugins / "Vault.jar"))
        == (0 if economy_kind == "xmoney" else 1),
        "Exactly one Vault bridge except for self-providing xMoney (zero bridge JARs)")
shutil.copyfile(probe, plugins / "ODQPersistentEconomyProbe.jar")

config = plugins / "ODailyQuests" / "config.yml"
config.parent.mkdir()
defaults = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/config.yml"
raw = defaults.read_text(encoding="utf-8")
require("reroll_cost:" not in raw, "Unexpected default reroll configuration")
config.write_text(raw + "\nreroll_cost:\n  enabled: true\n"
                  "  type: MONEY\n  amount: 7.0\n", encoding="utf-8")
(root / "eula.txt").write_text("eula=true\n")
player_id = str(uuid.UUID(bytes=hashlib.md5(
    ("OfflinePlayer:" + player_name).encode()).digest(), version=3))
(root / "whitelist.json").write_text(json.dumps(
    [{"uuid": player_id, "name": player_name}]) + "\n")
with socket.socket() as sock:
    sock.bind(("127.0.0.1", 0))
    port = sock.getsockname()[1]
(root / "server.properties").write_text(
    f"server-ip=127.0.0.1\nserver-port={port}\nonline-mode=false\n"
    "white-list=true\nenforce-whitelist=true\nenforce-secure-profile=false\n"
    "level-type=minecraft:flat\ngenerate-structures=false\n"
    "max-players=1\nspawn-protection=0\nview-distance=2\nsimulation-distance=2\n"
    "pause-when-empty-seconds=-1\nenable-rcon=false\nenable-query=false\n"
)
inputs = {f.name: digest(f) for f in (root / "plugins").glob("*.jar")}
inputs["paper.jar"] = digest(root / "paper.jar")

try:
    for phase in ("initial", "restart"):
        server_path = root / (phase + "-server.console.log")
        client_path = root / "clients" / (phase + "-client.console.log")
        output_logs[phase] = (server_path, client_path)
        server = client = None
        with server_path.open("wb") as server_log, client_path.open("wb") as client_log:
            try:
                server = subprocess.Popen(
                    ["java", "-Dodq.persistent.economy.probe=true",
                     "-Dodq.persistent.economy.phase=" + phase,
                     "-Dodq.persistent.economy.provider=" + economy_kind,
                     "-Xms512M", "-Xmx2G", "-jar", "paper.jar", "--nogui"],
                    cwd=root, stdin=subprocess.PIPE, stdout=server_log,
                    stderr=subprocess.STDOUT)
                processes.append(server)
                wait(server, server_path, "Done (", 420)
                require("Starting minecraft server version 1.21.11" in read(server_path),
                        "Economy fixture loaded the wrong Minecraft version")
                wait(server, server_path, "ODQ_ECON_BOOT " + phase, 20)
                client = subprocess.Popen(
                    ["node", str(client_dir / "client.js"), str(port), player_name],
                    cwd=client_dir, stdin=subprocess.PIPE, stdout=client_log,
                    stderr=subprocess.STDOUT)
                processes.append(client)
                wait(client, client_path, "ODQ_WIRE_LOGIN 1.21.11 " + player_name, 90,
                     (server_path,))
                wait(server, server_path, "ODQ_ECON_PASS " + phase, 120, (client_path,))
                client.stdin.write(b"quit\n")
                client.stdin.flush()
                require(client.wait(timeout=40) == 0, "Real wire player did not quit cleanly")
                wait(server, server_path, "ODQ_ECON_QUIT " + phase, 45)
                server.stdin.write(b"stop\n")
                server.stdin.flush()
                require(server.wait(timeout=120) == 0, "Economy provider did not shut down cleanly")
                require("ODQ_ECON_FAIL" not in read(server_path),
                        "Persistent economy fixture reported failure")
            finally:
                stop_process(client)
                stop_process(server)
        if phase == "initial":
            if economy_kind == "essentials":
                userdata = root / "plugins" / "Essentials" / "userdata" / (player_id + ".yml")
                require(userdata.is_file() and userdata.stat().st_size > 0,
                        "EssentialsX did not persist the real account to disk")
            else:
                # OpenEco and XConomy are independent SQLite-backed real
                # economy providers. Check THEIR default on-disk store, never
                # a generic file that might belong to another installed plugin.
                if economy_kind == "openeco":
                    candidates = [
                        root / "plugins" / folder / "economy.db"
                        for folder in ("openeco", "OpenEco")
                    ]
                elif economy_kind == "xmoney":
                    # Official xMoney 1.0.1 documentation: SQLite balances
                    # and ledger are stored in plugins/xMoney/money.db.
                    candidates = [
                        root / "plugins" / folder / "money.db"
                        for folder in ("xMoney", "xmoney")
                    ]
                else:
                    # From XConomy 2.26.3 source: getPDataFolder()
                    # is plugins/XConomy/playerdata, which owns data.db.
                    candidates = [
                        root / "plugins" / folder / "playerdata" / "data.db"
                        for folder in ("XConomy", "xconomy")
                    ]
                sqlite = [path for path in candidates if path.is_file()]
                require(len(sqlite) == 1 and sqlite[0].stat().st_size > 100,
                        economy_kind + " did not persist its default SQLite database")
                require(sqlite[0].read_bytes()[:16] == b"SQLite format 3" + bytes([0]),
                        economy_kind + " persisted storage is not a SQLite database")
            require((root / "plugins" / "ODailyQuests").is_dir(),
                    "ODailyQuests did not persist its own data directory")
        print("PASS: actual " + economy_kind + " Vault economy " + phase
              + " and clean restart lifecycle", flush=True)
finally:
    for p in processes:
        stop_process(p)
    for phase, (server_log, client_log) in output_logs.items():
        print("--- " + phase + " server (tail) ---\n"
              + "\n".join(read(server_log).splitlines()[-90:]), flush=True)
        print("--- " + phase + " wire client ---\n" + read(client_log), flush=True)

for phase, (server_path, client_path) in output_logs.items():
    server_log = read(server_path)
    client_log = read(client_path)
    require(server_log.count("ODQ_ECON_PASS " + phase) == 1,
            "Missing or duplicate real-provider phase: " + phase)
    require(server_log.count("ODQ_ECON_QUIT " + phase) == 1,
            "Missing clean player quit: " + phase)
    require("ODQ_WIRE_LOGIN 1.21.11 " + player_name in client_log
            and "ODQ_WIRE_QUIT " + player_name in client_log,
            "Missing native client lifecycle: " + phase)
require("insufficientRejected=true charged=7.0 payout=12.5 balance=105.5"
        in read(output_logs["initial"][0]), "Initial real economy amounts incorrect")
require("persisted=105.5" in read(output_logs["restart"][0]),
        "Restart did not recover balance from third-party account file")
require(read(output_logs["initial"][0]).count("ODQ_ECON_SWITCH_PASS initial") == 1,
        "Late CMI-style provider adoption or cross-economy refund guard was not verified")
for marker in ("ODQ_ECON_UNCERTAIN_WITHDRAW_PASS initial",
               "ODQ_ECON_UNCERTAIN_DEPOSIT_PASS initial",
               "ODQ_ECON_NULL_WITHDRAW_PASS initial",
               "ODQ_ECON_NULL_DEPOSIT_PASS initial",
               "ODQ_ECON_REJECTED_PASS initial"):
    require(read(output_logs["initial"][0]).count(marker) == 1,
            "Missing or duplicate provider exception/refusal verification: " + marker)
require(all(digest(root / filename) == expected
            if filename == "paper.jar" else digest(plugins / filename) == expected
            for filename, expected in inputs.items()),
        "Downloaded server or plugin binary changed during fixture")

(root / "receipt.json").write_text(json.dumps({
    "status": "PASS",
    "source": subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip(),
    "server": "Paper 1.21.11 (official stable build)",
    "economy": {
        "essentials": "Official EssentialsX 2.22.0, persisted default userdata",
        "openeco": "Official OpenEco 1.7.0, persisted default SQLite database",
        "xconomy": "Official XConomy Paper 2.26.3, persisted default SQLite data.db",
        "xmoney": "Official xMoney 1.0.1, built-in Vault API, persisted SQLite money.db",
    }[economy_kind],
    "vault": {"unlocked": "Official VaultUnlocked 2.21.0",
              "classic": "Official classic Vault 1.7.3",
              "standalone": "No separate Vault JAR; xMoney provides the standard API"}[vault_variant],
    "variant": vault_variant,
    "wire": "real 1.21.11 offline/whitelisted loopback client",
    "phases": ["initial", "restart"],
    "checks": [
        "ODailyQuests uses actual " + economy_kind + " Vault Economy service",
        *([ "zero external Vault or VaultUnlocked plugin JARs loaded",
            "xMoney itself provides the Vault API and Economy service" ]
          if economy_kind == "xmoney" else []),
        "insufficient-funds paid reroll does not debit balance",
        "ODailyQuests paid MONEY reroll debits 7.0",
        "ODailyQuests MONEY quest payout deposits 12.5",
        "initial final balance 105.5",
        "late CMI-style provider registration adopted through Vault services",
        "charged provider identity retained through service change",
        "cross-provider automatic refund blocked; fixture reconciled deliberately",
        "provider commits reroll withdrawal then throws: UNCONFIRMED, exactly one charge, manual reconciliation",
        "provider commits MONEY reward then throws: UNCONFIRMED, exactly one deposit, manual reconciliation",
        "provider charges and returns null: unconfirmed withdrawal, no blind refund, manual reconciliation",
        "provider credits and returns null: UNCONFIRMED reward, no duplicate replay",
        "definite provider refusal for debit and deposit leaves real balance unchanged",
        "all fault injection runs on a disposable Vault service backed by a real " + economy_kind + " account",
        "clean shutdown writes third-party economy account to disk",
        "restarted server reads same persisted balance of 105.5",
    ],
    "inputs_sha256": inputs,
    "logs_sha256": {
        phase: {"server": digest(paths[0]), "client": digest(paths[1])}
        for phase, paths in output_logs.items()
    },
    "limitations": "Tests real provider API settlement and durable account storage, not full native GET quest GUI or production full-stack TPS.",
}, indent=2) + "\n", encoding="utf-8")
print("PASS: " + economy_kind + " real-provider persistence across restart with "
      + vault_variant + " Vault", flush=True)

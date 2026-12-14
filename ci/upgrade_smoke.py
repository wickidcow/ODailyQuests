"""Verify an actual released 3.0.15 -> candidate 3.0.16 upgrade.

Only disposable loopback Paper 26.3 worlds are used. The first server
runs the released, SHA-256-pinned JAR and saves genuine player state. A full
backup is made before replacing only the plugin JAR; the second server must
read the exact old state using the unchanged old config and quest files.

For historical MySQL only, the original 3.0.15 JAR is given an external
Connector/J using a CI-only JVM agent. This does NOT alter the old plugin
or make the candidate use that driver: 3.0.16 must load its own one.
"""
import hashlib
import json
import pathlib
import shutil
import socket
import sqlite3
import subprocess
import sys
import time
import uuid
import zipfile

source = pathlib.Path(sys.argv[1]).resolve()
prior_clients = pathlib.Path(sys.argv[2]).resolve()
old_jar = pathlib.Path(sys.argv[3]).resolve()
probe_jar = pathlib.Path(sys.argv[4]).resolve()
root = pathlib.Path(sys.argv[5]).resolve()
storage = sys.argv[6]
legacy_agent = pathlib.Path(sys.argv[7]).resolve() if storage == "MySQL" and len(sys.argv) > 7 else None
mysql_driver = pathlib.Path(sys.argv[8]).resolve() if storage == "MySQL" and len(sys.argv) > 8 else None
here = pathlib.Path(__file__).resolve().parent
client_dir = here / "connected-client"
player = "ODQCrateProbe"
old_sha = "37571a32b40ab234b462da0f3ded1028da43050a860a485eff411a14cdf56250"

def require(condition, message):
    if not condition:
        raise RuntimeError(message)

def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

def log(path):
    return path.read_text(encoding="utf-8", errors="replace") if path.exists() else ""

def wait(process, path, marker, seconds, other=None):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        logs = log(path) + (log(other) if other is not None else "")
        require("ODQ_UPGRADE_FAIL" not in logs and "ODQ_WIRE_FAIL" not in logs,
                "Upgrade fixture signaled failure; inspect uploaded logs")
        if marker in log(path):
            return
        require(process.poll() is None, "Process exited before " + marker)
        time.sleep(0.35)
    raise RuntimeError("Timed out waiting for " + marker)

def terminate(proc):
    if proc is None or proc.poll() is not None:
        return
    proc.terminate()
    try:
        proc.wait(timeout=15)
    except subprocess.TimeoutExpired:
        proc.kill()
        proc.wait(timeout=15)

require(storage in ("YAML", "SQLite", "MySQL"),
        "Historical upgrade fixture supports only YAML, SQLite and MySQL")
require(len(sys.argv) == (9 if storage == "MySQL" else 7),
        "MySQL historical upgrade must supply exact CI-only javaagent and Connector/J paths")
if storage == "MySQL":
    require(legacy_agent.is_file(), "External legacy JDBC javaagent is missing")
    require(mysql_driver.is_file() and mysql_driver.name == "mysql-connector-j-26.10.0.jar",
            "External legacy driver must be official Connector/J 26.10.0")
require(not root.exists(), "Refusing to reuse any existing upgrade test files")
require(digest(old_jar) == old_sha, "Published v3.0.15 JAR digest mismatch")
require(json.loads((source / "paper-build.json").read_text())["channel"] == "STABLE",
        "Only use official stable Paper 26.3 for the upgrade test")
new_jar = list((source / "plugins").glob("ODailyQuests-*.jar"))
require(len(new_jar) == 1, "Expected exactly one candidate ODailyQuests JAR")
require(old_jar != new_jar[0], "Old/new JAR paths must differ")
require(probe_jar.is_file(), "Test-only upgrade probe plugin missing")

plugins = root / "plugins"
plugins.mkdir(parents=True)
(root / "clients").mkdir()
shutil.copyfile(source / "paper.jar", root / "paper.jar")
shutil.copyfile(probe_jar, plugins / "ODQUpgradeRuntimeProbe.jar")
for plugin_name in ("ViaVersion", "ViaBackwards"):
    source_jar = prior_clients / "plugins" / (plugin_name + ".jar")
    require(source_jar.is_file(), "Missing already-pinned wire client translator: " + plugin_name)
    shutil.copyfile(source_jar, plugins / source_jar.name)

old_target = plugins / "ODailyQuests3.0.15.jar"
new_target = plugins / "ODailyQuests3.0.16.jar"
shutil.copyfile(old_jar, old_target)
data_folder = plugins / "ODailyQuests"
if storage in ("YAML", "MySQL"):
    # Obtain the *genuine published 3.0.15* config resource. The old
    # plugin must create the real data with only storage credentials changed.
    with zipfile.ZipFile(old_jar) as jar:
        require("config.yml" in jar.namelist(), "Old JAR has no config.yml")
        original = jar.read("config.yml").decode("utf-8")
    existing = 'storage_mode: "SQLite"'
    require(original.count(existing) == 1, "Unknown 3.0.15 storage config")
    original = original.replace(existing, 'storage_mode: "' + storage + '"')
    if storage == "MySQL":
        for needle, replacement in (
            ('name: "MyDatabase"', 'name: "odq_test"'),
            ('user: "admin"', 'user: "odq_test"'),
            ('password: "1234"', 'password: "ci_only_test"'),
            ('port: 3306', 'port: 13307'),
        ):
            require(original.count(needle) == 1,
                    "Published 3.0.15 MySQL config layout changed: " + needle)
            original = original.replace(needle, replacement)
    data_folder.mkdir(parents=True)
    (data_folder / "config.yml").write_text(original, encoding="utf-8")

player_uuid = str(uuid.UUID(
    bytes=hashlib.md5(("OfflinePlayer:" + player).encode()).digest(), version=3))
(root / "whitelist.json").write_text(
    json.dumps([{"uuid": player_uuid, "name": player}]) + "\n")
(root / "eula.txt").write_text("eula=true\n")
with socket.socket() as sock:
    sock.bind(("127.0.0.1", 0))
    port = sock.getsockname()[1]
(root / "server.properties").write_text(
    f"server-ip=127.0.0.1\nserver-port={port}\nonline-mode=false\n"
    "white-list=true\nenforce-whitelist=true\nenforce-secure-profile=false\n"
    "max-players=5\nspawn-protection=0\nview-distance=2\nsimulation-distance=2\n"
    "level-type=minecraft:flat\ngenerate-structures=false\n"
    "pause-when-empty-seconds=-1\nenable-rcon=false\nenable-query=false\n")

sha_inputs = {
    "Paper-26.3.jar": digest(root / "paper.jar"),
    "ODailyQuests3.0.15.jar": digest(old_jar),
    "ODailyQuests3.0.16.jar": digest(new_jar[0]),
    "ODQUpgradeRuntimeProbe.jar": digest(probe_jar),
    **{name + ".jar": digest(plugins / (name + ".jar"))
       for name in ("ViaVersion", "ViaBackwards")},
    **({"LegacyMySQLDriverAgent.jar": digest(legacy_agent),
        "mysql-connector-j-26.10.0.jar": digest(mysql_driver)}
       if storage == "MySQL" else {}),
}
(root / "input-sha256.json").write_text(json.dumps(sha_inputs, indent=2) + "\n")

def run_stage(phase):
    server_log = root / (phase + "-server.console.log")
    client_log = root / "clients" / (phase + "-player.log")
    sout = server_log.open("wb")
    cout = client_log.open("wb")
    server = client = None
    try:
        command = ["java", "-Dodq.upgrade.probe=true", "-Dodq.upgrade.phase=" + phase]
        if storage == "MySQL" and phase == "before":
            # Unmodified v3.0.15 has no bundled JDBC driver. The CI-only
            # agent loads the pinned external JAR into an ancestor loader.
            # Deliberately DO NOT attach this to upgraded v3.0.16.
            command.append("-javaagent:" + str(legacy_agent) + "=" + str(mysql_driver))
        command.extend(["-Xms512M", "-Xmx2G", "-jar", "paper.jar", "--nogui"])
        server = subprocess.Popen(
            command, cwd=root, stdin=subprocess.PIPE, stdout=sout, stderr=subprocess.STDOUT)
        wait(server, server_log, "Done (", 420)
        if storage == "MySQL":
            marker = "ODQ_LEGACY_MYSQL_AGENT_READY connector=26.10.0"
            if phase == "before":
                require(marker in log(server_log),
                        "Unmodified v3.0.15 did not receive the external JDBC driver")
            else:
                require(marker not in log(server_log),
                        "3.0.16 incorrectly inherited the CI-only legacy JDBC javaagent")
        require("Starting minecraft server version 26.3" in log(server_log),
                "Wrong real Paper server build")
        expected_version = "3.0.15" if phase == "before" else "3.0.16"
        require("ODQ_UPGRADE_BOOT phase=" + phase + " odailyquests=" + expected_version
                in log(server_log), "Wrong real plugin JAR, or test-only probe was not enabled")
        client = subprocess.Popen(
            ["node", str(client_dir / "client.js"), str(port), player],
            cwd=client_dir, stdin=subprocess.PIPE, stdout=cout, stderr=subprocess.STDOUT)
        wait(client, client_log, "ODQ_WIRE_LOGIN 1.21.11", 90, server_log)
        marker = "ODQ_UPGRADE_SAVED before" if phase == "before" else "ODQ_UPGRADE_VERIFIED after"
        wait(server, server_log, marker, 180, client_log)
        client.stdin.write(b"quit\n")
        client.stdin.flush()
        require(client.wait(timeout=40) == 0, "Player did not disconnect cleanly")
        wait(server, server_log, "ODQ_UPGRADE_QUIT " + phase, 45, client_log)
        wait(server, server_log, player + "'s data saved.", 80, client_log)
        server.stdin.write(b"stop\n")
        server.stdin.flush()
        require(server.wait(timeout=90) == 0, "The " + phase + " server did not stop cleanly")
    finally:
        terminate(client)
        terminate(server)
        sout.close()
        cout.close()
        print("--- " + phase + " server output (tail) ---", flush=True)
        print("\n".join(log(server_log).splitlines()[-65:]), flush=True)
        print("--- " + phase + " client output ---", flush=True)
        print(log(client_log), flush=True)

def mysql_rows(table):
    """Read count from the disposable local MySQL schema only."""
    require(storage == "MySQL", "MySQL query outside the isolated MySQL fixture")
    require(table in ("odq_player", "odq_progression", "odq_player_category_stats"),
            "Unexpected SQL table name")
    result = subprocess.run(
        ["docker", "exec", "-e", "MYSQL_PWD=ci_only_test", "odq-ci-upgrade-mysql",
         "mysql", "--protocol=tcp", "--host=127.0.0.1", "--user=odq_test",
         "--database=odq_test", "--silent", "--skip-column-names",
         "-e", "SELECT COUNT(*) FROM " + table
               + " WHERE player_uuid='" + player_uuid + "'"],
        check=True, capture_output=True, text=True)
    return int(result.stdout.strip())


def mysql_dump(destination):
    """Create a real SQL backup from MySQL 8.4, not reconstructed fake rows."""
    require(storage == "MySQL", "MySQL dump outside the isolated fixture")
    result = subprocess.run(
        ["docker", "exec", "-e", "MYSQL_PWD=ci_only_test", "odq-ci-upgrade-mysql",
         "mysqldump", "--protocol=tcp", "--host=127.0.0.1", "--user=odq_test",
         "--single-transaction", "--skip-lock-tables", "--no-tablespaces",
         "--skip-comments", "--skip-dump-date", "odq_test"],
        check=True, capture_output=True)
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_bytes(result.stdout)
    require(destination.stat().st_size > 1024
            and b"odq_player" in result.stdout
            and b"odq_progression" in result.stdout
            and player_uuid.encode() in result.stdout,
            "No genuine legacy MySQL records in database dump")


try:
    run_stage("before")
    require(data_folder.is_dir() and (data_folder / "config.yml").is_file(),
            "v3.0.15 did not initialize its original config")
    config = data_folder / "config.yml"
    settings = config.read_text(encoding="utf-8")
    # The genuine 3.0.15 updater rewrites config.yml as Bukkit YAML,
    # typically removing double quotes. Check the *effective* mode, not
    # a formatting detail of the originally bundled config resource.
    mode_lines = [line for line in settings.splitlines()
                  if line.startswith("storage_mode:")]
    require(len(mode_lines) == 1, "Expected exactly one storage_mode in old config")
    actual_mode = (mode_lines[0].split(":", 1)[1]
                   .split("#", 1)[0].strip().strip("'\""))
    require(actual_mode.upper() == storage.upper(),
            "3.0.15 changed storage backend unexpectedly: " + actual_mode)
    # Preserve an owner-style custom comment across the actual upgrade.
    owner_marker = "# ODQ_CI_OWNER_CUSTOM_CONFIGURATION_MUST_SURVIVE_UPGRADE"
    require(owner_marker not in settings, "Owner test marker existed before fixture")
    config.write_text(settings + "\n" + owner_marker + "\n", encoding="utf-8")
    stored_path = None if storage == "MySQL" else data_folder / (
        "progression.yml" if storage == "YAML" else "database.db")
    mysql_before = None
    old_mysql_counts = None
    if storage == "MySQL":
        old_mysql_counts = {table: mysql_rows(table)
                            for table in ("odq_player", "odq_progression",
                                          "odq_player_category_stats")}
        require(old_mysql_counts["odq_player"] == 1
                and old_mysql_counts["odq_progression"] > 0,
                "Actual unmodified 3.0.15 never persisted its MySQL player records")
        mysql_before = root / "pre-upgrade-backup" / "mysql-v3.0.15.sql"
        mysql_dump(mysql_before)
    else:
        require(stored_path.is_file() and stored_path.stat().st_size > 0,
                "3.0.15 did not persist genuine " + storage + " player records")
        if storage == "YAML":
            require(player_uuid in log(stored_path), "Old YAML has no player UUID")
        else:
            with sqlite3.connect("file:" + str(stored_path) + "?mode=ro", uri=True) as conn:
                require(conn.execute("PRAGMA integrity_check").fetchone()[0] == "ok",
                        "Old SQLite database is corrupt")
                require(any(conn.execute("SELECT 1 FROM " + name + " LIMIT 1").fetchone()
                            for (name,) in conn.execute(
                                "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'")),
                        "Old SQLite tables have no player data")

    backup = root / "pre-upgrade-backup" / "ODailyQuests"
    shutil.copytree(data_folder, backup)
    backup_hashes = {
        str(p.relative_to(data_folder)): digest(p)
        for p in data_folder.rglob("*") if p.is_file()
    }
    backup_mysql_sha = digest(mysql_before) if storage == "MySQL" else None
    require(all(digest(backup / relative) == file_hash
                for relative, file_hash in backup_hashes.items()),
            "Complete pre-upgrade backup did not match source")

    # Replace ONLY the executable JAR after a clean stop. Preserve world and
    # every ODailyQuests config/quest/player data file created by 3.0.15.
    old_target.unlink()
    shutil.copyfile(new_jar[0], new_target)
    require(len(list(plugins.glob("ODailyQuests*.jar"))) == 1,
            "An old and new plugin JAR were installed simultaneously")
    run_stage("after")
    mysql_after = None
    if storage == "MySQL":
        require(all(mysql_rows(table) == expected
                    for table, expected in old_mysql_counts.items()),
                "3.0.16 changed genuine pre-existing MySQL player row counts")
        mysql_after = root / "after-mysql-v3.0.16.sql"
        mysql_dump(mysql_after)
        require(digest(mysql_before) == backup_mysql_sha,
                "Immutable legacy MySQL backup changed during the upgrade")
    require(owner_marker in config.read_text(encoding="utf-8"),
            "Upgrade overwrote the server owner's custom config")
    require(all(digest(backup / relative) == file_hash
                for relative, file_hash in backup_hashes.items()),
            "Pre-upgrade immutable backup was modified")
    require("ODQ_UPGRADE_FAIL" not in log(root / "after-server.console.log"),
            "Candidate upgrade probe failed")

    receipt = {
        "status": "PASS",
        "candidate_source_sha": subprocess.check_output(
            ["git", "rev-parse", "HEAD"], text=True).strip(),
        "release_version": "3.0.15",
        "candidate_version": "3.0.16",
        "server": "Paper 26.3 STABLE",
        "storage": storage,
        "wire": "real offline 1.21.11 client via pinned ViaVersion/ViaBackwards 5.12.3",
        "old_release_sha256": old_sha,
        "checks": [
            "actual old 3.0.15 server created and saved player progress",
            "old data and custom config backed up byte-for-byte before replacement",
            "only the plugin JAR was replaced before second launch",
            "same UUID, timestamp, quest count/order/category/index, requirements",
            "progress, completion, selected requirement and resolved reward amounts",
            "lifetime totals, daily rerolls and category totals preserved on 3.0.16",
            "original config owner comment and backup preserved",
            "clean old/new player logouts and server stops",
            *([
                "unmodified real published 3.0.15 created genuine MySQL rows",
                "external Connector/J injected via test-only JVM agent for 3.0.15 ONLY",
                "untouched 3.0.16 loaded its own declared MySQL library without JVM agent",
                "pre-upgrade MySQL dump preserved and SHA-256 checked",
                "same old player rows preserved after new JAR completes",
            ] if storage == "MySQL" else []),
        ],
        "inputs_sha256": sha_inputs,
        "backup_input_sha256": backup_hashes,
        "persisted_before_sha256": (backup_mysql_sha if storage == "MySQL"
                                    else backup_hashes.get(stored_path.name)),
        "persisted_after_sha256": (digest(mysql_after) if storage == "MySQL"
                                   else digest(stored_path)),
        "legacy_mysql_counts": old_mysql_counts,
        "legacy_driver_external_only": storage == "MySQL",
        "logs_sha256": {
            p.name: digest(p) for p in root.glob("*-server.console.log")
        },
        "scope": "Disposable local upgrade test only, no production inventory or actual user data"
    }
    (root / "receipt.json").write_text(json.dumps(receipt, indent=2) + "\n")
    print("PASS: released 3.0.15 -> candidate 3.0.16 " + storage
          + " player-data upgrade on stable Paper 26.3")
except Exception:
    print("FAIL: released 3.0.15 -> candidate 3.0.16 " + storage
          + " upgrade. Inspect preserved isolated logs and backup.", flush=True)
    raise

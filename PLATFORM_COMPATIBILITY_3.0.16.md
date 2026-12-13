# ODailyQuests platform verification — v3.0.16 candidate

Minecraft **1.21.11** is the minimum supported version. The plugin keeps
`api-version: 1.21.11` and Java 21 classfile bytecode. Minecraft 26.x servers
require a Java 25 runtime, even though the plugin targets Java 21 bytecode.

## Evidence and limits (13 December 2026)

| Server | Version | Evidence | Status |
| --- | --- | --- | --- |
| Paper | 1.21.11 | API compile + real-server startup/Doctor on Java 21 | PASS (c775a5e) |
| Paper | 26.3 | API compile, runtime smoke, connected ExcellentCrates 7.3 pipeline | PASS (c775a5e) |
| Paper | 26.4 | API compile + alpha server startup/Doctor | PASS, experimental (c775a5e) |
| Purpur | 26.4 | Experimental vendor server startup/Doctor | PASS, experimental (c775a5e) |
| Folia | 26.3 | Official startup/Doctor (8a19d2f); two-client SQLite/YAML lifecycle now added | Startup PASS; connected tests pending CI |
| Folia | 26.4 | No official published build confirmed | Not yet testable |
| Leaf | 26.3 | Experimental vendor release startup/Doctor, with first-launch bootstrap | PASS, experimental (c775a5e) |
| Leaf | 26.4 | No official published build confirmed | Not yet testable |

Version sources: https://papermc.io/downloads/paper ,
https://papermc.io/downloads/folia ,
https://purpurmc.org/downloads ,
https://github.com/Winds-Studio/Leaf/releases .

## CI contract

- Compile against the Paper 1.21.11, 26.2, 26.3 and 26.4 APIs, emit Java 21
  bytecode (classfile major version 65).
- Run existing Paper smoke tests on 1.21.11, 26.3, and 26.4, including selected
  legacy and v7 ExcellentCrates scenarios. The 1.21.11 real-server smoke uses
  Java 21, rather than relying only on a classfile compatibility check.
- A connected Paper 26.3 player exercises real ExcellentCrates v7 pipelines
  and a plugin command reward. The test asserts that cancelled, stale and
  duplicate completions cannot pay rewards and that a valid completion pays
  once. This is **not** a test of client GUI interactions or Folia multi-region behavior.
- Reuse the same built plugin JAR to test available Purpur 26.4, Folia 26.3
  and Leaf 26.3 releases. Download from official sources, verify published
  checksums, start isolated worlds, inspect `/dqadmin doctor`, and stop cleanly.
- Leaf is a two-stage launcher (QuantumLeaper). The smoke harness generates
  the initial `leaf-loader.yml` before launching its actual server.
- Avoid duplicate full CI on feature-branch pushes and pull requests.
- **Do not claim 26.4 Folia or Leaf testing** based on a 26.3 server JAR.
  Add 26.4 coverage only when the vendors publish testable builds.
- Startup/Doctor testing is not complete multiplayer gameplay verification.
  Folia additionally needs players in independent regions, quest and reward
  transactions, reload/restart tests, and no thread-ownership exceptions.

## Evidence

Latest completed CI on PR #15 commit `8a19d2f`:
- Build and JUnit: https://github.com/wickidcow/ODailyQuests/actions/runs/49141266604
- Paper API matrix (1.21.11, 26.2, 26.3, 26.4):
  https://github.com/wickidcow/ODailyQuests/actions/runs/49141266627
- Real-server startup/Doctor, Leaf bootstrap, Folia 26.3 and connected
  ExcellentCrates: https://github.com/wickidcow/ODailyQuests/actions/runs/49141266595

The two-client Folia lifecycle fixture and range-restoration fixes are new;
CI must rerun on the next candidate commit before making any new claims.

## Additional persistence hardening (unverified candidate patch)

- Capture fixed player progression values on the caller's event thread rather
  than retaining live quest maps across asynchronous saves.
- FIFO writes prevent a reconnect's load dispatch from overtaking its earlier
  logout save. Drain before reload/shutdown, and abort reload on write errors.
- The YAML writer uses temporary-file replacement. The YAML loader snapshots
  the player's subtree under the same monitor to avoid reading partial writes.
- Isolated JUnit tests cover snapshot immutability, FIFO ordering, and YAML
  round trips. **Full restart/rapid-reconnect tests for SQL and Folia remain
  outstanding**; current smoke tests alone do not certify them.
- Earlier persistence changes have passed the matrix on `8a19d2f`.
  The new two-client Folia and YAML-range changes require their own CI pass.

## Region-safe login and reconnect hardening (pending CI)

- Per-player generation tickets prevent old asynchronous login callbacks from
  overwriting newer player sessions after logout, reconnect or reload.
- YAML and SQL database reads now use the ordered persistence queue; the
  configured SQL delay is scheduled on the player's entity scheduler before
  enqueuing. Bukkit player access, quest selection and UI notifications occur
  only in the player's owning region callback.
- SQL errors do not reset player progression; malformed progression.yml blocks
  loading rather than silently replacing player records.
- New JUnit tests verify session invalidation, SQLite player/quest/category
  data reads, YAML snapshot copies and rejecting corrupted YAML.
- **These changes are candidates until the new PR head passes CI.** A
  connected multi-region Folia player test and rapid-reconnect/restart
  on actual test copies are still required for production certification.

## Two-player Folia 26.3 lifecycle fixture (candidate)

The existing `fork-smoke` Folia job reuses its downloaded server JAR,
compiles a **test-only** plugin and connects two whitelisted 1.21.11 wire
clients (ViaVersion/ViaBackwards 5.12.3). Each player is teleported to
a different region 4096 blocks apart. Checks run through the player's
entity scheduler and assert `Bukkit.isOwnedByCurrentRegion(player)`
is true and the other player's region is not owned by that thread.

Each player changes one assigned quest's advancement, reroll count and
lifetime/category totals. Both disconnect and rapidly reconnect, then the
server restarts and they reconnect again. All values must match after
each reload in **both SQLite and YAML storage modes**. Test artifacts
include client/server logs, pinned input hashes and a result receipt.

The fixture does **not** claim natural crafting input, a normal GUI
click, MySQL persistence or Minecraft 26.4 Folia availability. Failures
must block release until analyzed.

## Owner acceptance checklist

Make a backup of the `plugins/ODailyQuests/` directory. On a separate test
server with the exact Minecraft version, install the candidate JAR, run
`/dqadmin doctor`, finish and claim a quest reward, restart, and verify
streaks, community progress, and player quest data are intact. Run
ExcellentCrates cases only where its dependencies support that server version.

# ODailyQuests 3.0.16 — compatibility and verification

Minecraft **1.21.11** remains the minimum, with `api-version: 1.21.11` and
Java **21** classfile bytecode. Minecraft 26.x servers use Java **25**.

## Last fully verified commit: `df2a920` — 13 December 2026

| Server | Tested version | Evidence | Status |
| --- | --- | --- | --- |
| Paper | 1.21.11 | Startup, Doctor, legacy ExcellentCrates, Java 21 | PASS |
| Paper | 26.3 | Startup, Doctor, native connected-player ExcellentCrates 7.3, cancelled/stale/duplicate reward cases | PASS |
| Paper | 26.4 | API compilation, experimental server startup and Doctor | PASS (experimental) |
| Purpur | 26.4 | Experimental server startup and Doctor | PASS (experimental) |
| Folia | 26.3 | Two connected 1.21.11 clients 4,096 blocks apart, correct region ownership, SQLite **and YAML** rapid reconnect + restart | PASS |
| Folia | 26.4 | No vendor build confirmed in this CI test matrix | NOT TESTED |
| Leaf | 26.3 | Startup, Doctor, first-run QuantumLeaper bootstrap | PASS (experimental) |
| Leaf | 26.4 | No vendor build confirmed in this CI test matrix | NOT TESTED |

Evidence for `df2a920`:
- Build and unit tests: https://github.com/wickidcow/ODailyQuests/actions/runs/49143131897
- Four API compile targets and bytecode: https://github.com/wickidcow/ODailyQuests/actions/runs/49143131767
- 10/10 runtime jobs, including two-player Folia and real crate pipeline:
  https://github.com/wickidcow/ODailyQuests/actions/runs/49143131730

## New candidate verification pending current-head CI

The new candidate adds a disposable MySQL 8.4 server, the same Folia
two-player reconnect/restart workload in **MySQL** storage mode, and a
real player-command-to-quests-GUI-open check for each connected Folia
player. It also declares MySQL Connector/J 26.10.0 at plugin runtime
and routes failed console-command reward messages to the player's
owning entity scheduler.

Each test server is loopback-only, offline, whitelisted to the two
fixed test clients, and uses a fresh world; MySQL binds only
`127.0.0.1:13306`, has dummy fixture credentials and no mounted
production database. CI captures input hashes, console/client logs and
per-storage receipts; test probe classes are never packaged in the
production plugin JAR.

**Do not interpret a passing start/Doctor smoke as full gameplay certification.**
The two-player probe changes one assigned progression in memory;
the new GUI check invokes the real player command and verifies an
opened menu, but does not simulate physical inventory clicks, crafting
or mining packets. The MySQL test must actually pass before claiming
that storage backend. Release only after reviewing remaining
production behavior in isolated copies.

## Remaining owner checks

Back up `plugins/ODailyQuests/` and verify the candidate on a disposable
server with the exact Paper/Purpur/Folia/Leaf version in use. Test
crafting, mining and quest rewards, menu interactions, quest renewal,
reload, reconnect, clean restart, and any connected economy/reward
plugins. Folia/Leaf **26.4** need their actual published builds before
version-specific runtime claims can be made.

References: https://papermc.io/downloads/paper ,
https://papermc.io/downloads/folia ,
https://purpurmc.org/downloads ,
https://github.com/Winds-Studio/Leaf/releases .

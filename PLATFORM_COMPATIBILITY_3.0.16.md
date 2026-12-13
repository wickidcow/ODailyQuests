# ODailyQuests 3.0.16 — compatibility and verification

Minecraft **1.21.11** remains the minimum, with `api-version: 1.21.11` and
Java **21** classfile bytecode. Minecraft 26.x servers use Java **25**.

## Last fully verified commit: `9dad18d` — 13 December 2026

| Server | Tested version | Evidence | Status |
| --- | --- | --- | --- |
| Paper | 1.21.11 | Startup, Doctor, legacy ExcellentCrates, Java 21 | PASS |
| Paper | 26.3 | Startup, Doctor, native connected-player ExcellentCrates 7.3, cancelled/stale/duplicate reward cases | PASS |
| Paper | 26.4 | API compilation, experimental server startup and Doctor | PASS (experimental) |
| Purpur | 26.4 | Experimental server startup and Doctor | PASS (experimental) |
| Folia | 26.3 | Two connected players 4,096 blocks apart; SQLite, YAML, and MySQL 8.4 rapid reconnect and restart, real player command/menu creation | PASS |
| Folia | 26.4 | No vendor build confirmed in this CI test matrix | NOT TESTED |
| Leaf | 26.3 | Startup, Doctor, first-run QuantumLeaper bootstrap | PASS (experimental) |
| Leaf | 26.4 | No vendor build confirmed in this CI test matrix | NOT TESTED |

Evidence for `9dad18d`:
- Build and unit tests: https://github.com/wickidcow/ODailyQuests/actions/runs/49146570616
- Four API compile targets and bytecode: https://github.com/wickidcow/ODailyQuests/actions/runs/49146570638
- 10/10 runtime jobs, including two-player Folia with SQLite, YAML, MySQL:
  https://github.com/wickidcow/ODailyQuests/actions/runs/49146570632

## New packet-level verification (not yet proven until next CI)

The Folia two-player fixture now leaves the real `/dquests` menu open
until a pinned Minecraft 1.21.11 client sends the actual serverbound
`window_click` packet to zero-based slot 36 (the BARRIER Close item).
The plugin's inventory listener must cancel the packet-originated action
and close the quest interface. The test asserts one received event per
player and session (initial, reconnect, restart) in each storage mode.

On the first connected session, a test-only temporary BREAK quest and
STONE block are prepared in each player's own region. The client sends
a genuine creative-mode `block_dig` packet. The listener must advance
that quest exactly once, then the fixture must atomically restore the
real player quest assignment before logout/reconnect/restart persistence.
No synthetic BlockBreakEvent is dispatched. CI logs capture the server
events and client packets without storing player data from production.

These are **candidate changes** until new-head CI proves their output.
They do not certify natural survival crafting, inventory claim clicks,
real economy integrations or vendor-specific Folia/Leaf 26.4 runtime.

## New candidate verification pending current-head CI

The previous commit already proved the disposable MySQL 8.4
two-player reconnect/restart workload and real player command/GUI
opening. The **new**, unverified fixture goes further by sending actual
inventory-click and block-dig packets over both 1.21.11 test connections
and asserting the corresponding gameplay event and quest progress.

Each test server is loopback-only, offline, whitelisted to the two
fixed test clients, and uses a fresh world; MySQL binds only
`127.0.0.1:13306`, has dummy fixture credentials and no mounted
production database. CI captures input hashes, console/client logs and
per-storage receipts; test probe classes are never packaged in the
production plugin JAR.

**Do not interpret a passing start/Doctor smoke as full gameplay certification.**
The pre-existing persistence probe changes one assigned progression
in memory, while the new packet-level test temporarily swaps in a
BREAK quest solely for genuine creative block-dig verification and
restores the original assignment. This is not a natural survival crafting
or quest-claim test. Release only after reviewing remaining production
behavior on isolated player data.

## Current follow-up candidate (pending new-head CI)

- Clickable quest commands take immutable assignment snapshots and check the
  original progression object is still current before each action. This
  handles quest-chain replacement during iteration and disconnected players.
- Reroll costs use `MainConfigCache` (invalidation on reload). GUI transitions
  are scheduled on the player's next entity/region tick.
- The disposable Folia 26.3 test performs an actual client-side GET quest
  menu click using one STONE, and requires **exactly one command reward**
  and one completion event. It restores the original assignments before any
  persistence check, just as the mining fixture does.
- The same test opens the Daily Reroll choice GUI as the connected player,
  clicks "Reroll One Quest," clicks the first quest, and verifies that one
  daily reroll was consumed. Reroll limits remain the server default.
- These tests are **unverified until this commit passes its own CI**. The
  existing green evidence is for `bfa05c5`. No natural survival crafting,
  external economy settlement, or Folia/Leaf 26.4 runtime certification yet.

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

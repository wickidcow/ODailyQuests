# ODailyQuests 3.0.16 — platform verification candidate

Minimum supported Minecraft **1.21.11**; the plugin retains Java **21**
classfile bytecode (classfile major 65). Minecraft 26.x server builds use
Java **25** at runtime.

## Latest fully verified head — `5775b68` (13 December 2026)

| Server | Tested version | Evidence | Status |
| --- | --- | --- | --- |
| Paper | 1.21.11 | Java 21 server startup, Doctor, ExcellentCrates 6.6.1 | PASS |
| Paper | 26.3 | Native connected-player ExcellentCrates 7.3 + reward deduplication | PASS |
| Paper | 26.4 | API compile, experimental server startup/Doctor, crate 7.3 | PASS (experimental) |
| Purpur | 26.4 | Experimental vendor build startup/Doctor | PASS (experimental) |
| Folia | 26.3 | Two real connected 1.21.11 players in different regions, 4,096 blocks apart; native GUI click, creative stone break, GET claim + exactly-one command reward, reroll choice/one-quest clicks; SQLite, YAML and MySQL 8.4 rapid reconnect/restart persistence | PASS |
| Folia | 26.4 | No direct 26.4 Folia runtime job | NOT TESTED |
| Leaf | 26.3 | Vendor release startup/Doctor and two-stage launcher bootstrap | PASS (experimental) |
| Leaf | 26.4 | No direct 26.4 Leaf runtime job | NOT TESTED |

Verified CI for commit `5775b68`:
- Build/JUnit and candidate JAR: https://github.com/wickidcow/ODailyQuests/actions/runs/49154473363
- API compilation for 1.21.11, 26.2, 26.3 and 26.4 (one rate-limited
  Maven Central download was retried as a single job and passed):
  https://github.com/wickidcow/ODailyQuests/actions/runs/49154473341
- **10/10 runtime jobs PASS**:
  https://github.com/wickidcow/ODailyQuests/actions/runs/49154473351
- Folia two-player client/server logs and per-storage receipts:
  https://github.com/wickidcow/ODailyQuests/actions/runs/49154473351/artifacts/16693098510

All player data in CI belongs to fresh disposable offline/loopback test
worlds. The Folia fixture is **test-only**, not bundled with the published
ODailyQuests plugin.

## Verified connected-player survival crafting (Folia 26.3)

The same two 1.21.11 network clients are tested on Folia 26.3 in **SURVIVAL**
mode with a genuine 3×3 workbench and the vanilla OAK_LOG → four
OAK_PLANKS recipe. The CI-only plugin puts one real log into the crafting
matrix. The client must click the result slot through a real
`window_click` packet; neither the craft attempt nor the completion event
is synthesized by the test.

Two clicks are required: the first is deliberately cancelled at
`CraftItemEvent`, and the test asserts that the log remains, progression
stays zero, and no command reward is delivered. The second click must
consume one log, generate precisely four planks, advance an actual CRAFT
quest by four, and produce **exactly one** completion event and command
reward. The temporary quest is restored before the existing initial →
rapid reconnect → server restart checks for SQLite, YAML and MySQL 8.4.

These tests **passed on `5775b68`** for two remote Folia players on
SQLite, YAML and MySQL 8.4. They do not cover every crafting recipe,
crafting-table interactions
where the client places all ingredients by hand, connected third-party
economy settlement, or Folia/Leaf **26.4** runtime.

## Candidate: actual released v3.0.15 → v3.0.16 upgrade (pending CI)

The isolated stable Paper 26.3 job now runs the **published v3.0.15 JAR**
and verifies its release asset SHA-256, rather than preparing simulated
v3.0.15 database rows. A connected Minecraft 1.21.11 client receives
real daily quests from that JAR. A test-only probe snapshots quest
identifiers, requirements, completed flags, advancements, resolved reward
amounts, selected-required indexes, timestamp, rerolls and lifetime/
category totals, then quits to force actual old-version persistence.

A byte-for-byte backup of the old plugin data directory is made **before**
replacing only the old plugin JAR with v3.0.16. The same client reconnects
to the **same world and original configuration**, and the new plugin must
load all values identically. The fixture also verifies an owner's custom
config comment survives and the backup is unchanged. Two separate
test worlds check **YAML and SQLite**. MySQL cross-version migration and
production-specific addon configs remain future acceptance work.

This is **pending current-commit CI**; do not claim a live upgrade passed
until the isolated logs and result receipts confirm it. This fixture
does not read or write AlbionMC production data.

## Owner acceptance before publication

Back up `plugins/ODailyQuests/` and verify representative crafting,
rewards/economy integrations, quest renewal and reload on an isolated
copy of the server with its actual addon suite. Keep the PR in draft
until new-head CI, acceptance tests and owner notes are reviewed.
No server production data is to be modified by the test fixture.

Vendor references: https://papermc.io/downloads/paper ,
https://papermc.io/downloads/folia ,
https://purpurmc.org/downloads ,
https://github.com/Winds-Studio/Leaf/releases .

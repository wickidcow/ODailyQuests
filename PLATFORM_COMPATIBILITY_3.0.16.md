# ODailyQuests 3.0.16 — platform verification candidate

Minimum supported Minecraft **1.21.11**; the plugin retains Java **21**
classfile bytecode (classfile major 65). Minecraft 26.x server builds use
Java **25** at runtime.

## Latest fully verified head — `8e6d6b5` (13 December 2026)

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

Verified CI for commit `8e6d6b5`:
- Build/JUnit and production JAR: https://github.com/wickidcow/ODailyQuests/actions/runs/49151929134
- API compilation for 1.21.11, 26.2, 26.3 and 26.4:
  https://github.com/wickidcow/ODailyQuests/actions/runs/49151929086
- **10/10 runtime jobs PASS**:
  https://github.com/wickidcow/ODailyQuests/actions/runs/49151929105
- Folia two-player client/server logs and per-storage receipts:
  https://github.com/wickidcow/ODailyQuests/actions/runs/49151929105/artifacts/16691969009

All player data in CI belongs to fresh disposable offline/loopback test
worlds. The Folia fixture is **test-only**, not bundled with the published
ODailyQuests plugin.

## New candidate: real survival crafting (pending current-head CI)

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

**These assertions are not certified until the new commit passes CI.**
They do not yet cover every crafting recipe, crafting-table interactions
where the client places all ingredients by hand, connected third-party
economy settlement, or Folia/Leaf **26.4** runtime.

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

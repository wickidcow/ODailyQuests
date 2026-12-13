# ODailyQuests platform verification — v3.0.16 candidate

Minecraft **1.21.11** is the minimum supported version. The plugin keeps
`api-version: 1.21.11` and Java 21 classfile bytecode. Minecraft 26.x servers
require a Java 25 runtime, even though the plugin targets Java 21 bytecode.

## Evidence and limits (13 December 2026)

| Server | Version | Evidence | Status |
| --- | --- | --- | --- |
| Paper | 1.21.11 | API compile + real server startup/Doctor for 3.0.15 | Previously passed; recheck candidate |
| Paper | 26.3 | API compile + runtime and connected-crate cases for 3.0.15 | Previously passed; recheck candidate |
| Paper | 26.4 | API compile + alpha server startup/Doctor for 3.0.15 | Experimental; recheck candidate |
| Purpur | 26.4 | Experimental vendor build; newly added isolated startup/Doctor | Pending CI |
| Folia | 26.3 | Official published build; newly added isolated startup/Doctor | Pending CI |
| Folia | 26.4 | No official published build confirmed | Not yet testable |
| Leaf | 26.3 | Official experimental GitHub release; newly added startup/Doctor | Pending CI |
| Leaf | 26.4 | No official published build confirmed | Not yet testable |

Version sources: https://papermc.io/downloads/paper ,
https://papermc.io/downloads/folia ,
https://purpurmc.org/downloads ,
https://github.com/Winds-Studio/Leaf/releases .

## CI contract

- Compile against the Paper 1.21.11, 26.2, 26.3 and 26.4 APIs, emit Java 21
  bytecode (classfile major version 65).
- Run existing Paper smoke tests on 1.21.11, 26.3, and 26.4, including selected
  legacy and v7 ExcellentCrates scenarios.
- Reuse the same built plugin JAR to test available Purpur 26.4, Folia 26.3
  and Leaf 26.3 releases. Download from official sources, verify published
  checksums, start isolated worlds, inspect `/dqadmin doctor`, and stop cleanly.
- Avoid duplicate full CI on feature-branch pushes and pull requests.
- **Do not claim 26.4 Folia or Leaf testing** based on a 26.3 server JAR.
  Add 26.4 coverage only when the vendors publish testable builds.
- Startup/Doctor testing is not complete multiplayer gameplay verification.
  Folia additionally needs players in independent regions, quest and reward
  transactions, reload/restart tests, and no thread-ownership exceptions.

## Owner acceptance checklist

Make a backup of the `plugins/ODailyQuests/` directory. On a separate test
server with the exact Minecraft version, install the candidate JAR, run
`/dqadmin doctor`, finish and claim a quest reward, restart, and verify
streaks, community progress, and player quest data are intact. Run
ExcellentCrates cases only where its dependencies support that server version.

## ODailyQuests 3.0.15 — ExcellentCrates & Minecraft 26.4

- Add optional ExcellentCrates v7 pipeline integration for `CRATE_OPEN`, retaining the v6 legacy event.
- Match crate IDs and existing display names; count selected batch size once per completed v7 pipeline rather than per reward.
- Report hook registration in `/dqadmin doctor`.
- Target the Paper 26.4 API while preserving the existing 1.21.11+ API floor and Java 21 bytecode.
- Compile with Java 25 and retain the 1.21.11, 26.2 and 26.3 compatibility matrix.

Back up your existing plugin folder and replace only the JAR. No configuration migration is required for existing `CRATE_OPEN` quests. ExcellentCrates and its dependencies remain optional and must support the server version independently.

**Validation:** API signatures checked against ExcellentCrates 7.1.0, 7.2.0 and 7.3.0 and legacy 6.6.1. Runtime testing on actual servers is required before claiming full compatibility.

# ODailyQuests 3.0.15 → 3.0.16: MySQL upgrade

ODailyQuests 3.0.16 declares MySQL Connector/J as a Paper-managed
library, whereas the published 3.0.15 JAR did **not** include a driver.
The new version should read existing progression tables without resetting
quest progress, achievement counters, rerolls, or categories.

## Safe upgrade on an isolated copy

1. Stop all servers and other writers using the same MySQL database.
2. Take a full SQL dump of the old database, including odq_player,
   odq_progression and odq_player_category_stats. For example:
   `mysqldump --single-transaction --no-tablespaces -u YOUR_USER -p YOUR_DB > odq-before-upgrade.sql`
   The `-p` flag prompts for your password without putting it in shell history.
   Store this backup outside the public server directory.
3. Back up the entire `plugins/ODailyQuests/` folder and preserve the
   original published v3.0.15 JAR as well as a copy of the whole test server.
4. On a disposable server copy, replace only the old ODailyQuests JAR
   with one v3.0.16 JAR. Keep every config, quest and SQL table unchanged.
5. Start once, check MySQL connection logs and compare the same test
   player's quest IDs, saved progress, achieved counts, category totals,
   rerolls and rewards. Log out, restart cleanly, then check again.
6. If anything is wrong, stop the test server and restore the old
   configuration and SQL dump before another migration attempt.

## Historical MySQL CI fixture

The candidate includes an **isolated** real-player test on Paper 26.3
and temporary MySQL 8.4. The first stage runs the exact SHA-256-pinned
published 3.0.15 JAR without editing its bytes. Because that release
did not bundle Connector/J, a temporary Java agent attaches an external
official JDBC driver **only to the old server process**.

An actual connected client generates saved progression; CI verifies
the old MySQL rows, exports and hashes the schema/data, and then swaps
only the plugin JAR. The second stage starts 3.0.16 **without the agent**.
The same saved player must retain quest identity, progress, category
totals, rerolls and reward amounts through clean shutdown and restart.

**Status: VERIFIED** at `9a7e2e7` (reconfirmed at `9a48808`).
The original 3.0.15 JAR wrote 1 player record, 5 quest progression
records and 1 category-statistics row; the candidate recovered their
original values without the old JVM agent. The test driver,
Java agent and SQL dump remain isolated CI inputs, never distributed
as plugin artifacts or used on production. Any successful CI test
still requires a production database and config backup.

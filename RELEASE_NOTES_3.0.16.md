# ODailyQuests 3.0.16 — reliability, compatibility and safe upgrades

> **Important for server owners upgrading from 3.0.15:** Stop the server, back up the entire `plugins/ODailyQuests/` directory and any external **MySQL database**, then replace **only** the ODailyQuests JAR. Do **not** delete quest YAML, progression files or account data, and do not install two versions simultaneously. Historical 3.0.15→3.0.16 YAML, SQLite and MySQL 8.4 upgrades passed isolated real-player testing; your server's own configuration still needs acceptance. See [MySQL upgrade instructions](https://github.com/wickidcow/ODailyQuests/blob/master/docs/mysql-3.0.15-to-3.0.16.md).

> **Money systems:** Standard Vault economy integrations tested on isolated Paper 1.21.11 include EssentialsX 2.22.0 (classic Vault and VaultUnlocked), OpenEco 1.7.0 and XConomy 2.26.3 (VaultUnlocked), plus standalone xMoney 1.0.1 (no external Vault JAR). Use **one intended economy provider**, and reconcile ambiguous charges before retrying. Licensed CMI and The Newer Economy have **not** been individually certified. The standard MONEY path uses the provider's default currency only.

> **Platforms:** Minimum Minecraft 1.21.11, Java 21 bytecode. Paper 26.4 and Purpur 26.4 startup/integration smoke passed as **experimental**. Folia 26.3 and Leaf 26.3 were tested, but actual Folia/Leaf 26.4 vendor builds have **not** been verified. Do not treat the bounded 12-player Folia region test as a production TPS guarantee.

> **bStats:** The maintained project's bStats registration now uses [plugin ID 36043](https://bstats.org/plugin/bukkit/ODailyQuests/36043), separate from the original project's ID 14277. The existing bStats configuration under `plugins/bStats/config.yml` retains its server-owner opt-out (`enabled: false`).

The detailed engineering changes and validation notes follow.


- Cache read-only `config.yml` snapshots for frequently called quest selection
  and completion paths. Refresh the snapshot when the plugin reloads its
  configuration or rewrites generated default-pack options.
- Persist streak and community progress with temporary-file replacement,
  and drain their pending write queues during clean plugin shutdown.
- Make streak rollover idempotent across concurrent Folia region threads.
- Preserve the Minecraft **1.21.11 minimum**, Java 21 classfile bytecode, and
  current Paper 26.4 API compile target.
- Extend isolated startup/Doctor testing to published Purpur 26.4,
  Folia 26.3 and Leaf 26.3 builds, reusing the existing smoke-build artifact.
- Run expensive CI for PRs or mainline rather than duplicate branch pushes.
- Reject cancelled quest completion events and stale delayed completions from
  earlier quest assignments, and prevent duplicate reward accounting.
- Restore `recentRerolls` in YAML storage, retaining a fallback for
  historical `recentRolls` data; reroll limits now persist through reconnects.
- Extend the real-player ExcellentCrates 7.3 test with cancelled, stale,
  valid and duplicate completion assertions and an exactly-once command reward.
- Capture immutable progress, rerolls, selected requirements and resolved
  reward amounts before writing to SQL or YAML, so logout saves never follow
  mutable quest objects across threads.
- Serialize progression saves and following login-load dispatches, and drain
  pending writes before a storage reload or clean shutdown.
- Save progression.yml through atomic file replacement; use a stable snapshot
  of each player's YAML subtree while loading.
- Save connected players' progression **before**, not after, reloading storage
  files and connection pools. Keep live assignments if a flush fails.
- Add regression tests for immutable snapshots, write ordering/error reporting,
  and YAML save/load round-trips without changing existing progression schema.
- Fence delayed player loads with per-login session tickets; invalidate them
  on logout, explicit reload, and plugin shutdown so an old login cannot
  restore an assignment after a rapid reconnect.
- Run YAML/SQL reads on the ordered progression IO worker and apply
  Player, permission, quest-selection and GUI state only through the
  player's entity scheduler (Paper/Folia-compatible ownership).
- Preserve the configured SQL load delay without detached database tasks.
- Fail closed on SQL read errors rather than creating a new zero-progress
  assignment; reject malformed progression.yml instead of interpreting it
  as an empty player database.
- Add tests for login-session fencing, SQLite row/category round trips,
  malformed progression files, and stable YAML player snapshots.
- Add isolated two-client Folia 26.3 region-ownership tests: two genuine
  network clients 4096 blocks apart, fast logout/reconnect, and full server
  restart using SQLite and YAML separately. Test worlds, databases and clients
  are disposable; the CI-only probe is never packaged with the plugin.
- Fix restoring ranged quest requirements from YAML (e.g. `3-8`), and
  validate scaled fixed requirements consistently for SQL and YAML.
- Include MySQL Connector/J 26.10.0 as a Paper runtime library and set the
  explicit JDBC driver class for HikariCP. Test the packaged dependency in
  JUnit and the real server connection against disposable MySQL 8.4.
- Reuse the same two distant Folia player sessions to verify MySQL quest
  advancement, reroll counters and category totals after rapid reconnects
  and a clean server restart, using a loopback-only temporary database.
- Exercise the real `/dquests` player command on the owning Folia region,
  then use an actual 1.21.11 client `window_click` packet to activate the
  quest menu's Close slot. Validate that the plugin's inventory listener
  cancelled the click and closed the menu without moving or duplicating items.
- Exercise the native `block_dig` packet on a fixture STONE block in each
  distant Folia region. A temporary BREAK quest must advance exactly once
  through the registered block listener; restore the original assignment
  before any real player progression is saved. This verifies creative-mode
  packet mining, **not** natural survival crafting or inventory claims.
- Return command-reward error messages to the recipient's entity scheduler;
  never send a player message from the global-region console callback.
- Protect click-based GET/manual quest claims against quest-chain map
  replacement and player logout/reload: use immutable entry snapshots and
  skip stale progression instances instead of iterating a mutable live map
  or dereferencing missing player quests.
- Serve reroll costs and messages from the existing reload-aware config cache
  instead of parsing config.yml on every Folia region-thread GUI click.
- Open reroll follow-up menus on the player's next entity tick, after the
  inventory-click transaction completes; avoid synchronous nested GUI opens.
- Extend the isolated Folia fixture with real 1.21.11 inventory clicks for
  GET-quest claims and single-quest rerolls, counting actual console-command
  rewards and checking daily limits. Temporary synthetic assignments must be
  restored before player data is saved.
- Add native **survival workbench crafting** to the isolated Folia
  two-client test: a real vanilla OAK_LOG-to-four-OAK_PLANKS recipe is
  prepared in the test-only plugin. Each connected client must click
  the result over the wire; its first craft is intentionally cancelled
  without ingredient loss, progression or reward. Its second click must
  complete exactly four CRAFT quest progress and one console reward.
  Restore the original quests before existing SQLite/YAML/MySQL
  reconnect/restart checks. All six successful crafts and six cancelled
  attempts were verified on `5775b68` with no duplicate rewards.
- Extend isolated acceptance with an **actual released 3.0.15 → 3.0.16**
  upgrade on stable Paper 26.3. Download the signed-by-digest published
  3.0.15 artifact, join a disposable offline player, mutate genuine
  assigned quests through a CI-only test plugin, and save with 3.0.15.
  Take a complete byte-for-byte backup, change **only** the JAR, reconnect
  on 3.0.16 and verify quest identities, selected item indexes,
  requirements, advancement, reward amounts, lifetime/category totals,
  timestamp and rerolls. Confirm the original config comment survives.
  Test YAML and SQLite independently, then run the historical MySQL 8.4
  upgrade with an external CI-only legacy driver agent. All three
  historical storage migrations passed at `9a7e2e7`. Production-specific
  addon fixtures still require owner acceptance.
- Extend Folia's real-client GUI tests with a SHA-512-verified official
  VaultUnlocked 2.21.0 plugin and a CI-only in-memory Bukkit Vault
  economy service. Verify an actual paid one-quest reroll withdraws
  7.00 exactly once and a genuine GET MONEY claim deposits 12.50
  exactly once, from 100.00 to 105.50. Check independent players and
  all three storage backends; restore original quest assignments
  before persistence. These six paid-reroll and MONEY claim scenarios
  passed on `2969f52`; they are **not** certification of a real owner's
  external economy backend.
- Published v3.0.15 omitted MySQL Connector/J; v3.0.16 supplies
  it. The genuine 3.0.15→3.0.16 **MySQL 8.4** migration passed at
  `9a7e2e7`, with real saved player records and a hashed old SQL
  backup. The original old JAR received an external driver through
  an isolated CI-only Java agent; the new JAR ran without it.
- Fail closed on **rejected MONEY quest deposits**: inspect Vault's
  transaction response, cancel the achievement and leave the quest
  claimable with unchanged totals when the provider explicitly refuses.
  Do not send a success message for a declined payment or send a second
  deposit after a successful pre-settlement. On ambiguous exceptions,
  block automatic duplicate payments and log manual reconciliation.
- Verify charged-reroll withdrawals and attempted refunds using Vault
  transaction responses, including rejected and unconfirmed results;
  warn admins and players on failed refunds instead of silently
  treating them as successes.
- Extend two-player Folia native-money tests to inject one rejected
  Vault withdrawal and one rejected money deposit per player; the
  rejected quest remains claimable, and a second native menu click
  must pay **exactly once**.
- Add a **bounded 12-client Folia comparative load smoke** to the
  SQLite run only. Ten extra real headless Minecraft 1.21.11 clients
  enter independent regions, open/close actual quest menus, and
  sample 80 owner-scheduler one-tick intervals per region after a
  common barrier. Record p95/worst intervals without calling this a
  production TPS benchmark. This passed the `b09ca73` runtime matrix; it is not a production-load guarantee.
- Protect paid reroll menus against stale assignments: snapshot quest and
  progression identities when the GUI opens, reject outdated slot clicks,
  and re-check after Vault callbacks before changing the quest set.
  Command rerolls remain unchanged. Verified in the `b51d93e` build,
  compatibility and full runtime matrix.
- Prepare one-quest and whole-set replacements **before** charging Vault.
  Never spend a player's daily allowance or charge/refund their wallet when
  there is no eligible replacement. Exclude *every* currently assigned quest,
  including the selected old quest, so a paid single reroll cannot redraw
  the exact same quest. Apply preselected replacements only if the original
  ordered quest/progression identities remain unchanged after the provider
  callback. Existing command-entry points remain supported. The real
  connected Folia client test asserts that the selected quest actually
  changes. Verified in the `004ce72` build, API and full runtime matrix.
- Add an isolated **real persistent economy** acceptance job on official
  Paper 1.21.11 with VaultUnlocked 2.21.0 and EssentialsX 2.22.0, using
  pinned provider binary digests. The CI-only probe checks a real Vault
  account, insufficient-funds protection, a 7.0 MONEY reroll charge,
  a 12.5 MONEY reward deposit, clean shutdown, and balance restoration
  from the real provider's saved account after a fresh server process.
  This does not claim production full-stack TPS or a native quest GUI
  flow; previous Folia tests separately exercise native menu clicks
  with a disposable in-memory economy. New job awaits its own CI.
- Order ODailyQuests after EssentialsX when installed, so its Vault
  economy service is available during the plugin's startup hook.
- Keep compatibility with the **classic Vault 1.7.x Economy interface** and
  **VaultUnlocked 2.21.0** without requiring VaultUnlocked-only classes.
  Re-resolve the highest-priority registered economy service at transaction
  time so providers registered late (such as the CMI economy injector)
  can be adopted without a plugin restart or a stale cached provider.
- Bind each successful paid MONEY reroll to the exact provider that debited
  it. If the registered provider changes before a refund, fail closed,
  notify administrators, and require reconciliation rather than crediting
  a different economy. The legacy three-argument Payment constructor is
  preserved for binary compatibility.
- Add an isolated real EssentialsX 2.22.0 persistence/restart test for
  **both** official classic Vault 1.7.3 and VaultUnlocked 2.21.0, plus
  a CI-only CMI-style late-provider registration/unregistration scenario.
  This checks the standard Vault service lifecycle; it is NOT a claim
  that the separately licensed CMI plugin was run in CI.
- Extend optional startup ordering for CMI, CMILib, CMIInjector and
  VaultUnlocked. Select exactly one Vault bridge and a single intended
  economy provider. VaultUnlocked-only multi-currency account selection
  is out of scope for the standard MONEY reward path, which uses the
  provider's default Vault currency.
- Add disposable real-provider fault injection to **both** Vault bridges:
  a provider first commits a withdrawal or reward deposit on the real
  EssentialsX account and then throws. The plugin must report unconfirmed
  outcomes, not issue an unverified refund or retry the reward, and
  preserve exactly one monetary mutation until explicit fixture-only
  reconciliation. Also test definite, non-mutating failures and verify
  that the final balance is restored and persisted after restart.
  Verified in the `439c1e3` build, 4/4 API compiles and 12/12 runtime jobs.
- Add a third real economy acceptance case, **OpenEco 1.7.0** with
  **VaultUnlocked 2.21.0** on isolated Paper 1.21.11. Reuse the actual
  client and persisted-account test for 7.0 reroll debits, 12.5 MONEY
  deposits, provider switching, refused/uncertain transactions and
  full restart with default OpenEco SQLite storage. The provider
  test was verified at `b10b02e` with real SQLite account persistence
  through a clean restart. Other backends/versions remain untested.
- Discover money providers from the current registered `Economy`
  service rather than only a plugin named `Vault`. Support providers
  bundling/providing the standard Vault API without a standalone
  Vault.jar; fail closed when no API exists. Add optional startup
  ordering for `openeco` and `xMoney`. The official xMoney
  binary is now tested in a separate CI-only standalone variant;
  no economy binary is included in the shipped ODailyQuests JAR.
- Add a fourth isolated real-provider acceptance case, **XConomy Paper
  2.26.3** with VaultUnlocked 2.21.0 on Paper 1.21.11, using the
  actual player and XConomy default `playerdata/data.db` SQLite store. The
  2024 upstream release asset ID/size are pinned and downloaded bytes
  hashed in CI. The test must confirm its real Vault Economy service,
  7.0 debit, 12.5 payout, late-provider selection, refusal/uncertain
  transaction guards, explicit fixture-only reconciliation and full
  restart. **Verified at `63e6c16` on actual Paper 1.21.11**
  with 105.5 restored from its playerdata SQLite store. XConomy
  is also included in optional startup ordering.
- Add a **genuine published v3.0.15 MySQL upgrade** regression.
  The published 3.0.15 JAR remains byte-for-byte unchanged;
  a CI-only Java agent supplies its missing Connector/J driver
  externally on disposable MySQL 8.4. After a real connected
  player's legacy data is saved and the SQL backup hashed,
  replace ONLY the JAR with 3.0.16 and restart WITHOUT the
  external driver agent. Preserve old UUID, ordered quest
  progression, achieved totals, rerolls, categories and rewards.
  **Passed at `9a7e2e7`** (3/3 workflows, 4/4 API targets and
  14/14 runtime jobs); old 3.0.15 truly persisted one player,
  five quest progressions and category totals. The SQL snapshot
  remained inside CI and was not uploaded or released.
- Add an isolated **standalone xMoney 1.0.1** runtime acceptance job.
  Unlike other supported providers, xMoney bundles/provides the
  Vault API: **no Vault or VaultUnlocked plugin JAR** is permitted
  in this test. The official Hangar Paper 1.21.11 version is
  downloaded, hashed, and checked for the classic Vault API class.
  A genuine player must pass paid reroll/reward transactions,
  late-provider switching, refused/uncertain outcomes and
  clean SQLite `money.db` restart with balance 105.5.
  **Verified at `9a48808`**, including a persisted 105.5 wallet
  after restart without an external Vault JAR. Only the specified
  xMoney release and default SQLite backend are covered.
- Treat missing (null) Vault transaction receipts as **UNCONFIRMED**,
  not explicit refusals: a provider may have already debited a
  reroll charge or credited a quest reward. Never encourage a blind
  retry or automatically replay MONEY rewards until an administrator
  reconciles the original provider ledger. Add real-wallet fault
  injection for both post-commit null and post-commit exceptions
  across all five verified economy configurations. **Verified at
  `870a7c1` (3/3 workflows and 15/15 runtime jobs).**
- No required configuration or database schema migration.

**Not yet production-certified:** Paper and Purpur 26.4 builds are
experimental. Folia and Leaf 26.4 public server builds were not confirmed
on 13 December 2026, so they remain pending. Passing a startup smoke is not
equivalent to full gameplay compatibility. Back up player data and validate
with isolated test servers before a live upgrade.

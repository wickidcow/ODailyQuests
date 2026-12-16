# ODailyQuests 3.0.16 — published verification and post-release acceptance

Minimum server version: Minecraft **1.21.11**. Plugin output targets
Java **21** bytecode; Minecraft 26.x server runtimes use Java **25**.

## Published v3.0.16: `273e9a8` — December 14, 2026

The release commit passed all three push workflows. All **15/15** jobs in the
post-merge runtime run succeeded, including [Folia 26.3](https://github.com/wickidcow/ODailyQuests/actions/runs/49214033356/job/151400547524)
and [Leaf 26.3](https://github.com/wickidcow/ODailyQuests/actions/runs/49214033356/job/151400547594).

- Build: https://github.com/wickidcow/ODailyQuests/actions/runs/49214033355
- API compatibility: https://github.com/wickidcow/ODailyQuests/actions/runs/49214033415
- Isolated runtime: https://github.com/wickidcow/ODailyQuests/actions/runs/49214033356

The full detailed matrix below was originally verified at candidate `24e3124` and is retained as a historical receipt. The subsequently published release passed its post-merge workflows. Vendor-specific Folia/Leaf 26.4 and licensed economy backend testing remain outside the certified set.

| Platform | Actual runtime | Verification | Result |
| --- | --- | --- | --- |
| Paper | 1.21.11 | Java 21 startup/Doctor, ExcellentCrates 6.6.1 | PASS |
| Paper | 26.3 | Connected-player native ExcellentCrates 7.3, quest reward safety, genuine 3.0.15→3.0.16 YAML/SQLite/MySQL 8.4 upgrades | PASS |
| Paper | 26.4 | Primary API compile, experimental server startup/Doctor, 7.3 crate integration | PASS (experimental) |
| Purpur | 26.4 | Experimental vendor build startup/Doctor | PASS (experimental) |
| Folia | 26.3 | Two independent region players and real 1.21.11 client GUI, crafting and digging actions; SQLite/YAML/MySQL 8.4 reconnect and restart; pinned VaultUnlocked 2.21.0 API payouts | PASS |
| Leaf | 26.3 | Vendor server startup/Doctor and plugin bootstrap | PASS (experimental) |
| Folia | 26.4 | No 26.4 build listed by PaperMC Fill on 2026-12-16 UTC | NOT VERIFIED |
| Leaf | 26.4 | No ver-26.4 release listed by Winds Studio on 2026-12-16 UTC | NOT VERIFIED |

Verified CI for `24e3124`:
- Build, JUnit, distributable JAR with bStats 36043: https://github.com/wickidcow/ODailyQuests/actions/runs/49211436814
- Paper API compilation for 1.21.11, 26.2, 26.3, 26.4:
  https://github.com/wickidcow/ODailyQuests/actions/runs/49211436832
- **15/15 runtime workflow jobs, including five real economy configurations**:
  https://github.com/wickidcow/ODailyQuests/actions/runs/49211436837
- Folia region/client logs, SQLite/YAML/MySQL receipts:
  https://github.com/wickidcow/ODailyQuests/actions/runs/49211436837/artifacts/16717235778
- Genuine published 3.0.15→3.0.16 YAML/SQLite/MySQL old-JAR upgrades:
  https://github.com/wickidcow/ODailyQuests/actions/runs/49211436837/artifacts/16717565229

The Folia connected-player checks verify actual client-originated quest-menu
Close clicks, GET claims, daily rerolls, creative stone digging, SURVIVAL
OAK_LOG→OAK_PLANKS crafting, canceled crafting preserving ingredients,
exactly-once command rewards, and pinned VaultUnlocked 2.21.0 MONEY
rewards and paid rerolls. Two separate regions run 4,096 blocks apart.
The Vault economy **provider** in CI is deliberately in-memory and disposable,
not a real persisted economy plugin.

## Verified economy and load safeguards on `004ce72`

- MONEY quest payouts now inspect the Vault `EconomyResponse` rather than
  blindly treating all deposit calls as successful. A definite refusal
  cancels completion, rolls back the provisional achieved flag and leaves
  all achievement counters unchanged so the player can retry later.
- If a provider throws during a deposit, its outcome is ambiguous. The
  completion is blocked against automatic retry and a conspicuous log
  requests administrator balance reconciliation. Do **not** automatically
  repeat a transaction that may already have been applied.
- Refunds for failed paid rerolls now check the returned transaction result
  and surface failures/unknown outcomes rather than silently dropping money.
  Non-finite reroll amounts are rejected.
- The existing real-client Vault test now deliberately rejects the first
  paid reroll withdrawal and the first MONEY reward deposit. It asserts
  no lost money or daily allowance, no false completed quest/counters and
  a successful second native claim that pays exactly once.
- A **SQLite-only bounded 12-player Folia load smoke** adds ten extra
  whitelisted network clients to the two functional players. Each enters
  its own owner region, opens/closes a real quest GUI, then samples 80
  one-tick entity-scheduler intervals after a shared readiness barrier.
  CI records per-region p95/worst intervals. This is a **comparative**
  baseline, **not** global TPS or a claim of capacity under real
  AlbionMC world/machine/addon load.

These tests passed in the `004ce72` matrix. The 12-player load fixture
is intentionally SQLite-only; YAML and MySQL still have two-player
functional, reconnect, and restart verification. This is not a
production capacity certification. Every environment is fresh, loopback-only, offline/whitelisted,
with CI-only probe classes not packaged inside the production plugin JAR.

## Verified stale reroll-menu protection

A reroll GUI now retains the identity and slot order of the quests visible
when it opened. If a daily reset, reload, chain replacement, or previous
reroll swaps that set, stale GUI clicks are rejected **before payment**.
After calling an economy provider, the plugin checks again because provider
callbacks can synchronously change assignments; an invalidated paid action
takes the existing checked refund path rather than rerolling a different
quest. Command rerolls remain unchanged. A new unit test covers replacement
progressions, changed ordering, and new player sets.

This stale-menu guard passed build, JUnit, all four API compile jobs and
the full 10-job runtime matrix at `b51d93e`. Paper 26.2 was retried
successfully after an external Maven Central HTTP 429 response.

## Verified prepared-reroll reliability patch

The single-quest reroll previously removed the old quest from the exclusion
set, allowing the very same quest to be selected again after a paid reroll.
The new plan excludes **all** currently assigned quests. Both one-quest and
whole-set rerolls now select and validate replacements **before** charging;
if none is eligible, neither the wallet nor the daily allowance is touched.
Applying the plan checks ordered quest/progression identities again after
the economy callback; any late invalidation uses the existing checked
refund path. A connected Folia-client assertion verifies that a paid
single-quest reroll actually changes the quest.

The improved reroll behavior passed build/JUnit, all four API compiles,
and all ten runtime jobs at `004ce72`, including connected Folia
SQLite/YAML/MySQL scenarios and published 3.0.15 YAML/SQLite upgrades.

## Real third-party persisted economy verification (new CI)

A new isolated Paper **1.21.11** acceptance job downloads the officially
published **EssentialsX 2.22.0** JAR and VaultUnlocked **2.21.0**, verifies
their pinned published hashes, and joins a real offline whitelisted
1.21.11 protocol client on a disposable loopback-only server.

Unlike the Folia memory-backed provider, EssentialsX uses a real persisted
account file. The test checks ODailyQuests' actual Vault provider binding,
a refused insufficient-funds reroll, an accepted **7.0** debit, an accepted
**12.5** MONEY reward, clean shutdown, existence of persisted account
data and **105.5** restored balance after the server process restarts.
This is a direct service-level settlement test, not a second native GUI
claim test or a representative full server load benchmark.

**Current status: PASS** for EssentialsX, OpenEco, XConomy and
standalone xMoney real wallets (five bridge/provider combinations).
Early CI iterations exposed a missing standalone compiler API,
Maven Central HTTP 429 limits, a server-join slime attack in the
disposable Folia flat world, and unauthenticated GitHub API rate
limits for Leaf. Those test-fixture issues were corrected; the
latest complete run passed. The test probe compiles against the
official Spigot 1.21.11 Bukkit API subset but executes on real
official Paper 1.21.11. No production code was modified to work
around the runner-only limitations.

## Legacy Vault, VaultUnlocked, CMI and other economy providers

ODailyQuests MONEY and paid-reroll features use only
`net.milkbowl.vault.economy.Economy`, supported by classic Vault,
VaultUnlocked and conventional third-party Vault economy providers.
The plugin now resolves the **current highest-priority enabled service**
when taking each payment; this handles economies registering after
startup, e.g. a CMI economy injector. It does not assume that merely
installing EssentialsX or CMI means their economy is active.

For a paid reroll, the exact provider that withdrew funds is retained
until any refund. If registration changes, ODailyQuests **does not**
deposit into the newly active economy; it reports that manual account
reconciliation is necessary.

| Bridge | Economy | Coverage in isolated 3.0.16 CI |
| --- | --- | --- |
| VaultUnlocked 2.21.0 | EssentialsX 2.22.0 | PASS: real wallet, paid reroll, MONEY reward, service switch, uncertain/failure cases and restart |
| Classic Vault 1.7.3 | EssentialsX 2.22.0 | PASS: same real-wallet/restart cases |
| VaultUnlocked 2.21.0 | OpenEco 1.7.0 | PASS: real SQLite wallet and restart |
| VaultUnlocked 2.21.0 | XConomy Paper 2.26.3 | PASS: real SQLite wallet and restart |
| xMoney's built-in classic Vault API | xMoney 1.0.1 (no separate Vault JAR) | PASS: real SQLite wallet and restart |
| Standard Vault service contract | CMI + CMILib + Injector or CMI Vault build | CI-only late-provider service switching PASS; **actual licensed CMI binary NOT tested** |
| Other compatible providers | The Newer Economy and untested wallet plugins | Standard API supported but vendor-specific real runtime unverified |

**CMI setup:** Enable `Economy.Enabled: true` in CMI's config
and install either its Vault-compatible build or CMI Economy Injector;
restart the test server. CMI's own documentation warns that an injector
may register after other plugins have enabled, which is why late service
discovery matters. Install **one** Vault bridge, not both old Vault and
VaultUnlocked, and avoid having multiple unrelated economy providers
competing for the active registration.

**Currency scope:** The standard MONEY path uses the **default** Vault
currency/account. Advanced VaultUnlocked multi-currency APIs and a
specific non-default currency are not implemented in this release.
Classic Vault is not declared Folia-compatible simply because the plugin
can compile against its standard interface.

## Explicit versus uncertain economy outcomes (CI-only fault injection)

The VaultUnlocked and classic Vault real EssentialsX fixture now also
registers a synthetic, higher-priority service that delegates to the
real persisted wallet but deliberately throws **after** a successful
7.0 withdrawal or a successful 12.5 reward deposit. ODailyQuests
must return an **unconfirmed** result, avoid blindly undoing or
replaying the operation, and log for administrator reconciliation.
The fixture explicitly restores the 105.5 balance through the real
provider before its clean restart. A separate mode returns explicit
payment refusal without changing the balance, demonstrating that
a definite refusal remains retryable.

**Verified at `439c1e3`:** both classic Vault 1.7.3 and VaultUnlocked
2.21.0 exercised post-commit exceptions, definite refusals and
persistent EssentialsX wallets, with all 12 runtime jobs passing.
This establishes the generic Vault service contract under exceptions,
not the implementation behavior of CMI, XConomy or TNE.

## Verified real OpenEco provider and new XConomy evaluation

An additional isolated **Paper 1.21.11 + VaultUnlocked 2.21.0 +
official stable OpenEco 1.7.0** runtime job now tests an independently
implemented Vault money system, not merely EssentialsX. Download is
verified against the published SHA-256
`90c126d8a9258d63a25b930aa87506cc1b872d98efe6f697e11a304760d2b19a`.
The fixture uses OpenEco's default local SQLite backend and the real
joined client: insufficient funds, a 7.0 MONEY debit, a 12.5 reward,
service-priority changes, ambiguous post-commit provider exceptions,
explicit refusals, operator-only reconciliation, and a clean server
restart that must load the original 105.5 from persisted SQLite.

Vault discovery no longer requires an enabled plugin literally named
`Vault`: the highest-priority registered standard Economy service
is authoritative. No standalone bridge/API installed means MONEY
transactions are unavailable; other quests should still start normally.
This also makes a built-in Vault API provider possible, but the
separately distributed **xMoney** plugin is not certified by this test.

**Verified at `b10b02e`** (3/3 workflows, 4/4 API compiles,
13/13 runtime workflow jobs): official OpenEco 1.7.0 used its
real SQLite-backed wallet via VaultUnlocked 2.21.0, passed the 7.0
debit and 12.5 payout, late provider changes, fault injection and
full restart restoring 105.5. Receipt:
https://github.com/wickidcow/ODailyQuests/actions/runs/49204579124/artifacts/16713379751

**Verified at commit 63e6c16**: XConomy Paper 2.26.3 passed the
actual Paper 1.21.11 real-client VaultUnlocked 2.21.0 money test,
including 7.0 withdrawal, 12.5 reward, refusals, post-commit
exceptions, and clean restart recovering exactly 105.5 from its
default `plugins/XConomy/playerdata/data.db` SQLite store.
CI pinned upstream release 160749247/asset 174203790 and recorded
SHA-256 `bba7f8923142042efa595861991b1d54676e26d216a788b83095611d12d202b3`.
Evidence: https://github.com/wickidcow/ODailyQuests/actions/runs/49206632475/artifacts/16714622471

Actual CMI and The Newer Economy remain separate vendor acceptance
items. Standalone **xMoney 1.0.1 PASS** on real Paper 1.21.11 without
any Vault/VaultUnlocked JAR: the provider exposed its own standard API,
the client exercised a 7.0 charge, 12.5 MONEY reward, service
switching, explicit and exception-after-commit failures, and restored
the exact 105.5 balance from `plugins/xMoney/money.db` after a
clean server restart. SHA-256:
`cc225c2fbaa2d2483da0bf4d05e94d5dca5925ac069037b9e21d6e1f8b8a157a`.
Evidence: https://github.com/wickidcow/ODailyQuests/actions/runs/49209670220/artifacts/16715728695

**Verified at `870a7c1` and reverified at `24e3124`**:
post-commit **null** transaction receipts, just like exceptions,
are handled as **UNCONFIRMED**. Real provider-backed fault injection
verified no automatic duplicate payout or charge across all five
economy configurations.

## Remaining acceptance limits

Historical v3.0.15 did not bundle Connector/J, while the published v3.0.16
does. Real v3.0.15 → 3.0.16 YAML and SQLite upgrades passed.
**Historical MySQL upgrade: VERIFIED at `9a7e2e7`.** A disposable
Java agent supplied an external JDBC driver ONLY to the unmodified
published 3.0.15 JAR, allowing it to create authentic records in
MySQL 8.4. The test made and hashed a complete SQL backup, stopped the server,
switched only the plugin JAR, and restarted 3.0.16 WITHOUT the agent.
The new plugin loaded the real old records, preserving one player,
five quest progressions and a category-statistics row, including
achievements, rerolls, reward amounts and counters. This is genuine
historical migration evidence, not hand-written rows. A
real server backup is still mandatory. See
`docs/mysql-3.0.15-to-3.0.16.md` for server-owner precautions.

### [Issue #16](https://github.com/wickidcow/ODailyQuests/issues/16) — December 16, 2026 UTC

Both [Folia builds](https://fill.papermc.io/v3/projects/folia/versions/26.4/builds)
and [Leaf release](https://api.github.com/repos/Winds-Studio/Leaf/releases/tags/ver-26.4)
returned HTTP 404. The [Folia catalog](https://fill.papermc.io/v3/projects/folia)
and [Winds Studio releases](https://github.com/Winds-Studio/Leaf/releases)
also omitted 26.4. A control lookup found metadata and SHA-256 values for
`folia-26.3-31.jar` and `leaf-26.3-39.jar`. Neither control was run as a
26.4 server.

Run `bash tools/check-vendor-builds.sh` with curl and jq to repeat the
26.4 check. Pass `26.3` for the control. Exit 0 means both vendors list
matching metadata, 1 means at least one build is unavailable, and 2 means
a lookup was inconclusive or input was invalid. Before starting a server,
verify the downloaded JAR against the vendor SHA-256 and record the actual
server brand, build and Minecraft version on each boot.

- **Folia 26.4 — unverified.** The connected fixture currently asserts and
  reports 26.3. Update both version checks and receipts before using it
  for 26.4. On each disposable YAML, SQLite and MySQL instance, verify
  Doctor, two region-separated players, real GUI clicks, GET claims,
  a paid single-quest reroll, successful and cancelled crafts, reconnect,
  clean shutdown and persisted progress after restart.
- **Leaf 26.4 — unverified.** After loader bootstrap, check Doctor and
  progress a quest with a connected client. Verify the same player's
  progress after a clean restart. Startup alone covers only the first step.
- **CMI with CMILib and Injector, and The Newer Economy — unverified.**
  Use owner-supplied licensed binaries in separate test instances. Record
  Vault service priority and the selected provider, default MONEY balance
  changes, no duplicate settlement after an ambiguous commit, refund to
  the original provider after a switch, and balances after restart.
- **AlbionMC-like staging — unverified.** Use an owner-created, fully
  backed-up clone with isolated storage, optional plugins and real quest
  YAML. Compare assignments, counters and progression before and after
  restart. Keep migration disabled unless explicitly staged. Never run
  fixtures against production.

Official vendor references: https://papermc.io/downloads/paper ,
https://papermc.io/downloads/folia , https://purpurmc.org/downloads ,
https://github.com/Winds-Studio/Leaf/releases .

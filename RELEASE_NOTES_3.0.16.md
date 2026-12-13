# ODailyQuests 3.0.16 — reliability and cross-fork verification candidate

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
- No required configuration or database schema migration.

**Not yet production-certified:** Paper and Purpur 26.4 builds are
experimental. Folia and Leaf 26.4 public server builds were not confirmed
on 13 December 2026, so they remain pending. Passing a startup smoke is not
equivalent to full gameplay compatibility. Back up player data and validate
with isolated test servers before a live upgrade.

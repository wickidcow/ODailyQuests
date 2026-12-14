# ODailyQuests 3.0.16 — Vault and economy compatibility

The MONEY reward and MONEY reroll cost use the **standard Vault Economy API**.
ODailyQuests does not store balances; whichever enabled provider is selected
by Bukkit's services manager owns the balances and transaction results.

## Which setup to use

- **Paper/Purpur/Leaf:** Choose either official Vault 1.7.3 or the current
  VaultUnlocked, as supported by your server build. Do not load both.
  VaultUnlocked 2.21.0 is the preferred bridge for newer versions.
- **Folia:** Use a Folia-capable Vault bridge (VaultUnlocked) and an
  economy provider independently documented and tested for Folia.
  Classic Vault and EssentialsX on Folia have NOT been certified.
- **EssentialsX:** Install EssentialsX (core) and one Vault bridge.
  The official EssentialsX 2.22.0 provider was confirmed with
  VaultUnlocked 2.21.0 on disposable Paper 1.21.11, including restart.
- **CMI:** Install CMI and required CMILib, enable
  `Economy.Enabled: true`, and use either CMI's compatible Vault
  build or its separate CMI Economy Injector. Restart after configuring.
  CMI is a paid, separately distributed plugin and was not run in this
  repository's CI; it still requires owner acceptance.
- **Other providers:** TheNewEconomy, XConomy and other money plugins
  must register a compatible `Economy` service in Bukkit's
  services manager. Provider-specific storage, currencies, thread
  safety and version support are owned by that provider; there is
  no claim that all third-party binaries have been certified.
- **XConomy 2.26.3 (tested isolated Paper 1.21.11):** This official
  Paper/Folia-targeted build uses the classic Vault service and stores
  its default SQLite wallet in `plugins/XConomy/playerdata/data.db`.
  Real VaultUnlocked-backed transactions and a clean restart passed
  at `63e6c16`; compatibility with other XConomy releases, database
  backends and Folia needs separate verification.

- **xMoney 1.0.1 (tested isolated Paper 1.21.11):** The official
  Hangar distribution provides both the economy and the classic
  Vault API. Install **xMoney alone**; never alongside a separate
  Vault or VaultUnlocked JAR. Real player charges, rewards and
  SQLite `plugins/xMoney/money.db` restart passed at `9a48808`.
  Other releases and Folia remain untested.

## Vault-compatible providers without a separate Vault.jar

Some economy plugins include the standard Vault API themselves (for
example xMoney). ODailyQuests now checks whether a compatible Vault
`Economy` service is **actually registered**; it does not require
a plugin literally named `Vault`. No standard API/provider available
means MONEY transactions fail closed rather than assuming an account.
Do not install a duplicate separate Vault bridge alongside a plugin
that already provides Vault. A built-in API provider still requires
compatible classloading and its own version-specific acceptance tests.

## When an economy comes online or switches

ODailyQuests now queries the **current registered Vault service** for
each MONEY payment. Late registration (e.g. from an injector) is detected;
the highest-priority provider selected by Bukkit is used. If a provider
goes offline, new charges and rewards fail closed.

For a paid reroll, the exact provider that accepted the original charge
is retained in the payment receipt. If it is no longer the selected
provider when a refund becomes necessary, ODailyQuests refuses to credit
a *different* economy and logs a reconciliation warning. A provider
that **throws or returns null after accepting a charge or reward deposit**
may already have changed the account. ODailyQuests treats this as
**UNCONFIRMED**, not a definite refusal or permission to retry.
An admin must check the provider's ledger before correcting that
account. Never rerun an ambiguous payment automatically.

**Do not configure EssentialsX and CMI to maintain competing balances.**
Choose the intended wallet and check which service is actually selected
in the ODailyQuests startup/provider-change log and via `/vault-info`
when the installed bridge supplies that command.

## CI test matrix

The candidate extends the existing real-player Paper 1.21.11
EssentialsX account test across official VaultUnlocked 2.21.0 and
classic Vault 1.7.3, then checks a CI-only high-priority
CMI-*style* service registered after plugin startup. The synthetic
provider delegates to the real EssentialsX account. Before
unregistration it debits a test reroll; afterward an attempted
refund must **not** transfer money into the different active provider.
The fixture explicitly reconciles the debit and verifies the final
balance survives a full server restart.

Both official Vault variants with real EssentialsX wallets passed
provider-switching at `674ef3a` and post-commit exception plus
explicit refusal tests at `439c1e3`.

On real isolated Paper 1.21.11, EssentialsX 2.22.0 with both
classic Vault 1.7.3 and VaultUnlocked 2.21.0, OpenEco 1.7.0
with VaultUnlocked and XConomy Paper 2.26.3 with VaultUnlocked
all passed connected-client 7.0 debit/12.5 reward, provider switch,
refusal/uncertain transaction and durable restart tests:
https://github.com/wickidcow/ODailyQuests/actions/runs/49206632475

This is not actual CMI or The Newer Economy testing; those
remain unverified individually. xMoney's built-in Vault service
also passed as a fifth real configuration at `9a48808`.
Only the selected provider's default Vault currency is used.

## Owner acceptance on an isolated copy

1. Back up the **entire** `plugins/ODailyQuests/` folder and the
   economy provider's own player/account files or database.
2. Install a single Vault bridge and the chosen economy plugin (or just
   a compatible self-providing Vault economy), plus ODailyQuests 3.0.16
   on a disposable copy. Start the server and inspect
   the provider registered by Vault. Do not test with production funds.
3. Test insufficient funds, one paid reroll, one MONEY quest reward,
   logout/rejoin and a clean full restart. Reconcile the account balance
   in the economy provider itself.
4. Confirm another plugin or the CMI injector does not unexpectedly
   replace the selected economy. If the provider changes, inspect
   warnings and reconcile any charged-but-unrefunded transaction
   manually, rather than switching wallets again.

Provider docs:
- [CMI economy setup](https://github.com/mrfdev/CMI/blob/master/Resources/FAQ/cmi-economy.md)
- [VaultUnlocked](https://modrinth.com/plugin/vaultunlocked)
- [Classic Vault](https://github.com/MilkBowl/Vault/releases/tag/1.7.3)
- [EssentialsX](https://github.com/EssentialsX/Essentials)
- [OpenEco](https://github.com/Alexteens24/OpenEco/releases/tag/v1.7.0)
- [Official XConomy Paper 2.26.3](https://github.com/YiC200333/XConomy/releases/tag/2.26.3)
- [xMoney standalone Vault-compatible provider](https://plugins.xenastudios.co/xmoney/)

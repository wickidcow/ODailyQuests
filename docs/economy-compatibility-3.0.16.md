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
- **Other providers:** XConomy, TheNewEconomy and any other money plugin
  must register a compatible `Economy` service in Bukkit's
  services manager. Provider-specific storage, currencies, thread
  safety and version support are owned by that provider; there is
  no claim that all third-party binaries have been certified.

## When an economy comes online or switches

ODailyQuests now queries the **current registered Vault service** for
each MONEY payment. Late registration (e.g. from an injector) is detected;
the highest-priority provider selected by Bukkit is used. If a provider
goes offline, new charges and rewards fail closed.

For a paid reroll, the exact provider that accepted the original charge
is retained in the payment receipt. If it is no longer the selected
provider when a refund becomes necessary, ODailyQuests refuses to credit
a *different* economy and logs a reconciliation warning. An admin must
check the relevant provider's transaction ledger before correcting
that account. Never rerun an ambiguous payment automatically.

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

The previous `674ef3a` commit passed both real Vault variants and
the CMI-style service-switching checks. New fault-injection cases for
a provider that **mutates the real wallet and then throws**, as well as
definite non-mutating refusals, await their new-head CI.

These are not real CMI, XConomy or TNE provider tests and do not cover
every economy plugin or VaultUnlocked multi-currency mode.

## Owner acceptance on an isolated copy

1. Back up the **entire** `plugins/ODailyQuests/` folder and the
   economy provider's own player/account files or database.
2. Install exactly one Vault bridge, the chosen economy plugin and
   ODailyQuests 3.0.16 on a disposable copy. Start the server and inspect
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

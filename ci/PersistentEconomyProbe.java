package com.ordwen.odailyquests.probe;

import com.ordwen.odailyquests.externs.hooks.eco.VaultHook;
import com.ordwen.odailyquests.quests.features.RerollCostService;
import com.ordwen.odailyquests.quests.player.QuestsManager;
import com.ordwen.odailyquests.quests.player.progression.Progression;
import com.ordwen.odailyquests.rewards.Reward;
import com.ordwen.odailyquests.rewards.RewardManager;
import com.ordwen.odailyquests.rewards.RewardType;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * CI ONLY. A real persisted provider account through standard Vault.
 * Nothing in this class is shipped in the production ODailyQuests JAR.
 */
public final class PersistentEconomyProbe extends JavaPlugin implements Listener {
    private static final String USER = "ODQEcoProbe";
    private static final double EPSILON = 0.001D;
    private String phase;
    private String providerKind;
    private boolean verified;

    @Override
    public void onEnable() {
        phase = System.getProperty("odq.persistent.economy.phase", "");
        providerKind = System.getProperty("odq.persistent.economy.provider", "essentials");
        require(providerKind.equals("essentials") || providerKind.equals("openeco")
                        || providerKind.equals("xconomy") || providerKind.equals("xmoney"),
                "Only supported isolated real economy variants are allowed in this probe");
        require(Boolean.getBoolean("odq.persistent.economy.probe"),
                "The persistent economy probe is disabled outside isolated CI");
        require("127.0.0.1".equals(Bukkit.getIp()) && !Bukkit.getOnlineMode(),
                "Economy probe must run on offline, loopback-only server");
        require(Bukkit.getBukkitVersion().startsWith("1.21.11"),
                "Economy fixture requires official Paper 1.21.11");
        require("initial".equals(phase) || "restart".equals(phase),
                "Unknown disposable economy phase");
        final String providerPlugin = switch (providerKind) {
            case "openeco" -> "openeco";
            case "xconomy" -> "XConomy";
            case "xmoney" -> "xMoney";
            default -> "Essentials";
        };
        require(Bukkit.getPluginManager().isPluginEnabled(providerPlugin),
                "Official " + providerPlugin + " economy provider is not enabled");
        // xMoney bundles the classic Vault API and provides its service
        // itself. That fixture MUST have no separate Vault JAR.
        if (!providerKind.equals("xmoney")) {
            require(Bukkit.getPluginManager().isPluginEnabled("Vault"),
                    "Expected standalone Vault bridge is not enabled");
        }
        require(Bukkit.getPluginManager().isPluginEnabled("ODailyQuests"),
                "ODailyQuests candidate is not enabled");
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("ODQ_ECON_BOOT " + phase
                + " isolation=loopback actualProvider=" + providerKind);
    }

    @EventHandler
    public void joined(PlayerJoinEvent event) {
        final Player player = event.getPlayer();
        if (!USER.equals(player.getName())) return;
        inspectWhenLoaded(player, 0);
    }

    private void inspectWhenLoaded(Player player, int attempt) {
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (!player.isOnline()) return;
            if (!QuestsManager.getActiveQuests().containsKey(USER)) {
                if (attempt < 80) {
                    inspectWhenLoaded(player, attempt + 1);
                } else {
                    fail("ODailyQuests progression did not load for real connected player", null);
                }
                return;
            }
            if (verified) {
                fail("Economy fixture was unexpectedly executed twice", null);
                return;
            }
            try {
                inspect(player);
                verified = true;
            } catch (Throwable failure) {
                fail("Persistent economy verification failed", failure);
            }
        }, attempt == 0 ? 40L : 5L);
    }

    private void inspect(Player player) {
        final RegisteredServiceProvider<Economy> registration =
                Bukkit.getServicesManager().getRegistration(Economy.class);
        require(registration != null, "Vault has no real Economy service");
        final Economy economy = registration.getProvider();
        require(economy != null && economy.getName() != null
                        && economy.getName().toLowerCase(Locale.ROOT).contains(providerKind),
                "Vault provider is not the selected " + providerKind + " economy: "
                        + (economy == null ? "missing" : economy.getName()));
        require(VaultHook.getEconomy() != null,
                "ODailyQuests did not discover the real registered Vault economy provider");
        require(VaultHook.getEconomy() == economy,
                "ODailyQuests cached a different economy service");
        getLogger().info("ODQ_ECON_READY " + phase
                + " provider=" + economy.getName()
                + " implementation=" + economy.getClass().getName());

        if ("initial".equals(phase)) {
            if (!economy.hasAccount(player)) {
                require(economy.createPlayerAccount(player) || economy.hasAccount(player),
                        "Real economy account could not be created");
            }

            final double starting = economy.getBalance(player);
            require(Double.isFinite(starting) && starting >= 0.0D,
                    "Invalid initial provider account balance");
            if (starting > EPSILON) {
                requireSuccess(economy.withdrawPlayer(player, starting),
                        "Reset disposable real provider account to zero");
            }
            requireAmount(economy, player, 0.0D, "initial zero balance");
            require(RerollCostService.tryCharge(player) == null,
                    "Insufficient MONEY reroll unexpectedly charged zero-balance account");
            requireAmount(economy, player, 0.0D, "rejected insufficient-funds reroll");

            requireSuccess(economy.depositPlayer(player, 100.0D),
                    "Fund temporary real provider account");
            requireAmount(economy, player, 100.0D, "initial funding");
            final RerollCostService.Payment charged = RerollCostService.tryCharge(player);
            require(charged != null && charged.charged()
                            && "MONEY".equals(charged.type()) && Math.abs(charged.amount() - 7.0D) < EPSILON,
                    "ODailyQuests did not charge exactly 7.0 through the real provider");
            requireAmount(economy, player, 93.0D, "charged reroll");

            final Reward questReward = new Reward(RewardType.MONEY, 12.5D, "");
            final Progression progress = new Progression(1, 12.5D, 1, false);
            require(RewardManager.settleQuestMoneyReward(player, questReward, progress)
                            == RewardManager.MoneySettlement.SUCCESS,
                    "ODailyQuests MONEY reward was not confirmed by " + providerKind);
            requireAmount(economy, player, 105.5D, "quest money reward");
            verifyLateProviderSwitchAndRefund(player, economy);
            verifyAmbiguousMoneyOutcomes(player, economy);
            getLogger().info("ODQ_ECON_PASS initial realProvider=true"
                    + " insufficientRejected=true charged=7.0 payout=12.5 balance=105.5");
        } else {
            // A *fresh process* must retrieve 105.5 from the persisted real account,
            // never from an in-memory Economy service installed by this probe.
            require(economy.hasAccount(player), "Real provider account was not persisted");
            requireAmount(economy, player, 105.5D, "clean-restart persisted balance");
            getLogger().info("ODQ_ECON_PASS restart realProvider=true persisted=105.5");
        }
    }

    /**
     * Simulates a CMIInjector-style provider registering AFTER ODailyQuests
     * has enabled. This is NOT the proprietary CMI plugin: we dynamically
     * register an Economy service that delegates to the real EssentialsX
     * account, then unregister it between a charge and a refund.
     *
     * A refund must NOT credit another economy when the original service
     * is no longer the active provider. Test-only reconciliation restores
     * the real persisted wallet after verifying this safeguard.
     */
    private void verifyLateProviderSwitchAndRefund(Player player, Economy original) {
        final Economy late = (Economy) Proxy.newProxyInstance(
                Economy.class.getClassLoader(),
                new Class<?>[]{Economy.class},
                (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "equals" -> proxy == args[0];
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "toString" -> "ODQ-CMI-style test-only Economy service";
                            default -> throw new IllegalStateException("Unknown Object method");
                        };
                    }
                    if ("getName".equals(method.getName()) && method.getParameterCount() == 0) {
                        return "ODQ-CMI-style late-registered service";
                    }
                    try {
                        return method.invoke(original, args);
                    } catch (InvocationTargetException failure) {
                        throw failure.getCause();
                    }
                });

        Bukkit.getServicesManager().register(Economy.class, late, this, ServicePriority.Highest);
        boolean unregistered = false;
        try {
            require(VaultHook.getEconomy() == late,
                    "ODailyQuests did not adopt the late registered high-priority Vault economy");
            final RerollCostService.Payment payment = RerollCostService.tryCharge(player);
            require(payment != null && payment.charged()
                            && payment.provider() == late
                            && Math.abs(payment.amount() - 7.0D) < EPSILON,
                    "Late provider did not receive and bind the expected 7.0 charge");
            requireAmount(original, player, 98.5D, "late provider charged original account");

            Bukkit.getServicesManager().unregister(Economy.class, late);
            unregistered = true;
            require(VaultHook.getEconomy() == original,
                    "ODailyQuests retained the unregistered provider instead of original Vault service");
            RerollCostService.refund(player, payment);
            requireAmount(original, player, 98.5D,
                    "cross-economy refund must not credit a different service");

            // A deliberate, visible CI-only administrator reconciliation,
            // not a silent automatic refund into the newly active provider.
            requireSuccess(original.depositPlayer(player, 7.0D),
                    "Reconcile deliberately blocked test-only transaction");
            requireAmount(original, player, 105.5D, "provider-swap test final balance");
            getLogger().info("ODQ_ECON_SWITCH_PASS " + phase
                    + " lateProviderAdopted=true staleProviderRemoved=true"
                    + " crossProviderRefundBlocked=true reconciled=7.0");
        } finally {
            if (!unregistered) Bukkit.getServicesManager().unregister(Economy.class, late);
        }
    }

    /**
     * A provider can successfully mutate its own ledger, then throw before
     * returning EconomyResponse. This is an UNCERTAIN result, not a definite
     * failure. Neither a reroll charge nor a quest reward may be replayed
     * automatically; the operator must reconcile the actual account ledger.
     *
     * Run the test against a real persisted economy account in each selected
     * provider/bridge variant. Fault injection is a disposable, highest-priority
     * Vault Economy service; it never enters the distributable plugin.
     */
    private void verifyAmbiguousMoneyOutcomes(Player player, Economy real) {
        requireAmount(real, player, 105.5D, "pre-fault real economy balance");

        final FaultProvider withdrawal = faultingProvider(real, "withdrawPlayer", true);
        Bukkit.getServicesManager().register(Economy.class, withdrawal.economy(), this,
                ServicePriority.Highest);
        try {
            require(VaultHook.getEconomy() == withdrawal.economy(),
                    "Uncertain-withdrawal test provider not selected");
            require(RerollCostService.tryCharge(player) == null,
                    "Post-commit withdrawal exception must never report a confirmed reroll charge");
            require(withdrawal.calls().get() == 1,
                    "Unconfirmed withdrawal was executed more than once");
            requireAmount(real, player, 98.5D,
                    "Provider already charged 7.0 before throwing");
        } finally {
            Bukkit.getServicesManager().unregister(Economy.class, withdrawal.economy());
        }
        require(VaultHook.getEconomy() == real,
                "Original economy not recovered after uncertain withdrawal");
        // An explicit *test-only* administrative reconciliation: ODailyQuests
        // must NOT blindly refund when the withdrawal result is unknown.
        requireSuccess(real.depositPlayer(player, 7.0D),
                "Operator reconciliation of uncertain 7.0 withdrawal");
        requireAmount(real, player, 105.5D, "post-withdrawal reconciliation");
        getLogger().info("ODQ_ECON_UNCERTAIN_WITHDRAW_PASS " + phase
                + " providerChangedBeforeException=false calls=1"
                + " chargedBeforeThrow=true automaticRefund=false reconciled=7.0");

        final FaultProvider deposit = faultingProvider(real, "depositPlayer", true);
        Bukkit.getServicesManager().register(Economy.class, deposit.economy(), this,
                ServicePriority.Highest);
        try {
            require(VaultHook.getEconomy() == deposit.economy(),
                    "Uncertain-deposit test provider not selected");
            final Reward reward = new Reward(RewardType.MONEY, 12.5D, "");
            final Progression progression = new Progression(1, 12.5D, 1, false);
            require(RewardManager.settleQuestMoneyReward(player, reward, progression)
                            == RewardManager.MoneySettlement.UNCONFIRMED,
                    "Post-commit deposit exception must not mark MONEY reward successful or rejected");
            require(deposit.calls().get() == 1,
                    "Unconfirmed MONEY reward deposited more than once");
            requireAmount(real, player, 118.0D,
                    "Provider already deposited 12.5 before throwing");
        } finally {
            Bukkit.getServicesManager().unregister(Economy.class, deposit.economy());
        }
        require(VaultHook.getEconomy() == real,
                "Original economy not recovered after uncertain deposit");
        requireSuccess(real.withdrawPlayer(player, 12.5D),
                "Operator reconciliation of uncertain 12.5 reward deposit");
        requireAmount(real, player, 105.5D, "post-reward reconciliation");
        getLogger().info("ODQ_ECON_UNCERTAIN_DEPOSIT_PASS " + phase
                + " calls=1 depositedBeforeThrow=true automaticRetry=false"
                + " reconciled=12.5");

        // A missing receipt is just as ambiguous as an exception: the
        // provider can commit to the persistent account and return null.
        // Keep the reroll unconfirmed and block MONEY replay, never treat
        // null as a definite refusal. Run against the real wallet here.
        final FaultProvider missingWithdrawalReceipt = faultingProvider(
                real, "withdrawPlayer", FaultMode.COMMIT_THEN_NULL);
        Bukkit.getServicesManager().register(Economy.class,
                missingWithdrawalReceipt.economy(), this, ServicePriority.Highest);
        try {
            require(VaultHook.getEconomy() == missingWithdrawalReceipt.economy(),
                    "Null-withdrawal provider was not selected");
            require(RerollCostService.tryCharge(player) == null,
                    "Post-commit null withdrawal must not permit a reroll");
            require(missingWithdrawalReceipt.calls().get() == 1,
                    "Null-withdrawal unexpectedly executed more than once");
            requireAmount(real, player, 98.5D,
                    "Provider already charged 7.0 before returning null");
        } finally {
            Bukkit.getServicesManager().unregister(Economy.class,
                    missingWithdrawalReceipt.economy());
        }
        require(VaultHook.getEconomy() == real,
                "Original provider not restored after null withdrawal");
        requireSuccess(real.depositPlayer(player, 7.0D),
                "Operator-only reconciliation of null-withdrawal debit");
        requireAmount(real, player, 105.5D, "post-null-withdrawal reconciliation");
        getLogger().info("ODQ_ECON_NULL_WITHDRAW_PASS " + phase
                + " calls=1 chargedBeforeNull=true automaticRefund=false reconciled=7.0");

        final FaultProvider missingDepositReceipt = faultingProvider(
                real, "depositPlayer", FaultMode.COMMIT_THEN_NULL);
        Bukkit.getServicesManager().register(Economy.class,
                missingDepositReceipt.economy(), this, ServicePriority.Highest);
        try {
            require(VaultHook.getEconomy() == missingDepositReceipt.economy(),
                    "Null-deposit provider was not selected");
            require(RewardManager.settleQuestMoneyReward(player,
                            new Reward(RewardType.MONEY, 12.5D, ""),
                            new Progression(1, 12.5D, 1, false))
                            == RewardManager.MoneySettlement.UNCONFIRMED,
                    "A null receipt after MONEY credit MUST be unconfirmed, never retryable");
            require(missingDepositReceipt.calls().get() == 1,
                    "Null-deposit unexpectedly executed more than once");
            requireAmount(real, player, 118.0D,
                    "Provider already credited 12.5 before returning null");
        } finally {
            Bukkit.getServicesManager().unregister(Economy.class,
                    missingDepositReceipt.economy());
        }
        require(VaultHook.getEconomy() == real,
                "Original provider not restored after null deposit");
        requireSuccess(real.withdrawPlayer(player, 12.5D),
                "Operator-only reconciliation of null-deposit credit");
        requireAmount(real, player, 105.5D, "post-null-deposit reconciliation");
        getLogger().info("ODQ_ECON_NULL_DEPOSIT_PASS " + phase
                + " calls=1 depositedBeforeNull=true automaticRetry=false reconciled=12.5");

        // Definite, non-mutating failures remain retryable. Differentiate
        // these from the ambiguous exception paths above.
        final FaultProvider declinedWithdraw = faultingProvider(real, "withdrawPlayer", false);
        Bukkit.getServicesManager().register(Economy.class, declinedWithdraw.economy(), this,
                ServicePriority.Highest);
        try {
            require(RerollCostService.tryCharge(player) == null,
                    "Explicitly rejected withdrawal was accepted");
            require(declinedWithdraw.calls().get() == 1,
                    "Rejected withdrawal attempted more than once");
            requireAmount(real, player, 105.5D,
                    "Explicit refusal must not debit the provider balance");
        } finally {
            Bukkit.getServicesManager().unregister(Economy.class, declinedWithdraw.economy());
        }
        final FaultProvider declinedDeposit = faultingProvider(real, "depositPlayer", false);
        Bukkit.getServicesManager().register(Economy.class, declinedDeposit.economy(), this,
                ServicePriority.Highest);
        try {
            require(RewardManager.settleQuestMoneyReward(player,
                            new Reward(RewardType.MONEY, 12.5D, ""),
                            new Progression(1, 12.5D, 1, false))
                            == RewardManager.MoneySettlement.REJECTED,
                    "Explicitly refused MONEY reward must remain retryable");
            require(declinedDeposit.calls().get() == 1,
                    "Rejected reward deposited more than once");
            requireAmount(real, player, 105.5D,
                    "Explicit refusal must not credit the provider balance");
        } finally {
            Bukkit.getServicesManager().unregister(Economy.class, declinedDeposit.economy());
        }
        require(VaultHook.getEconomy() == real,
                "Original provider not restored after definite refusal");
        getLogger().info("ODQ_ECON_REJECTED_PASS " + phase
                + " withdrawalCalls=1 depositCalls=1 balance=105.5");

        // Real account must remain exactly 105.5, including after a fresh
        // server process reloads this provider's on-disk account.
        requireAmount(real, player, 105.5D, "post-fault persistent wallet");
    }

    private record FaultProvider(Economy economy, AtomicInteger calls) {
    }

    private enum FaultMode {
        THROW_AFTER_COMMIT,
        COMMIT_THEN_NULL,
        EXPLICIT_REFUSAL
    }

    private FaultProvider faultingProvider(Economy original, String operation,
                                           boolean commitThenThrow) {
        return faultingProvider(original, operation,
                commitThenThrow ? FaultMode.THROW_AFTER_COMMIT : FaultMode.EXPLICIT_REFUSAL);
    }

    private FaultProvider faultingProvider(Economy original, String operation,
                                           FaultMode mode) {
        final AtomicInteger calls = new AtomicInteger();
        final Economy proxy = (Economy) Proxy.newProxyInstance(
                Economy.class.getClassLoader(),
                new Class<?>[]{Economy.class},
                (instance, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "equals" -> instance == args[0];
                            case "hashCode" -> System.identityHashCode(instance);
                            case "toString" -> "ODQ CI faulting economy (" + operation + ")";
                            default -> throw new IllegalStateException("Unknown Object method");
                        };
                    }
                    if ("getName".equals(method.getName()) && method.getParameterCount() == 0) {
                        return "ODQ CI faulting Vault provider";
                    }
                    if (operation.equals(method.getName())
                            && method.getParameterCount() == 2
                            && args != null && args.length == 2
                            && args[0] instanceof Player && args[1] instanceof Double) {
                        calls.incrementAndGet();
                        if (mode != FaultMode.EXPLICIT_REFUSAL) {
                            try {
                                final EconomyResponse result =
                                        (EconomyResponse) method.invoke(original, args);
                                requireSuccess(result,
                                        "Fault injection must first settle a real provider payment");
                            } catch (InvocationTargetException failure) {
                                throw failure.getCause();
                            }
                            if (mode == FaultMode.COMMIT_THEN_NULL) {
                                // Provider committed but lost the receipt.
                                return null;
                            }
                            throw new IllegalStateException(
                                    "CI_ONLY: provider threw AFTER committing");
                        }
                        return new EconomyResponse(0.0D,
                                original.getBalance((Player) args[0]),
                                EconomyResponse.ResponseType.FAILURE,
                                "CI_ONLY: explicitly refused before changing the balance");
                    }
                    try {
                        return method.invoke(original, args);
                    } catch (InvocationTargetException failure) {
                        throw failure.getCause();
                    }
                });
        return new FaultProvider(proxy, calls);
    }

    private static void requireAmount(Economy provider, Player player,
                                      double amount, String description) {
        final double observed = provider.getBalance(player);
        require(Double.isFinite(observed) && Math.abs(observed - amount) < EPSILON,
                description + ": expected " + amount + ", received " + observed);
    }

    private static void requireSuccess(EconomyResponse transaction, String purpose) {
        require(transaction != null && transaction.transactionSuccess(),
                purpose + ": Vault did not confirm the transaction"
                        + (transaction == null ? " (null)" : " (" + transaction.errorMessage + ")"));
    }

    private static void require(boolean condition, String detail) {
        if (!condition) throw new IllegalStateException(detail);
    }

    private void fail(String context, Throwable cause) {
        getLogger().severe("ODQ_ECON_FAIL " + phase + " " + context);
        if (cause != null) getLogger().severe("ODQ_ECON_FAIL " + cause);
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        if (USER.equals(event.getPlayer().getName()) && verified) {
            getLogger().info("ODQ_ECON_QUIT " + phase);
        }
    }
}

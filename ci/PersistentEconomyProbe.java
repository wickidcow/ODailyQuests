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

/**
 * CI ONLY. A real, persisted EssentialsX account through VaultUnlocked.
 * Nothing in this class is shipped in the production ODailyQuests JAR.
 */
public final class PersistentEconomyProbe extends JavaPlugin implements Listener {
    private static final String USER = "ODQEcoProbe";
    private static final double EPSILON = 0.001D;
    private String phase;
    private boolean verified;

    @Override
    public void onEnable() {
        phase = System.getProperty("odq.persistent.economy.phase", "");
        require(Boolean.getBoolean("odq.persistent.economy.probe"),
                "The persistent economy probe is disabled outside isolated CI");
        require("127.0.0.1".equals(Bukkit.getIp()) && !Bukkit.getOnlineMode(),
                "Economy probe must run on offline, loopback-only server");
        require(Bukkit.getBukkitVersion().startsWith("1.21.11"),
                "Economy fixture requires official Paper 1.21.11");
        require("initial".equals(phase) || "restart".equals(phase),
                "Unknown disposable economy phase");
        require(Bukkit.getPluginManager().isPluginEnabled("Essentials"),
                "Official EssentialsX provider is not enabled");
        require(Bukkit.getPluginManager().isPluginEnabled("Vault"),
                "Official VaultUnlocked provider is not enabled");
        require(Bukkit.getPluginManager().isPluginEnabled("ODailyQuests"),
                "ODailyQuests candidate is not enabled");
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("ODQ_ECON_BOOT " + phase + " isolation=loopback actualProvider=EssentialsX");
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
                        && economy.getName().toLowerCase(Locale.ROOT).contains("essentials"),
                "Vault provider is not EssentialsX: "
                        + (economy == null ? "missing" : economy.getName()));
        require(VaultHook.getEconomy() != null,
                "ODailyQuests did not discover the actual EssentialsX Vault provider");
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
                    "Invalid initial EssentialsX account balance");
            if (starting > EPSILON) {
                requireSuccess(economy.withdrawPlayer(player, starting),
                        "Reset disposable EssentialsX account to zero");
            }
            requireAmount(economy, player, 0.0D, "initial zero balance");
            require(RerollCostService.tryCharge(player) == null,
                    "Insufficient MONEY reroll unexpectedly charged zero-balance account");
            requireAmount(economy, player, 0.0D, "rejected insufficient-funds reroll");

            requireSuccess(economy.depositPlayer(player, 100.0D),
                    "Fund temporary EssentialsX account");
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
                    "ODailyQuests MONEY reward was not confirmed by EssentialsX");
            requireAmount(economy, player, 105.5D, "quest money reward");
            verifyLateProviderSwitchAndRefund(player, economy);
            getLogger().info("ODQ_ECON_PASS initial realProvider=true"
                    + " insufficientRejected=true charged=7.0 payout=12.5 balance=105.5");
        } else {
            // A *fresh process* must retrieve 105.5 from the persisted real account,
            // never from an in-memory Economy service installed by this probe.
            require(economy.hasAccount(player), "EssentialsX account was not persisted");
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
     * the real persisted EssentialsX balance after verifying this safeguard.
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

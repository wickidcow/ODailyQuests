package com.ordwen.odailyquests.probe;

import com.ordwen.odailyquests.externs.hooks.eco.VaultHook;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Strict CI-only, in-memory Vault Economy service. The VaultUnlocked JAR is
 * genuine and SHA-512 verified. This is NOT a real owner's economy database.
 * Intentionally fails on unrecognized transactions instead of faking success.
 */
final class FixtureEconomy implements InvocationHandler {
    private final Map<String, Double> balances = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> withdrawals = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> deposits = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> deniedDeposits = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> deniedWithdrawals = new ConcurrentHashMap<>();
    private final Set<String> rejectNextDeposit = ConcurrentHashMap.newKeySet();
    private final Set<String> rejectNextWithdrawal = ConcurrentHashMap.newKeySet();
    private final Economy service;

    private FixtureEconomy() {
        this.service = (Economy) Proxy.newProxyInstance(
                Economy.class.getClassLoader(),
                new Class<?>[]{Economy.class}, this);
    }

    static FixtureEconomy install(JavaPlugin plugin) {
        if (!Bukkit.getPluginManager().isPluginEnabled("Vault")) {
            throw new IllegalStateException("The official VaultUnlocked plugin is not enabled");
        }
        FixtureEconomy fixture = new FixtureEconomy();
        Bukkit.getServicesManager().register(
                Economy.class, fixture.service, plugin, ServicePriority.Highest);

        // ODailyQuests enabled before its CI-only dependent plugin. Reconnect
        // the actual Vault hook after registering our real Bukkit service.
        VaultHook.setupEconomy();
        if (VaultHook.getEconomy() != fixture.service) {
            throw new IllegalStateException("ODailyQuests did not adopt the Vault economy provider");
        }
        return fixture;
    }

    synchronized double balance(String player) {
        return balances.getOrDefault(player, 100D);
    }

    void denyNextDeposit(String player) {
        rejectNextDeposit.add(player);
    }

    void denyNextWithdrawal(String player) {
        rejectNextWithdrawal.add(player);
    }

    int deniedDepositCount(String player) {
        return count(deniedDeposits, player);
    }

    int deniedWithdrawalCount(String player) {
        return count(deniedWithdrawals, player);
    }

    int withdrawals(String player) {
        return count(withdrawals, player);
    }

    int deposits(String player) {
        return count(deposits, player);
    }

    private static int count(Map<String, AtomicInteger> values, String player) {
        AtomicInteger count = values.get(player);
        return count == null ? 0 : count.get();
    }

    private static String account(Object argument) {
        if (argument instanceof OfflinePlayer offline) {
            return offline.getName();
        }
        if (argument instanceof String text) {
            return text;
        }
        throw new IllegalArgumentException("Invalid Vault account type: " + argument);
    }

    private synchronized EconomyResponse transact(String user, double delta) {
        if (user == null || !Double.isFinite(delta)) {
            throw new IllegalArgumentException("Invalid test-only Vault transaction");
        }
        double previous = balance(user);
        if (delta > 0D && rejectNextDeposit.remove(user)) {
            deniedDeposits.computeIfAbsent(user, key -> new AtomicInteger()).incrementAndGet();
            return new EconomyResponse(delta, previous,
                    EconomyResponse.ResponseType.FAILURE, "CI fixture rejected first deposit");
        }
        if (delta < 0D && rejectNextWithdrawal.remove(user)) {
            deniedWithdrawals.computeIfAbsent(user, key -> new AtomicInteger()).incrementAndGet();
            return new EconomyResponse(-delta, previous,
                    EconomyResponse.ResponseType.FAILURE, "CI fixture rejected first withdrawal");
        }
        if (previous + delta < 0D) {
            return new EconomyResponse(Math.abs(delta), previous,
                    EconomyResponse.ResponseType.FAILURE, "Insufficient funds");
        }
        double updated = previous + delta;
        balances.put(user, updated);
        if (delta < 0D) {
            withdrawals.computeIfAbsent(user, key -> new AtomicInteger())
                    .incrementAndGet();
        } else if (delta > 0D) {
            deposits.computeIfAbsent(user, key -> new AtomicInteger())
                    .incrementAndGet();
        }
        return new EconomyResponse(Math.abs(delta), updated,
                EconomyResponse.ResponseType.SUCCESS, "");
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) {
        String operation = method.getName();
        if (method.getDeclaringClass() == Object.class) {
            return switch (operation) {
                case "toString" -> "ODQ-CI-Only-Vault-Economy";
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                default -> throw new UnsupportedOperationException(operation);
            };
        }
        return switch (operation) {
            case "isEnabled", "hasAccount", "createPlayerAccount" -> true;
            case "getName" -> "ODQ-CI-Only-Vault-Economy";
            case "hasBankSupport" -> false;
            case "fractionalDigits" -> 2;
            case "currencyNameSingular" -> "test credit";
            case "currencyNamePlural" -> "test credits";
            case "format" -> String.format(java.util.Locale.ROOT, "%.2f", ((Number) args[0]).doubleValue());
            case "getBalance" -> balance(account(args[0]));
            case "has" -> balance(account(args[0])) >= ((Number) args[args.length - 1]).doubleValue();
            case "withdrawPlayer" -> transact(account(args[0]),
                    -((Number) args[args.length - 1]).doubleValue());
            case "depositPlayer" -> transact(account(args[0]),
                    ((Number) args[args.length - 1]).doubleValue());
            case "getBanks" -> new ArrayList<String>();
            case "bankBalance", "bankHas", "bankWithdraw", "bankDeposit",
                 "isBankOwner", "isBankMember", "createBank", "deleteBank" ->
                    new EconomyResponse(0D, 0D, EconomyResponse.ResponseType.FAILURE,
                            "No banks in disposable CI Economy");
            default -> throw new UnsupportedOperationException(
                    "Unexpected CI Vault Economy method: " + operation);
        };
    }
}

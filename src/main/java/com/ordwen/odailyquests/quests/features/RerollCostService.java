package com.ordwen.odailyquests.quests.features;

import com.ordwen.odailyquests.tools.MainConfigCache;
import com.ordwen.odailyquests.externs.hooks.eco.VaultHook;
import com.ordwen.odailyquests.tools.PluginLogger;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.ChatColor;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.util.Locale;

/** Optional reroll charging. Missing configuration means rerolls remain free. */
public final class RerollCostService {

    /**
     * The exact economy provider that accepted a charge is part of the
     * transaction receipt. Never refund into whichever *different* plugin
     * happens to be registered later. The three-argument constructor is kept
     * for binary compatibility with integrations built against older versions.
     */
    public record Payment(boolean charged, String type, double amount, Economy provider) {
        public Payment(boolean charged, String type, double amount) {
            this(charged, type, amount, null);
        }

        public static Payment free() {
            return new Payment(false, "NONE", 0.0D, null);
        }
    }

    private RerollCostService() {}

    private static FileConfiguration config() {
        // Reroll menu clicks run on a player's region thread. Do not block that
        // thread by parsing config.yml for every click, charge, or message.
        return MainConfigCache.get();
    }

    public static Payment tryCharge(Player player) {
        FileConfiguration cfg = config();
        if (!cfg.getBoolean("reroll_cost.enabled", false) || player.hasPermission("odailyquests.reroll.free")) {
            return Payment.free();
        }

        String type = cfg.getString("reroll_cost.type", "NONE");
        type = type == null ? "NONE" : type.trim().toUpperCase(Locale.ROOT);
        double amount = Math.max(0.0D, cfg.getDouble("reroll_cost.amount", 0.0D));
        if (!Double.isFinite(amount)) {
            PluginLogger.error("Refusing non-finite reroll cost in config.yml");
            player.sendMessage(ChatColor.RED + "Invalid reroll cost. Contact an administrator.");
            return null;
        }
        if (amount <= 0.0D || type.equals("NONE")) return Payment.free();

        Economy chargedProvider = null;
        switch (type) {
            case "MONEY" -> {
                final Economy provider = VaultHook.getEconomy();
                if (provider == null) {
                    player.sendMessage(ChatColor.RED + "Reroll cost is set to MONEY, but Vault economy is unavailable.");
                    return null;
                }
                try {
                    if (!provider.has(player, amount)) {
                        sendInsufficient(player, cfg, amount, type);
                        return null;
                    }
                    final EconomyResponse result = provider.withdrawPlayer(player, amount);
                    if (result == null) {
                        // A provider may debit the account and fail to return
                        // its receipt. Unlike an explicit failure response,
                        // null is UNKNOWN, so retrying could charge twice.
                        PluginLogger.error("UNCONFIRMED Vault reroll charge for " + player.getName()
                                + " (" + amount + "): provider returned null after withdrawal. "
                                + "Verify the original economy ledger before retrying.");
                        player.sendMessage(ChatColor.RED + "Your reroll charge could not be confirmed. "
                                + "Contact an administrator before retrying.");
                        return null;
                    }
                    if (!result.transactionSuccess()) {
                        PluginLogger.warn("Vault explicitly refused the reroll payment for " + player.getName()
                                + ": " + result.errorMessage);
                        player.sendMessage(ChatColor.RED + "Unable to charge the reroll cost. Please try again.");
                        return null;
                    }
                    chargedProvider = provider;
                } catch (RuntimeException failure) {
                    // The provider may have debited before throwing, so do
                    // not auto-charge again or attempt a blind refund.
                    PluginLogger.error("UNCONFIRMED Vault reroll charge for " + player.getName()
                            + " (" + amount + "). Check the provider ledger before recovery: "
                            + failure);
                    player.sendMessage(ChatColor.RED + "Your reroll charge could not be confirmed. "
                            + "Contact an administrator before retrying.");
                    return null;
                }
            }
            case "EXP_LEVELS" -> {
                int levels = (int) Math.ceil(amount);
                if (player.getLevel() < levels) {
                    sendInsufficient(player, cfg, levels, type);
                    return null;
                }
                player.giveExpLevels(-levels);
                amount = levels;
            }
            default -> {
                player.sendMessage(ChatColor.RED + "Unknown reroll cost type: " + type + ".");
                return null;
            }
        }

        return new Payment(true, type, amount, chargedProvider);
    }

    public static void refund(Player player, Payment payment) {
        if (payment == null || !payment.charged()) return;
        switch (payment.type()) {
            case "MONEY" -> {
                final Economy provider = VaultHook.getEconomy();
                if (payment.provider() == null || payment.provider() != provider) {
                    PluginLogger.error("REFUND REQUIRES RECONCILIATION for " + player.getName()
                            + " (" + payment.amount() + "): the original Vault Economy service "
                            + "is missing or has changed. No new provider was credited.");
                    player.sendMessage(ChatColor.RED + "Your reroll refund needs administrator review. "
                            + "The active economy provider changed; no automatic refund was issued.");
                    return;
                }
                try {
                    final EconomyResponse result = payment.provider()
                            .depositPlayer(player, payment.amount());
                    if (result == null || !result.transactionSuccess()) {
                        PluginLogger.error("REFUND FAILED for " + player.getName()
                                + " (" + payment.amount() + "): "
                                + (result == null ? "Vault unavailable/null" : result.errorMessage));
                        player.sendMessage(ChatColor.RED + "Your reroll could not be performed, "
                                + "and its refund did not succeed. Contact an administrator.");
                    }
                } catch (RuntimeException failure) {
                    PluginLogger.error("UNCONFIRMED Vault reroll refund for " + player.getName()
                            + " (" + payment.amount() + "). Verify provider balance: " + failure);
                    player.sendMessage(ChatColor.RED + "Your reroll refund could not be confirmed. "
                            + "Contact an administrator.");
                }
            }
            case "EXP_LEVELS" -> player.giveExpLevels((int) Math.round(payment.amount()));
            default -> { }
        }
    }

    public static void sendChargedMessage(Player player, Payment payment) {
        if (payment == null || !payment.charged()) return;
        FileConfiguration cfg = config();
        String message = cfg.getString("reroll_cost.charged_message", "&eReroll cost: &6%amount% %type%&e.");
        if (message != null && !message.isBlank()) {
            player.sendMessage(ChatColor.translateAlternateColorCodes('&', message
                    .replace("%amount%", format(payment.amount()))
                    .replace("%type%", payment.type())));
        }
    }

    private static void sendInsufficient(Player player, FileConfiguration cfg, double amount, String type) {
        String message = cfg.getString("reroll_cost.insufficient_message", "&cYou need %amount% %type% to reroll a quest.");
        if (message != null) {
            player.sendMessage(ChatColor.translateAlternateColorCodes('&', message
                    .replace("%amount%", format(amount))
                    .replace("%type%", type)));
        }
    }

    private static String format(double amount) {
        if (amount == Math.rint(amount)) return Long.toString(Math.round(amount));
        return String.format(Locale.ROOT, "%.2f", amount);
    }
}

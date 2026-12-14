package com.ordwen.odailyquests.externs.hooks.eco;

import com.ordwen.odailyquests.tools.PluginLogger;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Resolves the active standard Vault Economy service. Classic Vault 1.7.x,
 * VaultUnlocked and CMI's Vault bridge all expose this same legacy API.
 *
 * Never cache an economy object forever: providers can register after this
 * plugin enables (particularly CMI injectors), be replaced by higher-priority
 * services, or unregister during a restart/reload. Resolve the live highest
 * priority registration for each *transaction*, not each quest-progress tick.
 *
 * A plugin declaring itself as Vault isn't required if another enabled
 * plugin provides the exact same API service type.
 */
public final class VaultHook {
    private static final AtomicReference<Economy> LAST_OBSERVED = new AtomicReference<>();

    private VaultHook() {
    }

    /** Called during startup. Late providers are discovered on first use. */
    public static void setupEconomy() {
        getEconomy();
    }

    public static Economy getEconomy() {
        // A bridge is a *service contract*, not a plugin filename. Some
        // providers (e.g. a Vault-compatible all-in-one economy) bundle the
        // standard API and register the Economy service without installing a
        // standalone Vault.jar. Resolve the actual service by its type.
        //
        // Economy is compileOnly. With no Vault API installed at all, the
        // class literal may be unavailable; fail closed rather than requiring
        // a hard dependency for non-money quests and server startup.
        final RegisteredServiceProvider<Economy> registration;
        try {
            registration = Bukkit.getServicesManager().getRegistration(Economy.class);
        } catch (NoClassDefFoundError missingOptionalVaultApi) {
            reportTransition(null, null);
            return null;
        }

        // A still-registered provider belonging to a disabled plugin must
        // never receive new charges, refunds or payouts.
        final Economy provider = registration == null || registration.getPlugin() == null
                || !registration.getPlugin().isEnabled() ? null : registration.getProvider();
        reportTransition(provider, registration);
        return provider;
    }

    private static void reportTransition(Economy current, RegisteredServiceProvider<Economy> registration) {
        final Economy previous = LAST_OBSERVED.get();
        if (current == previous || !LAST_OBSERVED.compareAndSet(previous, current)) return;

        if (current == null) {
            if (previous != null) {
                PluginLogger.warn("Vault economy service became unavailable; MONEY transactions are now blocked.");
            }
            return;
        }

        // Use only the registered service, never infer the economy from the
        // presence of EssentialsX/CMI/another plugin on the server.
        final String owner = registration == null || registration.getPlugin() == null
                ? "unknown" : registration.getPlugin().getName();
        String providerName;
        try {
            providerName = current.getName();
        } catch (RuntimeException | LinkageError error) {
            providerName = current.getClass().getName();
        }
        if (previous != null) {
            PluginLogger.warn("Vault economy provider changed while ODailyQuests was running. "
                    + "Pending refunds from the previous provider require matching provider identity.");
        }
        PluginLogger.info("Active Vault economy service: " + providerName
                + " (registered by " + owner + ", priority "
                + (registration == null ? "unknown" : registration.getPriority()) + ").");
    }
}

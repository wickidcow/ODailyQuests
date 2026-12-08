package com.ordwen.odailyquests.events.listeners.crate;

import com.ordwen.odailyquests.ODailyQuests;
import com.ordwen.odailyquests.quests.player.progression.PlayerProgressor;
import com.ordwen.odailyquests.tools.PluginLogger;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** Optional hook: v6 event or v7 completed pipeline, never both. */
public final class CrateOpenListener extends PlayerProgressor implements Listener {
    private static final String API = "su.nightexpress.excellentcrates.api.";
    private static final String LEGACY_EVENT = API + "event.CrateOpenEvent";
    private static volatile String hookStatus = "not registered";
    private static ODailyQuests registeredOwner;
    private final Set<Object> completed = Collections.newSetFromMap(new WeakHashMap<>());
    private final ODailyQuests owner;
    private final Plugin provider;

    private CrateOpenListener(ODailyQuests owner, Plugin provider) {
        this.owner = owner;
        this.provider = provider;
    }

    public static String status() {
        Plugin crates = Bukkit.getPluginManager().getPlugin("ExcellentCrates");
        return crates == null || !crates.isEnabled() ? "not installed/enabled" : hookStatus;
    }

    public static synchronized void register(PluginManager manager, ODailyQuests owner) {
        Plugin crates = manager.getPlugin("ExcellentCrates");
        if (crates == null || !crates.isEnabled() || registeredOwner == owner) return;
        CrateOpenListener listener = new CrateOpenListener(owner, crates);
        String version = crates.getDescription().getVersion();
        try {
            // Probe the actual v7 service type, not an event shared with another provider.
            Class<?> api;
            try {
                api = listener.load(API + "ExcellentCratesAPI");
            } catch (ClassNotFoundException missingV7) {
                if (!version.startsWith("6.")) throw missingV7;
                listener.registerLegacy(manager);
                registeredOwner = owner;
                hookStatus = "v6 legacy event (" + version + ")";
                return;
            }
            listener.registerPipeline(api);
            registeredOwner = owner;
            hookStatus = "v7 pipeline executor (" + version + ")";
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            hookStatus = "unavailable (" + version + "): " + ex.getClass().getSimpleName();
            PluginLogger.warn("ExcellentCrates quest hook could not register: " + ex);
        }
    }

    private Class<?> load(String name) throws ClassNotFoundException {
        return Class.forName(name, false, provider.getClass().getClassLoader());
    }

    @SuppressWarnings("unchecked")
    private void registerLegacy(PluginManager manager) throws ReflectiveOperationException {
        Class<? extends Event> eventClass = load(LEGACY_EVENT).asSubclass(Event.class);
        Method playerMethod = eventClass.getMethod("getPlayer");
        Method crateMethod = eventClass.getMethod("getCrate");
        Method id = crateMethod.getReturnType().getMethod("getId");
        Method name = crateMethod.getReturnType().getMethod("getName");
        manager.registerEvent(eventClass, this, EventPriority.MONITOR, (ignored, event) -> {
            if (event instanceof Cancellable cancellable && cancellable.isCancelled()) return;
            try {
                Object crate = crateMethod.invoke(event);
                if (playerMethod.invoke(event) instanceof Player player && crate != null) {
                    progress(player, (String) id.invoke(crate), (String) name.invoke(crate), 1);
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                PluginLogger.warn("ExcellentCrates v6 quest hook failed: " + ex);
            }
        }, owner, true);
    }

    private void registerPipeline(Class<?> apiClass) throws ReflectiveOperationException {
        RegisteredServiceProvider<?> registration = Bukkit.getServicesManager().getRegistration(apiClass);
        if (registration == null) throw new IllegalStateException("ExcellentCrates API service not registered");
        Class<?> cratesApi = load(API + "crate.CratesAPI");
        Class<?> pipelineApi = load(API + "crate.pipeline.PipelineAPI");
        Class<?> executor = load(API + "crate.pipeline.PipelineExecutor");
        Class<?> crateType = load(API + "crate.Crate");
        Class<?> contextType = load(API + "crate.pipeline.context.PipelineContext");
        Class<?> keys = load(API + "crate.pipeline.component.PipelineComponentKeys");
        Class<?> batchType = load(API + "crate.batch.BatchPipelineComponent");

        Object crates = apiClass.getMethod("getCratesAPI").invoke(registration.getProvider());
        Object pipeline = cratesApi.getMethod("pipeline").invoke(crates);
        Method crateId = crateType.getMethod("id");
        Method idValue = crateId.getReturnType().getMethod("value");
        Method display = crateType.getMethod("getDisplay");
        Method name = display.getReturnType().getMethod("getName");
        Object batchKey = keys.getField("BATCH").get(null);
        Method component = contextType.getMethod("getComponentOrNull", keys.getField("BATCH").getType());
        Method selected = batchType.getMethod("getSelectedAmount");

        Object callback = Proxy.newProxyInstance(executor.getClassLoader(), new Class<?>[]{executor},
                (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "equals" -> proxy == args[0];
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "toString" -> "ODailyQuests ExcellentCrates executor";
                            default -> null;
                        };
                    }
                    if (!method.getName().equals("execute") || !owner.isEnabled() || !provider.isEnabled()) return null;
                    try {
                        Player player = (Player) args[0];
                        Object crate = args[1], context = args[2];
                        if (context == null || crate == null || player == null) return null;
                        Object batch = component.invoke(context, batchKey);
                        int amount = openingCount(batch == null ? null : (Integer) selected.invoke(batch));
                        if (amount == 0) return null;
                        String id = (String) idValue.invoke(crateId.invoke(crate));
                        Object data = display.invoke(crate);
                        String displayName = data == null ? null : (String) name.invoke(data);
                        synchronized (completed) {
                            if (!completed.add(context)) return null;
                        }
                        progress(player, id, displayName, amount);
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                        // An optional quest hook must never abort the provider's reward pipeline.
                        PluginLogger.warn("ExcellentCrates v7 quest hook failed: " + ex);
                    }
                    return null;
                });
        pipelineApi.getMethod("registerExecutor", executor).invoke(pipeline, callback);
    }

    static int openingCount(Integer selected) {
        return selected == null ? 1 : Math.max(0, selected);
    }

    private void progress(Player player, String id, String name, int amount) {
        if (!owner.isEnabled() || !provider.isEnabled() || amount <= 0) return;
        Runnable apply = () -> {
            if (owner.isEnabled() && provider.isEnabled() && player.isOnline()) {
                setPlayerQuestProgression(new CrateQuestProgressEvent(id, name), player, amount, "CRATE_OPEN");
            }
        };
        if (Bukkit.isPrimaryThread()) apply.run();
        else ODailyQuests.morePaperLib.scheduling().entitySpecificScheduler(player)
                .runDelayed(apply, () -> {}, 1L);
    }
}

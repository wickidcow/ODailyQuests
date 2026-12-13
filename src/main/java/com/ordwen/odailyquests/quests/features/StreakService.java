package com.ordwen.odailyquests.quests.features;

import com.ordwen.odailyquests.ODailyQuests;
import com.ordwen.odailyquests.quests.player.PlayerQuests;
import com.ordwen.odailyquests.tools.AtomicYamlStore;
import com.ordwen.odailyquests.tools.MainConfigCache;
import com.ordwen.odailyquests.tools.PluginLogger;
import com.ordwen.odailyquests.tools.RenewSchedule;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Optional consecutive-completion streaks stored outside the main progression schema. */
public final class StreakService {

    private record State(int streak, String lastPeriod) {}

    private static final Map<UUID, State> STATES = new ConcurrentHashMap<>();
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "ODailyQuests-StreakIO");
        thread.setDaemon(true);
        return thread;
    });
    private static volatile boolean loaded;

    private StreakService() {}

    private static File stateFile() {
        return new File(ODailyQuests.INSTANCE.getDataFolder(), "streaks.yml");
    }

    private static FileConfiguration config() {
        return MainConfigCache.get();
    }

    private static synchronized void ensureLoaded() {
        if (loaded) return;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(stateFile());
        ConfigurationSection players = yaml.getConfigurationSection("players");
        if (players != null) {
            for (String rawUuid : players.getKeys(false)) {
                try {
                    UUID uuid = UUID.fromString(rawUuid);
                    STATES.put(uuid, new State(
                            players.getInt(rawUuid + ".streak", 0),
                            players.getString(rawUuid + ".last_period", "")
                    ));
                } catch (IllegalArgumentException ignored) {
                    PluginLogger.warn("Ignoring invalid UUID in streaks.yml: " + rawUuid);
                }
            }
        }
        loaded = true;
    }

    public static void recordCompletedPeriod(Player player, PlayerQuests playerQuests) {
        FileConfiguration cfg = config();
        if (!cfg.getBoolean("streak_rewards.enabled", false)) return;
        if (playerQuests == null || playerQuests.getQuests().isEmpty()) return;

        ensureLoaded();
        RenewSchedule.Settings settings = RenewSchedule.settings();
        ZoneId zone = RenewSchedule.isValid(settings) ? settings.zone() : ZoneId.systemDefault();
        String period = Instant.ofEpochMilli(playerQuests.getTimestamp()).atZone(zone).toLocalDate().toString();

        UUID uuid = player.getUniqueId();
        boolean completed = playerQuests.getAchievedQuests() >= playerQuests.getQuests().size();
        final boolean[] updated = {false};
        final int[] milestone = {0};
        // Avoid duplicate streak increments for the same period on concurrent region threads.
        STATES.compute(uuid, (ignored, prior) -> {
            State old = prior == null ? new State(0, "") : prior;
            if (period.equals(old.lastPeriod())) return old;
            int next = completed ? old.streak() + 1 : 0;
            updated[0] = true;
            if (completed && next > 0) milestone[0] = next;
            return new State(next, period);
        });
        if (!updated[0]) return;
        saveAsync();
        if (milestone[0] > 0) giveMilestoneReward(player, milestone[0], cfg);
    }

    public static int getStreak(UUID uuid) {
        ensureLoaded();
        return STATES.getOrDefault(uuid, new State(0, "")).streak();
    }

    private static void giveMilestoneReward(Player player, int streak, FileConfiguration cfg) {
        for (String raw : cfg.getStringList("streak_rewards.milestones." + streak + ".commands")) {
            if (raw == null || raw.isBlank()) continue;
            String command = raw.replace("%player%", player.getName()).replace("%streak%", String.valueOf(streak));
            ODailyQuests.morePaperLib.scheduling().globalRegionalScheduler().run(() ->
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command));
        }
    }

    private static void saveAsync() {
        Map<UUID, State> snapshot = Map.copyOf(STATES);
        IO.execute(() -> {
            YamlConfiguration yaml = new YamlConfiguration();
            for (Map.Entry<UUID, State> entry : snapshot.entrySet()) {
                String base = "players." + entry.getKey();
                yaml.set(base + ".streak", entry.getValue().streak());
                yaml.set(base + ".last_period", entry.getValue().lastPeriod());
            }
            try {
                AtomicYamlStore.save(yaml, stateFile());
            } catch (IOException exception) {
                PluginLogger.error("Unable to save streaks.yml: " + exception.getMessage());
            }
        });
    }
    /** Drain pending writes on a clean server shutdown. */
    public static void flushOnShutdown() {
        if (loaded && !IO.isShutdown()) saveAsync();
        IO.shutdown();
        try {
            if (!IO.awaitTermination(10, TimeUnit.SECONDS)) {
                PluginLogger.warn("Streak persistence did not finish before shutdown timeout.");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            PluginLogger.warn("Interrupted while flushing player streaks.");
        }
    }
}

package com.ordwen.odailyquests.probe;

import com.ordwen.odailyquests.quests.player.PlayerQuests;
import com.ordwen.odailyquests.quests.player.QuestsManager;
import com.ordwen.odailyquests.quests.player.progression.Progression;
import com.ordwen.odailyquests.quests.types.AbstractQuest;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.logging.Level;

/**
 * CI only: checkpoint with the ACTUAL v3.0.15 JAR, replace it after shutdown,
 * and verify the same player state with v3.0.16. Never shipped to servers.
 */
public final class UpgradeRuntimeProbe extends JavaPlugin implements Listener {
    private static final String PLAYER = "ODQCrateProbe";
    private static final String BEFORE = "before";
    private static final String AFTER = "after";
    private String phase;

    @Override
    public void onEnable() {
        if (!Boolean.getBoolean("odq.upgrade.probe")
                || Bukkit.getOnlineMode()
                || !"127.0.0.1".equals(Bukkit.getIp())) {
            throw new IllegalStateException("Upgrade fixture requires an isolated offline loopback server");
        }
        phase = System.getProperty("odq.upgrade.phase", "");
        if (!BEFORE.equals(phase) && !AFTER.equals(phase)) {
            throw new IllegalStateException("Unknown disposable upgrade phase");
        }
        String version = Bukkit.getPluginManager().getPlugin("ODailyQuests")
                .getDescription().getVersion();
        String expected = BEFORE.equals(phase) ? "3.0.15" : "3.0.16";
        if (!expected.equals(version)) {
            throw new IllegalStateException("Wrong real plugin JAR version: "
                    + version + ", expected " + expected);
        }
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("ODQ_UPGRADE_BOOT phase=" + phase + " odailyquests=" + version);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!PLAYER.equals(player.getName())) return;
        final int[] tries = {0};
        final BukkitTask[] pending = new BukkitTask[1];
        pending[0] = Bukkit.getScheduler().runTaskTimer(this, () -> {
            if (!player.isOnline()) {
                pending[0].cancel();
                return;
            }
            PlayerQuests quests = QuestsManager.getActiveQuests().get(player.getName());
            if (quests == null || quests.getQuests().isEmpty()) {
                if (++tries[0] >= 150) {
                    fail("Player quests were not loaded after 150 test ticks", null);
                    pending[0].cancel();
                }
                return;
            }
            pending[0].cancel();
            try {
                if (BEFORE.equals(phase)) saveOldSnapshot(player, quests);
                else verifyUpgrade(player, quests);
            } catch (Throwable failure) {
                fail("Upgrade assertion failed in " + phase, failure);
            }
        }, 40L, 2L);
    }

    private Path fixtureFile() {
        return getDataFolder().toPath().resolve("old-player.properties");
    }

    private void saveOldSnapshot(Player player, PlayerQuests playerQuests) throws IOException {
        Path file = fixtureFile();
        require(!Files.exists(file), "Upgrade snapshot must not already exist");
        require(Bukkit.isPrimaryThread(), "Old player snapshot read off Paper main thread");
        require(playerQuests.getRecentlyRolled() == 0, "Fresh player already has reroll history");

        // Mutate *only* the disposable test player's already assigned state.
        Progression first = playerQuests.getQuests().values().iterator().next();
        require(!first.isAchieved() && first.getAdvancement() == 0, "Expected fresh quest");
        first.increaseAdvancement();
        playerQuests.setTotalAchievedQuests(37);
        playerQuests.setRecentRerolls(1);
        playerQuests.setTotalCategoryAchievedQuests("easy", 12);

        Properties props = new Properties();
        props.setProperty("uuid", player.getUniqueId().toString());
        props.setProperty("name", player.getName());
        props.setProperty("timestamp", Long.toString(playerQuests.getTimestamp()));
        props.setProperty("total", Integer.toString(playerQuests.getTotalAchievedQuests()));
        props.setProperty("rerolls", Integer.toString(playerQuests.getRecentlyRolled()));
        props.setProperty("easy", Integer.toString(playerQuests.getTotalAchievedQuestsByCategory("easy")));
        props.setProperty("quests", Integer.toString(playerQuests.getQuests().size()));
        int i = 0;
        for (Map.Entry<AbstractQuest, Progression> entry : playerQuests.getQuests().entrySet()) {
            AbstractQuest quest = entry.getKey();
            Progression progress = entry.getValue();
            String prefix = "quest." + i++ + ".";
            props.setProperty(prefix + "category", quest.getCategoryName());
            props.setProperty(prefix + "index", Integer.toString(quest.getQuestIndex()));
            props.setProperty(prefix + "required", Integer.toString(progress.getRequiredAmount()));
            props.setProperty(prefix + "advancement", Integer.toString(progress.getAdvancement()));
            props.setProperty(prefix + "achieved", Boolean.toString(progress.isAchieved()));
            props.setProperty(prefix + "selected", Integer.toString(progress.getSelectedRequiredIndex()));
            props.setProperty(prefix + "reward", Double.toString(progress.getRewardAmount()));
        }
        Files.createDirectories(file.getParent());
        try (OutputStream out = Files.newOutputStream(file)) {
            props.store(out, "Disposable real 3.0.15 -> 3.0.16 upgrade verification");
        }
        getLogger().info("ODQ_UPGRADE_SAVED before player=" + player.getName()
                + " quests=" + i + " advance0=1 total=37 rerolls=1 easy=12");
    }

    private void verifyUpgrade(Player player, PlayerQuests playerQuests) throws IOException {
        Path file = fixtureFile();
        require(Files.isRegularFile(file), "Original 3.0.15 snapshot is missing");
        require(Bukkit.isPrimaryThread(), "Upgraded player verified off Paper main thread");
        Properties old = new Properties();
        try (InputStream input = Files.newInputStream(file)) {
            old.load(input);
        }
        require(player.getName().equals(old.getProperty("name")), "Player name changed");
        require(player.getUniqueId().toString().equals(old.getProperty("uuid")), "Player UUID changed");
        eqLong(old, "timestamp", playerQuests.getTimestamp());
        eqInt(old, "total", playerQuests.getTotalAchievedQuests());
        eqInt(old, "rerolls", playerQuests.getRecentlyRolled());
        eqInt(old, "easy", playerQuests.getTotalAchievedQuestsByCategory("easy"));

        int count = Integer.parseInt(old.getProperty("quests", "-1"));
        require(playerQuests.getQuests().size() == count,
                "Quest count changed on upgrade: " + playerQuests.getQuests().size() + " vs " + count);
        int i = 0;
        for (Map.Entry<AbstractQuest, Progression> entry : playerQuests.getQuests().entrySet()) {
            AbstractQuest quest = entry.getKey();
            Progression progress = entry.getValue();
            String prefix = "quest." + i++ + ".";
            require(quest.getCategoryName().equals(old.getProperty(prefix + "category")),
                    "Quest category lost at position " + (i - 1));
            eqInt(old, prefix + "index", quest.getQuestIndex());
            eqInt(old, prefix + "required", progress.getRequiredAmount());
            eqInt(old, prefix + "advancement", progress.getAdvancement());
            require(Boolean.toString(progress.isAchieved()).equals(old.getProperty(prefix + "achieved")),
                    "Quest completion status changed at position " + (i - 1));
            eqInt(old, prefix + "selected", progress.getSelectedRequiredIndex());
            double oldReward = Double.parseDouble(old.getProperty(prefix + "reward"));
            require(Math.abs(oldReward - progress.getRewardAmount()) < 0.0001,
                    "Resolved reward amount changed at position " + (i - 1));
        }
        getLogger().info("ODQ_UPGRADE_VERIFIED after player=" + player.getName()
                + " quests=" + count + " advance0=1 total=37 rerolls=1 easy=12");
    }

    private static void eqInt(Properties old, String key, int current) {
        require(Integer.parseInt(old.getProperty(key, "-999999")) == current,
                "Player data changed during upgrade: " + key + " now=" + current);
    }

    private static void eqLong(Properties old, String key, long current) {
        require(Long.parseLong(old.getProperty(key, "-999999")) == current,
                "Player data changed during upgrade: " + key + " now=" + current);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        if (PLAYER.equals(event.getPlayer().getName())) {
            getLogger().info("ODQ_UPGRADE_QUIT " + phase + " player=" + PLAYER);
        }
    }

    private void fail(String message, Throwable cause) {
        getLogger().log(Level.SEVERE, "ODQ_UPGRADE_FAIL " + message, cause);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}

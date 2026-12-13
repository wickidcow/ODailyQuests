package com.ordwen.odailyquests.probe;

import com.ordwen.odailyquests.quests.player.PlayerQuests;
import com.ordwen.odailyquests.quests.player.QuestsManager;
import com.ordwen.odailyquests.quests.player.progression.Progression;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * CI-only two-player region, fast reconnect and restart fixture. Not included in
 * ODailyQuests production JAR. Only operates on a disposable loopback server.
 */
public final class FoliaRegionProbe extends JavaPlugin implements Listener {
    private static final String A = "ODQRegionA";
    private static final String B = "ODQRegionB";
    private static final int TOTAL_A = 71;
    private static final int TOTAL_B = 72;
    private final Map<String, Player> online = new ConcurrentHashMap<>();
    private final Map<String, Integer> joins = new ConcurrentHashMap<>();
    private final Map<String, Boolean> placed = new ConcurrentHashMap<>();
    private String phase;

    @Override
    public void onEnable() {
        if (!Boolean.getBoolean("odq.connected.folia.probe")
                || Bukkit.getOnlineMode()
                || !"127.0.0.1".equals(Bukkit.getIp())) {
            throw new IllegalStateException("Refusing Folia probe outside disposable loopback fixture");
        }
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
        } catch (ClassNotFoundException missing) {
            throw new IllegalStateException("This fixture must run on Folia", missing);
        }
        getLogger().info("ODQ_FOLIA_CAPACITY configured_max=" + Bukkit.getMaxPlayers()
                + " online=" + Bukkit.getOnlinePlayers().size());
        phase = System.getProperty("odq.folia.phase", "");
        if (!phase.equals("initial") && !phase.equals("restart")) {
            throw new IllegalStateException("Unrecognized isolated Folia test phase");
        }
        Bukkit.getPluginManager().registerEvents(this, this);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        String name = player.getName();
        if (!name.equals(A) && !name.equals(B)) return;
        int visit = joins.merge(name, 1, Integer::sum);
        online.put(name, player);
        getLogger().info("ODQ_FOLIA_JOIN " + name + " visit=" + visit);
        // Folia has not finished registering the player in its chunk tracker
        // while PlayerJoinEvent fires. Async teleport *inside* this event can
        // remove an entity from a loader that has not added it yet.
        player.getScheduler().runDelayed(this, scheduled -> {
            if (!player.isOnline()) return;
            double x = name.equals(A) ? 0.5 : 4096.5;
            if (Math.abs(player.getLocation().getX() - x) < 8) {
                placed.put(name, Boolean.TRUE);
                getLogger().info("ODQ_FOLIA_PLACED " + name + " x=" + player.getLocation().getX());
                verify(player, visit, 0);
                return;
            }
            Location destination = new Location(player.getWorld(), x, 80.0, 0.5);
            try {
                player.teleportAsync(destination).whenComplete((success, failure) -> {
                    if (failure != null || !Boolean.TRUE.equals(success)) {
                        fail(name, "unable to teleport to independent region", failure);
                        return;
                    }
                    player.getScheduler().run(this, rescheduled -> {
                        if (!player.isOnline()) return;
                        placed.put(name, Boolean.TRUE);
                        getLogger().info("ODQ_FOLIA_PLACED " + name
                                + " x=" + player.getLocation().getX());
                        verify(player, visit, 0);
                    }, () -> {});
                });
            } catch (Throwable failure) {
                fail(name, "teleport could not be scheduled", failure);
            }
        }, () -> {}, 20L);
    }

    private void verify(Player player, int visit, int retries) {
        player.getScheduler().runDelayed(this, task -> {
            if (!player.isOnline()) return;
            String name = player.getName();
            String otherName = name.equals(A) ? B : A;
            Player other = online.get(otherName);
            if (other == null || !placed.containsKey(otherName)
                    || !QuestsManager.getActiveQuests().containsKey(name)) {
                if (retries >= 160) {
                    fail(name, "two-region placement or quest load timed out", null);
                    return;
                }
                verify(player, visit, retries + 1);
                return;
            }
            try {
                require(Bukkit.isOwnedByCurrentRegion(player), "player must run on its owner");
                require(!Bukkit.isOwnedByCurrentRegion(other),
                        "players must be owned by distinct regions");
                require(Math.abs(player.getLocation().getX()
                        - (name.equals(A) ? 0.5 : 4096.5)) < 8,
                        "player was not placed at its distant coordinate");

                PlayerQuests quests = QuestsManager.getActiveQuests().get(name);
                require(quests != null && !quests.getQuests().isEmpty(), "missing assigned quests");
                Progression first = quests.getQuests().values().iterator().next();
                if (visit == 1) verifyPlayerCommandAndGui(player);
                int expected = name.equals(A) ? TOTAL_A : TOTAL_B;
                int rerolls = name.equals(A) ? 2 : 3;
                if ("initial".equals(phase) && visit == 1) {
                    require(first.getAdvancement() == 0, "first-session progression was not fresh");
                    first.increaseAdvancement();
                    quests.setRecentRerolls(rerolls);
                    quests.setTotalAchievedQuests(expected);
                    quests.setTotalCategoryAchievedQuests("easy", expected);
                    getLogger().info("ODQ_FOLIA_PASS initial " + name + " owner=true other=false");
                } else {
                    require(first.getAdvancement() == 1,
                            "quest advancement was not preserved on reconnect/restart");
                    require(quests.getRecentlyRolled() == rerolls,
                            "rerolls were not preserved on reconnect/restart");
                    require(quests.getTotalAchievedQuests() == expected,
                            "global total was not preserved on reconnect/restart");
                    require(quests.getTotalAchievedQuestsByCategory("easy") == expected,
                            "category total was not preserved on reconnect/restart");
                    String stage = "restart".equals(phase) ? "restart" : "reconnect";
                    getLogger().info("ODQ_FOLIA_PASS " + stage + " " + name
                            + " owner=true other=false advancement=1");
                }
            } catch (Throwable error) {
                fail(name, "invalid region ownership or persisted quest state", error);
            }
        }, () -> {}, 5L);
    }

    /**
     * Invoke the real player command on its owning Folia region. Verify that
     * the plugin opens its quest inventory rather than merely returning true.
     * The network client is connected; this checks command and GUI creation,
     * not a physical client-originated inventory click packet.
     */
    private void verifyPlayerCommandAndGui(Player player) {
        player.addAttachment(this, "odailyquests.use", true);
        require(player.performCommand("dquests"), "player quests command was not handled");
        int slots = player.getOpenInventory().getTopInventory().getSize();
        require(slots >= 9, "player quests GUI did not open; top slots=" + slots);
        player.closeInventory();
        getLogger().info("ODQ_FOLIA_GUI_PASS " + phase + " " + player.getName()
                + " owner=true");
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (!player.getName().equals(A) && !player.getName().equals(B)) return;
        placed.remove(player.getName());
        online.remove(player.getName(), player);
        getLogger().info("ODQ_FOLIA_QUIT " + player.getName());
    }

    private void fail(String player, String reason, Throwable error) {
        getLogger().log(Level.SEVERE, "ODQ_FOLIA_FAIL " + player + " " + reason, error);
    }

    private static void require(boolean pass, String message) {
        if (!pass) throw new IllegalStateException(message);
    }
}

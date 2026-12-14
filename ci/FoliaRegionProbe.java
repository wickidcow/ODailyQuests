package com.ordwen.odailyquests.probe;

import com.ordwen.odailyquests.quests.player.PlayerQuests;
import com.ordwen.odailyquests.quests.player.QuestsManager;
import com.ordwen.odailyquests.quests.player.progression.Progression;
import com.ordwen.odailyquests.api.events.QuestCompletedEvent;
import com.ordwen.odailyquests.quests.types.inventory.GetQuest;
import com.ordwen.odailyquests.quests.features.RerollService;
import com.ordwen.odailyquests.quests.features.RerollCostService;
import com.ordwen.odailyquests.quests.types.AbstractQuest;
import com.ordwen.odailyquests.quests.types.item.BreakQuest;
import com.ordwen.odailyquests.quests.types.item.CraftQuest;
import com.ordwen.odailyquests.quests.types.shared.BasicQuest;
import com.ordwen.odailyquests.rewards.Reward;
import com.ordwen.odailyquests.rewards.RewardType;
import com.ordwen.odailyquests.commands.interfaces.playerinterface.PlayerQuestsHolder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.LinkedHashMap;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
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
    private final Set<String> guiOpened = ConcurrentHashMap.newKeySet();
    private final Set<String> guiClicked = ConcurrentHashMap.newKeySet();
    private final Set<String> mineStarted = ConcurrentHashMap.newKeySet();
    private final Set<String> mineCompleted = ConcurrentHashMap.newKeySet();
    private final Map<String, MineFixture> mining = new ConcurrentHashMap<>();
    private final Map<String, ClaimFixture> claims = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> rewardCredits = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> claimEvents = new ConcurrentHashMap<>();
    private final Set<String> claimStarted = ConcurrentHashMap.newKeySet();
    private final Set<String> claimCompleted = ConcurrentHashMap.newKeySet();
    private final Set<String> rerollStarted = ConcurrentHashMap.newKeySet();
    private final Set<String> rerollCompleted = ConcurrentHashMap.newKeySet();
    private final Map<String, AbstractQuest> firstQuestBeforeReroll = new ConcurrentHashMap<>();
    private final Set<String> craftStarted = ConcurrentHashMap.newKeySet();
    private final Set<String> craftCancelledChecked = ConcurrentHashMap.newKeySet();
    private final Set<String> craftCompleted = ConcurrentHashMap.newKeySet();
    private final Set<String> moneyStarted = ConcurrentHashMap.newKeySet();
    private final Set<String> moneyCompleted = ConcurrentHashMap.newKeySet();
    private final Set<String> moneyRetryOpened = ConcurrentHashMap.newKeySet();
    private final Map<String, MoneyFixture> moneyClaims = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> moneyCompletionEvents = new ConcurrentHashMap<>();
    private static final int LOAD_PLAYERS = 10;
    private static final int LOAD_TICK_SAMPLES = 80;
    private final Map<String, LoadMeter> loadMeters = new ConcurrentHashMap<>();
    private final Set<String> loadClientsReady = ConcurrentHashMap.newKeySet();
    private static final class LoadMeter {
        final double[] tickIntervalsMs = new double[LOAD_TICK_SAMPLES];
        int observedTicks;
        volatile boolean clicked;
    }
    private FixtureEconomy economy;
    private final Map<String, CraftFixture> crafting = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> craftAttempts = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> craftCompletions = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> craftRewards = new ConcurrentHashMap<>();
    private record CraftFixture(PlayerQuests previous, PlayerQuests fixture,
                                CraftQuest quest, Progression progress, CraftingInventory bench) {}
    private record MoneyFixture(PlayerQuests previous, PlayerQuests fixture,
                                AbstractQuest quest, Progression progress) {}
    private record MineFixture(PlayerQuests previous, PlayerQuests fixture,
                               Progression progress, Block target) {}
    private record ClaimFixture(PlayerQuests previous, PlayerQuests fixture,
                                AbstractQuest quest, Progression progress) {}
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
        var rewardCommand = getCommand("odqprobereward");
        require(rewardCommand != null, "Missing test-only reward command");
        rewardCommand.setExecutor((sender, command, alias, args) -> {
            require(sender == Bukkit.getConsoleSender(), "Fixture reward command not sent by console");
            require(args.length == 1 && (A.equals(args[0]) || B.equals(args[0])),
                    "Unexpected fixture reward target");
            int count = rewardCredits.computeIfAbsent(args[0], ignored -> new AtomicInteger())
                    .incrementAndGet();
            getLogger().info("ODQ_FOLIA_REWARD " + args[0] + " count=" + count);
            return true;
        });
        var craftCommand = getCommand("odqprobecraft");
        require(craftCommand != null, "Missing test-only crafting reward command");
        craftCommand.setExecutor((sender, command, alias, args) -> {
            require(sender == Bukkit.getConsoleSender(), "Craft reward was not dispatched by console");
            require(args.length == 1 && (A.equals(args[0]) || B.equals(args[0])),
                    "Unexpected crafting reward target");
            int count = craftRewards.computeIfAbsent(args[0], key -> new AtomicInteger())
                    .incrementAndGet();
            getLogger().info("ODQ_FOLIA_CRAFT_REWARD " + args[0] + " count=" + count);
            return true;
        });
        economy = FixtureEconomy.install(this);
        getLogger().info("ODQ_FOLIA_VAULT_READY provider=VaultUnlocked economy=CI-only");
        Bukkit.getPluginManager().registerEvents(this, this);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        String name = player.getName();
        if (isLoadPlayer(name)) {
            startLoadPlayer(player);
            return;
        }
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
                // Each session must receive a real client-originated window-click
                // packet. Only after the close button is handled can the quest
                // assignment be temporarily swapped for the mining fixture.
                if (!guiClicked.contains(name)) {
                    if (guiOpened.add(name)) verifyPlayerCommandAndGui(player);
                    if (retries >= 160) {
                        fail(name, "client window-click packet not processed", null);
                    } else {
                        verify(player, visit, retries + 1);
                    }
                    return;
                }
                // Only the FIRST menu's Close button is expected to leave no
                // quest inventory open. Once native mining begins, the claim
                // fixture deliberately opens a SECOND PlayerQuestsHolder GUI.
                // A two-region fixture controller may click player A's claim
                // while player B is still waiting; do not mistake B's live
                // claim menu for an unclosed first menu.
                if (!("initial".equals(phase) && visit == 1 && mineStarted.contains(name))) {
                    require(!(player.getOpenInventory().getTopInventory().getHolder()
                                    instanceof PlayerQuestsHolder),
                            "the original Close packet did not close the quest menu");
                }
                if ("initial".equals(phase) && visit == 1 && !mineCompleted.contains(name)) {
                    if (mineStarted.add(name)) beginRealMining(player, quests);
                    if (retries >= 160) {
                        fail(name, "client block-dig packet did not progress the BREAK quest", null);
                    } else {
                        verify(player, visit, retries + 1);
                    }
                    return;
                }

                if ("initial".equals(phase) && visit == 1 && !claimCompleted.contains(name)) {
                    if (claimStarted.add(name)) {
                        beginRealClaim(player, quests);
                    } else {
                        finishClaimWhenPaid(player, name);
                    }
                    if (!claimCompleted.contains(name)) {
                        if (retries >= 160) {
                            fail(name, "real client GET quest claim did not complete", null);
                        } else {
                            verify(player, visit, retries + 1);
                        }
                        return;
                    }
                    // Recheck the restored assignment on the next owner tick.
                    verify(player, visit, retries + 1);
                    return;
                }
                if ("initial".equals(phase) && visit == 1 && !rerollCompleted.contains(name)) {
                    if (rerollStarted.add(name)) {
                        beginGuiReroll(player, quests);
                    } else {
                        finishRerollWhenApplied(player, quests);
                    }
                    if (retries >= 160) {
                        fail(name, "real client reroll GUI did not apply one reroll", null);
                    } else {
                        verify(player, visit, retries + 1);
                    }
                    return;
                }

                if ("initial".equals(phase) && visit == 1 && !craftCompleted.contains(name)) {
                    if (craftStarted.add(name)) beginSurvivalCraft(player, quests);
                    else finishSurvivalCraftWhenPaid(player, name);
                    if (retries >= 160) {
                        fail(name, "survival crafting event/reward did not complete", null);
                    } else {
                        verify(player, visit, retries + 1);
                    }
                    return;
                }

                if ("initial".equals(phase) && visit == 1 && !moneyCompleted.contains(name)) {
                    if (moneyStarted.add(name)) beginMoneyClaim(player, quests);
                    else finishMoneyClaimWhenPaid(player, name);
                    if (retries >= 160) {
                        fail(name, "real Vault money reward claim did not complete", null);
                    } else {
                        verify(player, visit, retries + 1);
                    }
                    return;
                }

                Progression first = quests.getQuests().values().iterator().next();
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
     * Checks command/GUI creation on the player's owning region; the
     * subsequent client-originated click is verified in onInventoryClick.
     */
    private void verifyPlayerCommandAndGui(Player player) {
        player.addAttachment(this, "odailyquests.use", true);
        require(player.performCommand("dquests"), "player quests command was not handled");
        int slots = player.getOpenInventory().getTopInventory().getSize();
        require(slots >= 9, "player quests GUI did not open; top slots=" + slots);
        // Do not close the menu here: the pinned network client will click
        // its Close button (zero-based slot 36) using a genuine window packet.
        getLogger().info("ODQ_FOLIA_GUI_PASS " + stageFor(player.getName())
                + " " + player.getName() + " owner=true");
    }

    private String stageFor(String name) {
        if ("restart".equals(phase)) return "restart";
        return joins.getOrDefault(name, 0) <= 1 ? "initial" : "reconnect";
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        String name = player.getName();
        if (isLoadPlayer(name)) {
            if (event.getView().getTopInventory().getHolder() instanceof PlayerQuestsHolder
                    && event.getRawSlot() == 36) {
                try {
                    require(Bukkit.isOwnedByCurrentRegion(player),
                            "load-client menu click was not executed by entity owner");
                    require(event.isCancelled()
                                    && event.getCurrentItem() != null
                                    && event.getCurrentItem().getType() == Material.BARRIER,
                            "load-client quest menu Close click invalid");
                    LoadMeter meter = loadMeters.get(name);
                    require(meter != null && !meter.clicked, "duplicate load-client menu Close click");
                    meter.clicked = true;
                    loadClientsReady.add(name);
                    getLogger().info("ODQ_FOLIA_LOAD_CLICK_PASS " + name);
                } catch (Throwable problem) {
                    fail(name, "load-client inventory interaction failed", problem);
                }
            }
            return;
        }
        if (!name.equals(A) && !name.equals(B)) return;
        if (!(event.getView().getTopInventory().getHolder() instanceof PlayerQuestsHolder)) return;
        if (event.getRawSlot() != 36 || !guiOpened.contains(name)) return;
        try {
            require(event.isCancelled(), "quest GUI Close click should be cancelled");
            require(event.getCurrentItem() != null
                            && event.getCurrentItem().getType() == Material.BARRIER,
                    "Close item is not the configured BARRIER");
            require(guiClicked.add(name), "duplicate Close click packet");
            getLogger().info("ODQ_FOLIA_GUI_CLICK_PASS " + stageFor(name) + " " + name
                    + " slot=36 cancelled=true");
        } catch (Throwable failure) {
            fail(name, "real GUI click failed", failure);
        }
    }

    /**
     * Prepare one disposable BREAK assignment and a real STONE world block.
     * The Node client must send a block_dig packet to trigger Bukkit's
     * registered listener; no synthetic BlockBreakEvent is emitted here.
     */
    private void beginRealMining(Player player, PlayerQuests previous) {
        String name = player.getName();
        try {
            require(Bukkit.isOwnedByCurrentRegion(player), "mine setup is not region owned");
            var base = new BasicQuest(901, "ci-mine", "Mine one real stone", "easy",
                    List.of(), "BREAK", new ItemStack(Material.STONE), 1,
                    new ItemStack(Material.STONE), "2",
                    new Reward(RewardType.NONE, 0D, ""),
                    List.of(), List.of(), false, List.of(), List.of());
            BreakQuest mineQuest = new BreakQuest(base);
            mineQuest.getRequiredItems().add(new ItemStack(Material.STONE));
            Progression progress = new Progression(2, 0D, 0, false);
            LinkedHashMap<AbstractQuest, Progression> quests = new LinkedHashMap<>();
            quests.put(mineQuest, progress);
            PlayerQuests fixture = new PlayerQuests(System.currentTimeMillis(), quests);
            player.setGameMode(GameMode.CREATIVE);
            // Freeze the disposable client at its local region while the
            // controller sends the block-dig packet (it has no movement AI).
            player.setFlying(true);
            Location targetLocation = player.getLocation().clone().add(1, 0, 0);
            Block target = targetLocation.getBlock();
            target.setType(Material.STONE);
            require(QuestsManager.getActiveQuests().replace(name, previous, fixture),
                    "unable to install temporary BREAK quest for connected player");
            mining.put(name, new MineFixture(previous, fixture, progress, target));
            getLogger().info("ODQ_FOLIA_MINE_READY initial " + name
                    + " " + target.getX() + " " + target.getY() + " " + target.getZ()
                    + " gamemode=" + player.getGameMode() + " flying=" + player.isFlying());
        } catch (Throwable failure) {
            fail(name, "real mining setup failed", failure);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBlockDamage(BlockDamageEvent event) {
        String name = event.getPlayer().getName();
        MineFixture fixture = mining.get(name);
        if (fixture != null
                && fixture.target().getLocation().equals(event.getBlock().getLocation())) {
            getLogger().info("ODQ_FOLIA_MINE_DAMAGE initial " + name
                    + " cancelled=" + event.isCancelled());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBlockBroken(BlockBreakEvent event) {
        Player player = event.getPlayer();
        String name = player.getName();
        MineFixture fixture = mining.get(name);
        if (fixture == null || !fixture.target().getLocation().equals(event.getBlock().getLocation())) return;
        getLogger().info("ODQ_FOLIA_MINE_EVENT initial " + name
                + " cancelled=" + event.isCancelled()
                + " gamemode=" + player.getGameMode());
        if (event.isCancelled()) {
            fail(name, "client mining was cancelled by the server", null);
            return;
        }
        player.getScheduler().runDelayed(this, task -> {
            try {
                require(fixture.progress().getAdvancement() == 1,
                        "actual block break did not increment real quest progression exactly once");
                require(fixture.target().getType() == Material.AIR,
                        "the client's creative block-dig packet did not remove STONE");
                require(!fixture.progress().isAchieved(),
                        "one of two required stone blocks incorrectly completed the fixture");
                require(QuestsManager.getActiveQuests().replace(name,
                        fixture.fixture(), fixture.previous()),
                        "mining fixture failed to restore the real player quest assignments");
                mining.remove(name, fixture);
                require(mineCompleted.add(name), "duplicate mining completion");
                getLogger().info("ODQ_FOLIA_MINE_PASS initial " + name
                        + " advancement=1 packet=block_dig");
            } catch (Throwable failure) {
                fail(name, "real block dig did not complete through ODailyQuests", failure);
            }
        }, () -> fail(name, "mining player entity retired", null), 1L);
    }

    /**
     * Temporarily replace the active assignment with a GET quest. A real
     * network menu click must submit it through ODailyQuests and cause one
     * console-command reward, never a synthetic QuestCompletedEvent.
     */
    private void beginRealClaim(Player player, PlayerQuests previous) {
        String name = player.getName();
        try {
            require(Bukkit.isOwnedByCurrentRegion(player), "claim setup off player region");
            final ItemStack menu = new ItemStack(Material.PAPER);
            final ItemMeta meta = menu.getItemMeta();
            require(meta != null, "claim menu has no metadata");
            meta.getPersistentDataContainer().set(
                    new NamespacedKey(this, "ci_claim_owner"), PersistentDataType.STRING, name);
            menu.setItemMeta(meta);
            final var basic = new BasicQuest(902, "ci-claim", "Claim one real item", "easy",
                    List.of(), "GET", menu, 1, menu.clone(), "1",
                    new Reward(RewardType.COMMAND,
                            List.of("odqprobereward %player%"), ""),
                    List.of(), List.of(), false, List.of(), List.of());
            final GetQuest quest = new GetQuest(basic);
            quest.getRequiredItems().add(new ItemStack(Material.STONE));
            final Progression progress = new Progression(1, 0.0D, 0, false);
            final LinkedHashMap<AbstractQuest, Progression> only = new LinkedHashMap<>();
            only.put(quest, progress);
            final PlayerQuests fixture = new PlayerQuests(System.currentTimeMillis(), only);
            player.getInventory().setItem(0, new ItemStack(Material.STONE, 1));
            require(QuestsManager.getActiveQuests().replace(name, previous, fixture),
                    "cannot install isolated claim assignment");
            claims.put(name, new ClaimFixture(previous, fixture, quest, progress));
            require(player.performCommand("dquests"), "quest command failed to open claim menu");
            ItemStack clickItem = player.getOpenInventory().getTopInventory().getItem(11);
            require(clickItem != null && clickItem.getType() == Material.PAPER,
                    "the expected GET quest is not displayed in easy category slot 11");
            getLogger().info("ODQ_FOLIA_CLAIM_READY initial " + name + " slot=11");
        } catch (Throwable ex) {
            fail(name, "unable to prepare real GET quest claim", ex);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClaimCompleted(QuestCompletedEvent event) {
        String name = event.getPlayer().getName();
        ClaimFixture fixture = claims.get(name);
        if (fixture == null || fixture.quest() != event.getAbstractQuest()) return;
        int count = claimEvents.computeIfAbsent(name, key -> new AtomicInteger())
                .incrementAndGet();
        getLogger().info("ODQ_FOLIA_CLAIM_EVENT initial " + name + " count=" + count);
    }

    private void finishClaimWhenPaid(Player player, String name) {
        ClaimFixture fixture = claims.get(name);
        if (fixture == null) return;
        int paid = rewardCredits.getOrDefault(name, new AtomicInteger()).get();
        int events = claimEvents.getOrDefault(name, new AtomicInteger()).get();
        if (!fixture.progress().isAchieved() || paid == 0 || events == 0) return;
        try {
            require(paid == 1, "GET quest command reward was executed more than once");
            require(events == 1, "GET quest completion event delivered more than once");
            require(QuestsManager.getActiveQuests().replace(
                    name, fixture.fixture(), fixture.previous()),
                    "claim fixture could not restore the original player assignments");
            claims.remove(name, fixture);
            require(claimCompleted.add(name), "claim was completed twice");
            getLogger().info("ODQ_FOLIA_CLAIM_PASS initial " + name
                    + " commandRewards=1 completions=1");
        } catch (Throwable failure) {
            fail(name, "GET quest claim had incorrect reward accounting", failure);
        }
    }

    /** Reroll test uses the actual player command, choice GUI and one-quest GUI. */
    private void beginGuiReroll(Player player, PlayerQuests quests) {
        String name = player.getName();
        try {
            require(Bukkit.isOwnedByCurrentRegion(player), "reroll setup off owner region");
            require(quests.getRecentlyRolled() == 0, "new quest set already used a reroll");
            require(!quests.getQuests().isEmpty(), "no quest available to reroll");
            firstQuestBeforeReroll.put(name, quests.getQuests().keySet().iterator().next());
            player.addAttachment(this, "odailyquests.reroll", true);
            economy.denyNextWithdrawal(name);
            require(RerollCostService.tryCharge(player) == null,
                    "Rejected Vault withdrawal unexpectedly accepted");
            require(economy.deniedWithdrawalCount(name) == 1
                            && economy.withdrawals(name) == 0
                            && economy.balance(name) == 100D
                            && quests.getRecentlyRolled() == 0,
                    "Rejected paid reroll altered the balance or daily limit");
            getLogger().info("ODQ_FOLIA_VAULT_WITHDRAW_REJECT_PASS initial " + name
                    + " attempts=1 balance=100.0 rerolls=0");
            require(player.performCommand("dquests reroll"), "reroll menu command not handled");
            ItemStack firstOption = player.getOpenInventory().getTopInventory().getItem(11);
            require(firstOption != null && firstOption.getType() == Material.BOOK,
                    "choice menu missing one-quest reroll option at slot 11");
            getLogger().info("ODQ_FOLIA_REROLL_READY initial " + name + " choice=11");
        } catch (Throwable failure) {
            fail(name, "could not open the real reroll choice GUI", failure);
        }
    }

    private void finishRerollWhenApplied(Player player, PlayerQuests quests) {
        String name = player.getName();
        if (quests.getRecentlyRolled() == 0) return;
        try {
            require(quests.getRecentlyRolled() == 1, "one click consumed multiple reroll credits");
            final AbstractQuest previousQuest = firstQuestBeforeReroll.get(name);
            require(previousQuest != null && !quests.getQuests().containsKey(previousQuest),
                    "Paid reroll redrew the same quest instead of a different one");
            require(!player.hasPermission("odailyquests.bypass.rerolllimit"),
                    "test player accidentally has a reroll bypass");
            require(!RerollService.canRerollToday(player, false),
                    "normal player should have exhausted one daily reroll");
            require(economy != null, "CI-only Vault provider unavailable");
            require(economy.withdrawals(name) == 1,
                    "Paid reroll did not withdraw exactly once");
            require(economy.deposits(name) == 0,
                    "Unexpected money credit before GET money reward");
            require(economy.balance(name) == 93D,
                    "Seven-unit paid reroll produced wrong Vault balance: "
                            + economy.balance(name));
            getLogger().info("ODQ_FOLIA_VAULT_REROLL_PASS initial " + name
                    + " amount=7.0 balance=93.0 debits=1");
            require(rerollCompleted.add(name), "reroll was applied twice");
            getLogger().info("ODQ_FOLIA_REROLL_PASS initial " + name
                    + " rerolls=1 dailyLimitExhausted=true");
        } catch (Throwable failure) {
            fail(name, "reroll GUI did not apply exactly one action", failure);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRerollInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        String name = player.getName();
        if (!name.equals(A) && !name.equals(B)) return;
        String title = org.bukkit.ChatColor.stripColor(event.getView().getTitle());
        if ("Daily Reroll".equals(title) && event.getRawSlot() == 11) {
            getLogger().info("ODQ_FOLIA_REROLL_CHOICE_CLICK initial " + name);
        } else if ("Choose a Quest to Reroll".equals(title) && event.getRawSlot() == 10) {
            getLogger().info("ODQ_FOLIA_REROLL_SELECT_CLICK initial " + name);
        }
    }

    /**
     * Test-only survival crafting setup: one real registered vanilla recipe.
     * The material is placed into a legitimate workbench matrix by the fixture,
     * then an actual Minecraft client must click the crafted result slot.
     */
    private void beginSurvivalCraft(Player player, PlayerQuests previous) {
        String name = player.getName();
        try {
            require(Bukkit.isOwnedByCurrentRegion(player), "survival craft setup was not region-owned");
            ItemStack display = new ItemStack(Material.OAK_PLANKS);
            var basic = new BasicQuest(903, "ci-craft", "Craft four actual oak planks", "easy",
                    List.of(), "CRAFT", display, 1, display.clone(), "4",
                    new Reward(RewardType.COMMAND, List.of("odqprobecraft %player%"), ""),
                    List.of(), List.of(), false, List.of(), List.of());
            CraftQuest quest = new CraftQuest(basic);
            quest.getRequiredItems().add(new ItemStack(Material.OAK_PLANKS));
            Progression progression = new Progression(4, 0.0D, 0, false);
            LinkedHashMap<AbstractQuest, Progression> assignments = new LinkedHashMap<>();
            assignments.put(quest, progression);
            PlayerQuests fixture = new PlayerQuests(System.currentTimeMillis(), assignments);
            require(QuestsManager.getActiveQuests().replace(name, previous, fixture),
                    "cannot install test-only CRAFT quest");

            // The headless Minecraft client doesn't navigate or jump. Build a
            // real support block so changing out of creative does not drop it.
            Location platform = player.getLocation().clone().subtract(0, 1, 0);
            platform.getBlock().setType(Material.BEDROCK);
            player.setFlying(false);
            player.setGameMode(GameMode.SURVIVAL);
            player.setItemOnCursor(new ItemStack(Material.AIR));
            InventoryView view = player.openWorkbench(null, true);
            require(view != null && view.getTopInventory() instanceof CraftingInventory,
                    "Could not open real vanilla crafting workbench");
            CraftingInventory bench = (CraftingInventory) view.getTopInventory();
            ItemStack[] matrix = new ItemStack[bench.getMatrix().length];
            require(matrix.length == 9, "Expected a 3x3 vanilla workbench matrix");
            matrix[0] = new ItemStack(Material.OAK_LOG);
            crafting.put(name, new CraftFixture(previous, fixture, quest, progression, bench));
            bench.setMatrix(matrix);
            player.updateInventory();

            player.getScheduler().runDelayed(this, task -> {
                try {
                    if (!player.isOnline()) return;
                    CraftFixture current = crafting.get(name);
                    require(current != null && current.bench() == bench,
                            "Crafting inventory disappeared before first client click");
                    ItemStack result = bench.getResult();
                    require(bench.getRecipe() != null,
                            "Server did not match the vanilla oak-log to oak-planks recipe");
                    require(result != null && result.getType() == Material.OAK_PLANKS
                                    && result.getAmount() == 4,
                            "Server did not populate a real 4-plank recipe result");
                    player.updateInventory();
                    getLogger().info("ODQ_FOLIA_CRAFT_READY initial " + name
                            + " result=OAK_PLANKS amount=4 gamemode=" + player.getGameMode());
                } catch (Throwable failure) {
                    fail(name, "Vanilla survival workbench recipe setup failed", failure);
                }
            }, () -> fail(name, "Crafting player entity retired", null), 2L);
        } catch (Throwable failure) {
            fail(name, "Survival crafting fixture setup failed", failure);
        }
    }

    /**
     * The first *client-created* CraftItemEvent is cancelled to test that no
     * inputs or quest progress are consumed. The second click is allowed.
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCraftAttempt(CraftItemEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        String name = player.getName();
        CraftFixture fixture = crafting.get(name);
        if (fixture == null) return;
        if (event.getInventory().getType() != InventoryType.WORKBENCH) return;
        try {
            ItemStack result = event.getCurrentItem();
            require(result != null && result.getType() == Material.OAK_PLANKS,
                    "Workbench result was not OAK_PLANKS");
            int attempt = craftAttempts.computeIfAbsent(name, key -> new AtomicInteger())
                    .incrementAndGet();
            if (attempt == 1) {
                event.setCancelled(true);
                getLogger().info("ODQ_FOLIA_CRAFT_CANCEL_EVENT initial " + name + " attempt=1");
                player.getScheduler().runDelayed(this, task -> {
                    try {
                        require(fixture.progress().getAdvancement() == 0,
                                "Cancelled craft incorrectly advanced the quest");
                        require(!fixture.progress().isAchieved(), "Cancelled craft awarded completion");
                        ItemStack input = fixture.bench().getMatrix()[0];
                        require(input != null && input.getType() == Material.OAK_LOG
                                        && input.getAmount() == 1,
                                "Cancelled craft consumed the vanilla oak log");
                        require(craftRewards.getOrDefault(name, new AtomicInteger()).get() == 0,
                                "Cancelled craft delivered a command reward");
                        require(craftCancelledChecked.add(name), "Cancelled craft was processed twice");
                        getLogger().info("ODQ_FOLIA_CRAFT_CANCEL_PASS initial " + name
                                + " progress=0 inputPreserved=true reward=0");
                    } catch (Throwable failure) {
                        fail(name, "cancelled craft lost inventory or progressed quest", failure);
                    }
                }, () -> fail(name, "Player retired before cancellation check", null), 1L);
            } else if (attempt == 2) {
                require(craftCancelledChecked.contains(name),
                        "Second craft occurred before cancellation was verified");
                getLogger().info("ODQ_FOLIA_CRAFT_ALLOWED initial " + name + " attempt=2");
            } else {
                fail(name, "Duplicate native craft attempt " + attempt, null);
                event.setCancelled(true);
            }
        } catch (Throwable failure) {
            event.setCancelled(true);
            fail(name, "Invalid actual workbench craft event", failure);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCraftQuestCompleted(QuestCompletedEvent event) {
        String name = event.getPlayer().getName();
        CraftFixture fixture = crafting.get(name);
        if (fixture == null || fixture.quest() != event.getAbstractQuest()) return;
        int count = craftCompletions.computeIfAbsent(name, key -> new AtomicInteger())
                .incrementAndGet();
        getLogger().info("ODQ_FOLIA_CRAFT_COMPLETION initial " + name + " count=" + count);
    }

    private void finishSurvivalCraftWhenPaid(Player player, String name) {
        CraftFixture fixture = crafting.get(name);
        if (fixture == null || !fixture.progress().isAchieved()) return;
        int paid = craftRewards.getOrDefault(name, new AtomicInteger()).get();
        int completed = craftCompletions.getOrDefault(name, new AtomicInteger()).get();
        if (paid == 0 || completed == 0) return;
        try {
            require(craftCancelledChecked.contains(name), "Cancelled first craft was not observed");
            require(craftAttempts.get(name).get() == 2,
                    "Expected exactly one cancelled and one valid crafting click");
            require(fixture.progress().getAdvancement() == 4,
                    "Native craft did not give exactly four quest progress");
            require(completed == 1 && paid == 1,
                    "Craft completion or command reward executed more than once");
            int plankCount = 0;
            for (ItemStack item : player.getInventory().getContents()) {
                if (item != null && item.getType() == Material.OAK_PLANKS) {
                    plankCount += item.getAmount();
                }
            }
            ItemStack cursor = player.getItemOnCursor();
            if (cursor != null && cursor.getType() == Material.OAK_PLANKS)
                plankCount += cursor.getAmount();
            require(plankCount == 4,
                    "Real crafting did not produce exactly four oak planks: " + plankCount);
            require(QuestsManager.getActiveQuests().replace(
                    name, fixture.fixture(), fixture.previous()),
                    "Could not restore original quests after real survival crafting");
            crafting.remove(name, fixture);
            player.closeInventory();
            require(craftCompleted.add(name), "Craft fixture completed more than once");
            getLogger().info("ODQ_FOLIA_CRAFT_PASS initial " + name
                    + " progress=4 commandRewards=1 completions=1 output=4"
                    + " cancelledFirst=true mode=SURVIVAL");
        } catch (Throwable failure) {
            fail(name, "Crafting progress, item output or reward accounting failed", failure);
        }
    }

    /**
     * The player's real GET menu click must travel through the published
     * VaultUnlocked plugin into a CI-only Bukkit Economy service. This keeps
     * the original command-reward test separate and checks actual MONEY mode.
     */
    private void beginMoneyClaim(Player player, PlayerQuests previous) {
        String name = player.getName();
        try {
            require(Bukkit.isOwnedByCurrentRegion(player), "money claim started off owner region");
            require(economy != null && economy.withdrawals(name) == 1
                            && economy.deposits(name) == 0 && economy.balance(name) == 93D,
                    "Paid reroll economy balance was not 93 before reward claim");
            ItemStack menu = new ItemStack(Material.GOLD_INGOT);
            ItemMeta meta = menu.getItemMeta();
            require(meta != null, "Money claim has no inventory item meta");
            meta.getPersistentDataContainer().set(
                    new NamespacedKey(this, "ci_money_owner"), PersistentDataType.STRING, name);
            menu.setItemMeta(meta);
            BasicQuest base = new BasicQuest(904, "ci-vault-money", "Pay real Vault money",
                    "easy", List.of(), "GET", menu, 1, menu.clone(), "1",
                    new Reward(RewardType.MONEY, 12.5D, ""),
                    List.of(), List.of(), false, List.of(), List.of());
            GetQuest quest = new GetQuest(base);
            quest.getRequiredItems().add(new ItemStack(Material.STONE));
            Progression progression = new Progression(1, 12.5D, 0, false);
            LinkedHashMap<AbstractQuest, Progression> assignments = new LinkedHashMap<>();
            assignments.put(quest, progression);
            PlayerQuests fixture = new PlayerQuests(System.currentTimeMillis(), assignments);
            player.getInventory().setItem(2, new ItemStack(Material.STONE));
            require(QuestsManager.getActiveQuests().replace(name, previous, fixture),
                    "Could not install temporary Vault MONEY quest");
            economy.denyNextDeposit(name);
            moneyClaims.put(name, new MoneyFixture(previous, fixture, quest, progression));
            player.setItemOnCursor(new ItemStack(Material.AIR));
            require(player.performCommand("dquests"), "Vault money claim menu command failed");
            ItemStack shown = player.getOpenInventory().getTopInventory().getItem(11);
            require(shown != null && shown.getType() == Material.GOLD_INGOT,
                    "Vault money quest was not displayed in its real easy slot");
            getLogger().info("ODQ_FOLIA_MONEY_READY initial " + name
                    + " slot=11 balance=93.0 reward=12.5");
        } catch (Throwable failure) {
            fail(name, "Cannot prepare actual MONEY quest click", failure);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMoneyQuestCompleted(QuestCompletedEvent event) {
        String name = event.getPlayer().getName();
        MoneyFixture fixture = moneyClaims.get(name);
        if (fixture == null || fixture.quest() != event.getAbstractQuest()) return;
        int count = moneyCompletionEvents.computeIfAbsent(name, key -> new AtomicInteger())
                .incrementAndGet();
        getLogger().info("ODQ_FOLIA_MONEY_EVENT initial " + name + " count=" + count);
    }

    private void finishMoneyClaimWhenPaid(Player player, String name) {
        MoneyFixture fixture = moneyClaims.get(name);
        if (fixture == null) return;
        if (!fixture.progress().isAchieved()) {
            if (economy.deniedDepositCount(name) != 1
                    || !moneyRetryOpened.add(name)) return;
            try {
                require(moneyCompletionEvents.getOrDefault(name, new AtomicInteger()).get() == 0,
                        "Rejected money quest incorrectly emitted a completed event");
                require(fixture.fixture().getTotalAchievedQuests() == 0
                                && fixture.fixture().getAchievedQuests() == 0,
                        "Rejected money quest incorrectly increased achievement totals");
                require(economy.deposits(name) == 0
                                && economy.balance(name) == 93D,
                        "Rejected money deposit modified the player balance");
                require(player.performCommand("dquests"),
                        "The rejected MONEY quest could not reopen for a second claim");
                ItemStack shown = player.getOpenInventory().getTopInventory().getItem(11);
                require(shown != null && shown.getType() == Material.GOLD_INGOT,
                        "The rejected MONEY quest was not claimable after refusal");
                getLogger().info("ODQ_FOLIA_MONEY_RETRY_READY initial " + name
                        + " denied=1 balance=93.0 advancement=0");
            } catch (Throwable failure) {
                fail(name, "Rejected Vault reward incorrectly marked quest complete", failure);
            }
            return;
        }
        int completions = moneyCompletionEvents.getOrDefault(name, new AtomicInteger()).get();
        if (completions == 0) return;
        try {
            require(economy != null && economy.withdrawals(name) == 1,
                    "Money claim triggered a duplicate paid-reroll withdrawal");
            require(economy.deniedDepositCount(name) == 1
                            && economy.deniedWithdrawalCount(name) == 1
                            && moneyRetryOpened.contains(name),
                    "Rejected Vault transaction paths were not verified");
            require(economy.deposits(name) == 1,
                    "MONEY quest did not create exactly one Vault deposit");
            require(completions == 1, "MONEY quest completed multiple times");
            require(economy.balance(name) == 105.5D,
                    "Vault balance incorrect after 7.0 reroll and 12.5 claim");
            require(QuestsManager.getActiveQuests().replace(
                    name, fixture.fixture(), fixture.previous()),
                    "Money fixture could not restore the player's original assignments");
            moneyClaims.remove(name, fixture);
            require(moneyCompleted.add(name), "Money quest completed twice");
            getLogger().info("ODQ_FOLIA_MONEY_PASS initial " + name
                    + " withdraws=1 deposits=1 rejectedDeposit=1 amount=12.5 balance=105.5");
        } catch (Throwable failure) {
            fail(name, "Vault economy transaction or original quest restoration failed", failure);
        }
    }

    /**
     * Bounded CI-only simultaneous load smoke. Ten real 1.21.11 clients are
     * assigned distinct Folia regions in addition to the existing two
     * functional players. Each opens and closes a real quest inventory.
     * The local entity scheduler's one-tick interval is sampled, *not* the
     * global TPS. CI metrics are a comparative baseline, not a capacity claim.
     */
    private static boolean isLoadPlayer(String name) {
        if (!name.startsWith("ODQLoad") || name.length() != 9) return false;
        char t = name.charAt(7), u = name.charAt(8);
        return t == '0' && u >= '0' && u <= '9';
    }

    private void startLoadPlayer(Player player) {
        String name = player.getName();
        int index = name.charAt(8) - '0';
        LoadMeter meter = new LoadMeter();
        require(loadMeters.putIfAbsent(name, meter) == null,
                "Duplicate disposable load-client join " + name);
        player.getScheduler().runDelayed(this, task -> {
            if (!player.isOnline()) return;
            Location destination = new Location(
                    player.getWorld(), 8192.5 + index * 1024, 80D, 0.5);
            player.teleportAsync(destination).whenComplete((success, failure) -> {
                if (!Boolean.TRUE.equals(success) || failure != null) {
                    fail(name, "load client could not enter distant region", failure);
                    return;
                }
                player.getScheduler().run(this, task2 -> readyLoadPlayer(player, meter, 0),
                        () -> fail(name, "load client retired after teleport", null));
            });
        }, () -> fail(name, "load client retired before teleport", null), 20L);
    }

    private void readyLoadPlayer(Player player, LoadMeter meter, int attempts) {
        String name = player.getName();
        if (!player.isOnline()) return;
        if (QuestsManager.getActiveQuests().get(name) == null) {
            if (attempts >= 160) {
                fail(name, "load client's own quest assignments did not load", null);
                return;
            }
            player.getScheduler().runDelayed(this,
                    task -> readyLoadPlayer(player, meter, attempts + 1),
                    () -> fail(name, "load-client entity retired while loading", null), 2L);
            return;
        }
        try {
            require(Bukkit.isOwnedByCurrentRegion(player),
                    "load client not on its owner region");
            player.addAttachment(this, "odailyquests.use", true);
            require(player.performCommand("dquests"), "load-client GUI command not processed");
            getLogger().info("ODQ_FOLIA_LOAD_READY " + name
                    + " region_x=" + player.getLocation().getBlockX());
            awaitLoadBarrier(player, meter, 0);
        } catch (Throwable error) {
            fail(name, "load-client GUI opening failed", error);
        }
    }

    private void awaitLoadBarrier(Player player, LoadMeter meter, int attempts) {
        String name = player.getName();
        if (loadClientsReady.size() == LOAD_PLAYERS && meter.clicked
                && online.containsKey(A) && online.containsKey(B)) {
            observeLoadTicks(player, meter, System.nanoTime());
            return;
        }
        // CI connects ten real clients sequentially. Under concurrent GitHub
        // runner load, the earliest region can reach 240 ticks before the
        // tenth client has even finished login/teleport. Allow up to a
        // bounded 1,200 owner-region ticks (about 60 seconds), not 12.
        if (attempts >= 1200) {
            fail(name, "not all 12 disposable players reached the load barrier", null);
            return;
        }
        player.getScheduler().runDelayed(this,
                task -> awaitLoadBarrier(player, meter, attempts + 1),
                () -> fail(name, "load player retired before region barrier", null), 1L);
    }

    private void observeLoadTicks(Player player, LoadMeter meter, long lastNanos) {
        String name = player.getName();
        player.getScheduler().runDelayed(this, task -> {
            try {
                require(player.isOnline() && Bukkit.isOwnedByCurrentRegion(player),
                        "sampled load-client entity moved off its owner region");
                long now = System.nanoTime();
                double interval = (now - lastNanos) / 1_000_000.0D;
                require(Double.isFinite(interval) && interval >= 0D,
                        "invalid load-client tick latency");
                meter.tickIntervalsMs[meter.observedTicks++] = interval;
                if (meter.observedTicks == LOAD_TICK_SAMPLES) {
                    double[] sorted = Arrays.copyOf(
                            meter.tickIntervalsMs, meter.tickIntervalsMs.length);
                    Arrays.sort(sorted);
                    require(meter.clicked, "load-client native menu click never arrived");
                    double p95 = sorted[(int) Math.ceil(sorted.length * 0.95) - 1];
                    double worst = sorted[sorted.length - 1];
                    // A very broad hang threshold avoids CI runner load
                    // flakiness. It is not a server TPS performance promise.
                    require(p95 < 1500D, "sampled owner scheduler stalled for >1.5s p95");
                    getLogger().info("ODQ_FOLIA_LOAD_PASS " + name
                            + " ticks=" + sorted.length
                            + " p95_ms=" + String.format(java.util.Locale.ROOT, "%.1f", p95)
                            + " max_ms=" + String.format(java.util.Locale.ROOT, "%.1f", worst)
                            + " nativeMenuClick=true");
                } else {
                    observeLoadTicks(player, meter, now);
                }
            } catch (Throwable error) {
                fail(name, "load-client region tick/GUI sample failed", error);
            }
        }, () -> fail(name, "load-client entity retired during metrics", null), 1L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (isLoadPlayer(player.getName())) {
            getLogger().info("ODQ_FOLIA_LOAD_QUIT " + player.getName());
            loadMeters.remove(player.getName());
            return;
        }
        if (!player.getName().equals(A) && !player.getName().equals(B)) return;
        placed.remove(player.getName());
        guiOpened.remove(player.getName());
        guiClicked.remove(player.getName());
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

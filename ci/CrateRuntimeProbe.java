package com.ordwen.odailyquests.probe;

import com.ordwen.odailyquests.events.listeners.crate.CrateOpenListener;
import com.ordwen.odailyquests.api.events.QuestCompletedEvent;
import com.ordwen.odailyquests.quests.player.PlayerQuests;
import com.ordwen.odailyquests.quests.player.QuestsManager;
import com.ordwen.odailyquests.quests.player.progression.Progression;
import com.ordwen.odailyquests.quests.types.AbstractQuest;
import com.ordwen.odailyquests.quests.types.custom.crate.CrateOpenQuest;
import com.ordwen.odailyquests.quests.types.shared.BasicQuest;
import com.ordwen.odailyquests.rewards.Reward;
import com.ordwen.odailyquests.rewards.RewardType;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import su.nightexpress.engine.id.Identifier;
import su.nightexpress.excellentcrates.api.ExcellentCratesAPI;
import su.nightexpress.excellentcrates.api.crate.Crate;
import su.nightexpress.excellentcrates.api.crate.component.CrateComponentKeys;
import su.nightexpress.excellentcrates.api.crate.event.CratePipelinePreStartEvent;
import su.nightexpress.excellentcrates.api.crate.pipeline.*;
import su.nightexpress.excellentcrates.api.crate.pipeline.component.PipelineComponentKeys;
import su.nightexpress.excellentcrates.api.crate.pipeline.context.PipelineContext;
import su.nightexpress.excellentcrates.api.reward.component.RewardComponentKeys;
import su.nightexpress.excellentcrates.api.reward.registry.RewardId;
import su.nightexpress.excellentcrates.crates.data.crate.StandardCrateBuilder;
import su.nightexpress.excellentcrates.crates.data.crate.StandardCrateDisplay;
import su.nightexpress.excellentcrates.crates.pipeline.component.DefaultFastOpenPipelineComponent;
import su.nightexpress.excellentcrates.crates.pipeline.component.DefaultFreeOpenComponent;
import su.nightexpress.excellentcrates.reward.crate.component.model.StandardRewardsComponent;
import su.nightexpress.excellentcrates.reward.crate.component.model.StandardRewardEntry;
import su.nightexpress.excellentcrates.reward.data.reward.StandardRewardBuilder;
import su.nightexpress.excellentcrates.reward.items.component.DefaultRewardItemsComponent;
import su.nightexpress.excellentcrates.util.ItemHelper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** CI-only native provider fixture. Never included in the production plugin. */
public final class CrateRuntimeProbe extends JavaPlugin implements Listener {
    private static final String PLAYER = "ODQCrateProbe";
    private ExcellentCratesAPI api;
    private PipelineAPI pipeline;
    private int limit = 1, callbacks, actualBatch, actualRewards;
    private boolean cancel;
    private boolean sawCancellation;
    private int questRewardCommands;

    @Override public void onEnable() {
        if (!Boolean.getBoolean("odq.connected.crate.probe")
                || Bukkit.getOnlineMode() || !"127.0.0.1".equals(Bukkit.getIp())) {
            throw new IllegalStateException("Refusing to run crate fixture outside isolated loopback server");
        }
        var credit = getCommand("odqprobecredit");
        require(credit != null, "missing CI-only credit command");
        credit.setExecutor((sender, command, alias, args) -> {
            require(sender == Bukkit.getConsoleSender(), "credit command must execute as console");
            require(args.length == 1 && PLAYER.equals(args[0]), "unexpected credit recipient");
            questRewardCommands++;
            return true;
        });
        api = Bukkit.getServicesManager().load(ExcellentCratesAPI.class);
        require(api != null && CrateOpenListener.status().contains("v7 pipeline executor"), "provider hook not registered");
        pipeline = api.getCratesAPI().pipeline();
        // Constrain the real provider batch selector without replacing it or its validation stages.
        pipeline.registerStage(PipelinePhase.PRE_ROLL, PipelineStageOrder.PRE_ROLL_BATCH_SELECTION - 1,
                (player, crate, context, chain) -> {
                    if (PLAYER.equals(player.getName())) {
                        var batch = context.getComponentOrNull(PipelineComponentKeys.BATCH);
                        require(batch != null, "provider batch component absent");
                        batch.limitMaxAllowed(limit);
                    }
                    chain.proceed(player, context);
                });
        // Exercise duplicate completion delivery with the actual provider executor registry.
        // This intentionally repeats the fixture reward grant, not a production opening.
        pipeline.registerProcessor(new PipelineProcessor() {
            @Override public int getPriority() { return Integer.MAX_VALUE; }
            @Override public boolean shouldHandle(Crate crate, PipelineContext context) {
                return "odq_duplicate".equals(crate.id().value());
            }
            @Override public void process(Player player, PipelineContext context, Runnable done) {
                require(PLAYER.equals(player.getName()), "unexpected duplicate fixture player");
                done.run();
                done.run();
            }
        });
        pipeline.registerExecutor((player, crate, context) -> {
            if (!PLAYER.equals(player.getName())) return;
            callbacks++;
            var batch = context.getComponentOrNull(PipelineComponentKeys.BATCH);
            var rewards = context.getComponentOrNull(PipelineComponentKeys.REWARDS);
            actualBatch = batch == null ? 1 : batch.getSelectedAmount();
            actualRewards += rewards == null ? 0 : rewards.getTargetRewards().size();
        });
        Bukkit.getPluginManager().registerEvents(this, this);
    }

    @EventHandler public void cancelOpening(CratePipelinePreStartEvent event) {
        if (cancel && PLAYER.equals(event.getPlayer().getName())) {
            event.setCancelled(true);
            sawCancellation = true;
        }
    }

    @EventHandler public void joined(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!PLAYER.equals(player.getName())) return;
        getLogger().info("ODQ_CRATE_JOIN " + player.getUniqueId());
        awaitPlayer(player, 0);
    }

    @EventHandler public void quit(PlayerQuitEvent event) {
        if (PLAYER.equals(event.getPlayer().getName())) getLogger().info("ODQ_CRATE_QUIT");
    }

    private void awaitPlayer(Player player, int attempt) {
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (!player.isOnline()) { getLogger().severe("ODQ_CRATE_FAIL player disconnected"); return; }
            if (!QuestsManager.getActiveQuests().containsKey(player.getName())) {
                if (attempt >= 30) { getLogger().severe("ODQ_CRATE_FAIL player quest data did not load"); return; }
                awaitPlayer(player, attempt + 1);
                return;
            }
            PlayerQuests original = QuestsManager.getActiveQuests().get(player.getName());
            try {
                require(player.hasPermission("odailyquests.progress"), "fixture progress permission");
                player.getInventory().clear();
                Crate matching = makeCrate("odq_match", "Fixture Match", true);
                Crate other = makeCrate("odq_other", "Fixture Other", true);
                Crate empty = makeCrate("odq_empty", "Fixture Empty", false);
                Crate duplicate = makeCrate("odq_duplicate", "Fixture Duplicate", true);
                check(player, "single", matching, "odq_match", false, 1, false, 1, 1, 2);
                check(player, "other-id", other, "odq_match", false, 1, false, 0, 1, 2);
                check(player, "fast-name", matching, "FIXTURE MATCH", true, 1, false, 1, 1, 2);
                check(player, "batch", matching, "odq_match", true, 4, false, 4, 1, 8);
                check(player, "cancelled", matching, null, true, 4, true, 0, 0, 0);
                check(player, "aborted-no-rewards", empty, null, false, 1, false, 0, 0, 0);
                check(player, "duplicate-delivery", duplicate, null, false, 1, false, 1, 2, 4);
                checkQuestCompletionAndRewards(player);
            } catch (Throwable failure) {
                getLogger().log(java.util.logging.Level.SEVERE, "ODQ_CRATE_FAIL", failure);
            } finally {
                QuestsManager.getActiveQuests().put(player.getName(), original);
            }
        }, 40L);
    }

    /**
     * Exercise a genuine connected player's completion event and command-reward delivery.
     * A cancelled or stale completion must not pay, and repeated delivery must count once.
     * The fixture never writes these synthetic assignments to player persistence.
     */
    private void checkQuestCompletionAndRewards(Player player) {
        var quest = new BasicQuest(0, "ci_completion", "Completion safety fixture", "easy",
                List.of(), "CUSTOM", new ItemStack(Material.PAPER), 1,
                new ItemStack(Material.PAPER), "1",
                new Reward(RewardType.COMMAND, List.of("odqprobecredit %player%"), ""),
                List.of(), List.of(), false, List.of(), List.of());
        var stale = new Progression(1, 1, false);
        var active = new Progression(1, 1, false);
        Map<AbstractQuest, Progression> assignments = new LinkedHashMap<>();
        assignments.put(quest, active);
        PlayerQuests current = new PlayerQuests(System.currentTimeMillis(), assignments);
        QuestsManager.getActiveQuests().put(player.getName(), current);
        int before = questRewardCommands;

        QuestCompletedEvent cancelled = new QuestCompletedEvent(player, active, quest);
        cancelled.setCancelled(true);
        Bukkit.getPluginManager().callEvent(cancelled);
        require(!active.isAchieved() && current.getTotalAchievedQuests() == 0,
                "cancelled completion advanced progress");

        Bukkit.getPluginManager().callEvent(new QuestCompletedEvent(player, stale, quest));
        require(!stale.isAchieved() && !active.isAchieved() && current.getTotalAchievedQuests() == 0,
                "stale completion paid a replaced progression");

        Bukkit.getPluginManager().callEvent(new QuestCompletedEvent(player, active, quest));
        Bukkit.getPluginManager().callEvent(new QuestCompletedEvent(player, active, quest));
        require(active.isAchieved() && current.getTotalAchievedQuests() == 1,
                "valid completion or duplicate accounting failed");
        require(current.getAchievedQuests() == 1, "completed quest total is not one");

        Bukkit.getScheduler().runTaskLater(this, () -> {
            try {
                require(questRewardCommands == before + 1,
                        "command reward expected once, got " + (questRewardCommands - before));
                getLogger().info("ODQ_CRATE_COMPLETION_PASS cancelled, stale, valid, duplicate reward");
                getLogger().info("ODQ_CRATE_PASS all native pipeline progression and completion cases");
            } catch (Throwable failure) {
                getLogger().log(java.util.logging.Level.SEVERE, "ODQ_CRATE_FAIL", failure);
            }
        }, 10L);
    }

    private Crate makeCrate(String id, String name, boolean withReward) {
        Identifier crateId = new Identifier(id);
        Identifier rewardId = new Identifier("diamond_fixture");
        var component = StandardRewardsComponent.createDefault();
        component.setRollCount(2);
        if (withReward) component.addReward(new StandardRewardEntry(rewardId));
        Crate crate = new StandardCrateBuilder(crateId)
                .display(new StandardCrateDisplay(name, List.of()))
                .component(CrateComponentKeys.REWARDS, component).build();
        api.getCratesAPI().registry().register(crate);
        if (withReward) {
            var reward = new StandardRewardBuilder(new RewardId(crateId, rewardId))
                    .component(RewardComponentKeys.ITEMS, new DefaultRewardItemsComponent(
                            List.of(ItemHelper.bukkit(new ItemStack(Material.DIAMOND))))).build();
            api.getRewardAPI().orElseThrow().getRegistry().register(reward);
        }
        return crate;
    }

    private void check(Player player, String label, Crate crate, String required, boolean fast,
                       int maxBatch, boolean cancelled, int expectedProgress, int expectedCalls, int expectedRewards) {
        var menu = new ItemStack(Material.CHEST);
        var basic = new BasicQuest(0, "0", "Crate fixture", "easy", List.of(), "CRATE_OPEN",
                menu, 1, menu.clone(), "100", new Reward(RewardType.NONE, 0.0, ""),
                List.of(), List.of(), false, List.of(), List.of());
        var quest = new CrateOpenQuest(basic);
        var configuration = new MemoryConfiguration();
        if (required != null) configuration.set("required", required);
        require(quest.loadParameters(configuration, "ci-fixture", "0"), "quest failed to load");
        var progress = new Progression(100, 0, false);
        Map<AbstractQuest, Progression> assignments = new LinkedHashMap<>();
        assignments.put(quest, progress);
        QuestsManager.getActiveQuests().put(player.getName(), new PlayerQuests(System.currentTimeMillis(), assignments));
        limit = maxBatch;
        callbacks = actualBatch = actualRewards = 0;
        sawCancellation = false;
        cancel = cancelled;
        int before = diamonds(player);
        try {
            pipeline.startPipeline(player, crate, context -> {
                context.putComponent(PipelineComponentKeys.FREE_OPEN, new DefaultFreeOpenComponent());
                if (fast) context.putComponent(PipelineComponentKeys.FAST_OPEN, new DefaultFastOpenPipelineComponent());
            });
        } finally {
            cancel = false;
        }
        require(callbacks == expectedCalls, label + " provider callbacks expected " + expectedCalls + " got " + callbacks);
        require(progress.getAdvancement() == expectedProgress,
                label + " advancement expected " + expectedProgress + " got " + progress.getAdvancement());
        require(actualRewards == expectedRewards, label + " reward rolls expected " + expectedRewards + " got " + actualRewards);
        require(diamonds(player) - before == expectedRewards, label + " actual reward items differ");
        if (expectedCalls > 0) require(actualBatch == maxBatch, label + " batch size differs");
        if (cancelled) require(sawCancellation, "cancel event was not delivered");
        getLogger().info("ODQ_CRATE_CASE " + label + " PASS advancement=" + expectedProgress
                + " callbacks=" + callbacks + " rewards=" + actualRewards);
    }

    private static int diamonds(Player player) {
        int count = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && item.getType() == Material.DIAMOND) count += item.getAmount();
        }
        return count;
    }

    private static void require(boolean value, String message) {
        if (!value) throw new IllegalStateException(message);
    }
}

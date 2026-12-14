package com.ordwen.odailyquests.quests.player.progression.clickable;

import com.ordwen.odailyquests.api.ODailyQuestsAPI;
import com.ordwen.odailyquests.configuration.essentials.Debugger;
import com.ordwen.odailyquests.configuration.functionalities.CompleteOnlyOnClick;
import com.ordwen.odailyquests.configuration.functionalities.DisabledWorlds;
import com.ordwen.odailyquests.quests.player.progression.PlayerProgressor;
import com.ordwen.odailyquests.quests.player.PlayerQuests;
import com.ordwen.odailyquests.quests.player.progression.Progression;
import com.ordwen.odailyquests.quests.player.progression.clickable.commands.*;
import com.ordwen.odailyquests.quests.types.*;
import com.ordwen.odailyquests.quests.types.inventory.GetQuest;
import com.ordwen.odailyquests.quests.types.inventory.LocationQuest;
import com.ordwen.odailyquests.quests.types.inventory.PlaceholderQuest;
import com.ordwen.odailyquests.quests.types.item.VillagerQuest;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Map;
import java.util.ArrayList;
import java.util.AbstractMap;
import java.util.List;

public abstract class ClickableChecker extends PlayerProgressor {

    public void processQuestCompletion(QuestContext context) {
        final Player player = context.getPlayer();
        final ItemStack clickedItem = context.getClickedItem();
        final Villager villager = context.getVillager();

        if (isWorldDisabled(player.getWorld().getName())) return;

        final PlayerQuests playerQuests = ODailyQuestsAPI.getPlayerQuests(player.getName());
        if (playerQuests == null) return;

        final Map<AbstractQuest, Progression> activeAssignments = playerQuests.getQuests();
        // Completion can synchronously advance a quest chain and replace a map
        // entry. Never iterate the live LinkedHashMap while executing commands.
        for (Map.Entry<AbstractQuest, Progression> entry : snapshotAssignments(activeAssignments)) {
            final AbstractQuest abstractQuest = entry.getKey();
            final Progression progression = entry.getValue();

            // A previous click or reload can have replaced this assignment.
            if (activeAssignments.get(abstractQuest) != progression
                    || progression == null || progression.isAchieved()) continue;

            QuestCommand<? extends AbstractQuest> command = createCommandForQuest(abstractQuest, progression, context, clickedItem, villager);
            if (command != null) {
                command.execute();
            }
        }
    }

    /**
     * Immutable entry references avoid fail-fast iterators when completing one
     * quest advances a chain, while retaining identity checks for stale entries.
     * Called from the player's owning event thread; no asynchronous access.
     */
    static List<Map.Entry<AbstractQuest, Progression>> snapshotAssignments(
            Map<AbstractQuest, Progression> assignments) {
        if (assignments == null || assignments.isEmpty()) return List.of();
        final List<Map.Entry<AbstractQuest, Progression>> snapshot = new ArrayList<>();
        for (Map.Entry<AbstractQuest, Progression> entry : assignments.entrySet()) {
            snapshot.add(new AbstractMap.SimpleImmutableEntry<>(entry));
        }
        return List.copyOf(snapshot);
    }

    /**
     * Checks if the world is disabled for quest processing.
     */
    private boolean isWorldDisabled(String worldName) {
        if (DisabledWorlds.isWorldDisabled(worldName)) {
            Debugger.write("World " + worldName + " is disabled for quest processing.");
            return true;
        }
        return false;
    }

    /**
     * Creates a command for the given quest type.
     */
    private QuestCommand<? extends AbstractQuest> createCommandForQuest(AbstractQuest abstractQuest, Progression progression, QuestContext context, ItemStack clickedItem, Villager villager) {
        if (abstractQuest instanceof GetQuest getQuest) {
            return createGetQuestCommand(getQuest, clickedItem, context, progression);
        } else if (abstractQuest instanceof LocationQuest locationQuest) {
            return createLocationQuestCommand(locationQuest, clickedItem, context, progression);
        } else if (abstractQuest instanceof PlaceholderQuest placeholderQuest) {
            return createPlaceholderQuestCommand(placeholderQuest, clickedItem, context, progression);
        } else if (abstractQuest instanceof VillagerQuest villagerQuest && villager != null && villagerQuest.getQuestType().equals("VILLAGER_TRADE")) {
            return new VillagerTradeQuestCommand(context, progression, villagerQuest);
        }
        if (CompleteOnlyOnClick.isEnabled() && isManualCompletionEligible(abstractQuest, progression, clickedItem)) {
            return new ManualCompletionQuestCommand(context, progression, abstractQuest);
        }
        return null;
    }

    private boolean isManualCompletionEligible(AbstractQuest quest, Progression progression, ItemStack clickedItem) {
        if (progression.getAdvancement() < progression.getRequiredAmount()) {
            return false;
        }
        return isAppropriateQuestMenuItem(clickedItem, quest.getMenuItem());
    }

    /**
     * Creates a GetQuest command if the item matches.
     */
    private QuestCommand<GetQuest> createGetQuestCommand(GetQuest quest, ItemStack clickedItem, QuestContext context, Progression progression) {
        if (isAppropriateQuestMenuItem(clickedItem, quest.getMenuItem()) && quest.getQuestType().equals("GET")) {
            return new GetQuestCommand(context, progression, quest);
        }
        return null;
    }

    /**
     * Creates a LocationQuest command if the item matches.
     */
    private QuestCommand<LocationQuest> createLocationQuestCommand(LocationQuest quest, ItemStack clickedItem, QuestContext context, Progression progression) {
        if (isAppropriateQuestMenuItem(clickedItem, quest.getMenuItem()) && quest.getQuestType().equals("LOCATION")) {
            return new LocationQuestCommand(context, progression, quest);
        }
        return null;
    }

    /**
     * Creates a PlaceholderQuest command if the item matches.
     */
    private QuestCommand<PlaceholderQuest> createPlaceholderQuestCommand(PlaceholderQuest quest, ItemStack clickedItem, QuestContext context, Progression progression) {
        if (isAppropriateQuestMenuItem(clickedItem, quest.getMenuItem()) && quest.getQuestType().equals("PLACEHOLDER")) {
            return new PlaceholderQuestCommand(context, progression, quest);
        }
        return null;
    }

    /**
     * Check if the clicked item is corresponding to a quest menu item, by checking the persistent data container.
     *
     * @param clickedItem clicked item to check.
     * @param menuItem    quest menu item to compare.
     * @return true if the clicked item is a GET quest menu item.
     */
    private boolean isAppropriateQuestMenuItem(ItemStack clickedItem, ItemStack menuItem) {
        if (clickedItem == null || menuItem == null) return false;

        final ItemMeta clickedItemMeta = clickedItem.getItemMeta();
        final ItemMeta menuItemMeta = menuItem.getItemMeta();

        if (clickedItem.getType() != menuItem.getType()) return false;
        if (clickedItemMeta == null || menuItemMeta == null) return false;

        return clickedItemMeta.getPersistentDataContainer().equals(menuItemMeta.getPersistentDataContainer());
    }
}

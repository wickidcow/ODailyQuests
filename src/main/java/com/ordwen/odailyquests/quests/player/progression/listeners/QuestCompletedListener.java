package com.ordwen.odailyquests.quests.player.progression.listeners;

import com.ordwen.odailyquests.api.ODailyQuestsAPI;
import com.ordwen.odailyquests.api.events.QuestCompletedEvent;
import com.ordwen.odailyquests.configuration.essentials.Debugger;
import com.ordwen.odailyquests.quests.features.CommunityQuestService;
import com.ordwen.odailyquests.quests.player.PlayerQuests;
import com.ordwen.odailyquests.quests.player.progression.Progression;
import com.ordwen.odailyquests.quests.player.QuestsManager;
import com.ordwen.odailyquests.quests.types.AbstractQuest;
import com.ordwen.odailyquests.rewards.RewardManager;
import com.ordwen.odailyquests.rewards.RewardType;
import com.ordwen.odailyquests.tools.PluginLogger;
import com.ordwen.odailyquests.tools.QuestPlaceholders;
import com.ordwen.odailyquests.tools.TextFormatter;
import org.bukkit.ChatColor;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;

public class QuestCompletedListener implements Listener {
    /**
     * Require object identity: the same quest definition may be assigned again next
     * period, but its new progression is a different object. This is also used by
     * regression tests to protect delayed reward delivery from stale completions.
     */
    static boolean isCurrentAssignment(Map<AbstractQuest, Progression> active,
                                       AbstractQuest quest, Progression progression) {
        return active != null && quest != null && progression != null && active.get(quest) == progression;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onQuestCompletedEvent(QuestCompletedEvent event) {
        final var player = event.getPlayer();
        final var progression = event.getProgression();
        final var quest = event.getAbstractQuest();
        Debugger.write("QuestCompletedListener: QuestCompletedEvent summoned by " + player.getName() + " for " + quest.getQuestName() + ".");
        if (progression.isAchieved()) return;

        final PlayerQuests playerQuests = ODailyQuestsAPI.getPlayerQuests(player.getName());
        if (playerQuests == null || !isCurrentAssignment(playerQuests.getQuests(), quest, progression)) {
            // A delayed completion must never pay a quest from a previous assignment,
            // or a progression replaced by a reroll or a new quest period.
            Debugger.write("Ignoring completion for a quest no longer assigned to " + player.getName() + ".");
            return;
        }
        final ArrayList<AbstractQuest> ordered = new ArrayList<>(playerQuests.getQuests().keySet());
        final int questIndex = ordered.indexOf(quest);
        final AbstractQuest successor = QuestsManager.findChainSuccessor(
                quest, player, new HashSet<>(playerQuests.getQuests().keySet()));

        // Mark provisional completion before calling an external provider:
        // nested completion events from a Vault integration must never pay
        // the same quest twice. An *explicitly declined* deposit is rolled
        // back, leaving the quest claimable and all totals unchanged.
        progression.setAchieved();
        final boolean money = quest.getReward().getRewardType() == RewardType.MONEY;
        if (money) {
            final RewardManager.MoneySettlement settlement =
                    RewardManager.settleQuestMoneyReward(player, quest.getReward(), progression);
            if (settlement != RewardManager.MoneySettlement.SUCCESS) {
                // Explicit rejection means no currency changed: permit a
                // later claim. A provider exception is ambiguous (it might
                // have credited money before throwing): keep achieved=true
                // to prevent duplicate payment, and flag for manual review.
                if (settlement == RewardManager.MoneySettlement.REJECTED) {
                    progression.rollbackRejectedAchievement();
                } else {
                    PluginLogger.error("UNCONFIRMED Vault MONEY completion for "
                            + player.getName() + " / " + quest.getCategoryName()
                            + ":" + quest.getFileIndex()
                            + "; quest blocked against duplicate payment. "
                            + "Verify the account's actual balance before admin reconciliation.");
                }
                event.setCancelled(true);
                Debugger.write("Quest completion withheld: Vault MONEY payout " + settlement
                        + " for " + player.getName() + ".");
                return;
            }
        }

        final String formattedQuestName = QuestPlaceholders.replaceQuestPlaceholders(
                TextFormatter.format(player, quest.getQuestName()), player, quest, progression, playerQuests, null);
        RewardManager.sendQuestRewardItems(
                formattedQuestName, player, quest.getReward(), progression, money);
        CommunityQuestService.onQuestCompleted(player, quest);

        if (successor != null && questIndex >= 0) {
            playerQuests.increaseCategoryAchievedQuests(quest.getCategoryName(), player, false);
            PlayerQuests.ReplaceResult result = playerQuests.setQuestAtIndex(questIndex, successor);
            if (result == PlayerQuests.ReplaceResult.SUCCESS) {
                player.sendMessage(ChatColor.GREEN + "Quest chain advanced: " + TextFormatter.format(player, successor.getQuestName()));
                return;
            }
            PluginLogger.warn("Unable to advance quest chain after " + quest.getFileIndex() + ": " + result
                    + ". Completion was recorded without final-set rewards.");
            return;
        }

        playerQuests.increaseCategoryAchievedQuests(quest.getCategoryName(), player);
    }
}

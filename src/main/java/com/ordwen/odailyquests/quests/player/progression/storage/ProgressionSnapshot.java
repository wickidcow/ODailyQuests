package com.ordwen.odailyquests.quests.player.progression.storage;

import com.ordwen.odailyquests.quests.player.PlayerQuests;
import com.ordwen.odailyquests.quests.player.progression.Progression;
import com.ordwen.odailyquests.quests.types.AbstractQuest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Immutable player progression payload, captured on the player's owning thread.
 * Never pass live Bukkit player objects, mutable quest maps or Progression objects
 * to an asynchronous database writer.
 */
public record ProgressionSnapshot(
        String playerName,
        String playerUuid,
        long timestamp,
        int achievedQuests,
        int totalAchievedQuests,
        int recentRerolls,
        List<QuestRow> quests,
        Map<String, Integer> totalAchievedByCategory
) {
    public record QuestRow(
            int questIndex,
            String category,
            int advancement,
            int requiredAmount,
            double rewardAmount,
            boolean achieved,
            int selectedRequiredIndex
    ) {}

    public ProgressionSnapshot {
        quests = List.copyOf(quests);
        totalAchievedByCategory = Map.copyOf(totalAchievedByCategory);
    }

    public static ProgressionSnapshot capture(String playerName, String playerUuid, PlayerQuests playerQuests) {
        if (playerQuests == null) throw new IllegalArgumentException("playerQuests must not be null");
        synchronized (playerQuests) {
            List<QuestRow> rows = new ArrayList<>();
            for (Map.Entry<AbstractQuest, Progression> entry : playerQuests.getQuests().entrySet()) {
                AbstractQuest quest = entry.getKey();
                Progression progression = entry.getValue();
                // Resolve random rewards only once, before the live progression is retired.
                if (!progression.hasRewardAmount()) {
                    progression.setRewardAmount(quest.getReward().resolveRewardAmount());
                }
                rows.add(new QuestRow(
                        quest.getQuestIndex(),
                        quest.getCategoryName(),
                        progression.getAdvancement(),
                        progression.getRequiredAmount(),
                        progression.getRewardAmount(),
                        progression.isAchieved(),
                        progression.getSelectedRequiredIndex()
                ));
            }
            return new ProgressionSnapshot(
                    playerName, playerUuid, playerQuests.getTimestamp(),
                    playerQuests.getAchievedQuests(),
                    playerQuests.getTotalAchievedQuests(),
                    playerQuests.getRecentlyRolled(),
                    rows,
                    new HashMap<>(playerQuests.getTotalAchievedQuestsByCategory())
            );
        }
    }
}

package com.ordwen.odailyquests.quests.player.progression.storage;

import com.ordwen.odailyquests.quests.features.QuestFeatures;
import com.ordwen.odailyquests.quests.types.AbstractQuest;

/**
 * Common SQL/YAML restoration check for a selected quest amount.
 * A ranged quest stores the drawn number, not its original "min-max" string.
 */
public final class RequiredAmountMatcher {
    private RequiredAmountMatcher() {}

    public static boolean matches(AbstractQuest quest, int saved) {
        if (quest == null || saved <= 0) return false;
        if (quest.isRandomRequiredAmount()) return true;
        int base = Integer.parseInt(quest.getRequiredAmountRaw());
        return saved == QuestFeatures.scaleRequiredAmount(quest, base);
    }
}

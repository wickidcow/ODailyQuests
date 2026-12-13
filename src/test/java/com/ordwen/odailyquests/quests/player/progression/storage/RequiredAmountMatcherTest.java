package com.ordwen.odailyquests.quests.player.progression.storage;

import com.ordwen.odailyquests.quests.types.AbstractQuest;
import com.ordwen.odailyquests.quests.types.shared.BasicQuest;
import com.ordwen.odailyquests.rewards.Reward;
import com.ordwen.odailyquests.rewards.RewardType;
import org.junit.jupiter.api.Test;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RequiredAmountMatcherTest {
    @Test
    void rangeUsesDrawnAmountWithoutTryingToParseTheRangeAsAnInteger() {
        AbstractQuest quest = new BasicQuest(0, "range", "Ranged quest", "easy",
                List.of(), "CUSTOM", null, 1, null, "3-8",
                new Reward(RewardType.NONE, 0, ""), List.of(), List.of(),
                false, List.of(), List.of());

        assertTrue(quest.isRandomRequiredAmount());
        assertTrue(RequiredAmountMatcher.matches(quest, 3));
        assertTrue(RequiredAmountMatcher.matches(quest, 6));
        assertFalse(RequiredAmountMatcher.matches(quest, 0));
        assertFalse(RequiredAmountMatcher.matches(quest, -4));
        assertFalse(RequiredAmountMatcher.matches(null, 3));
    }
}

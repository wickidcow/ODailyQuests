package com.ordwen.odailyquests.quests.player.progression.listeners;

import com.ordwen.odailyquests.quests.player.progression.Progression;
import com.ordwen.odailyquests.quests.types.AbstractQuest;
import com.ordwen.odailyquests.quests.types.shared.BasicQuest;
import com.ordwen.odailyquests.rewards.Reward;
import com.ordwen.odailyquests.rewards.RewardType;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class QuestCompletedListenerTest {

    private static AbstractQuest quest() {
        return new BasicQuest(0, "ci", "Test Quest", "easy", List.of(), "CUSTOM",
                null, 1, null, "1", new Reward(RewardType.NONE, 0.0, ""),
                List.of(), List.of(), false, List.of(), List.of());
    }

    @Test
    void acceptsOnlyCurrentlyAssignedProgressionInstance() {
        AbstractQuest quest = quest();
        Progression old = new Progression(1, 1, false);
        Progression current = new Progression(1, 1, false);
        Map<AbstractQuest, Progression> active = new LinkedHashMap<>();
        active.put(quest, old);
        assertTrue(QuestCompletedListener.isCurrentAssignment(active, quest, old));
        active.put(quest, current); // reroll or new period reuses the quest definition
        assertFalse(QuestCompletedListener.isCurrentAssignment(active, quest, old));
        assertTrue(QuestCompletedListener.isCurrentAssignment(active, quest, current));
        active.remove(quest);
        assertFalse(QuestCompletedListener.isCurrentAssignment(active, quest, current));
        assertFalse(QuestCompletedListener.isCurrentAssignment(null, quest, current));
        assertFalse(QuestCompletedListener.isCurrentAssignment(active, null, current));
        assertFalse(QuestCompletedListener.isCurrentAssignment(active, quest, null));
    }
    @Test
    void explicitMoneyRefusalCanRollbackProvisionalCompletionWithoutLosingProgress() {
        Progression progress = new Progression(5, 12.5D, 5, false);
        progress.setSelectedRequiredIndex(2);
        progress.setAchieved();
        assertTrue(progress.isAchieved());
        progress.rollbackRejectedAchievement();
        assertFalse(progress.isAchieved());
        assertEquals(5, progress.getAdvancement());
        assertEquals(5, progress.getRequiredAmount());
        assertEquals(12.5D, progress.getRewardAmount());
        assertEquals(2, progress.getSelectedRequiredIndex());
    }

}

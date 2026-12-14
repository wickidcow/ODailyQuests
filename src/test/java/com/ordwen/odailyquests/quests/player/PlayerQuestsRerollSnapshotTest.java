package com.ordwen.odailyquests.quests.player;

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

class PlayerQuestsRerollSnapshotTest {
    private static AbstractQuest quest(int index) {
        return new BasicQuest(index, "ci", "Quest " + index, "easy",
                List.of(), "CUSTOM", null, 1, null, "1",
                new Reward(RewardType.NONE, 0.0, ""),
                List.of(), List.of(), false, List.of(), List.of());
    }

    @Test
    void onlyOriginalOrderedQuestAndProgressionIdentitiesCanAcceptPreparedPlan() {
        final AbstractQuest first = quest(1);
        final AbstractQuest second = quest(2);
        final Progression firstProgress = new Progression(1, 0, false);
        final Progression secondProgress = new Progression(1, 0, false);
        final Map<AbstractQuest, Progression> active = new LinkedHashMap<>();
        active.put(first, firstProgress);
        active.put(second, secondProgress);

        final var snapshot = PlayerQuests.snapshotAssignments(active);
        assertTrue(PlayerQuests.assignmentsMatch(active, snapshot));
        firstProgress.increaseAdvancement();
        assertTrue(PlayerQuests.assignmentsMatch(active, snapshot));

        active.put(first, new Progression(1, 0, false));
        assertFalse(PlayerQuests.assignmentsMatch(active, snapshot));
        active.put(first, firstProgress);
        assertTrue(PlayerQuests.assignmentsMatch(active, snapshot));

        active.remove(first);
        active.put(first, firstProgress);
        assertFalse(PlayerQuests.assignmentsMatch(active, snapshot));

        active.clear();
        active.put(first, firstProgress);
        active.put(second, secondProgress);
        assertTrue(PlayerQuests.assignmentsMatch(active, snapshot));
        active.remove(second);
        assertFalse(PlayerQuests.assignmentsMatch(active, snapshot));
        assertFalse(PlayerQuests.assignmentsMatch(null, snapshot));
        assertFalse(PlayerQuests.assignmentsMatch(active, null));
        assertThrows(UnsupportedOperationException.class, snapshot::clear);
    }
}

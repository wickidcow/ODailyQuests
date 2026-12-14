package com.ordwen.odailyquests.quests.features;

import com.ordwen.odailyquests.quests.player.PlayerQuests;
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

class RerollServiceAssignmentTokenTest {
    private static AbstractQuest quest(int index) {
        return new BasicQuest(index, "ci", "Quest " + index, "easy",
                List.of(), "CUSTOM", null, 1, null, "1",
                new Reward(RewardType.NONE, 0.0, ""),
                List.of(), List.of(), false, List.of(), List.of());
    }

    @Test
    void oldMenuCanNeverRerollReplacementOrNewDailySet() {
        final AbstractQuest first = quest(1);
        final AbstractQuest second = quest(2);
        final Progression firstProgress = new Progression(1, 0, false);
        final Progression secondProgress = new Progression(1, 0, false);
        final Map<AbstractQuest, Progression> live = new LinkedHashMap<>();
        live.put(first, firstProgress);
        live.put(second, secondProgress);
        final PlayerQuests assigned = new PlayerQuests(1L, live);
        final RerollService.AssignmentToken token = RerollService.capture(assigned);

        assertEquals(List.of(first, second), token.questOrder());
        assertTrue(token.matches(assigned));
        firstProgress.increaseAdvancement();
        assertTrue(token.matches(assigned)); // normal progress must not expire the menu

        live.put(first, new Progression(1, 0, false)); // same quest, new progression
        assertFalse(token.matches(assigned));
        live.put(first, firstProgress);
        assertTrue(token.matches(assigned));

        live.remove(first);
        live.put(first, firstProgress); // old displayed index now points to another quest
        assertFalse(token.matches(assigned));

        live.clear();
        live.put(first, firstProgress);
        live.put(second, secondProgress);
        assertTrue(token.matches(assigned));
        assertFalse(token.matches(new PlayerQuests(2L, new LinkedHashMap<>(live))));
        assertFalse(token.matches(null));
        assertNull(RerollService.capture(null));
        assertThrows(UnsupportedOperationException.class, () -> token.questOrder().clear());
    }
}

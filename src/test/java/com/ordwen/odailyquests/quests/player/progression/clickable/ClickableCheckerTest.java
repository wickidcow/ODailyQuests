package com.ordwen.odailyquests.quests.player.progression.clickable;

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

class ClickableCheckerTest {
    private static AbstractQuest quest(int index) {
        return new BasicQuest(index, Integer.toString(index), "Quest " + index, "easy",
                List.of(), "CUSTOM", null, 1, null, "1",
                new Reward(RewardType.NONE, 0, ""),
                List.of(), List.of(), false, List.of(), List.of());
    }

    @Test
    void completedChainCanReplaceLiveAssignmentsWithoutBreakingClickIteration() {
        AbstractQuest first = quest(1);
        AbstractQuest second = quest(2);
        AbstractQuest successor = quest(3);
        Progression firstProgress = new Progression(1, 1, false);
        Progression secondProgress = new Progression(1, 1, false);
        Map<AbstractQuest, Progression> live = new LinkedHashMap<>();
        live.put(first, firstProgress);
        live.put(second, secondProgress);

        var captured = ClickableChecker.snapshotAssignments(live);
        live.remove(first);
        live.put(successor, new Progression(1, 0, false));
        assertEquals(2, captured.size());
        assertSame(first, captured.getFirst().getKey());
        assertSame(firstProgress, captured.getFirst().getValue());
        assertSame(second, captured.get(1).getKey());
        assertSame(secondProgress, captured.get(1).getValue());
        assertNotSame(firstProgress, live.get(first));
        assertEquals(2, live.size());

        var remaining = captured.stream()
                .filter(row -> live.get(row.getKey()) == row.getValue())
                .toList();
        assertEquals(1, remaining.size());
        assertSame(second, remaining.getFirst().getKey());
    }

    @Test
    void absentAndEmptyAssignmentsAreSafeAndSnapshotCannotBeMutated() {
        assertTrue(ClickableChecker.snapshotAssignments(null).isEmpty());
        assertTrue(ClickableChecker.snapshotAssignments(Map.of()).isEmpty());
        var live = new LinkedHashMap<AbstractQuest, Progression>();
        live.put(quest(5), new Progression(1, 0, false));
        var captured = ClickableChecker.snapshotAssignments(live);
        assertThrows(UnsupportedOperationException.class, captured::clear);
        assertThrows(UnsupportedOperationException.class,
                () -> captured.getFirst().setValue(new Progression(1, 0, false)));
        live.clear();
        assertEquals(1, captured.size());
    }
}

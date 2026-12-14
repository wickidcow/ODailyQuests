package com.ordwen.odailyquests.quests.player.progression.storage;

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

class ProgressionSnapshotTest {

    @Test
    void queuePayloadNeverRetainsLiveMutableProgressionOrMaps() {
        AbstractQuest quest = new BasicQuest(8, "test", "Snapshot test", "easy",
                List.of(), "CUSTOM", null, 1, null, "10",
                new Reward(RewardType.NONE, 125.0, ""),
                List.of(), List.of(), false, List.of(), List.of());
        Progression progress = new Progression(10, 125.0, 3, false);
        LinkedHashMap<AbstractQuest, Progression> assigned = new LinkedHashMap<>();
        assigned.put(quest, progress);
        PlayerQuests player = new PlayerQuests(12345L, assigned);
        player.setRecentRerolls(2);
        player.setTotalCategoryAchievedQuests("easy", 4);

        ProgressionSnapshot saved = ProgressionSnapshot.capture("TestPlayer", "test-uuid", player);
        progress.increaseAdvancement();
        player.setRecentRerolls(5);
        player.setTotalCategoryAchievedQuests("easy", 12);
        assigned.clear();

        assertEquals("TestPlayer", saved.playerName());
        assertEquals("test-uuid", saved.playerUuid());
        assertEquals(12345L, saved.timestamp());
        assertEquals(2, saved.recentRerolls());
        assertEquals(4, saved.totalAchievedByCategory().get("easy"));
        assertEquals(1, saved.quests().size());
        assertEquals(8, saved.quests().getFirst().questIndex());
        assertEquals("easy", saved.quests().getFirst().category());
        assertEquals(3, saved.quests().getFirst().advancement());
        assertEquals(10, saved.quests().getFirst().requiredAmount());
        assertEquals(125.0, saved.quests().getFirst().rewardAmount());
        assertThrows(UnsupportedOperationException.class, () -> saved.quests().clear());
        assertThrows(UnsupportedOperationException.class,
                () -> saved.totalAchievedByCategory().put("easy", 9));
    }
}

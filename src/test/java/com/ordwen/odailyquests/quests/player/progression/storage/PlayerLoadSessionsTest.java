package com.ordwen.odailyquests.quests.player.progression.storage;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PlayerLoadSessionsTest {
    @Test
    void lateLoadFromEarlierSessionCannotOverwriteRapidReconnect() {
        PlayerLoadSessions sessions = new PlayerLoadSessions();
        UUID player = UUID.randomUUID();
        long first = sessions.begin(player);
        assertTrue(sessions.isCurrent(player, first));

        sessions.invalidate(player);
        long second = sessions.begin(player);
        assertFalse(sessions.isCurrent(player, first));
        assertTrue(sessions.isCurrent(player, second));
        assertNotEquals(first, second);
    }

    @Test
    void pluginReloadInvalidatesAllPendingCallbacks() {
        PlayerLoadSessions sessions = new PlayerLoadSessions();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        long tokenA = sessions.begin(a);
        long tokenB = sessions.begin(b);
        sessions.invalidateAll();
        assertFalse(sessions.isCurrent(a, tokenA));
        assertFalse(sessions.isCurrent(b, tokenB));

        long next = sessions.begin(a);
        assertTrue(sessions.isCurrent(a, next));
        assertFalse(sessions.isCurrent(a, tokenA));
    }
}

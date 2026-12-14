package com.ordwen.odailyquests.quests.player.progression.storage;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Fences delayed login loads against logout, rapid reconnect and plugin reload.
 * Each load captures a ticket. A newer ticket invalidates every older request,
 * even when the player's UUID is unchanged.
 */
public final class PlayerLoadSessions {
    private final ConcurrentMap<UUID, Long> active = new ConcurrentHashMap<>();
    private final AtomicLong counter = new AtomicLong();

    public long begin(UUID uuid) {
        long ticket = counter.incrementAndGet();
        active.put(uuid, ticket);
        return ticket;
    }

    public boolean isCurrent(UUID uuid, long ticket) {
        return active.getOrDefault(uuid, -1L) == ticket;
    }

    public void invalidate(UUID uuid) {
        active.remove(uuid);
    }

    public void invalidateAll() {
        active.clear();
    }
}

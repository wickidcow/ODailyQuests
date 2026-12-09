package com.ordwen.odailyquests.events.listeners.crate;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.Locale;
import java.util.Set;

/** Internal immutable quest input, independent of the installed ExcellentCrates API. */
public final class CrateQuestProgressEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final String id;
    private final String name;

    public CrateQuestProgressEvent(String id, String name) {
        this.id = normalize(id);
        this.name = normalize(name);
    }

    static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    public boolean matches(Set<String> expected) {
        if (id.isEmpty() && name.isEmpty()) return false;
        return expected.isEmpty() || (!id.isEmpty() && expected.contains(id))
                || (!name.isEmpty() && expected.contains(name));
    }

    @Override
    public HandlerList getHandlers() { return HANDLERS; }

    public static HandlerList getHandlerList() { return HANDLERS; }
}

package com.ordwen.odailyquests.events.listeners.crate;

import org.junit.jupiter.api.Test;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class CrateOpenListenerTest {
    @Test void acceptsIdAndExistingNameWithoutMatchingOtherCrates() {
        CrateQuestProgressEvent event = new CrateQuestProgressEvent("Vote_Crate", "Vote Crate");
        assertTrue(event.matches(Set.of("vote_crate")));
        assertTrue(event.matches(Set.of("vote crate")));
        assertTrue(event.matches(Set.of()));
        assertFalse(event.matches(Set.of("premium")));
    }

    @Test void rejectsUnknownIdentityEvenForAnyCrate() {
        assertFalse(new CrateQuestProgressEvent(null, " ").matches(Set.of()));
    }

    @Test void countsBatchRatherThanRewardsAndRejectsUnselectedBatch() {
        assertEquals(1, CrateOpenListener.openingCount(null));
        assertEquals(1, CrateOpenListener.openingCount(1));
        assertEquals(5, CrateOpenListener.openingCount(5));
        assertEquals(0, CrateOpenListener.openingCount(0));
        assertEquals(0, CrateOpenListener.openingCount(-1));
    }
}

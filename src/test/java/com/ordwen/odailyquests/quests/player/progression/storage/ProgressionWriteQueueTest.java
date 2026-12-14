package com.ordwen.odailyquests.quests.player.progression.storage;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ProgressionWriteQueueTest {

    @Test
    void orderedWritesFinishBeforeFollowingLoadOrStorageClose() {
        ProgressionWriteQueue queue = new ProgressionWriteQueue();
        try {
            List<String> observed = new ArrayList<>();
            queue.submit(() -> observed.add("save"));
            queue.submit(() -> observed.add("load"));
            queue.submit(() -> observed.add("next-save"));
            queue.drain();
            assertEquals(List.of("save", "load", "next-save"), observed);
        } finally {
            queue.shutdown();
        }
    }

    @Test
    void writeFailureIsVisibleToReloadInsteadOfBeingLostInBackground() {
        ProgressionWriteQueue queue = new ProgressionWriteQueue();
        queue.submit(() -> { throw new IllegalStateException("simulated IO failure"); });
        assertThrows(IllegalStateException.class, queue::drain);
        assertThrows(IllegalStateException.class, queue::shutdown);
    }
}

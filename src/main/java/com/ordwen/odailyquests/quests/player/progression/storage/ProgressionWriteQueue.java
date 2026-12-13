package com.ordwen.odailyquests.quests.player.progression.storage;

import com.ordwen.odailyquests.tools.PluginLogger;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Orders progression writes and following load requests. Failures are retained
 * and surfaced to the caller that drains the queue, not silently swallowed.
 */
public final class ProgressionWriteQueue {
    private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "ODailyQuests-ProgressionIO");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicReference<Throwable> failure = new AtomicReference<>();
    private boolean closed;

    public synchronized void submit(Runnable task) {
        if (closed) throw new IllegalStateException("Progression IO queue is closed");
        executor.execute(() -> {
            try {
                task.run();
            } catch (Throwable error) {
                failure.compareAndSet(null, error);
                PluginLogger.error("Asynchronous player progression persistence failed: " + error);
            }
        });
    }

    /**
     * Block only for storage reload/shutdown, never for normal quest progression.
     * If a previous write failed, do not proceed with a potentially stale reload.
     */
    public void drain() {
        final Future<?> barrier;
        synchronized (this) {
            if (closed) throw new IllegalStateException("Progression IO queue is closed");
            barrier = executor.submit(() -> {});
        }
        try {
            barrier.get(45, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while draining progression IO", interrupted);
        } catch (Exception error) {
            throw new IllegalStateException("Player progression IO queue did not drain", error);
        }
        checkFailed();
    }

    public void shutdown() {
        synchronized (this) {
            if (closed) return;
            closed = true;
            executor.shutdown();
        }
        try {
            if (!executor.awaitTermination(45, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out draining player progression IO");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while shutting down progression IO", interrupted);
        }
        checkFailed();
    }

    private void checkFailed() {
        Throwable error = failure.get();
        if (error != null) throw new IllegalStateException("A player progression IO operation failed", error);
    }
}

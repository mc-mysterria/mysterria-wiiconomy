package dev.ua.ikeepcalm.wiic.utils;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Writes one file off the calling thread, one write at a time and newest state only: a write that has not started yet
 * is replaced by the next one asked for.
 */
public class LatestWrite {

    private static final Logger LOGGER = Logger.getLogger("WIIC");
    private static final Executor WRITER = task -> Thread.ofPlatform().name("WIIC-Save").start(task);
    private static final List<LatestWrite> ALL = new CopyOnWriteArrayList<>();

    private BooleanSupplier next;
    private CompletableFuture<Boolean> queued;
    private CompletableFuture<Boolean> last = CompletableFuture.completedFuture(true);

    public LatestWrite() {
        ALL.add(this);
    }

    /** The future is true once this state, or a newer one, is on disk. */
    public synchronized CompletableFuture<Boolean> submit(BooleanSupplier write) {
        next = write;
        if (queued == null) queued = last = last.handleAsync((saved, error) -> run(), WRITER);
        return queued;
    }

    private boolean run() {
        BooleanSupplier write;
        synchronized (this) {
            write = next;
            queued = null;
        }
        try {
            return write.getAsBoolean();
        } catch (RuntimeException e) {
            LOGGER.log(Level.SEVERE, "Could not save a file", e);
            return false;
        }
    }

    /** Waits until everything submitted so far is written. Never call it on the main thread while the server ticks. */
    public void await() {
        last().join();
    }

    private synchronized CompletableFuture<Boolean> last() {
        return last;
    }

    /** For onDisable. */
    public static void finishAll() {
        for (LatestWrite file : ALL) {
            try {
                file.last().get(10, TimeUnit.SECONDS);
            } catch (Exception e) {
                LOGGER.log(Level.SEVERE, "A file was not saved before the server stopped", e);
            }
        }
    }
}

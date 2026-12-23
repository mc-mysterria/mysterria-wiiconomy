package dev.ua.ikeepcalm.wiic;

import dev.ua.ikeepcalm.wiic.utils.LatestWrite;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class LatestWriteTest {

    private final List<Integer> written = new CopyOnWriteArrayList<>();

    @Test
    void waitingWritesAreReplacedByTheNewestOne() throws Exception {
        LatestWrite file = new LatestWrite();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CompletableFuture<Boolean> first = file.submit(() -> {
            started.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                return false;
            }
            return written.add(1);
        });
        assertTrue(started.await(5, TimeUnit.SECONDS));
        CompletableFuture<Boolean> second = file.submit(() -> written.add(2));
        CompletableFuture<Boolean> third = file.submit(() -> written.add(3));
        assertFalse(second.isDone());
        release.countDown();
        file.await();
        assertEquals(List.of(1, 3), written);
        assertTrue(first.join() && second.join() && third.join());
    }

    @Test
    void failedWriteReportsFalseAndTheNextOneStillRuns() {
        LatestWrite file = new LatestWrite();
        assertFalse(file.submit(() -> {
            throw new IllegalStateException("disk");
        }).join());
        assertTrue(file.submit(() -> written.add(1)).join());
    }
}

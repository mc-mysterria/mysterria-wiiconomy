package dev.ua.ikeepcalm.wiic;

import dev.ua.ikeepcalm.wiic.domain.money.service.ReceiptBook;
import dev.ua.ikeepcalm.wiic.domain.money.service.ReceiptBook.Outcome;
import dev.ua.ikeepcalm.wiic.utils.VaultUtil.Payment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReceiptBookTest {

    @TempDir
    Path folder;

    private final UUID player = UUID.randomUUID();
    private final AtomicInteger paid = new AtomicInteger();

    private ReceiptBook open() throws IOException {
        return new ReceiptBook(folder.resolve("receipts.log"));
    }

    private Payment deposit() {
        paid.incrementAndGet();
        return Payment.SUCCESS;
    }

    @Test
    void repeatedReceiptPaysOnce() throws IOException {
        ReceiptBook book = open();
        assertEquals(Outcome.PAID, book.pay(player, "a", this::deposit));
        assertEquals(Outcome.PAID, book.pay(player, "a", this::deposit));
        assertEquals(Outcome.PAID, open().pay(player, "a", this::deposit));
        assertEquals(1, paid.get());
        assertEquals(Outcome.PAID, book.pay(UUID.randomUUID(), "a", this::deposit));
        assertEquals(2, paid.get());
    }

    @Test
    void crashDuringDepositIsHeldAfterRestart() throws IOException {
        ReceiptBook book = open();
        assertThrows(IllegalStateException.class, () -> book.pay(player, "a", () -> {
            throw new IllegalStateException("crash");
        }));
        Files.writeString(folder.resolve("receipts.log"), "PAID\t" + player, StandardOpenOption.APPEND);
        ReceiptBook restarted = open();
        assertEquals(Outcome.UNPROVEN, restarted.pay(player, "a", this::deposit));
        assertEquals(Outcome.PAID, restarted.pay(player, "b", this::deposit));
        assertEquals(Outcome.PAID, open().pay(player, "b", this::deposit));
        assertEquals(1, paid.get());
    }

    @Test
    void refusedDepositCanBeTriedAgain() throws IOException {
        assertEquals(Outcome.FAILED, open().pay(player, "a", () -> Payment.FAILED));
        assertEquals(Outcome.PAID, open().pay(player, "a", this::deposit));
    }

    @Test
    void sameReceiptWaitsAndOtherReceiptsDoNot() throws Exception {
        ReceiptBook book = open();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch otherPaid = new CountDownLatch(1);
        Supplier<Payment> slow = () -> {
            started.countDown();
            try {
                return otherPaid.await(5, TimeUnit.SECONDS) ? deposit() : Payment.FAILED;
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        };
        CompletableFuture<Outcome> first = CompletableFuture.supplyAsync(() -> book.pay(player, "a", slow));
        assertTrue(started.await(5, TimeUnit.SECONDS));
        CompletableFuture<Outcome> second = CompletableFuture.supplyAsync(() -> book.pay(player, "a", this::deposit));
        assertEquals(Outcome.PAID, book.pay(player, "b", this::deposit));
        otherPaid.countDown();
        assertEquals(Outcome.PAID, first.get(5, TimeUnit.SECONDS));
        assertEquals(Outcome.PAID, second.get(5, TimeUnit.SECONDS));
        assertEquals(2, paid.get());
    }
}

package dev.ua.ikeepcalm.wiic.domain.money.service;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BankQueueTest {

    public interface Bank {
        boolean withdraw(int amount);
    }

    /** Checks and writes in separate steps, like iConomyUnlocked. */
    public static final class StepByStepBank implements Bank {
        volatile int balance = 1000;

        @Override
        public boolean withdraw(int amount) {
            int seen = balance;
            if (seen < amount) return false;
            Thread.yield();
            balance = seen - amount;
            return true;
        }
    }

    private static int spentBy(Bank bank) throws InterruptedException {
        AtomicInteger spent = new AtomicInteger();
        Thread[] buyers = new Thread[8];
        for (int i = 0; i < buyers.length; i++) {
            buyers[i] = new Thread(() -> {
                while (bank.withdraw(1)) spent.incrementAndGet();
            });
        }
        for (Thread buyer : buyers) buyer.start();
        for (Thread buyer : buyers) buyer.join();
        return spent.get();
    }

    @Test
    void paymentsAtTheSameMomentCannotSpendTheSameMoney() throws InterruptedException {
        StepByStepBank bank = new StepByStepBank();
        assertEquals(1000, spentBy(BankQueue.inFrontOf(Bank.class, bank)));
        assertEquals(0, bank.balance);
    }

    @Test
    void aBankErrorReachesTheCaller() {
        Bank broken = BankQueue.inFrontOf(Bank.class, amount -> {
            throw new IllegalArgumentException("no such account");
        });
        assertThrows(IllegalArgumentException.class, () -> broken.withdraw(1));
    }
}

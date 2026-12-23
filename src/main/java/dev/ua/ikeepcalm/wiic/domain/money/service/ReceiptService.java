package dev.ua.ikeepcalm.wiic.domain.money.service;

import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.api.WalletReceipts;
import dev.ua.ikeepcalm.wiic.utils.VaultUtil;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;

public class ReceiptService implements WalletReceipts {

    private final WIIC plugin;
    private final ReceiptBook book;
    private final Set<String> reported = ConcurrentHashMap.newKeySet();

    public ReceiptService(WIIC plugin, ReceiptBook book) {
        this.plugin = plugin;
        this.book = book;
    }

    @Override
    public boolean pay(UUID player, long coppets, String receipt, String reason) {
        return payOnce(player, coppets, receipt, reason) == ReceiptBook.Outcome.PAID;
    }

    @Override
    public CompletableFuture<Boolean> payAsync(UUID player, long coppets, String receipt, String reason) {
        try {
            return CompletableFuture.supplyAsync(() -> pay(player, coppets, receipt, reason), plugin.getMoneyLane());
        } catch (RejectedExecutionException stopped) {
            return CompletableFuture.completedFuture(false);
        }
    }

    public ReceiptBook.Outcome payOnce(UUID player, long coppets, String receipt, String reason) {
        if (coppets <= 0) return ReceiptBook.Outcome.FAILED;
        ReceiptBook.Outcome outcome = book.pay(player, receipt, () -> {
            MoneyLedger.tag(reason, receipt, "self", null);
            try {
                return VaultUtil.depositChecked(player, coppets, reason);
            } finally {
                MoneyLedger.clearTag();
            }
        });
        if (outcome == ReceiptBook.Outcome.UNPROVEN && reported.add(player + receipt)) {
            String text = "Payout of " + coppets + " c to " + player + " (" + receipt + ") may or may not have arrived before a"
                    + " crash or an economy error. It is held: check /ledger player, then pay it by hand if it is missing.";
            plugin.getLogger().severe("OWED: " + text);
            if (plugin.getAlerts() != null) plugin.getAlerts().send("OWED", text);
        }
        return outcome;
    }

    public ReceiptBook.State state(UUID player, String receipt) {
        return book.state(player, receipt);
    }
}

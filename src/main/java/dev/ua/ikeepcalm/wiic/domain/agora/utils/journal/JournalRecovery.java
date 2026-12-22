package dev.ua.ikeepcalm.wiic.domain.agora.utils.journal;

import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.config.MarketConfig;
import dev.ua.ikeepcalm.wiic.domain.agora.db.LedgerDao;
import dev.ua.ikeepcalm.wiic.domain.agora.db.ListingDao;
import dev.ua.ikeepcalm.wiic.domain.agora.db.MarketDatabase;
import dev.ua.ikeepcalm.wiic.domain.agora.db.StashDao;
import dev.ua.ikeepcalm.wiic.domain.agora.db.TransactionDao;
import dev.ua.ikeepcalm.wiic.domain.agora.ledger.model.LedgerEntry;
import dev.ua.ikeepcalm.wiic.domain.agora.ledger.model.Listing;
import dev.ua.ikeepcalm.wiic.domain.agora.ledger.model.source.ListingState;
import dev.ua.ikeepcalm.wiic.domain.agora.ledger.model.StashItem;
import dev.ua.ikeepcalm.wiic.domain.agora.ledger.service.LedgerService;
import dev.ua.ikeepcalm.wiic.domain.agora.market.service.MarketPurchaseService;
import dev.ua.ikeepcalm.wiic.domain.money.service.ReceiptBook;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.sql.Connection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Replays surviving {@link MarketJournal} entries at startup, repairing flows the
 * last shutdown cut in half. Every repair is idempotent — each entry carries the
 * flow's UUID, so "did the DB commit land?" is a primary-key lookup.
 *
 * <p>Runs once from {@code MarketModule.enable()}, blocking until done, before any
 * player can touch the market. Vault is available at that point (the module is
 * wired after {@code setupEconomy()}).
 */
public class JournalRecovery {

    private final WIIC plugin;
    private final MarketConfig config;
    private final MarketDatabase db;
    private final MarketJournal journal;

    public JournalRecovery(WIIC plugin, MarketConfig config, MarketDatabase db, MarketJournal journal) {
        this.plugin = plugin;
        this.config = config;
        this.db = db;
        this.journal = journal;
    }

    public void run() {
        List<MarketJournal.Entry> entries = journal.all();
        if (entries.isEmpty()) return;
        plugin.getLogger().warning("Market journal has " + entries.size()
                + " surviving entries — repairing interrupted flows");

        // Snapshot the deposit proofs before anything is pruned. journal.remove(id) drops
        // every type sharing that id, so a CLAIM's CLAIM_DEPOSITED marker would disappear
        // the moment its own batch was handled — reading the live journal mid-loop makes
        // the outcome depend on iteration order.
        Set<String> depositedBatches = entries.stream()
                .filter(entry -> entry.type() == MarketJournal.Type.CLAIM_DEPOSITED)
                .map(MarketJournal.Entry::id)
                .collect(Collectors.toSet());
        Set<String> paidAttempts = entries.stream()
                .filter(entry -> entry.type() == MarketJournal.Type.BUY_PAID
                        || entry.type() == MarketJournal.Type.DEALER_PAID)
                .map(MarketJournal.Entry::id)
                .collect(Collectors.toSet());

        try {
            db.submit(conn -> {
                for (MarketJournal.Entry entry : entries) {
                    // Markers and stash claims carry no repair of their own; they are read
                    // through their parent entry and pruned with it.
                    if (entry.type() == MarketJournal.Type.CLAIM_DEPOSITED
                            || entry.type() == MarketJournal.Type.BUY_PAID
                            || entry.type() == MarketJournal.Type.DEALER_PAID
                            || entry.type() == MarketJournal.Type.STASH_CLAIM) {
                        continue;
                    }
                    Runnable afterCommit;
                    // One transaction per entry: a half-applied repair (listing SOLD with no
                    // stash row) would be worse than the interruption it is fixing.
                    boolean auto = conn.getAutoCommit();
                    conn.setAutoCommit(false);
                    try {
                        afterCommit = recover(conn, entry, depositedBatches, paidAttempts);
                        conn.commit();
                    } catch (Exception e) {
                        conn.rollback();
                        plugin.getLogger().severe("Market recovery failed for " + entry.type() + " "
                                + entry.id() + ": " + e + " — entry kept for manual inspection");
                        continue;
                    } finally {
                        conn.setAutoCommit(auto);
                    }
                    journal.remove(entry.id());
                    // Money moves only once the repair is durable, so a rollback can never
                    // leave a refund that no row accounts for.
                    if (afterCommit != null) afterCommit.run();
                }
                // Markers whose parent entry never made it to disk would otherwise linger.
                for (String batchId : depositedBatches) journal.remove(batchId);
                for (String attemptId : paidAttempts) journal.remove(attemptId);
                return null;
            }).get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            plugin.getLogger().severe("Market journal recovery did not complete: " + e);
        }
    }

    /** @return work to run after the repair commits (a Vault refund), or null. */
    private @Nullable Runnable recover(Connection conn, MarketJournal.Entry entry,
                                       Set<String> depositedBatches, Set<String> paidAttempts) throws Exception {
        return switch (entry.type()) {
            case LIST -> {
                recoverList(conn, entry);
                yield null;
            }
            case BUY -> recoverBuy(conn, entry, paidAttempts);
            case CLAIM -> {
                recoverClaim(conn, entry, depositedBatches);
                yield null;
            }
            case DEALER_BUY -> {
                recoverDealerBuy(conn, entry, paidAttempts);
                yield null;
            }
            case BUY_PAID, CLAIM_DEPOSITED, STASH_CLAIM, DEALER_PAID -> null;
        };
    }

    /** Crash between fee withdraw and listing insert: the item exists only in the journal payload. */
    private void recoverList(Connection conn, MarketJournal.Entry entry) throws Exception {
        UUID listingId = UUID.fromString(entry.id());
        if (ListingDao.findById(conn, listingId) != null) return; // committed before the crash
        if (entry.payload() == null) return;
        ItemStack item = ItemStack.deserializeBytes(entry.payload());
        StashDao.insert(conn, new StashItem(UUID.randomUUID(), entry.player(), entry.payload(),
                item.getType(), item.getAmount(), null,
                StashItem.SOURCE_RECOVERY, entry.id(), System.currentTimeMillis()));
        TransactionDao.log(conn, "RECOVERY", entry.player(), null, listingId, entry.amount(),
                "unlisted item restored to stash");
        plugin.getLogger().warning("Recovered unlisted item for " + entry.player() + " into their stash");
    }

    /** Crash between the buyer's withdraw and the sale commit: finish the sale or refund. */
    private @Nullable Runnable recoverBuy(Connection conn, MarketJournal.Entry entry,
                                          Set<String> paidAttempts) throws Exception {
        // Entries predating the intent/proof split carried the listing id directly and were
        // only ever written after a successful withdraw, so they count as paid.
        boolean legacy = entry.ref() == null;
        UUID listingId = UUID.fromString(legacy ? entry.id() : entry.ref());
        Listing listing = ListingDao.findById(conn, listingId);
        if (listing == null) return null;

        if (!legacy && !paidAttempts.contains(entry.id())) {
            // Intent with no proof: the crash landed around the withdraw and nothing can say
            // whether the money left. Hand over no goods and issue no refund — either would
            // invent value. Release the hold so the listing goes back on sale, and make the
            // ambiguity loud enough that staff can reconcile the one buyer it might affect.
            if (listing.state() == ListingState.PENDING_PAYMENT && entry.player().equals(listing.buyerUuid())) {
                ListingDao.releaseReservation(conn, listingId, entry.player());
            }
            TransactionDao.log(conn, "RECOVERY", entry.player(), null, listingId, entry.amount(),
                    "unproven purchase, released - verify buyer balance");
            plugin.getLogger().severe("Market purchase " + listingId + " by " + entry.player()
                    + " for " + entry.amount() + " coppets was interrupted before payment could be proven."
                    + " No goods delivered and no refund issued — check whether the withdraw landed.");
            return null;
        }

        if (listing.state() == ListingState.SOLD && entry.player().equals(listing.buyerUuid())) {
            return null; // commit landed before the crash
        }
        String refund = MarketPurchaseService.refundReceipt(entry.id());
        ReceiptBook.State refundState = plugin.getReceipts().state(entry.player(), refund);
        if (refundState == ReceiptBook.State.PAID || refundState == ReceiptBook.State.OPEN) {
            // The refund had started, so the sale must not complete. The sweeper puts the listing back on sale.
            if (refundState == ReceiptBook.State.OPEN) {
                plugin.getLogger().severe("OWED: refund of " + entry.amount() + " c to " + entry.player() + " may or may not have"
                        + " arrived before the crash. It is held: check /ledger player, then pay it by hand if it is missing.");
            }
            return null;
        }
        if (listing.state() == ListingState.PENDING_PAYMENT && entry.player().equals(listing.buyerUuid())) {
            // Money was taken; complete the sale exactly as commitSale would have.
            long price = listing.price();
            long tax = config.saleTax(price);
            long now = System.currentTimeMillis();
            ListingDao.markSold(conn, listingId, entry.player(), now);
            StashDao.insert(conn, new StashItem(UUID.randomUUID(), entry.player(), listing.itemBytes(),
                    listing.material(), listing.amount(), listing.displayName(),
                    StashItem.SOURCE_PURCHASE, listingId.toString(), now));
            LedgerDao.insert(conn, new LedgerEntry(UUID.randomUUID(), listing.sellerUuid(),
                    price, tax, price - tax, listingId, now));
            TransactionDao.log(conn, "BUY", entry.player(), listing.sellerUuid(), listingId, price, "journal recovery");
            plugin.getLogger().warning("Recovered interrupted sale " + listingId + " for buyer " + entry.player());
            return null;
        }
        // Reservation was already released (sweeper or unknown state) — the withdraw must be
        // refunded. The audit row commits first; the money moves in the post-commit hook so a
        // rollback can never leave a refund nothing accounts for.
        TransactionDao.log(conn, "RECOVERY", entry.player(), null, listingId, entry.amount(), "buy refund");
        UUID buyer = entry.player();
        long amount = entry.amount();
        return () -> {
            if (!plugin.getReceipts().pay(buyer, amount, refund, "wiic:market_recovery_refund")) {
                plugin.getLogger().severe("Recovery refund of " + amount + " coppets to "
                        + buyer + " FAILED — manual repair needed");
            } else {
                plugin.getLogger().warning("Recovery refunded " + amount + " coppets to " + buyer);
            }
        };
    }

    /** Crash between the dealer's withdraw and handing the goods over: paid goods go to the stash. */
    private void recoverDealerBuy(Connection conn, MarketJournal.Entry entry, Set<String> paidAttempts) throws Exception {
        if (!paidAttempts.contains(entry.id())) {
            TransactionDao.log(conn, "RECOVERY", entry.player(), null, null, entry.amount(),
                    "unproven dealer purchase of offer " + entry.ref() + " - verify buyer balance");
            plugin.getLogger().severe("Dealer purchase of offer " + entry.ref() + " by " + entry.player()
                    + " for " + entry.amount() + " coppets was interrupted before payment could be proven."
                    + " No goods delivered and no refund issued — check whether the withdraw landed.");
            return;
        }
        UUID stashId = UUID.fromString(entry.id());
        if (StashDao.exists(conn, stashId)) return;
        ItemStack item = ItemStack.deserializeBytes(entry.payload());
        StashDao.insert(conn, new StashItem(stashId, entry.player(), entry.payload(), item.getType(), item.getAmount(),
                null, StashItem.SOURCE_DEALER, entry.ref(), System.currentTimeMillis()));
        TransactionDao.log(conn, "RECOVERY", entry.player(), null, null, entry.amount(),
                "paid dealer offer " + entry.ref() + " restored to stash");
        plugin.getLogger().warning("Recovered paid dealer goods for " + entry.player() + " into their stash");
    }

    /** Crash during a ledger claim: the CLAIM_DEPOSITED marker decides the direction. */
    private void recoverClaim(Connection conn, MarketJournal.Entry entry,
                              Set<String> depositedBatches) throws Exception {
        UUID owner = entry.player();
        if (!LedgerDao.hasClaiming(conn, owner)) return; // claim finished or was reverted already
        ReceiptBook.State receipt = plugin.getReceipts().state(owner, LedgerService.receipt(entry.id()));
        if (receipt == ReceiptBook.State.OPEN) {
            plugin.getLogger().severe("OWED: market claim of " + entry.amount() + " c by " + owner + " may or may not have"
                    + " arrived before the crash. It is held: check /ledger player, then pay it by hand if it is missing.");
            return;
        }
        if (receipt == ReceiptBook.State.PAID || depositedBatches.contains(entry.id())) {
            LedgerDao.finishClaim(conn, owner, System.currentTimeMillis());
            TransactionDao.log(conn, "CLAIM_PROCEEDS", owner, null, null, entry.amount(), "journal recovery");
            plugin.getLogger().warning("Recovered deposited ledger claim of " + entry.amount() + " for " + owner);
        } else {
            LedgerDao.revertClaim(conn, owner);
            plugin.getLogger().warning("Reverted unproven ledger claim of " + entry.amount() + " for " + owner);
        }
    }
}

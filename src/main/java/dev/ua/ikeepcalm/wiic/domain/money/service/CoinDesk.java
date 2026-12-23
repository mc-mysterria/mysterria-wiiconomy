package dev.ua.ikeepcalm.wiic.domain.money.service;

import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.utils.CoinUtil;
import dev.ua.ikeepcalm.wiic.utils.ItemUtil;
import dev.ua.ikeepcalm.wiic.utils.VaultUtil;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * Books coin actions off the main thread. The caller takes the coins on the main thread, {@code books} burns, pays and
 * mints on a worker and returns the hand-over, which runs on the main thread again. {@link #stop} finishes what is
 * still open, so a server stop in between loses nothing.
 */
public class CoinDesk {

    private static final Executor WORKER = task -> Thread.ofPlatform().name("WIIC-Coins").start(task);

    private final WIIC plugin;
    /** Main thread only. */
    private final Map<CompletableFuture<Runnable>, String> open = new LinkedHashMap<>();

    public CoinDesk(WIIC plugin) {
        this.plugin = plugin;
    }

    /** @param then runs after the hand-over if the player is still there, but not when the server stops */
    public void run(Player player, Supplier<Runnable> books, Runnable then) {
        CompletableFuture<Runnable> job = CompletableFuture.supplyAsync(books, WORKER);
        open.put(job, player.getName());
        // The scheduler refuses this while the server stops; stop() then finishes the job.
        job.whenComplete((handOver, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
            finish(job);
            if (player.isConnected()) then.run();
        }));
    }

    private void finish(CompletableFuture<Runnable> job) {
        String who = open.remove(job);
        if (who == null) return;
        try {
            job.get(10, TimeUnit.SECONDS).run();
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "OWED: a coin action of " + who + " broke off, check their ledger", e);
        }
    }

    /** Main thread. Gives coins that are booked already; a player who left gets their value in the wallet instead. */
    public void handOver(Player player, List<ItemStack> coins) {
        if (coins.isEmpty()) return;
        if (ItemUtil.giveOrDrop(player, coins.toArray(ItemStack[]::new))) {
            // The coins behind these are gone from the wallet or burned, so a crash must not take them back out.
            Bukkit.getPlayer(player.getUniqueId()).saveData();
            return;
        }
        long amount = coins.stream().mapToLong(CoinUtil::stackValue).sum();
        plugin.getMoneyLane().execute(() -> {
            burn(player, coins);
            MoneyLedger.tag("wiic:withdraw_refund", null, "self", null);
            boolean refunded = VaultUtil.deposit(player.getUniqueId(), amount);
            MoneyLedger.clearTag();
            if (!refunded) {
                plugin.getLogger().severe("OWED: " + amount + " coppets to " + player.getName()
                        + " (" + player.getUniqueId() + "), who left before their coins were handed over");
            }
        });
    }

    /** Burns coins that never reached the player. Waits for the disk, so never on the main thread. */
    public void burn(Player player, List<ItemStack> coins) {
        MintBook mintBook = plugin.getMintBook();
        if (!mintBook.enabled()) return;
        for (ItemStack stack : coins) {
            mintBook.burn(player.getUniqueId(), player.getName(), CoinUtil.coinType(stack), CoinUtil.getMintMark(stack),
                    stack.getAmount(), "wiic:withdraw_refund", null);
        }
        mintBook.awaitSaved();
    }

    /** For onDisable, while the players are still online. */
    public void stop() {
        List.copyOf(open.keySet()).forEach(this::finish);
    }
}

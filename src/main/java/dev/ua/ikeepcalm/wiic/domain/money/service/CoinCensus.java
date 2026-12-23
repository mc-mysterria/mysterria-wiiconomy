package dev.ua.ikeepcalm.wiic.domain.money.service;

import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.utils.CoinUtil;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.BundleContents;
import io.papermc.paper.datacomponent.item.ItemContainerContents;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Tag;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;

/**
 * Coin census: watches online player inventories, ender chests, shulker boxes,
 * bundles, and opened containers for copies of marked coins or unmarked coins.
 *
 * <p>The census never deletes or holds items on its own; it alerts staff early
 * when more coins of a mark exist simultaneously than {@link MintBook} says are out.
 * The deposit / split / trade burn check remains the hard block.
 */
public class CoinCensus implements Listener {

    private static final long PERIOD_TICKS = 20L * 60 * 30; // 30 minutes

    private final WIIC plugin;
    private BukkitTask periodicTask;

    public CoinCensus(WIIC plugin) {
        this.plugin = plugin;
    }

    public void start() {
        stop();
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        periodicTask = Bukkit.getScheduler().runTaskTimer(plugin, this::scanOnlinePlayers, 20L * 60, PERIOD_TICKS);
    }

    public void stop() {
        if (periodicTask != null) {
            periodicTask.cancel();
            periodicTask = null;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) scanSinglePlayer(player, "join");
        }, 20L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        scanSinglePlayer(event.getPlayer(), "quit");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event) {
        MintBook mintBook = plugin.getMintBook();
        if (mintBook == null || !mintBook.enabled()) return;
        Inventory top = event.getInventory();
        InventoryType type = top.getType();
        if (type == InventoryType.PLAYER || type == InventoryType.CRAFTING
                || type == InventoryType.CREATIVE || type == InventoryType.WORKBENCH
                || type == InventoryType.MERCHANT) {
            return;
        }
        // Skip custom plugin GUIs (no block/entity location backing them).
        Location loc = top.getLocation();
        if (loc == null && type != InventoryType.ENDER_CHEST) return;

        Map<String, Long> byMark = new HashMap<>();
        long[] unmarked = {0};
        scanItems(top.getContents(), byMark, unmarked);
        String where = loc != null
                ? loc.getWorld().getName() + "," + loc.getBlockX() + "," + loc.getBlockY() + "," + loc.getBlockZ()
                : "ender chest of " + event.getPlayer().getName();
        reportExcess(byMark, unmarked[0], "container opened by " + event.getPlayer().getName() + " at " + where);
    }

    /** Scans all online players together so coins split across two players' pockets are summed. */
    public void scanOnlinePlayers() {
        MintBook mintBook = plugin.getMintBook();
        if (mintBook == null || !mintBook.enabled()) return;
        Map<String, Long> byMark = new HashMap<>();
        long[] unmarked = {0};
        for (Player player : Bukkit.getOnlinePlayers()) {
            scanItems(player.getInventory().getContents(), byMark, unmarked);
            scanItems(player.getEnderChest().getContents(), byMark, unmarked);
            ItemStack cursor = player.getItemOnCursor();
            if (cursor != null && !cursor.getType().isAir()) {
                scanItem(cursor, byMark, unmarked);
            }
        }
        reportExcess(byMark, unmarked[0], "online census (" + Bukkit.getOnlinePlayers().size() + " players)");
    }

    private void scanSinglePlayer(Player player, String reason) {
        MintBook mintBook = plugin.getMintBook();
        if (mintBook == null || !mintBook.enabled()) return;
        Map<String, Long> byMark = new HashMap<>();
        long[] unmarked = {0};
        scanItems(player.getInventory().getContents(), byMark, unmarked);
        scanItems(player.getEnderChest().getContents(), byMark, unmarked);
        reportExcess(byMark, unmarked[0], player.getName() + " on " + reason);
    }

    private void scanItems(ItemStack[] items, Map<String, Long> byMark, long[] unmarked) {
        if (items == null) return;
        for (ItemStack item : items) {
            scanItem(item, byMark, unmarked);
        }
    }

    private void scanItem(ItemStack item, Map<String, Long> byMark, long[] unmarked) {
        if (item == null || item.getType().isAir() || item.getAmount() <= 0) return;
        if (CoinUtil.isCoin(item)) {
            String mark = CoinUtil.getMintMark(item);
            if (mark == null || mark.isBlank()) {
                unmarked[0] += item.getAmount();
            } else {
                byMark.merge(mark, (long) item.getAmount(), Long::sum);
            }
            return;
        }
        if (Tag.SHULKER_BOXES.isTagged(item.getType())) {
            ItemContainerContents box = item.getData(DataComponentTypes.CONTAINER);
            if (box != null) box.contents().forEach(nested -> scanItem(nested, byMark, unmarked));
        } else if (Tag.ITEMS_BUNDLES.isTagged(item.getType())) {
            BundleContents bundle = item.getData(DataComponentTypes.BUNDLE_CONTENTS);
            if (bundle != null) bundle.contents().forEach(nested -> scanItem(nested, byMark, unmarked));
        }
    }

    private void reportExcess(Map<String, Long> byMark, long unmarkedCount, String context) {
        MintBook mintBook = plugin.getMintBook();
        AlertService alerts = plugin.getAlerts();
        if (mintBook == null || alerts == null) return;

        if (unmarkedCount > 0) {
            alerts.send("COIN CENSUS", "Saw " + unmarkedCount + " unmarked coin(s) in " + context + ".");
        }
        for (Map.Entry<String, Long> entry : byMark.entrySet()) {
            String markKey = entry.getKey();
            long seen = entry.getValue();
            MintBook.Mark record = mintBook.mark(markKey);
            if (record == null) {
                alerts.send("COIN CENSUS", "Saw " + seen + " coin(s) with unknown mark " + markKey
                        + " in " + context + ".");
            } else if (seen > record.out()) {
                alerts.send("COIN CENSUS", "Saw " + seen + " coin(s) of mark " + markKey
                        + " (minted by " + (record.ownerName != null ? record.ownerName : "unknown")
                        + "), only " + record.out() + " should exist (" + context + ").");
            }
        }
    }
}

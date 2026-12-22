package dev.ua.ikeepcalm.wiic.utils;

import dev.ua.ikeepcalm.coi.api.CircleOfImaginationApi;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;

public class ShardUtil {

    private static final NamespacedKey SHARD = new NamespacedKey("sacredorder", "shard");

    private ShardUtil() {}

    public static boolean isAvailable() {
        return Bukkit.getPluginManager().isPluginEnabled("SacredOrder");
    }

    public static int count(Player player) {
        int total = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            if (isShard(item)) total += item.getAmount();
        }
        return total;
    }

    public static boolean take(Player player, long amount) {
        if (count(player) < amount) return false;
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getSize() && amount > 0; slot++) {
            ItemStack item = inventory.getItem(slot);
            if (!isShard(item)) continue;
            int taken = (int) Math.min(amount, item.getAmount());
            amount -= taken;
            inventory.setItem(slot, taken < item.getAmount() ? item.asQuantity(item.getAmount() - taken) : null);
        }
        return true;
    }

    private static boolean isShard(ItemStack item) {
        return item != null && item.getPersistentDataContainer().has(SHARD, PersistentDataType.BOOLEAN) && !isTemporaryCopy(item);
    }

    private static boolean isTemporaryCopy(ItemStack item) {
        CircleOfImaginationApi coi = Bukkit.getServicesManager().load(CircleOfImaginationApi.class);
        return coi != null && coi.items().isBorrowed(item);
    }
}

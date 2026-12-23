package dev.ua.ikeepcalm.wiic.utils;

import dev.ua.ikeepcalm.wiic.WIIC;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.List;

public class ItemUtil {
    private static NamespacedKey getTypeKey() {
        return new NamespacedKey(WIIC.INSTANCE, "type");
    }

    public static void setType(ItemStack item, String type) {
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(getTypeKey(), PersistentDataType.STRING, type);
        item.setItemMeta(meta);
    }

    public static @Nullable String getType(ItemStack item) {
        return item.getItemMeta().getPersistentDataContainer().get(getTypeKey(), PersistentDataType.STRING);
    }

    public static void modifyItem(ItemStack item, String type, String displayName, NamedTextColor color, String model) {
        if (item == null) return;
        if (item.getAmount() > 0) {
            setType(item, type);
            ItemMeta meta = item.getItemMeta();
            meta.displayName(Component.text(displayName).color(color).decoration(TextDecoration.ITALIC, false));
            meta.setItemModel(new NamespacedKey(WIIC.INSTANCE, model));
            item.setItemMeta(meta);
        }
    }

    public static void modifyItemTranslatable(ItemStack item, String type, String translationKey, NamedTextColor color, String model) {
        if (item == null) return;
        if (item.getAmount() > 0) {
            setType(item, type);
            ItemMeta meta = item.getItemMeta();
            meta.displayName(Component.translatable(translationKey).color(color).decoration(TextDecoration.ITALIC, false));
            meta.setItemModel(new NamespacedKey(WIIC.INSTANCE, model));
            item.setItemMeta(meta);
        }
    }

    /**
     * Adds each item to the player's inventory, dropping anything that doesn't fit
     * at their feet so the given amount and the received-or-dropped amount always match.
     *
     * @return false if the player had already left and nothing was handed over. Callers
     * reached from an async continuation must check this — a disconnected Player's
     * inventory is no longer saved, so the items would quietly cease to exist. Someone who
     * left and is back already gets them; someone lying dead gets them dropped like the rest
     * of their things.
     */
    public static boolean giveOrDrop(Player player, ItemStack... items) {
        Player online = Bukkit.getPlayer(player.getUniqueId());
        if (online == null) {
            WIIC.INSTANCE.getLogger().warning("Refusing to hand items to " + player.getName()
                    + ", who is no longer online — the caller must hold them instead");
            return false;
        }
        Collection<ItemStack> notGiven = online.isDead() ? List.of(items) : online.getInventory().addItem(items).values();
        for (ItemStack leftover : notGiven) {
            online.getWorld().dropItem(online.getLocation(), leftover);
        }
        return true;
    }

}

package dev.ua.ikeepcalm.wiic.gui.market;

import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.domain.agora.market.service.MarketServices;
import dev.ua.ikeepcalm.wiic.gui.window.Menu;
import dev.ua.ikeepcalm.wiic.utils.ChatUtil;
import dev.ua.ikeepcalm.wiic.utils.CoinUtil;
import dev.ua.ikeepcalm.wiic.utils.VaultUtil;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.math.BigDecimal;
import java.util.function.LongConsumer;

/** What the painted market windows share: waiting without pulling anybody back, the purse, the goods' tooltip. */
class MarketMenus {

    /** Reads the player's coppets off the main thread; {@code next} runs only if they still are where they clicked. */
    static void withBalance(MarketServices services, Player player, LongConsumer next) {
        Inventory from = Menu.here(player);
        Bukkit.getScheduler().runTaskAsynchronously(WIIC.INSTANCE, () -> {
            BigDecimal balance = VaultUtil.balance(player.getUniqueId());
            Bukkit.getScheduler().runTask(WIIC.INSTANCE, () -> {
                if (Menu.left(player, from)) return;
                if (balance == null) disarray(services, player);
                else next.accept(Math.max(0, balance.longValue()));
            });
        });
    }

    /** Nothing can be read: says so and closes the window, whose buttons may have been spent on the way here. */
    static void disarray(MarketServices services, Player player) {
        Menu.refuse(player, ChatUtil.MARKET, services.config().message("market-error",
                "<red>The market ledgers are in disarray. Try again later."));
        player.closeInventory();
    }

    /** {@code goods} as the tooltip of a painted block, which shows it on a blank item of another material. */
    static ItemStack tooltip(ItemStack goods) {
        ItemStack tip = goods.clone();
        tip.editMeta(meta -> {
            if (!meta.hasDisplayName()) {
                meta.displayName(goods.effectiveName().decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
            }
        });
        return tip;
    }

    static ItemStack purse(long balance) {
        return Menu.tip(Material.BUNDLE, "Your purse", Menu.value(CoinUtil.priceText(balance)));
    }

    /** The Yes of a question; {@code no} is why it is painted locked, or null. The server refuses such a click itself. */
    static ItemStack yes(String name, String lore, String no) {
        return Menu.tip(no == null ? Material.LIME_CONCRETE : Material.GRAY_CONCRETE, name, no == null ? lore : "<#ff8a76>" + no);
    }

    static ItemStack cancel(String lore) {
        return Menu.tip(Material.RED_CONCRETE, "Cancel", lore);
    }
}

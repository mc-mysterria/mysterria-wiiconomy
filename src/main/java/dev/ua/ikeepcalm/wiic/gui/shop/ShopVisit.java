package dev.ua.ikeepcalm.wiic.gui.shop;

import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.domain.shop.service.ShopServices;
import dev.ua.ikeepcalm.wiic.gui.window.Menu;
import dev.ua.ikeepcalm.wiic.utils.CoinUtil;
import dev.ua.ikeepcalm.wiic.utils.VaultUtil;
import lombok.RequiredArgsConstructor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import xyz.xenondevs.invui.window.Window;

import java.math.BigDecimal;

/**
 * One player's walk through the {@code /shop} windows, with the balance they show. It is read again when the shop opens,
 * before the question to pay and after a purchase; {@link dev.ua.ikeepcalm.wiic.domain.shop.service.PurchaseService}
 * always asks the economy itself.
 */
@RequiredArgsConstructor
class ShopVisit {

    final ShopServices services;
    final Player player;
    long balance;

    /** Reads the balance off the main thread, then runs {@code next} if the player still has {@code from} open. */
    void refresh(Window from, Runnable next) {
        Bukkit.getScheduler().runTaskAsynchronously(WIIC.INSTANCE, () -> {
            BigDecimal read = VaultUtil.balance(player.getUniqueId());
            Bukkit.getScheduler().runTask(WIIC.INSTANCE, () -> {
                if (!player.isConnected() || Menu.current(player) != from) return;
                if (read != null) balance = read.longValue();
                next.run();
            });
        });
    }

    ItemStack purse() {
        return Menu.tip(Material.BUNDLE, "Your balance", value(coins(balance)));
    }

    static String value(Object value) {
        return "<#fff9e6>" + String.valueOf(value).strip() + "</#fff9e6>";
    }

    static String coins(long coppets) {
        return PlainTextComponentSerializer.plainText()
                .serialize(CoinUtil.getFormattedPrice(Math.clamp(coppets, 0, Integer.MAX_VALUE)));
    }
}

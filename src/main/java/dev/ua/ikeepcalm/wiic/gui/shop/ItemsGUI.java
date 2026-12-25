package dev.ua.ikeepcalm.wiic.gui.shop;

import dev.ua.ikeepcalm.wiic.domain.shop.model.ShopEntry;
import dev.ua.ikeepcalm.wiic.domain.shop.model.ShopPricing;
import dev.ua.ikeepcalm.wiic.gui.window.Art;
import dev.ua.ikeepcalm.wiic.gui.window.Menu;
import dev.ua.ikeepcalm.wiic.utils.ChatUtil;
import dev.ua.ikeepcalm.wiic.utils.CoinUtil;
import lombok.RequiredArgsConstructor;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Third-level {@code /shop} window: the blocks of a family or a search on two shelves, {@value ShopArt#PAGE} a page, each
 * with its live unit price under it. A block opens {@link QuantityGUI}.
 */
@RequiredArgsConstructor
class ItemsGUI {

    private final ShopVisit visit;
    private final String title;
    private final List<ShopEntry> entries;
    private final Runnable onBack;

    void show(int page) {
        ShopPricing pricing = visit.services.pricing();
        int pages = Math.max(1, Math.ceilDiv(entries.size(), ShopArt.PAGE));
        List<ShopEntry> shown = entries.stream().skip((long) page * ShopArt.PAGE).limit(ShopArt.PAGE).toList();
        long[] prices = shown.stream().mapToLong(entry -> pricing.unitPrice(entry.material())).toArray();
        Art art = ShopArt.goods(title, prices, page, pages, visit.balance);
        Menu menu = new Menu(visit.player, art, title);

        int[] slots = ShopArt.spread(prices.length, 2);
        for (int i = 0; i < slots.length; i++) {
            ShopEntry entry = shown.get(i);
            String[] lore = lore(entry, prices[i]);
            Runnable choose = () -> {
                menu.finish();
                new QuantityGUI(visit, entry, () -> show(page)).show();
            };
            ItemStack block = Menu.tip(new ItemStack(entry.material()), "", lore);
            block.editMeta(meta -> meta.displayName(null));
            menu.item(slots[i], block, choose);
            menu.button(new int[]{slots[i] + 9}, Menu.tip(Material.GOLD_NUGGET, entry.displayName(), lore), choose);
        }

        menu.button(art.slots("back"), Menu.tip(Material.ARROW, "Back"), () -> {
            menu.finish();
            onBack.run();
        });
        menu.reading(art.slots("purse"), visit.purse());
        if (pages > 1) {
            String here = "You are on page " + (page + 1) + " of " + pages;
            menu.turn(ChatUtil.QUARTERMASTER, art.slots("previous"), "Previous page", here, page > 0 ? null : "This is the first page.", () -> turn(menu, page - 1));
            menu.turn(ChatUtil.QUARTERMASTER, art.slots("next"), "Next page", here, page < pages - 1 ? null : "This is the last page.", () -> turn(menu, page + 1));
        }
        menu.open();
    }

    private void turn(Menu menu, int page) {
        menu.finish();
        show(page);
    }

    private String[] lore(ShopEntry entry, long price) {
        String each = "Price each: " + Menu.value(CoinUtil.priceText(price));
        int stack = entry.material().getMaxStackSize();
        long shards = visit.services.pricing().shardPrice(entry.material(), stack);
        if (shards < 0) return new String[]{each, "Click to choose how many"};
        return new String[]{each, "Or Energy Shards: " + Menu.value(shards) + " for " + Menu.value(stack),
                "Click to choose how many"};
    }
}

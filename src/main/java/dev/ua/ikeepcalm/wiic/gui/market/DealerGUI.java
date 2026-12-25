package dev.ua.ikeepcalm.wiic.gui.market;

import dev.ua.ikeepcalm.wiic.domain.agora.dealer.model.DealerItem;
import dev.ua.ikeepcalm.wiic.domain.agora.dealer.model.source.DealResult;
import dev.ua.ikeepcalm.wiic.domain.agora.market.service.MarketServices;
import dev.ua.ikeepcalm.wiic.gui.window.Art;
import dev.ua.ikeepcalm.wiic.gui.window.Dialog;
import dev.ua.ikeepcalm.wiic.gui.window.Menu;
import dev.ua.ikeepcalm.wiic.utils.GuiUtil;
import lombok.RequiredArgsConstructor;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The Curio Dealer's price list and the question before a deal, drawn by {@link DealerArt} and {@link MarketQuestions#deal}. */
@RequiredArgsConstructor
public class DealerGUI {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final List<String> OFFER_LORE = List.of("", "<gold>%price%", "<gray>ʟᴇꜰᴛ ɪɴ sᴛᴏᴄᴋ: <white>%stock%");
    private static final List<String> SOLD_OUT_LORE = List.of("", "<gray>sᴏʟᴅ ᴏᴜᴛ");

    private final MarketServices services;

    public void open(Player player) {
        open(player, 0);
    }

    private void open(Player player, int wanted) {
        if (!services.config().dealerEnabled()) {
            player.closeInventory();
            refuse(player, DealResult.CLOSED);
            return;
        }
        Map<DealerItem, Integer> stocks = services.dealer().offers();
        if (stocks.isEmpty()) {
            player.closeInventory();
            player.sendMessage(MM.deserialize(services.config().message("dealer-empty",
                    "<gray>\"Nothing worth your coin today. Come back after the next shipment.\"")));
            return;
        }
        int pages = Math.ceilDiv(stocks.size(), DealerArt.PER_PAGE);
        int page = Math.min(wanted, pages - 1);
        List<DealerItem> items = stocks.keySet().stream().skip((long) page * DealerArt.PER_PAGE).limit(DealerArt.PER_PAGE).toList();
        String next = MarketBrowseGUI.formatRemaining(services.dealer().getNextRollAt() - System.currentTimeMillis());
        int left = services.dealer().purchasesLeft(player.getUniqueId());

        Art art = DealerArt.draw(new DealerArt.State(items.stream()
                .map(item -> new DealerArt.Offer(item.getPrice(), stocks.get(item))).toList(), page, pages, next, left));
        Menu menu = new Menu(player, art, DealerArt.TITLE);
        for (int row = 0; row < items.size(); row++) offer(menu, art, player, page, row, items.get(row), stocks.get(items.get(row)));
        menu.reading(art.slots("shipment"), Menu.tip(Material.CLOCK, "Next shipment in " + next,
                left == Integer.MAX_VALUE ? "Buy as much as you like" : "You may buy <#fff9e6>" + left + "</#fff9e6> more today"));
        if (art.shows("page")) {
            boolean forward = page + 1 < pages;
            menu.button(art.slots("page"), Menu.tip(Material.ARROW, forward ? "More offers" : "The first offers",
                    "Page " + (page + 1) + " of " + pages), () -> {
                menu.finish();
                open(player, forward ? page + 1 : page - 1);
            });
        }
        menu.open();
    }

    private void offer(Menu menu, Art art, Player player, int page, int row, DealerItem item, int stock) {
        ConfigurationSection config = services.config().guiSection("dealer-gui");
        ItemStack icon = icon(item, config, stock > 0 ? "items.offer.lore" : "items.sold-out.lore",
                stock > 0 ? OFFER_LORE : SOLD_OUT_LORE, stock);
        Runnable click = stock > 0 ? () -> confirm(player, item, page) : () -> refuse(player, DealResult.SOLD_OUT);
        // a plain chest shows the goods alone, not a second time in the middle of the row
        if (GuiUtil.textured(player)) menu.button(art.slots(DealerArt.key(row)), MarketMenus.tooltip(icon), click);
        menu.item(DealerArt.goods(row), icon, click);
    }

    private void confirm(Player player, DealerItem item, int page) {
        MarketMenus.withBalance(services, player, balance -> {
            int stock = services.dealer().offers().getOrDefault(item, 0);
            if (stock <= 0) {
                refuse(player, DealResult.SOLD_OUT);
                open(player, page);
                return;
            }
            int left = services.dealer().purchasesLeft(player.getUniqueId());
            Art art = MarketQuestions.deal(item.getPrice(), stock, left, balance);
            Menu menu = new Menu(player, art, "Seal the Deal?");
            menu.onClose(() -> MarketMenus.comeBack(player, () -> open(player, page)));

            ItemStack icon = icon(item, services.config().guiSection("dealer-gui"), "items.offer.lore", OFFER_LORE, stock);
            menu.reading(art.slots("goods"), MarketMenus.tooltip(icon));
            menu.item(Dialog.GOODS, icon, () -> {});
            menu.reading(art.slots("terms"), Menu.tip(Material.GOLD_NUGGET, "The price", "<#fff9e6>" + price(item), DealerArt.today(left)));
            menu.reading(art.slots("purse"), MarketMenus.purse(balance));

            long armAt = System.currentTimeMillis() + services.config().confirmArmMs();
            String no = left <= 0 ? "You have bought enough today" : balance < item.getPrice() ? "Your purse is too light" : null;
            menu.button(art.slots("buy"), MarketMenus.yes("Buy", "For " + price(item), no), () -> {
                if (System.currentTimeMillis() < armAt) return;
                menu.finish();
                buy(player, item, page);
            });
            menu.button(art.slots("cancel"), MarketMenus.cancel("Back to the offers"), () -> {
                menu.finish();
                open(player, page);
            });
            menu.open();
        });
    }

    private void buy(Player player, DealerItem item, int page) {
        // the shelf goes by id: another item could have taken this one's since the price was shown
        if (!services.dealer().offers().containsKey(item)) {
            refuse(player, DealResult.SOLD_OUT);
            open(player, page);
            return;
        }
        Inventory from = MarketMenus.here(player);
        services.dealer().purchase(player, item.getId(), result -> {
            if (result.success()) {
                services.feedback().dealStruck(player);
                tell(player, result);
            } else {
                refuse(player, result);
            }
            if (!MarketMenus.left(player, from)) open(player, page);
        });
    }

    private void refuse(Player player, DealResult result) {
        services.feedback().refused(player);
        tell(player, result);
    }

    private ItemStack icon(DealerItem item, @Nullable ConfigurationSection config, String lorePath,
                           List<String> fallback, int stock) {
        List<String> template = config != null && config.isList(lorePath) ? config.getStringList(lorePath) : fallback;
        ItemStack icon = item.item();
        String price = price(item);
        icon.editMeta(meta -> {
            List<Component> lore = new ArrayList<>();
            List<Component> existing = meta.lore();
            if (existing != null) lore.addAll(existing);
            for (String line : template) {
                lore.add(MM.deserialize(line.replace("%price%", price).replace("%stock%", String.valueOf(stock)))
                        .decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lore);
        });
        return icon;
    }

    private static String price(DealerItem item) {
        return MarketMenus.price(item.getPrice());
    }

    private void tell(Player player, DealResult result) {
        player.sendMessage(MM.deserialize(services.config().message(result.getMessageKey(), result.getFallback())));
    }
}

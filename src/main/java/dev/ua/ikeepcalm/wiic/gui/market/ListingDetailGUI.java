package dev.ua.ikeepcalm.wiic.gui.market;

import dev.ua.ikeepcalm.wiic.domain.agora.market.service.MarketServices;
import dev.ua.ikeepcalm.wiic.domain.agora.db.ListingDao;
import dev.ua.ikeepcalm.wiic.domain.agora.ledger.model.Listing;
import dev.ua.ikeepcalm.wiic.domain.agora.ledger.model.source.ListingState;
import dev.ua.ikeepcalm.wiic.domain.agora.market.service.MarketPurchaseService;
import dev.ua.ikeepcalm.wiic.gui.window.Art;
import dev.ua.ikeepcalm.wiic.gui.window.Dialog;
import dev.ua.ikeepcalm.wiic.gui.window.Menu;
import dev.ua.ikeepcalm.wiic.utils.CoinUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One offer and the question whether to buy it — the only screen that calls
 * {@link MarketPurchaseService#purchase}. Re-reads the listing from the DB on
 * open so the picture is never stale. {@link MarketQuestions#offer} draws it
 * (docs/windows.md).
 */
public class ListingDetailGUI {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private final MarketServices services;
    private final Runnable onBack;

    public ListingDetailGUI(MarketServices services, Runnable onBack) {
        this.services = services;
        this.onBack = onBack;
    }

    public void open(Player player, UUID listingId) {
        MarketMenus.withBalance(services, player, balance -> {
            Inventory from = MarketMenus.here(player);
            services.db().submitThenMain(conn -> ListingDao.findById(conn, listingId), listing -> {
                if (MarketMenus.left(player, from)) return;
                if (listing == null || listing.state() != ListingState.ACTIVE) {
                    Menu.refuse(player, services.config().message("listing-gone",
                            "<red>That offer is no longer on the table."));
                    onBack.run();
                    return;
                }
                render(player, listing, balance);
            }, error -> {
                if (!MarketMenus.left(player, from)) MarketMenus.disarray(services, player);
            });
        });
    }

    private void render(Player player, Listing listing, long balance) {
        boolean own = listing.sellerUuid().equals(player.getUniqueId());
        boolean couriered = services.courier() != null && services.courier().hasContract(player.getUniqueId());
        String expires = MarketBrowseGUI.formatRemaining(listing.expiresAt() - System.currentTimeMillis());
        String price = MarketMenus.price(listing.price());

        Art art = MarketQuestions.offer(listing.price(), listing.amount(), expires, own, couriered, balance);
        Menu menu = new Menu(player, art, "Inspect Offer");
        menu.onClose(() -> MarketMenus.comeBack(player, onBack));

        ItemStack goods = buildPreview(listing, player);
        menu.reading(art.slots("goods"), MarketMenus.tooltip(goods));
        menu.item(Dialog.GOODS, goods, () -> {});
        menu.reading(art.slots("terms"), Menu.tip(Material.GOLD_NUGGET, "The price", "<#fff9e6>" + price,
                MarketBrowseGUI.sellerLabel(services.config(), listing, player), "The offer ends in " + expires));
        menu.reading(art.slots("purse"), MarketMenus.purse(balance, couriered ? "Your courier brings what you buy"
                : "What you buy waits in your stash at the Ledger Keeper"));

        long armAt = System.currentTimeMillis() + services.config().confirmArmMs();
        String no = own ? "This is your own offer" : balance < listing.price() ? "Your purse is too light" : null;
        menu.button(art.slots("buy"), MarketMenus.yes("Buy", "For " + price, no), () -> {
            if (System.currentTimeMillis() < armAt) return;
            menu.finish();
            Inventory from = MarketMenus.here(player);
            services.purchases().purchase(player, listing.id(), listing.price(), outcome -> {
                handleOutcome(player, outcome);
                if (!MarketMenus.left(player, from)) onBack.run();
            });
        });
        menu.button(art.slots("cancel"), MarketMenus.cancel("Back to the shelves"), () -> {
            menu.finish();
            onBack.run();
        });
        menu.open();
    }

    private ItemStack buildPreview(Listing listing, Player viewer) {
        ItemStack preview;
        try {
            preview = ItemStack.deserializeBytes(listing.itemBytes());
        } catch (Exception e) {
            preview = new ItemStack(listing.material(), Math.max(1, listing.amount()));
        }
        String price = MarketBrowseGUI.plain(CoinUtil.getFormattedPrice(MarketBrowseGUI.clampToInt(listing.price())));
        String expires = MarketBrowseGUI.formatRemaining(listing.expiresAt() - System.currentTimeMillis());
        preview.editMeta(meta -> {
            List<Component> lore = new ArrayList<>();
            List<Component> existing = meta.lore();
            if (existing != null) lore.addAll(existing);
            lore.add(Component.empty());
            lore.add(line("<gray>──────────────"));
            lore.add(line("<gold>" + price));
            lore.add(line(MarketBrowseGUI.sellerLabel(services.config(), listing, viewer)));
            lore.add(line("<gray>ᴇxᴘɪʀᴇs ɪɴ " + expires));
            // Tells the buyer up front where the goods will land — stash or courier.
            if (services.courier() != null && services.courier().hasContract(viewer.getUniqueId())) {
                lore.add(line(services.config().message("detail-courier-line",
                        "<dark_purple>ʏᴏᴜʀ ᴄᴏᴜʀɪᴇʀ ᴡɪʟʟ ʙʀɪɴɢ ɪᴛ")));
            }
            meta.lore(lore);
        });
        return preview;
    }

    private static Component line(String miniMessage) {
        return MM.deserialize(miniMessage).decoration(TextDecoration.ITALIC, false);
    }

    private void handleOutcome(Player player, MarketPurchaseService.Outcome outcome) {
        var config = services.config();
        if (outcome.result() == MarketPurchaseService.Result.SUCCESS) {
            services.feedback().dealStruck(player);
        } else {
            services.feedback().refused(player);
        }
        switch (outcome.result()) {
            case SUCCESS -> player.sendMessage(MM.deserialize(
                    config.message(outcome.couriered() ? "purchase-success-courier" : "purchase-success",
                                    outcome.couriered()
                                            ? "<green>Deal struck. Your courier is already on its way with the goods."
                                            : "<green>Deal struck. The goods await you in your market stash — see the Ledger Keeper.")
                            .replace("%price%", MarketBrowseGUI.plain(
                                    CoinUtil.getFormattedPrice(MarketBrowseGUI.clampToInt(outcome.price()))))));
            case ALREADY_IN_PROGRESS -> player.sendMessage(MM.deserialize(config.message("in-progress",
                    "<red>Finish your current dealing first.")));
            case NO_LONGER_AVAILABLE -> player.sendMessage(MM.deserialize(config.message("listing-gone",
                    "<red>That offer is no longer on the table.")));
            case PRICE_CHANGED -> player.sendMessage(MM.deserialize(config.message("price-changed",
                    "<red>The terms shifted while you hesitated — look again.")));
            case SELF_PURCHASE -> player.sendMessage(MM.deserialize(config.message("self-purchase",
                    "<red>Buying your own goods? The fence raises an eyebrow.")));
            case INSUFFICIENT_FUNDS -> player.sendMessage(MM.deserialize(config.message("insufficient-funds",
                    "<red>Your purse is too light for this.")));
            case ERROR -> player.sendMessage(MM.deserialize(config.message("market-error",
                    "<red>The market ledgers are in disarray. Try again later.")));
        }
    }
}

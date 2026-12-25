package dev.ua.ikeepcalm.wiic.gui.market;

import dev.ua.ikeepcalm.wiic.config.MarketConfig;
import dev.ua.ikeepcalm.wiic.domain.agora.market.service.MarketServices;
import dev.ua.ikeepcalm.wiic.domain.agora.db.ListingDao;
import dev.ua.ikeepcalm.wiic.domain.agora.ledger.model.Listing;
import dev.ua.ikeepcalm.wiic.domain.agora.utils.coi.ItemInspector;
import dev.ua.ikeepcalm.wiic.gui.window.Art;
import dev.ua.ikeepcalm.wiic.gui.window.Menu;
import dev.ua.ikeepcalm.wiic.utils.CoinUtil;
import dev.ua.ikeepcalm.wiic.utils.GuiUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;
import xyz.xenondevs.invui.gui.Gui;
import xyz.xenondevs.invui.item.Item;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The bazaar's main browse screen (Clerk NPC): paginated ACTIVE listings with
 * category tabs (config categories + implicit "beyonder"), newest/cheapest sort,
 * and an anvil name search. Data loads on the DB thread; {@link BrowseArt} draws the
 * page on the main thread when it arrives (docs/windows.md). A category needs a painted
 * tab to have one: what {@link BrowseArt#TABS} does not name shows under "All goods".
 *
 * <p>Configured via {@code browse-gui} in {@code market.yml}: {@code search-title},
 * {@code items.listing.lore} (appended to every listing icon, placeholders
 * {@code %price% %seller% %expires%}), and per-category {@code icon} materials under
 * {@code categories.<id>} in the classifier section, for the plain window.
 */
public class MarketBrowseGUI {

    /** Immutable browse filter; also used by the Informant and plot vendors. */
    public record Filter(@Nullable String category, @Nullable String pathway,
                         @Nullable Integer sequence, @Nullable String plotId, @Nullable String query,
                         boolean coiUnaligned) {
        public static Filter all() {
            return new Filter(null, null, null, null, null, false);
        }

        public static Filter category(String category) {
            return new Filter(category, null, null, null, null, false);
        }

        public static Filter pathway(String pathway, @Nullable Integer sequence) {
            return new Filter(null, pathway, sequence, null, null, false);
        }

        public static Filter plot(String plotId) {
            return new Filter(null, null, null, plotId, null, false);
        }

        public static Filter search(String query) {
            return new Filter(null, null, null, null, query, false);
        }

        /** Beyonder goods CoI gives no pathway — ingredients. */
        public static Filter ingredients() {
            return new Filter(null, null, null, null, null, true);
        }
    }

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final int PAGE_SIZE = BrowseArt.PER_PAGE;

    private final MarketServices services;
    private final @Nullable Runnable onBack;

    public MarketBrowseGUI(MarketServices services, @Nullable Runnable onBack) {
        this.services = services;
        this.onBack = onBack;
    }

    public void open(Player player) {
        open(player, Filter.all(), ListingDao.Sort.NEWEST, 0);
    }

    public void open(Player player, Filter filter, ListingDao.Sort sort, int page) {
        Inventory from = MarketMenus.here(player);
        int skipped = page * PAGE_SIZE;
        int until = skipped + PAGE_SIZE + 1;
        services.db().submitThenMain(conn -> {
            if (filter.query() != null) {
                return after(skipped, ListingDao.search(conn, filter.query(), until));
            }
            if (filter.pathway() != null) {
                return after(skipped, ListingDao.searchByPathway(conn, filter.pathway(), filter.sequence(), until));
            }
            if (filter.coiUnaligned()) {
                return after(skipped, ListingDao.searchUnalignedCoi(conn, until));
            }
            return ListingDao.browse(conn, filter.category(), null, filter.plotId(), sort, PAGE_SIZE + 1, skipped);
        }, listings -> {
            if (!MarketMenus.left(player, from)) render(player, filter, sort, page, listings);
        }, error -> {
            if (!MarketMenus.left(player, from)) MarketMenus.disarray(services, player);
        });
    }

    private static List<Listing> after(int skipped, List<Listing> listings) {
        return listings.subList(Math.min(skipped, listings.size()), listings.size());
    }

    private void render(Player player, Filter filter, ListingDao.Sort sort, int page, List<Listing> fetched) {
        boolean hasNext = fetched.size() > PAGE_SIZE;
        List<Listing> listings = hasNext ? fetched.subList(0, PAGE_SIZE) : fetched;
        boolean cheapest = sort == ListingDao.Sort.CHEAPEST;
        String open = openTab(filter);

        Art art = BrowseArt.draw(new BrowseArt.State(open, listings.size(), cheapest, onBack != null, page > 0, hasNext));
        Menu menu = new Menu(player, art, BrowseArt.TITLE);
        for (String tab : BrowseArt.TABS) {
            Filter goods = tab.equals(BrowseArt.ALL) ? Filter.all() : Filter.category(tab);
            menu.button(art.slots(tab), tabTip(tab, tab.equals(open)), () -> open(player, goods, sort, 0));
        }

        ConfigurationSection config = services.config().guiSection("browse-gui");
        List<String> loreTemplate = config != null ? config.getStringList("items.listing.lore") : List.of();
        int slot = BrowseArt.FIRST_OFFER;
        for (Listing listing : listings) {
            menu.item(slot++, buildListingIcon(listing, loreTemplate, player), () ->
                    new ListingDetailGUI(services, () -> open(player, filter, sort, page)).open(player, listing.id()));
        }
        if (listings.isEmpty()) {
            menu.reading(art.slots("empty"), Menu.tip(Material.GLASS_BOTTLE, "No offers here", "Look under another tab, or come back later"));
        }

        if (onBack != null) menu.button(art.slots("back"), Menu.tip(Material.ARROW, "Back"), onBack);
        menu.button(art.slots("search"), Menu.tip(Material.COMPASS, "Search", "Find an offer by its name"),
                () -> openSearch(player, filter, sort));
        menu.button(art.slots("sort"), Menu.tip(Material.HOPPER, cheapest ? "Cheapest first" : "Newest first",
                cheapest ? "Click for the newest first" : "Click for the cheapest first"),
                () -> open(player, filter, cheapest ? ListingDao.Sort.NEWEST : ListingDao.Sort.CHEAPEST, 0));
        if (art.shows("previous")) {
            turn(menu, art, "previous", "Previous page", page, page > 0, "This is the first page.",
                    () -> open(player, filter, sort, page - 1));
            turn(menu, art, "next", "Next page", page, hasNext, "This is the last page.",
                    () -> open(player, filter, sort, page + 1));
        }
        menu.open();
    }

    private static void turn(Menu menu, Art art, String key, String name, int page, boolean there, String end, Runnable click) {
        ItemStack tip = Menu.tip(there ? Material.ARROW : Material.GRAY_DYE, name, "You are on page " + (page + 1));
        if (there) menu.button(art.slots(key), tip, click);
        else menu.locked(art.slots(key), tip, end);
    }

    /** The tab whose goods {@code filter} shows, or null for a search, a pathway or a stall. */
    private static @Nullable String openTab(Filter filter) {
        if (filter.query() != null || filter.pathway() != null || filter.plotId() != null || filter.coiUnaligned()) return null;
        return filter.category() == null ? BrowseArt.ALL : filter.category();
    }

    private ItemStack tabTip(String tab, boolean open) {
        ConfigurationSection categories = services.config().categories();
        Material icon = switch (tab) {
            case BrowseArt.ALL -> Material.CHEST;
            case ItemInspector.CATEGORY_BEYONDER -> Material.ENCHANTED_BOOK;
            default -> materialOr(categories != null ? categories.getString(tab + ".icon") : null, Material.BOOK);
        };
        String name = switch (tab) {
            case BrowseArt.ALL -> "All goods";
            case ItemInspector.CATEGORY_BEYONDER -> "Beyonder goods";
            default -> GuiUtil.prettify(tab);
        };
        return Menu.tip(icon, name, open ? "You are looking at these" : "Click to look at these");
    }

    private void openSearch(Player player, Filter filter, ListingDao.Sort sort) {
        String[] latest = {""};
        boolean[] navigated = {false};
        long opened = System.nanoTime();
        Gui upperGui = Gui.builder()
                .setStructure("i # r")
                .addIngredient('i', Item.builder().setItemProvider(new ItemStack(Material.PAPER)).build())
                .addIngredient('#', GuiUtil.emptyPane(Material.GRAY_STAINED_GLASS_PANE))
                .addIngredient('r', Item.builder().setItemProvider(new ItemStack(Material.COMPASS))
                        .addClickHandler(_ -> {
                            if (!Menu.settled(opened)) return;
                            if (latest[0].isBlank()) {
                                Menu.refuse(player, "Type a name first.");
                                return;
                            }
                            Menu.click(player);
                            navigated[0] = true;
                            open(player, Filter.search(latest[0].trim()), sort, 0);
                        })
                        .build())
                .build();

        ConfigurationSection config = services.config().guiSection("browse-gui");
        String titleStr = config != null ? config.getString("search-title", "Search the bazaar") : "Search the bazaar";
        xyz.xenondevs.invui.window.AnvilWindow.builder()
                .setViewer(player)
                .setUpperGui(upperGui)
                .setTitle(MM.deserialize(titleStr))
                .setTextFieldAlwaysEnabled(true)
                .setResultAlwaysValid(true)
                .addRenameHandler(text -> latest[0] = text)
                .addCloseHandler(_ -> {
                    if (!navigated[0]) MarketMenus.comeBack(player, () -> open(player, filter, sort, 0));
                })
                .build()
                .open();
    }

    private ItemStack buildListingIcon(Listing listing, List<String> loreTemplate, Player viewer) {
        ItemStack restored = restoreItem(listing);
        boolean snapshotOnly = restored == null;
        ItemStack display = snapshotOnly
                ? new ItemStack(listing.material(),
                        Math.clamp(listing.amount(), 1, listing.material().getMaxStackSize()))
                : restored;
        if (!snapshotOnly) {
            display.setAmount(Math.clamp(listing.amount(), 1, display.getMaxStackSize()));
        }

        String price = plain(CoinUtil.getFormattedPrice(clampToInt(listing.price())));
        String expires = formatRemaining(listing.expiresAt() - System.currentTimeMillis());
        display.editMeta(meta -> {
            // The restored item brings its own name, styled the way its own plugin styled
            // it; the snapshot column is plain text and would flatten the colour out of it.
            if (!meta.hasDisplayName() && listing.displayName() != null && !listing.displayName().isEmpty()) {
                meta.displayName(Component.text(listing.displayName()).decoration(TextDecoration.ITALIC, false));
            }
            // Only the fallback icon needs help standing out — a restored item already
            // carries its own model, glint and trim.
            if (snapshotOnly && listing.coiItem()) meta.setEnchantmentGlintOverride(true);

            // Market lines are appended, never substituted: an item's own lore is part of
            // what a buyer is judging, and a beyonder item's lore is most of its identity.
            List<Component> lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<>();
            List<String> template = loreTemplate.isEmpty()
                    ? List.of("", "<gold>%price%", "<gray>ᴇxᴘɪʀᴇs ɪɴ %expires%")
                    : loreTemplate;
            String seller = sellerLabel(services.config(), listing, viewer);
            for (String line : template) {
                String resolved = line.replace("%price%", price)
                        .replace("%seller%", seller)
                        .replace("%expires%", expires);
                lore.add(resolved.isEmpty() ? Component.empty()
                        : MM.deserialize(resolved).decoration(TextDecoration.ITALIC, false));
            }
            if (listing.coiPathway() != null) {
                lore.add(MM.deserialize("<dark_purple>" + GuiUtil.prettify(listing.coiPathway())
                                + (listing.coiSequence() != null ? " <gray>sᴇꞯ " + listing.coiSequence() : ""))
                        .decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lore);
        });
        return display;
    }

    /**
     * The listed item itself, so custom item models, trims and components survive onto
     * the shelf — an icon rebuilt from the snapshot columns renders a beyonder
     * ingredient as the plain material CoI happened to base it on.
     *
     * @return null when the blob is missing or unreadable, leaving the caller to fall
     *         back to the snapshot rather than dropping the listing off the shelf.
     */
    private static @Nullable ItemStack restoreItem(Listing listing) {
        byte[] bytes = listing.itemBytes();
        if (bytes == null || bytes.length == 0) return null;
        try {
            ItemStack restored = ItemStack.deserializeBytes(bytes);
            return restored == null || restored.getType().isAir() ? null : restored;
        } catch (RuntimeException e) {
            // Written by an older server, or corrupt. The snapshot still describes it.
            return null;
        }
    }

    // -------------------------------------------------------------------------
    // Shared small helpers for the market GUI family
    // -------------------------------------------------------------------------

    /**
     * What a listing says about who is selling it: nothing that identifies them.
     *
     * <p>The market's whole proposition is that buyer and seller never learn each other's
     * names, and the 8% cut is what it charges for standing between them. Printing the
     * seller on the shelf sells that position away — the pair can read the label, meet in
     * the overworld and trade the same goods for nothing. So the name never reaches a
     * viewer who isn't the seller.
     *
     * <p>{@code %seller%} stays substituted rather than dropped, because market.yml files
     * already deployed have it in their lore, and an unsubstituted placeholder would print
     * itself verbatim. Owners see their own listings marked, which is not a leak — they
     * already know — and saves them clicking into their own goods.
     */
    static String sellerLabel(MarketConfig config, Listing listing, Player viewer) {
        return listing.sellerUuid().equals(viewer.getUniqueId())
                ? config.message("listing-seller-self", "<gray>ʏᴏᴜʀ ᴏᴡɴ ᴏꜰꜰᴇʀ")
                : config.message("listing-seller-anonymous", "<gray>sᴏᴍᴇᴏɴᴇ");
    }

    public static Item configButton(@Nullable ConfigurationSection config, String path, Player player,
                                    Material fallback, String fallbackName, Runnable onClick) {
        ItemStack item = configItem(config, path, player, fallback, fallbackName, Map.of());
        return Item.builder().setItemProvider(item).addClickHandler(_ -> onClick.run()).build();
    }

    public static ItemStack configItem(@Nullable ConfigurationSection config, String path, Player player,
                                       Material fallback, String fallbackName, Map<String, String> extras) {
        ConfigurationSection section = config != null ? config.getConfigurationSection(path) : null;
        if (section != null) return GuiUtil.createConfigItem(section, player, extras);
        String name = fallbackName;
        for (var entry : extras.entrySet()) name = name.replace(entry.getKey(), entry.getValue());
        ItemStack item = plainItem(fallback, name);
        GuiUtil.styleButton(item, path.substring(path.lastIndexOf('.') + 1));
        return item;
    }

    static ItemStack plainItem(Material material, String miniMessageName) {
        ItemStack item = new ItemStack(material);
        item.editMeta(meta -> meta.displayName(MM.deserialize(miniMessageName)
                .decoration(TextDecoration.ITALIC, false)));
        return item;
    }

    static Material materialOr(@Nullable String name, Material fallback) {
        if (name == null) return fallback;
        Material material = Material.matchMaterial(name);
        return material != null ? material : fallback;
    }

    public static String formatRemaining(long millis) {
        if (millis <= 0) return "0m";
        Duration duration = Duration.ofMillis(millis);
        long hours = duration.toHours();
        if (hours >= 24) return (hours / 24) + "d " + (hours % 24) + "h";
        if (hours > 0) return hours + "h " + duration.toMinutesPart() + "m";
        return Math.max(1, duration.toMinutes()) + "m";
    }

    public static int clampToInt(long value) {
        return Math.clamp(value, 0, Integer.MAX_VALUE);
    }

    public static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }
}

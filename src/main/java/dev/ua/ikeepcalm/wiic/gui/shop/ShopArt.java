package dev.ua.ikeepcalm.wiic.gui.shop;

import dev.ua.ikeepcalm.wiic.gui.window.Art;
import dev.ua.ikeepcalm.wiic.gui.window.Dialog;
import dev.ua.ikeepcalm.wiic.gui.window.Dialog.Term;

import java.util.ArrayList;
import java.util.List;

/** The pictures of the Builders' Market: its categories, the families of one, the blocks of a family, the quantity,
 * the question to pay. */
class ShopArt {

    static final String TITLE = "Builders' Market";
    static final String[] CARDS = {"wood", "stone", "color", "nature", "nether_end", "decoration", "misc", "search"};
    static final int[] STEPS = {1, 8, 64};
    static final int[] PRESETS = {1, 16, 64, 320, 640};
    static final int SHELF = 9;
    static final int PAGE = 2 * SHELF;
    static final int MOST_FAMILIES = 3 * SHELF;

    private static final int[] CARD_COLUMNS = {0, 2, 5, 7};
    private static final int TITLE_ROOM = 166;

    static Art categories(long balance, String index) {
        Art art = new Art("shop", "bronze_6");
        for (int i = 0; i < CARDS.length; i++) {
            art.cover(CARDS[i], CARDS[i], 8 + 18 * CARD_COLUMNS[i % 4], 18 + 36 * (i / 4));
        }
        long shown = fit(balance, 80);
        art.cover("purse", "purse", 8, 90).put("wallet", 45, 93)
                .price(shown, 7 + (90 - Art.priceWidth(shown)) / 2, 112, Art.CREAM);
        art.cover("index", "index", 98, 90).centred(index, 124, 112, Art.CREAM);
        return art.cover("close", "close", 152, 90).title(TITLE);
    }

    static Art families(String category, int families, long balance) {
        int trays = shelves(families);
        Art art = new Art("family", "bronze_" + (trays + 1)).put("tray_" + trays, 6, 17);
        for (int slot : spread(families, 1)) art.item(slot);
        int y = 18 + 18 * trays;
        art.cover("back", "back", 8, y).cover("purse", "purse", 44, y);
        purse(art, balance, 43, 126, y + 2, y + 5);
        return art.title("Market » " + category);
    }

    /** {@code prices} are the coppets for one of each block on this page; pages count from 0. */
    static Art goods(String title, long[] prices, int page, int pages, long balance) {
        int shelves = shelves(prices.length);
        Art art = new Art("goods", "bronze_" + (2 * shelves + 2));
        for (int i = 0; i < shelves; i++) art.put("shelf", 6, 17 + 36 * i);
        int[] slots = spread(prices.length, 2);
        for (int i = 0; i < prices.length; i++) {
            String price = prices[i] < 1000 ? String.valueOf(prices[i]) : prices[i] / 1000 + "k";
            art.item(slots[i]).plain(price, 16 + 18 * (slots[i] % 9) - Art.visible(price) / 2, 42 + 36 * (slots[i] / 18), Art.CREAM);
        }

        int y = 18 + 36 * shelves;
        boolean paged = pages > 1;
        int x = paged ? 25 : 43, width = paged ? 108 : 126;
        art.cover("back", paged ? "back_narrow" : "back_wide", 8, y);
        art.cover("purse", paged ? "purse_narrow" : "purse_wide", x + 1, y);
        purse(art, balance, x, width, y + 4, y + 6);
        String number = page + 1 + " / " + pages;
        int unit = 11 + Art.visible("each");
        int left = x + (width - unit - (paged ? 8 + Art.visible(number) : 0)) / 2;
        art.put("coppet", left, y + 21).text("each", left + 11, y + 22, Art.CREAM);
        if (paged) {
            art.text(number, left + unit + 8, y + 22, Art.CREAM);
            art.cover("previous", page > 0 ? "previous" : "previous_off", 134, y);
            art.cover("next", page < pages - 1 ? "next" : "next_off", 152, y);
        }
        return art.title(title);
    }

    static String searchTitle(String query) {
        return "Market » \"" + Art.cut(query, TITLE_ROOM - Art.width("Market » \"\"")) + "\"";
    }

    static Art quantity(int amount, int max, long each, long balance) {
        Art art = new Art("quantity", "bronze_6");
        for (int i = 0; i < STEPS.length; i++) {
            int y = 18 + 18 * i;
            art.cover("minus_" + STEPS[i], "minus_" + STEPS[i] + (amount > 1 ? "" : "_off"), 8, y);
            art.cover("plus_" + STEPS[i], "plus_" + STEPS[i] + (amount < max ? "" : "_off"), 117, y);
        }
        art.put("pick", 60, 18).area("pick", 3, 0, 3, 3).item(4).big(String.valueOf(amount), 88, 36, Art.CREAM);
        long shown = fit(each, 48);
        int unit = Art.priceWidth(shown, 3) + 3 + Art.visible("each");
        boolean named = unit <= 48;
        int x = 88 - (named ? unit : Art.priceWidth(shown, 3)) / 2;
        art.price(shown, x, 59, Art.CREAM, 3);
        if (named) art.text("each", x + unit - Art.visible("each"), 59, Art.CREAM);

        for (int i = 0; i < PRESETS.length; i++) {
            String key = "preset_" + PRESETS[i];
            art.cover(key, key + (PRESETS[i] == amount ? "_held" : ""), 8 + 54 * (i % 3), 72 + 18 * (i / 3));
        }
        art.cover("type", "type", 116, 90).cover("back", "back", 8, 108);
        total(art, amount * each, balance);
        return art.cover("continue", "continue", 116, 108).title("Quantity");
    }

    /** What the player pays is never rounded: the tag makes room for a long number. */
    private static void total(Art art, long total, long balance) {
        boolean poor = total > balance;
        art.cover("total", poor ? "total_poor" : "total", 25, 108);
        int gap = 15 + Art.priceWidth(total, 3) <= 82 ? 3 : 2;
        int price = Art.priceWidth(total, gap);
        int tag = 15 + price <= 84 ? 15 : 0;
        int x = 25 + (90 - tag - price) / 2;
        if (tag > 0) art.put("tag", x, 111);
        art.price(total, x + tag, 113, poor ? Art.BAD : Art.CREAM, gap);
    }

    /** @param shards the price in Energy Shards, below 0 for a block they cannot buy */
    static Art confirm(int amount, long total, long balance, long shards, int carried) {
        boolean poor = total > balance;
        Term coins = Term.price(total, poor ? Art.BAD : Art.CREAM);
        Dialog dialog = new Dialog("x " + amount, true);
        if (shards < 0) {
            return dialog.terms(coins).purse(fit(balance, 131), null, null).buttons(poor ? "pay_off" : "pay", "cancel").title("Confirm Purchase");
        }
        String note = String.valueOf(carried);
        boolean shardless = shards > carried;
        return dialog.terms(coins, Term.words("shard", String.valueOf(shards), shardless ? Art.BAD : Art.CREAM))
                .purse(fit(balance, 110 - Art.visible(note)), "shard", note)
                .buttons(poor ? "coins_off" : "coins", shardless ? "shards_off" : "shards", "cancel").title("Confirm Purchase");
    }

    private static void purse(Art art, long balance, int x, int width, int walletY, int y) {
        long shown = fit(balance, width - 26);
        int left = x + (width - 16 - Art.priceWidth(shown)) / 2;
        art.put("wallet", left, walletY).price(shown, left + 16, y, Art.CREAM);
    }

    /** A balance too long for its place loses its smallest coins; the tooltip has all of it. */
    static long fit(long coppets, int room) {
        if (Art.priceWidth(coppets) > room && coppets > 64) coppets -= coppets % 64;
        if (Art.priceWidth(coppets) > room && coppets > 4096) coppets -= coppets % 4096;
        return coppets;
    }

    private static int shelves(int count) {
        return Math.max(1, Math.ceilDiv(count, SHELF));
    }

    /** The slots of {@code count} items on as few shelves as hold them, split evenly and centred, a shelf every {@code step} rows. */
    static int[] spread(int count, int step) {
        int shelves = shelves(count);
        List<Integer> slots = new ArrayList<>();
        for (int shelf = 0; shelf < shelves; shelf++) {
            int items = count / shelves + (shelf < count % shelves ? 1 : 0);
            for (int i = 0; i < items; i++) {
                int column = 4 + i - items / 2;
                if (items % 2 == 0 && column >= 4) column++;
                slots.add(9 * step * shelf + column);
            }
        }
        return slots.stream().mapToInt(Integer::intValue).toArray();
    }
}

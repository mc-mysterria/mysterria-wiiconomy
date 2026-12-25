package dev.ua.ikeepcalm.wiic.gui.market;

import dev.ua.ikeepcalm.wiic.gui.window.Art;
import lombok.AllArgsConstructor;

import java.util.List;

/** The picture of the Curio Dealer's price list: a button per offer, five to a page, the next shipment below. */
class DealerArt {

    static final String TITLE = "The Curio Dealer";
    static final int PER_PAGE = 5;

    @AllArgsConstructor
    static class Offer {
        final long price;
        final int stock;
    }

    /** The offers of one page; {@code left} is {@link Integer#MAX_VALUE} without a daily limit. */
    @AllArgsConstructor
    static class State {
        final List<Offer> offers;
        final int page;
        final int pages;
        final String next;
        final int left;
    }

    static Art draw(State state) {
        int count = state.offers.size();
        Art art = new Art("dealer", "bronze_" + (count + 1));
        for (int i = 0; i < count; i++) offer(art, i, state.offers.get(i));
        shipment(art, state, 17 + 18 * count);
        return art.title(TITLE);
    }

    static String key(int row) {
        return "offer " + row;
    }

    /** The slot of the goods in the button of {@code row}. */
    static int goods(int row) {
        return 9 * row + 1;
    }

    static String today(int left) {
        return left == Integer.MAX_VALUE ? "No daily limit" : left + " more today";
    }

    private static void offer(Art art, int row, Offer offer) {
        boolean sold = offer.stock <= 0;
        int y = 23 + 18 * row;
        art.cover(key(row), sold ? "offer_off" : "offer", 8, y - 5).item(goods(row));
        art.price(offer.price, 52, y, sold ? Art.DIM : Art.CREAM);
        String words = sold ? "Sold out" : offer.stock + " left";
        if (Art.visible(words) > 104 - Art.priceWidth(offer.price)) words = sold ? "Gone" : "x" + offer.stock;
        art.text(words, 160 - Art.visible(words), y, sold ? Art.BAD : Art.CREAM);
    }

    /** More than one page leaves its last column to the arrow, so the clock says what "New in" says else. */
    private static void shipment(Art art, State state, int top) {
        boolean paged = state.pages > 1;
        art.cover("shipment", paged ? "shipment_short" : "shipment", 8, top + 1);
        String today = today(state.left);
        int y = top + 5, right = (paged ? 146 : 164) - Art.visible(today), end;
        if (paged) {
            art.put("clock", 11, top + 2).text(state.next, 27, y, Art.CREAM);
            end = 27 + Art.visible(state.next);
            art.cover("page", state.page + 1 < state.pages ? "right" : "left", 152, top + 1);
        } else {
            String words = "New in " + state.next;
            art.text(words, 12, y, Art.CREAM);
            end = 12 + Art.visible(words);
        }
        art.text(today, right, y, state.left > 0 ? Art.CREAM : Art.BAD);
        art.put("divider", (end + right) / 2, top + 3);
    }
}

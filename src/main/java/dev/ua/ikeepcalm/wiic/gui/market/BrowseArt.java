package dev.ua.ikeepcalm.wiic.gui.market;

import dev.ua.ikeepcalm.wiic.gui.window.Art;
import lombok.AllArgsConstructor;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** The picture of the Underground Market's shelves: the tabs, up to four rows of offers, the buttons below. */
class BrowseArt {

    static final String TITLE = "Underground Market";
    static final String ALL = "all";
    /** Slot 0, then slots 2 to 8. */
    static final List<String> TABS = List.of(ALL, "weapons", "tools", "armor", "consumables", "blocks", "misc", "beyonder");
    static final int PER_ROW = 9;
    static final int PER_PAGE = 36;
    static final int FIRST_OFFER = 9;

    /** {@code tab} is null when a search or a pathway shows. */
    @AllArgsConstructor
    static class State {
        final @Nullable String tab;
        final int offers;
        final boolean cheapest;
        final boolean back;
        final boolean previous;
        final boolean next;
    }

    static Art draw(State state) {
        int rows = Math.max(1, Math.ceilDiv(state.offers, PER_ROW));
        Art art = new Art("browse", "bronze_" + (rows + 2));
        for (int i = 0; i < TABS.size(); i++) {
            String tab = TABS.get(i);
            art.cover(tab, "tab_" + tab + (tab.equals(state.tab) ? "_open" : ""), 7 + 18 * (i == 0 ? 0 : i + 1), 17);
        }
        if (state.offers == 0) art.cover("empty", "empty", 6, 35);
        else art.put("shelf_" + rows, 6, 35);
        for (int i = 0; i < state.offers; i++) art.item(FIRST_OFFER + i);
        buttons(art, state, 36 + 18 * rows);
        return art.title(TITLE);
    }

    private static void buttons(Art art, State state, int y) {
        boolean paged = state.previous || state.next;
        int column = 0;
        if (state.back) {
            art.cover("back", "back", 8, y);
            column = 2;
        }
        int search = state.back ? (paged ? 2 : 4) : (paged ? 4 : 5);
        int sort = (paged ? 7 : 9) - column - search;
        art.cover("search", "search_" + width(search), x(column), y);
        art.cover("sort", "sort_" + (state.cheapest ? "cheapest_" : "newest_") + width(sort), x(column + search), y);
        if (paged) {
            art.cover("previous", state.previous ? "left" : "left_off", x(7), y);
            art.cover("next", state.next ? "right" : "right_off", x(8), y);
        }
    }

    private static int width(int columns) {
        return 18 * columns - 2;
    }

    private static int x(int column) {
        return 8 + 18 * column;
    }
}

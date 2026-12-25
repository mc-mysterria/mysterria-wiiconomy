package dev.ua.ikeepcalm.wiic.gui;

import dev.ua.ikeepcalm.wiic.gui.window.Art;
import lombok.AllArgsConstructor;

import java.util.Arrays;
import java.util.Locale;

/** The picture of the vault: a card per coin, the bag's coins and sellables on trays of seven, the total below. */
class VaultArt {

    static final String TITLE = "Your Vault";
    static final String[] METALS = {"verldor", "lick", "coppet"};

    private static final int PER_ROW = 7;
    private static final int MOST = 14;

    enum Coins {ON, HELD, OFF}

    /** {@code wallet} holds the counts of {@link #METALS}; coins and sellables are how many stacks the bag has. */
    @AllArgsConstructor
    static class State {
        final String theme;
        final long[] wallet;
        final int coinStacks;
        final int sellStacks;
        final Coins coins;
    }

    final Art art;
    /** The slot of every coin stack and sellable that shows, in the order of the bag. */
    final int[] coinSlots;
    final int[] sellSlots;
    final long total;
    private final State state;

    VaultArt(State state) {
        this.state = state;
        this.total = state.wallet[0] * 4096 + state.wallet[1] * 64 + state.wallet[2];
        int coinRows = Math.ceilDiv(Math.min(state.coinStacks, MOST), PER_ROW);
        int sellRows = Math.min(Math.ceilDiv(Math.min(state.sellStacks, MOST), PER_ROW), 3 - coinRows);
        boolean empty = coinRows + sellRows == 0;
        int last = 2 + coinRows + sellRows + (empty ? 1 : 0);
        this.art = new Art("vault", state.theme + "_" + (last + 1));

        for (int i = 0; i < METALS.length; i++) card(i);
        coinSlots = tray("put_in", 2, coinRows, state.coinStacks);
        if (coinRows > 0) {
            art.put(state.coins == Coins.OFF ? "put_in_locked" : "put_in", state.coins == Coins.OFF ? 8 : 9, 54);
        }
        sellSlots = tray("sell", 2 + coinRows, sellRows, state.sellStacks);
        if (sellRows > 0) art.put("scales", 9, top(2 + coinRows) + 4);
        if (empty) art.cover("empty", "empty_" + state.theme, 8, 54);
        lastRow(last, coinRows > 0 && state.coins == Coins.ON);
        art.title(TITLE);
    }

    private void card(int i) {
        String metal = METALS[i];
        long count = state.wallet[i];
        String shown = count < 100_000 ? String.valueOf(count) : count / 1000 + "k";
        int x = 8 + 54 * i;
        if (count > 0 && state.coins == Coins.ON) {
            art.cover(metal, "card_" + state.theme, x, 18);
            int left = x + (52 - 18 - Art.visible(shown)) / 2;
            art.put(metal + "_big", left, 22).text(shown, left + 18, 26, Art.CREAM);
            return;
        }
        art.cover(metal, "card_off_" + state.theme, x, 18);
        art.put(count > 0 ? metal + "_big" : "none_" + metal + "_" + state.theme, x + 18, 22);
        art.centred(shown, x + 26, 41, count > 0 ? Art.CREAM : Art.DIM);
        if (count > 0) art.put("padlock", x + 36, 22);
    }

    /** What does not fit is counted at the right end; "+10" and more take the place of one item. */
    private int[] tray(String key, int row, int rows, int stacks) {
        if (rows == 0) return new int[0];
        art.put("tray_" + rows + "_" + state.theme, 6, top(row)).area(key, 0, row, 1, rows);
        int shown = Math.min(stacks, PER_ROW * rows);
        int more = stacks - shown;
        if (more >= 10) {
            shown--;
            more++;
        }
        if (more > 0) {
            boolean wide = more >= 10;
            art.centred("+" + more, wide ? 151 : 160, top(row + rows - 1) + 6, Art.DIM);
            art.area(key + "_more", wide ? 7 : 8, row + rows - 1, wide ? 2 : 1, 1);
        }
        int[] slots = new int[shown];
        Arrays.setAll(slots, i -> 9 * (row + i / PER_ROW) + 1 + i % PER_ROW);
        for (int slot : slots) art.item(slot);
        return slots;
    }

    private void lastRow(int row, boolean tidy) {
        int y = top(row) + 1;
        art.cover("back", "back_" + state.theme, 8, y);
        art.cover("total", (tidy ? "total_" : "total_wide_") + state.theme, 44, y);
        int room = tidy ? 72 : 126;
        String shown = spaced(total);
        if (Art.visible(shown) > room - 10) shown = spaced(total / 1000) + "k";
        int sign = 16 + Art.visible(shown) <= room - 10 ? 16 : 0;
        int x = 43 + (room - sign - Art.visible(shown)) / 2;
        if (sign > 0) art.put("wallet", x, y + 2);
        art.text(shown, x + sign, y + 4, Art.CREAM);
        if (tidy) art.cover("tidy", "tidy_" + state.theme, 116, y);
    }

    static String spaced(long number) {
        return String.format(Locale.ROOT, "%,d", number).replace(',', ' ');
    }

    private static int top(int row) {
        return 17 + 18 * row;
    }
}

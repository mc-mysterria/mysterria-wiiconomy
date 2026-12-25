package dev.ua.ikeepcalm.wiic.gui.window;

import lombok.AllArgsConstructor;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextColor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * The picture of a window, written into its title: a board glyph, then overlay glyphs and words at fixed GUI pixels,
 * then the window's name (docs/windows.md). Draw in painting order and call {@link #title} last. Needs no server, so
 * tests build every window in every state.
 */
public class Art {

    public static final TextColor CREAM = TextColor.color(0xfff9e6);
    public static final TextColor DIM = TextColor.color(0x9c8070);
    public static final TextColor BAD = TextColor.color(0xff8a76);
    private static final TextColor TITLE = TextColor.color(0xf4e8c6);
    private static final TextColor SHADOW = TextColor.color(0x180a08);

    private static final String NAMESPACE = "wiic";
    private static final String GLYPH = "wiic_w_";
    private static final String SHARED = "common";
    private static final int BOARD_X = -7;
    private static final int TITLE_X = 8;
    public static final int TITLE_ROOM = 166;
    private static final int COIN = 10;               // a coin and the pixel before its number
    private static final Map<Integer, Integer> WIDTHS = ArtSheet.resource("/gui/widths.txt").lines()
            .map(line -> line.split(" "))
            .collect(Collectors.toMap(w -> Integer.valueOf(w[0]), w -> Integer.valueOf(w[1])));

    private final String window;
    private final ArtSheet sheet;
    private final int rows;
    private final TextComponent.Builder out = Component.text();
    private final Map<String, int[]> covered = new LinkedHashMap<>();
    private final Set<Integer> items = new TreeSet<>();
    private int cursor = TITLE_X;
    private Component title;

    /** @param board a key of the window's own boards, or {@code bronze_2} to {@code bronze_6} */
    public Art(String window, String board) {
        this.window = window;
        this.sheet = ArtSheet.of(window);
        String owner = sheet.boards.containsKey(board) ? window : SHARED;
        int[] size = ArtSheet.of(owner).boards.get(board);
        if (size == null) throw new IllegalArgumentException(window + " has no board " + board);
        this.rows = size[0];
        glyph(owner + "_" + board, BOARD_X, size[1]);
    }

    public int rows() {
        return rows;
    }

    // -------------------------------------------------------------------------
    // Pictures
    // -------------------------------------------------------------------------

    /** Draws a part of this window's or the common sheet; the part must have been registered for this y. */
    public Art put(String part, int x, int y) {
        glyph(owner(part, y) + "_" + part + "_" + y, x, part(part, y).ink);
        return this;
    }

    /** {@link #put} for a button or a reading: every slot its picture touches belongs to {@code key}. */
    public Art cover(String key, String part, int x, int y) {
        ArtSheet.Part size = part(part, y);
        int left = Math.max(0, column(x)), right = Math.min(8, column(x + size.width - 1));
        int top = row(y), bottom = row(y + size.height - 1);
        area(key, left, top, right - left + 1, bottom - top + 1);
        return put(part, x, y);
    }

    /** The slots of a button or reading whose picture is not one part. */
    public Art area(String key, int column, int row, int columns, int rows) {
        int[] slots = new int[columns * rows];
        for (int i = 0; i < slots.length; i++) slots[i] = 9 * (row + i / columns) + column + i % columns;
        if (covered.put(key, slots) != null) throw new IllegalArgumentException(window + ": " + key + " is there twice");
        return this;
    }

    /** A real item shows in {@code slot}; the painting leaves room for it. */
    public Art item(int slot) {
        items.add(slot);
        return this;
    }

    /** Width and height of a part's drawing. */
    public int[] size(String part) {
        ArtSheet.Part found = sheet.parts.getOrDefault(part, ArtSheet.of(SHARED).parts.get(part));
        if (found == null) throw new IllegalArgumentException(window + " has no part " + part);
        return new int[]{found.width, found.height};
    }

    private static int column(int x) {
        return Math.floorDiv(x - 7, 18);
    }

    private static int row(int y) {
        return Math.floorDiv(y - 17, 18);
    }

    private String owner(String part, int y) {
        if (sheet.has(part, y)) return window;
        if (ArtSheet.of(SHARED).has(part, y)) return SHARED;
        throw new IllegalArgumentException(window + ": no " + part + " at y " + y);
    }

    private ArtSheet.Part part(String part, int y) {
        return ArtSheet.of(owner(part, y)).parts.get(part);
    }

    private void glyph(String id, int x, int ink) {
        move(x);
        out.append(Component.text("<glyph:" + GLYPH + id + ">"));
        cursor = x + ink + 1;
    }

    // -------------------------------------------------------------------------
    // Words and numbers
    // -------------------------------------------------------------------------

    /** Words with their shadow; y is the top of the capitals. */
    public Art text(String text, int x, int y, TextColor colour) {
        return plain(text, x + 1, y + 1, SHADOW).plain(text, x, y, colour);
    }

    public Art centred(String text, int cx, int y, TextColor colour) {
        return text(text, cx - visible(text) / 2, y, colour);
    }

    /** Words without a shadow. */
    public Art plain(String text, int x, int y, TextColor colour) {
        if (!sheet.lines.contains(y)) throw new IllegalArgumentException(window + " has no line at y " + y);
        print(text, x, colour, "y" + y);
        cursor += width(text);
        return this;
    }

    /** A number at twice the size, centred on {@code cx}. */
    public Art big(String digits, int cx, int y, TextColor colour) {
        if (!sheet.bigs.contains(y)) throw new IllegalArgumentException(window + " has no big line at y " + y);
        bigLine(digits, cx - visible(digits) + 2, y + 2, SHADOW);
        bigLine(digits, cx - visible(digits), y, colour);
        return this;
    }

    private void bigLine(String digits, int x, int y, TextColor colour) {
        for (int i = 0; i < digits.length(); i++) {
            String digit = digits.substring(i, i + 1);
            print(digit, x + 2 * width(digits.substring(0, i)), colour, "b" + y);
            cursor += 2 * visible(digit) + 1;
        }
    }

    private void print(String text, int x, TextColor colour, String font) {
        move(x);
        out.append(Component.text(text, colour).font(Key.key(NAMESPACE, font)));
    }

    /** Coins and numbers, largest coin first; y is the line of the numbers, the coins stand one higher. */
    public Art price(long coppets, int x, int y, TextColor colour, int gap) {
        for (Coins coins : coins(coppets)) {
            put(coins.metal, x, y - 1);
            text(String.valueOf(coins.count), x + COIN, y, colour);
            x += COIN + visible(String.valueOf(coins.count)) + gap;
        }
        return this;
    }

    public Art price(long coppets, int x, int y, TextColor colour) {
        return price(coppets, x, y, colour, 4);
    }

    public static int priceWidth(long coppets, int gap) {
        return coins(coppets).stream().mapToInt(coins -> COIN + visible(String.valueOf(coins.count)) + gap).sum() - gap;
    }

    public static int priceWidth(long coppets) {
        return priceWidth(coppets, 4);
    }

    /** {@code coppets} without its smallest coins when it is too long for {@code room}; its tooltip has all of it. */
    public static long fit(long coppets, int room) {
        if (priceWidth(coppets) > room && coppets > 64) coppets -= coppets % 64;
        if (priceWidth(coppets) > room && coppets > 4096) coppets -= coppets % 4096;
        return coppets;
    }

    private static List<Coins> coins(long coppets) {
        List<Coins> coins = new ArrayList<>();
        if (coppets >= 4096) coins.add(new Coins("verldor", coppets / 4096));
        if (coppets % 4096 >= 64) coins.add(new Coins("lick", coppets % 4096 / 64));
        if (coppets % 64 > 0 || coins.isEmpty()) coins.add(new Coins("coppet", coppets % 64));
        return coins;
    }

    @AllArgsConstructor
    private static class Coins {
        final String metal;
        final long count;
    }

    /** The advance of {@code text} in GUI pixels, as the client measures it. */
    public static int width(String text) {
        return text.codePoints().map(c -> WIDTHS.getOrDefault(c, 6)).sum();
    }

    public static int visible(String text) {
        return width(text) - 1;
    }

    /** {@code text} in {@code room} pixels, cut with ".."; its tooltip keeps all of it. */
    public static String cut(String text, int room) {
        if (visible(text) <= room) return text;
        String kept = text;
        while (!kept.isEmpty() && visible(kept.stripTrailing() + "..") > room) {
            kept = kept.substring(0, kept.offsetByCodePoints(kept.length(), -1));
        }
        return kept.stripTrailing() + "..";
    }

    // -------------------------------------------------------------------------
    // The finished picture
    // -------------------------------------------------------------------------

    /** The window's name on the leather strip; the last thing drawn. */
    public Art title(String text) {
        move(TITLE_X);
        out.append(Component.text(cut(text, TITLE_ROOM), TITLE));
        title = out.build();
        return this;
    }

    public Component component() {
        if (title == null) throw new IllegalStateException(window + " has no title yet");
        return title;
    }

    /** The slots under the button or reading {@code key} of this state. */
    public int[] slots(String key) {
        int[] slots = covered.get(key);
        if (slots == null) throw new IllegalArgumentException(window + " shows no " + key);
        return slots;
    }

    public boolean shows(String key) {
        return covered.containsKey(key);
    }

    String window() {
        return window;
    }

    Set<Integer> items() {
        return items;
    }

    Map<String, int[]> covered() {
        return covered;
    }

    private void move(int x) {
        if (x != cursor) out.append(Component.text("<shift:" + (x - cursor) + ">"));
        cursor = x;
    }
}

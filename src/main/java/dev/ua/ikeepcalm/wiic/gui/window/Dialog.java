package dev.ua.ikeepcalm.wiic.gui.window;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import net.kyori.adventure.text.format.TextColor;

/**
 * The picture of the one question both markets ask before money moves: the goods with the item on slot {@link #GOODS},
 * one or two terms, the purse with a note, two or three buttons. Its blocks are {@code goods}, {@code terms},
 * {@code purse} and one per button, named as in {@link #buttons}.
 */
public class Dialog {

    public static final int GOODS = 1;

    private final Art art;
    private final int buttonY;

    /** @param purse false for a question that costs nothing: one row less */
    public Dialog(String count, boolean purse) {
        art = new Art("dialog", purse ? "bronze_5" : "bronze_4");
        buttonY = purse ? 72 : 54;
        art.cover("goods", "goods", 8, 18).item(GOODS).centred(count, 34, 40, Art.CREAM);
        art.cover("terms", "terms", 62, 18);
    }

    /** One term, or two that start at the same x. */
    public Dialog terms(Term... terms) {
        int width = 0;
        for (Term term : terms) width = Math.max(width, term.width());
        int x = 62 + (106 - width) / 2;
        for (int i = 0; i < terms.length; i++) {
            Term term = terms[i];
            int y = terms.length == 1 ? 31 : 24 + 15 * i;
            if (term.words == null) {
                art.put("tag", x, y - 1).price(term.coppets, x + Term.INDENT, y, term.colour);
                continue;
            }
            if (term.sign != null && !term.sign.isEmpty()) {
                art.put(term.sign, x + Math.floorDiv(12 - art.size(term.sign)[0], 2), y + 3 - art.size(term.sign)[1] / 2);
            }
            art.text(term.words, x + (term.sign == null ? 0 : Term.INDENT), y, term.colour);
        }
        return this;
    }

    /** What the player has, and at the right a note with its sign ({@code null} for none), such as their shards. */
    public Dialog purse(long balance, String sign, String note) {
        art.cover("purse", "purse", 8, 54).put("wallet", 13, 56).price(balance, 29, 59, Art.CREAM);
        if (note == null) return this;
        int x = 164 - Art.visible(note);
        art.text(note, x, 59, Art.CREAM);
        int[] size = art.size(sign);
        art.put(sign, x - size[0] - 3, 62 - size[1] / 2);
        return this;
    }

    /**
     * Two or three of pay, buy, rent, give_up, coins, shards and cancel, from the left. {@code pay_off} and the like is
     * the locked one; its block is still called {@code pay}.
     */
    public Dialog buttons(String... parts) {
        for (int i = 0; i < parts.length; i++) {
            boolean narrow = parts.length == 3;
            art.cover(parts[i].replace("_off", ""), parts[i] + (narrow ? "_narrow" : ""), 8 + i * (narrow ? 54 : 90), buttonY);
        }
        return this;
    }

    public Art title(String title) {
        return art.title(title);
    }

    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    public static class Term {

        private static final int INDENT = 15;

        private final long coppets;
        private final String sign;
        private final String words;
        private final TextColor colour;

        public static Term price(long coppets, TextColor colour) {
            return new Term(coppets, null, null, colour);
        }

        /** @param sign a part of the dialog or the common sheet, {@code ""} to leave its room empty, null for no room */
        public static Term words(String sign, String words, TextColor colour) {
            return new Term(0, sign, words, colour);
        }

        private int width() {
            if (words == null) return INDENT + Art.priceWidth(coppets);
            return (sign == null ? 0 : INDENT) + Art.visible(words);
        }
    }
}

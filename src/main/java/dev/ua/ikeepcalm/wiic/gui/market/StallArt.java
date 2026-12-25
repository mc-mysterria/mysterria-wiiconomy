package dev.ua.ikeepcalm.wiic.gui.market;

import dev.ua.ikeepcalm.wiic.gui.window.Art;
import dev.ua.ikeepcalm.wiic.gui.window.Dialog;
import lombok.AllArgsConstructor;
import net.kyori.adventure.text.format.TextColor;

/** The picture of the renter's own stall: how long the rent lasts, the purse, Give up, Back and Pay rent. */
class StallArt {

    static final String TITLE = "Your Stall";
    private static final long WARNING_MS = 24L * 60 * 60 * 1000;

    enum Rent {
        PAID("", "clock", "Paid for", ""),
        SOON("_soon", "warn", "Runs out in", ""),
        OVERDUE("_overdue", "run_out", "Overdue", "lost in ");

        final String plate;
        final String sign;
        final String label;
        final String before;

        Rent(String plate, String sign, String label, String before) {
            this.plate = plate;
            this.sign = sign;
            this.label = label;
            this.before = before;
        }

        static Rent of(long millisLeft) {
            return millisLeft <= 0 ? OVERDUE : millisLeft < WARNING_MS ? SOON : PAID;
        }
    }

    /** {@code time} is what is left of the rent, or of the grace once it is overdue. */
    @AllArgsConstructor
    static class State {
        final String stall;
        final Rent rent;
        final String time;
        final long price;
        final long balance;
    }

    static Art draw(State state) {
        Art art = new Art("stall", "bronze_5");
        art.cover("goods", "stall", 8, 18).item(Dialog.GOODS);
        art.centred(Art.cut(state.stall, MarketQuestions.NAME_ROOM), 34, 40, Art.CREAM);
        rent(art, state.rent, state.rent.before + state.time);
        art.cover("purse", "purse", 8, 54).put("wallet", 13, 56);
        art.price(Art.fit(state.balance, MarketQuestions.PURSE_ROOM), 29, 59, Art.CREAM);
        art.cover("give_up", "give_up", 116, 54);
        art.put("seam", 8, 72).cover("back", "back_big", 8, 75);
        pay(art, state.price, state.balance < state.price);
        return art.title(TITLE);
    }

    private static void rent(Art art, Rent rent, String time) {
        art.cover("time", "time" + rent.plate, 62, 18);
        int[] sign = art.size(rent.sign);
        int x = 62 + (106 - sign[0] - 4 - Math.max(Art.visible(rent.label), Art.visible(time))) / 2;
        boolean paid = rent == Rent.PAID;
        art.put(rent.sign, x, 35 - sign[1] / 2);
        x += sign[0] + 4;
        TextColor words = paid ? Art.CREAM : Art.BAD;
        art.text(rent.label, x, 24, paid ? Art.DIM : words).text(time, x, 39, words);
    }

    private static void pay(Art art, long price, boolean poor) {
        art.cover("pay", poor ? "pay_off" : "pay", 44, 75);
        int lock = poor ? 16 : 0;
        int x = 44 + (124 - lock - Art.priceWidth(price)) / 2;
        if (poor) art.put("padlock", x, 90);
        art.price(price, x + lock, 94, poor ? Art.BAD : Art.CREAM);
    }
}

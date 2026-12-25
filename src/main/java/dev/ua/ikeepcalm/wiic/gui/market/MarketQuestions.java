package dev.ua.ikeepcalm.wiic.gui.market;

import dev.ua.ikeepcalm.wiic.gui.window.Art;
import dev.ua.ikeepcalm.wiic.gui.window.Dialog;
import dev.ua.ikeepcalm.wiic.gui.window.Dialog.Term;
import net.kyori.adventure.text.format.TextColor;

/** The pictures of what the Underground Market asks: buy an offer, buy from the dealer, rent a stall, give it up. */
public class MarketQuestions {

    static final int NAME_ROOM = 44;
    private static final int PURSE_ROOM = 78;

    public static Art offer(long price, int amount, String expires, boolean own, boolean couriered, long balance) {
        boolean poor = !own && balance < price;
        return new Dialog("x " + amount, true)
                .terms(Term.price(price, colour(poor)), own ? Term.words(null, "Your own offer", Art.BAD)
                        : Term.words("clock", expires, Art.CREAM))
                .purse(shown(balance), couriered ? "horn" : "chest", couriered ? "Courier" : "Stash")
                .buttons(own || poor ? "buy_off" : "buy", "cancel").title("Inspect Offer");
    }

    public static Art deal(long price, int stock, int left, long balance) {
        boolean poor = balance < price;
        return new Dialog(stock + " left", true)
                .terms(Term.price(price, colour(poor)), Term.words(null, DealerArt.today(left), colour(left <= 0)))
                .purse(shown(balance), null, null)
                .buttons(poor || left <= 0 || stock <= 0 ? "buy_off" : "buy", "cancel").title("Seal the Deal?");
    }

    /** @param held how many stalls the player holds when that is all they may hold, else 0 */
    public static Art rent(String stall, long price, long days, int held, long balance) {
        boolean poor = balance < price;
        Term second = held > 0 ? Term.words(null, "You hold " + (held == 1 ? "one" : held), Art.BAD)
                : Term.words("clock", "for " + days + (days == 1 ? " day" : " days"), Art.CREAM);
        return new Dialog(Art.cut(stall, NAME_ROOM), true).terms(Term.price(price, colour(poor)), second)
                .purse(shown(balance), null, null)
                .buttons(poor || held > 0 ? "rent_off" : "rent", "cancel").title("Take the Stall?");
    }

    public static Art giveUp(String stall) {
        return new Dialog(Art.cut(stall, NAME_ROOM), false)
                .terms(Term.words("warn", "Your goods go", Art.BAD), Term.words("", "to your stash", Art.BAD))
                .buttons("give_up", "cancel").title("Give Up the Stall?");
    }

    /** A purse too long for its plate goes without its smallest coins; the tooltip has all of it. */
    static long shown(long balance) {
        long coins = balance;
        if (Art.priceWidth(coins) > PURSE_ROOM) coins -= coins % 64;
        if (Art.priceWidth(coins) > PURSE_ROOM) coins -= coins % 4096;
        return coins;
    }

    private static TextColor colour(boolean bad) {
        return bad ? Art.BAD : Art.CREAM;
    }
}

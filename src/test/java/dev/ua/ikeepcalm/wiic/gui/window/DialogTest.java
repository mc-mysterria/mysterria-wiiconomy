package dev.ua.ikeepcalm.wiic.gui.window;

import dev.ua.ikeepcalm.wiic.gui.window.Dialog.Term;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import static dev.ua.ikeepcalm.wiic.gui.window.Art.BAD;
import static dev.ua.ikeepcalm.wiic.gui.window.Art.CREAM;

class DialogTest extends ArtTest {

    private static final int PURSE = 17325;

    private final Map<String, Art> pictured = new LinkedHashMap<>();

    private void coins(String state, int amount, Term coins, Term shards, long balance, String held, String pay, String payShards) {
        pictured.put("lwA_confirm_" + state, new Dialog("x " + amount, true).terms(coins, shards)
                .purse(balance, "shard", held).buttons(pay, payShards, "cancel").title("Confirm Purchase"));
    }

    private void offer(String state, int amount, Term price, Term second, long balance, String sign, String note, String buy) {
        pictured.put("lwA_offer" + state, new Dialog("x " + amount, true).terms(price, second)
                .purse(balance, sign, note).buttons(buy, "cancel").title("Inspect Offer"));
    }

    private void plain(String state, String title, String count, Term price, Term second, long balance, String yes) {
        pictured.put("lwA_" + state, new Dialog(count, true).terms(price, second)
                .purse(balance, null, null).buttons(yes, "cancel").title(title));
    }

    @Test
    void everyState() throws IOException {
        pictured.put("lwA_confirm_coins", new Dialog("x 64", true).terms(Term.price(768, CREAM))
                .purse(PURSE, null, null).buttons("pay", "cancel").title("Confirm Purchase"));
        coins("shards", 320, Term.price(640, CREAM), Term.words("shard", "128", CREAM), PURSE, "204", "coins", "shards");
        coins("poor", 640, Term.price(5120, BAD), Term.words("shard", "1024", CREAM), 1290, "2048", "coins_off", "shards");
        coins("noshards", 640, Term.price(5120, CREAM), Term.words("shard", "1024", BAD), PURSE, "12", "coins", "shards_off");
        coins("broke", 640, Term.price(5120, BAD), Term.words("shard", "1024", BAD), 1290, "12", "coins_off", "shards_off");

        offer("", 1, Term.price(4496, CREAM), Term.words("clock", "2d 4h", CREAM), PURSE, "chest", "Stash", "buy");
        offer("_courier", 12, Term.price(96, CREAM), Term.words("clock", "45m", CREAM), PURSE, "horn", "Courier", "buy");
        offer("_poor", 1, Term.price(4496, BAD), Term.words("clock", "2d 4h", CREAM), 1290, "chest", "Stash", "buy_off");
        offer("_own", 1, Term.price(320, CREAM), Term.words(null, "Your own offer", BAD), PURSE, "chest", "Stash", "buy_off");

        Term two = Term.words(null, "2 more today", CREAM);
        plain("dealer_deal", "Seal the Deal?", "1 left", Term.price(8192, CREAM), two, PURSE, "buy");
        plain("dealer_deal_poor", "Seal the Deal?", "1 left", Term.price(8192, BAD), two, 1290, "buy_off");
        plain("dealer_deal_limit", "Seal the Deal?", "3 left", Term.price(640, CREAM),
                Term.words(null, "0 more today", BAD), PURSE, "buy_off");

        Term week = Term.words("clock", "for 7 days", CREAM);
        plain("rent", "Take the Stall?", "icy", Term.price(2048, CREAM), week, PURSE, "rent");
        plain("rent_poor", "Take the Stall?", "icy", Term.price(2048, BAD), week, 1290, "rent_off");
        plain("rent_full", "Take the Stall?", "cherry", Term.price(2048, CREAM), Term.words(null, "You hold one", BAD), PURSE, "rent_off");
        pictured.put("lwA_stall_give_up", new Dialog("icy", false)
                .terms(Term.words("warn", "Your goods go", BAD), Term.words("", "to your stash", BAD))
                .buttons("give_up", "cancel").title("Give Up the Stall?"));

        Art payLocked = new Dialog("x 1", true).terms(Term.price(5120, BAD)).purse(0, null, null)
                .buttons("pay_off", "cancel").title("Confirm Purchase");
        check("dialog", pictured, Map.of("pay locked", payLocked));
    }
}

package dev.ua.ikeepcalm.wiic.gui.window;

import dev.ua.ikeepcalm.wiic.gui.market.MarketQuestions;
import dev.ua.ikeepcalm.wiic.gui.window.Dialog.Term;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.HashMap;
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

    @Test
    void everyState() throws IOException {
        pictured.put("lwA_confirm_coins", new Dialog("x 64", true).terms(Term.price(768, CREAM))
                .purse(PURSE, null, null).buttons("pay", "cancel").title("Confirm Purchase"));
        coins("shards", 320, Term.price(640, CREAM), Term.words("shard", "128", CREAM), PURSE, "204", "coins", "shards");
        coins("poor", 640, Term.price(5120, BAD), Term.words("shard", "1024", CREAM), 1290, "2048", "coins_off", "shards");
        coins("noshards", 640, Term.price(5120, CREAM), Term.words("shard", "1024", BAD), PURSE, "12", "coins", "shards_off");
        coins("broke", 640, Term.price(5120, BAD), Term.words("shard", "1024", BAD), 1290, "12", "coins_off", "shards_off");

        pictured.put("lwA_offer", MarketQuestions.offer(4496, 1, "2d 4h", false, false, PURSE));
        pictured.put("lwA_offer_courier", MarketQuestions.offer(96, 12, "45m", false, true, PURSE));
        pictured.put("lwA_offer_poor", MarketQuestions.offer(4496, 1, "2d 4h", false, false, 1290));
        pictured.put("lwA_offer_own", MarketQuestions.offer(320, 1, "2d 4h", true, false, PURSE));
        pictured.put("lwA_dealer_deal", MarketQuestions.deal(8192, 1, 2, PURSE));
        pictured.put("lwA_dealer_deal_poor", MarketQuestions.deal(8192, 1, 2, 1290));
        pictured.put("lwA_dealer_deal_limit", MarketQuestions.deal(640, 3, 0, PURSE));
        pictured.put("lwA_rent", MarketQuestions.rent("icy", 2048, 7, 0, PURSE));
        pictured.put("lwA_rent_poor", MarketQuestions.rent("icy", 2048, 7, 0, 1290));
        pictured.put("lwA_rent_full", MarketQuestions.rent("cherry", 2048, 7, 1, PURSE));
        pictured.put("lwA_stall_give_up", MarketQuestions.giveUp("icy"));

        Art payLocked = new Dialog("x 1", true).terms(Term.price(5120, BAD)).purse(0, null, null)
                .buttons("pay_off", "cancel").title("Confirm Purchase");
        Map<String, Art> more = new HashMap<>(Map.of("pay locked", payLocked));
        for (long balance : new long[]{0, 999L * 4096 + 4095, 9999L * 4096 + 4095, Integer.MAX_VALUE}) {
            more.put("offer " + balance, MarketQuestions.offer(999_999, 3456, "29d 23h", false, true, balance));
            more.put("deal " + balance, MarketQuestions.deal(999_999, 999, Integer.MAX_VALUE, balance));
            more.put("rent " + balance, MarketQuestions.rent("The Merchant's Corner", 999_999, 365, 12, balance));
        }
        check("dialog", pictured, more);
    }
}

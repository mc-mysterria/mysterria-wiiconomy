package dev.ua.ikeepcalm.wiic;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.ua.ikeepcalm.wiic.commands.PayCommand;
import dev.ua.ikeepcalm.wiic.domain.money.model.LedgerLine;
import dev.ua.ikeepcalm.wiic.domain.money.service.MintBook;
import dev.ua.ikeepcalm.wiic.domain.shop.model.MarketIndex;
import dev.ua.ikeepcalm.wiic.domain.wallet.services.SoldItemsManager;
import dev.ua.ikeepcalm.wiic.utils.CoinUtil;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class EconomyLogicTest {

    @Test
    void payFeeRoundsUpWithMinimumOneCoppet() {
        assertEquals(0L, PayCommand.computeFee(0, 2.0, 1));
        assertEquals(1L, PayCommand.computeFee(1, 2.0, 1));
        assertEquals(1L, PayCommand.computeFee(50, 2.0, 1));
        assertEquals(2L, PayCommand.computeFee(51, 2.0, 1));
        assertEquals(2L, PayCommand.computeFee(100, 2.0, 1));
        assertEquals(82L, PayCommand.computeFee(4096, 2.0, 1));
    }

    @Test
    void mintMarkIsDeterministicPerPlayerDayAndType() {
        UUID alice = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID bob = UUID.fromString("22222222-2222-2222-2222-222222222222");
        LocalDate d1 = LocalDate.of(2026, 12, 21);
        LocalDate d2 = LocalDate.of(2026, 12, 22);

        String aLick1 = MintBook.markFor(alice, "lick", d1);
        assertEquals(aLick1, MintBook.markFor(alice, "lick", d1));
        assertTrue(aLick1.startsWith("L-261221-"));
        assertNotEquals(aLick1, MintBook.markFor(alice, "lick", d2));
        assertNotEquals(aLick1, MintBook.markFor(bob, "lick", d1));
        assertNotEquals(aLick1, MintBook.markFor(alice, "coppet", d1));
        assertEquals(8, CoinUtil.shortMark(aLick1).length());
    }

    @Test
    void onlyCopiesOnDifferentDaysCountTowardsALock() {
        UUID victim = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID other = UUID.fromString("22222222-2222-2222-2222-222222222222");
        List<MintBook.Hold> holds = List.of(hold(victim, "2026-12-21T10:00:00Z", "open"), hold(victim, "2026-12-21T18:00:00Z", "kept"),
                hold(victim, "2026-12-22T10:00:00Z", "released"), hold(other, "2026-12-23T10:00:00Z", "open"));
        assertEquals(1, MintBook.holdDays(holds, victim));
    }

    private static MintBook.Hold hold(UUID player, String time, String status) {
        MintBook.Hold hold = new MintBook.Hold();
        hold.player = player.toString();
        hold.time = time;
        hold.status = status;
        return hold;
    }

    @Test
    void ipHashIsStableAndDistinct() {
        String h1 = SoldItemsManager.hashIp("192.168.1.10");
        String h2 = SoldItemsManager.hashIp("192.168.1.11");
        assertNotNull(h1);
        assertTrue(h1.startsWith("ip_"));
        assertEquals(h1, SoldItemsManager.hashIp("192.168.1.10"));
        assertNotEquals(h1, h2);
        assertNull(SoldItemsManager.hashIp(""));
    }

    @Test
    void medianHandlesOddEvenAndEmptyLists() {
        assertEquals(0.0, MarketIndex.computeMedian(List.of()));
        assertEquals(50.0, MarketIndex.computeMedian(List.of(100.0, 10.0, 50.0)));
        assertEquals(30.0, MarketIndex.computeMedian(List.of(100.0, 10.0, 20.0, 40.0)));
    }

    @Test
    void ledgerLineSerializesWholeAndCoinFieldsCleanly() {
        UUID player = UUID.fromString("33333333-3333-3333-3333-333333333333");
        String json = LedgerLine.of(LedgerLine.Kind.MINT)
                .n(42)
                .t(Instant.parse("2026-12-21T12:00:00Z"))
                .account(player)
                .name("Alice")
                .delta(-64.0)
                .coin("lick", 1, "L-261221-abcd")
                .reason("wiic:withdraw")
                .toJson();

        JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
        assertEquals(42L, obj.get("n").getAsLong());
        assertEquals("MINT", obj.get("kind").getAsString());
        assertEquals(-64L, obj.get("delta").getAsLong());
        assertEquals("lick", obj.getAsJsonObject("coin").get("type").getAsString());
        assertEquals("L-261221-abcd", obj.getAsJsonObject("coin").get("mark").getAsString());
        assertFalse(obj.has("fee"));
    }

    @Test
    void coinDenominationsMatchEconomyMath() {
        assertEquals(1L, CoinUtil.coinValue("coppet"));
        assertEquals(64L, CoinUtil.coinValue("lick"));
        assertEquals(4096L, CoinUtil.coinValue("verldor"));
        assertEquals("verldor", CoinUtil.typeFromCode(CoinUtil.typeCode("verldor")));
        assertEquals("lick", CoinUtil.typeFromCode(CoinUtil.typeCode("lick")));
        assertEquals("coppet", CoinUtil.typeFromCode(CoinUtil.typeCode("coppet")));
    }
}

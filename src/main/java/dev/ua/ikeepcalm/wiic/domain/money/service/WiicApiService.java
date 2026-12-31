package dev.ua.ikeepcalm.wiic.domain.money.service;

import dev.ua.ikeepcalm.wiic.api.WiicApi;
import dev.ua.ikeepcalm.wiic.utils.CoinUtil;
import org.bukkit.inventory.ItemStack;

import java.util.function.Supplier;

public class WiicApiService implements WiicApi {

    @Override
    public <T> T tagged(String reason, String ref, Supplier<T> move) {
        MoneyLedger.tag(reason, ref);
        try {
            return move.get();
        } finally {
            MoneyLedger.clearTag();
        }
    }

    @Override
    public ItemStack coins(Coin coin, int amount) {
        return switch (coin) {
            case VERL_DOR -> CoinUtil.getVerlDor(amount);
            case LICK -> CoinUtil.getLick(amount);
            case COPPET -> CoinUtil.getCoppet(amount);
        };
    }
}

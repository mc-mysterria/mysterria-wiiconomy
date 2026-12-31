package dev.ua.ikeepcalm.wiic.listeners;

import dev.ua.ikeepcalm.wiic.domain.money.service.MoneyLedger;
import dev.ua.ikeepcalm.wiic.utils.VaultUtil;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.math.BigDecimal;

/**
 * MysterriaTesters on the proxy lends testers a "_T" identity in the group "testing" while the network is in maintenance,
 * and only then. Its wallet is emptied on leaving, or test money would raise the prices of the Builders' Market.
 */
public class TestIdentityMoneyListener implements Listener {
    private static final String NAME_SUFFIX = "_T";
    private static final String GROUP_PERMISSION = "group.testing";

    public static void revoke(Player player) {
        if (!player.getName().endsWith(NAME_SUFFIX) || !player.hasPermission(GROUP_PERMISSION)) return;
        BigDecimal balance = VaultUtil.balance(player.getUniqueId());
        if (balance == null || balance.signum() <= 0) return;
        MoneyLedger.tag("wiic:test_identity_left", null);
        try {
            VaultUtil.withdraw(player.getUniqueId(), balance.doubleValue());
        } finally {
            MoneyLedger.clearTag();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        revoke(event.getPlayer());
    }
}

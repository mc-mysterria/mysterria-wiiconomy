package dev.ua.ikeepcalm.wiic.commands;

import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.domain.money.service.CoinDesk;
import dev.ua.ikeepcalm.wiic.domain.money.service.CoinSwitch;
import dev.ua.ikeepcalm.wiic.domain.money.service.MintBook;
import dev.ua.ikeepcalm.wiic.utils.CoinUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

public class ShatterCommand implements CommandExecutor {

    @Override
    public boolean onCommand(@NotNull CommandSender commandSender, @NotNull Command command,
                             @NotNull String s, @NotNull String[] strings) {
        if (!(commandSender instanceof Player player) || !command.getName().equalsIgnoreCase("shatter")) {
            return true;
        }
        CoinSwitch coinSwitch = WIIC.INSTANCE.getCoinSwitch();
        if (coinSwitch != null && !coinSwitch.isEnabled()) {
            player.sendMessage(Component.text("Coin splits are temporarily disabled.", NamedTextColor.RED));
            return true;
        }
        MintBook mintBook = WIIC.INSTANCE.getMintBook();
        if (mintBook != null && mintBook.isPlayerHeld(player.getUniqueId())) {
            player.sendMessage(Component.text("Your coin actions are currently on hold pending staff review.", NamedTextColor.RED));
            return true;
        }

        ItemStack item = player.getInventory().getItemInMainHand();
        if (!CoinUtil.isCoin(item)) {
            player.sendMessage(Component.text("Cannot shatter this item!", NamedTextColor.RED));
            return true;
        }
        if (item.getAmount() > 1) {
            player.sendMessage(Component.text("Hold just one item!", NamedTextColor.RED));
            return true;
        }

        String coinType = CoinUtil.coinType(item);
        String targetType = switch (coinType == null ? "" : coinType) {
            case "verldor" -> "lick";
            case "lick" -> "coppet";
            default -> null;
        };
        if (targetType == null) {
            player.sendMessage(Component.text("Cannot shatter this item!", NamedTextColor.RED));
            return true;
        }

        String mark = CoinUtil.getMintMark(item);
        Location at = player.getLocation();
        player.getInventory().setItemInMainHand(new ItemStack(Material.AIR));

        CoinDesk desk = WIIC.INSTANCE.getCoinDesk();
        desk.run(player, () -> {
            boolean marks = mintBook != null && mintBook.enabled();
            if (marks && mintBook.burn(player.getUniqueId(), player.getName(), coinType, mark, 1, "wiic:split", at).burned() < 1) {
                return () -> player.sendMessage(Component.text(MintBook.heldNotice(1), NamedTextColor.RED));
            }
            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            ItemStack out = CoinUtil.getCoin(targetType, 64);
            if (marks) {
                String newMark = mintBook.mint(player.getUniqueId(), player.getName(), targetType, 64, today, "wiic:split", null);
                if (newMark != null) CoinUtil.applyMintMark(out, newMark, today);
            }
            return () -> {
                desk.handOver(player, List.of(out));
                player.sendMessage(Component.text("Shattered!", NamedTextColor.GREEN));
            };
        }, () -> {
        });
        return true;
    }
}

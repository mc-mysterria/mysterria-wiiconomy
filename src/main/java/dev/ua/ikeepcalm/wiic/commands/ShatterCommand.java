package dev.ua.ikeepcalm.wiic.commands;

import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.domain.money.service.CoinDesk;
import dev.ua.ikeepcalm.wiic.domain.money.service.CoinSwitch;
import dev.ua.ikeepcalm.wiic.domain.money.service.MintBook;
import dev.ua.ikeepcalm.wiic.utils.ChatUtil;
import dev.ua.ikeepcalm.wiic.utils.CoinUtil;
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
            ChatUtil.send(player, ChatUtil.WALLET, "<#FF8080>Coin splits are temporarily disabled.");
            return true;
        }
        MintBook mintBook = WIIC.INSTANCE.getMintBook();
        if (mintBook != null && mintBook.isPlayerHeld(player.getUniqueId())) {
            ChatUtil.send(player, ChatUtil.WALLET, "<#FF8080>Your coin actions are currently on hold pending staff review.");
            return true;
        }

        ItemStack item = player.getInventory().getItemInMainHand();
        if (!CoinUtil.isCoin(item)) {
            ChatUtil.send(player, ChatUtil.WALLET, "<#FF8080>Hold a verldor or a lick to split it into smaller coins.");
            return true;
        }
        if (item.getAmount() > 1) {
            ChatUtil.send(player, ChatUtil.WALLET, "<#FF8080>Hold just one coin to split it.");
            return true;
        }

        String coinType = CoinUtil.coinType(item);
        String targetType = switch (coinType == null ? "" : coinType) {
            case "verldor" -> "lick";
            case "lick" -> "coppet";
            default -> null;
        };
        if (targetType == null) {
            ChatUtil.send(player, ChatUtil.WALLET, "<#FF8080>Hold a verldor or a lick to split it into smaller coins.");
            return true;
        }

        String mark = CoinUtil.getMintMark(item);
        Location at = player.getLocation();
        player.getInventory().setItemInMainHand(new ItemStack(Material.AIR));

        CoinDesk desk = WIIC.INSTANCE.getCoinDesk();
        desk.run(player, () -> {
            boolean marks = mintBook != null && mintBook.enabled();
            if (marks && mintBook.burn(player.getUniqueId(), player.getName(), coinType, mark, 1, "wiic:split", at).burned() < 1) {
                return () -> ChatUtil.send(player, ChatUtil.WALLET, "<#FF8080>" + MintBook.heldNotice(1));
            }
            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            ItemStack out = CoinUtil.getCoin(targetType, 64);
            if (marks) {
                String newMark = mintBook.mint(player.getUniqueId(), player.getName(), targetType, 64, today, "wiic:split", null);
                if (newMark != null) CoinUtil.applyMintMark(out, newMark, today);
            }
            return () -> {
                desk.handOver(player, List.of(out));
                ChatUtil.send(player, ChatUtil.WALLET, "<#80FF80>You split one " + coinType + " into <#7EC8E3>64 " + targetType + "s</#7EC8E3>.");
            };
        }, () -> {
        });
        return true;
    }
}

package dev.ua.ikeepcalm.wiic.commands;

import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.domain.money.service.CoinSwitch;
import dev.ua.ikeepcalm.wiic.domain.money.service.MintBook;
import dev.ua.ikeepcalm.wiic.utils.CoinUtil;
import dev.ua.ikeepcalm.wiic.utils.ItemUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.time.LocalDate;
import java.time.ZoneOffset;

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
        player.getInventory().setItemInMainHand(new ItemStack(Material.AIR));

        if (mintBook != null && mintBook.enabled()) {
            MintBook.BurnResult burn = mintBook.burn(
                    player.getUniqueId(), player.getName(), coinType, mark, 1, "wiic:split", player.getLocation());
            if (burn.burned() < 1) {
                player.saveData();
                player.sendMessage(Component.text("This coin could not be verified and has been held for staff review.", NamedTextColor.RED));
                return true;
            }
        }

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        ItemStack out = CoinUtil.getCoin(targetType, 64);
        if (out != null) {
            if (mintBook != null && mintBook.enabled()) {
                String newMark = mintBook.mint(player.getUniqueId(), player.getName(), targetType, 64, today, "wiic:split", null);
                if (newMark != null) CoinUtil.applyMintMark(out, newMark, today);
            }
            ItemUtil.giveOrDrop(player, out);
        }
        player.saveData();
        player.sendMessage(Component.text("Shattered!", NamedTextColor.GREEN));
        return true;
    }
}

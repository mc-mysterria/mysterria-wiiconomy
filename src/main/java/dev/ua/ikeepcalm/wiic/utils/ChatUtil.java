package dev.ua.ikeepcalm.wiic.utils;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** Every chat line to a player goes through here: it starts with an icon and the name of what it belongs to. */
public class ChatUtil {

    public static final String MARKET = "Market";
    public static final String QUARTERMASTER = "Quartermaster";
    public static final String WALLET = "Wallet";
    public static final String LEDGER = "Ledger";

    /** For a refusal that is appended to its label as a component. */
    public static final TextColor REFUSAL = TextColor.color(0xFF8080);

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final String ICON = "<white><glyph:mysterria_chat_";

    public static void send(Player player, String label, String text) {
        player.sendMessage(line(label, text));
    }

    public static Component line(String label, String text) {
        return line(label, text, Bukkit.getPluginManager().isPluginEnabled("Nexo"));
    }

    static Component line(String label, String text, boolean icon) {
        // market.yml and shop.yml on the server may carry the whole label already
        if (text.startsWith(ICON)) return MM.deserialize(text);
        boolean refusal = text.startsWith("<#FF8080>") || text.startsWith("<red>");
        String glyph = icon ? "<!shadow>" + ICON + (refusal ? "warning" : "reward") + "></white></!shadow> " : "";
        String colour = refusal ? "#FF8669" : "#FFCF72";
        return MM.deserialize("<#D4C0F0>" + glyph + "<" + colour + ">" + label + "</" + colour + "> <#8B52B8>»</#8B52B8> " + text);
    }
}

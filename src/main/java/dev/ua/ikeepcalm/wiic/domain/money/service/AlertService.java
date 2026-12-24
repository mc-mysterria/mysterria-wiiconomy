package dev.ua.ikeepcalm.wiic.domain.money.service;

import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.domain.money.model.LedgerLine;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Staff alerts for the ledger: every alert is written as an {@code ALERT} ledger
 * line, logged to the console, shown in game to players with
 * {@code wiic.ledger.alerts}, and posted to the Discord webhook whose link is in
 * {@code plugins/WIIC/discord-webhook.url}. The link has a file of its own because
 * config.yml is copied to GitHub.
 */
public class AlertService {

    private static final long DEDUPE_MILLIS = 60_000L;

    private final WIIC plugin;
    private final DiscordQueue discord;
    private final Map<String, Long> lastSent = new ConcurrentHashMap<>();

    public AlertService(WIIC plugin) {
        this.plugin = plugin;
        this.discord = new DiscordQueue(plugin.getDataFolder().toPath().resolve("discord-webhook.url"), plugin.getLogger());
    }

    public void send(String type, String message) {
        String kind = type == null || type.isBlank() ? "GENERAL" : type;
        String text = message == null ? "" : message;
        String dedupeKey = kind + "|" + text;
        long now = System.currentTimeMillis();
        Long previous = lastSent.get(dedupeKey);
        if (previous != null && now - previous < DEDUPE_MILLIS) return;
        lastSent.put(dedupeKey, now);
        if (lastSent.size() > 500) lastSent.entrySet().removeIf(entry -> now - entry.getValue() > DEDUPE_MILLIS);

        String line = "[" + kind + "] " + text;
        plugin.getLogger().warning("LEDGER ALERT " + line);

        MoneyLedger ledger = plugin.getLedger();
        if (ledger != null && ledger.isRunning()) {
            ledger.write(LedgerLine.of(LedgerLine.Kind.ALERT)
                    .t(Instant.now())
                    .field("type", kind)
                    .msg(text));
        }

        if (plugin.getConfig().getBoolean("ledger.alerts.in-game", true) && plugin.isEnabled()) {
            Component component = Component.text("[Ledger] ", NamedTextColor.RED)
                    .append(Component.text(text, NamedTextColor.YELLOW));
            try {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    for (Player player : Bukkit.getOnlinePlayers()) {
                        if (player.hasPermission("wiic.ledger.alerts")) player.sendMessage(component);
                    }
                });
            } catch (RuntimeException disabling) {
                // plugin is shutting down; the ledger line and console log still exist
            }
        }

        discord.add("**" + kind + "** " + text);
    }

    /** Posts a plain report message to the Discord webhook without creating an ALERT line. */
    public void postReport(String content) {
        if (content != null && !content.isBlank()) discord.add(content);
    }

    /** For onDisable: posts what is still waiting. */
    public void stop() {
        discord.stop();
    }
}

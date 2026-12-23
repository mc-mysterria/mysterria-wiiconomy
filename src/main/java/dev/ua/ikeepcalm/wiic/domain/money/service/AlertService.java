package dev.ua.ikeepcalm.wiic.domain.money.service;

import com.google.gson.Gson;
import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.domain.money.model.LedgerLine;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Staff alerts for the ledger: every alert is written as an {@code ALERT} ledger
 * line, logged to the console, shown in game to players with
 * {@code wiic.ledger.alerts}, and posted to the Discord webhook in
 * {@code ledger.alerts.discord-webhook} when one is configured.
 */
public class AlertService {

    private static final Gson GSON = new Gson();
    private static final long DEDUPE_MILLIS = 60_000L;

    private final WIIC plugin;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final Map<String, Long> lastSent = new ConcurrentHashMap<>();

    public AlertService(WIIC plugin) {
        this.plugin = plugin;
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

        String webhook = plugin.getConfig().getString("ledger.alerts.discord-webhook", "");
        if (webhook != null && !webhook.isBlank()) {
            postDiscord(webhook.trim(), "**" + kind + "** " + text);
        }
    }

    /** Posts a plain report message to the configured Discord webhook without creating an ALERT line. */
    public void postReport(String content) {
        if (content == null || content.isBlank()) return;
        String webhook = plugin.getConfig().getString("ledger.alerts.discord-webhook", "");
        if (webhook != null && !webhook.isBlank()) {
            postDiscord(webhook.trim(), content);
        }
    }

    private void postDiscord(String webhook, String content) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("username", "WIIC Ledger");
            payload.put("content", content.length() > 1900 ? content.substring(0, 1900) : content);
            payload.put("allowed_mentions", Map.of("parse", java.util.List.of()));
            HttpRequest request = HttpRequest.newBuilder(URI.create(webhook))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(payload)))
                    .build();
            http.sendAsync(request, HttpResponse.BodyHandlers.discarding())
                    .exceptionally(error -> {
                        plugin.getLogger().warning("Discord alert failed: " + error.getMessage());
                        return null;
                    });
        } catch (RuntimeException badUrl) {
            plugin.getLogger().warning("Discord alert webhook is not a valid URL: " + badUrl.getMessage());
        }
    }
}

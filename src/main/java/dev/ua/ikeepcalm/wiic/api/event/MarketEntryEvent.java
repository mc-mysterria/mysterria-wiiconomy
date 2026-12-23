package dev.ua.ikeepcalm.wiic.api.event;

import dev.ua.ikeepcalm.wiic.domain.agora.market.model.MarketEntrance;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Fired on the main thread when a player tries to enter the Underground Market through a door.
 * Listeners (such as Factions invitation quests) can cancel entry and optionally provide a
 * message to show the player.
 */
public class MarketEntryEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final MarketEntrance entrance;
    private boolean cancelled;
    private @Nullable Component denyMessage;

    public MarketEntryEvent(@NotNull Player player, @NotNull MarketEntrance entrance) {
        this.player = player;
        this.entrance = entrance;
    }

    public @NotNull Player getPlayer() {
        return player;
    }

    public @NotNull MarketEntrance getEntrance() {
        return entrance;
    }

    public @Nullable Component getDenyMessage() {
        return denyMessage;
    }

    public void setDenyMessage(@Nullable Component denyMessage) {
        this.denyMessage = denyMessage;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        this.cancelled = cancel;
    }

    public static MarketEntryEvent fire(@NotNull Player player, @NotNull MarketEntrance entrance) {
        MarketEntryEvent event = new MarketEntryEvent(player, entrance);
        Bukkit.getPluginManager().callEvent(event);
        return event;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public @NotNull HandlerList getHandlers() {
        return HANDLERS;
    }
}

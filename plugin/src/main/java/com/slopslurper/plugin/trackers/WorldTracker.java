package com.slopslurper.plugin.trackers;

import com.slopslurper.plugin.storage.EventTypes;
import com.slopslurper.plugin.storage.GameEvent;
import org.bukkit.Location;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.util.EnumSet;
import java.util.Set;

/**
 * Wisselen van wereld, portalen en teleports. Tijd per wereld komt uit de positie-samples.
 *
 * Teleports door portalen tellen als portaal. Afstijgen, uit bed stappen en onbekende oorzaken
 * (correcties door de server) zijn geen echte teleports en slaan we over.
 */
public final class WorldTracker extends EventTracker {

    private static final Set<TeleportCause> NOT_A_TELEPORT = EnumSet.of(TeleportCause.NETHER_PORTAL,
            TeleportCause.END_PORTAL, TeleportCause.END_GATEWAY, TeleportCause.DISMOUNT, TeleportCause.EXIT_BED,
            TeleportCause.UNKNOWN);

    @Override
    public String id() {
        return "worlds";
    }

    @Override
    public String description() {
        return "wereldwissels, portalen en teleports";
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        record(GameEvent.of(EventTypes.WORLD_CHANGE, event.getPlayer())
                .subtype(event.getPlayer().getWorld().getName())
                .meta("from", event.getFrom().getName())
                .build());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent event) {
        Location to = event.getTo();
        record(GameEvent.of(EventTypes.PORTAL, event.getPlayer())
                .subtype(event.getCause())
                .at(event.getFrom())
                .meta("to", to.getWorld() == null ? null : to.getWorld().getName())
                .build());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (NOT_A_TELEPORT.contains(event.getCause())) {
            return;
        }
        Location from = event.getFrom();
        Location to = event.getTo();
        boolean sameWorld = from.getWorld() != null && from.getWorld().equals(to.getWorld());
        record(GameEvent.of(EventTypes.TELEPORT, event.getPlayer())
                .subtype(event.getCause())
                .at(from)
                .meta("to", to.getWorld() == null ? null : to.getWorld().getName())
                .meta("distance", sameWorld ? Math.round(from.distance(to)) : null)
                .build());
    }
}

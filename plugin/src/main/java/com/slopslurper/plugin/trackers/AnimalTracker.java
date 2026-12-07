package com.slopslurper.plugin.trackers;

import com.slopslurper.plugin.storage.EventTypes;
import com.slopslurper.plugin.storage.GameEvent;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.entity.EntityTameEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerShearEntityEvent;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Dieren: fokken, temmen, scheren en rijden. Een rit wordt opgeslagen als hij eindigt (afstijgen, uitloggen
 * of doodgaan), met de duur in {@code value}. Boten en minecarts tellen ook als rit.
 */
public final class AnimalTracker extends EventTracker {

    private record Ride(String mount, long since) {
    }

    private final Map<UUID, Ride> rides = new HashMap<>();

    @Override
    public String id() {
        return "animals";
    }

    @Override
    public String description() {
        return "fokken, temmen, scheren en rijden";
    }

    @Override
    protected void onStop() {
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, Ride> e : rides.entrySet()) {
            Player player = org.bukkit.Bukkit.getPlayer(e.getKey());
            if (player != null) record(rideEvent(player, e.getValue(), now));
        }
        rides.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreed(EntityBreedEvent event) {
        if (!(event.getBreeder() instanceof Player player)) {
            return; // bijv. dorpelingen die zelf kinderen krijgen
        }
        record(GameEvent.of(EventTypes.BREED, player)
                .subtype(event.getEntity().getType())
                .at(event.getEntity().getLocation())
                .item(event.getBredWith() == null ? null : event.getBredWith().getType())
                .build());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTame(EntityTameEvent event) {
        if (!(event.getOwner() instanceof Player player)) {
            return;
        }
        record(GameEvent.of(EventTypes.TAME, player)
                .subtype(event.getEntity().getType())
                .at(event.getEntity().getLocation())
                .build());
    }

    /** Schaap, mooshroom, sneeuwgolem, ...: met een schaar iets van een dier halen zonder het te doden. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShear(PlayerShearEntityEvent event) {
        int amount = event.getDrops().stream().mapToInt(ItemStack::getAmount).sum();
        record(GameEvent.of(EventTypes.SHEAR, event.getPlayer())
                .subtype(event.getEntity().getType())
                .at(event.getEntity().getLocation())
                .item(event.getItem().getType())
                .value(amount)
                .meta("drop", event.getDrops().isEmpty() ? null : event.getDrops().get(0).getType())
                .build());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMount(EntityMountEvent event) {
        if (event.getEntity() instanceof Player player) {
            rides.put(player.getUniqueId(), new Ride(event.getMount().getType().name(), System.currentTimeMillis()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDismount(EntityDismountEvent event) {
        if (event.getEntity() instanceof Player player) end(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        end(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        end(event.getPlayer());
    }

    private void end(Player player) {
        Ride ride = rides.remove(player.getUniqueId());
        if (ride != null) record(rideEvent(player, ride, System.currentTimeMillis()));
    }

    private static GameEvent rideEvent(Player player, Ride ride, long now) {
        Entity vehicle = player.getVehicle();
        return GameEvent.of(EventTypes.RIDE, player)
                .subtype(ride.mount())
                .value(now - ride.since())
                .meta("still_riding", vehicle != null)
                .time(now)
                .build();
    }
}

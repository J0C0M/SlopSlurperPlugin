package com.slopslurper.plugin.trackers;

import com.slopslurper.plugin.storage.ClientInfo;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Per sessie: client (vanilla, Fabric, Lunar, ...), versie, taal en gemiddelde ping. Wordt
 * opgeslagen bij de sessie in {@code sessions}; staat de sessie-tracker uit, dan gebeurt er niets.
 *
 * De brand stuurt de client pas na het inloggen, dus de eerste meting is een paar seconden later.
 */
public final class ClientTracker extends EventTracker {

    private static final long FIRST_SAMPLE_TICKS = 5 * 20L;

    private static final class Ping {
        long sum;
        int count;
    }

    private final Map<UUID, Ping> pings = new HashMap<>();
    private BukkitTask task;
    private String serverVersion; // null als er andere versies kunnen inloggen (ViaVersion)

    @Override
    public String id() {
        return "client";
    }

    @Override
    public String description() {
        return "client, versie, taal en ping";
    }

    @Override
    protected void onStart(TrackerContext context) {
        boolean otherVersions = Bukkit.getPluginManager().getPlugin("ViaVersion") != null;
        serverVersion = otherVersions ? null : Bukkit.getMinecraftVersion();
        long ticks = Math.max(5, context.longSetting("ping-seconds", 30)) * 20L;
        task = Bukkit.getScheduler().runTaskTimer(context.plugin(), this::sampleAll, ticks, ticks);
    }

    @Override
    protected void onStop() {
        if (task != null) {
            task.cancel();
        }
        pings.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        pings.put(player.getUniqueId(), new Ping());
        Bukkit.getScheduler().runTaskLater(context().plugin(), () -> {
            if (player.isOnline()) sample(player);
        }, FIRST_SAMPLE_TICKS);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        // Geen nieuwe pingmeting (bij het uitloggen klopt die niet), alleen de laatste stand
        Ping ping = pings.remove(event.getPlayer().getUniqueId());
        if (ping != null && ping.count > 0) save(event.getPlayer(), ping);
    }

    private void sampleAll() {
        for (Player player : Bukkit.getOnlinePlayers()) sample(player);
    }

    private void sample(Player player) {
        Ping ping = pings.computeIfAbsent(player.getUniqueId(), u -> new Ping());
        int ms = player.getPing();
        if (ms >= 0) {
            ping.sum += ms;
            ping.count++;
        }
        save(player, ping);
    }

    private void save(Player player, Ping ping) {
        context().store().saveClientInfo(new ClientInfo(
                player.getUniqueId(),
                player.getClientBrandName(),
                player.getProtocolVersion(),
                serverVersion,
                player.locale().toLanguageTag(),
                ping.count > 0 ? Math.toIntExact(Math.round((double) ping.sum / ping.count)) : null,
                ping.count));
    }
}

package com.slopslurper.plugin.trackers;

import com.slopslurper.plugin.storage.ServerSample;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;

/**
 * Elke {@code sample-seconds} de stand van de server: TPS, MSPT, spelers online en per wereld de
 * tijd van de dag en het weer. Geen spelerdata, maar context om die te verklaren.
 */
public final class ServerTracker implements Tracker {

    private TrackerContext context;
    private BukkitTask task;
    private long intervalMs;

    @Override
    public String id() {
        return "server";
    }

    @Override
    public String description() {
        return "TPS, spelers online, tijd en weer";
    }

    @Override
    public void start(TrackerContext context) {
        this.context = context;
        long seconds = Math.max(10, context.longSetting("sample-seconds", 60));
        intervalMs = seconds * 1000L;
        // De eerste meting pas na een interval: vlak na het opstarten is de TPS nog niet zinvol
        task = Bukkit.getScheduler().runTaskTimer(context.plugin(), this::sample, seconds * 20L, seconds * 20L);
    }

    @Override
    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    private void sample() {
        List<ServerSample.World> worlds = new ArrayList<>();
        for (World w : Bukkit.getWorlds()) {
            worlds.add(new ServerSample.World(w.getName(), w.getTime(), w.hasStorm(), w.isThundering(), w.getPlayerCount()));
        }
        // getTPS() kan net boven 20 uitkomen als de server een achterstand inhaalt
        double tps = Math.min(20, Bukkit.getTPS()[0]);
        context.store().recordServerSample(new ServerSample(System.currentTimeMillis(), intervalMs,
                Math.round(tps * 100) / 100.0, Math.round(Bukkit.getAverageTickTime() * 100) / 100.0,
                Bukkit.getOnlinePlayers().size(), worlds));
    }
}

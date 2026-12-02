package com.slopslurper.plugin.storage.stats;

import java.util.List;

/**
 * Hoe de server draaide, uit {@code server_samples}.
 *
 * @param hours    per uur (UTC): gemiddelde en laagste TPS, gemiddelde MSPT en meeste spelers online
 * @param weather  tijd per soort weer in de overworld ({@code CLEAR}, {@code RAIN}, {@code THUNDER}), in ms
 * @param daylight tijd overdag ({@code DAY}) en 's nachts ({@code NIGHT}) in de overworld, in ms
 * @param latest   de laatste meting, of {@code null} als er nog geen is
 */
public record ServerStats(List<Hour> hours, List<CountEntry> weather, List<CountEntry> daylight, Latest latest,
                          Clients clients) {

    /**
     * Per speler zijn laatste sessie met client-info.
     *
     * @param versions Minecraft-versie, of {@code protocol N} als alleen het nummer bekend is
     * @param locales  taal als BCP 47 ({@code nl-NL})
     * @param pings    aantal spelers per pingklasse: {@code <50}, {@code 50-100}, {@code 100-200}, {@code 200+}
     */
    public record Clients(long players, Integer avgPingMs, List<CountEntry> brands, List<CountEntry> versions,
                          List<CountEntry> locales, List<CountEntry> pings) {
    }

    public record Hour(long hourStart, double avgTps, double minTps, double avgMspt, int maxPlayers) {
    }

    public record Latest(long time, double tps, double mspt, int playersOnline) {
    }
}

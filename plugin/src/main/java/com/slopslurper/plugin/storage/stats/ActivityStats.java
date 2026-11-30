package com.slopslurper.plugin.storage.stats;

import java.util.List;

/**
 * Waar spelers hun tijd aan besteden, uit {@code activity_minutes}. Alle tijden in ms; elke
 * ingedeelde minuut telt als 60.000 ms. {@code key} is een activiteit zoals {@code mining}.
 *
 * @param totals          tijd per activiteit, meeste eerst
 * @param hours           tijd per activiteit per uur, oudste eerst; het dashboard deelt ze in
 *                        per dag in de tijdzone van de kijker
 * @param players         per speler de verdeling, meest gespeeld eerst (leeg bij één speler)
 * @param classifiedUntil tot hier is ingedeeld (epoch ms); daarna komt de data nog
 */
public record ActivityStats(
        List<CountEntry> totals,
        List<Hour> hours,
        List<Player> players,
        long classifiedUntil
) {

    /** @param hourStart begin van het uur in epoch-milliseconden (UTC) */
    public record Hour(long hourStart, String activity, long ms) {
    }

    public record Player(String uuid, String name, boolean bot, long totalMs, List<CountEntry> totals) {
    }
}

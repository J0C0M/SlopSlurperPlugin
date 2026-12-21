package com.slopslurper.plugin.storage.stats;

import java.util.List;

/**
 * Wie er terugkomt en wie er stopt. {@code active}, {@code newPlayers} en {@code returning} gaan
 * over de gevraagde periode, de rest over alle spelers sinds het begin: wie pas deze week begon,
 * kan nog niet na een week zijn teruggekomen.
 *
 * @param active           spelers met een sessie in de periode
 * @param newPlayers       waarvan de eerste sessie in de periode begon
 * @param returning        waarvan die al eerder speelden
 * @param totalPlayers     alle spelers met een sessie
 * @param firstSeen        begin van de allereerste sessie (epoch ms), of {@code null} zonder sessies
 * @param steps            hoeveel spelers terugkwamen
 * @param stopped          spelers die minstens {@code stoppedAfterDays} dagen weg zijn
 * @param stoppedPlaytime  aantal gestopte spelers per totale speeltijd: {@code <10m}, {@code 10-30m},
 *                         {@code 30-60m}, {@code 1-3h}, {@code 3h+}
 * @param stoppedActivity  aantal gestopte spelers per laatste bezigheid (zonder AFK)
 * @param stoppedByDeath   gestopte spelers die in de laatste minuten van hun laatste sessie doodgingen
 * @param recentlyStopped  de laatst gestopte spelers, nieuwste eerst
 */
public record Retention(
        long active,
        long newPlayers,
        long returning,
        long totalPlayers,
        Long firstSeen,
        List<Step> steps,
        long stopped,
        int stoppedAfterDays,
        List<CountEntry> stoppedPlaytime,
        List<CountEntry> stoppedActivity,
        long stoppedByDeath,
        List<Stopped> recentlyStopped
) {

    /**
     * @param key      {@code again} (nog een bezoek), {@code day1}, {@code day7} of {@code day30}
     *                 (minstens zoveel dagen na de eerste keer nog gespeeld)
     * @param eligible spelers die lang genoeg geleden begonnen om dit te kunnen halen
     */
    public record Step(String key, long eligible, long count) {
    }

    /** @param lastActivity laatste bezigheid, of {@code null} als die niet bekend is */
    public record Stopped(String uuid, String name, boolean bot, long lastSeen, long playtimeMs,
                          long sessions, String lastActivity, boolean afterDeath) {
    }
}

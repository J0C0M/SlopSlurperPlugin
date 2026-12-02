package com.slopslurper.plugin.storage;

import java.util.List;

/**
 * Stand van de server op één moment, zoals hij in {@code server_samples} komt. Geeft context bij
 * de spelersdata: minder minen bij lage TPS, meer vechten 's nachts, ...
 *
 * @param intervalMs    hoeveel tijd deze rij vertegenwoordigt (de tijd tot de volgende meting)
 * @param tps           ticks per seconde, gemiddeld over de laatste minuut (20 is perfect)
 * @param mspt          milliseconden per tick, gemiddeld (onder 50 houdt de server het bij)
 */
public record ServerSample(long createdAt, long intervalMs, double tps, double mspt, int playersOnline, List<World> worlds) {

    /**
     * @param time      tijd van de dag in ticks (0 = zonsopgang, 6000 = middag, 13000 = nacht)
     * @param storm     regen of sneeuw
     * @param thunder   onweer
     */
    public record World(String name, long time, boolean storm, boolean thunder, int players) {
    }
}

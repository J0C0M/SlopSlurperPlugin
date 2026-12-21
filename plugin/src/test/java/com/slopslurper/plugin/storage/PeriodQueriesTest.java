package com.slopslurper.plugin.storage;

import com.slopslurper.plugin.storage.stats.CountEntry;
import com.slopslurper.plugin.storage.stats.PlayerSummary;
import com.slopslurper.plugin.storage.stats.Retention;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** De queries met een periode, op een echte (tijdelijke) SQLite-database. */
class PeriodQueriesTest {

    private static final long MINUTE = 60_000L, HOUR = 60 * MINUTE, DAY = 24 * HOUR;

    private static final UUID ANNA = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID BAS = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID BOT = UUID.fromString("33333333-3333-3333-8333-333333333333"); // versie 3

    @TempDir
    File folder;

    private SqliteDataStore store;
    private final long now = System.currentTimeMillis();

    @BeforeEach
    void open() throws Exception {
        store = new SqliteDataStore(folder, Logger.getAnonymousLogger());
        store.open();
    }

    @AfterEach
    void close() {
        store.close();
    }

    private void session(UUID player, String name, long start, long end, long afkMs) {
        store.saveSession(new SessionRecord(UUID.randomUUID().toString(), player, name, start, end, end, afkMs, "DISCONNECTED"));
    }

    private void event(String type, UUID player, String name, String subtype, long time) {
        store.recordEvent(GameEvent.of(type).player(player, name).subtype(subtype).world("world").time(time).build());
    }

    @Test
    void teltAlleenEventsInDePeriode() throws Exception {
        event(EventTypes.BLOCK_BREAK, ANNA, "Anna", "STONE", now - 10 * DAY);
        event(EventTypes.BLOCK_BREAK, ANNA, "Anna", "STONE", now - 2 * DAY);
        event(EventTypes.BLOCK_BREAK, ANNA, "Anna", "DIRT", now - DAY);
        event(EventTypes.BLOCK_BREAK, BOT, "Bot_1", "DIRT", now - DAY);

        assertEquals(4, store.getOverview(10, PlayerFilter.ALL, Period.ALL).get().totalBreaks());
        var week = store.getOverview(10, PlayerFilter.REAL, Period.since(now - 7 * DAY)).get();
        assertEquals(2, week.totalBreaks());
        assertEquals(1, week.playerCount());
        var before = store.getOverview(10, PlayerFilter.REAL, new Period(now - 14 * DAY, now - 7 * DAY)).get();
        assertEquals(List.of(new CountEntry("STONE", 1)), before.topBlocks());
    }

    @Test
    void grensVanDePeriodeTeltEenKeer() throws Exception {
        event(EventTypes.BLOCK_BREAK, ANNA, "Anna", "STONE", now - DAY);
        assertEquals(1, store.getOverview(10, PlayerFilter.ALL, Period.since(now - DAY)).get().totalBreaks());
        assertEquals(0, store.getOverview(10, PlayerFilter.ALL, new Period(now - 2 * DAY, now - DAY)).get().totalBreaks());
    }

    @Test
    void sessieDieHalfInDePeriodeValtTeltVoorDatStuk() throws Exception {
        long edge = now - DAY;
        session(ANNA, "Anna", edge - HOUR, edge + 3 * HOUR, 2 * HOUR);
        event(EventTypes.BLOCK_BREAK, ANNA, "Anna", "STONE", edge + HOUR);

        var after = store.getOverview(10, PlayerFilter.ALL, Period.since(edge)).get();
        assertEquals(3 * HOUR, after.playtimeMs());
        assertEquals(90 * MINUTE, after.afkMs());
        assertEquals(3 * HOUR, after.topPlayers().get(0).playtimeMs());
        var before = store.getOverview(10, PlayerFilter.ALL, new Period(edge - DAY, edge)).get();
        assertEquals(HOUR, before.playtimeMs());
        assertEquals(30 * MINUTE, before.afkMs());
        assertEquals(4 * HOUR, store.getOverview(10, PlayerFilter.ALL, Period.ALL).get().playtimeMs());
    }

    @Test
    void spelerZonderDataInDePeriodeBestaatWel() throws Exception {
        event(EventTypes.BLOCK_BREAK, ANNA, "Anna", "STONE", now - 10 * DAY);
        PlayerSummary p = store.getPlayer(ANNA, 10, Period.since(now - DAY)).get().orElseThrow().player();
        assertEquals("Anna", p.name());
        assertEquals(0, p.totalBreaks());
        assertEquals(now - 10 * DAY, p.lastActive());
        assertTrue(store.getPlayer(BAS, 10, Period.ALL).get().isEmpty());
    }

    @Test
    void alleQueriesWerkenMetEenBegrensdePeriode() throws Exception {
        session(ANNA, "Anna", now - 3 * HOUR, now - HOUR, 0);
        event(EventTypes.BLOCK_BREAK, ANNA, "Anna", "STONE", now - 2 * HOUR);
        event(EventTypes.BLOCK_BREAK, BAS, "Bas", "STONE", now - 2 * HOUR);
        store.recordPosition(new PositionSample(ANNA, "world", -1, 60, 17, "PLAINS", true, null, "SURVIVAL",
                List.of(BAS), 10_000, now - 2 * HOUR));
        store.recordPosition(new PositionSample(ANNA, "world", 100, 60, 17, "PLAINS", true, null, "SURVIVAL",
                List.of(BAS), 10_000, now - 5 * DAY));
        Period period = new Period(now - DAY, now);

        var heat = store.getPositionHeatmap(ANNA, "world", PlayerFilter.ALL, period).get();
        assertEquals(1, heat.size());
        assertEquals(-1, heat.get(0).chunkX());
        var detail = store.getPlayer(ANNA, 10, period).get().orElseThrow();
        assertEquals(List.of(new CountEntry("Bas", 10_000)), detail.places().companions());
        assertEquals(10_000, detail.places().sampledMs());
        assertEquals(1, detail.sessions().size());
        for (UUID player : new UUID[]{ANNA, null}) {
            var stats = store.getStats(player, 10, period, PlayerFilter.ALL).get();
            assertEquals(1, stats.sessions());
            assertEquals(2 * HOUR, stats.playtimeMs());
            assertEquals(1, stats.intervals().size());
            store.getActivity(player, period, PlayerFilter.ALL).get();
        }
        assertEquals(List.of(new CountEntry("Anna + Bas", 10_000)),
                store.getStats(null, 10, period, PlayerFilter.ALL).get().social().pairs());
        assertEquals(2, store.getPlayers(PlayerFilter.REAL, period).get().size());
        store.getServerStats(period, PlayerFilter.ALL).get();
        store.getServerStats(Period.ALL, PlayerFilter.ALL).get();
    }

    @Test
    void ongeldigePeriodeWordtGeweigerd() {
        assertThrows(IllegalArgumentException.class, () -> new Period(10, 10));
        assertThrows(IllegalArgumentException.class, () -> new Period(-1, 10));
    }

    @Test
    void nieuwEnTerugkerend() throws Exception {
        session(ANNA, "Anna", now - 40 * DAY, now - 40 * DAY + HOUR, 0);
        session(ANNA, "Anna", now - 2 * DAY, now - 2 * DAY + HOUR, 0);
        session(BAS, "Bas", now - 3 * DAY, now - 3 * DAY + HOUR, 0);
        session(BAS, "Bas", now - 3 * DAY + HOUR + MINUTE, now - 3 * DAY + 2 * HOUR, 0); // opnieuw ingelogd
        session(BOT, "Bot_1", now - DAY, now - DAY + HOUR, 0);

        Retention r = store.getRetention(10, PlayerFilter.REAL, Period.since(now - 7 * DAY)).get();
        assertEquals(2, r.active());
        assertEquals(1, r.newPlayers());
        assertEquals(1, r.returning());
        assertEquals(now - 40 * DAY, r.firstSeen());
        assertEquals(List.of(
                new Retention.Step("again", 2, 1),
                new Retention.Step("day1", 2, 1),
                new Retention.Step("day7", 1, 1),
                new Retention.Step("day30", 1, 1)), r.steps());
        assertEquals(0, r.stopped());
    }

    @Test
    void gestopteSpelersMetLaatsteBezigheidEnDood() throws Exception {
        long end = now - 10 * DAY;
        session(ANNA, "Anna", end - 20 * MINUTE, end, 0);
        event(EventTypes.DEATH, ANNA, "Anna", "ZOMBIE", end - MINUTE);
        session(BAS, "Bas", end - DAY, end - DAY + 5 * MINUTE, 0);
        store.getOverview(1, PlayerFilter.ALL, Period.ALL).get(); // wegschrijven
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + new File(folder, "data.db").getAbsolutePath());
             Statement st = c.createStatement()) {
            long minute = end / MINUTE * MINUTE;
            st.execute("INSERT INTO activity_minutes VALUES ('" + ANNA + "', " + (minute - 3 * MINUTE) + ", 'mining'), "
                    + "('" + ANNA + "', " + (minute - 2 * MINUTE) + ", 'mining'), "
                    + "('" + ANNA + "', " + (minute - MINUTE) + ", 'combat'), ('" + ANNA + "', " + minute + ", 'afk')");
        }

        Retention r = store.getRetention(10, PlayerFilter.ALL, Period.ALL).get();
        assertEquals(2, r.stopped());
        assertEquals(1, r.stoppedByDeath());
        assertEquals(List.of(new CountEntry("mining", 1)), r.stoppedActivity());
        assertEquals(1, r.stoppedPlaytime().stream().filter(e -> e.key().equals("<10m")).findFirst().orElseThrow().amount());
        assertEquals("Anna", r.recentlyStopped().get(0).name());
        assertTrue(r.recentlyStopped().get(0).afterDeath());
        assertFalse(r.recentlyStopped().get(1).afterDeath());
    }
}

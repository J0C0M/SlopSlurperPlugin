package com.slopslurper.plugin.storage;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Een mislukte schrijfactie mag geen data kosten. */
class FailedWriteTest {

    private static final UUID ANNA = UUID.fromString("11111111-1111-4111-8111-111111111111");

    @TempDir
    File folder;

    private SqliteDataStore store;
    private final long now = System.currentTimeMillis();

    @BeforeEach
    void open() throws Exception {
        Logger logger = Logger.getAnonymousLogger();
        logger.setLevel(Level.OFF); // de fouten hieronder zijn expres
        store = new SqliteDataStore(folder, logger);
        store.retryDelayMs = 0;
        store.open();
    }

    @AfterEach
    void close() {
        store.close();
    }

    /** Aparte verbinding, zoals een ander programma dat de database open heeft. */
    private Connection connect() throws SQLException {
        return DriverManager.getConnection("jdbc:sqlite:" + new File(folder, "data.db").getAbsolutePath());
    }

    private void sql(String sql) throws SQLException {
        try (Connection c = connect(); Statement st = c.createStatement()) {
            st.execute(sql);
        }
    }

    private long count(String sql) throws SQLException {
        try (Connection c = connect(); Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            return rs.getLong(1);
        }
    }

    /** Laat de store schrijven en wacht tot dat klaar is. */
    private void flush() throws Exception {
        store.flushAsync();
        store.getRetention(1, PlayerFilter.ALL, Period.ALL).get(); // leest alleen sessions
    }

    private GameEvent.Builder event(String subtype) {
        return GameEvent.of(EventTypes.BLOCK_BREAK).player(ANNA, "Anna").subtype(subtype).time(now);
    }

    private void session(long lastSeen, Long ended) {
        store.saveSession(new SessionRecord("s1", ANNA, "Anna", now - 1000, lastSeen, ended, 0, null));
    }

    @Test
    void allesWordtAlsnogEenKeerOpgeslagen() throws Exception {
        sql("ALTER TABLE events RENAME TO weg");
        store.recordEvent(event("STONE").build());
        session(now, null);
        store.recordPosition(new PositionSample(ANNA, "world", 1, 2, 3, null, null, null, null, List.of(), 10_000, now));
        flush();
        assertEquals(0, count("SELECT COUNT(*) FROM sessions")); // hele transactie teruggedraaid
        store.recordEvent(event("DIRT").build());
        session(now + 5000, now + 5000L);
        flush();

        sql("ALTER TABLE weg RENAME TO events");
        flush();
        flush();
        assertEquals(1, count("SELECT COUNT(*) FROM events WHERE subtype = 'STONE'"));
        assertEquals(1, count("SELECT COUNT(*) FROM events WHERE subtype = 'DIRT'"));
        assertEquals(1, count("SELECT COUNT(*) FROM position_samples"));
        assertEquals(now + 5000, count("SELECT ended_at FROM sessions WHERE id = 's1'")); // nieuwste stand wint
    }

    @Test
    void vergrendeldeDatabaseKostGeenData() throws Exception {
        store.retryDelayMs = 500; // elke poging wacht seconden op het slot: één is genoeg
        try (Connection c = connect(); Statement st = c.createStatement()) {
            st.execute("BEGIN IMMEDIATE");
            store.recordEvent(event("STONE").build());
            flush();
            st.execute("ROLLBACK");
        }
        Thread.sleep(600);
        flush();
        assertEquals(1, count("SELECT COUNT(*) FROM events"));
    }

    @Test
    void kapotteRijHoudtDeRestNietTegen() throws Exception {
        store.recordEvent(event("VOOR").build());
        store.recordEvent(event("NAN").value(Double.NaN).build()); // wordt NULL, en value is NOT NULL
        store.recordEvent(event("META").meta("x", Double.NaN).build()); // geen geldige JSON
        store.recordEvent(event("NA").build());
        flush();
        assertEquals(2, count("SELECT COUNT(*) FROM events"));
        assertEquals(2, count("SELECT COUNT(*) FROM events WHERE subtype IN ('VOOR', 'NA')"));
    }

    @Test
    void bijTeVeelDataVervaltDeOudste() throws Exception {
        store.maxUnsavedRows = 2;
        sql("ALTER TABLE events RENAME TO weg");
        for (String subtype : List.of("A", "B", "C")) {
            store.recordEvent(event(subtype).build());
            flush();
        }
        sql("ALTER TABLE weg RENAME TO events");
        flush();
        assertEquals(2, count("SELECT COUNT(*) FROM events WHERE subtype IN ('B', 'C')"));
        assertEquals(2, count("SELECT COUNT(*) FROM events"));
    }

    @Test
    void indelenWachtOpOntbrekendeData() throws Exception {
        long minute = now / 60_000 * 60_000 - 10 * 60_000;
        sql("ALTER TABLE position_samples RENAME TO weg");
        store.saveSession(new SessionRecord("s1", ANNA, "Anna", minute - 60_000, minute + 120_000, minute + 120_000L, 0, null));
        store.recordPosition(new PositionSample(ANNA, "world", 1, 2, 3, null, null, null, null, List.of(), 10_000, minute));
        store.updateActivityAsync(0);
        flush();
        assertEquals(0, count("SELECT COUNT(*) FROM activity_progress"));

        sql("ALTER TABLE weg RENAME TO position_samples");
        store.updateActivityAsync(0);
        flush();
        assertEquals(1, count("SELECT COUNT(*) FROM activity_minutes WHERE minute = " + minute));
    }

    @Test
    void afsluitenSlaatBewaardeDataNogOp() throws Exception {
        store.retryDelayMs = 60_000; // ook als de volgende poging nog niet aan de beurt is
        sql("ALTER TABLE events RENAME TO weg");
        store.recordEvent(event("STONE").build());
        flush();
        sql("ALTER TABLE weg RENAME TO events");
        store.close();
        assertEquals(1, count("SELECT COUNT(*) FROM events"));
        store = new SqliteDataStore(folder, Logger.getAnonymousLogger());
        store.open();
    }
}

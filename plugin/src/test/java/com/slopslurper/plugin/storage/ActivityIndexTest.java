package com.slopslurper.plugin.storage;

import com.slopslurper.plugin.activity.Activity;
import com.slopslurper.plugin.activity.ActivityClassifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Van events in de database naar activiteiten per minuut en het rapport. */
class ActivityIndexTest {

    private static final UUID ANNA = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final long MINUTE = 60_000L;

    @TempDir
    File folder;

    /** Begin van een minuut, een kwartier geleden. */
    private final long start = ActivityIndexer.floor(System.currentTimeMillis()) - 15 * MINUTE;

    /** Minuut 0: drie ruilen. Minuut 1: alleen oogsten (zonder het blok-event). Minuut 2: niets. */
    @BeforeEach
    void data() throws Exception {
        SqliteDataStore store = new SqliteDataStore(folder, Logger.getAnonymousLogger());
        store.open();
        store.saveSession(new SessionRecord(UUID.randomUUID().toString(), ANNA, "Anna", start, start + 3 * MINUTE,
                start + 3 * MINUTE, 0, "DISCONNECTED"));
        for (int i = 0; i < 3; i++) {
            event(store, EventTypes.TRADE, "BREAD", start + 10_000 + i);
        }
        event(store, EventTypes.HARVEST, "WHEAT", start + MINUTE + 10_000);
        store.close();
    }

    private static void event(SqliteDataStore store, String type, String subtype, long time) {
        store.recordEvent(GameEvent.of(type).player(ANNA, "Anna").subtype(subtype).world("world").time(time).build());
    }

    private Connection connect() throws Exception {
        return DriverManager.getConnection("jdbc:sqlite:" + new File(folder, "data.db"));
    }

    private static void index(Connection c) throws Exception {
        ActivityIndexer indexer = new ActivityIndexer(c);
        while (indexer.step(System.currentTimeMillis())) {
            // volgende blok
        }
    }

    private static String activity(Connection c, long minute) throws Exception {
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT activity FROM activity_minutes WHERE minute = " + minute)) {
            return rs.next() ? rs.getString(1) : null;
        }
    }

    @Test
    void ruilenEnOogstenKomenInDeIndeling() throws Exception {
        try (Connection c = connect()) {
            index(c);
            assertEquals("trading", activity(c, start));
            assertEquals("farming", activity(c, start + MINUTE));
            assertEquals("other", activity(c, start + 2 * MINUTE));
        }
    }

    @Test
    void oudeIndelingWordtOvergedaanBijNieuweRegels() throws Exception {
        try (Connection c = connect(); Statement st = c.createStatement()) {
            index(c);
            st.execute("UPDATE activity_minutes SET activity = 'other'");
            st.execute("UPDATE activity_progress SET version = " + (ActivityClassifier.VERSION - 1));
            index(c);
            assertEquals("trading", activity(c, start));
        }
    }

    @Test
    void rapportToontHandelen() throws Exception {
        try (Connection c = connect()) {
            index(c);
            File report = new RunReport(c).write(new File(folder, "reports"), start, start + 3 * MINUTE, "test");
            String text = Files.readString(report.toPath());
            assertTrue(text.contains("handelen 33% (1 min)"), text);
            assertTrue(text.contains("|HL."), text);
            assertTrue(text.contains("3 trade"), text);
        }
    }

    @Test
    void elkEventTypeUitDeLijstGeeftPunten() {
        for (String type : ActivityClassifier.EVENT_TYPES) {
            String subtype = type.equals("interact") ? "FURNACE" : "STONE";
            var minute = new ActivityClassifier.Minute(List.of(new ActivityClassifier.Event(type, subtype, 10)),
                    List.of(), 0);
            assertTrue(ActivityClassifier.classify(minute) != Activity.OTHER, type);
        }
        assertTrue(ActivityClassifier.EVENT_TYPES.containsAll(Set.of("trade", "harvest", "plant", "fertilize")));
    }
}

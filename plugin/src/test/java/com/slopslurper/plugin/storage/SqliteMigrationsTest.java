package com.slopslurper.plugin.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqliteMigrationsTest {

    @TempDir
    File folder;

    private static long number(Statement st, String sql) throws SQLException {
        try (ResultSet rs = st.executeQuery(sql)) {
            return rs.getLong(1);
        }
    }

    /** Een database van vóór er migraties waren: alleen block_breaks, zonder schema_version. */
    @Test
    void vanDeOudsteDatabaseNaarDeNieuwste() throws Exception {
        File db = new File(folder, "data.db");
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db); Statement st = c.createStatement()) {
            st.execute("CREATE TABLE block_breaks (id INTEGER PRIMARY KEY AUTOINCREMENT, player_uuid TEXT NOT NULL, "
                    + "player_name TEXT NOT NULL, block_type TEXT NOT NULL, world TEXT NOT NULL, x INTEGER NOT NULL, "
                    + "y INTEGER NOT NULL, z INTEGER NOT NULL, tool TEXT NOT NULL, game_mode TEXT NOT NULL, broken_at INTEGER NOT NULL)");
            st.execute("INSERT INTO block_breaks (player_uuid, player_name, block_type, world, x, y, z, tool, game_mode, broken_at) "
                    + "VALUES ('11111111-1111-4111-8111-111111111111', 'Anna', 'STONE', 'world', 1, 2, 3, 'HAND', 'SURVIVAL', 1000)");
        }

        SqliteDataStore store = new SqliteDataStore(folder, Logger.getAnonymousLogger());
        store.open();
        try {
            var overview = store.getOverview(10, PlayerFilter.ALL, Period.ALL).get();
            assertEquals(1, overview.totalBreaks());
            assertEquals("Anna", overview.topPlayers().get(0).name());
        } finally {
            store.close();
        }

        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db); Statement st = c.createStatement()) {
            int newest = SqliteMigrations.MIGRATIONS.get(SqliteMigrations.MIGRATIONS.size() - 1).version();
            assertEquals(newest, number(st, "SELECT MAX(version) FROM schema_version"));
            assertEquals(newest, SqliteMigrations.MIGRATIONS.size()); // versies lopen door, zonder gaten
        }
        assertTrue(new File(folder, "data.db.backup-v0").exists());
    }

    /** Een database van vóór de nieuwe indexen (versie 8) houdt zijn data en krijgt eerst een backup. */
    @Test
    void indexenOpBestaandeData() throws Exception {
        File db = new File(folder, "data.db");
        Logger logger = Logger.getAnonymousLogger();
        String url = "jdbc:sqlite:" + db;
        try (Connection c = DriverManager.getConnection(url)) {
            SqliteMigrations.migrate(c, db, logger);
        }
        try (Connection c = DriverManager.getConnection(url); Statement st = c.createStatement()) {
            st.execute("DROP INDEX idx_events_type_time");
            st.execute("DROP INDEX idx_positions_time");
            st.execute("CREATE INDEX idx_events_type_player ON events(type, player_uuid, subtype)");
            st.execute("CREATE INDEX idx_positions_world ON position_samples(world, x, z)");
            st.execute("DELETE FROM schema_version WHERE version > 8");
            st.execute("INSERT INTO events (type, created_at) VALUES ('block_break', 1)");
        }

        try (Connection c = DriverManager.getConnection(url)) {
            SqliteMigrations.migrate(c, db, logger);
        }

        try (Connection c = DriverManager.getConnection(url); Statement st = c.createStatement()) {
            assertEquals(1, number(st, "SELECT COUNT(*) FROM events"));
            assertEquals(2, number(st, "SELECT COUNT(*) FROM sqlite_master WHERE name IN ('idx_events_type_time', 'idx_positions_time')"));
            assertEquals(0, number(st, "SELECT COUNT(*) FROM sqlite_master WHERE name IN ('idx_events_type_player', 'idx_positions_world')"));
            assertTrue(new File(folder, "data.db.backup-v8").exists());
        }
    }
}

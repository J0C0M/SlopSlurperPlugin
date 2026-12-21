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

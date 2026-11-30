package com.slopslurper.plugin.storage;

import com.slopslurper.plugin.activity.Activity;
import com.slopslurper.plugin.activity.ActivityClassifier;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Vult {@code activity_minutes}: voor elke minuut dat een speler online was één activiteit
 * (zie {@link ActivityClassifier}).
 *
 * Werkt in blokken van {@link #CHUNK_MS} vanaf een watermerk in {@code activity_progress}. Zo
 * wordt bij de eerste start alle oude data ingedeeld, en daarna steeds alleen het nieuwe stuk.
 * Is {@link ActivityClassifier#VERSION} veranderd, dan begint hij opnieuw.
 *
 * Draait alleen op de databasethread van {@link SqliteDataStore}.
 */
final class ActivityIndexer {

    static final long MINUTE = 60_000;
    static final long CHUNK_MS = 6 * 60 * MINUTE;

    /** Een minuut telt als online bij minstens zoveel speeltijd erin. */
    private static final long ONLINE_MS = 30_000;

    /** Een sample die zo kort voor een minuut ligt, telt mee voor de afstand in die minuut. */
    private static final long SAMPLE_GAP_MS = 30_000;

    /** Alleen deze events zeggen iets over de bezigheid (zie {@link ActivityClassifier#scores}). */
    private static final String TYPES = "'block_break', 'block_place', 'mob_kill', 'pvp_kill', 'damage_dealt', "
            + "'craft', 'smelt', 'enchant', 'anvil', 'brew', 'interact', 'fish'";

    private final Connection connection;

    ActivityIndexer(Connection connection) {
        this.connection = connection;
    }

    /**
     * Deelt het volgende blok in, tot hooguit {@code upTo} (epoch ms).
     *
     * @return {@code true} als er daarna nog meer te doen is
     */
    boolean step(long upTo) throws SQLException {
        upTo = floor(upTo);
        long from = progress();
        long to = Math.min(upTo, from + CHUNK_MS);
        if (from >= to) {
            return false;
        }
        boolean autoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            Map<String, TreeMap<Long, Bucket>> players = onlineMinutes(from, to);
            addEvents(players, from, to);
            addSamples(players, from, to);
            addAfk(players, from, to);
            save(players);
            try (PreparedStatement ps = connection.prepareStatement(
                    "UPDATE activity_progress SET classified_until = ? WHERE id = 1")) {
                ps.setLong(1, to);
                ps.executeUpdate();
            }
            connection.commit();
        } catch (SQLException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(autoCommit);
        }
        return to < upTo;
    }

    /** Waar het indelen gebleven is. Bij nieuwe regels: alles weg en opnieuw vanaf de eerste sessie. */
    private long progress() throws SQLException {
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT version, classified_until FROM activity_progress WHERE id = 1")) {
            if (rs.next() && rs.getInt(1) == ActivityClassifier.VERSION) {
                return rs.getLong(2);
            }
        }
        long start;
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT MIN(started_at) FROM sessions")) {
            start = rs.next() && rs.getObject(1) != null ? floor(rs.getLong(1)) : floor(System.currentTimeMillis());
        }
        try (Statement st = connection.createStatement()) {
            st.execute("DELETE FROM activity_minutes");
            st.execute("DELETE FROM activity_progress");
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO activity_progress (id, version, classified_until) VALUES (1, ?, ?)")) {
            ps.setInt(1, ActivityClassifier.VERSION);
            ps.setLong(2, start);
            ps.executeUpdate();
        }
        return start;
    }

    /** Wat we per minuut verzamelen voor de classifier. */
    private static final class Bucket {
        final List<ActivityClassifier.Event> events = new ArrayList<>();
        final List<ActivityClassifier.Sample> samples = new ArrayList<>();
        long afkMs;
    }

    private Map<String, TreeMap<Long, Bucket>> onlineMinutes(long from, long to) throws SQLException {
        Map<String, TreeMap<Long, Bucket>> players = new HashMap<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT player_uuid, started_at, COALESCE(ended_at, last_seen_at) FROM sessions "
                        + "WHERE started_at < ? AND COALESCE(ended_at, last_seen_at) > ?")) {
            ps.setLong(1, to);
            ps.setLong(2, from);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long start = rs.getLong(2), end = rs.getLong(3);
                    TreeMap<Long, Bucket> minutes = players.computeIfAbsent(rs.getString(1), k -> new TreeMap<>());
                    for (long m = Math.max(floor(start), from); m < Math.min(end, to); m += MINUTE) {
                        if (overlap(start, end, m, m + MINUTE) >= ONLINE_MS) {
                            minutes.computeIfAbsent(m, k -> new Bucket());
                        }
                    }
                }
            }
        }
        return players;
    }

    private void addEvents(Map<String, TreeMap<Long, Bucket>> players, long from, long to) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT player_uuid, type, subtype, COALESCE(json_extract(meta, '$.count'), 1), created_at FROM events "
                        + "WHERE created_at >= ? AND created_at < ? AND player_uuid IS NOT NULL AND type IN (" + TYPES + ")")) {
            ps.setLong(1, from);
            ps.setLong(2, to);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Bucket b = bucket(players, rs.getString(1), rs.getLong(5));
                    if (b != null) {
                        b.events.add(new ActivityClassifier.Event(rs.getString(2), rs.getString(3), rs.getInt(4)));
                    }
                }
            }
        }
    }

    private void addSamples(Map<String, TreeMap<Long, Bucket>> players, long from, long to) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT player_uuid, world, x, z, created_at FROM position_samples "
                        + "WHERE created_at >= ? AND created_at < ? ORDER BY player_uuid, created_at")) {
            ps.setLong(1, from - SAMPLE_GAP_MS);
            ps.setLong(2, to);
            try (ResultSet rs = ps.executeQuery()) {
                String lastPlayer = null;
                ActivityClassifier.Sample last = null;
                long lastTime = 0;
                while (rs.next()) {
                    String player = rs.getString(1);
                    long time = rs.getLong(5);
                    ActivityClassifier.Sample sample = new ActivityClassifier.Sample(rs.getString(2), rs.getInt(3), rs.getInt(4));
                    Bucket b = time >= from ? bucket(players, player, time) : null;
                    if (b != null) {
                        // De vorige sample hoort er ook bij, anders mis je de stap over de minuutgrens
                        if (b.samples.isEmpty() && player.equals(lastPlayer) && time - lastTime <= SAMPLE_GAP_MS) {
                            b.samples.add(last);
                        }
                        b.samples.add(sample);
                    }
                    lastPlayer = player;
                    last = sample;
                    lastTime = time;
                }
            }
        }
    }

    /**
     * AFK-periodes. Een afgeronde periode staat in {@code afk_end} (einde = tijd, duur = value).
     * Een {@code afk_start} zonder einde loopt nog (of de server crashte) en telt tot {@code to}.
     */
    private void addAfk(Map<String, TreeMap<Long, Bucket>> players, long from, long to) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("""
                SELECT player_uuid, created_at - value, created_at FROM events
                WHERE type = 'afk_end' AND created_at > ? AND created_at - value < ?
                UNION ALL
                SELECT s.player_uuid, s.created_at, ? FROM events s
                WHERE s.type = 'afk_start' AND s.created_at < ?
                  AND NOT EXISTS (SELECT 1 FROM events e WHERE e.type = 'afk_end'
                                  AND e.player_uuid = s.player_uuid AND e.created_at >= s.created_at)""")) {
            ps.setLong(1, from);
            ps.setLong(2, to);
            ps.setLong(3, to);
            ps.setLong(4, to);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    TreeMap<Long, Bucket> minutes = players.get(rs.getString(1));
                    if (minutes == null) {
                        continue;
                    }
                    long start = rs.getLong(2), end = rs.getLong(3);
                    for (Map.Entry<Long, Bucket> m : minutes.subMap(floor(start), true, end, false).entrySet()) {
                        m.getValue().afkMs += overlap(start, end, m.getKey(), m.getKey() + MINUTE);
                    }
                }
            }
        }
    }

    private void save(Map<String, TreeMap<Long, Bucket>> players) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT OR REPLACE INTO activity_minutes (player_uuid, minute, activity) VALUES (?, ?, ?)")) {
            for (Map.Entry<String, TreeMap<Long, Bucket>> player : players.entrySet()) {
                List<Long> times = new ArrayList<>(player.getValue().keySet());
                Activity[] activities = new Activity[times.size()];
                int i = 0;
                for (Bucket b : player.getValue().values()) {
                    activities[i++] = ActivityClassifier.classify(new ActivityClassifier.Minute(b.events, b.samples, b.afkMs));
                }
                smoothRuns(times, activities);
                for (i = 0; i < activities.length; i++) {
                    ps.setString(1, player.getKey());
                    ps.setLong(2, times.get(i));
                    ps.setString(3, activities[i].key());
                    ps.addBatch();
                }
            }
            ps.executeBatch();
        }
    }

    /** Gladstrijken per aaneengesloten stuk online-minuten, niet over een pauze heen. */
    private static void smoothRuns(List<Long> times, Activity[] activities) {
        int start = 0;
        for (int i = 1; i <= activities.length; i++) {
            if (i == activities.length || times.get(i) - times.get(i - 1) != MINUTE) {
                Activity[] run = java.util.Arrays.copyOfRange(activities, start, i);
                ActivityClassifier.smooth(run);
                System.arraycopy(run, 0, activities, start, run.length);
                start = i;
            }
        }
    }

    /**
     * De minuut van dit tijdstip, als de speler toen online was. Een event in een minuut die net
     * niet als online telt (bijv. totalen die bij uitloggen worden weggeschreven), gaat naar de
     * minuut ervoor.
     */
    private static Bucket bucket(Map<String, TreeMap<Long, Bucket>> players, String player, long time) {
        TreeMap<Long, Bucket> minutes = players.get(player);
        if (minutes == null) {
            return null;
        }
        Bucket b = minutes.get(floor(time));
        return b != null ? b : minutes.get(floor(time) - MINUTE);
    }

    private static long overlap(long start, long end, long from, long to) {
        return Math.max(0, Math.min(end, to) - Math.max(start, from));
    }

    static long floor(long time) {
        return Math.floorDiv(time, MINUTE) * MINUTE;
    }
}

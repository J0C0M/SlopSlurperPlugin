package com.slopslurper.plugin.storage;

import com.slopslurper.plugin.storage.stats.CountEntry;
import com.slopslurper.plugin.storage.stats.Retention;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Berekent uit de sessies wie er terugkomt, en wat spelers deden voordat ze stopten. */
final class RetentionReport {

    /** Zo lang weg telt als gestopt. */
    static final int STOPPED_AFTER_DAYS = 7;

    /** Korter weg dan dit is opnieuw inloggen, geen nieuw bezoek. */
    private static final long NEW_VISIT_GAP_MS = TimeUnit.HOURS.toMillis(1);

    /** De laatste bezigheid is wat iemand het meest deed in dit laatste stuk van zijn laatste sessie. */
    private static final long LAST_ACTIVITY_MS = TimeUnit.MINUTES.toMillis(15);

    /** Zo kort voor het uitloggen telt een dood als mogelijke reden om te stoppen. */
    private static final long AFTER_DEATH_MS = TimeUnit.MINUTES.toMillis(5);

    private final Connection connection;

    RetentionReport(Connection connection) {
        this.connection = connection;
    }

    /** Alles over één speler, opgebouwd uit zijn sessies op volgorde. */
    private static final class Visits {
        final String uuid;
        String name;
        long first, lastStart, lastSeen, playtime, sessions;
        boolean cameAgain, inPeriod;

        Visits(String uuid, long first) {
            this.uuid = uuid;
            this.first = first;
        }
    }

    Retention build(PlayerFilter filter, Period period, long now, int limit) throws SQLException {
        List<Visits> players = visits(filter, period);

        List<Visits> active = players.stream().filter(v -> v.inPeriod).toList();
        long fresh = active.stream().filter(v -> v.first >= period.from()).count();

        List<Retention.Step> steps = new ArrayList<>();
        steps.add(new Retention.Step("again", players.size(), players.stream().filter(v -> v.cameAgain).count()));
        for (int days : new int[]{1, 7, 30}) {
            long wait = TimeUnit.DAYS.toMillis(days);
            steps.add(new Retention.Step("day" + days,
                    players.stream().filter(v -> now - v.first >= wait).count(),
                    players.stream().filter(v -> v.lastStart - v.first >= wait).count()));
        }

        List<Visits> stopped = players.stream()
                .filter(v -> now - v.lastSeen >= TimeUnit.DAYS.toMillis(STOPPED_AFTER_DAYS))
                .sorted(Comparator.comparingLong((Visits v) -> v.lastSeen).reversed())
                .toList();
        Map<String, Long> playtime = new LinkedHashMap<>();
        for (String bucket : List.of("<10m", "10-30m", "30-60m", "1-3h", "3h+")) {
            playtime.put(bucket, 0L);
        }
        Map<String, Long> activities = new LinkedHashMap<>();
        List<Retention.Stopped> recent = new ArrayList<>();
        long byDeath = 0;
        for (Visits v : stopped) {
            String activity = lastActivity(v);
            boolean died = diedAtTheEnd(v);
            playtime.merge(playtimeBucket(v.playtime), 1L, Long::sum);
            if (activity != null) {
                activities.merge(activity, 1L, Long::sum);
            }
            if (died) {
                byDeath++;
            }
            if (recent.size() < limit) {
                recent.add(new Retention.Stopped(v.uuid, v.name, PlayerFilter.isBot(UUID.fromString(v.uuid)),
                        v.lastSeen, v.playtime, v.sessions, activity, died));
            }
        }

        return new Retention(active.size(), fresh, active.size() - fresh, players.size(),
                players.stream().map(v -> v.first).min(Comparator.naturalOrder()).orElse(null), steps,
                stopped.size(), STOPPED_AFTER_DAYS,
                entries(playtime),
                entries(activities).stream().sorted(Comparator.comparingLong(CountEntry::amount).reversed()).toList(),
                byDeath, recent);
    }

    private List<Visits> visits(PlayerFilter filter, Period period) throws SQLException {
        List<Visits> result = new ArrayList<>();
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT player_uuid, player_name, started_at, "
                     + "COALESCE(ended_at, last_seen_at) FROM sessions WHERE 1 = 1" + filter.and("player_uuid")
                     + " ORDER BY player_uuid, started_at")) {
            Visits current = null;
            while (rs.next()) {
                String uuid = rs.getString(1);
                long start = rs.getLong(3), end = Math.max(start, rs.getLong(4));
                if (current == null || !current.uuid.equals(uuid)) {
                    current = new Visits(uuid, start);
                    result.add(current);
                } else if (start - current.lastSeen >= NEW_VISIT_GAP_MS) {
                    current.cameAgain = true;
                }
                current.name = rs.getString(2);
                current.lastStart = start;
                current.lastSeen = Math.max(current.lastSeen, end);
                current.playtime += end - start;
                current.sessions++;
                current.inPeriod |= end > period.from() && start < period.to();
            }
        }
        return result;
    }

    private String lastActivity(Visits v) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT activity FROM activity_minutes "
                + "WHERE player_uuid = ? AND minute >= ? AND minute <= ? AND activity <> 'afk' "
                + "GROUP BY activity ORDER BY COUNT(*) DESC, MAX(minute) DESC LIMIT 1")) {
            ps.setString(1, v.uuid);
            ps.setLong(2, Math.max(v.lastStart - 60_000, v.lastSeen - LAST_ACTIVITY_MS));
            ps.setLong(3, v.lastSeen);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    private boolean diedAtTheEnd(Visits v) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT 1 FROM events WHERE player_uuid = ? "
                + "AND created_at >= ? AND created_at <= ? AND type = '" + EventTypes.DEATH + "' LIMIT 1")) {
            ps.setString(1, v.uuid);
            ps.setLong(2, Math.max(v.lastStart, v.lastSeen - AFTER_DEATH_MS));
            ps.setLong(3, v.lastSeen);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static String playtimeBucket(long ms) {
        long minutes = TimeUnit.MILLISECONDS.toMinutes(ms);
        return minutes < 10 ? "<10m" : minutes < 30 ? "10-30m" : minutes < 60 ? "30-60m" : minutes < 180 ? "1-3h" : "3h+";
    }

    private static List<CountEntry> entries(Map<String, Long> counts) {
        return counts.entrySet().stream().map(e -> new CountEntry(e.getKey(), e.getValue())).toList();
    }
}

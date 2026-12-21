package com.slopslurper.plugin.storage;

import com.slopslurper.plugin.activity.Activity;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Tekstrapport van één serverrun (van opstarten tot afsluiten): per speler hoe lang hij online
 * was, waar hij die tijd aan besteedde, een tijdlijn per minuut en wat er gebeurde.
 * Komt in {@code plugins/SlopSlurperPlugin/reports/}.
 */
final class RunReport {

    /** Eén teken per activiteit in de tijdlijn. */
    private static final Map<Activity, Character> SYMBOL = new EnumMap<>(Map.of(
            Activity.MINING, 'M', Activity.GATHERING, 'Z', Activity.BUILDING, 'B', Activity.COMBAT, 'V',
            Activity.CRAFTING, 'C', Activity.FISHING, 'F', Activity.FARMING, 'L', Activity.EXPLORING, 'E',
            Activity.AFK, 'A', Activity.OTHER, '.'));

    private static final Map<Activity, String> LABEL = new EnumMap<>(Map.of(
            Activity.MINING, "mijnen", Activity.GATHERING, "verzamelen", Activity.BUILDING, "bouwen",
            Activity.COMBAT, "vechten", Activity.CRAFTING, "crafting", Activity.FISHING, "vissen",
            Activity.FARMING, "boeren", Activity.EXPLORING, "verkennen", Activity.AFK, "AFK", Activity.OTHER, "overig"));

    static {
        // Map.of kan er maar tien aan
        SYMBOL.put(Activity.TRADING, 'H');
        LABEL.put(Activity.TRADING, "handelen");
    }

    /** Zoveel minuten per regel in de tijdlijn. */
    private static final int LINE_MINUTES = 60;

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter FILE = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

    private final Connection connection;
    private final ZoneId zone = ZoneId.systemDefault();

    RunReport(Connection connection) {
        this.connection = connection;
    }

    private static final class PlayerRun {
        String name;
        boolean bot;
        long onlineMs;
        int sessions;
        final Map<Long, Activity> minutes = new LinkedHashMap<>();
        final Map<String, Long> counts = new LinkedHashMap<>();
        final List<String> deaths = new ArrayList<>();
    }

    /** Schrijft het rapport en geeft het bestand terug. */
    File write(File dir, long start, long end, String endReason) throws SQLException, IOException {
        Map<String, PlayerRun> players = new LinkedHashMap<>();
        try (PreparedStatement ps = connection.prepareStatement("""
                SELECT player_uuid, player_name, started_at, COALESCE(ended_at, last_seen_at) FROM sessions
                WHERE started_at < ? AND COALESCE(ended_at, last_seen_at) > ? ORDER BY started_at""")) {
            ps.setLong(1, end);
            ps.setLong(2, start);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    PlayerRun p = players.computeIfAbsent(rs.getString(1), k -> new PlayerRun());
                    p.name = rs.getString(2);
                    p.bot = PlayerFilter.isBot(UUID.fromString(rs.getString(1)));
                    p.onlineMs += Math.min(rs.getLong(4), end) - Math.max(rs.getLong(3), start);
                    p.sessions++;
                }
            }
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT player_uuid, minute, activity FROM activity_minutes WHERE minute >= ? AND minute < ? ORDER BY minute")) {
            ps.setLong(1, ActivityIndexer.floor(start));
            ps.setLong(2, end);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    PlayerRun p = players.get(rs.getString(1));
                    if (p != null) {
                        p.minutes.put(rs.getLong(2), Activity.valueOf(rs.getString(3).toUpperCase()));
                    }
                }
            }
        }
        try (PreparedStatement ps = connection.prepareStatement("""
                SELECT player_uuid, type, SUM(COALESCE(json_extract(meta, '$.count'), 1)) FROM events
                WHERE created_at >= ? AND created_at < ? AND type IN
                      ('block_break', 'block_place', 'mob_kill', 'pvp_kill', 'craft', 'smelt', 'fish', 'trade', 'sleep')
                GROUP BY player_uuid, type""")) {
            ps.setLong(1, start);
            ps.setLong(2, end);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    PlayerRun p = players.get(rs.getString(1));
                    if (p != null) {
                        p.counts.put(rs.getString(2), rs.getLong(3));
                    }
                }
            }
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT player_uuid, subtype, created_at FROM events WHERE type = 'death' AND created_at >= ? AND created_at < ? ORDER BY created_at")) {
            ps.setLong(1, start);
            ps.setLong(2, end);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    PlayerRun p = players.get(rs.getString(1));
                    if (p != null) {
                        p.deaths.add(time(rs.getLong(3)) + " " + rs.getString(2));
                    }
                }
            }
        }

        // Wie maar een paar seconden in deze run zat (bijv. een sessie die net voor de start eindigde), telt niet
        players.values().removeIf(p -> p.onlineMs < ActivityIndexer.MINUTE / 2);

        StringBuilder out = new StringBuilder();
        out.append("Serverrun ").append(dateTime(start)).append(" tot ").append(dateTime(end))
                .append(" (").append(duration(end - start)).append(", ").append(endReason).append(")\n");
        long bots = players.values().stream().filter(p -> p.bot).count();
        out.append(players.size()).append(" spelers, waarvan ").append(bots).append(" bots\n");
        if (players.isEmpty()) {
            out.append("\nNiemand online geweest.\n");
        }
        out.append("\nTijdlijn: één teken per minuut. ");
        for (Activity a : Activity.values()) {
            out.append(SYMBOL.get(a)).append(" = ").append(LABEL.get(a)).append(", ");
        }
        out.append("spatie = offline.\n");

        for (PlayerRun p : players.values()) {
            out.append("\n").append(p.name).append(p.bot ? " (bot)" : "").append(": ")
                    .append(duration(p.onlineMs)).append(" online in ").append(p.sessions)
                    .append(p.sessions == 1 ? " sessie" : " sessies").append("\n");
            appendShares(out, p);
            appendTimeline(out, p, start, end);
            if (!p.counts.isEmpty()) {
                out.append("  gebeurd: ");
                List<String> parts = new ArrayList<>();
                p.counts.forEach((type, n) -> parts.add(n + " " + type));
                out.append(String.join(", ", parts)).append("\n");
            }
            if (!p.deaths.isEmpty()) {
                out.append("  doden: ").append(String.join(", ", p.deaths)).append("\n");
            }
        }

        dir.mkdirs();
        File file = new File(dir, "server_" + FILE.format(Instant.ofEpochMilli(start).atZone(zone)) + ".txt");
        Files.writeString(file.toPath(), out.toString(), StandardCharsets.UTF_8);
        return file;
    }

    private static void appendShares(StringBuilder out, PlayerRun p) {
        if (p.minutes.isEmpty()) {
            out.append("  (nog niet ingedeeld)\n");
            return;
        }
        Map<Activity, Integer> count = new EnumMap<>(Activity.class);
        p.minutes.values().forEach(a -> count.merge(a, 1, Integer::sum));
        List<Map.Entry<Activity, Integer>> sorted = new ArrayList<>(count.entrySet());
        sorted.sort((x, y) -> y.getValue() - x.getValue());
        List<String> parts = new ArrayList<>();
        for (Map.Entry<Activity, Integer> e : sorted) {
            parts.add(LABEL.get(e.getKey()) + " " + Math.round(100.0 * e.getValue() / p.minutes.size()) + "% ("
                    + e.getValue() + " min)");
        }
        out.append("  ").append(String.join(", ", parts)).append("\n");
    }

    private void appendTimeline(StringBuilder out, PlayerRun p, long start, long end) {
        if (p.minutes.isEmpty()) {
            return;
        }
        long first = ActivityIndexer.floor(start);
        for (long line = first; line < end; line += LINE_MINUTES * ActivityIndexer.MINUTE) {
            StringBuilder row = new StringBuilder();
            for (int i = 0; i < LINE_MINUTES; i++) {
                long minute = line + i * ActivityIndexer.MINUTE;
                if (minute >= end) {
                    break;
                }
                Activity a = p.minutes.get(minute);
                row.append(a == null ? ' ' : SYMBOL.get(a));
            }
            if (!row.toString().isBlank()) {
                out.append("  ").append(time(line)).append(" |").append(row.toString().stripTrailing()).append("\n");
            }
        }
    }

    private String dateTime(long ms) {
        return DATE_TIME.format(Instant.ofEpochMilli(ms).atZone(zone));
    }

    private String time(long ms) {
        return TIME.format(Instant.ofEpochMilli(ms).atZone(zone));
    }

    private static String duration(long ms) {
        long min = Math.round(ms / 60_000.0);
        return min < 60 ? min + " min" : (min / 60) + " u " + (min % 60) + " min";
    }
}

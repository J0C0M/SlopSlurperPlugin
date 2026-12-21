package com.slopslurper.plugin.web;

import com.slopslurper.plugin.activity.Activity;
import com.slopslurper.plugin.storage.stats.ActivityDay;
import com.slopslurper.plugin.storage.stats.PlayerSummary;
import com.slopslurper.plugin.storage.stats.SessionRow;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** De exports van het dashboard: welke kolommen erin staan en hoe ze heten. */
final class CsvExport {

    /** Zo herkent Excel een datum met tijd, ongeacht de taal. */
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private CsvExport() {
    }

    static byte[] players(List<PlayerSummary> players, ZoneId zone) {
        Csv csv = new Csv("Speler", "UUID", "Bot", "Speeltijd (min)", "AFK (min)", "Sessies", "Blokken gebroken",
                "Blokken geplaatst", "Mobs gedood", "Spelers gedood", "Doodgegaan", "Laatst actief");
        for (PlayerSummary p : players) {
            csv.row(p.name(), p.uuid(), yesNo(p.bot()), minutes(p.playtimeMs()), minutes(p.afkMs()), p.sessions(),
                    p.totalBreaks(), p.totalPlaced(), p.mobKills(), p.pvpKills(), p.deaths(),
                    p.lastActive() > 0 ? time(p.lastActive(), zone) : null);
        }
        return csv.bytes();
    }

    static byte[] sessions(List<SessionRow> sessions, ZoneId zone) {
        Csv csv = new Csv("Speler", "UUID", "Bot", "Begonnen", "Gestopt", "Duur (min)", "AFK (min)", "Einde");
        for (SessionRow s : sessions) {
            csv.row(s.name(), s.uuid(), yesNo(s.bot()), time(s.startedAt(), zone),
                    s.endedAt() == null ? null : time(s.endedAt(), zone), minutes(s.durationMs()), minutes(s.afkMs()),
                    s.endedAt() == null ? "speelt nog" : endReason(s.endReason()));
        }
        return csv.bytes();
    }

    static byte[] activity(List<ActivityDay> days) {
        List<Object> header = new ArrayList<>(List.of("Datum", "Speler", "UUID", "Bot"));
        for (Activity a : Activity.values()) {
            header.add(Character.toUpperCase(a.label().charAt(0)) + a.label().substring(1) + " (min)");
        }
        header.add("Totaal (min)");
        Csv csv = new Csv(header.toArray());
        for (ActivityDay d : days) {
            List<Object> row = new ArrayList<>(List.of(d.day(), d.name(), d.uuid(), yesNo(d.bot())));
            long total = 0;
            for (Activity a : Activity.values()) {
                long ms = d.ms().getOrDefault(a.key(), 0L);
                row.add(minutes(ms));
                total += ms;
            }
            row.add(minutes(total));
            csv.row(row.toArray());
        }
        return csv.bytes();
    }

    private static String endReason(String reason) {
        return switch (reason == null ? "" : reason) {
            // Dezelfde namen als endReason() in app.js
            case "DISCONNECTED" -> "uitgelogd";
            case "KICKED" -> "gekickt";
            case "TIMED_OUT" -> "verbinding verloren";
            case "ERRONEOUS_STATE" -> "fout";
            case "PLUGIN_STOP" -> "server gestopt";
            case "REPLACED" -> "opnieuw ingelogd";
            case "SERVER_CRASH" -> "server gecrasht";
            default -> reason;
        };
    }

    private static String time(long ms, ZoneId zone) {
        return TIME.format(Instant.ofEpochMilli(ms).atZone(zone));
    }

    private static long minutes(long ms) {
        return Math.round(ms / 60_000.0);
    }

    private static String yesNo(boolean value) {
        return value ? "ja" : "nee";
    }
}

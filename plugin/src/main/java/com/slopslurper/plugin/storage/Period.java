package com.slopslurper.plugin.storage;

/**
 * Over welke tijd de data meetelt: vanaf {@code from} tot (niet tot en met) {@code to}, in epoch ms.
 *
 * Een sessie kan half in de periode vallen. Dan telt alleen dat stuk als speeltijd. Wanneer iemand
 * precies AFK was, staat niet bij de sessie; de AFK-tijd verdelen we daarom naar verhouding.
 */
public record Period(long from, long to) {

    public static final Period ALL = new Period(0, Long.MAX_VALUE);

    private static final String SESSION_END = "COALESCE(ended_at, last_seen_at)";

    public Period {
        if (from < 0 || from >= to) {
            throw new IllegalArgumentException("Ongeldige periode: " + from + " tot " + to);
        }
    }

    /** Tot en met nu (open einde), zodat events van dit moment ook meetellen. */
    public static Period since(long from) {
        return new Period(Math.max(0, from), Long.MAX_VALUE);
    }

    /** SQL-voorwaarde op een tijdkolom, inclusief voorafgaande {@code AND}; leeg voor {@link #ALL}. */
    String and(String timeColumn) {
        return (from > 0 ? " AND " + timeColumn + " >= " + from : "")
                + (to < Long.MAX_VALUE ? " AND " + timeColumn + " < " + to : "");
    }

    /** SQL-voorwaarde voor sessies die (deels) in de periode vallen. */
    String andSession() {
        return (from > 0 ? " AND " + SESSION_END + " > " + from : "")
                + (to < Long.MAX_VALUE ? " AND started_at < " + to : "");
    }

    /** SQL-expressie: speeltijd van een sessie binnen de periode, in ms. */
    String played() {
        String start = from > 0 ? "MAX(started_at, " + from + ")" : "started_at";
        String end = to < Long.MAX_VALUE ? "MIN(" + SESSION_END + ", " + to + ")" : SESSION_END;
        return "MAX(0, " + end + " - " + start + ")";
    }

    /** SQL-expressie: AFK-tijd van een sessie binnen de periode, in ms. */
    String afk() {
        if (equals(ALL)) {
            return "afk_ms";
        }
        return "CAST(ROUND(afk_ms * 1.0 * " + played() + " / MAX(1, " + SESSION_END + " - started_at)) AS INTEGER)";
    }
}

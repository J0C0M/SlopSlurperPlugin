package com.slopslurper.plugin.web;

import com.slopslurper.plugin.storage.Period;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WebServerPeriodTest {

    private static Period parse(String query, boolean all) {
        return WebServer.parsePeriod(URI.create("/api/overview" + query), all);
    }

    @Test
    void fromEnTo() {
        assertEquals(new Period(100, 200), parse("?from=100&to=200", true));
        assertEquals(Period.since(100), parse("?from=100", false));
        assertEquals(Period.ALL, parse("?from=0", false));
    }

    @Test
    void standaard() {
        assertEquals(Period.ALL, parse("", true));
        long expected = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(14);
        assertEquals(expected, parse("", false).from(), 5_000);
        assertEquals(expected + TimeUnit.DAYS.toMillis(7), parse("?days=7", true).from(), 5_000);
    }

    @Test
    void ongeldig() {
        assertThrows(IllegalArgumentException.class, () -> parse("?from=abc", true));
        assertThrows(IllegalArgumentException.class, () -> parse("?from=200&to=100", true));
        assertThrows(IllegalArgumentException.class, () -> parse("?from=1+OR+1", true));
    }
}

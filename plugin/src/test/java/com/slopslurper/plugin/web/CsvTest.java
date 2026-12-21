package com.slopslurper.plugin.web;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CsvTest {

    @Test
    void formulesWordenTekst() {
        for (String start : new String[]{"=", "+", "-", "@"}) {
            assertEquals("'" + start + "1+1", Csv.cell(start + "1+1"));
        }
        assertEquals("\"'=A1;\"\"x\"\"\"", Csv.cell("=A1;\"x\""));
        assertEquals("-5", Csv.cell(-5)); // een echt getal blijft een getal
    }

    @Test
    void scheidingstekensEnRegeleindes() {
        assertEquals("\"a;b\"", Csv.cell("a;b"));
        assertEquals("\"a\"\"b\"", Csv.cell("a\"b"));
        assertEquals("\"a\nb\"", Csv.cell("a\nb"));
        assertEquals("", Csv.cell(null));
        assertEquals("\uFEFFnaam;n\r\nZoë;3\r\n", new String(new Csv("naam", "n").row("Zoë", 3).bytes(), StandardCharsets.UTF_8));
    }
}

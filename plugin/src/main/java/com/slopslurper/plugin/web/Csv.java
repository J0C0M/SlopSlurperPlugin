package com.slopslurper.plugin.web;

import java.nio.charset.StandardCharsets;

/**
 * CSV die een Nederlandse Excel met dubbelklikken goed opent: puntkomma's, en UTF-8 met BOM.
 * Tijden en aantallen zijn hele getallen, zodat een komma of punt nooit verkeerd gelezen wordt.
 */
final class Csv {

    private final StringBuilder out = new StringBuilder("\uFEFF");

    Csv(Object... header) {
        row(header);
    }

    Csv row(Object... cells) {
        for (int i = 0; i < cells.length; i++) {
            out.append(i == 0 ? "" : ";").append(cell(cells[i]));
        }
        out.append("\r\n");
        return this;
    }

    byte[] bytes() {
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    static String cell(Object value) {
        if (value == null) {
            return "";
        }
        String text = value.toString();
        if (value instanceof Number) {
            return text;
        }
        // Excel voert tekst die zo begint uit als formule; met een ' ervoor blijft het tekst
        if (!text.isEmpty() && "=+-@\t\r\n".indexOf(text.charAt(0)) >= 0) {
            text = "'" + text;
        }
        boolean quote = text.chars().anyMatch(c -> c == ';' || c == '"' || c == '\n' || c == '\r');
        return quote ? '"' + text.replace("\"", "\"\"") + '"' : text;
    }
}

package com.slopslurper.plugin.web;

import com.google.gson.JsonParser;
import com.slopslurper.plugin.storage.EventTypes;
import com.slopslurper.plugin.storage.GameEvent;
import com.slopslurper.plugin.storage.SessionRecord;
import com.slopslurper.plugin.storage.SqliteDataStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** De antwoorden van de API op een tijdelijke database, zonder echte netwerkpoort. */
class WebServerApiTest {

    private static final String ANNA = "11111111-1111-4111-8111-111111111111";

    @TempDir
    File folder;

    private SqliteDataStore store;
    private WebServer server;

    private record Reply(int status, String body) {
    }

    @BeforeEach
    void start() throws Exception {
        store = new SqliteDataStore(folder, Logger.getAnonymousLogger());
        store.open();
        breakBlock();
        server = new WebServer(store, Logger.getAnonymousLogger(), "127.0.0.1", 0, null, null);
    }

    @AfterEach
    void stop() {
        store.close();
    }

    private void breakBlock() {
        store.recordEvent(GameEvent.of(EventTypes.BLOCK_BREAK).player(UUID.fromString(ANNA), "Anna").subtype("STONE").build());
    }

    private Reply get(String path) throws Exception {
        URI uri = URI.create(path);
        ResponseCache.Response response = server.respond(uri.getPath(), uri);
        return new Reply(response.status(), new String(response.body(), StandardCharsets.UTF_8));
    }

    @Test
    void alleEndpointsGevenJson() throws Exception {
        for (String path : new String[]{"overview", "players", "stats", "activity", "retention", "server",
                "heatmap", "heatmap/positions", "players/" + ANNA, "players/" + ANNA + "/activity", "stats?player=" + ANNA}) {
            Reply reply = get("/api/" + path);
            assertEquals(200, reply.status(), path);
            assertTrue(JsonParser.parseString(reply.body()).isJsonObject() || reply.body().startsWith("["), path);
        }
    }

    @Test
    void foutmeldingen() throws Exception {
        assertEquals(400, get("/api/overview?players=x").status());
        assertEquals(400, get("/api/overview?from=x").status());
        assertEquals(400, get("/api/stats?player=x").status());
        assertEquals(400, get("/api/players/x").status());
        assertEquals(400, get("/api/players/x/activity").status());
        assertEquals(404, get("/api/bestaatniet").status());
        assertEquals(404, get("/api/players/22222222-2222-4222-8222-222222222222").status());
    }

    @Test
    void exportsVolgenFilterPeriodeEnTijdzone() throws Exception {
        ZoneId amsterdam = ZoneId.of("Europe/Amsterdam");
        LocalDate day = LocalDate.now(amsterdam).minusDays(3), next = day.plusDays(1);
        long start = day.atTime(23, 30).atZone(amsterdam).toInstant().toEpochMilli(), minute = 60_000;
        String bot = "33333333-3333-3333-8333-333333333333";
        session(ANNA, "=Anna", start, start + 90 * minute, 10 * minute);
        session(bot, "Bot_1", start, start + 5 * minute, 0);
        store.updateActivityAsync(0);

        String header = "\uFEFFSpeler;UUID;Bot;Begonnen;Gestopt;Duur (min);AFK (min);Einde\r\n";
        String anna = "'=Anna;" + ANNA + ";nee;" + day + " 23:30:00;" + next + " 01:00:00;90;10;uitgelogd\r\n";
        String tz = "tz=Europe%2FAmsterdam";
        assertEquals(header + anna, get("/api/export/sessions.csv?players=real&" + tz).body());
        assertEquals(header + anna, get("/api/export/sessions.csv?player=" + ANNA + "&" + tz).body());
        assertEquals(header, get("/api/export/sessions.csv?players=real&to=" + start + "&" + tz).body());
        assertTrue(get("/api/export/sessions.csv?" + tz).body().contains("Bot_1;" + bot + ";ja;"));

        // De sessie loopt door na middernacht in Amsterdam: twee dagen, 30 en 60 minuten
        String[] days = get("/api/export/activity.csv?players=real&" + tz).body().split("\r\n");
        assertEquals(3, days.length);
        assertTrue(days[0].startsWith("\uFEFFDatum;Speler;UUID;Bot;Mijnen (min);"), days[0]);
        assertTrue(days[0].endsWith(";AFK (min);Overig (min);Totaal (min)"), days[0]);
        assertTrue(days[1].startsWith(day + ";'=Anna;") && days[1].endsWith(";30;30"), days[1]);
        assertTrue(days[2].startsWith(next + ";'=Anna;") && days[2].endsWith(";60;60"), days[2]);

        String[] players = get("/api/export/players.csv?players=real&" + tz).body().split("\r\n");
        assertEquals(2, players.length);
        assertTrue(players[1].startsWith("Anna;" + ANNA + ";nee;90;10;1;1;0;0;0;0;")
                || players[1].startsWith("'=Anna;" + ANNA + ";nee;90;10;1;1;0;0;0;0;"), players[1]);

        assertEquals(400, get("/api/export/sessions.csv?tz=Mars").status());
        assertEquals(400, get("/api/export/sessions.csv?player=x").status());
        assertEquals(404, get("/api/export/iets.csv").status());
    }

    private void session(String uuid, String name, long start, long end, long afkMs) {
        store.saveSession(new SessionRecord(UUID.randomUUID().toString(), UUID.fromString(uuid), name, start, end, end, afkMs, "DISCONNECTED"));
    }

    @Test
    void zelfdeVraagKomtUitDeCacheEnEenAndereNiet() throws Exception {
        String first = get("/api/overview").body();
        breakBlock();
        assertEquals(first, get("/api/overview").body());
        assertEquals(2, JsonParser.parseString(get("/api/overview?players=real").body()).getAsJsonObject().get("totalBreaks").getAsLong());
    }
}

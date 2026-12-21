package com.slopslurper.plugin.web;

import com.google.gson.JsonParser;
import com.slopslurper.plugin.storage.EventTypes;
import com.slopslurper.plugin.storage.GameEvent;
import com.slopslurper.plugin.storage.SqliteDataStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.net.URI;
import java.nio.charset.StandardCharsets;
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
    void zelfdeVraagKomtUitDeCacheEnEenAndereNiet() throws Exception {
        String first = get("/api/overview").body();
        breakBlock();
        assertEquals(first, get("/api/overview").body());
        assertEquals(2, JsonParser.parseString(get("/api/overview?players=real").body()).getAsJsonObject().get("totalBreaks").getAsLong());
    }
}

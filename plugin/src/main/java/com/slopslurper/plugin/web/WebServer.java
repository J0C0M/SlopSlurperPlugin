package com.slopslurper.plugin.web;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.slopslurper.plugin.storage.DataStore;
import com.slopslurper.plugin.storage.Period;
import com.slopslurper.plugin.storage.PlayerFilter;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Kleine webserver in de plugin: een JSON-API op /api/... en het dashboard op /.
 *
 * De API is het contract tussen data en dashboard. Als we later naar een centrale
 * opslag gaan, kan een centrale webapp dezelfde endpoints aanbieden en blijft het
 * dashboard hetzelfde.
 *
 * Endpoints:
 *   GET /api/overview              totalen, top-blokken, meest actieve spelers
 *   GET /api/players               alle spelers met hun totaal
 *   GET /api/players/{uuid}        details van één speler
 *   GET /api/heatmap[?player=uuid] gebroken blokken per chunk
 *   GET /api/heatmap/positions[?player=uuid&world=naam] doorgebrachte tijd per chunk
 *   GET /api/stats[?player=uuid] sessies, doden, gevecht, items en beweging (speler of hele server)
 *   GET /api/map?world=naam        instellingen van de platte kaart (404 als die er niet is)
 *   GET /api/map/tile?world=naam&lod=1&x=0&z=0  één kaarttegel als PNG
 *   De overzichten, heatmaps en stats accepteren ?players=all|real|bots (standaard all)
 *   Periode: ?from=ms&to=ms (epoch ms, to mag weg) of ?days=N. Zonder periode: alles bij overview,
 *   players, heatmap/positions en retention, en de laatste 14 dagen bij de rest. De heatmap van
 *   gebroken blokken telt altijd alles.
 *   GET /api/activity              tijd per activiteit, per uur en per speler
 *   GET /api/players/{uuid}/activity tijd per activiteit en per uur van één speler
 *   GET /api/server                TPS, spelers online, weer en dag/nacht per uur, en clients
 *   GET /api/retention             nieuwe en terugkerende spelers, en wie er stopte
 *   GET /api/export/players.csv, sessions.csv en activity.csv[?player=uuid&tz=Europe/Amsterdam]
 *                                  downloads voor Excel; tz is de tijdzone van de datums (standaard die van de server)
 *   GET /api/config                instellingen voor de frontend (bijv. of de 3D-kaart beschikbaar is)
 */
public final class WebServer {

    private static final String JSON = "application/json; charset=utf-8";

    /** Net korter dan het dashboard ververst (10 s): dan krijgt elke kijker bij elke verversing nieuwe data. */
    private static final long CACHE_MS = 9_000;
    private static final long CACHE_MAX_BYTES = 32L * 1024 * 1024;

    private static final int TOP_SIZE = 10;
    private static final int DEFAULT_DAYS = 14;
    private static final int MAX_DAYS = 365;

    /** Endpoints die zonder periode alles tellen in plaats van {@value #DEFAULT_DAYS} dagen. */
    private static final Set<String> ALL_BY_DEFAULT = Set.of(
            "/api/overview", "/api/players", "/api/heatmap/positions", "/api/retention",
            "/api/export/players.csv", "/api/export/sessions.csv", "/api/export/activity.csv");

    /** Naam van het gedownloade bestand, zonder datum. */
    private static final Map<String, String> EXPORTS = Map.of(
            "/api/export/players.csv", "spelers",
            "/api/export/sessions.csv", "sessies",
            "/api/export/activity.csv", "tijdsbesteding");

    private static final Map<String, String> STATIC_FILES = Map.of(
            "/", "index.html",
            "/index.html", "index.html",
            "/app.js", "app.js",
            "/style.css", "style.css"
    );

    private final DataStore store;
    private final Logger logger;
    private final String host;
    private final int port;
    private final String blueMapUrl; // null als BlueMap niet geïnstalleerd is
    private final MapTiles mapTiles; // null als BlueMap niet geïnstalleerd is
    private final Gson gson = new GsonBuilder().create();

    private final ResponseCache cache = new ResponseCache(CACHE_MS, CACHE_MAX_BYTES, System::currentTimeMillis);

    private HttpServer server;
    private ExecutorService executor;

    public WebServer(DataStore store, Logger logger, String host, int port, String blueMapUrl, MapTiles mapTiles) {
        this.store = store;
        this.logger = logger;
        this.host = host;
        this.port = port;
        this.blueMapUrl = blueMapUrl;
        this.mapTiles = mapTiles;
    }

    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(host, port), 0);
        executor = Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "SlopSlurper-Web");
            t.setDaemon(true);
            return t;
        });
        server.setExecutor(executor);
        server.createContext("/api/", this::handleApi);
        server.createContext("/", this::handleStatic);
        server.start();
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
        }
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    public String url() {
        String shownHost = host.equals("0.0.0.0") ? "localhost" : host;
        return "http://" + shownHost + ":" + port + "/";
    }

    private void handleApi(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!exchange.getRequestMethod().equals("GET")) {
                sendJson(exchange, 405, Map.of("error", "Alleen GET is toegestaan"));
                return;
            }

            String path = exchange.getRequestURI().getPath();
            if (path.endsWith("/") && path.length() > 1) {
                path = path.substring(0, path.length() - 1);
            }

            if (path.equals("/api/config")) {
                Map<String, Object> config = new java.util.HashMap<>();
                config.put("blueMapEnabled", blueMapUrl != null);
                config.put("blueMapUrl", blueMapUrl);
                sendJson(exchange, 200, config);
            } else if (path.equals("/api/map") || path.equals("/api/map/tile")) {
                handleMap(exchange, path.endsWith("/tile"));
            } else {
                ResponseCache.Response response = respond(path, exchange.getRequestURI());
                boolean download = response.status() == 200 && EXPORTS.containsKey(path);
                if (download) {
                    exchange.getResponseHeaders().set("Content-Disposition",
                            "attachment; filename=\"slopslurper-" + EXPORTS.get(path) + "-" + LocalDate.now() + ".csv\"");
                }
                sendText(exchange, response.status(), download ? "text/csv; charset=utf-8" : JSON, response.body());
            }
        } catch (Exception e) {
            logger.log(Level.WARNING, "Fout in dashboard-API", e);
            try {
                sendJson(exchange, 500, Map.of("error", "Interne fout"));
            } catch (IOException ignored) {
                // response was al (deels) verstuurd
            }
        }
    }

    /** Het antwoord van een endpoint, als het kan uit de cache. */
    ResponseCache.Response respond(String path, URI uri) throws Exception {
        return cache.get(path + "?" + uri.getRawQuery(), () -> answer(path, uri));
    }

    /** Het antwoord van een endpoint met data uit de database. */
    private ResponseCache.Response answer(String path, URI uri) throws Exception {
        PlayerFilter filter;
        try {
            filter = PlayerFilter.parse(queryParam(uri, "players"));
        } catch (IllegalArgumentException e) {
            return json(400, Map.of("error", "Ongeldig filter, gebruik players=all, real of bots"));
        }

        Period period;
        try {
            period = parsePeriod(uri, ALL_BY_DEFAULT.contains(path));
        } catch (IllegalArgumentException e) {
            return json(400, Map.of("error", "Ongeldige periode, gebruik from en to in epoch-milliseconden of days"));
        }

        if (path.equals("/api/heatmap") || path.equals("/api/heatmap/positions") || path.equals("/api/stats")
                || EXPORTS.containsKey(path)) {
            UUID player = null;
            String playerParam = queryParam(uri, "player");
            if (playerParam != null) {
                try {
                    player = UUID.fromString(playerParam);
                } catch (IllegalArgumentException e) {
                    return json(400, Map.of("error", "Ongeldige UUID"));
                }
            }
            if (EXPORTS.containsKey(path)) {
                return export(path, player, period, filter, queryParam(uri, "tz"));
            } else if (path.equals("/api/stats")) {
                return json(200, await(store.getStats(player, TOP_SIZE, period, filter)));
            } else if (path.equals("/api/heatmap")) {
                return json(200, await(store.getBlockBreakHeatmap(player, filter)));
            } else {
                String world = queryParam(uri, "world");
                return json(200, await(store.getPositionHeatmap(player, world, filter, period)));
            }
        } else if (path.equals("/api/server")) {
            return json(200, await(store.getServerStats(period, filter)));
        } else if (path.equals("/api/retention")) {
            return json(200, await(store.getRetention(TOP_SIZE, filter, period)));
        } else if (path.equals("/api/overview")) {
            return json(200, await(store.getOverview(TOP_SIZE, filter, period)));
        } else if (path.equals("/api/players")) {
            return json(200, await(store.getPlayers(filter, period)));
        } else if (path.equals("/api/activity")) {
            return json(200, await(store.getActivity(null, period, filter)));
        } else if (path.startsWith("/api/players/") && path.endsWith("/activity")) {
            String id = path.substring("/api/players/".length(), path.length() - "/activity".length());
            UUID uuid;
            try {
                uuid = UUID.fromString(id);
            } catch (IllegalArgumentException e) {
                return json(400, Map.of("error", "Ongeldige UUID"));
            }
            return json(200, await(store.getActivity(uuid, period, PlayerFilter.ALL)));
        } else if (path.startsWith("/api/players/")) {
            UUID uuid;
            try {
                uuid = UUID.fromString(path.substring("/api/players/".length()));
            } catch (IllegalArgumentException e) {
                return json(400, Map.of("error", "Ongeldige UUID"));
            }
            var detail = await(store.getPlayer(uuid, TOP_SIZE, period));
            if (detail.isPresent()) {
                return json(200, detail.get());
            } else {
                return json(404, Map.of("error", "Geen data voor deze speler"));
            }
        } else {
            return json(404, Map.of("error", "Onbekend endpoint"));
        }
    }

    private ResponseCache.Response export(String path, UUID player, Period period, PlayerFilter filter, String tz) throws Exception {
        ZoneId zone;
        try {
            zone = tz == null ? ZoneId.systemDefault() : ZoneId.of(tz);
        } catch (DateTimeException e) {
            return json(400, Map.of("error", "Onbekende tijdzone, gebruik bijvoorbeeld tz=Europe/Amsterdam"));
        }
        byte[] csv = switch (path) {
            case "/api/export/players.csv" -> CsvExport.players(await(store.getPlayers(filter, period)), zone);
            case "/api/export/sessions.csv" -> CsvExport.sessions(await(store.getSessions(player, period, filter)), zone);
            default -> CsvExport.activity(await(store.getActivityPerDay(player, period, filter, zone)));
        };
        return new ResponseCache.Response(200, csv);
    }

    private ResponseCache.Response json(int status, Object body) {
        return new ResponseCache.Response(status, gson.toJson(body).getBytes(StandardCharsets.UTF_8));
    }

    private void handleStatic(HttpExchange exchange) throws IOException {
        try (exchange) {
            String file = STATIC_FILES.get(exchange.getRequestURI().getPath());
            if (file == null) {
                sendText(exchange, 404, "text/plain", "Niet gevonden".getBytes(StandardCharsets.UTF_8));
                return;
            }
            try (InputStream in = getClass().getClassLoader().getResourceAsStream("web/" + file)) {
                if (in == null) {
                    sendText(exchange, 404, "text/plain", "Niet gevonden".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                sendText(exchange, 200, contentType(file), in.readAllBytes());
            }
        }
    }

    private void handleMap(HttpExchange exchange, boolean tile) throws IOException {
        URI uri = exchange.getRequestURI();
        String world = queryParam(uri, "world");
        byte[] body = null;
        try {
            if (mapTiles != null && world != null) {
                body = !tile ? mapTiles.settings(world) : mapTiles.tile(world,
                        intParam(uri, "lod"), intParam(uri, "x"), intParam(uri, "z"));
            }
        } catch (NumberFormatException e) {
            sendJson(exchange, 400, Map.of("error", "lod, x en z moeten getallen zijn"));
            return;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            // BlueMap (nog) niet bereikbaar: de heatmap werkt ook zonder kaart
            logger.log(Level.FINE, "Kaart niet opgehaald", e);
        }
        if (body == null && tile) {
            exchange.sendResponseHeaders(204, -1); // niet gerenderd; heel gewoon, dus geen fout
            return;
        }
        if (body == null) {
            sendJson(exchange, 404, Map.of("error", "Geen kaart"));
            return;
        }
        sendText(exchange, 200, tile ? "image/png" : JSON, body);
    }

    private static int intParam(URI uri, String key) {
        return Integer.parseInt(String.valueOf(queryParam(uri, key)));
    }

    /** Waarde van een queryparameter, of {@code null} als die ontbreekt of leeg is. */
    private static String queryParam(URI uri, String key) {
        String q = uri.getRawQuery();
        if (q == null) {
            return null;
        }
        for (String part : q.split("&")) {
            if (part.startsWith(key + "=")) {
                String value = URLDecoder.decode(part.substring(key.length() + 1), StandardCharsets.UTF_8);
                return value.isEmpty() ? null : value;
            }
        }
        return null;
    }

    /**
     * De periode uit {@code ?from=ms&to=ms} of {@code ?days=N}. Zonder die parameters: alles, of de
     * laatste {@value #DEFAULT_DAYS} dagen.
     *
     * @throws IllegalArgumentException als from of to geen getal is, of from niet voor to ligt
     */
    static Period parsePeriod(URI uri, boolean allByDefault) {
        String from = queryParam(uri, "from"), to = queryParam(uri, "to");
        if (from != null || to != null) {
            return new Period(from == null ? 0 : Long.parseLong(from), to == null ? Long.MAX_VALUE : Long.parseLong(to));
        }
        if (allByDefault && queryParam(uri, "days") == null) {
            return Period.ALL;
        }
        return Period.since(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(parseDays(uri)));
    }

    private static int parseDays(URI uri) {
        String q = uri.getQuery();
        if (q != null) {
            for (String part : q.split("&")) {
                if (part.startsWith("days=")) {
                    try {
                        int days = Integer.parseInt(part.substring(5));
                        return Math.max(1, Math.min(MAX_DAYS, days));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        return DEFAULT_DAYS;
    }

    private static <T> T await(CompletableFuture<T> future) throws Exception {
        try {
            return future.get(10, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            future.cancel(true); // staat hij nog in de rij, dan slaat de databasethread hem over
            throw e;
        }
    }

    private void sendJson(HttpExchange exchange, int status, Object body) throws IOException {
        sendText(exchange, status, JSON, gson.toJson(body).getBytes(StandardCharsets.UTF_8));
    }

    private static void sendText(HttpExchange exchange, int status, String type, byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    private static String contentType(String file) {
        if (file.endsWith(".html")) return "text/html; charset=utf-8";
        if (file.endsWith(".js")) return "text/javascript; charset=utf-8";
        if (file.endsWith(".css")) return "text/css; charset=utf-8";
        return "application/octet-stream";
    }
}

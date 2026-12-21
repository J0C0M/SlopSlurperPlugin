package com.slopslurper.plugin.storage;

import com.google.gson.Gson;
import com.slopslurper.plugin.storage.stats.ActivityDay;
import com.slopslurper.plugin.storage.stats.ActivityStats;
import com.slopslurper.plugin.storage.stats.ChunkHeat;
import com.slopslurper.plugin.storage.stats.CountEntry;
import com.slopslurper.plugin.storage.stats.Overview;
import com.slopslurper.plugin.storage.stats.PlayerDetail;
import com.slopslurper.plugin.storage.stats.PlayerSummary;
import com.slopslurper.plugin.storage.stats.PositionHeat;
import com.slopslurper.plugin.storage.stats.Retention;
import com.slopslurper.plugin.storage.stats.ServerStats;
import com.slopslurper.plugin.storage.stats.SessionRow;
import com.slopslurper.plugin.storage.stats.Stats;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayDeque;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * SQLite-opslag voor spelersdata.
 *
 * Alle databasewerk draait op één eigen achtergrondthread, zodat de main thread
 * (en dus de TPS van de server) nooit op disk-I/O hoeft te wachten. Events worden
 * eerst in een wachtrij gezet en periodiek in één transactie weggeschreven.
 *
 * Bijna alles staat in één generieke {@code events}-tabel (zie {@link SqliteMigrations});
 * {@link EventTypes} bevat de mogelijke waarden van {@code type}. Sessies en positie-samples
 * hebben een eigen tabel.
 */
public final class SqliteDataStore implements DataStore {

    /** Basisfilter voor alle blokbreuk-queries. */
    private static final String BREAKS = "FROM events WHERE type = '" + EventTypes.BLOCK_BREAK + "'";

    // Chunk = floor(x / 16). Met pure integer-rekenkunde, zodat negatieve
    // coördinaten ook goed gaan (SQLite deelt richting nul af).
    private static final String CHUNK_X = "((x - (((x % 16) + 16) % 16)) / 16)";
    private static final String CHUNK_Z = "((z - (((z % 16) + 16) % 16)) / 16)";

    private final File file;
    private final Logger logger;
    private final Gson gson = new Gson();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "SlopSlurper-DB");
        t.setDaemon(true);
        return t;
    });
    private final Queue<GameEvent> pending = new ConcurrentLinkedQueue<>();
    private final Queue<SessionRecord> pendingSessions = new ConcurrentLinkedQueue<>();
    private final Queue<PositionSample> pendingPositions = new ConcurrentLinkedQueue<>();
    private final Queue<ServerSample> pendingServer = new ConcurrentLinkedQueue<>();
    private final Queue<ClientInfo> pendingClients = new ConcurrentLinkedQueue<>();

    /**
     * Uit de wachtrij gehaald maar nog niet opgeslagen, oudste eerst. Normaal leeg na elke flush;
     * blijft staan zolang schrijven mislukt. Alleen aanraken vanaf de databasethread.
     */
    private final Queue<Batch> unsaved = new ArrayDeque<>();
    private volatile int unsavedRows; // ook gelezen vanaf de main thread
    private long failingSince; // 0 als de laatste poging lukte
    private long nextAttempt;
    private long lastWarning;

    /** Zo lang wachten na een mislukte poging. Iets korter dan de flush van elke 5 seconden. */
    long retryDelayMs = 4_000;
    /** Meer niet-opgeslagen rijen bewaren we niet (tientallen MB's); daarna vervalt de oudste data. */
    int maxUnsavedRows = 200_000;

    private final AtomicBoolean indexing = new AtomicBoolean();

    private Connection connection;
    private long runId = -1;
    private long runStart;

    public SqliteDataStore(File dataFolder, Logger logger) {
        this.file = new File(dataFolder, "data.db");
        this.logger = logger;
    }

    /** Opent de database en voert openstaande migraties uit. Blokkeert tot het klaar is. */
    @Override
    public void open() throws Exception {
        file.getParentFile().mkdirs();
        executor.submit(() -> {
            connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
            try (Statement st = connection.createStatement()) {
                st.execute("PRAGMA journal_mode=WAL");
            }
            SqliteMigrations.migrate(connection, file, logger);
            closeDanglingSessions();
            finishCrashedRuns();
            startRun();
            return null;
        }).get();
    }

    /**
     * Sessies zonder einde komen van een crash of een harde stop (de quit is nooit verwerkt).
     * Die sluiten we af op het laatste tussentijdse moment dat we ze zagen.
     */
    private void closeDanglingSessions() throws SQLException {
        try (Statement st = connection.createStatement()) {
            int n = st.executeUpdate("UPDATE sessions SET ended_at = last_seen_at, end_reason = 'SERVER_CRASH' "
                    + "WHERE ended_at IS NULL");
            if (n > 0) {
                logger.info(n + " sessie(s) van een vorige crash afgesloten op hun laatst bekende tijd.");
            }
        }
    }

    /** Een run zonder einde is gecrasht: alsnog afsluiten (op de laatste hartslag) en een rapport schrijven. */
    private void finishCrashedRuns() throws SQLException {
        List<long[]> crashed = new ArrayList<>();
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT id, started_at, last_seen_at FROM server_runs WHERE ended_at IS NULL")) {
            while (rs.next()) {
                crashed.add(new long[]{rs.getLong(1), rs.getLong(2), rs.getLong(3)});
            }
        }
        for (long[] run : crashed) {
            endRun(run[0], run[1], run[2], "SERVER_CRASH");
        }
    }

    private void startRun() throws SQLException {
        runStart = System.currentTimeMillis();
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO server_runs (started_at, last_seen_at) VALUES (?, ?)", Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, runStart);
            ps.setLong(2, runStart);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                runId = keys.next() ? keys.getLong(1) : -1;
            }
        }
    }

    /** Sluit een run af: eerst alles tot het einde indelen, dan het rapport schrijven. */
    private void endRun(long id, long start, long end, String reason) {
        try {
            ActivityIndexer indexer = new ActivityIndexer(connection);
            for (int i = 0; i < 1000 && indexer.step(end); i++) {
                // in blokken tot het einde van de run
            }
            try (PreparedStatement ps = connection.prepareStatement(
                    "UPDATE server_runs SET ended_at = ?, last_seen_at = ?, end_reason = ? WHERE id = ?")) {
                ps.setLong(1, end);
                ps.setLong(2, end);
                ps.setString(3, reason);
                ps.setLong(4, id);
                ps.executeUpdate();
            }
            File report = new RunReport(connection).write(new File(file.getParentFile(), "reports"), start, end, reason);
            logger.info("Rapport van deze serverrun: " + report.getPath());
        } catch (Exception e) {
            logger.log(Level.WARNING, "Kon de serverrun niet afsluiten of het rapport niet schrijven", e);
        }
    }

    @Override
    public void recordEvent(GameEvent event) {
        pending.add(event);
    }

    @Override
    public void saveSession(SessionRecord session) {
        pendingSessions.add(session);
    }

    @Override
    public void recordPosition(PositionSample sample) {
        pendingPositions.add(sample);
    }

    @Override
    public void recordServerSample(ServerSample sample) {
        pendingServer.add(sample);
    }

    @Override
    public void saveClientInfo(ClientInfo info) {
        pendingClients.add(info);
    }

    @Override
    public void flushAsync() {
        if (!pending.isEmpty() || !pendingSessions.isEmpty() || !pendingPositions.isEmpty() || !pendingServer.isEmpty()
                || !pendingClients.isEmpty() || unsavedRows > 0) {
            executor.execute(() -> flushNow(false));
        }
    }

    @Override
    public void updateActivityAsync(long delayMs) {
        if (indexing.compareAndSet(false, true)) {
            executor.execute(() -> indexActivity(delayMs));
        }
    }

    /** Eén blok per keer, zodat queries van het dashboard ertussendoor kunnen. */
    private void indexActivity(long delayMs) {
        boolean more = false;
        try {
            if (connection != null) {
                boolean saved = flushNow(false);
                heartbeat();
                // Mist er nog data, dan niet indelen: die minuten worden later niet opnieuw bekeken
                more = saved && new ActivityIndexer(connection).step(System.currentTimeMillis() - delayMs);
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Kon activiteiten niet indelen", e);
        }
        try {
            if (more && !executor.isShutdown()) {
                executor.execute(() -> indexActivity(delayMs));
                return;
            }
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // de database gaat net dicht
        }
        indexing.set(false);
    }

    /** Laat weten dat de server nog draait, voor het geval hij crasht. */
    private void heartbeat() throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("UPDATE server_runs SET last_seen_at = ? WHERE id = ?")) {
            ps.setLong(1, System.currentTimeMillis());
            ps.setLong(2, runId);
            ps.executeUpdate();
        }
    }

    private static final String SESSION_UPSERT = """
            INSERT INTO sessions (id, player_uuid, player_name, started_at, last_seen_at, ended_at, afk_ms, end_reason)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
                player_name  = excluded.player_name,
                last_seen_at = excluded.last_seen_at,
                ended_at     = excluded.ended_at,
                afk_ms       = excluded.afk_ms,
                end_reason   = excluded.end_reason""";

    private static final String EVENT_INSERT = "INSERT INTO events (type, player_uuid, player_name, subtype, world, "
            + "x, y, z, item, game_mode, value, meta, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

    private static final String POSITION_INSERT = "INSERT INTO position_samples (player_uuid, world, x, y, z, "
            + "biome, underground, vehicle, game_mode, nearby_count, nearby, interval_ms, created_at) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

    // COALESCE: een brand die later niet meer gemeld wordt, niet wissen
    private static final String CLIENT_UPDATE = """
            UPDATE sessions SET client_brand = COALESCE(?, client_brand), client_protocol = ?, client_version = ?,
                client_locale = ?, ping_avg_ms = ?, ping_samples = ?
            WHERE id = (SELECT id FROM sessions WHERE player_uuid = ? ORDER BY started_at DESC LIMIT 1)""";

    private static final String SERVER_INSERT = "INSERT INTO server_samples (created_at, interval_ms, tps, mspt, "
            + "players_online, worlds) VALUES (?, ?, ?, ?, ?, ?)";

    /** Alles wat tegelijk uit de wachtrijen kwam. */
    private record Batch(List<GameEvent> events, List<SessionRecord> sessions, List<PositionSample> positions,
                         List<ServerSample> server, List<ClientInfo> clients) {

        int size() {
            return events.size() + sessions.size() + positions.size() + server.size() + clients.size();
        }
    }

    private static <T> List<T> drain(Queue<T> queue) {
        List<T> result = new ArrayList<>();
        T item;
        while ((item = queue.poll()) != null) {
            result.add(item);
        }
        return result;
    }

    /**
     * Schrijft de wachtrijen weg in één transactie. Lukt dat niet, dan blijft alles in
     * {@link #unsaved} staan voor de volgende poging.
     *
     * @param force ook proberen als de vorige poging net mislukte
     * @return of alles is opgeslagen
     */
    private boolean flushNow(boolean force) {
        if (connection == null) {
            return false;
        }
        Batch fresh = new Batch(drain(pending), drain(pendingSessions), drain(pendingPositions),
                drain(pendingServer), drain(pendingClients));
        if (fresh.size() > 0) {
            unsaved.add(fresh);
            unsavedRows += fresh.size();
            dropOldest();
        }
        if (unsaved.isEmpty()) {
            return true;
        }
        // Bij een vergrendelde database duurt elke poging seconden: niet bij elke query opnieuw proberen
        if (!force && failingSince != 0 && System.currentTimeMillis() < nextAttempt) {
            return false;
        }

        try {
            connection.setAutoCommit(false);
            int rejected = 0;
            for (Batch batch : unsaved) { // op volgorde, zodat de nieuwste stand van een sessie wint
                rejected += write(batch);
            }
            connection.commit();
            if (failingSince != 0) {
                logger.info("Opslaan lukt weer: " + (unsavedRows - rejected) + " bewaarde rijen zijn alsnog opgeslagen.");
            }
            unsaved.clear();
            unsavedRows = 0;
            failingSince = 0;
            return true;
        } catch (SQLException | RuntimeException e) {
            try {
                connection.rollback();
            } catch (SQLException ignored) {
                // SQLite heeft de transactie zelf al teruggedraaid
            }
            writeFailed(e);
            return false;
        } finally {
            try {
                connection.setAutoCommit(true);
            } catch (SQLException ignored) {
            }
        }
    }

    /** Meldt de eerste fout met details en daarna elke minuut kort, zodat de log leesbaar blijft. */
    private void writeFailed(Exception e) {
        long now = System.currentTimeMillis();
        nextAttempt = now + retryDelayMs;
        if (failingSince == 0) {
            failingSince = now;
            lastWarning = now;
            logger.log(Level.SEVERE, "Opslaan in de database mislukt. " + unsavedRows
                    + " rijen blijven in het geheugen; de plugin probeert het opnieuw.", e);
        } else if (now - lastWarning >= 60_000) {
            lastWarning = now;
            logger.severe("Opslaan lukt al " + (now - failingSince) / 60_000 + " minuten niet (" + e.getMessage() + "). "
                    + unsavedRows + " rijen wachten in het geheugen.");
        }
    }

    /** Houdt het geheugen beperkt als de database lang stuk is: de oudste data gaat er dan uit. */
    private void dropOldest() {
        int dropped = 0;
        while (unsavedRows > maxUnsavedRows && unsaved.size() > 1) {
            int size = unsaved.remove().size();
            unsavedRows -= size;
            dropped += size;
        }
        if (dropped > 0) {
            logger.severe("Te veel niet-opgeslagen data: de oudste " + dropped + " rijen zijn weggegooid.");
        }
    }

    @FunctionalInterface
    private interface RowWriter<T> {
        void write(PreparedStatement ps, T row) throws SQLException;
    }

    /**
     * Schrijft rijen één voor één binnen de lopende transactie. Een rij die zelf niet deugt, wordt
     * overgeslagen: SQLite draait dan alleen die rij terug. Zo houdt één kapotte rij de rest niet tegen.
     *
     * @return aantal overgeslagen rijen
     * @throws SQLException als er iets mis is met de database zelf
     */
    private <T> int writeRows(String sql, List<T> rows, RowWriter<T> writer) throws SQLException {
        if (rows.isEmpty()) {
            return 0;
        }
        int rejected = 0;
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            for (T row : rows) {
                try {
                    writer.write(ps, row);
                    ps.executeUpdate();
                } catch (SQLException e) {
                    if (!isBadRow(e)) {
                        throw e;
                    }
                    rejected++;
                    logger.log(Level.WARNING, "Rij overgeslagen, de database weigert hem: " + row, e);
                } catch (RuntimeException e) { // bijv. meta die niet als JSON te schrijven is
                    rejected++;
                    logger.log(Level.WARNING, "Rij overgeslagen, niet op te slaan: " + row, e);
                }
            }
        }
        return rejected;
    }

    /** Ligt het aan de rij (te groot, verplichte waarde ontbreekt, verkeerd type) en niet aan de database? */
    private static boolean isBadRow(SQLException e) {
        int code = e.getErrorCode() & 0xff; // de rest zijn details van dezelfde fout
        return code == 18 || code == 19 || code == 20; // SQLITE_TOOBIG, SQLITE_CONSTRAINT, SQLITE_MISMATCH
    }

    private int write(Batch batch) throws SQLException {
        int rejected = writeRows(SESSION_UPSERT, batch.sessions(), (ps, rec) -> {
            ps.setString(1, rec.id());
            ps.setString(2, rec.playerUuid().toString());
            ps.setString(3, rec.playerName());
            ps.setLong(4, rec.startedAt());
            ps.setLong(5, rec.lastSeenAt());
            if (rec.endedAt() == null) {
                ps.setNull(6, Types.INTEGER);
            } else {
                ps.setLong(6, rec.endedAt());
            }
            ps.setLong(7, rec.afkMs());
            ps.setString(8, rec.endReason());
        });
        // Na de sessies: een nieuwe sessie staat er dan al
        rejected += writeRows(CLIENT_UPDATE, batch.clients(), (ps, c) -> {
            ps.setString(1, c.brand());
            ps.setInt(2, c.protocol());
            ps.setString(3, c.version());
            ps.setString(4, c.locale());
            setInt(ps, 5, c.pingAvgMs());
            ps.setInt(6, c.pingSamples());
            ps.setString(7, c.playerUuid().toString());
        });
        rejected += writeRows(EVENT_INSERT, batch.events(), (ps, ev) -> {
            ps.setString(1, ev.type());
            ps.setString(2, ev.playerUuid() == null ? null : ev.playerUuid().toString());
            ps.setString(3, ev.playerName());
            ps.setString(4, ev.subtype());
            ps.setString(5, ev.world());
            setInt(ps, 6, ev.x());
            setInt(ps, 7, ev.y());
            setInt(ps, 8, ev.z());
            ps.setString(9, ev.item());
            ps.setString(10, ev.gameMode());
            ps.setDouble(11, ev.value());
            ps.setString(12, ev.meta().isEmpty() ? null : gson.toJson(ev.meta()));
            ps.setLong(13, ev.createdAt());
        });
        rejected += writeRows(POSITION_INSERT, batch.positions(), (ps, p) -> {
            ps.setString(1, p.playerUuid().toString());
            ps.setString(2, p.world());
            ps.setInt(3, p.x());
            ps.setInt(4, p.y());
            ps.setInt(5, p.z());
            ps.setString(6, p.biome());
            setInt(ps, 7, p.underground() == null ? null : (p.underground() ? 1 : 0));
            ps.setString(8, p.vehicle());
            ps.setString(9, p.gameMode());
            ps.setInt(10, p.nearby().size());
            ps.setString(11, p.nearby().isEmpty() ? null
                    : gson.toJson(p.nearby().stream().map(UUID::toString).toList()));
            ps.setLong(12, p.intervalMs());
            ps.setLong(13, p.createdAt());
        });
        rejected += writeRows(SERVER_INSERT, batch.server(), (ps, sample) -> {
            ps.setLong(1, sample.createdAt());
            ps.setLong(2, sample.intervalMs());
            ps.setDouble(3, sample.tps());
            ps.setDouble(4, sample.mspt());
            ps.setInt(5, sample.playersOnline());
            ps.setString(6, gson.toJson(sample.worlds()));
        });
        return rejected;
    }

    private static void setInt(PreparedStatement ps, int index, Integer value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.INTEGER);
        } else {
            ps.setInt(index, value);
        }
    }

    // ---------- Queries ----------

    @Override
    public CompletableFuture<BlockStats> getBlockStats(UUID player, int limit) {
        String id = player.toString();
        Scope who = new Scope(id, PlayerFilter.ALL, Period.ALL);
        return query(() -> {
            long total = countOf(EventTypes.BLOCK_BREAK, who);
            long placed = countOf(EventTypes.BLOCK_PLACE, who);
            List<BlockStats.Entry> top = topSubtypes(EventTypes.BLOCK_BREAK, who, limit).stream()
                    .map(c -> new BlockStats.Entry(c.key(), c.amount())).toList();
            return new BlockStats(total, placed, top);
        });
    }

    @Override
    public CompletableFuture<Overview> getOverview(int limit, PlayerFilter filter, Period period) {
        return query(() -> {
            Scope who = new Scope(null, filter, period);
            long players = single("SELECT COUNT(DISTINCT player_uuid) FROM events WHERE player_uuid IS NOT NULL"
                    + who.and());
            long playtime = playtime(who);
            long afk = afk(who);
            List<PlayerSummary> topPlayers = summaries(
                    playerSummarySql(false, filter, period) + " ORDER BY playtime DESC, total DESC LIMIT ?", limit);
            return new Overview(
                    countOf(EventTypes.BLOCK_BREAK, who),
                    countOf(EventTypes.BLOCK_PLACE, who),
                    countOf(EventTypes.MOB_KILL, who),
                    countOf(EventTypes.PVP_KILL, who),
                    countOf(EventTypes.DEATH, who),
                    players, playtime, afk,
                    topSubtypes(EventTypes.BLOCK_BREAK, who, limit),
                    topSubtypes(EventTypes.BLOCK_PLACE, who, limit),
                    topSubtypes(EventTypes.MOB_KILL, who, limit),
                    topSubtypes(EventTypes.DEATH, who, limit),
                    topPlayers);
        });
    }

    @Override
    public CompletableFuture<List<PlayerSummary>> getPlayers(PlayerFilter filter, Period period) {
        return query(() -> summaries(playerSummarySql(false, filter, period) + " ORDER BY playtime DESC, total DESC"));
    }

    @Override
    public CompletableFuture<Optional<PlayerDetail>> getPlayer(UUID player, int limit, Period period) {
        String id = player.toString();
        Scope who = new Scope(id, PlayerFilter.ALL, period);
        return query(() -> {
            List<PlayerSummary> found = summaries(playerSummarySql(true, PlayerFilter.ALL, period), id);
            if (found.isEmpty()) { // bestaat de speler niet, of deed hij alleen niets in deze periode?
                List<PlayerSummary> ever = summaries(playerSummarySql(true, PlayerFilter.ALL, Period.ALL), id);
                if (ever.isEmpty()) {
                    return Optional.empty();
                }
                PlayerSummary p = ever.get(0);
                found = List.of(new PlayerSummary(p.uuid(), p.name(), 0, 0, 0, 0, 0, p.lastActive(),
                        playtime(who), afk(who), sessionCount(who), p.bot()));
            }
            List<CountEntry> tools = counts(
                    "SELECT item, COUNT(*) AS n " + BREAKS + who.and() + " GROUP BY item ORDER BY n DESC LIMIT ?",
                    who.args(limit));
            List<CountEntry> worlds = counts(
                    "SELECT world, COUNT(*) AS n " + BREAKS + who.and() + " GROUP BY world ORDER BY n DESC", who.args());

            List<PlayerDetail.ActivityBucket> activity = new ArrayList<>();
            try (PreparedStatement ps = prepare(
                    "SELECT (created_at / 3600000) * 3600000 AS hour, COUNT(*) " + BREAKS
                            + who.and() + " GROUP BY hour ORDER BY hour", who.args());
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    activity.add(new PlayerDetail.ActivityBucket(rs.getLong(1), rs.getLong(2)));
                }
            }
            List<PlayerDetail.SessionInfo> recent = new ArrayList<>();
            try (PreparedStatement ps = prepare(
                    "SELECT started_at, ended_at, " + SESSION_DURATION + ", afk_ms, end_reason FROM sessions "
                            + "WHERE 1 = 1" + who.andSession() + " ORDER BY started_at DESC LIMIT ?", who.args(limit));
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long ended = rs.getLong(2);
                    Long endedAt = rs.wasNull() ? null : ended; // direct na getLong(2) controleren
                    recent.add(new PlayerDetail.SessionInfo(rs.getLong(1), endedAt,
                            rs.getLong(3), rs.getLong(4), rs.getString(5)));
                }
            }
            return Optional.of(new PlayerDetail(found.get(0),
                    topSubtypes(EventTypes.BLOCK_BREAK, who, limit),
                    topSubtypes(EventTypes.BLOCK_PLACE, who, limit),
                    tools, worlds,
                    topSubtypes(EventTypes.MOB_KILL, who, limit),
                    topSubtypes(EventTypes.PVP_KILL, who, limit),
                    topSubtypes(EventTypes.DEATH, who, limit),
                    topSubtypes(EventTypes.FISH, who, limit),
                    activity, recent, places(who, limit),
                    health(who, limit), crafting(who, limit)));
        });
    }

    private PlayerDetail.Health health(Scope who, int limit) throws SQLException {
        return new PlayerDetail.Health(
                topValues(EventTypes.DAMAGE_DEALT, who, limit),
                topValues(EventTypes.DAMAGE_TAKEN, who, limit),
                topValues(EventTypes.HEAL, who, limit),
                topSubtypes(EventTypes.EAT, who, limit));
    }

    private PlayerDetail.Crafting crafting(Scope who, int limit) throws SQLException {
        return new PlayerDetail.Crafting(
                topValues(EventTypes.CRAFT, who, limit),
                topValues(EventTypes.SMELT, who, limit),
                topSubtypes(EventTypes.ENCHANT, who, limit),
                topSubtypes(EventTypes.ANVIL, who, limit),
                topValues(EventTypes.BREW, who, limit));
    }

    /** Waar de speler zijn tijd doorbrengt, uit {@code position_samples}. */
    private PlayerDetail.Places places(Scope who, int limit) throws SQLException {
        long sampled = 0, underground = 0, surface = 0, withOthers = 0;
        try (PreparedStatement ps = prepare("SELECT COALESCE(SUM(interval_ms), 0), "
                + "COALESCE(SUM(CASE WHEN underground = 1 THEN interval_ms END), 0), "
                + "COALESCE(SUM(CASE WHEN underground = 0 THEN interval_ms END), 0), "
                + "COALESCE(SUM(CASE WHEN nearby_count > 0 THEN interval_ms END), 0) "
                + "FROM position_samples WHERE 1 = 1" + who.and(), who.args());
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                sampled = rs.getLong(1);
                underground = rs.getLong(2);
                surface = rs.getLong(3);
                withOthers = rs.getLong(4);
            }
        }
        String time = "SUM(interval_ms) AS t FROM position_samples WHERE 1 = 1" + who.and();
        List<CountEntry> worlds = counts("SELECT world, " + time + " GROUP BY world ORDER BY t DESC", who.args());
        List<CountEntry> biomes = counts("SELECT biome, " + time
                + " AND biome IS NOT NULL GROUP BY biome ORDER BY t DESC LIMIT ?", who.args(limit));
        List<CountEntry> vehicles = counts("SELECT vehicle, " + time
                + " AND vehicle IS NOT NULL GROUP BY vehicle ORDER BY t DESC LIMIT ?", who.args(limit));
        // nearby is een JSON-array met UUIDs; de naam is die van het laatste event van die speler
        List<CountEntry> companions = counts("""
                SELECT COALESCE((SELECT e.player_name FROM events e WHERE e.player_uuid = j.value
                                 ORDER BY e.created_at DESC LIMIT 1), j.value) AS name,
                       SUM(p.interval_ms) AS t
                FROM position_samples p, json_each(p.nearby) j
                WHERE p.nearby IS NOT NULL""" + who.and()
                + " GROUP BY j.value ORDER BY t DESC LIMIT ?", who.args(limit));
        return new PlayerDetail.Places(sampled, underground, surface, withOthers, worlds, biomes, vehicles, companions);
    }

    @Override
    public CompletableFuture<List<ChunkHeat>> getBlockBreakHeatmap(UUID player, PlayerFilter filter) {
        String sql = "SELECT world, " + CHUNK_X + " AS cx, " + CHUNK_Z + " AS cz, COUNT(*), MIN(y), MAX(y) "
                + BREAKS + " AND x IS NOT NULL" + (player != null ? " AND player_uuid = ?" : "")
                + filter.and("player_uuid")
                + " GROUP BY world, cx, cz";
        return query(() -> {
            List<ChunkHeat> result = new ArrayList<>();
            try (PreparedStatement ps = player != null ? prepare(sql, player.toString()) : prepare(sql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new ChunkHeat(rs.getString(1), rs.getInt(2), rs.getInt(3),
                            rs.getLong(4), rs.getInt(5), rs.getInt(6)));
                }
            }
            return result;
        });
    }

    @Override
    public CompletableFuture<List<PositionHeat>> getPositionHeatmap(UUID player, String world, PlayerFilter filter, Period period) {
        List<Object> params = new ArrayList<>();
        String where = " WHERE 1 = 1" + filter.and("player_uuid") + period.and("created_at");
        if (player != null) {
            where += " AND player_uuid = ?";
            params.add(player.toString());
        }
        if (world != null) {
            where += " AND world = ?";
            params.add(world);
        }
        String sql = "SELECT world, " + CHUNK_X + " AS cx, " + CHUNK_Z + " AS cz, SUM(interval_ms) "
                + "FROM position_samples" + where + " GROUP BY world, cx, cz";
        return query(() -> {
            List<PositionHeat> result = new ArrayList<>();
            try (PreparedStatement ps = prepare(sql, params.toArray()); ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new PositionHeat(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getLong(4)));
                }
            }
            return result;
        });
    }

    @Override
    public CompletableFuture<ActivityStats> getActivity(UUID player, Period period, PlayerFilter filter) {
        Scope who = new Scope(player == null ? null : player.toString(), filter, period);
        String from = " FROM activity_minutes WHERE 1 = 1" + who.andOn("minute");
        return query(() -> {
            List<CountEntry> totals = counts("SELECT activity, COUNT(*) * 60000 AS t" + from
                    + " GROUP BY activity ORDER BY t DESC", who.args());
            List<ActivityStats.Hour> hours = new ArrayList<>();
            try (PreparedStatement ps = prepare("SELECT (minute / 3600000) * 3600000 AS hour, activity, COUNT(*) * 60000"
                    + from + " GROUP BY hour, activity ORDER BY hour", who.args());
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    hours.add(new ActivityStats.Hour(rs.getLong(1), rs.getString(2), rs.getLong(3)));
                }
            }
            List<ActivityStats.Player> players = player == null ? activityPerPlayer(from, who) : List.of();
            long until = single("SELECT COALESCE(MAX(classified_until), 0) FROM activity_progress");
            return new ActivityStats(totals, hours, players, until);
        });
    }

    private List<ActivityStats.Player> activityPerPlayer(String from, Scope who) throws SQLException {
        Map<String, List<CountEntry>> perPlayer = new LinkedHashMap<>();
        try (PreparedStatement ps = prepare("SELECT player_uuid, activity, COUNT(*) * 60000 AS t" + from
                + " GROUP BY player_uuid, activity ORDER BY player_uuid, t DESC", who.args());
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                perPlayer.computeIfAbsent(rs.getString(1), k -> new ArrayList<>())
                        .add(new CountEntry(rs.getString(2), rs.getLong(3)));
            }
        }
        List<ActivityStats.Player> result = new ArrayList<>();
        for (Map.Entry<String, List<CountEntry>> e : perPlayer.entrySet()) {
            long total = e.getValue().stream().mapToLong(CountEntry::amount).sum();
            result.add(new ActivityStats.Player(e.getKey(), playerName(e.getKey()),
                    PlayerFilter.isBot(UUID.fromString(e.getKey())), total, e.getValue()));
        }
        result.sort((a, b) -> Long.compare(b.totalMs(), a.totalMs()));
        return result;
    }

    /** Naam uit de laatste sessie, of de UUID als die er niet is. */
    private String playerName(String uuid) throws SQLException {
        try (PreparedStatement ps = prepare(
                "SELECT player_name FROM sessions WHERE player_uuid = ? ORDER BY started_at DESC LIMIT 1", uuid);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getString(1) : uuid;
        }
    }

    @Override
    public CompletableFuture<List<SessionRow>> getSessions(UUID player, Period period, PlayerFilter filter) {
        Scope who = new Scope(player == null ? null : player.toString(), filter, period);
        return query(() -> {
            List<SessionRow> result = new ArrayList<>();
            try (PreparedStatement ps = prepare("SELECT player_uuid, player_name, started_at, ended_at, " + SESSION_DURATION
                    + ", afk_ms, end_reason FROM sessions WHERE 1 = 1" + who.andSession() + " ORDER BY started_at DESC", who.args());
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long ended = rs.getLong(4);
                    Long endedAt = rs.wasNull() ? null : ended; // direct na getLong(4) controleren
                    result.add(new SessionRow(rs.getString(1), rs.getString(2), PlayerFilter.isBot(UUID.fromString(rs.getString(1))),
                            rs.getLong(3), endedAt, rs.getLong(5), rs.getLong(6), rs.getString(7)));
                }
            }
            return result;
        });
    }

    @Override
    public CompletableFuture<List<ActivityDay>> getActivityPerDay(UUID player, Period period, PlayerFilter filter, ZoneId zone) {
        Scope who = new Scope(player == null ? null : player.toString(), filter, period);
        return query(() -> {
            record Key(LocalDate day, String uuid) {
            }
            Map<Key, Map<String, Long>> days = new LinkedHashMap<>();
            // Per kwartier: grof genoeg om snel te zijn, en in elke tijdzone valt middernacht op een kwartier
            try (PreparedStatement ps = prepare("SELECT (minute / 900000) * 900000 AS quarter, player_uuid, activity, COUNT(*) * 60000 "
                    + "FROM activity_minutes WHERE 1 = 1" + who.andOn("minute")
                    + " GROUP BY quarter, player_uuid, activity ORDER BY quarter", who.args());
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    LocalDate day = Instant.ofEpochMilli(rs.getLong(1)).atZone(zone).toLocalDate();
                    days.computeIfAbsent(new Key(day, rs.getString(2)), k -> new HashMap<>())
                            .merge(rs.getString(3), rs.getLong(4), Long::sum);
                }
            }
            Map<String, String> names = new HashMap<>();
            List<ActivityDay> result = new ArrayList<>();
            for (Map.Entry<Key, Map<String, Long>> e : days.entrySet()) {
                String uuid = e.getKey().uuid();
                if (!names.containsKey(uuid)) {
                    names.put(uuid, playerName(uuid));
                }
                result.add(new ActivityDay(e.getKey().day(), uuid, names.get(uuid),
                        PlayerFilter.isBot(UUID.fromString(uuid)), e.getValue()));
            }
            result.sort(Comparator.comparing(ActivityDay::day).thenComparing(ActivityDay::name, String.CASE_INSENSITIVE_ORDER));
            return result;
        });
    }

    @Override
    public CompletableFuture<Stats> getStats(UUID player, int limit, Period period, PlayerFilter filter) {
        Scope who = new Scope(player == null ? null : player.toString(), filter, period);
        return query(() -> {
            return new Stats(
                    sessionCount(who),
                    playtime(who),
                    afk(who),
                    intervals(who),
                    blocksPerHour(who),
                    topSubtypes(EventTypes.MOB_KILL, who, limit),
                    topSubtypes(EventTypes.PVP_KILL, who, limit),
                    topSubtypes(EventTypes.DEATH, who, limit),
                    health(who, limit),
                    crafting(who, limit),
                    topSubtypes(EventTypes.FISH, who, limit),
                    movement(who),
                    deaths(who, limit),
                    new Stats.Items(
                            topValues(EventTypes.PICKUP, who, limit),
                            topValues(EventTypes.DROP, who, limit),
                            topSubtypes(EventTypes.ITEM_BREAK, who, limit)),
                    topValues(EventTypes.INTERACT, who, limit),
                    countOf(EventTypes.SLEEP, who),
                    new Stats.Progress(
                            topValues(EventTypes.XP, who, limit),
                            topValues(EventTypes.LEVEL, who, Integer.MAX_VALUE).stream().mapToLong(CountEntry::amount).sum(),
                            advancements(who, limit)),
                    player == null ? null : client(player.toString()),
                    new Stats.Farming(
                            topSubtypes(EventTypes.HARVEST, who, limit),
                            topSubtypes(EventTypes.PLANT, who, limit),
                            topSubtypes(EventTypes.FERTILIZE, who, limit)),
                    new Stats.Animals(
                            topSubtypes(EventTypes.BREED, who, limit),
                            topSubtypes(EventTypes.TAME, who, limit),
                            topSubtypes(EventTypes.SHEAR, who, limit),
                            topValues(EventTypes.RIDE, who, limit)),
                    new Stats.World(
                            topSubtypes(EventTypes.WORLD_CHANGE, who, limit),
                            topSubtypes(EventTypes.PORTAL, who, limit),
                            topSubtypes(EventTypes.TELEPORT, who, limit)),
                    new Stats.Trading(
                            topValues(EventTypes.TRADE, who, limit),
                            metaCounts(EventTypes.TRADE, "profession", who, limit),
                            single("SELECT COALESCE(SUM(json_extract(meta, '$.emeralds')), 0) FROM events WHERE type = '"
                                    + EventTypes.TRADE + "'" + who.and(), who.args()),
                            topSubtypes(EventTypes.CONTAINER_OPEN, who, limit)),
                    new Stats.Social(
                            single("SELECT COALESCE(SUM(value), 0) FROM events WHERE type = '" + EventTypes.CHAT + "'"
                                    + who.and(), who.args()),
                            topValues(EventTypes.COMMAND, who, limit),
                            player == null ? pairs(filter, period, limit) : null));
        });
    }

    /**
     * Over wie en wanneer een query gaat: één speler, of ({@code player == null}) iedereen binnen
     * het filter, in een periode.
     */
    private record Scope(String player, PlayerFilter filter, Period period) {

        /** SQL-voorwaarde, inclusief voorafgaande {@code AND}; parameters via {@link #args}. */
        String and() {
            return andOn("created_at");
        }

        /** Als {@link #and()}, voor een tabel met een andere tijdkolom. */
        String andOn(String timeColumn) {
            return andPlayer() + period.and(timeColumn);
        }

        /** Als {@link #and()}, voor de tabel {@code sessions}. */
        String andSession() {
            return andPlayer() + period.andSession();
        }

        private String andPlayer() {
            return (player == null ? "" : " AND player_uuid = ?") + filter.and("player_uuid");
        }

        /** De parameter van de voorwaarden hierboven, gevolgd door {@code rest}. */
        Object[] args(Object... rest) {
            List<Object> all = new ArrayList<>(List.of(rest));
            if (player != null) {
                all.add(0, player);
            }
            return all.toArray();
        }
    }

    /** {@code select} + voorwaarde op de speler(s) + {@code rest}. */
    private PreparedStatement prepareFor(Scope who, String select, String rest, Object... params) throws SQLException {
        return prepare(select + who.and() + rest, who.args(params));
    }

    private List<Stats.Interval> intervals(Scope who) throws SQLException {
        List<Stats.Interval> result = new ArrayList<>();
        try (PreparedStatement ps = prepare(
                "SELECT started_at, COALESCE(ended_at, last_seen_at) AS until, afk_ms FROM sessions WHERE 1 = 1"
                        + who.andSession() + " ORDER BY started_at", who.args());
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(new Stats.Interval(rs.getLong(1), rs.getLong(2), rs.getLong(3)));
            }
        }
        return result;
    }

    private List<Stats.BlockBucket> blocksPerHour(Scope who) throws SQLException {
        List<Stats.BlockBucket> result = new ArrayList<>();
        try (PreparedStatement ps = prepareFor(who,
                "SELECT (created_at / 3600000) * 3600000 AS hour, "
                        + "SUM(type = '" + EventTypes.BLOCK_BREAK + "'), SUM(type = '" + EventTypes.BLOCK_PLACE + "') "
                        + "FROM events WHERE type IN ('" + EventTypes.BLOCK_BREAK + "', '" + EventTypes.BLOCK_PLACE + "')",
                " GROUP BY hour ORDER BY hour");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(new Stats.BlockBucket(rs.getLong(1), rs.getLong(2), rs.getLong(3)));
            }
        }
        return result;
    }

    private List<Stats.Death> deaths(Scope who, int limit) throws SQLException {
        List<Stats.Death> result = new ArrayList<>();
        try (PreparedStatement ps = prepareFor(who,
                "SELECT player_name, subtype, world, x, y, z, created_at FROM events WHERE type = '" + EventTypes.DEATH + "'",
                " ORDER BY created_at DESC LIMIT ?", limit);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(new Stats.Death(rs.getString(1), rs.getString(2), rs.getString(3),
                        getInt(rs, 4), getInt(rs, 5), getInt(rs, 6), rs.getLong(7)));
            }
        }
        return result;
    }

    private List<Stats.Advancement> advancements(Scope who, int limit) throws SQLException {
        List<Stats.Advancement> result = new ArrayList<>();
        try (PreparedStatement ps = prepareFor(who,
                "SELECT player_name, subtype, created_at, json_extract(meta, '$.since_join_ms'), json_extract(meta, '$.playtime_ms') "
                        + "FROM events WHERE type = '" + EventTypes.ADVANCEMENT + "'",
                " ORDER BY created_at DESC LIMIT ?", limit);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(new Stats.Advancement(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getLong(4), rs.getLong(5)));
            }
        }
        return result;
    }

    private static Integer getInt(ResultSet rs, int column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

    /**
     * Schatting van de afgelegde afstand: rechte lijnen tussen opeenvolgende positie-samples.
     * Bochten tellen dus niet mee. Gaten (uitgelogd, dood), wereldwissels en onmogelijk hoge
     * snelheden (teleports) slaan we over.
     */
    private List<CountEntry> movement(Scope who) throws SQLException {
        Map<String, Double> blocks = new LinkedHashMap<>();
        try (PreparedStatement ps = prepareFor(who,
                "SELECT player_uuid, world, x, y, z, vehicle, game_mode, interval_ms, created_at FROM position_samples WHERE 1 = 1",
                " ORDER BY player_uuid, created_at");
             ResultSet rs = ps.executeQuery()) {
            String lastPlayer = null, lastWorld = null;
            int lastX = 0, lastY = 0, lastZ = 0;
            long lastTime = 0;
            while (rs.next()) {
                String uuid = rs.getString(1), world = rs.getString(2);
                int x = rs.getInt(3), y = rs.getInt(4), z = rs.getInt(5);
                String vehicle = rs.getString(6), mode = rs.getString(7);
                long interval = rs.getLong(8), time = rs.getLong(9);
                long elapsed = time - lastTime;
                if (uuid.equals(lastPlayer) && world.equals(lastWorld) && elapsed > 0 && elapsed <= interval * 3 / 2) {
                    boolean flying = "CREATIVE".equals(mode) || "SPECTATOR".equals(mode);
                    String how = vehicle != null ? vehicle : flying ? "CREATIVE" : "FOOT";
                    double maxPerSecond = vehicle != null ? 100 : flying ? 40 : 12;
                    double distance = Math.sqrt(Math.pow(x - lastX, 2) + Math.pow(y - lastY, 2) + Math.pow(z - lastZ, 2));
                    if (distance <= maxPerSecond * elapsed / 1000) {
                        blocks.merge(how, distance, Double::sum);
                    }
                }
                lastPlayer = uuid;
                lastWorld = world;
                lastX = x;
                lastY = y;
                lastZ = z;
                lastTime = time;
            }
        }
        return blocks.entrySet().stream()
                .map(e -> new CountEntry(e.getKey(), Math.round(e.getValue())))
                .sorted((a, b) -> Long.compare(b.amount(), a.amount()))
                .toList();
    }

    @Override
    public CompletableFuture<Retention> getRetention(int limit, PlayerFilter filter, Period period) {
        return query(() -> new RetentionReport(connection).build(filter, period, System.currentTimeMillis(), limit));
    }

    private long sessionCount(Scope who) throws SQLException {
        return single("SELECT COUNT(*) FROM sessions WHERE 1 = 1" + who.andSession(), who.args());
    }

    private long playtime(Scope who) throws SQLException {
        return single("SELECT COALESCE(SUM(" + who.period().played() + "), 0) FROM sessions WHERE 1 = 1"
                + who.andSession(), who.args());
    }

    private long afk(Scope who) throws SQLException {
        return single("SELECT COALESCE(SUM(" + who.period().afk() + "), 0) FROM sessions WHERE 1 = 1"
                + who.andSession(), who.args());
    }

    @Override
    public CompletableFuture<ServerStats> getServerStats(Period period, PlayerFilter filter) {
        // De grafieken per uur tonen altijd 24 uur, ook als de periode (vandaag) korter is
        long since = Math.min(period.from(), System.currentTimeMillis() - TimeUnit.HOURS.toMillis(24));
        return query(() -> {
            List<ServerStats.Hour> hours = new ArrayList<>();
            try (PreparedStatement ps = prepare("SELECT (created_at / 3600000) * 3600000 AS hour, AVG(tps), MIN(tps), "
                    + "AVG(mspt), MAX(players_online) FROM server_samples WHERE created_at >= ? GROUP BY hour ORDER BY hour", since);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    hours.add(new ServerStats.Hour(rs.getLong(1), round2(rs.getDouble(2)), round2(rs.getDouble(3)),
                            round2(rs.getDouble(4)), rs.getInt(5)));
                }
            }
            // Per meting de toestand van de overworld; elke meting telt voor interval_ms
            String overworld = "FROM server_samples s, json_each(s.worlds) w WHERE json_extract(w.value, '$.name') = 'world'"
                    + period.and("s.created_at");
            List<CountEntry> weather = counts("SELECT CASE WHEN json_extract(w.value, '$.thunder') THEN 'THUNDER' "
                    + "WHEN json_extract(w.value, '$.storm') THEN 'RAIN' ELSE 'CLEAR' END AS kind, SUM(s.interval_ms) AS t "
                    + overworld + " GROUP BY kind ORDER BY t DESC");
            // Nacht volgens Minecraft: van 13000 tot 23000 ticks (dan spawnen er monsters)
            List<CountEntry> daylight = counts("SELECT CASE WHEN json_extract(w.value, '$.time') % 24000 BETWEEN 13000 AND 22999 "
                    + "THEN 'NIGHT' ELSE 'DAY' END AS part, SUM(s.interval_ms) AS t " + overworld + " GROUP BY part ORDER BY t DESC");
            ServerStats.Latest latest = null;
            try (PreparedStatement ps = prepare("SELECT created_at, tps, mspt, players_online FROM server_samples "
                    + "ORDER BY created_at DESC LIMIT 1"); ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    latest = new ServerStats.Latest(rs.getLong(1), rs.getDouble(2), rs.getDouble(3), rs.getInt(4));
                }
            }
            return new ServerStats(hours, weather, daylight, latest, clients(filter));
        });
    }

    /** Per speler de laatste sessie waarvan de client bekend is. */
    private ServerStats.Clients clients(PlayerFilter filter) throws SQLException {
        String latest = "FROM sessions s WHERE s.client_protocol IS NOT NULL" + filter.and("s.player_uuid")
                + " AND s.started_at = (SELECT MAX(started_at) FROM sessions x WHERE x.player_uuid = s.player_uuid"
                + " AND x.client_protocol IS NOT NULL)";
        long players = single("SELECT COUNT(*) " + latest);
        Integer avgPing = null;
        try (PreparedStatement ps = prepare("SELECT ROUND(AVG(ping_avg_ms)) " + latest + " AND s.ping_avg_ms IS NOT NULL");
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                int v = rs.getInt(1);
                if (!rs.wasNull()) avgPing = v;
            }
        }
        String byGroup = " GROUP BY k ORDER BY n DESC";
        return new ServerStats.Clients(players, avgPing,
                counts("SELECT COALESCE(s.client_brand, 'unknown') AS k, COUNT(*) AS n " + latest + byGroup),
                counts("SELECT COALESCE(s.client_version, 'protocol ' || s.client_protocol) AS k, COUNT(*) AS n " + latest + byGroup),
                counts("SELECT s.client_locale AS k, COUNT(*) AS n " + latest + byGroup),
                counts("SELECT CASE WHEN s.ping_avg_ms < 50 THEN '<50' WHEN s.ping_avg_ms < 100 THEN '50-100' "
                        + "WHEN s.ping_avg_ms < 200 THEN '100-200' ELSE '200+' END AS k, COUNT(*) AS n " + latest
                        + " AND s.ping_avg_ms IS NOT NULL" + byGroup));
    }

    /** Client van de laatste sessie van één speler waarvan die bekend is. */
    private Stats.Client client(String player) throws SQLException {
        try (PreparedStatement ps = prepare("SELECT client_brand, COALESCE(client_version, 'protocol ' || client_protocol), "
                + "client_locale, ping_avg_ms, started_at FROM sessions WHERE player_uuid = ? AND client_protocol IS NOT NULL "
                + "ORDER BY started_at DESC LIMIT 1", player); ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) return null;
            Integer ping = rs.getInt(4);
            if (rs.wasNull()) ping = null;
            return new Stats.Client(rs.getString(1), rs.getString(2), rs.getString(3), ping, rs.getLong(5));
        }
    }

    private static double round2(double v) {
        return Math.round(v * 100) / 100.0;
    }

    /** Duur van een sessie; bij een lopende sessie tot de laatste tussenstand. */
    private static final String SESSION_DURATION = "(COALESCE(ended_at, last_seen_at) - started_at)";

    /** {@code SUM(CASE ...)} die events van één type telt. */
    private static String countType(String type, String alias) {
        return "SUM(CASE WHEN e.type = '" + type + "' THEN 1 ELSE 0 END) AS " + alias;
    }

    /**
     * Eén rij per speler: aantallen per soort event, het laatste event van welk type dan ook,
     * en speeltijd/AFK/sessies uit de sessions-tabel.
     * SQLite neemt bij één MAX() de "kale" kolom player_name uit dezelfde rij, dus dit is
     * de naam waarmee de speler het laatst actief was.
     */
    private static String playerSummarySql(boolean singlePlayer, PlayerFilter filter, Period period) {
        return "SELECT e.player_uuid, e.player_name, "
                + countType(EventTypes.BLOCK_BREAK, "total") + ", "
                + countType(EventTypes.BLOCK_PLACE, "placed") + ", "
                + countType(EventTypes.MOB_KILL, "mob_kills") + ", "
                + countType(EventTypes.PVP_KILL, "pvp_kills") + ", "
                + countType(EventTypes.DEATH, "deaths") + ", "
                + "MAX(e.created_at), "
                + "COALESCE(s.playtime, 0) AS playtime, COALESCE(s.afk, 0), COALESCE(s.cnt, 0) "
                + "FROM events e LEFT JOIN ("
                + "  SELECT player_uuid, SUM(" + period.played() + ") AS playtime, SUM(" + period.afk() + ") AS afk, COUNT(*) AS cnt "
                + "  FROM sessions WHERE 1 = 1" + period.andSession() + " GROUP BY player_uuid"
                + ") s ON s.player_uuid = e.player_uuid "
                + "WHERE e.player_uuid IS NOT NULL"
                + (singlePlayer ? " AND e.player_uuid = ?" : "")
                + filter.and("e.player_uuid") + period.and("e.created_at")
                + " GROUP BY e.player_uuid";
    }

    // ---------- Hulpmethodes ----------

    @FunctionalInterface
    private interface SqlWork<T> {
        T run() throws SQLException;
    }

    /** Voert een leesquery uit op de DB-thread, na het wegschrijven van de wachtrij. */
    private <T> CompletableFuture<T> query(SqlWork<T> work) {
        return CompletableFuture.supplyAsync(() -> {
            flushNow(false);
            try {
                return work.run();
            } catch (SQLException e) {
                throw new RuntimeException(e);
            }
        }, executor);
    }

    /** Aantal events van een type. */
    private long countOf(String type, Scope who) throws SQLException {
        return single("SELECT COUNT(*) FROM events WHERE type = '" + type + "'" + who.and(), who.args());
    }

    /** Meest voorkomende subtypes van een type. */
    private List<CountEntry> topSubtypes(String type, Scope who, int limit) throws SQLException {
        return counts("SELECT subtype, COUNT(*) AS n FROM events WHERE type = '" + type + "'" + who.and()
                + " GROUP BY subtype ORDER BY n DESC LIMIT ?", who.args(limit));
    }

    /** Hoe vaak elke waarde van een meta-veld voorkomt, bijv. het beroep bij een ruil. */
    private List<CountEntry> metaCounts(String type, String field, Scope who, int limit) throws SQLException {
        return counts("SELECT json_extract(meta, '$." + field + "') AS k, COUNT(*) AS n FROM events WHERE type = '" + type + "'"
                + who.and() + " GROUP BY k ORDER BY n DESC LIMIT ?", who.args(limit));
    }

    /**
     * Wie het langst samen speelde, uit de positie-samples (spelers in elkaars buurt). Elk paar staat
     * in de samples van allebei; we tellen alleen die van de speler met de kleinste UUID, anders telt
     * de tijd dubbel.
     */
    private List<CountEntry> pairs(PlayerFilter filter, Period period, int limit) throws SQLException {
        String name = "COALESCE((SELECT e.player_name FROM events e WHERE e.player_uuid = %s ORDER BY e.created_at DESC LIMIT 1), %s)";
        return counts("SELECT " + String.format(name, "p.player_uuid", "p.player_uuid") + " || ' + ' || "
                + String.format(name, "j.value", "j.value") + " AS pair, SUM(p.interval_ms) AS t "
                + "FROM position_samples p, json_each(p.nearby) j "
                + "WHERE p.nearby IS NOT NULL AND p.player_uuid < j.value" + filter.and("p.player_uuid") + filter.and("j.value")
                + period.and("p.created_at")
                + " GROUP BY p.player_uuid, j.value ORDER BY t DESC LIMIT ?", limit);
    }

    /** Als {@link #topSubtypes}, maar telt {@code value} op (aantal items, levenspunten) in plaats van rijen. */
    private List<CountEntry> topValues(String type, Scope who, int limit) throws SQLException {
        return counts("SELECT subtype, ROUND(SUM(value)) AS n FROM events WHERE type = '" + type + "'" + who.and()
                + " GROUP BY subtype ORDER BY n DESC LIMIT ?", who.args(limit));
    }

    private long single(String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = prepare(sql, params); ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        }
    }

    private List<CountEntry> counts(String sql, Object... params) throws SQLException {
        List<CountEntry> result = new ArrayList<>();
        try (PreparedStatement ps = prepare(sql, params); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(new CountEntry(rs.getString(1), rs.getLong(2)));
            }
        }
        return result;
    }

    private List<PlayerSummary> summaries(String sql, Object... params) throws SQLException {
        List<PlayerSummary> result = new ArrayList<>();
        try (PreparedStatement ps = prepare(sql, params); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(new PlayerSummary(rs.getString(1), rs.getString(2),
                        rs.getLong(3), rs.getLong(4), rs.getLong(5), rs.getLong(6), rs.getLong(7),
                        rs.getLong(8), rs.getLong(9), rs.getLong(10), rs.getLong(11),
                        PlayerFilter.isBot(UUID.fromString(rs.getString(1)))));
            }
        }
        return result;
    }

    private PreparedStatement prepare(String sql, Object... params) throws SQLException {
        PreparedStatement ps = connection.prepareStatement(sql);
        for (int i = 0; i < params.length; i++) {
            ps.setObject(i + 1, params[i]);
        }
        return ps;
    }

    /** Schrijft alles weg en sluit de database. Blokkeert maximaal 10 seconden. */
    @Override
    public void close() {
        executor.execute(() -> {
            if (!flushNow(true) && !flushNow(true) && unsavedRows > 0) { // laatste kans, dus twee keer
                logger.severe("Bij het afsluiten konden " + unsavedRows + " rijen niet worden opgeslagen. Die zijn verloren.");
            }
            if (connection != null && runId >= 0) {
                endRun(runId, runStart, System.currentTimeMillis(), "STOPPED");
            }
            try {
                if (connection != null) {
                    connection.close();
                    connection = null;
                }
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Fout bij sluiten van de database", e);
            }
        });
        executor.shutdown();
        try {
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                logger.warning("Database sloot niet binnen 10 seconden; mogelijk is er data verloren.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

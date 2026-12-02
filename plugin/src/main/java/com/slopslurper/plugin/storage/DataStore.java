package com.slopslurper.plugin.storage;

import com.slopslurper.plugin.storage.stats.ActivityStats;
import com.slopslurper.plugin.storage.stats.ChunkHeat;
import com.slopslurper.plugin.storage.stats.Overview;
import com.slopslurper.plugin.storage.stats.PlayerDetail;
import com.slopslurper.plugin.storage.stats.PlayerSummary;
import com.slopslurper.plugin.storage.stats.PositionHeat;
import com.slopslurper.plugin.storage.stats.ServerStats;
import com.slopslurper.plugin.storage.stats.Stats;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Opslag voor spelersdata. Listeners, commando's en het dashboard praten alleen met deze
 * interface, zodat we later een centrale opslag (MySQL, of een centrale API) kunnen
 * toevoegen naast {@link SqliteDataStore} zonder de rest van de plugin aan te passen.
 *
 * Alle query-methodes zijn asynchroon: ze draaien nooit op de main thread.
 */
public interface DataStore {

    void open() throws Exception;

    void close();

    /**
     * Zet een event in de wachtrij; het wordt binnen een paar seconden gebundeld weggeschreven.
     * Veilig en goedkoop om vanaf de main thread (bijv. in een event listener) aan te roepen.
     */
    void recordEvent(GameEvent event);

    /**
     * Slaat de stand van een sessie op (nieuw of bijgewerkt, op basis van het id).
     * Gaat via dezelfde wachtrij als events, dus ook goedkoop vanaf de main thread.
     */
    void saveSession(SessionRecord session);

    /** Zet een positie-sample in de wachtrij. Net als events goedkoop vanaf de main thread. */
    void recordPosition(PositionSample sample);

    /** Zet een meting van de server in de wachtrij. */
    void recordServerSample(ServerSample sample);

    /** Client-info bij de laatste sessie van de speler. Na de sessie zelf weggeschreven. */
    void saveClientInfo(ClientInfo info);

    /** Schrijft de wachtrij weg op de achtergrond. */
    void flushAsync();

    /**
     * Deelt op de achtergrond de nieuwe minuten in naar activiteit, tot {@code delayMs} geleden.
     * De vertraging geeft trackers die later wegschrijven (AFK, totalen) de tijd.
     */
    void updateActivityAsync(long delayMs);

    CompletableFuture<BlockStats> getBlockStats(UUID player, int limit);

    /** Server-breed overzicht: totalen, top-blokken en meest actieve spelers. */
    CompletableFuture<Overview> getOverview(int limit, PlayerFilter filter);

    /** Alle spelers waarvan data bestaat, meest actief eerst. */
    CompletableFuture<List<PlayerSummary>> getPlayers(PlayerFilter filter);

    /**
     * Details van één speler.
     *
     * @param activitySince alleen activiteit vanaf dit tijdstip (epoch ms) meenemen
     */
    CompletableFuture<Optional<PlayerDetail>> getPlayer(UUID player, int limit, long activitySince);

    /**
     * Gebroken blokken per chunk, voor de heatmap.
     *
     * @param player alleen deze speler, of {@code null} voor iedereen binnen {@code filter}
     */
    CompletableFuture<List<ChunkHeat>> getBlockBreakHeatmap(UUID player, PlayerFilter filter);

    /**
     * Doorgebrachte tijd per chunk, uit de positie-samples.
     *
     * @param player alleen deze speler, of {@code null} voor iedereen binnen {@code filter}
     * @param world  alleen deze wereld, of {@code null} voor alle werelden
     */
    CompletableFuture<List<PositionHeat>> getPositionHeatmap(UUID player, String world, PlayerFilter filter);

    /**
     * Sessies, doden, gevecht, items en beweging.
     *
     * @param player alleen deze speler, of {@code null} voor iedereen binnen {@code filter}
     * @param since  begin van de periode voor de gegevens per dag (epoch ms)
     */
    CompletableFuture<Stats> getStats(UUID player, int limit, long since, PlayerFilter filter);

    /**
     * Tijd per activiteit, uit de indeling per minuut.
     *
     * @param player alleen deze speler, of {@code null} voor iedereen binnen {@code filter}
     *               (dan ook de verdeling per speler)
     * @param since  begin van de periode (epoch ms)
     */
    CompletableFuture<ActivityStats> getActivity(UUID player, long since, PlayerFilter filter);

    /**
     * Hoe de server draaide: per uur sinds {@code since}, en weer en dag/nacht in die periode.
     * Plus de clients van de spelers (laatste sessie per speler); alleen daarvoor telt {@code filter}.
     */
    CompletableFuture<ServerStats> getServerStats(long since, PlayerFilter filter);
}

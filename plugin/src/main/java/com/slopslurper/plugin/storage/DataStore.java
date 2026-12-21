package com.slopslurper.plugin.storage;

import com.slopslurper.plugin.storage.stats.ActivityDay;
import com.slopslurper.plugin.storage.stats.ActivityStats;
import com.slopslurper.plugin.storage.stats.ChunkHeat;
import com.slopslurper.plugin.storage.stats.Overview;
import com.slopslurper.plugin.storage.stats.PlayerDetail;
import com.slopslurper.plugin.storage.stats.PlayerSummary;
import com.slopslurper.plugin.storage.stats.PositionHeat;
import com.slopslurper.plugin.storage.stats.Retention;
import com.slopslurper.plugin.storage.stats.ServerStats;
import com.slopslurper.plugin.storage.stats.SessionRow;
import com.slopslurper.plugin.storage.stats.Stats;

import java.time.ZoneId;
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
    CompletableFuture<Overview> getOverview(int limit, PlayerFilter filter, Period period);

    /** Alle spelers met data in de periode, meest actief eerst. */
    CompletableFuture<List<PlayerSummary>> getPlayers(PlayerFilter filter, Period period);

    /**
     * Details van één speler. Leeg als de speler niet bestaat; deed hij alleen niets in de
     * periode, dan zijn de aantallen nul.
     */
    CompletableFuture<Optional<PlayerDetail>> getPlayer(UUID player, int limit, Period period);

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
    CompletableFuture<List<PositionHeat>> getPositionHeatmap(UUID player, String world, PlayerFilter filter, Period period);

    /**
     * Sessies, doden, gevecht, items en beweging.
     *
     * @param player alleen deze speler, of {@code null} voor iedereen binnen {@code filter}
     */
    CompletableFuture<Stats> getStats(UUID player, int limit, Period period, PlayerFilter filter);

    /**
     * Tijd per activiteit, uit de indeling per minuut.
     *
     * @param player alleen deze speler, of {@code null} voor iedereen binnen {@code filter}
     *               (dan ook de verdeling per speler)
     */
    CompletableFuture<ActivityStats> getActivity(UUID player, Period period, PlayerFilter filter);

    /**
     * Alle sessies die (deels) in de periode vallen, nieuwste eerst.
     *
     * @param player alleen deze speler, of {@code null} voor iedereen binnen {@code filter}
     */
    CompletableFuture<List<SessionRow>> getSessions(UUID player, Period period, PlayerFilter filter);

    /**
     * Tijd per activiteit, per dag en per speler; oudste dag eerst.
     *
     * @param player alleen deze speler, of {@code null} voor iedereen binnen {@code filter}
     * @param zone   tijdzone die bepaalt wanneer een dag begint
     */
    CompletableFuture<List<ActivityDay>> getActivityPerDay(UUID player, Period period, PlayerFilter filter, ZoneId zone);

    /** Nieuwe en terugkerende spelers in de periode, en wie er (sinds het begin) terugkwam of stopte. */
    CompletableFuture<Retention> getRetention(int limit, PlayerFilter filter, Period period);

    /**
     * Hoe de server draaide: per uur (minstens de laatste 24 uur), en weer en dag/nacht in die periode.
     * Plus de clients van de spelers (laatste sessie per speler); alleen daarvoor telt {@code filter}.
     */
    CompletableFuture<ServerStats> getServerStats(Period period, PlayerFilter filter);
}

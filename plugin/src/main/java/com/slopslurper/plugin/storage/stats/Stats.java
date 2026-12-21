package com.slopslurper.plugin.storage.stats;

import java.util.List;

/**
 * Sessies, doden, gevecht, items en beweging, voor één speler of de hele server.
 *
 * @param sessions    aantal sessies (ook als ze deels in de periode vallen)
 * @param playtimeMs  totale speeltijd, waarvan {@code afkMs} AFK
 * @param intervals   sessies die in de gevraagde periode vallen; het dashboard verdeelt ze over
 *                    dagen in de tijdzone van de kijker
 * @param blocks      gebroken en geplaatste blokken per uur in de gevraagde periode
 * @param movement    geschatte afstand in blokken per manier van verplaatsen: {@code FOOT},
 *                    {@code CREATIVE} of het voertuig
 * @param interactions gebruikte blokken met aantal keer
 * @param deaths      de laatste doden met plek, nieuwste eerst
 */
public record Stats(
        long sessions,
        long playtimeMs,
        long afkMs,
        List<Interval> intervals,
        List<BlockBucket> blocks,
        List<CountEntry> mobKills,
        List<CountEntry> pvpVictims,
        List<CountEntry> deathCauses,
        PlayerDetail.Health health,
        PlayerDetail.Crafting crafting,
        List<CountEntry> catches,
        List<CountEntry> movement,
        List<Death> deaths,
        Items items,
        List<CountEntry> interactions,
        long sleeps,
        Progress progress,
        Client client,
        Farming farming,
        Animals animals,
        World world,
        Trading trading,
        Social social
) {

    /** Boeren: rijp geoogst, gezaaid en bottenmeel (aantal keer per gewas of blok). */
    public record Farming(List<CountEntry> harvested, List<CountEntry> planted, List<CountEntry> fertilized) {
    }

    /**
     * @param sheared aantal keer geschoren per soort
     * @param ridden  totale rijtijd per soort (paard, boot, ...), in ms
     */
    public record Animals(List<CountEntry> bred, List<CountEntry> tamed, List<CountEntry> sheared, List<CountEntry> ridden) {
    }

    /**
     * @param changes   aantal keer naar elke wereld gewisseld
     * @param portals   aantal keer per soort portaal
     * @param teleports aantal teleports per oorzaak
     */
    public record World(List<CountEntry> changes, List<CountEntry> portals, List<CountEntry> teleports) {
    }

    /**
     * @param bought      gekochte items (aantal)
     * @param professions aantal ruilen per beroep van de villager
     * @param emeralds    totaal uitgegeven emeralds
     * @param containers  aantal keer geopend per soort opslag
     */
    public record Trading(List<CountEntry> bought, List<CountEntry> professions, long emeralds, List<CountEntry> containers) {
    }

    /**
     * @param chatMessages aantal chatberichten (nooit de inhoud)
     * @param commands     gebruik per commando (alleen de naam)
     * @param pairs        alleen voor de hele server: wie het langst samen speelde ("A + B", in ms); per speler {@code null}
     */
    public record Social(long chatMessages, List<CountEntry> commands, List<CountEntry> pairs) {
    }

    /** Client van de laatste sessie (alleen voor één speler); {@code null} als die niet bekend is. */
    public record Client(String brand, String version, String locale, Integer pingAvgMs, long since) {
    }

    /** {@code broken} in aantal keer, de rest in aantal items. */
    public record Items(List<CountEntry> pickedUp, List<CountEntry> dropped, List<CountEntry> broken) {
    }

    /**
     * @param xp           verdiende XP per bron
     * @param levels       aantal keer een level omhoog (opgeteld)
     * @param advancements de laatste advancements, nieuwste eerst
     */
    public record Progress(List<CountEntry> xp, long levels, List<Advancement> advancements) {
    }

    /** @param sinceJoinMs tijd sinds de eerste join, {@code playtimeMs} alleen de speeltijd */
    public record Advancement(String player, String key, long time, long sinceJoinMs, long playtimeMs) {
    }

    public record Interval(long start, long end, long afkMs) {
    }

    /** @param hourStart begin van het uur in epoch-milliseconden (UTC) */
    public record BlockBucket(long hourStart, long broken, long placed) {
    }

    /** @param x {@code null} als de plek onbekend is (net als y en z) */
    public record Death(String player, String cause, String world, Integer x, Integer y, Integer z, long time) {
    }
}

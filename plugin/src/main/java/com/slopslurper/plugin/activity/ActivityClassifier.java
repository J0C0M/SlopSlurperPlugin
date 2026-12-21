package com.slopslurper.plugin.activity;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Bepaalt per minuut waar een speler mee bezig was, met vaste regels.
 *
 * AFK gaat voor. Anders krijgt elke activiteit punten uit de events van die minuut, en wint
 * de hoogste score. Onder {@link #MIN_SCORE} is het {@link Activity#OTHER}: online, maar zonder
 * duidelijke bezigheid (rondhangen, chatten, inventory).
 *
 * Bewust zonder Bukkit, zodat de regels los te testen zijn. Pas je de regels aan, verhoog dan
 * {@link #VERSION}: dan wordt alle bestaande data opnieuw ingedeeld.
 */
public final class ActivityClassifier {

    /** Versie van de regels. Hoger = alles opnieuw indelen. */
    public static final int VERSION = 3; // 2: boeren (FARMING), 3: handelen (TRADING) en alle boeren-events

    /** Zo lang AFK binnen een minuut, en de hele minuut telt als AFK. */
    static final long AFK_MS = 30_000;

    /** Minder punten dan dit is geen duidelijke bezigheid. */
    static final double MIN_SCORE = 1.5;

    /** Zoveel blokken per minuut lopen of varen telt als verkennen (één punt per 40 blokken). */
    static final double EXPLORE_BLOCKS = 80;
    static final double BLOCKS_PER_POINT = 40;

    /** Een sprong groter dan dit tussen twee posities is een teleport of respawn, geen afstand. */
    static final double MAX_STEP = 100;

    /** Een event of totaal uit een tracker. {@code count} is het aantal keer (bij totalen meer dan 1). */
    public record Event(String type, String subtype, int count) {
    }

    /** Een positie-sample (te voet of in een voertuig, dat maakt voor de afstand niet uit). */
    public record Sample(String world, int x, int z) {
    }

    /** Alles wat bekend is over één minuut van één speler. */
    public record Minute(List<Event> events, List<Sample> samples, long afkMs) {
    }

    /** Alleen deze events zeggen iets over de bezigheid; de rest wordt niet eens opgehaald. Zie {@link #scores}. */
    public static final Set<String> EVENT_TYPES = Set.of("block_break", "block_place", "mob_kill", "pvp_kill",
            "damage_dealt", "craft", "smelt", "enchant", "anvil", "brew", "interact", "fish",
            "harvest", "plant", "fertilize", "trade");

    private static final Set<String> MINED = Set.of(
            "STONE", "COBBLESTONE", "DEEPSLATE", "COBBLED_DEEPSLATE", "ANDESITE", "DIORITE", "GRANITE", "TUFF",
            "CALCITE", "DRIPSTONE_BLOCK", "POINTED_DRIPSTONE", "SMOOTH_BASALT", "BASALT", "BLACKSTONE", "NETHERRACK",
            "END_STONE", "OBSIDIAN", "AMETHYST_BLOCK", "BUDDING_AMETHYST", "MAGMA_BLOCK", "SANDSTONE", "RED_SANDSTONE",
            "TERRACOTTA", "ANCIENT_DEBRIS", "RAW_IRON_BLOCK", "RAW_COPPER_BLOCK", "RAW_GOLD_BLOCK");

    private static final Set<String> GATHERED = Set.of(
            "DIRT", "GRASS_BLOCK", "COARSE_DIRT", "ROOTED_DIRT", "PODZOL", "MYCELIUM", "MUD", "SAND", "RED_SAND",
            "GRAVEL", "CLAY", "SNOW", "SNOW_BLOCK", "ICE", "SHORT_GRASS", "TALL_GRASS", "FERN", "LARGE_FERN",
            "DEAD_BUSH", "SUGAR_CANE", "BAMBOO", "CACTUS", "PUMPKIN", "MELON", "VINE", "MOSS_BLOCK", "MOSS_CARPET",
            "WHEAT", "CARROTS", "POTATOES", "BEETROOTS", "SWEET_BERRY_BUSH", "KELP", "KELP_PLANT", "SEAGRASS",
            "LEAF_LITTER", "SOUL_SAND", "SOUL_SOIL");

    /** Rechtsklik op deze blokken (uit de interactie-tracker) is crafting. */
    private static final Set<String> STATIONS = Set.of(
            "CRAFTING_TABLE", "FURNACE", "BLAST_FURNACE", "SMOKER", "BREWING_STAND", "ENCHANTING_TABLE",
            "GRINDSTONE", "LOOM", "STONECUTTER", "CARTOGRAPHY_TABLE", "SMITHING_TABLE", "ANVIL", "CHIPPED_ANVIL",
            "DAMAGED_ANVIL");

    private ActivityClassifier() {
    }

    public static Activity classify(Minute minute) {
        if (minute.afkMs() >= AFK_MS) {
            return Activity.AFK;
        }
        Map<Activity, Double> score = scores(minute);
        Activity best = Activity.OTHER;
        double bestScore = MIN_SCORE - 1e-9;
        // Bij gelijke score wint de eerste in de enum-volgorde
        for (Activity a : Activity.values()) {
            double s = score.getOrDefault(a, 0.0);
            if (s > bestScore) {
                best = a;
                bestScore = s;
            }
        }
        return best;
    }

    static Map<Activity, Double> scores(Minute minute) {
        Map<Activity, Double> score = new EnumMap<>(Activity.class);
        for (Event e : minute.events()) {
            String sub = e.subtype() == null ? "" : e.subtype();
            int n = Math.max(1, e.count());
            switch (e.type()) {
                case "block_break" -> add(score, brokenBlock(sub), n);
                // Fakkels zet je ook neer tijdens het mijnen; dat is geen bouwen
                case "block_place" -> add(score, CROP_BLOCKS.contains(sub) ? Activity.FARMING : Activity.BUILDING,
                        sub.endsWith("TORCH") ? 0.25 * n : n);
                case "mob_kill", "pvp_kill" -> add(score, Activity.COMBAT, 3.0 * n);
                // Totaal per minuut: telt minder, want de tijd is minder precies (zie TotalsTracker)
                case "damage_dealt" -> add(score, Activity.COMBAT, 0.5 * n);
                case "craft", "smelt" -> add(score, Activity.CRAFTING, 2.0 * n);
                case "enchant", "anvil", "brew" -> add(score, Activity.CRAFTING, 3.0 * n);
                case "interact" -> {
                    if (STATIONS.contains(sub)) {
                        add(score, Activity.CRAFTING, 1.0 * n);
                    }
                }
                case "fish" -> add(score, Activity.FISHING, 4.0 * n);
                // Oogsten en zaaien wegen zwaarder dan het blok-event dat er ook bij hoort
                case "harvest", "plant" -> add(score, Activity.FARMING, 2.0 * n);
                case "fertilize" -> add(score, Activity.FARMING, 1.0 * n);
                // Eén ruil is al een duidelijke keuze: de villager opzoeken en het menu openen kost ook tijd
                case "trade" -> add(score, Activity.TRADING, 2.0 * n);
                default -> {
                    // Doden, eten, XP, sessies en dergelijke zeggen niets over de bezigheid
                }
            }
        }
        double travelled = distance(minute.samples());
        if (travelled >= EXPLORE_BLOCKS) {
            add(score, Activity.EXPLORING, travelled / BLOCKS_PER_POINT);
        }
        return score;
    }

    /** Gewasblokken: afbreken (ook onrijp) of planten hoort bij boeren, niet bij bouwen. */
    static final Set<String> CROP_BLOCKS = Set.of("WHEAT", "CARROTS", "POTATOES", "BEETROOTS", "NETHER_WART", "COCOA",
            "MELON", "PUMPKIN", "MELON_STEM", "PUMPKIN_STEM", "TORCHFLOWER_CROP", "PITCHER_CROP", "SWEET_BERRY_BUSH", "FARMLAND");

    static Activity brokenBlock(String block) {
        if (CROP_BLOCKS.contains(block)) {
            return Activity.FARMING;
        }
        if (MINED.contains(block) || block.endsWith("_ORE")) {
            return Activity.MINING;
        }
        if (GATHERED.contains(block) || block.endsWith("_LOG") || block.endsWith("_WOOD") || block.endsWith("_STEM")
                || block.endsWith("_LEAVES") || block.endsWith("_SAPLING") || block.endsWith("_MUSHROOM")) {
            return Activity.GATHERING;
        }
        // De rest (planken, glas, eigen bouwsels) is afbreken of verbouwen
        return Activity.BUILDING;
    }

    /** Horizontale afstand langs de samples, zonder teleports en wereldwissels. */
    static double distance(List<Sample> samples) {
        double total = 0;
        for (int i = 1; i < samples.size(); i++) {
            Sample a = samples.get(i - 1), b = samples.get(i);
            if (!a.world().equals(b.world())) {
                continue;
            }
            double step = Math.hypot(b.x() - a.x(), b.z() - a.z());
            if (step <= MAX_STEP) {
                total += step;
            }
        }
        return total;
    }

    /**
     * Een losse minuut "overig" tussen twee minuten met dezelfde activiteit hoort daar meestal bij,
     * bijvoorbeeld een minuut zonder vangst tijdens het vissen. {@code minutes} zijn opeenvolgend.
     */
    public static void smooth(Activity[] minutes) {
        for (int i = 1; i < minutes.length - 1; i++) {
            if (minutes[i] == Activity.OTHER && minutes[i - 1] == minutes[i + 1]
                    && minutes[i - 1] != Activity.OTHER && minutes[i - 1] != Activity.AFK) {
                minutes[i] = minutes[i - 1];
            }
        }
    }

    private static void add(Map<Activity, Double> score, Activity activity, double points) {
        score.merge(activity, points, Double::sum);
    }
}

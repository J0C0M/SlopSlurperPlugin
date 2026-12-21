package com.slopslurper.plugin.activity;

import com.slopslurper.plugin.activity.ActivityClassifier.Event;
import com.slopslurper.plugin.activity.ActivityClassifier.Minute;
import com.slopslurper.plugin.activity.ActivityClassifier.Sample;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ActivityClassifierTest {

    private static Activity classify(List<Event> events, List<Sample> samples, long afkMs) {
        return ActivityClassifier.classify(new Minute(events, samples, afkMs));
    }

    private static Activity classify(Event... events) {
        return classify(List.of(events), List.of(), 0);
    }

    private static Event times(String type, String subtype, int n) {
        return new Event(type, subtype, n);
    }

    /** Samples in een rechte lijn, {@code step} blokken uit elkaar. */
    private static List<Sample> walk(int samples, int step) {
        List<Sample> list = new ArrayList<>();
        for (int i = 0; i < samples; i++) {
            list.add(new Sample("world", i * step, 0));
        }
        return list;
    }

    @Test
    void nothingIsOther() {
        assertEquals(Activity.OTHER, classify());
    }

    @Test
    void oneBlockIsTooLittle() {
        assertEquals(Activity.OTHER, classify(times("block_break", "STONE", 1)));
    }

    @Test
    void stoneAndOreIsMining() {
        assertEquals(Activity.MINING, classify(times("block_break", "STONE", 8), times("block_break", "DEEPSLATE_IRON_ORE", 2)));
    }

    @Test
    void woodIsGathering() {
        assertEquals(Activity.GATHERING, classify(times("block_break", "OAK_LOG", 4), times("block_break", "OAK_LEAVES", 6)));
    }

    @Test
    void placingIsBuilding() {
        assertEquals(Activity.BUILDING, classify(times("block_place", "OAK_PLANKS", 12), times("block_break", "STONE", 2)));
    }

    @Test
    void breakingOwnBlocksIsBuilding() {
        assertEquals(Activity.BUILDING, classify(times("block_break", "OAK_PLANKS", 5)));
    }

    @Test
    void torchesWhileMiningStayMining() {
        assertEquals(Activity.MINING, classify(times("block_break", "STONE", 4), times("block_place", "TORCH", 8)));
    }

    @Test
    void harvestingAndSowingIsFarming() {
        // Zo komt het binnen: het blok-event en het boeren-event van dezelfde actie
        assertEquals(Activity.FARMING, classify(times("block_break", "WHEAT", 3), times("harvest", "WHEAT", 3),
                times("block_place", "WHEAT", 3), times("plant", "WHEAT", 3)));
    }

    @Test
    void tradingIsTrading() {
        assertEquals(Activity.TRADING, classify(times("trade", "BREAD", 1)));
        assertEquals(Activity.TRADING, classify(times("trade", "EMERALD", 3), times("block_break", "STONE", 2)));
    }

    @Test
    void oneTradeDuringOtherWorkIsNotTrading() {
        assertEquals(Activity.MINING, classify(times("trade", "BREAD", 1), times("block_break", "STONE", 10)));
    }

    @Test
    void cropBlocksAloneAreFarmingNotBuilding() {
        // Zonder de boeren-tracker (uit in de config) toch geen "bouwen"
        assertEquals(Activity.FARMING, classify(times("block_place", "CARROTS", 6), times("block_break", "FARMLAND", 1)));
    }

    @Test
    void killsBeatAFewBlocks() {
        assertEquals(Activity.COMBAT, classify(times("mob_kill", "ZOMBIE", 2), times("block_break", "DIRT", 3)));
    }

    @Test
    void damageTotalsCountAsCombat() {
        assertEquals(Activity.COMBAT, classify(times("damage_dealt", "SKELETON", 6)));
    }

    @Test
    void craftingAndStations() {
        assertEquals(Activity.CRAFTING, classify(times("craft", "STONE_PICKAXE", 1), times("interact", "CRAFTING_TABLE", 1)));
    }

    @Test
    void doorsAreNotCrafting() {
        assertEquals(Activity.OTHER, classify(times("interact", "OAK_DOOR", 10)));
    }

    @Test
    void oneCatchIsFishing() {
        assertEquals(Activity.FISHING, classify(times("fish", "COD", 1)));
    }

    @Test
    void walkingFarIsExploring() {
        // 6 stappen van 25 blokken = 150 blokken in een minuut
        assertEquals(Activity.EXPLORING, classify(List.of(), walk(7, 25), 0));
    }

    @Test
    void walkingABitIsNot() {
        assertEquals(Activity.OTHER, classify(List.of(), walk(7, 5), 0));
    }

    @Test
    void teleportsDoNotCount() {
        List<Sample> samples = List.of(new Sample("world", 0, 0), new Sample("world", 5000, 0));
        assertEquals(0, ActivityClassifier.distance(samples));
    }

    @Test
    void worldChangesDoNotCount() {
        List<Sample> samples = List.of(new Sample("world", 0, 0), new Sample("world_nether", 50, 0));
        assertEquals(0, ActivityClassifier.distance(samples));
    }

    @Test
    void afkWins() {
        assertEquals(Activity.AFK, classify(List.of(times("block_break", "STONE", 20)), List.of(), 30_000));
    }

    @Test
    void shortAfkDoesNot() {
        assertEquals(Activity.MINING, classify(List.of(times("block_break", "STONE", 20)), List.of(), 10_000));
    }

    @Test
    void smoothFillsSingleGap() {
        Activity[] m = {Activity.FISHING, Activity.OTHER, Activity.FISHING, Activity.OTHER, Activity.OTHER, Activity.MINING};
        ActivityClassifier.smooth(m);
        assertArrayEquals(new Activity[]{Activity.FISHING, Activity.FISHING, Activity.FISHING,
                Activity.OTHER, Activity.OTHER, Activity.MINING}, m);
    }

    @Test
    void smoothLeavesAfkAlone() {
        Activity[] m = {Activity.AFK, Activity.OTHER, Activity.AFK};
        ActivityClassifier.smooth(m);
        assertArrayEquals(new Activity[]{Activity.AFK, Activity.OTHER, Activity.AFK}, m);
    }
}

package com.slopslurper.plugin.storage;

/**
 * Alle waarden voor {@code events.type}. Eén plek, zodat queries en trackers dezelfde
 * namen gebruiken. Voeg hier een constante toe als je een nieuwe tracker bouwt.
 */
public final class EventTypes {

    /** subtype = bloktype, item = gereedschap. */
    public static final String BLOCK_BREAK = "block_break";

    /** subtype = bloktype, item = item in de hand (meestal hetzelfde blok). */
    public static final String BLOCK_PLACE = "block_place";

    /**
     * Speler doodt een mob. subtype = mobtype, item = wapen, plek = waar de mob stierf,
     * meta.distance = afstand tot de mob (handig voor pijl en boog).
     */
    public static final String MOB_KILL = "mob_kill";

    /**
     * Speler doodt een andere speler. subtype = naam van het slachtoffer, item = wapen,
     * meta.victim = UUID van het slachtoffer.
     */
    public static final String PVP_KILL = "pvp_kill";

    /**
     * Speler gaat dood. subtype = oorzaak: het type van de dader als die er is
     * ({@code ZOMBIE}, {@code PLAYER}, ...), anders het schadetype ({@code FALL}, {@code LAVA}, ...).
     * meta: damage_type, killer (naam bij PvP), items_lost, xp_lost, keep_inventory,
     * alive_ms (speeltijd sinds de vorige dood), session_ms (tijd sinds inloggen).
     */
    public static final String DEATH = "death";

    /** Vangst bij het vissen. subtype = gevangen item of entity, plek = dobber, meta.xp = XP. */
    public static final String FISH = "fish";

    /** Opgetelde schade die een speler uitdeelt. subtype = type slachtoffer, item = wapen, value = levenspunten, meta.count = treffers. */
    public static final String DAMAGE_DEALT = "damage_dealt";

    /** Opgetelde schade die een speler krijgt. subtype = oorzaak (zoals bij DEATH), value = levenspunten, meta.count = treffers. */
    public static final String DAMAGE_TAKEN = "damage_taken";

    /** Opgetelde genezing. subtype = reden (bijv. SATIATED), value = levenspunten. */
    public static final String HEAL = "heal";

    /** Speler eet iets. subtype = item, meta.food_level = honger vooraf. */
    public static final String EAT = "eat";

    /** Speler craft iets. subtype = item, value = aantal, meta.grid = table of inventory. */
    public static final String CRAFT = "craft";

    /** Speler haalt iets uit een oven. subtype = item, value = aantal, meta.station. */
    public static final String SMELT = "smelt";

    /** Enchanten aan de tafel. subtype = item, meta: enchants ("sharpness:3,..."), levels (betaald), required_level. */
    public static final String ENCHANT = "enchant";

    /** Aambeeld. subtype = RENAME, REPAIR, COMBINE of ENCHANT (boek), item = resultaat, meta: levels, renamed. */
    public static final String ANVIL = "anvil";

    /** Gebrouwen drankjes, op naam van wie de stand het laatst opende. subtype = drankje, item = soort fles, value = aantal, meta.ingredient. */
    public static final String BREW = "brew";

    /** Opgeteld gebruik van blokken met rechtsklik. subtype = bloktype, value = aantal keer. */
    public static final String INTERACT = "interact";

    /** Speler gaat slapen. subtype = soort bed, plek = bed. */
    public static final String SLEEP = "sleep";

    /** Opgeteld opgepakte items. subtype = item, value = aantal. */
    public static final String PICKUP = "pickup";

    /** Opgeteld weggegooide items. subtype = item, value = aantal. */
    public static final String DROP = "drop";

    /** Gereedschap of armor gaat kapot. subtype = item. */
    public static final String ITEM_BREAK = "item_break";

    /** Opgeteld verdiende XP. subtype = bron (bijv. ENTITY_DEATH), value = XP. */
    public static final String XP = "xp";

    /** Level omhoog. subtype = het nieuwe level, value = aantal levels erbij. */
    public static final String LEVEL = "level";

    /** Advancement behaald. subtype = naam (bijv. story/mine_stone), meta: since_join_ms, playtime_ms. */
    public static final String ADVANCEMENT = "advancement";

    /** Speler fokt dieren. subtype = soort jong, item = voer. */
    public static final String BREED = "breed";

    /** Speler temt een dier. subtype = soort. */
    public static final String TAME = "tame";

    /** Speler scheert een dier. subtype = soort, value = aantal items (bijv. wol), meta.drop = welk item. */
    public static final String SHEAR = "shear";

    /** Een rit is voorbij. subtype = waarop (HORSE, PIG, OAK_BOAT, MINECART, ...), value = duur in ms. */
    public static final String RIDE = "ride";

    /** Speler komt in een andere wereld. subtype = nieuwe wereld, meta.from = vorige. */
    public static final String WORLD_CHANGE = "world_change";

    /** Speler gebruikt een portaal. subtype = NETHER_PORTAL, END_PORTAL of END_GATEWAY, plek = vertrek, meta.to = wereld. */
    public static final String PORTAL = "portal";

    /** Teleport. subtype = oorzaak (COMMAND, ENDER_PEARL, CHORUS_FRUIT, ...), meta: to (wereld), distance (zelfde wereld). */
    public static final String TELEPORT = "teleport";

    /** Ruil met een villager. subtype = gekocht item, value = aantal, meta: price, emeralds, profession, villager_level. */
    public static final String TRADE = "trade";

    /** Opslag geopend. subtype = CHEST, BARREL, ENDER_CHEST, een shulkerbox of een entity (CHEST_MINECART, ...). */
    public static final String CONTAINER_OPEN = "container_open";

    /** Opgeteld aantal chatberichten (nooit de inhoud). value = aantal. */
    public static final String CHAT = "chat";

    /** Opgeteld gebruik van een commando. subtype = naam zonder argumenten, of UNKNOWN; value = aantal. */
    public static final String COMMAND = "command";

    /** Rijp gewas geoogst (of een meloen of pompoen). subtype = gewasblok, bijv. WHEAT. */
    public static final String HARVEST = "harvest";

    /** Gewas gezaaid of geplant. subtype = gewasblok, meta.on = waarop (FARMLAND, SOUL_SAND, ...). */
    public static final String PLANT = "plant";

    /** Bottenmeel gebruikt. subtype = blok waarop. */
    public static final String FERTILIZE = "fertilize";

    /** Speler komt online. meta.session = sessie-id. */
    public static final String SESSION_START = "session_start";

    /** Speler gaat offline. value = duur in ms, subtype = reden, meta.afk_ms = AFK-tijd. */
    public static final String SESSION_END = "session_end";

    /** Speler wordt AFK. created_at = moment van de laatste input (niet pas na de time-out). */
    public static final String AFK_START = "afk_start";

    /** Speler is terug. value = AFK-duur in ms, created_at = moment van de nieuwe input. */
    public static final String AFK_END = "afk_end";

    private EventTypes() {
    }
}

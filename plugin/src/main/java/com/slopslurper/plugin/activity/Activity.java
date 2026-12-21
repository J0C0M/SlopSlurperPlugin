package com.slopslurper.plugin.activity;

import java.util.Locale;

/** Waar een speler een minuut aan besteedt. De naam in kleine letters staat in de database en de API. */
public enum Activity {
    MINING("mijnen"),
    GATHERING("verzamelen"),
    BUILDING("bouwen"),
    COMBAT("vechten"),
    CRAFTING("crafting"),
    FISHING("vissen"),
    FARMING("boeren"),
    TRADING("handelen"),
    EXPLORING("verkennen"),
    AFK("AFK"),
    OTHER("overig");

    private final String label;

    Activity(String label) {
        this.label = label;
    }

    /** Nederlandse naam, voor het rapport en de export. */
    public String label() {
        return label;
    }

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}

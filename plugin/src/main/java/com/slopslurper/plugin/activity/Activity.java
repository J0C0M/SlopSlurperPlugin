package com.slopslurper.plugin.activity;

import java.util.Locale;

/** Waar een speler een minuut aan besteedt. De naam in kleine letters staat in de database en de API. */
public enum Activity {
    MINING,
    GATHERING,
    BUILDING,
    COMBAT,
    CRAFTING,
    FISHING,
    FARMING,
    TRADING,
    EXPLORING,
    AFK,
    OTHER;

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}

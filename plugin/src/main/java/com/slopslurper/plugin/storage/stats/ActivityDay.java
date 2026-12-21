package com.slopslurper.plugin.storage.stats;

import java.time.LocalDate;
import java.util.Map;

/**
 * Waar één speler op één dag zijn tijd aan besteedde.
 *
 * @param ms tijd per activiteit (zoals {@code mining}); wat niet voorkwam, ontbreekt
 */
public record ActivityDay(LocalDate day, String uuid, String name, boolean bot, Map<String, Long> ms) {
}

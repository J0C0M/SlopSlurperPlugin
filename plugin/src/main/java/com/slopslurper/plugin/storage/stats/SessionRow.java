package com.slopslurper.plugin.storage.stats;

/**
 * Eén sessie, voor de export.
 *
 * @param endedAt    epoch ms, of {@code null} als de speler nog online is
 * @param durationMs hele sessie, inclusief AFK
 */
public record SessionRow(String uuid, String name, boolean bot, long startedAt, Long endedAt, long durationMs,
                         long afkMs, String endReason) {
}

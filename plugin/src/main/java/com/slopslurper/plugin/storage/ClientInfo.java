package com.slopslurper.plugin.storage;

import java.util.UUID;

/**
 * Met welke client een speler in zijn huidige sessie speelt. Komt in de kolommen client_* en
 * ping_* van zijn laatste rij in {@code sessions}.
 *
 * @param brand       bijv. {@code vanilla}, {@code fabric}, {@code lunarclient}; {@code null} als de client het (nog) niet zei
 * @param protocol    protocolnummer van de client
 * @param version     Minecraft-versie, als die bekend is (zonder ViaVersion: die van de server)
 * @param locale      taal als BCP 47, bijv. {@code nl-NL}
 * @param pingAvgMs   gemiddelde ping in deze sessie tot nu toe
 * @param pingSamples aantal metingen achter dat gemiddelde
 */
public record ClientInfo(UUID playerUuid, String brand, int protocol, String version, String locale,
                         Integer pingAvgMs, int pingSamples) {
}

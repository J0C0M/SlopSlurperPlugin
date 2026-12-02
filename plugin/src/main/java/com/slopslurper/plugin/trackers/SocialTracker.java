package com.slopslurper.plugin.trackers;

import com.slopslurper.plugin.storage.EventTypes;
import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import java.util.Locale;

/**
 * Chatten en commando's, opgeteld per minuut. Om privacy-redenen nooit de inhoud:
 * Aliassen tellen apart als de server ze als eigen commando kent (bijv. {@code tp} en {@code teleport}).
 * <ul>
 *     <li>chat: alleen hoeveel berichten;</li>
 *     <li>commando's: alleen de naam ({@code msg}, niet {@code /msg Bob geheim}). Een commando dat de
 *     server niet kent, wordt {@code UNKNOWN}: een tikfout kan een wachtwoord zijn.</li>
 * </ul>
 * Met wie iemand speelt, komt uit de positie-samples (spelers in de buurt).
 */
public final class SocialTracker extends TotalsTracker {

    @Override
    public String id() {
        return "social";
    }

    @Override
    public String description() {
        return "chatberichten en commando's (zonder inhoud)";
    }

    /** Draait op een andere thread; tellen gebeurt op de main thread. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTask(context().plugin(), () -> {
            if (player.isOnline()) add(player, EventTypes.CHAT, null, null, 1);
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        add(event.getPlayer(), EventTypes.COMMAND, commandName(event.getMessage()), null, 1);
    }

    /** "/Minecraft:TP Bob" -> "tp"; onbekend -> "UNKNOWN". */
    static String commandName(String message) {
        String first = message.startsWith("/") ? message.substring(1) : message;
        int space = first.indexOf(' ');
        if (space >= 0) first = first.substring(0, space);
        String name = first.toLowerCase(Locale.ROOT);
        Command command = Bukkit.getCommandMap().getCommand(name);
        if (command == null) return "UNKNOWN";
        // "minecraft:help" en "help" zijn hetzelfde commando
        String known = command.getName().toLowerCase(Locale.ROOT);
        return known.substring(known.indexOf(':') + 1);
    }
}

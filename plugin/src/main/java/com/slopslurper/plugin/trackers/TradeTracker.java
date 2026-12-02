package com.slopslurper.plugin.trackers;

import com.slopslurper.plugin.storage.EventTypes;
import com.slopslurper.plugin.storage.GameEvent;
import io.papermc.paper.event.player.PlayerTradeEvent;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantRecipe;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/** Handelen met villagers, en opslag openen (kisten, vaten, shulkerboxen, enderkist). */
public final class TradeTracker extends EventTracker {

    private static final Set<InventoryType> STORAGE = EnumSet.of(InventoryType.CHEST, InventoryType.BARREL,
            InventoryType.SHULKER_BOX, InventoryType.ENDER_CHEST);

    @Override
    public String id() {
        return "trading";
    }

    @Override
    public String description() {
        return "handel met villagers en opslag openen";
    }

    /** Gaat per ruil af, ook bij shift-klik (dan meerdere keren). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTrade(PlayerTradeEvent event) {
        MerchantRecipe trade = event.getTrade();
        AbstractVillager merchant = event.getVillager();
        ItemStack result = trade.getResult();
        int emeralds = 0;
        for (ItemStack in : trade.getIngredients()) {
            if (in != null && in.getType() == Material.EMERALD) emeralds += in.getAmount();
        }
        String price = trade.getIngredients().stream()
                .filter(in -> in != null && !in.isEmpty())
                .map(in -> in.getType().name().toLowerCase(Locale.ROOT) + ":" + in.getAmount())
                .collect(Collectors.joining(","));
        GameEvent.Builder builder = GameEvent.of(EventTypes.TRADE, event.getPlayer())
                .subtype(result.getType())
                .at(merchant.getLocation())
                .value(result.getAmount())
                .meta("price", price)
                .meta("emeralds", emeralds);
        if (merchant instanceof Villager villager) {
            builder.meta("profession", villager.getProfession().getKey().getKey())
                    .meta("villager_level", villager.getVillagerLevel());
        } else {
            builder.meta("profession", merchant.getType().name().toLowerCase(Locale.ROOT));
        }
        record(builder.build());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        if (!STORAGE.contains(event.getInventory().getType()) || !(event.getPlayer() instanceof Player player)) {
            return;
        }
        // Wat er geopend wordt: het blok, of een entity (minecart met kist, ezel, ...)
        String what;
        Location where = event.getInventory().getLocation();
        InventoryHolder holder = event.getInventory().getHolder(false);
        if (event.getInventory().getType() == InventoryType.ENDER_CHEST) {
            what = Material.ENDER_CHEST.name();
            Block target = player.getTargetBlockExact(6);
            where = target != null && target.getType() == Material.ENDER_CHEST ? target.getLocation() : null;
        } else if (holder instanceof Entity entity) {
            what = entity.getType().name();
        } else if (where != null && where.getWorld() != null) {
            what = where.getBlock().getType().name();
        } else {
            return; // een plugin-menu, geen echte opslag
        }
        GameEvent.Builder builder = GameEvent.of(EventTypes.CONTAINER_OPEN, player).subtype(what);
        if (where != null) builder.at(where);
        record(builder.build());
    }
}

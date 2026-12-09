package com.slopslurper.plugin.trackers;

import com.slopslurper.plugin.storage.EventTypes;
import com.slopslurper.plugin.storage.GameEvent;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.block.BlockPlaceEvent;

import java.util.EnumSet;
import java.util.Set;

/**
 * Boeren als eigen bezigheid, in plaats van alleen "een tarweblok gebroken":
 * <ul>
 *     <li>{@code harvest}: alleen rijp gewas (leeftijd op het maximum), plus meloenen en pompoenen;</li>
 *     <li>{@code plant}: gewas zaaien of planten;</li>
 *     <li>{@code fertilize}: bottenmeel gebruiken.</li>
 * </ul>
 * Het gewone blok-event (breken, plaatsen) blijft daarnaast bestaan.
 */
public final class CropTracker extends EventTracker {

    /** Blokken die je zaait of plant en die groeien (met een leeftijd). */
    private static final Set<Material> CROPS = EnumSet.of(Material.WHEAT, Material.CARROTS, Material.POTATOES,
            Material.BEETROOTS, Material.NETHER_WART, Material.COCOA, Material.MELON_STEM, Material.PUMPKIN_STEM,
            Material.TORCHFLOWER_CROP, Material.PITCHER_CROP, Material.SWEET_BERRY_BUSH);

    /** Vruchten die als geheel blok groeien: oogsten is ze afbreken. */
    private static final Set<Material> FRUITS = EnumSet.of(Material.MELON, Material.PUMPKIN);

    @Override
    public String id() {
        return "farming";
    }

    @Override
    public String description() {
        return "oogsten, zaaien en bottenmeel";
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        Material type = block.getType();
        boolean ripe = FRUITS.contains(type)
                || (CROPS.contains(type) && block.getBlockData() instanceof Ageable crop && crop.getAge() >= crop.getMaximumAge());
        if (!ripe || type == Material.MELON_STEM || type == Material.PUMPKIN_STEM) {
            return; // onrijp afbreken is geen oogsten
        }
        record(GameEvent.of(EventTypes.HARVEST, event.getPlayer()).subtype(type).at(block).build());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlant(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        if (!CROPS.contains(block.getType())) {
            return;
        }
        record(GameEvent.of(EventTypes.PLANT, event.getPlayer())
                .subtype(block.getType())
                .at(block)
                .meta("on", block.getRelative(0, -1, 0).getType())
                .build());
    }

    /** Ook bottenmeel op gras of een boompje: dat is ook boerenwerk. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFertilize(BlockFertilizeEvent event) {
        if (event.getPlayer() == null) {
            return; // een dispenser
        }
        record(GameEvent.of(EventTypes.FERTILIZE, event.getPlayer())
                .subtype(event.getBlock().getType())
                .at(event.getBlock())
                .build());
    }
}

package org.dawnoftime.onceuponatown.building.schematic;

import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.dawnoftime.onceuponatown.Ouat;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.OptionalInt;

public final class SchematicConstants {
    private SchematicConstants() {}

    // Filter A: blocks the terrain scan skips past when descending to find ground. Not deleted, not placed.
    // Datapacks complete the list through this block tag. It holds the tree trunks (paths under a canopy must
    // not land on them) and the jigsaws (unconsumed connectors above the ground would make paths float).
    public static final TagKey<Block> SCAN_IGNORE =
        TagKey.create(Registries.BLOCK, Ouat.modResource("terrain_scan_ignored"));

    // Priority table for blocks deferred until after the main build loop.
    // Order: waterlogged blocks (0) -> water (1) -> lily pads (2).
    // Waterlogged blocks before water so the block occupies the space first; water fills after; lily pads float last.
    // Doors are NOT deferred: BuildGoal places the lower half in template order and immediately
    // places the upper half so the door is always complete in a single tick.
    private static final Map<Block, Integer> DEFERRED_PLACEMENT_PRIORITY;
    static {
        Map<Block, Integer> m = new HashMap<>();
        m.put(Blocks.WATER, 1);
        m.put(Blocks.LILY_PAD, 2);
        DEFERRED_PLACEMENT_PRIORITY = Collections.unmodifiableMap(m);
    }

    // Returns the deferred placement priority for a block state, or empty if the block should not be deferred.
    // Waterlogged states: 0 | water: 1 | lily pads: 2.
    public static OptionalInt getDeferredPriority(BlockState state) {
        if (state.hasProperty(BlockStateProperties.WATERLOGGED) && state.getValue(BlockStateProperties.WATERLOGGED)) {
            return OptionalInt.of(0);
        }
        Integer p = DEFERRED_PLACEMENT_PRIORITY.get(state.getBlock());
        return p != null ? OptionalInt.of(p) : OptionalInt.empty();
    }
}

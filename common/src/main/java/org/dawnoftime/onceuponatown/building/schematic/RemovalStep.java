package org.dawnoftime.onceuponatown.building.schematic;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

// A demolition step: the block at worldPos becomes replacement (air above the ground, dirt on it).
public record RemovalStep(BlockPos worldPos, BlockState replacement) implements PlacementStep {
    @Override public BlockPos targetPos() { return worldPos; }
}

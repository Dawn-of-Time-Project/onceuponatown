package org.dawnoftime.onceuponatown.building.schematic;

import net.minecraft.core.BlockPos;

// A single unit of work in the NPC build sequence.
// Sealed: BlockStep (place a block), EntityStep (spawn an entity) and RemovalStep (demolish a block).
// BuildGoal iterates a List<PlacementStep> and dispatches on the concrete type.
public sealed interface PlacementStep permits BlockStep, EntityStep, RemovalStep {
    // Absolute world position the NPC navigates toward before executing this step.
    BlockPos targetPos();
}

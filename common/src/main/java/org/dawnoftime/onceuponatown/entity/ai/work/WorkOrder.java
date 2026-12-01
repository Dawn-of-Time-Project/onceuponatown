package org.dawnoftime.onceuponatown.entity.ai.work;

import net.minecraft.core.BlockPos;
import org.dawnoftime.onceuponatown.town.PlacedBuilding;
import org.dawnoftime.onceuponatown.town.StandSlot;

import java.util.List;
import java.util.UUID;

// A complete order built once by a finder. The villager executes it and never searches again.
public sealed interface WorkOrder {

    PlacedBuilding building();

    // Ripe crops, nearest first.
    record Crop(PlacedBuilding building, List<BlockPos> ripeCrops) implements WorkOrder {}

    // Animals to shear (shear = true) or to breed.
    record Herd(PlacedBuilding building, boolean shear, List<UUID> animals) implements WorkOrder {}

    // Every block to chop, highest first.
    record Lumber(PlacedBuilding building, List<BlockPos> logs) implements WorkOrder {}

    // Hives at max honey.
    record Bee(PlacedBuilding building, List<BlockPos> hives) implements WorkOrder {}

    // A stand slot already reserved for the villager.
    record Stand(PlacedBuilding building, StandSlot slot) implements WorkOrder {}
}

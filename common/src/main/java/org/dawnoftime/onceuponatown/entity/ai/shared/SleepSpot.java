package org.dawnoftime.onceuponatown.entity.ai.shared;

import net.minecraft.core.BlockPos;

// Destination of a sleep order, resolved once by the system: bed head, the position next to the
// bed foot where the NPC stands, and the doorstep of the building that holds the bed.
public record SleepSpot(BlockPos bed, BlockPos stand, BlockPos entry) {

    // NPC already lying in this bed (e.g. reloaded from a save): nothing to walk to.
    public static SleepSpot inBed(BlockPos bed) {
        return new SleepSpot(bed, null, null);
    }
}

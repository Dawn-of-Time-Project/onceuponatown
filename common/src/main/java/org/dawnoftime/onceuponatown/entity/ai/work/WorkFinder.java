package org.dawnoftime.onceuponatown.entity.ai.work;

import net.minecraft.server.level.ServerLevel;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.town.Town;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

// Scans the world for the main work of one job type and returns a complete order, or nothing.
public interface WorkFinder {

    // npc is the villager that will receive the order. takenBuildings holds the world positions
    // of the buildings already worked by another villager of the job.
    @Nullable WorkOrder find(ServerLevel level, Town town, String jobId, Npc npc, Set<Long> takenBuildings);
}

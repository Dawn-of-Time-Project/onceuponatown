package org.dawnoftime.onceuponatown.entity.ai.work;

import net.minecraft.server.level.ServerLevel;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.entity.ai.AbstractNpcJob;
import org.dawnoftime.onceuponatown.entity.ai.shared.StandJobConfig;
import org.dawnoftime.onceuponatown.entity.ai.standbased.AbstractStandBasedJob;
import org.dawnoftime.onceuponatown.town.PlacedBuilding;
import org.dawnoftime.onceuponatown.town.StandSlot;
import org.dawnoftime.onceuponatown.town.Town;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;

// Work exists when a work building has a free stand of the job's stand type. The stand is reserved here.
// Several villagers share a building, the stand slots are the limit, so takenBuildings is ignored.
public final class StandWorkFinder implements WorkFinder {

    @Override
    public @Nullable WorkOrder find(ServerLevel level, Town town, String jobId, Npc npc, Set<Long> takenBuildings) {
        if (!(npc.getNpcJob() instanceof AbstractStandBasedJob job)) return null;
        StandJobConfig cfg = job.getConfig();
        if (cfg == null) return null;
        List<String> workBuildings = cfg.getWorkBuildings();
        String standType = cfg.getWorkStandType();
        if (standType == null || workBuildings.isEmpty()) return null;

        for (PlacedBuilding building : town.getBuildings()) {
            if (!workBuildings.contains(building.defId)) continue;
            StandSlot slot = building.acquireStand(standType, npc.getUUID());
            if (slot != null) return new WorkOrder.Stand(building, slot);
        }
        return null;
    }
}

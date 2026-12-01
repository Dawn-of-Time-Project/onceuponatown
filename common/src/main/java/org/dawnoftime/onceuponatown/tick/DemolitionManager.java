package org.dawnoftime.onceuponatown.tick;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.dawnoftime.onceuponatown.datapack.BuildingDataHandler;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.network.NetworkHelper;
import org.dawnoftime.onceuponatown.town.LevelTowns;
import org.dawnoftime.onceuponatown.town.PlacedBuilding;
import org.dawnoftime.onceuponatown.town.Town;

import java.util.List;
import java.util.UUID;

// Everything that happens to the village when a builder starts a demolition.
public final class DemolitionManager {

    private DemolitionManager() {}

    public static void start(ServerLevel level, Town town, BlockPos anchorPos, PlacedBuilding building, long entryId) {
        // First, while the villagers still hold their work.
        removeJobVillager(level, town, building);
        town.startDemolition(entryId, building);
        // Last: the villagers sent away ask for new work in the updated town.
        sendVillagersAway(level, town, building);
        LevelTowns.get(level).markDirty();
        NetworkHelper.pushBuildingListToWatchers(level, town, anchorPos);
        NetworkHelper.pushStockToWatchers(level, town, anchorPos);
        NetworkHelper.pushEraUpdateToWatchers(level, town, anchorPos);
        NetworkHelper.pushCitizenUpdateToWatchers(level, town, anchorPos);
    }

    // One villager of the building job leaves the village: the one working there, else the last of the job.
    private static void removeJobVillager(ServerLevel level, Town town, PlacedBuilding building) {
        String jobId = BuildingDataHandler.get(building.defId).map(def -> def.spawnsNpcJob).orElse(null);
        if (jobId == null || town.getTargetNpcCount(jobId) == 0) return;
        List<UUID> ids = town.getNpcsByJob(jobId);
        int slot = town.getTargetNpcCount(jobId) - 1;
        for (int i = 0; i < ids.size(); i++) {
            Npc npc = loaded(level, ids.get(i));
            if (npc != null && npc.getNpcJob() != null && npc.getNpcJob().isWorkingAt(building.worldPos)) {
                slot = i;
                break;
            }
        }
        Npc leaving = slot < ids.size() ? loaded(level, ids.get(slot)) : null;
        // An unloaded villager discards itself when it loads, as it is no longer on the town list.
        if (leaving != null) leaving.discard();
        town.removeNpcSlot(jobId, slot);
    }

    private static void sendVillagersAway(ServerLevel level, Town town, PlacedBuilding building) {
        for (String jobId : town.getTargetNpcCounts().keySet()) {
            for (UUID id : town.getNpcsByJob(jobId)) {
                Npc npc = loaded(level, id);
                if (npc != null && npc.getNpcJob() != null) npc.getNpcJob().orderLeave(building, level, town);
            }
        }
    }

    private static Npc loaded(ServerLevel level, UUID id) {
        return id != null && level.getEntity(id) instanceof Npc npc ? npc : null;
    }
}

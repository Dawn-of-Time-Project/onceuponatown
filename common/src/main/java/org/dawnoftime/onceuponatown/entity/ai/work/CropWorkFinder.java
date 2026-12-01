package org.dawnoftime.onceuponatown.entity.ai.work;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.dawnoftime.onceuponatown.datapack.FarmerConfigDataHandler;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.entity.ai.farmer.CropFarmerJob;
import org.dawnoftime.onceuponatown.town.PlacedBuilding;
import org.dawnoftime.onceuponatown.town.Town;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

// Work exists when a farm building holds a ripe crop or an empty farmland cell.
public final class CropWorkFinder implements WorkFinder {

    @Override
    public @Nullable WorkOrder find(ServerLevel level, Town town, String jobId, Npc npc, Set<Long> takenBuildings) {
        FarmerConfigDataHandler.Config cfg = FarmerConfigDataHandler.get(jobId);
        if (cfg == null) return null;
        for (PlacedBuilding building : town.getBuildings()) {
            if (building.bb == null || !cfg.farmBuildings.contains(building.defId)) continue;
            if (takenBuildings.contains(building.worldPos.asLong())) continue;

            BoundingBox bb = building.bb;
            List<BlockPos> ripe = new ArrayList<>();
            boolean emptyFarmland = false;
            for (BlockPos pos : BlockPos.betweenClosed(bb.minX(), bb.minY(), bb.minZ(), bb.maxX(), bb.maxY(), bb.maxZ())) {
                if (CropFarmerJob.isRipeCrop(level, pos)) ripe.add(pos.immutable());
                else if (!emptyFarmland && CropFarmerJob.isEmptyFarmland(level, pos)) emptyFarmland = true;
            }
            if (ripe.isEmpty() && !emptyFarmland) continue;

            ripe.sort(Comparator.comparingDouble(p -> npc.distanceToSqr(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5)));
            return new WorkOrder.Crop(building, ripe);
        }
        return null;
    }
}

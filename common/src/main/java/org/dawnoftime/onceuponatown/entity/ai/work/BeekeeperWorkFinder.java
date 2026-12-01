package org.dawnoftime.onceuponatown.entity.ai.work;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.dawnoftime.onceuponatown.datapack.BeekeeperConfigDataHandler;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.entity.ai.beekeeper.BeekeeperJob;
import org.dawnoftime.onceuponatown.town.PlacedBuilding;
import org.dawnoftime.onceuponatown.town.Town;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

// Work exists when a bee building holds a hive at max honey.
public final class BeekeeperWorkFinder implements WorkFinder {

    @Override
    public @Nullable WorkOrder find(ServerLevel level, Town town, String jobId, Npc npc, Set<Long> takenBuildings) {
        BeekeeperConfigDataHandler.Config cfg = BeekeeperConfigDataHandler.get(jobId);
        if (cfg == null) return null;
        for (PlacedBuilding building : town.getBuildings()) {
            if (building.bb == null || !cfg.beeBuildings.contains(building.defId)) continue;
            if (takenBuildings.contains(building.worldPos.asLong())) continue;

            BoundingBox bb = building.bb;
            List<BlockPos> hives = new ArrayList<>();
            for (BlockPos pos : BlockPos.betweenClosed(bb.minX(), bb.minY(), bb.minZ(), bb.maxX(), bb.maxY(), bb.maxZ())) {
                if (BeekeeperJob.isRipeHive(level.getBlockState(pos))) hives.add(pos.immutable());
            }
            if (!hives.isEmpty()) return new WorkOrder.Bee(building, hives);
        }
        return null;
    }
}

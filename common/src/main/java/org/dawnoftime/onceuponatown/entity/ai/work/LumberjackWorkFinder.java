package org.dawnoftime.onceuponatown.entity.ai.work;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.dawnoftime.onceuponatown.datapack.LumberjackConfigDataHandler;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.entity.ai.lumberjack.LumberjackJob;
import org.dawnoftime.onceuponatown.town.PlacedBuilding;
import org.dawnoftime.onceuponatown.town.Town;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

// Work exists when a wood source building holds a log. The order lists the whole tree, 16 blocks above the box included.
public final class LumberjackWorkFinder implements WorkFinder {

    private static final int SCAN_Y_EXTENSION = 16;

    @Override
    public @Nullable WorkOrder find(ServerLevel level, Town town, String jobId, Npc npc, Set<Long> takenBuildings) {
        LumberjackConfigDataHandler.Config cfg = LumberjackConfigDataHandler.get(jobId);
        if (cfg == null) return null;
        for (PlacedBuilding building : town.getBuildings()) {
            if (building.bb == null || !cfg.woodSourceBuildings.contains(building.defId)) continue;
            if (takenBuildings.contains(building.worldPos.asLong())) continue;

            BoundingBox bb = building.bb;
            List<BlockPos> chop = new ArrayList<>();
            boolean logInBox = false;
            for (int x = bb.minX(); x <= bb.maxX(); x++) {
                for (int z = bb.minZ(); z <= bb.maxZ(); z++) {
                    for (int y = bb.minY(); y <= bb.maxY() + SCAN_Y_EXTENSION; y++) {
                        BlockPos pos = new BlockPos(x, y, z);
                        BlockState state = level.getBlockState(pos);
                        if (!LumberjackJob.isChoppable(state)) continue;
                        chop.add(pos);
                        if (y <= bb.maxY() && state.is(BlockTags.LOGS)) logInBox = true;
                    }
                }
            }
            if (!logInBox) continue;

            chop.sort((a, b) -> b.getY() - a.getY());
            return new WorkOrder.Lumber(building, chop);
        }
        return null;
    }
}

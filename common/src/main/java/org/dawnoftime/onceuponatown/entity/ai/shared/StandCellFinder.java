package org.dawnoftime.onceuponatown.entity.ai.shared;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

// Pure function: finds cells an NPC can stand on from which a target block is within reach.
public final class StandCellFinder {
    private StandCellFinder() {}

    // Scans outward from the target shell by shell and stops as soon as maxCandidates valid cells are found.
    public static List<BlockPos> find(Level level, BlockPos target, double reach, int maxCandidates) {
        List<BlockPos> result = new ArrayList<>();
        int maxD = (int) Math.ceil(reach);
        Vec3 center = Vec3.atCenterOf(target);
        double reachSq = reach * reach;
        for (int d = 1; d <= maxD; d++) {
            for (int dx = -d; dx <= d; dx++) {
                for (int dy = -d; dy <= d; dy++) {
                    for (int dz = -d; dz <= d; dz++) {
                        if (Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz))) != d) continue;
                        BlockPos cell = target.offset(dx, dy, dz);
                        if (!isValid(level, cell, center, reachSq)) continue;
                        result.add(cell);
                        if (result.size() >= maxCandidates) return result;
                    }
                }
            }
        }
        return result;
    }

    private static boolean isValid(Level level, BlockPos cell, Vec3 targetCenter, double reachSq) {
        if (level.isOutsideBuildHeight(cell)) return false;
        BlockPos below = cell.below();
        if (!LadderFinder.isFree(level, cell) || !LadderFinder.isFree(level, cell.above())) return false;
        if (LadderFinder.isFree(level, below)) return false;
        if (!level.getFluidState(cell).isEmpty() || !level.getFluidState(cell.above()).isEmpty()) return false;
        if (NpcRescue.isHarmful(level.getBlockState(cell)) || NpcRescue.isHarmful(level.getBlockState(cell.above()))
            || NpcRescue.isHarmful(level.getBlockState(below))) return false;
        Vec3 stand = new Vec3(cell.getX() + 0.5, LadderFinder.surfaceY(level, below), cell.getZ() + 0.5);
        return stand.distanceToSqr(targetCenter) <= reachSq;
    }
}

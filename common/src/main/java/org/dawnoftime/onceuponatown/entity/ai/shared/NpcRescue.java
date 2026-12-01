package org.dawnoftime.onceuponatown.entity.ai.shared;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.MagmaBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Set;

// Frees an NPC that is boxed in (blocks on it, or no way to step out) by moving it to the closest standable cell.
// It never places or removes a block.
public final class NpcRescue {
    private NpcRescue() {}

    private static final Logger LOGGER = LoggerFactory.getLogger(NpcRescue.class);
    private static final int MAX_DISTANCE = 8;

    // True when the NPC hitbox overlaps blocks, or when none of the 8 horizontal neighbours (and no one block jump) can be walked to.
    public static boolean isBoxedIn(Npc npc) {
        if (npc.isSleeping()) return false;
        Level level = npc.level();
        if (!level.noCollision(npc)) return true;
        BlockPos feet = npc.blockPosition();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                BlockPos n = feet.offset(dx, 0, dz);
                if (passable(level, n) && passable(level, n.above())) return false;
                if (passable(level, feet.above(2)) && passable(level, n.above()) && passable(level, n.above(2))) return false;
            }
        }
        return true;
    }

    // Moves the NPC to the closest valid cell not already used. Returns false when none exists within the search distance.
    public static boolean unstick(Npc npc, Set<BlockPos> usedCells) {
        BlockPos cell = findFreeCell(npc, usedCells);
        if (cell == null) return false;
        BlockPos from = npc.blockPosition();
        double y = LadderFinder.surfaceY(npc.level(), cell.below());
        npc.getNavigation().stop();
        npc.moveTo(cell.getX() + 0.5, y, cell.getZ() + 0.5, npc.getYRot(), npc.getXRot());
        npc.setDeltaMovement(Vec3.ZERO);
        usedCells.add(cell);
        LOGGER.info("[OUAT-NAV] Rescue: npc={} job={} from={} to={}", npc.getUUID(), npc.getJobId(), from, cell);
        return true;
    }

    public static BlockPos findFreeCell(Npc npc, Set<BlockPos> usedCells) {
        Level level = npc.level();
        BlockPos origin = npc.blockPosition();
        for (int d = 1; d <= MAX_DISTANCE; d++) {
            BlockPos best = null;
            int bestDy = Integer.MAX_VALUE;
            double bestDist = Double.MAX_VALUE;
            for (int dx = -d; dx <= d; dx++) {
                for (int dy = -d; dy <= d; dy++) {
                    for (int dz = -d; dz <= d; dz++) {
                        if (Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz))) != d) continue;
                        BlockPos cell = origin.offset(dx, dy, dz);
                        if (usedCells.contains(cell) || !isValid(npc, level, cell)) continue;
                        int ady = Math.abs(dy);
                        double dist = origin.distSqr(cell);
                        if (ady < bestDy || (ady == bestDy && dist < bestDist)) {
                            best = cell;
                            bestDy = ady;
                            bestDist = dist;
                        }
                    }
                }
            }
            if (best != null) return best;
        }
        return null;
    }

    private static boolean isValid(Npc npc, Level level, BlockPos cell) {
        if (level.isOutsideBuildHeight(cell)) return false;
        BlockPos below = cell.below();
        if (LadderFinder.isFree(level, below)) return false;
        if (!level.getFluidState(cell).isEmpty() || !level.getFluidState(cell.above()).isEmpty()) return false;
        if (isHarmful(level.getBlockState(cell)) || isHarmful(level.getBlockState(cell.above())) || isHarmful(level.getBlockState(below))) return false;
        Vec3 target = new Vec3(cell.getX() + 0.5, LadderFinder.surfaceY(level, below), cell.getZ() + 0.5);
        AABB box = npc.getBoundingBox().move(target.subtract(npc.position()));
        return level.noCollision(npc, box);
    }

    public static boolean isHarmful(BlockState state) {
        return state.getBlock() instanceof BaseFireBlock || state.getBlock() instanceof CactusBlock
            || state.getBlock() instanceof MagmaBlock || state.getBlock() instanceof CampfireBlock
            || state.getBlock() instanceof SweetBerryBushBlock;
    }

    // Free to walk through: empty collision shape, or a door / fence gate (the NPC opens them).
    private static boolean passable(Level level, BlockPos pos) {
        if (LadderFinder.isFree(level, pos)) return true;
        BlockState s = level.getBlockState(pos);
        return s.getBlock() instanceof DoorBlock || s.getBlock() instanceof FenceGateBlock;
    }
}

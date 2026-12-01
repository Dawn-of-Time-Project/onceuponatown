package org.dawnoftime.onceuponatown.entity.ai.shared;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.core.Direction.Axis;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

// Pure function: finds the ladder column an NPC should use to go up or down toward a target.
public final class LadderFinder {
    private LadderFinder() {}

    public enum Direction2 { UP, DOWN }

    public record LadderPlan(Direction2 direction, BlockPos lowStand, BlockPos highStand,
                             BlockPos ladderBottom, BlockPos ladderTop, Direction facing,
                             double lowSurfaceY, double highSurfaceY) {}

    private record Column(BlockPos bottom, BlockPos top, Direction facing) {}

    public static Optional<LadderPlan> find(Level level, BoundingBox bounds, BlockPos npcPos, BlockPos target,
                                            Direction2 direction, Set<BlockPos> excludedBottoms) {
        List<Column> columns = scanColumns(level, bounds);
        LadderPlan best = null;
        double bestDist = Double.MAX_VALUE;

        for (Column c : columns) {
            if (excludedBottoms.contains(c.bottom)) continue;

            BlockPos lowStand = c.bottom.relative(c.facing);
            if (!isFree(level, lowStand) || !isFree(level, lowStand.above())) continue;
            if (isFree(level, lowStand.below())) continue;

            BlockPos highFloor = c.top.relative(c.facing);
            if (isFree(level, highFloor)) continue;
            BlockPos highStand = highFloor.above();
            if (!isFree(level, highStand) || !isFree(level, highStand.above())) continue;

            if (!isFree(level, c.top.above()) || !isFree(level, c.top.above(2))) continue;

            if (direction == Direction2.UP) {
                if (Math.abs(lowStand.getY() - npcPos.getY()) > 1) continue;
            } else {
                if (Math.abs(highStand.getY() - npcPos.getY()) > 1) continue;
            }

            double dist = direction == Direction2.UP
                ? highStand.distSqr(target)
                : highStand.distSqr(npcPos);
            if (dist < bestDist) {
                bestDist = dist;
                best = new LadderPlan(direction, lowStand, highStand, c.bottom, c.top, c.facing,
                    surfaceY(level, lowStand.below()), surfaceY(level, highFloor));
            }
        }
        return Optional.ofNullable(best);
    }

    private static List<Column> scanColumns(Level level, BoundingBox bb) {
        List<Column> result = new ArrayList<>();
        for (int x = bb.minX(); x <= bb.maxX(); x++) {
            for (int z = bb.minZ(); z <= bb.maxZ(); z++) {
                BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
                BlockPos bottom = null;
                Direction facing = null;
                BlockPos last = null;
                for (int y = bb.minY(); y <= bb.maxY() + 1; y++) {
                    pos.set(x, y, z);
                    BlockState s = level.getBlockState(pos);
                    boolean ladder = y <= bb.maxY() && s.getBlock() instanceof LadderBlock;
                    Direction f = ladder ? s.getValue(LadderBlock.FACING) : null;
                    if (ladder && bottom != null && f == facing) {
                        last = pos.immutable();
                        continue;
                    }
                    if (bottom != null) {
                        result.add(new Column(bottom, last, facing));
                        bottom = null;
                    }
                    if (ladder) {
                        bottom = pos.immutable();
                        last = bottom;
                        facing = f;
                    }
                }
            }
        }
        return result;
    }

    static boolean isFree(BlockGetter level, BlockPos pos) {
        return level.getBlockState(pos).getCollisionShape(level, pos, CollisionContext.empty()).isEmpty();
    }

    static double surfaceY(BlockGetter level, BlockPos floorPos) {
        VoxelShape shape = level.getBlockState(floorPos).getCollisionShape(level, floorPos, CollisionContext.empty());
        return floorPos.getY() + (shape.isEmpty() ? 0.0 : shape.max(Axis.Y));
    }
}

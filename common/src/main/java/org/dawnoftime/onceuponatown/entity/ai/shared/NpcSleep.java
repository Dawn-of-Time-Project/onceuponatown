package org.dawnoftime.onceuponatown.entity.ai.shared;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.dawnoftime.onceuponatown.entity.Npc;

import java.util.ArrayList;
import java.util.List;

// Everything about sleep for one NPC: walk to the bed, lie down, get up.
// The NPC executes orders: the system calls begin() with a resolved spot, then tick() each tick
// until wake() is called. The NPC never reads the clock and never searches for a bed.
public class NpcSleep {

    private final Npc npc;
    private SleepSpot spot = null;
    private double walkSpeed = 0.6;
    private NavOrder entryNav = null;
    private NavOrder standNav = null;

    public NpcSleep(Npc npc) {
        this.npc = npc;
    }

    // Starts the walk. A null spot means no bed is available: the NPC simply stays where it is.
    public void begin(SleepSpot spot, double walkSpeed) {
        this.spot = spot;
        this.walkSpeed = walkSpeed;
        this.entryNav = null;
        this.standNav = null;
        if (spot == null || npc.isSleeping()) return;
        entryNav = NavOrder.exact(npc, spot.entry(), walkSpeed, "bed_building_entry");
    }

    public void tick() {
        if (spot == null || npc.isSleeping()) return;

        if (entryNav != null) {
            NavOrder.State s = entryNav.tick();
            if (s == NavOrder.State.PENDING) return;
            if (s == NavOrder.State.BLOCKED) {
                // No way to the bed building: the NPC waits standing, like when no bed exists.
                entryNav.logGiveUp();
                entryNav = null;
                spot = null;
                return;
            }
            entryNav = null;
            standNav = NavOrder.exact(npc, spot.stand(), walkSpeed, "bed_stand");
        }
        if (standNav == null) return;
        NavOrder.State standState = standNav.tick();
        if (standState == NavOrder.State.PENDING) return;
        // A blocked stand cell is not worth staying awake for: the NPC is already inside the building.
        if (standState == NavOrder.State.BLOCKED) standNav.logGiveUp();
        standNav = null;

        BlockPos bed = spot.bed();
        if (!(npc.level().getBlockState(bed).getBlock() instanceof BedBlock)) {
            spot = null;
            return;
        }
        // Disable physics for the TP so BedBlock.fallOn() cannot fire before vanilla takes over sleeping position.
        npc.noPhysics = true;
        npc.teleportTo(bed.getX() + 0.5, bed.getY() + 0.6875, bed.getZ() + 0.5);
        npc.startSleeping(bed);
        npc.noPhysics = false;
    }

    // Gets the NPC out of bed and puts it back on its feet next to the bed.
    public void wake() {
        if (npc.isSleeping()) {
            BlockPos bed = npc.getSleepingPos().orElse(null);
            npc.stopSleeping();
            if (bed != null && npc.level() instanceof ServerLevel level) {
                BlockPos stand = findStandingPos(level, bed);
                BlockPos at = stand != null ? stand : bed.above();
                npc.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
            }
        }
        npc.cancelNavOrder();
        spot = null;
        entryNav = null;
        standNav = null;
    }

    // Returns every bed HEAD inside the box. startSleeping requires the head position.
    public static List<BlockPos> findBeds(ServerLevel level, BoundingBox bb) {
        List<BlockPos> heads = new ArrayList<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = bb.minX(); x <= bb.maxX(); x++) {
            for (int y = bb.minY(); y <= bb.maxY(); y++) {
                for (int z = bb.minZ(); z <= bb.maxZ(); z++) {
                    pos.set(x, y, z);
                    BlockState state = level.getBlockState(pos);
                    if (state.getBlock() instanceof BedBlock && state.getValue(BedBlock.PART) == BedPart.HEAD) {
                        heads.add(pos.immutable());
                    }
                }
            }
        }
        return heads;
    }

    // Tries 3 positions around the bed foot in priority order (open end, right side, left side).
    // Returns the first position where the NPC can stand, or null if all are blocked or the bed is gone.
    public static BlockPos findStandingPos(ServerLevel level, BlockPos head) {
        BlockState headState = level.getBlockState(head);
        if (!(headState.getBlock() instanceof BedBlock)) return null;
        Direction facing = headState.getValue(BedBlock.FACING); // foot -> head direction
        BlockPos footPos = head.relative(facing.getOpposite());
        BlockPos[] candidates = {
            footPos.relative(facing.getOpposite()),        // open end (away from head)
            footPos.relative(facing.getClockWise()),       // right side of foot
            footPos.relative(facing.getCounterClockWise()) // left side of foot
        };
        for (BlockPos pos : candidates) {
            BlockPos below = pos.below();
            if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) continue;
            if (level.getBlockState(pos).isSolid()) continue;
            if (level.getBlockState(pos.above()).isSolid()) continue;
            return pos;
        }
        return null;
    }
}

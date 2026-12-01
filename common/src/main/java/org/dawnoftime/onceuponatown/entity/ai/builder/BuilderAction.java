package org.dawnoftime.onceuponatown.entity.ai.builder;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import org.dawnoftime.onceuponatown.building.schematic.PlacementStep;
import org.dawnoftime.onceuponatown.building.schematic.RemovalStep;
import org.dawnoftime.onceuponatown.entity.Npc;

import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.List;
import java.util.Optional;

public interface BuilderAction {
    // World position the NPC walks toward during the MOVING phase.
    BlockPos getTargetPos();
    // Id of the building definition being worked on, used by the village log.
    String getDefId();
    // World-space origin used for bounding-box and connection-point registration.
    BlockPos getOrigin();

    // True for terrain-matched (road/pond) buildings placed in a single instant call.
    boolean isInstant();
    // For instant actions: performs the full placement. Returns true on success.
    boolean executeInstant(ServerLevel level, Npc npc);

    // Returns the ordered placement sequence: normal blocks, then deferred blocks (water, lily pads),
    // then entities. BuildGoal iterates this list one step per tick with full NPC animation.
    // Called once on the first BUILDING tick.
    List<PlacementStep> prepareSteps(ServerLevel level, Npc npc);

    // Called when the NPC arrives at the target (MOVING -> BUILDING transition).
    // Use to start pre-build animations (e.g. reading the plan).
    default void onArrived(Npc npc) {}

    // Called after each EntityStep so that a resumed build does not spawn the same entity again.
    default void onEntitySpawned() {}

    // Runs one RemovalStep, only demolition produces them.
    default void executeRemoval(ServerLevel level, RemovalStep step) {}

    // Called after all steps are executed (or after executeInstant for instant builds).
    // Must handle only town state: stock, jigsaw, registration, markDirty. No world mutation.
    void onComplete(ServerLevel level, Npc npc);

    boolean isFailed();

    // World-space area in which ladders may be used to reach high blocks. Empty when unknown.
    Optional<BoundingBox> getWorkBounds(ServerLevel level);

    // Writes action-specific save data. BuildGoal adds build_progress on top.
    // Write nothing for actions that do not support mid-progress persistence.
    void saveTo(CompoundTag tag);

}

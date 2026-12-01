package org.dawnoftime.onceuponatown.entity.ai.shared;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.town.PlacedBuilding;
import org.dawnoftime.onceuponatown.town.Town;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Unified controller for the "navigate to building -> scan for block -> approach -> perform" pattern.
 * Mirrors NpcSleep but drives work interactions instead of sleep.
 *
 * Usage:
 *   1. Call tick() every NPC tick, passing the eligible building list, walk speed, and a scanner lambda.
 *   2. When tick() returns PERFORMING, run job-specific interaction logic.
 *   3. When the work cycle ends, call advanceCursor() to move to the next building and reset.
 *   4. On sleep interrupt, call reset() to return to IDLE.
 */
public class BuildingBlockController {

    public enum Result { SEARCHING, PERFORMING, NOT_FOUND }

    @FunctionalInterface
    public interface BlockScanner {
        /**
         * Called once the NPC has arrived at the building center.
         * Return null  -> no work available here (controller advances cursor, returns NOT_FOUND).
         * Return the building center BlockPos -> work here, no per-block approach needed (PERFORMING immediately).
         * Return any other BlockPos -> navigate to that block (APPROACHING phase), then PERFORMING.
         */
        @Nullable BlockPos scan(ServerLevel level, PlacedBuilding building);
    }

    private enum Phase { IDLE, WALKING, PERFORMING }

    private final Npc npc;

    private Phase phase = Phase.IDLE;
    private List<PlacedBuilding> cachedEligible = null;
    private int buildingCursor = 0;
    private @Nullable PlacedBuilding currentBuilding = null;
    private @Nullable EntryThenTargetNav walk = null;
    private @Nullable BlockPos targetBlockPos = null;
    // Speed and reach of the last tick call, used when the walk reaches its second leg.
    private double walkSpeed = 0.6;
    private double workReach = 2.0;

    public BuildingBlockController(Npc npc) {
        this.npc = npc;
    }

    public Result tick(ServerLevel level, Town town, List<String> workBuildings, double walkSpeed, double workReach, BlockScanner scanner) {
        this.walkSpeed = walkSpeed;
        this.workReach = workReach;
        List<PlacedBuilding> eligible = getEligibleBuildings(town, workBuildings);
        if (eligible.isEmpty()) return Result.NOT_FOUND;

        if (phase == Phase.IDLE) {
            PlacedBuilding building = eligible.get(buildingCursor % eligible.size());
            if (building.bb == null) return Result.NOT_FOUND;
            BlockPos scanned = scanner.scan(level, building);
            if (scanned == null) {
                advanceCursor(town, workBuildings);
                return Result.NOT_FOUND;
            }
            currentBuilding = building;
            targetBlockPos = scanned;
            beginWalk(level, building);
            return Result.SEARCHING;
        }

        if (phase == Phase.WALKING) {
            EntryThenTargetNav.State walkState = walk.tick();
            if (walkState == EntryThenTargetNav.State.PENDING) return Result.SEARCHING;
            if (walkState == EntryThenTargetNav.State.BLOCKED) return giveUp(town, workBuildings);
            walk = null;
            npc.getNavigation().stop();
            phase = Phase.PERFORMING;
            return Result.PERFORMING;
        }

        // Phase.PERFORMING: caller drives interaction logic until it calls advanceCursor or reset.
        return Result.PERFORMING;
    }

    // Walk to the building entry, then to the target block. The scanner returns the building center when
    // the job handles its own per-target navigation: there is no second leg then.
    private void beginWalk(ServerLevel level, PlacedBuilding building) {
        NavOrder entry = NavOrder.exact(npc, BuildingEntryNav.resolveEntryPos(level, building), walkSpeed, "block_building_entry");
        walk = new EntryThenTargetNav(entry, () -> {
            BlockPos center = new BlockPos(
                (building.bb.minX() + building.bb.maxX()) / 2,
                building.bb.minY(),
                (building.bb.minZ() + building.bb.maxZ()) / 2
            );
            if (targetBlockPos.equals(center)) return null;
            return NavOrder.reach(npc, targetBlockPos, walkSpeed, workReach, "block_target");
        });
        phase = Phase.WALKING;
    }

    // The order cannot be fulfilled (already logged): rotate to the next building and report nothing to do here.
    private Result giveUp(Town town, List<String> workBuildings) {
        advanceCursor(town, workBuildings);
        return Result.NOT_FOUND;
    }

    // Convenience overload: accepts a WorkConfig instead of raw list + speed + radius.
    public Result tick(ServerLevel level, Town town, WorkConfig cfg, BlockScanner scanner) {
        return tick(level, town, cfg.getWorkBuildings(), cfg.getWalkSpeed(), cfg.getWorkReach(), scanner);
    }

    /** Returns the target block position when in PERFORMING phase, or null for center-only activities. */
    @Nullable
    public BlockPos getTargetBlockPos() { return targetBlockPos; }

    /** Returns the building being navigated or worked, or null when idle. */
    @Nullable
    public PlacedBuilding getCurrentBuilding() { return currentBuilding; }

    /** Returns true when the controller is navigating or performing (not waiting for a new scan). */
    public boolean isActive() { return phase != Phase.IDLE; }

    /** Resets to IDLE and clears all navigation. Call when interrupted (e.g., sleep trigger). */
    public void reset() {
        if (walk != null) npc.cancelNavOrder();
        phase = Phase.IDLE;
        currentBuilding = null;
        walk = null;
        targetBlockPos = null;
        cachedEligible = null;
    }

    // Starts a work cycle directly for a given building and optional target block,
    // bypassing the cursor rotation. Used by controllers that already selected the building.
    public void startFor(PlacedBuilding building, ServerLevel level, double walkSpeed, @Nullable BlockPos targetBlock) {
        reset();
        this.currentBuilding = building;
        if (targetBlock != null) this.targetBlockPos = targetBlock;
        this.walkSpeed = walkSpeed;
        beginWalk(level, building);
    }

    // Registers the building without any navigation — goes straight to PERFORMING.
    // Used when the job handles its own block-level navigation (e.g. farmers navigating to crops).
    public void startFor(PlacedBuilding building, @Nullable BlockPos targetBlock) {
        reset();
        this.currentBuilding = building;
        if (targetBlock != null) this.targetBlockPos = targetBlock;
        this.phase = Phase.PERFORMING;
    }

    // Convenience overload: accepts a WorkConfig instead of a raw building list.
    public void advanceCursor(Town town, WorkConfig cfg) {
        advanceCursor(town, cfg.getWorkBuildings());
    }

    // Resets state when the building was selected externally (e.g., by a job controller).
    public void advanceCursor() {
        reset();
    }

    /**
     * Advances the round-robin cursor to the next eligible building, then resets.
     * Call after successfully completing work in the current building, or to skip to the next one.
     */
    public void advanceCursor(Town town, List<String> workBuildings) {
        List<PlacedBuilding> eligible = getEligibleBuildings(town, workBuildings);
        if (!eligible.isEmpty()) {
            buildingCursor = (buildingCursor + 1) % eligible.size();
        }
        reset();
    }

    private List<PlacedBuilding> getEligibleBuildings(Town town, List<String> workBuildings) {
        if (cachedEligible == null)
            cachedEligible = town.getBuildings().stream()
                .filter(b -> workBuildings.contains(b.defId)).toList();
        return cachedEligible;
    }
}

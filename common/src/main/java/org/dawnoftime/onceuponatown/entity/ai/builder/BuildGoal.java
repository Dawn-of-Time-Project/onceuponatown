package org.dawnoftime.onceuponatown.entity.ai.builder;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.dawnoftime.onceuponatown.building.schematic.BlockStep;
import org.dawnoftime.onceuponatown.building.schematic.SchematicBounds;
import org.dawnoftime.onceuponatown.building.schematic.EntityStep;
import org.dawnoftime.onceuponatown.building.schematic.PlacementStep;
import org.dawnoftime.onceuponatown.building.schematic.RemovalStep;
import org.dawnoftime.onceuponatown.datapack.BuilderConfigDataHandler;
import org.dawnoftime.onceuponatown.datapack.BuildingDataHandler;
import org.dawnoftime.onceuponatown.entity.Npc;
import net.minecraft.world.phys.Vec3;
import org.dawnoftime.onceuponatown.entity.ai.shared.NavOrder;
import org.dawnoftime.onceuponatown.entity.ai.shared.LadderFinder;
import org.dawnoftime.onceuponatown.entity.ai.shared.LadderRoute;
import org.dawnoftime.onceuponatown.entity.ai.shared.NavListener;
import org.dawnoftime.onceuponatown.entity.ai.shared.StandCellFinder;
import org.dawnoftime.onceuponatown.network.NetworkHelper;
import org.dawnoftime.onceuponatown.town.LevelTowns;
import org.dawnoftime.onceuponatown.town.TownLogEntry;
import org.dawnoftime.onceuponatown.town.TownLogEntry.TownLogType;
import org.dawnoftime.onceuponatown.town.ActiveBuildState;
import org.dawnoftime.onceuponatown.town.BuildingDef;
import org.dawnoftime.onceuponatown.town.ConnectionPoint;
import org.dawnoftime.onceuponatown.town.PlacedBuilding;
import org.dawnoftime.onceuponatown.town.Town;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

// Unified NPC construction executor. Pluggable behavior is provided by a BuilderAction:
//   - NewBuildAction: places a full NBT template block-by-block
//   - UpgradeAction:  applies a visual diff between two NBT levels
//   - DemolitionAction: removes a building block-by-block, top down
//
// Phase flow:
//   MOVING   -- NPC walks to action.getTargetPos() (connection point or building origin)
//   BUILDING -- waits for any reading animation, then executes PlacementSteps one-by-one
//   DONE     -- task complete (success or failure)
//
// The PlacementStep list from prepareSteps() is ordered:
//   normal blocks including doors (Y-sorted snake) -> deferred blocks (water, lily pads) -> entities
// All steps go through the same burst rhythm, navigation, and arm-swing logic.
//
// For instant (terrain-matched) builds the BUILDING phase is skipped:
//   MOVING -> executeInstant() -> DONE
public class BuildGoal implements BuildTask, NavListener, LadderRoute.Owner {
    private enum Phase { MOVING, BUILDING, DONE }

    private static final Logger LOGGER = LoggerFactory.getLogger(BuildGoal.class);

    private float blockSpeedMin()      { return BuilderConfigDataHandler.get(npc.getJobId()).blockSpeedMin; }
    private float blockSpeedMax()      { return BuilderConfigDataHandler.get(npc.getJobId()).blockSpeedMax; }
    private double workReach()         { return BuilderConfigDataHandler.get(npc.getJobId()).blockReachDistance; }
    private float planReadChance()     { return BuilderConfigDataHandler.get(npc.getJobId()).planReadChance; }
    private float planReadPauseMin()   { return BuilderConfigDataHandler.get(npc.getJobId()).planReadPauseMin; }
    private float planReadPauseMax()   { return BuilderConfigDataHandler.get(npc.getJobId()).planReadPauseMax; }
    private final Npc npc;
    private final BuilderAction action;
    private Phase phase = Phase.MOVING;
    private int diagTicks = 0;
    // Walk to the site, ordered on the first tick: the builder has dropped its previous activity by then.
    private NavOrder goTo = null;
    private static final int ENTRY_BLOCKED_BEFORE_LENIENT = 3;
    private static final double ENTRY_LENIENT_DIST_SQ = 16.0;

    // BUILDING state
    private List<PlacementStep> steps = null;
    private int buildProgress = 0;
    private int buildSpeedCooldown = 0;
    private BlockPos currentBuildTarget = null;
    private boolean reachArrived = false;
    private int retryCooldown = 0;
    private boolean blockedLogged = false;

    // Ladder state: columns that failed since the last retry are skipped, the list is cleared at each retry.
    private LadderRoute route = null;
    private boolean descending = false;
    private final Set<BlockPos> excludedLadders = new HashSet<>();

    // Out of reach state, reset when the target changes: standing cells from which the block is within reach.
    private static final int STUCK_PASS_TICKS = 40;
    private static final int MAX_STAND_CANDIDATES = 8;
    private List<BlockPos> standCandidates = null;
    private int candidateIndex = 0;
    private boolean walkingToCandidate = false;
    private boolean stuckReported = false;

    public BuildGoal(Npc npc, BuilderAction action) {
        this.npc = npc;
        this.action = action;
    }

    @Override
    public boolean isFailed() { return action.isFailed(); }

    @Override
    public BlockPos getFinalPlacementPos() { return action.getOrigin(); }

    @Override
    public boolean tick() {
        return switch (phase) {
            case MOVING -> tickMoving();
            case BUILDING -> tickBuilding();
            case DONE -> true;
        };
    }

    private boolean tickMoving() {
        if (goTo == null) {
            goTo = NavOrder.exactPersistent(npc, action.getTargetPos(), BuilderConfigDataHandler.get(npc.getJobId()).walkSpeed, "builder_site_entry");
        }
        NavOrder.State moveState = goTo.tick();
        if (++diagTicks % 100 == 1) {
            LOGGER.info("[OUAT-NAV] Builder MOVING: npc={} pos={} target={} state={} blockedCount={} hasOrder={} inProgress={} lastFailure={}",
                npc.getUUID(), npc.blockPosition(), action.getTargetPos(), moveState, goTo.blockedCount(),
                npc.hasNavOrder(), npc.getNavigation().isInProgress(), npc.getLastNavFailure());
        }
        if (moveState != NavOrder.State.ARRIVED) {
            // Safety net: after repeated blocked answers, standing close to the entry is good enough.
            boolean closeEnough = goTo.blockedCount() >= ENTRY_BLOCKED_BEFORE_LENIENT
                && npc.distanceToSqr(Vec3.atCenterOf(action.getTargetPos())) <= ENTRY_LENIENT_DIST_SQ;
            if (!closeEnough) return false;
            LOGGER.warn("[OUAT-NAV] Builder entry reached approximately: npc={} target={}",
                npc.blockPosition(), action.getTargetPos());
            npc.cancelNavOrder();
        }

        action.onArrived(npc);

        if (action.isInstant()) {
            if (!(npc.level() instanceof ServerLevel sl)) return false;
            if (action.executeInstant(sl, npc)) {
                action.onComplete(sl, npc);
                phase = Phase.DONE;
                return true;
            }
            // Placement failed; retry next tick.
            LOGGER.error("[OUAT-BUILD] Instant placement failed -- retrying next tick, origin={}",
                action.getOrigin());
            return false;
        }

        phase = Phase.BUILDING;
        return false;
    }

    private boolean tickBuilding() {
        if (!(npc.level() instanceof ServerLevel sl)) return false;

        if (route != null) {
            route.tick();
            return false;
        }

        // Wait for any pre-build animation (e.g. reading the plan) to finish.
        if (npc.isReading()) return false;

        // Load step list on first BUILDING tick.
        if (steps == null) {
            steps = action.prepareSteps(sl, npc);
        }

        // Empty list or action marked itself failed.
        if (steps.isEmpty() || action.isFailed()) {
            if (!action.isFailed()) action.onComplete(sl, npc);
            phase = Phase.DONE;
            return true;
        }

        if (buildProgress >= steps.size()) return finishOrDescend(sl);

        // Navigate toward the current step and keep the NPC's head tracking it.
        BlockPos nextWorldPos = steps.get(buildProgress).targetPos();
        npc.getLookControl().setLookAt(nextWorldPos.getX() + 0.5, nextWorldPos.getY() + 0.5, nextWorldPos.getZ() + 0.5);

        if (!nextWorldPos.equals(currentBuildTarget)) {
            currentBuildTarget = nextWorldPos;
            reachArrived = false;
            stuckReported = false;
            resetStandState();
            orderReach(nextWorldPos);
        } else if (!reachArrived && route == null && !npc.isNavOrderedBy(this)) {
            // No order alive and not arrived: every tier failed or the order was cancelled. A new pass starts every
            // 2 seconds, with a fresh path, fresh standing cells and a fresh ladder search, as many times as needed.
            if (--retryCooldown <= 0) {
                excludedLadders.clear();
                resetStandState();
                orderReach(nextWorldPos);
            }
        }

        BuilderDebug.tick(sl, npc, currentBuildTarget);

        if (!reachArrived && ++diagTicks % 100 == 1) {
            LOGGER.info("[OUAT-NAV] Builder BUILDING waits for reach: npc={} pos={} target={} step={}/{} hasOrder={} inProgress={} route={} lastFailure={}",
                npc.getUUID(), npc.blockPosition(), currentBuildTarget, buildProgress, steps.size(),
                npc.hasNavOrder(), npc.getNavigation().isInProgress(), route != null, npc.getLastNavFailure());
        }

        if (route != null || !reachArrived) return false;

        if (buildSpeedCooldown > 0) { buildSpeedCooldown--; return false; }

        // Execute the current step: block placement or entity spawn.
        PlacementStep step = steps.get(buildProgress);

        if (step instanceof BlockStep bs) {
            if (bs.state().isAir()) {
                // Removing a block: hold the tool suited for the block being destroyed.
                BlockState existing = sl.getBlockState(bs.worldPos());
                ItemStack tool = BlockToolSelector.getDestructionTool(existing);
                if (!tool.isEmpty()) npc.holdInMainHand(tool);
                else npc.freeHands();
            } else {
                // Placing a block: hold a water bucket for water, otherwise the block item.
                ItemStack handItem = BlockToolSelector.getPlacementItem(bs.state());
                if (!handItem.isEmpty()) npc.holdInMainHand(handItem);
                else npc.freeHands();
            }

            npc.getLookControl().setLookAt(bs.worldPos().getX() + 0.5, bs.worldPos().getY() + 0.5, bs.worldPos().getZ() + 0.5);
            sl.setBlock(bs.worldPos(), bs.state(), Block.UPDATE_ALL);

            SoundType sound = bs.state().getSoundType();
            sl.playSound(null, bs.worldPos(), sound.getPlaceSound(), SoundSource.BLOCKS,
                sound.getVolume(), sound.getPitch());

            if (bs.nbt() != null) {
                BlockEntity be = sl.getBlockEntity(bs.worldPos());
                if (be != null) be.load(bs.nbt().copy());
            }

            // Doors are 2-block-tall structures. Place the upper half immediately when placing the lower
            // half to keep the door complete and avoid blocking the NPC's pathfinder.
            if (bs.state().getBlock() instanceof DoorBlock &&
                    bs.state().getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER) {
                BlockPos upperPos = bs.worldPos().above();
                for (int k = buildProgress + 1; k < steps.size(); k++) {
                    if (steps.get(k) instanceof BlockStep upper && upper.worldPos().equals(upperPos)) {
                        sl.setBlock(upper.worldPos(), upper.state(), Block.UPDATE_ALL);
                        steps.remove(k);
                        break;
                    }
                }
            }

            // Beds are 2-block-wide structures. Both halves must be placed atomically to prevent
            // Minecraft's updateShape from popping the lone half off as an item drop.
            // FOOT first: place HEAD immediately after.
            // HEAD first: place FOOT first so the head has a valid partner when set.
            if (bs.state().getBlock() instanceof BedBlock) {
                if (bs.state().getValue(BedBlock.PART) == BedPart.FOOT) {
                    BlockPos headPos = bs.worldPos().relative(bs.state().getValue(BedBlock.FACING));
                    for (int k = buildProgress + 1; k < steps.size(); k++) {
                        if (steps.get(k) instanceof BlockStep head && head.worldPos().equals(headPos)) {
                            sl.setBlock(head.worldPos(), head.state(), Block.UPDATE_ALL);
                            steps.remove(k);
                            break;
                        }
                    }
                } else {
                    BlockPos footPos = bs.worldPos().relative(bs.state().getValue(BedBlock.FACING).getOpposite());
                    for (int k = buildProgress + 1; k < steps.size(); k++) {
                        if (steps.get(k) instanceof BlockStep foot && foot.worldPos().equals(footPos)) {
                            sl.setBlock(foot.worldPos(), foot.state(), Block.UPDATE_ALL);
                            steps.remove(k);
                            break;
                        }
                    }
                }
            }

        } else if (step instanceof RemovalStep rs) {
            ItemStack tool = BlockToolSelector.getDestructionTool(sl.getBlockState(rs.worldPos()));
            if (!tool.isEmpty()) npc.holdInMainHand(tool);
            else npc.freeHands();
            npc.getLookControl().setLookAt(rs.worldPos().getX() + 0.5, rs.worldPos().getY() + 0.5, rs.worldPos().getZ() + 0.5);
            action.executeRemoval(sl, rs);

        } else if (step instanceof EntityStep es) {
            // Full NBT preservation: load() restores name, stats, and all type-specific data.
            // New UUID on every spawn prevents Minecraft from treating template entities as duplicates.
            EntityType.by(es.entityNbt()).ifPresent(type -> {
                Entity entity = type.create(sl);
                if (entity != null) {
                    entity.load(es.entityNbt().copy());
                    entity.setUUID(UUID.randomUUID());
                    entity.moveTo(es.worldPos().x, es.worldPos().y, es.worldPos().z,
                                  entity.getYRot(), entity.getXRot());
                    sl.addFreshEntity(entity);
                }
            });
            action.onEntitySpawned();
            LevelTowns.get(sl).markDirty();
        }

        buildProgress++;
        npc.notifyBlockPlaced();
        npc.swing(InteractionHand.MAIN_HAND);

        float speed = blockSpeedMin() + npc.getRandom().nextFloat() * (blockSpeedMax() - blockSpeedMin());
        buildSpeedCooldown = Math.max(1, (int)(speed * 20));
        if (npc.getRandom().nextFloat() < planReadChance()) {
            float pause = planReadPauseMin() + npc.getRandom().nextFloat() * (planReadPauseMax() - planReadPauseMin());
            npc.startReading(Math.max(1, (int)(pause * 20)));
        }

        if (buildProgress >= steps.size()) return finishOrDescend(sl);
        return false;
    }

    // Completes the task, or first walks the builder back down a ladder when it ended up high above the doorstep.
    private boolean finishOrDescend(ServerLevel sl) {
        BlockPos doorstep = action.getTargetPos();
        if (npc.getBlockY() - doorstep.getY() >= 2 && startRoute(sl, doorstep, LadderFinder.Direction2.DOWN)) {
            descending = true;
            return false;
        }
        action.onComplete(sl, npc);
        phase = Phase.DONE;
        return true;
    }

    private boolean startRoute(ServerLevel sl, BlockPos target, LadderFinder.Direction2 dir) {
        var bounds = action.getWorkBounds(sl);
        if (bounds.isEmpty()) return false;
        var plan = LadderFinder.find(sl, bounds.get(), npc.blockPosition(), target, dir, excludedLadders);
        if (plan.isEmpty()) return false;
        route = new LadderRoute(npc, plan.get(), BuilderConfigDataHandler.get(npc.getJobId()).walkSpeed, this);
        route.start();
        return true;
    }

    // Orders the walk toward the block to place. A refused order is an immediate blocked answer.
    private void orderReach(BlockPos target) {
        retryCooldown = STUCK_PASS_TICKS;
        if (!npc.goTo(target, BuilderConfigDataHandler.get(npc.getJobId()).walkSpeed, workReach(), this)) onBlocked();
    }

    private void resetStandState() {
        standCandidates = null;
        candidateIndex = 0;
        walkingToCandidate = false;
    }

    @Override
    public void onArrived() {
        if (walkingToCandidate) {
            // On a standing cell: order the reach again, the block is now within reach.
            walkingToCandidate = false;
            if (currentBuildTarget != null) orderReach(currentBuildTarget);
            return;
        }
        reachArrived = true;
        blockedLogged = false;
    }

    // Tier 1 (vanilla) failed, or a standing cell could not be reached: next standing cell (tier 2), then ladder (tier 3),
    // then report. Each call moves to the next option, the candidate index only goes forward.
    @Override
    public void onBlocked() {
        if (!(npc.level() instanceof ServerLevel sl) || currentBuildTarget == null) return;
        retryCooldown = STUCK_PASS_TICKS;

        if (standCandidates == null) {
            standCandidates = StandCellFinder.find(sl, currentBuildTarget, workReach(), MAX_STAND_CANDIDATES);
            candidateIndex = 0;
        }
        while (candidateIndex < standCandidates.size()) {
            BlockPos cell = standCandidates.get(candidateIndex++);
            walkingToCandidate = true;
            if (npc.goTo(cell, BuilderConfigDataHandler.get(npc.getJobId()).walkSpeed, 0, this)) return;
        }
        walkingToCandidate = false;

        int dy = currentBuildTarget.getY() - npc.getBlockY();
        if (Math.abs(dy) >= 2) {
            var dir = dy >= 2 ? LadderFinder.Direction2.UP : LadderFinder.Direction2.DOWN;
            if (startRoute(sl, currentBuildTarget, dir)) return;
        }
        logBlockedOnce("[OUAT-LADDER] Builder stuck: npc={} target={} origin={} reason={}",
            npc.blockPosition(), currentBuildTarget, action.getOrigin(), npc.getLastNavFailure());
        reportStuck(sl);
    }

    // Village log line, sent once per target.
    private void reportStuck(ServerLevel sl) {
        if (stuckReported) return;
        stuckReported = true;
        BlockPos anchor = npc.getTownAnchorPos();
        if (anchor == null) return;
        Town town = LevelTowns.get(sl).getTownAt(anchor).orElse(null);
        if (town == null) return;
        TownLogEntry entry = new TownLogEntry(TownLogType.CONSTRUCTION_BLOCKED, action.getDefId(), sl.getGameTime());
        town.addLogEntry(entry);
        NetworkHelper.pushLogEntryToWatchers(sl, town, anchor, entry);
        LevelTowns.get(sl).markDirty();
    }

    // The same block is retried every second: the first failure of a series is logged, the next ones are not.
    private void logBlockedOnce(String message, Object... args) {
        if (blockedLogged) return;
        blockedLogged = true;
        LOGGER.warn(message, args);
    }

    @Override
    public void onRouteDone() {
        route = null;
        if (descending) {
            if (npc.level() instanceof ServerLevel sl) finishOrDescend(sl);
        } else {
            currentBuildTarget = null;
        }
    }

    @Override
    public void onRouteBlocked() {
        if (route != null) excludedLadders.add(route.getPlan().ladderBottom());
        route = null;
        if (npc.level() instanceof ServerLevel sl) {
            if (descending) finishOrDescend(sl); else onBlocked();
        }
    }

    @Override
    public void cancel() {
        if (route != null) route.cancel();
        route = null;
        npc.cancelNavOrder();
        npc.setLadderRouteActive(false);
    }

    @Override
    public void saveTo(CompoundTag tag) {
        // State is persisted in Town.activeBuilds; no NPC NBT serialization needed.
    }

    // Reconstructs a BuildGoal from a Town.ActiveBuildState after a server restart or sleep.
    // fromLevel >= 0 indicates an Upgrade resume; fromLevel == -1 indicates a NewBuild resume.
    public static BuildGoal fromActiveBuildState(ActiveBuildState state, Npc npc, Town town, ServerLevel level) {
        BuildingDef def = BuildingDataHandler.get(state.defId()).orElse(null);
        if (def == null) return null;

        if (state.fromLevel() == ActiveBuildState.DEMOLITION) {
            PlacedBuilding building = town.findBuilding(state.placementPos());
            if (building == null) building = town.findDemolitionSite(state.placementPos());
            if (building == null) return null;
            return new BuildGoal(npc, new DemolitionAction(building, def, state.queueEntryId(), town, level));
        }

        if (state.fromLevel() == -2) {
            // Repair resume.
            PlacedBuilding building = town.getBuildings().stream()
                .filter(b -> b.worldPos.equals(state.placementPos())).findFirst().orElse(null);
            if (building == null) return null;
            return new BuildGoal(npc, new RepairAction(building, def, town, level));
        }

        if (state.fromLevel() >= 0) {
            // Upgrade resume: find the placed building by worldPos and reconstruct with skipDiff.
            PlacedBuilding building = town.getBuildings().stream()
                .filter(b -> b.worldPos.equals(state.placementPos()))
                .findFirst().orElse(null);
            if (building == null) return null;
            UpgradeAction action = new UpgradeAction(building, def, state.fromLevel(), town, level, state.progress());
            action.skipDiff = true;
            return new BuildGoal(npc, action);
        }

        // NewBuild resume: re-walk to the site, skip the reading animation. The saved progress tells
        // whether the terrain preparation still has to be done.
        // addUnderConstruction is called here -- Town.fromNbt() is static with no ServerLevel.
        ConnectionPoint conn = new ConnectionPoint(
            state.connectionPos(), state.connectionDir(), state.connectionTarget(), 0L, state.placementPos());
        NewBuildAction action = new NewBuildAction(
            def, conn, state.placementPos(), state.rotation(),
            state.entryConnectorPos(), state.cost(), town, state.progress());
        action.skipInitialReading = true;
        SchematicBounds.computeBoundingBox(level, state.placementPos(), def.nbt, state.rotation())
            .ifPresent(bb -> town.addUnderConstruction(def.id, state.placementPos(), bb, state.rotation()));
        return new BuildGoal(npc, action);
    }
}

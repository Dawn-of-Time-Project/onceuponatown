package org.dawnoftime.onceuponatown.entity.ai.shared;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.entity.ai.ActivityDef;
import org.dawnoftime.onceuponatown.entity.ai.AnimationType;
import org.dawnoftime.onceuponatown.town.PlacedBuilding;
import org.dawnoftime.onceuponatown.town.StandSlot;
import org.dawnoftime.onceuponatown.town.Town;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Shared controller for secondary NPC activities.
 * Handles building selection, block scanning, navigation, animation, and cleanup.
 * Jobs call startWith() when assigned, tick() each frame, and cancel() on interruption.
 *
 * Two navigation modes:
 *  - Block scan: targetBlock != null -> scans building BB, navigates to found block.
 *  - Stand mode: standType != null  -> acquires a StandSlot, navigates directly to it.
 */
public class SecondaryActivityController {

    public enum Result { RUNNING, NOT_FOUND }

    private @Nullable ActivityInstance current = null;
    private int performTicks = 0;

    // Stand mode state (active when current.controller == null)
    private @Nullable BlockPos currentStandPos = null;
    private @Nullable EntryThenTargetNav standWalk = null;
    private boolean standArrived = false;
    private @Nullable Runnable standReleaser = null;

    // When the navigation target is offset to the front face of a directional block, this holds the actual block pos.
    private @Nullable BlockPos facingBlockPos = null;

    // Created once per activity, reused on every tick.
    private @Nullable BuildingBlockController.BlockScanner blockScanner = null;

    // Finds the block the activity works on, the nearest one to the NPC, or the building center when none is set.
    private @Nullable BlockPos scanActivityBlock(Npc npc, ServerLevel lvl, PlacedBuilding building) {
        String blockId = current.def.targetBlock();
        if (blockId == null) {
            BoundingBox bb = building.bb;
            return new BlockPos((bb.minX() + bb.maxX()) / 2, bb.minY(), (bb.minZ() + bb.maxZ()) / 2);
        }
        Block block = BuiltInRegistries.BLOCK.getOptional(new ResourceLocation(blockId)).orElse(null);
        if (block == null) return null;
        BoundingBox bb = building.bb;
        BlockPos found = null;
        double bestDist = Double.MAX_VALUE;
        for (int bx = bb.minX(); bx <= bb.maxX(); bx++)
            for (int by = bb.minY(); by <= bb.maxY(); by++)
                for (int bz = bb.minZ(); bz <= bb.maxZ(); bz++) {
                    BlockPos p = new BlockPos(bx, by, bz);
                    if (lvl.getBlockState(p).is(block)) {
                        double d = npc.distanceToSqr(Vec3.atCenterOf(p));
                        if (d < bestDist) { bestDist = d; found = p; }
                    }
                }
        if (found != null) {
            BlockPos front = getFacingFrontPos(lvl, found);
            if (front != null) {
                facingBlockPos = found;
                return front;
            }
        }
        facingBlockPos = null;
        return found;
    }

    /**
     * Drives the active activity for one tick.
     * Cancels automatically and returns NOT_FOUND when the building disappears or the target block is gone.
     */
    public Result tick(ServerLevel level, Town town, Npc npc, double walkSpeed, boolean lookingAtPlayer) {
        if (current == null) return Result.NOT_FOUND;

        // Stand mode: navigate to building entry first, then to the stand position.
        if (current.controller == null) {
            if (!standArrived) {
                if (standWalk == null) {
                    standWalk = new EntryThenTargetNav(
                        NavOrder.exact(npc, BuildingEntryNav.resolveEntryPos(level, current.targetBuilding), walkSpeed, "activity_building_entry"),
                        () -> NavOrder.exact(npc, currentStandPos, walkSpeed, "activity_stand"));
                }
                EntryThenTargetNav.State s = standWalk.tick();
                if (s == EntryThenTargetNav.State.PENDING) return Result.RUNNING;
                if (s == EntryThenTargetNav.State.BLOCKED) {
                    cancel(npc);
                    return Result.NOT_FOUND;
                }
                standArrived = true;
                standWalk = null;
                return Result.RUNNING;
            }
            tickPerforming(npc, level, lookingAtPlayer);
            return Result.RUNNING;
        }

        // Block-scan mode.
        BuildingBlockController.Result r = current.controller.tick(
            level, town, List.of(current.def.requiredBuilding()), walkSpeed, current.def.workReach(), blockScanner);
        if (r == BuildingBlockController.Result.PERFORMING) tickPerforming(npc, level, lookingAtPlayer);
        if (r == BuildingBlockController.Result.NOT_FOUND) { cancel(npc); return Result.NOT_FOUND; }
        return Result.RUNNING;
    }

    /**
     * Starts an activity for a pre-selected def and building, skipping random selection.
     * Supports both stand-mode and block-scan-mode activities.
     * Does nothing (leaves controller inactive) when the required block does not exist in the building.
     */
    public void startWith(Town town, Npc npc, ActivityDef def, PlacedBuilding building) {
        if (building.bb == null) return;
        facingBlockPos = null;
        if (def.standType() != null) {
            StandSlot slot = town.acquireStand(building.defId, def.standType(), npc.getUUID());
            if (slot == null) return;
            currentStandPos = slot.position;
            standWalk = null;
            standArrived = false;
            standReleaser = () -> town.releaseStand(npc.getUUID());
            current = new ActivityInstance(def, building, null);
        } else {
            if (def.targetBlock() != null && npc.level() instanceof ServerLevel level) {
                Block block = BuiltInRegistries.BLOCK.getOptional(new ResourceLocation(def.targetBlock())).orElse(null);
                if (block == null) return;
                BoundingBox bb = building.bb;
                boolean found = false;
                outer:
                for (int bx = bb.minX(); bx <= bb.maxX(); bx++)
                    for (int by = bb.minY(); by <= bb.maxY(); by++)
                        for (int bz = bb.minZ(); bz <= bb.maxZ(); bz++) {
                            if (level.getBlockState(new BlockPos(bx, by, bz)).is(block)) {
                                found = true;
                                break outer;
                            }
                        }
                if (!found) return;
            }
            current = new ActivityInstance(def, building, new BuildingBlockController(npc));
            blockScanner = (lvl, b) -> scanActivityBlock(npc, lvl, b);
        }
        if (!def.heldItem().equals("minecraft:air")) {
            BuiltInRegistries.ITEM
                .getOptional(new ResourceLocation(def.heldItem()))
                .ifPresent(item -> npc.holdInMainHand(new ItemStack(item)));
        }
        performTicks = 0;
    }

    /** Cancels the active activity, frees NPC hands, releases any stand, and stops navigation. */
    public void cancel(Npc npc) {
        if (current == null) return;
        if (standReleaser != null) {
            standReleaser.run();
            standReleaser = null;
        }
        currentStandPos = null;
        standWalk = null;
        standArrived = false;
        if (current.controller != null) {
            if (current.def.animationType() == AnimationType.SMELT
                    && npc.level() instanceof ServerLevel level) {
                BlockPos furnacePos = facingBlockPos != null ? facingBlockPos : current.controller.getTargetBlockPos();
                if (furnacePos != null) setFurnaceLit(level, furnacePos, false);
            }
            current.controller.reset();
        }
        facingBlockPos = null;
        npc.freeHands();
        npc.cancelNavOrder();
        npc.getNavigation().stop();
        current = null;
        blockScanner = null;
        performTicks = 0;
    }

    public boolean isActive() { return current != null; }

    // True when the activity targets the building or currently works in it.
    public boolean usesBuilding(BlockPos buildingPos) {
        if (current == null) return false;
        if (current.targetBuilding.worldPos.equals(buildingPos)) return true;
        PlacedBuilding scanned = current.controller != null ? current.controller.getCurrentBuilding() : null;
        return scanned != null && scanned.worldPos.equals(buildingPos);
    }

    /** True once the NPC has arrived at its target and is in the performing phase. */
    public boolean isPerforming() { return current != null && performTicks > 0; }

    /** Returns the active ActivityDef, or null if no activity is running. */
    public ActivityDef getActiveDef() { return current != null ? current.def : null; }

    private void tickPerforming(Npc npc, ServerLevel level, boolean lookingAtPlayer) {
        npc.getNavigation().stop();
        if (current.def.animationType() != AnimationType.SELL && !lookingAtPlayer) {
            BlockPos lookPos = facingBlockPos != null ? facingBlockPos
                : (current.controller != null ? current.controller.getTargetBlockPos() : null);
            if (lookPos != null) {
                npc.getLookControl().setLookAt(
                    lookPos.getX() + 0.5, lookPos.getY() + 0.5, lookPos.getZ() + 0.5,
                    10f, 10f
                );
            }
        }
        if (current.def.animationType() == AnimationType.SELL) {
            // No animation; player look is handled centrally by AbstractNpcJob.tickLookControl().
        } else if (current.def.animationType() == AnimationType.CRAFT) {
            if (performTicks % 25 == 0) npc.notifyBlockPlaced();
        } else if (current.def.animationType() == AnimationType.SMELT) {
            if (performTicks == 0 && current.controller != null) {
                BlockPos furnacePos = facingBlockPos != null ? facingBlockPos : current.controller.getTargetBlockPos();
                if (furnacePos != null) setFurnaceLit(level, furnacePos, true);
            }
            if (performTicks % 40 == 0) {
                npc.swing(InteractionHand.MAIN_HAND);
                npc.notifyBlockPlaced();
            }
        } else {
            if (performTicks % 25 == 0) {
                npc.swing(InteractionHand.MAIN_HAND);
                npc.notifyBlockPlaced();
            }
        }
        performTicks++;
    }

    /**
     * Returns the position in front of the block's open face (HORIZONTAL_FACING direction),
     * or null if the block has no facing property or the front position is not walkable.
     */
    @Nullable
    private static BlockPos getFacingFrontPos(ServerLevel level, BlockPos blockPos) {
        BlockState state = level.getBlockState(blockPos);
        if (!state.hasProperty(BlockStateProperties.HORIZONTAL_FACING))
            return null;
        Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        BlockPos front = blockPos.relative(facing);
        BlockState below = level.getBlockState(front.below());
        BlockState at    = level.getBlockState(front);
        BlockState above = level.getBlockState(front.above());
        if (below.isFaceSturdy(level, front.below(), Direction.UP)
                && !at.isSolid()
                && !above.isSolid()) {
            return front;
        }
        return null;
    }

    // Toggles the LIT property on furnace, smoker, and blast_furnace blocks.
    private static void setFurnaceLit(ServerLevel level, BlockPos pos, boolean lit) {
        BlockState state = level.getBlockState(pos);
        if (state.hasProperty(BlockStateProperties.LIT)) {
            level.setBlock(pos, state.setValue(BlockStateProperties.LIT, lit), 3);
        }
    }
}

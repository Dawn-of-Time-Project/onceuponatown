package org.dawnoftime.onceuponatown.entity.ai.lumberjack;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.dawnoftime.onceuponatown.building.schematic.SchematicBlock;
import org.dawnoftime.onceuponatown.building.schematic.SchematicReader;
import org.dawnoftime.onceuponatown.datapack.BuildingDataHandler;
import org.dawnoftime.onceuponatown.datapack.LumberjackConfigDataHandler;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.entity.ai.AbstractNpcJob;
import org.dawnoftime.onceuponatown.entity.ai.ActivityDef;
import org.dawnoftime.onceuponatown.entity.ai.shared.BlockWorkList;
import org.dawnoftime.onceuponatown.entity.ai.shared.NavOrder;
import org.dawnoftime.onceuponatown.entity.ai.shared.SleepConfig;
import org.dawnoftime.onceuponatown.entity.ai.shared.TradeSettings;
import org.dawnoftime.onceuponatown.entity.ai.work.WorkOrder;
import org.dawnoftime.onceuponatown.town.BuildingDef;
import org.dawnoftime.onceuponatown.town.PlacedBuilding;
import org.dawnoftime.onceuponatown.town.Town;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class LumberjackJob extends AbstractNpcJob {

    private enum WorkState { CHOPPING, PLANTING }

    private WorkState workState = WorkState.CHOPPING;
    private List<BlockPos> chopList = new ArrayList<>();
    private BlockPos currentChopTarget = null;
    private BlockPos currentPlantTarget = null;
    private int actionTickCounter = 0;
    private NavOrder blockNav = null;
    private BlockWorkList<BlockState> saplings = null;

    private final String jobId;

    public LumberjackJob(Npc npc, String jobId) {
        super(npc);
        this.jobId = jobId;
    }

    @Override
    public String getJobId() { return jobId; }

    @Override
    protected TradeSettings tradeSettings() {
        LumberjackConfigDataHandler.Config cfg = LumberjackConfigDataHandler.get(jobId);
        return cfg == null ? TradeSettings.NONE : cfg.trade;
    }

    @Override
    public List<ActivityDef> getSecondaryActivities() {
        LumberjackConfigDataHandler.Config cfg = LumberjackConfigDataHandler.get(jobId);
        return cfg == null ? List.of() : cfg.secondaryActivities;
    }

    @Override
    protected void startOrder(WorkOrder order, ServerLevel level, Town town) {
        LumberjackConfigDataHandler.Config cfg = LumberjackConfigDataHandler.get(jobId);
        chopList = new ArrayList<>(((WorkOrder.Lumber) order).logs());
        workState = WorkState.CHOPPING;
        npc.holdInMainHand(new ItemStack(Items.WOODEN_AXE));
        currentChopTarget = chopList.get(0);
        double reach = cfg != null ? cfg.workReach : 6.0;
        double speed = cfg != null ? cfg.walkSpeed : 0.6;
        blockNav = NavOrder.reach(npc, chopList.get(chopList.size() - 1), speed, reach, "lumberjack_log");
    }

    @Override
    protected void onResetWork() {
        assignedBuilding = null;
        currentChopTarget = null;
        currentPlantTarget = null;
        blockNav = null;
        actionTickCounter = 0;
        saplings = null;
        chopList.clear();
    }

    @Override
    protected SleepConfig tickConfig() { return LumberjackConfigDataHandler.get(jobId); }

    @Override
    protected void tickMain(ServerLevel level, Town town, SleepConfig sleepCfg) {
        LumberjackConfigDataHandler.Config cfg = (LumberjackConfigDataHandler.Config) sleepCfg;
        switch (workState) {
            case CHOPPING -> tickChopping(level, town, cfg);
            case PLANTING -> tickPlanting(level, town, cfg);
        }
    }

    private void tickChopping(ServerLevel level, Town town, LumberjackConfigDataHandler.Config cfg) {
        if (blockNav != null) {
            NavOrder.State s = blockNav.tick();
            if (s == NavOrder.State.PENDING) return;
            // Blocked for good: chop from where the NPC stands, the work must not stall on a path.
            if (s == NavOrder.State.BLOCKED) blockNav.logGiveUp();
            blockNav = null;
            return;
        }

        if (currentChopTarget != null) {
            npc.getLookControl().setLookAt(currentChopTarget.getX() + 0.5, currentChopTarget.getY() + 0.5, currentChopTarget.getZ() + 0.5, 10f, 10f);
        }

        if (actionTickCounter > 0) {
            actionTickCounter--;
            return;
        }

        while (!chopList.isEmpty() && !isChoppable(level.getBlockState(chopList.get(0)))) {
            chopList.remove(0);
        }

        if (!chopList.isEmpty()) {
            BlockPos target = chopList.remove(0);
            currentChopTarget = target;
            npc.getLookControl().setLookAt(target.getX() + 0.5, target.getY() + 0.5, target.getZ() + 0.5, 10f, 10f);
            npc.swing(InteractionHand.MAIN_HAND);
            npc.notifyBlockPlaced();
            level.removeBlock(target, false);
            actionTickCounter = randomDelayTicks(cfg.chopSpeedMin, cfg.chopSpeedMax);
            return;
        }

        npc.freeHands();
        currentChopTarget = null;
        workState = WorkState.PLANTING;
    }

    private void tickPlanting(ServerLevel level, Town town, LumberjackConfigDataHandler.Config cfg) {
        if (currentPlantTarget != null) {
            npc.getLookControl().setLookAt(currentPlantTarget.getX() + 0.5, currentPlantTarget.getY() + 0.5, currentPlantTarget.getZ() + 0.5, 10f, 10f);
        }

        if (saplings == null) {
            saplings = new BlockWorkList<>();
            BlockState firstSapling = null;
            if (assignedBuilding != null) {
                Optional<BuildingDef> defOpt = BuildingDataHandler.get(assignedBuilding.defId);
                if (defOpt.isPresent()) {
                    Optional<StructureTemplate> templateOpt = level.getStructureManager().get(defOpt.get().nbt);
                    if (templateOpt.isPresent()) {
                        List<SchematicBlock> blocks = SchematicReader.readSortedBlocks(templateOpt.get(), assignedBuilding.rotation).blocks();
                        for (SchematicBlock b : blocks) {
                            if (b.state().is(BlockTags.SAPLINGS)) {
                                saplings.add(assignedBuilding.worldPos.offset(b.localPos()), b.state());
                                if (firstSapling == null) firstSapling = b.state();
                            }
                        }
                    }
                }
            }
            if (firstSapling != null) {
                npc.holdInMainHand(new ItemStack(firstSapling.getBlock().asItem()));
            }
        }

        if (blockNav != null) {
            NavOrder.State s = blockNav.tick();
            if (s == NavOrder.State.PENDING) return;
            if (s == NavOrder.State.BLOCKED) {
                // Blocked for good: plant that sapling from where the NPC stands.
                blockNav.logGiveUp();
                BlockPos unreachable = blockNav.target();
                BlockState state = saplings.remove(unreachable);
                if (state != null) level.setBlock(unreachable, state, Block.UPDATE_ALL);
            }
            blockNav = null;
            return;
        }

        if (actionTickCounter > 0) {
            actionTickCounter--;
            return;
        }

        BlockPos inReach = saplings.pickInReach(npc, cfg.workReach, p -> true);
        if (inReach != null) {
            currentPlantTarget = inReach;
            BlockState state = saplings.remove(inReach);
            level.setBlock(inReach, state, Block.UPDATE_ALL);
            npc.swing(InteractionHand.MAIN_HAND);
            npc.notifyBlockPlaced();
            actionTickCounter = randomDelayTicks(cfg.plantSpeedMin, cfg.plantSpeedMax);
            return;
        }

        BlockPos nearest = saplings.nearest(npc);
        if (nearest != null) {
            currentPlantTarget = nearest;
            blockNav = NavOrder.reach(npc, nearest, cfg.walkSpeed, cfg.workReach, "lumberjack_sapling");
            return;
        }

        npc.freeHands();
        currentPlantTarget = null;
        onMainWorkComplete(level, town);
    }

    @Override
    protected void clearMainWork() {
        chopList.clear();
        saplings = null;
        currentChopTarget = null;
        currentPlantTarget = null;
        blockNav = null;
    }

    public static boolean isChoppable(BlockState state) {
        return state.is(BlockTags.LOGS) || state.is(Blocks.BEE_NEST);
    }
}

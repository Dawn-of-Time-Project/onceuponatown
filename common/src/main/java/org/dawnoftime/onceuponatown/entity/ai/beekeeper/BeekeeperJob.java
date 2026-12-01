package org.dawnoftime.onceuponatown.entity.ai.beekeeper;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.dawnoftime.onceuponatown.datapack.BeekeeperConfigDataHandler;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.entity.ai.AbstractNpcJob;
import org.dawnoftime.onceuponatown.entity.ai.ActivityDef;
import org.dawnoftime.onceuponatown.entity.ai.shared.BuildingBlockController;
import org.dawnoftime.onceuponatown.entity.ai.shared.SleepConfig;
import org.dawnoftime.onceuponatown.entity.ai.shared.TradeSettings;
import org.dawnoftime.onceuponatown.entity.ai.work.WorkOrder;
import org.dawnoftime.onceuponatown.town.Town;

import java.util.ArrayList;
import java.util.List;

public class BeekeeperJob extends AbstractNpcJob {

    private static final int MAX_HONEY_LEVEL = 5;

    private enum WorkState { HARVESTING }

    private WorkState workState = WorkState.HARVESTING;
    private int harvestTickCounter = 0;
    private int harvestTickTarget = 0;
    private List<BlockPos> hives = new ArrayList<>();

    private final BuildingBlockController workController;

    private final String jobId;

    public BeekeeperJob(Npc npc, String jobId) {
        super(npc);
        this.jobId = jobId;
        this.workController = new BuildingBlockController(npc);
    }

    @Override
    public String getJobId() { return jobId; }

    @Override
    protected TradeSettings tradeSettings() {
        BeekeeperConfigDataHandler.Config cfg = BeekeeperConfigDataHandler.get(jobId);
        return cfg == null ? TradeSettings.NONE : cfg.trade;
    }

    @Override
    public List<ActivityDef> getSecondaryActivities() {
        BeekeeperConfigDataHandler.Config cfg = BeekeeperConfigDataHandler.get(jobId);
        return cfg == null ? List.of() : cfg.secondaryActivities;
    }

    @Override
    protected void startOrder(WorkOrder order, ServerLevel level, Town town) {
        hives = new ArrayList<>(((WorkOrder.Bee) order).hives());
        BlockPos firstHive = hives.remove(0);
        BeekeeperConfigDataHandler.Config cfg = BeekeeperConfigDataHandler.get(jobId);
        if (cfg != null) {
            workController.startFor(order.building(), level, cfg.walkSpeed, firstHive);
        } else {
            workController.startFor(order.building(), firstHive);
        }
        harvestTickCounter = 0;
        harvestTickTarget = 0;
        workState = WorkState.HARVESTING;
    }

    @Override
    protected void onResetWork() {
        assignedBuilding = null;
        harvestTickCounter = 0;
        harvestTickTarget = 0;
        workController.reset();
    }

    @Override
    protected SleepConfig tickConfig() { return BeekeeperConfigDataHandler.get(jobId); }

    @Override
    protected void tickMain(ServerLevel level, Town town, SleepConfig sleepCfg) {
        BeekeeperConfigDataHandler.Config cfg = (BeekeeperConfigDataHandler.Config) sleepCfg;
        BuildingBlockController.Result result = workController.tick(level, town, cfg, (lvl, b) -> null);
        switch (result) {
            case SEARCHING  -> {}
            case PERFORMING -> tickHarvesting(level, town, cfg);
            case NOT_FOUND  -> onMainWorkComplete(level, town);
        }
    }

    private void tickHarvesting(ServerLevel level, Town town, BeekeeperConfigDataHandler.Config cfg) {
        BlockPos hivePos = workController.getTargetBlockPos();
        if (hivePos != null) {
            npc.getLookControl().setLookAt(hivePos.getX() + 0.5, hivePos.getY() + 0.5, hivePos.getZ() + 0.5, 10f, 10f);
        }

        if (harvestTickTarget == 0) {
            npc.holdInMainHand(new ItemStack(Items.GLASS_BOTTLE));
            harvestTickTarget = computeHarvestTarget(cfg);
            return;
        }

        if (++harvestTickCounter < harvestTickTarget) return;
        harvestTickCounter = 0;

        if (hivePos != null) {
            BlockState state = level.getBlockState(hivePos);
            if (isRipeHive(state)) {
                npc.swing(InteractionHand.MAIN_HAND);
                npc.notifyBlockPlaced();
                level.setBlock(hivePos, state.setValue(BeehiveBlock.HONEY_LEVEL, 0), Block.UPDATE_ALL);
            }
        }
        npc.freeHands();

        workController.advanceCursor();
        BlockPos next = nextRipeHive(level);
        if (next != null) {
            workController.startFor(assignedBuilding, next);
            harvestTickTarget = 0;
        } else {
            onMainWorkComplete(level, town);
        }
    }

    private int computeHarvestTarget(BeekeeperConfigDataHandler.Config cfg) {
        return randomDelayTicks(cfg.harvestSpeedMin, cfg.harvestSpeedMax);
    }

    @Override
    protected void clearMainWork() {
        harvestTickCounter = 0;
        workController.reset();
    }

    public static boolean isRipeHive(BlockState state) {
        return state.getBlock() instanceof BeehiveBlock && state.getValue(BeehiveBlock.HONEY_LEVEL) >= MAX_HONEY_LEVEL;
    }

    // Next hive of the order that still holds max honey, hives that changed on the way are skipped.
    private BlockPos nextRipeHive(ServerLevel level) {
        while (!hives.isEmpty()) {
            BlockPos pos = hives.remove(0);
            if (isRipeHive(level.getBlockState(pos))) return pos;
        }
        return null;
    }
}

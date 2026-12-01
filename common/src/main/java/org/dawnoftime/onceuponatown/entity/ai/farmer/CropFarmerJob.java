package org.dawnoftime.onceuponatown.entity.ai.farmer;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.dawnoftime.onceuponatown.building.schematic.SchematicBlock;
import org.dawnoftime.onceuponatown.building.schematic.SchematicReader;
import org.dawnoftime.onceuponatown.datapack.BuildingDataHandler;
import org.dawnoftime.onceuponatown.datapack.FarmerConfigDataHandler;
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
import java.util.function.BiConsumer;
import java.util.function.Predicate;

// Generic crop farmer (wheat, potato...). The crop block and the seed item come from the job json.
public class CropFarmerJob extends AbstractNpcJob {

    enum WorkState { HARVESTING, REPLANTING }

    private final String jobId;
    private WorkState workState = WorkState.HARVESTING;
    private BlockWorkList<Void> cropList = new BlockWorkList<>();
    private BlockWorkList<Block> harvestedCrops = new BlockWorkList<>();
    private BlockWorkList<Void> emptyFarmlandList = null;
    private BlockWorkList<Void> brokenFarmlandList = null;
    private BlockPos currentActionTarget = null;
    private int actionTickCounter = 0;
    private NavOrder blockNav = null;

    public CropFarmerJob(Npc npc, String jobId) {
        super(npc);
        this.jobId = jobId;
    }

    @Override
    public String getJobId() { return jobId; }

    protected FarmerConfigDataHandler.Config getConfig() { return FarmerConfigDataHandler.get(jobId); }

    private Block getCropBlock() { return getConfig().cropBlock; }

    private Item getSeedItem() { return getConfig().seedItem; }

    @Override
    protected TradeSettings tradeSettings() {
        FarmerConfigDataHandler.Config cfg = getConfig();
        return cfg == null ? TradeSettings.NONE : cfg.trade;
    }

    @Override
    public List<ActivityDef> getSecondaryActivities() {
        FarmerConfigDataHandler.Config cfg = getConfig();
        return cfg == null ? List.of() : cfg.secondaryActivities;
    }

    @Override
    protected void startOrder(WorkOrder order, ServerLevel level, Town town) {
        WorkOrder.Crop crop = (WorkOrder.Crop) order;
        workState = WorkState.HARVESTING;
        cropList = new BlockWorkList<>();
        for (BlockPos pos : crop.ripeCrops()) cropList.add(pos);
        harvestedCrops = new BlockWorkList<>();
        emptyFarmlandList = null;
        brokenFarmlandList = null;
        currentActionTarget = null;
        blockNav = null;
        actionTickCounter = 0;
        if (!cropList.isEmpty()) npc.holdInMainHand(new ItemStack(Items.WOODEN_HOE));
    }

    @Override
    protected void onResetWork() {
        assignedBuilding = null;
        harvestedCrops.clear();
        emptyFarmlandList = null;
        brokenFarmlandList = null;
        currentActionTarget = null;
        blockNav = null;
        actionTickCounter = 0;
    }

    @Override
    protected SleepConfig tickConfig() { return getConfig(); }

    @Override
    protected void tickMain(ServerLevel level, Town town, SleepConfig sleepCfg) {
        FarmerConfigDataHandler.Config cfg = (FarmerConfigDataHandler.Config) sleepCfg;
        switch (workState) {
            case HARVESTING -> tickHarvesting(level, town, cfg);
            case REPLANTING -> tickReplanting(level, town, cfg);
        }
    }

    private void tickHarvesting(ServerLevel level, Town town, FarmerConfigDataHandler.Config cfg) {
        if (waitForNavAndDelay()) return;

        boolean working = workStep(cropList,
            pos -> isRipeCrop(level, pos),
            (pos, unused) -> {
                BlockState state = level.getBlockState(pos);
                harvestedCrops.add(pos, state.getBlock());
                level.removeBlock(pos, false);
            },
            cfg.harvestSpeedMin, cfg.harvestSpeedMax, cfg);
        if (working) return;

        npc.holdInMainHand(new ItemStack(getSeedItem()));
        currentActionTarget = null;
        workState = WorkState.REPLANTING;
    }

    private void tickReplanting(ServerLevel level, Town town, FarmerConfigDataHandler.Config cfg) {
        if (waitForNavAndDelay()) return;

        if (workStep(harvestedCrops, pos -> true,
                (pos, cropBlock) -> {
                    if (level.getBlockState(pos).isAir() && level.getBlockState(pos.below()).is(Blocks.FARMLAND)) {
                        level.setBlock(pos, cropBlock.defaultBlockState(), Block.UPDATE_ALL);
                    }
                },
                cfg.plantSpeedMin, cfg.plantSpeedMax, cfg)) return;

        if (emptyFarmlandList == null) {
            emptyFarmlandList = new BlockWorkList<>();
            if (assignedBuilding != null && assignedBuilding.bb != null) {
                for (BlockPos pos : scanEmptyFarmlands(level, assignedBuilding.bb)) emptyFarmlandList.add(pos);
                emptyFarmlandList.sortByDistance(npc);
            }
        }

        if (workStep(emptyFarmlandList, pos -> isEmptyFarmland(level, pos),
                (pos, unused) -> {
                    if (isEmptyFarmland(level, pos)) {
                        level.setBlock(pos, getCropBlock().defaultBlockState(), Block.UPDATE_ALL);
                    }
                },
                cfg.plantSpeedMin, cfg.plantSpeedMax, cfg)) return;

        if (brokenFarmlandList == null) {
            brokenFarmlandList = new BlockWorkList<>();
            if (assignedBuilding != null) {
                for (BlockPos pos : scanBrokenFarmlandsFromTemplate(level, assignedBuilding, 5)) brokenFarmlandList.add(pos);
                brokenFarmlandList.sortByDistance(npc);
            }
            if (!brokenFarmlandList.isEmpty()) {
                npc.holdInMainHand(new ItemStack(Items.WOODEN_HOE));
            }
        }

        if (workStep(brokenFarmlandList, pos -> isBrokenFarmland(level, pos),
                (pos, unused) -> {
                    if (isBrokenFarmland(level, pos)) {
                        level.setBlock(pos, Blocks.FARMLAND.defaultBlockState(), Block.UPDATE_ALL);
                    }
                },
                cfg.plantSpeedMin, cfg.plantSpeedMax, cfg)) return;

        onMainWorkComplete(level, town);
    }

    // Looks at the current target, then reads the answer of the current order and waits for the delay of the
    // last action. Returns true while the NPC has to wait.
    private boolean waitForNavAndDelay() {
        if (currentActionTarget != null) {
            npc.getLookControl().setLookAt(currentActionTarget.getX() + 0.5, currentActionTarget.getY() + 0.5, currentActionTarget.getZ() + 0.5, 10f, 10f);
        }

        if (blockNav != null) {
            tickBlockNav();
            return true;
        }

        if (actionTickCounter > 0) {
            actionTickCounter--;
            return true;
        }
        return false;
    }

    // One step on a block list: act on the first block in reach, else walk toward the nearest one.
    // Returns false when the list has nothing left.
    private <T> boolean workStep(BlockWorkList<T> list, Predicate<BlockPos> valid, BiConsumer<BlockPos, T> act,
                                 float speedMin, float speedMax, FarmerConfigDataHandler.Config cfg) {
        BlockPos inReach = list.pickInReach(npc, cfg.workReach, valid);
        if (inReach != null) {
            currentActionTarget = inReach;
            act.accept(inReach, list.remove(inReach));
            npc.swing(InteractionHand.MAIN_HAND);
            npc.notifyBlockPlaced();
            actionTickCounter = randomDelayTicks(speedMin, speedMax);
            return true;
        }

        BlockPos nearest = list.nearest(npc);
        if (nearest == null) return false;
        currentActionTarget = nearest;
        blockNav = NavOrder.reach(npc, nearest, cfg.walkSpeed, cfg.workReach, "farmer_target");
        return true;
    }

    public static boolean isRipeCrop(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state);
    }

    public static boolean isEmptyFarmland(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).isAir() && level.getBlockState(pos.below()).is(Blocks.FARMLAND);
    }

    private static boolean isBrokenFarmland(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.is(Blocks.DIRT) || state.is(Blocks.GRASS_BLOCK);
    }

    // Reads the answer of the current order. A target that cannot be reached is dropped from every list,
    // so the NPC moves on to the next one instead of ordering the same path again.
    private void tickBlockNav() {
        NavOrder.State s = blockNav.tick();
        if (s == NavOrder.State.PENDING) return;
        if (s == NavOrder.State.BLOCKED) {
            blockNav.logGiveUp();
            BlockPos unreachable = blockNav.target();
            cropList.remove(unreachable);
            harvestedCrops.remove(unreachable);
            if (emptyFarmlandList != null) emptyFarmlandList.remove(unreachable);
            if (brokenFarmlandList != null) brokenFarmlandList.remove(unreachable);
        }
        blockNav = null;
    }

    @Override
    protected void clearMainWork() {
        npc.freeHands();
        currentActionTarget = null;
        emptyFarmlandList = null;
        brokenFarmlandList = null;
    }

    private static List<BlockPos> scanEmptyFarmlands(ServerLevel level, BoundingBox bb) {
        List<BlockPos> result = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(bb.minX(), bb.minY(), bb.minZ(), bb.maxX(), bb.maxY(), bb.maxZ())) {
            if (isEmptyFarmland(level, pos)) {
                result.add(pos.immutable());
            }
        }
        return result;
    }

    private static List<BlockPos> scanBrokenFarmlandsFromTemplate(
            ServerLevel level, PlacedBuilding building, int maxResults) {
        List<BlockPos> result = new ArrayList<>();
        Optional<BuildingDef> defOpt = BuildingDataHandler.get(building.defId);
        if (defOpt.isEmpty()) return result;
        Optional<StructureTemplate> templateOpt = level.getStructureManager().get(defOpt.get().nbt);
        if (templateOpt.isEmpty()) return result;
        List<SchematicBlock> blocks = SchematicReader.readSortedBlocks(templateOpt.get(), building.rotation).blocks();
        for (SchematicBlock b : blocks) {
            if (!b.state().is(Blocks.FARMLAND)) continue;
            BlockPos worldPos = building.worldPos.offset(b.localPos());
            if (isBrokenFarmland(level, worldPos)) {
                result.add(worldPos);
                if (result.size() >= maxResults) break;
            }
        }
        return result;
    }
}

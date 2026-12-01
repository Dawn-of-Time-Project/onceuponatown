package org.dawnoftime.onceuponatown.entity.ai.builder;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Clearable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.dawnoftime.onceuponatown.building.schematic.PlacementStep;
import org.dawnoftime.onceuponatown.building.schematic.RemovalStep;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.entity.ai.shared.BuildingEntryNav;
import org.dawnoftime.onceuponatown.tick.DemolitionManager;
import org.dawnoftime.onceuponatown.town.BuildingDef;
import org.dawnoftime.onceuponatown.town.LevelTowns;
import org.dawnoftime.onceuponatown.town.PlacedBuilding;
import org.dawnoftime.onceuponatown.town.Town;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

// Takes a building down block by block, from the top to its ground layer.
public class DemolitionAction implements BuilderAction {
    private final PlacedBuilding building;
    private final BuildingDef def;
    private final long entryId;
    private final Town town;
    private final BlockPos targetPos;
    private Map<BlockPos, BlockState> planBlocks = Map.of();
    // Positions of the removal steps: they get no block update.
    private final Set<BlockPos> leaving = new HashSet<>();

    public DemolitionAction(PlacedBuilding building, BuildingDef def, long entryId, Town town, ServerLevel level) {
        this.building = building;
        this.def = def;
        this.entryId = entryId;
        this.town = town;
        this.targetPos = BuildingEntryNav.resolveEntryPos(level, building);
    }

    @Override
    public BlockPos getTargetPos() { return targetPos; }

    @Override
    public String getDefId() { return def.id; }

    @Override
    public BlockPos getOrigin() { return building.worldPos; }

    @Override
    public boolean isInstant() { return false; }

    @Override
    public boolean executeInstant(ServerLevel level, Npc npc) { return false; }

    @Override
    public void onArrived(Npc npc) {
        // Already started before a restart, a meal or the night: the building is no longer listed.
        if (town.findBuilding(building.worldPos) == null) return;
        DemolitionManager.start((ServerLevel) npc.level(), town, npc.getTownAnchorPos(), building, entryId);
    }

    @Override
    public List<PlacementStep> prepareSteps(ServerLevel level, Npc npc) {
        DemolitionPlan plan = DemolitionPlan.read(level, def, building.getUpgradeLevel(), building.worldPos, building.rotation);
        List<RemovalStep> removals = plan.remainingSteps(level, town, building);
        planBlocks = plan.blocks();
        removals.forEach(step -> leaving.add(step.worldPos()));
        return new ArrayList<>(removals);
    }

    @Override
    public void executeRemoval(ServerLevel level, RemovalStep step) {
        BlockPos pos = step.worldPos();
        BlockState removed = level.getBlockState(pos);
        // Containers of the plan disappear with their content.
        if (removed.is(planBlocks.get(pos).getBlock()) && level.getBlockEntity(pos) instanceof Clearable container) {
            container.clearContent();
        }
        level.setBlock(pos, step.replacement(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        for (Direction side : Direction.values()) {
            BlockPos next = pos.relative(side);
            if (leaving.contains(next)) continue;
            BlockState state = level.getBlockState(next);
            Block.updateOrDestroy(state, state.updateShape(side.getOpposite(), step.replacement(), level, next, pos),
                level, next, Block.UPDATE_ALL);
            level.neighborChanged(next, removed.getBlock(), pos);
        }
        SoundType sound = removed.getSoundType();
        level.playSound(null, pos, sound.getBreakSound(), SoundSource.BLOCKS, sound.getVolume(), sound.getPitch());
    }

    @Override
    public void onComplete(ServerLevel level, Npc npc) {
        town.finishDemolition(building);
        LevelTowns.get(level).markDirty();
        npc.freeHands();
    }

    @Override
    public boolean isFailed() { return false; }

    @Override
    public Optional<BoundingBox> getWorkBounds(ServerLevel level) { return Optional.of(building.bb); }

    // State is persisted in Town.activeBuilds and Town.demolitionSites.
    @Override
    public void saveTo(CompoundTag tag) {}
}

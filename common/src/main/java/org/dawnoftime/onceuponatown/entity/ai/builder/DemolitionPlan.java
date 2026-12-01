package org.dawnoftime.onceuponatown.entity.ai.builder;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.dawnoftime.onceuponatown.Ouat;
import org.dawnoftime.onceuponatown.building.schematic.RemovalStep;
import org.dawnoftime.onceuponatown.building.schematic.SchematicBlock;
import org.dawnoftime.onceuponatown.building.schematic.SchematicReader;
import org.dawnoftime.onceuponatown.building.terrain.TerrainCarver;
import org.dawnoftime.onceuponatown.datapack.BuildingDataHandler;
import org.dawnoftime.onceuponatown.town.BuildingDef;
import org.dawnoftime.onceuponatown.town.PlacedBuilding;
import org.dawnoftime.onceuponatown.town.Town;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// A building template at one level, in world coordinates: its non air blocks (bottom up) and the Y of its
// ground layer.
record DemolitionPlan(Map<BlockPos, BlockState> blocks, int groundY) {

    // Ground blocks left as they are, any other planned block of the ground layer turns into dirt.
    private static final TagKey<Block> KEPT_ON_GROUND =
        TagKey.create(Registries.BLOCK, Ouat.modResource("demolition_kept_ground"));

    static DemolitionPlan read(ServerLevel level, BuildingDef def, int upgradeLevel, BlockPos worldPos, Rotation rotation) {
        // Stat only levels beyond the last visual tier keep that tier.
        BuildingDef.NbtLevel tier = upgradeLevel > 0 && !def.nbtLevels.isEmpty()
            ? def.nbtLevels.get(Math.min(upgradeLevel, def.nbtLevels.size()) - 1) : null;
        BlockPos origin = tier != null ? worldPos.below(tier.undergroundDepth()) : worldPos;
        StructureTemplate template = level.getStructureManager().get(tier != null ? tier.nbt() : def.nbt).orElse(null);
        // A datapack naming a missing structure: no block is known, the building leaves without removing any.
        if (template == null) return new DemolitionPlan(Map.of(), worldPos.getY());
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        for (SchematicBlock b : SchematicReader.readSortedBlocks(template, rotation).blocks()) {
            if (!b.state().isAir()) blocks.put(origin.offset(b.localPos()), b.state());
        }
        return new DemolitionPlan(blocks, origin.getY() + TerrainCarver.readJigsawFloorY(template));
    }

    // Steps still to run, top down. Read from the world, so a resumed demolition skips what is done.
    List<RemovalStep> remainingSteps(ServerLevel level, Town town, PlacedBuilding building) {
        // Two footprints may share a row: blocks of the neighbours stay.
        Set<BlockPos> shared = new HashSet<>();
        Map<Long, Set<Block>> roadColumns = new HashMap<>();
        for (PlacedBuilding other : town.getBuildings()) {
            collectNeighbour(level, building.bb, other.bb, other.defId, other.getUpgradeLevel(),
                other.worldPos, other.rotation, shared, roadColumns);
        }
        for (Town.UnderConstructionEntry site : town.getUnderConstructionBuildings()) {
            if (town.findDemolitionSite(site.worldPos()) != null) continue;
            collectNeighbour(level, building.bb, site.bb(), site.defId(), 0,
                site.worldPos(), site.rotation(), shared, roadColumns);
        }

        List<BlockPos> topDown = new ArrayList<>(blocks.keySet());
        Collections.reverse(topDown);
        List<RemovalStep> steps = new ArrayList<>();
        for (BlockPos pos : topDown) {
            if (pos.getY() < groundY || shared.contains(pos)) continue;
            BlockState current = level.getBlockState(pos);
            if (roadColumns.getOrDefault(columnKey(pos), Set.of()).contains(current.getBlock())) continue;
            if (town.getBlockedZones().stream().anyMatch(zone -> zone.isInside(pos))) continue;
            boolean onGround = pos.getY() == groundY;
            if (onGround ? current.is(KEPT_ON_GROUND) : current.isAir()) continue;
            steps.add(new RemovalStep(pos, (onGround ? Blocks.DIRT : Blocks.AIR).defaultBlockState()));
        }
        return steps;
    }

    private static void collectNeighbour(ServerLevel level, BoundingBox mine, BoundingBox theirs, String defId,
                                         int upgradeLevel, BlockPos worldPos, Rotation rotation,
                                         Set<BlockPos> shared, Map<Long, Set<Block>> roadColumns) {
        if (theirs == null || !theirs.intersects(mine.minX(), mine.minZ(), mine.maxX(), mine.maxZ())) return;
        BuildingDef def = BuildingDataHandler.get(defId).orElse(null);
        // The file of this neighbour was removed or rejected: its blocks are unknown.
        if (def == null) return;
        DemolitionPlan plan = read(level, def, upgradeLevel, worldPos, rotation);
        if (def.terrainMatching) {
            // A road follows the ground: template heights do not match the world, whole columns are compared.
            plan.blocks().forEach((pos, state) ->
                roadColumns.computeIfAbsent(columnKey(pos), k -> new HashSet<>()).add(state.getBlock()));
        } else {
            shared.addAll(plan.blocks().keySet());
        }
    }

    private static long columnKey(BlockPos pos) {
        return BlockPos.asLong(pos.getX(), 0, pos.getZ());
    }
}

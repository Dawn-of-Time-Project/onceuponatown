package org.dawnoftime.onceuponatown.entity.ai.builder;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.dawnoftime.onceuponatown.building.schematic.BlockStep;
import org.dawnoftime.onceuponatown.building.schematic.ConnectorReader;
import org.dawnoftime.onceuponatown.building.schematic.SchematicPlacer;
import org.dawnoftime.onceuponatown.building.schematic.TerrainMatchedPlacer;
import org.dawnoftime.onceuponatown.building.schematic.SchematicBounds;
import org.dawnoftime.onceuponatown.building.schematic.SchematicConstants;
import org.dawnoftime.onceuponatown.building.schematic.EntityStep;
import org.dawnoftime.onceuponatown.building.schematic.PlacementStep;
import org.dawnoftime.onceuponatown.building.schematic.SchematicBlock;
import org.dawnoftime.onceuponatown.building.schematic.SchematicEntity;
import org.dawnoftime.onceuponatown.building.schematic.SchematicReader;
import org.dawnoftime.onceuponatown.town.PlacedBuilding;
import org.dawnoftime.onceuponatown.building.terrain.TerrainCarver;
import org.dawnoftime.onceuponatown.datapack.BuilderConfigDataHandler;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.town.BuildProgress;
import org.dawnoftime.onceuponatown.town.BuildingDef;
import org.dawnoftime.onceuponatown.town.ConnectionPoint;
import org.dawnoftime.onceuponatown.town.ItemCost;
import org.dawnoftime.onceuponatown.town.LevelTowns;
import org.dawnoftime.onceuponatown.town.Town;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

// Handles new building construction: terrain prep, full NBT block list, resource deduction,
// town registration, and entity spawning on completion.
public class NewBuildAction implements BuilderAction {
    private static final Logger LOGGER = LoggerFactory.getLogger(NewBuildAction.class);

    final BuildingDef def;
    private final ConnectionPoint usedConnection;
    private final BlockPos finalPlacementPos;
    private final Rotation rotation;
    private final BlockPos entryConnectorWorldPos;
    private final List<ItemCost> constructionCost;
    private final Town town;
    private final BuildProgress progress;
    private boolean failed = false;
    // Set true on resume to skip the reading animation.
    boolean skipInitialReading = false;
    // Populated by executeInstant for terrain-matched placements; forwarded to PlacedBuilding.
    private List<BlockPos> obstaclePositions = List.of();
    // World-space barrier marker positions read from the NBT; forwarded to PlacedBuilding.discoverStands().
    private List<BlockPos> pendingMarkerPositions = List.of();

    public NewBuildAction(BuildingDef def, ConnectionPoint usedConnection,
                          BlockPos finalPlacementPos, Rotation rotation,
                          BlockPos entryConnectorWorldPos, List<ItemCost> constructionCost,
                          Town town, BuildProgress progress) {
        this.def = def;
        this.usedConnection = usedConnection;
        this.finalPlacementPos = finalPlacementPos;
        this.rotation = rotation;
        this.entryConnectorWorldPos = entryConnectorWorldPos;
        this.constructionCost = constructionCost;
        this.town = town;
        this.progress = progress;
    }

    @Override
    public BlockPos getTargetPos() { return entryConnectorWorldPos.above(); }

    @Override
    public String getDefId() { return def.id; }

    @Override
    public BlockPos getOrigin() { return finalPlacementPos; }

    @Override
    public boolean isInstant() { return false; }

    @Override
    public boolean executeInstant(ServerLevel level, Npc npc) {
        List<BlockPos> collected = new ArrayList<>();
        boolean ok = TerrainMatchedPlacer.placeTerrainMatched(level, finalPlacementPos, def.nbt, rotation, def.obstacleBlocks, collected);
        obstaclePositions = collected;
        return ok;
    }

    @Override
    public void onArrived(Npc npc) {
        if (!def.terrainMatching && !skipInitialReading) {
            BuilderConfigDataHandler.Config cfg = BuilderConfigDataHandler.get(npc.getJobId());
            float pause = cfg.planReadPauseMin + npc.getRandom().nextFloat() * (cfg.planReadPauseMax - cfg.planReadPauseMin);
            npc.startReading(Math.max(1, (int)(pause * 20)));
        }
    }

    @Override
    public List<PlacementStep> prepareSteps(ServerLevel level, Npc npc) {
        Optional<StructureTemplate> templateOpt = level.getStructureManager().get(def.nbt);
        if (templateOpt.isEmpty()) {
            LOGGER.error("[OUAT-BUILD] NBT template not found -- building='{}' nbt='{}'", def.id, def.nbt);
            failed = true;
            return List.of();
        }
        StructureTemplate template = templateOpt.get();
        boolean resumed = progress.isPrepared();

        if (def.terrainMatching) {
            // Column offsets are read from the untouched terrain once, then reused by every resume.
            if (!resumed) {
                progress.setColumnOffsets(TerrainMatchedPlacer.computeColumnOffsets(
                    level, finalPlacementPos, def.nbt, rotation));
                markPrepared(level);
            }
            List<BlockPos> collected = new ArrayList<>();
            List<SchematicBlock> blocks = TerrainMatchedPlacer.prepareTerrainMatchedBlocks(
                level, finalPlacementPos, def.nbt, rotation, progress.getColumnOffsets(),
                def.obstacleBlocks, collected);
            obstaclePositions = collected;
            if (resumed) {
                blocks = blocks.stream()
                    .filter(b -> !level.getBlockState(finalPlacementPos.offset(b.localPos())).equals(b.state()))
                    .toList();
            }
            return buildStepList(blocks, template);
        }

        // Determine the jigsaw's local Y so the surface/underground split is always correct.
        // For legacy buildings the jigsaw is at localY=0; for mines it sits higher (e.g. localY=7).
        int jigsawLocalY = TerrainCarver.readJigsawFloorY(template);

        // Read full block list and marker positions. Surface and underground markers are both used
        // for stand discovery.
        SchematicReader.SchematicReadResult readResult = SchematicReader.readSortedBlocks(template, rotation);
        pendingMarkerPositions = readResult.markerPositions().stream()
            .map(finalPlacementPos::offset).toList();

        if (resumed) {
            // Resume: underground blocks were placed at initial build time; only remaining surface blocks needed.
            List<SchematicBlock> surfaceRemaining = SchematicPlacer
                .computeRemainingBlocks(level, finalPlacementPos, def.nbt, rotation).stream()
                .filter(b -> b.localPos().getY() >= jigsawLocalY)
                .toList();
            return buildStepList(surfaceRemaining, template);
        }

        TerrainCarver.prePlace(level, finalPlacementPos, template, rotation, jigsawLocalY);
        TerrainCarver.postPlace(level, finalPlacementPos, template, rotation, def.undergroundFoundation, jigsawLocalY);
        TerrainCarver.placeUnderground(level, finalPlacementPos, template, rotation, def.undergroundFoundation, jigsawLocalY);
        markPrepared(level);

        List<SchematicBlock> surfaceBlocks = readResult.blocks().stream()
            .filter(b -> b.localPos().getY() >= jigsawLocalY)
            .toList();
        return buildStepList(surfaceBlocks, template);
    }

    // Converts a raw SchematicBlock list into the unified ordered PlacementStep list:
    //   1. Normal BlockSteps (Y-sorted snake, order preserved from SchematicReader) -- doors included
    //   2. Deferred BlockSteps (waterlogged=0, water=1, lily pads=2)
    //   3. EntitySteps (last, placed one-by-one by the NPC after all blocks are done)
    private List<PlacementStep> buildStepList(List<SchematicBlock> rawBlocks, StructureTemplate template) {
        List<BlockStep> normal = new ArrayList<>(rawBlocks.size());
        List<BlockStep> deferred = new ArrayList<>();

        for (SchematicBlock b : rawBlocks) {
            BlockStep step = new BlockStep(finalPlacementPos.offset(b.localPos()), b.state(), b.nbt());
            if (SchematicConstants.getDeferredPriority(b.state()).isPresent()) {
                deferred.add(step);
            } else {
                normal.add(step);
            }
        }
        deferred.sort(Comparator.comparingInt(b -> SchematicConstants.getDeferredPriority(b.state()).getAsInt()));

        List<SchematicEntity> entities = SchematicReader.readEntities(template, rotation, finalPlacementPos);

        List<PlacementStep> result = new ArrayList<>(normal.size() + deferred.size() + entities.size());
        result.addAll(normal);
        result.addAll(deferred);
        entities.stream().skip(progress.getSpawnedEntities())
            .forEach(se -> result.add(new EntityStep(se.worldPos(), se.nbt())));
        return result;
    }

    private void markPrepared(ServerLevel level) {
        progress.markPrepared();
        LevelTowns.get(level).markDirty();
    }

    @Override
    public void onEntitySpawned() { progress.addSpawnedEntity(); }

    @Override
    public void onComplete(ServerLevel level, Npc npc) {
        town.getTownInventory().removeStock(constructionCost);
        SchematicPlacer.replaceJigsawInWorld(level, usedConnection.pos());

        List<ConnectionPoint> connections = ConnectorReader.readJigsawPoints(
            level, finalPlacementPos, def.id, rotation, entryConnectorWorldPos, def.terrainMatching);
        BoundingBox bb = def.terrainMatching
            ? SchematicBounds.computeFootprintBoundingBox(level, finalPlacementPos, def.nbt, rotation)
                .orElseGet(() -> new BoundingBox(
                    finalPlacementPos.getX(), finalPlacementPos.getY(), finalPlacementPos.getZ(),
                    finalPlacementPos.getX(), finalPlacementPos.getY(), finalPlacementPos.getZ()))
            : SchematicBounds.computeBoundingBox(level, finalPlacementPos, def.nbt, rotation)
                .orElseGet(() -> new BoundingBox(
                    finalPlacementPos.getX(), finalPlacementPos.getY(), finalPlacementPos.getZ(),
                    finalPlacementPos.getX(), finalPlacementPos.getY(), finalPlacementPos.getZ()));
        PlacedBuilding placed = town.registerBuilding(finalPlacementPos, def.id, connections, bb, rotation, obstaclePositions, usedConnection.pos());
        if (!pendingMarkerPositions.isEmpty()) {
            placed.setBarrierPositions(pendingMarkerPositions);
            placed.discoverStands(level, def);
        }
        if (def.spawnsNpcJob != null) {
            town.incrementTargetNpcCount(def.spawnsNpcJob);
        }
        LevelTowns.get(level).markDirty();

        npc.freeHands();
    }

    @Override
    public boolean isFailed() { return failed; }

    @Override
    public Optional<BoundingBox> getWorkBounds(ServerLevel level) {
        return SchematicBounds.computeBoundingBox(level, finalPlacementPos, def.nbt, rotation);
    }

    @Override
    public void saveTo(CompoundTag tag) {
        // State is persisted in Town.activeBuilds; no NPC NBT serialization needed.
    }
}

package org.dawnoftime.onceuponatown.building.schematic;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.JigsawBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.dawnoftime.onceuponatown.datapack.BuildingDataHandler;
import org.dawnoftime.onceuponatown.town.BuildingDef;
import org.dawnoftime.onceuponatown.town.ConnectionPoint;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class ConnectorReader {

    private static final Map<ResourceLocation, List<JigsawConnector>> CACHE = new HashMap<>();

    private ConnectorReader() {}

    public static void clearCache() {
        CACHE.clear();
    }

    // Reads all jigsaw connectors from a template in local (non-rotated) coordinates.
    // Results are cached per ResourceLocation since templates never change at runtime.
    public static List<JigsawConnector> readConnectors(ServerLevel level, ResourceLocation nbtLocation) {
        List<JigsawConnector> cached = CACHE.get(nbtLocation);
        if (cached != null) return cached;
        Optional<StructureTemplate> template = level.getStructureManager().get(nbtLocation);
        if (template.isEmpty()) return List.of();
        List<JigsawConnector> result = new ArrayList<>();
        for (StructureTemplate.StructureBlockInfo info :
                template.get().filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), Blocks.JIGSAW)) {
            if (info.nbt() == null) continue;
            Direction facing = info.state().getValue(JigsawBlock.ORIENTATION).front();
            String name = info.nbt().getString("name");
            String target = info.nbt().getString("target");
            String pool = info.nbt().getString("pool");
            result.add(new JigsawConnector(info.pos(), facing, name, target, pool));
        }
        CACHE.put(nbtLocation, result);
        return result;
    }

    // Returns every jigsaw of a template placed by world generation or the Village Banner, terminators included:
    // the town factory decides which ones are free by looking at their neighbors. This also recovers free
    // entry connectors on pieces that vanilla placed backwards (exit consumed instead of entry).
    public static List<ConnectionPoint> readJigsawPointsAll(ServerLevel level, BlockPos originPos,
                                                             ResourceLocation nbtLocation, Rotation rotation) {
        Optional<StructureTemplate> template = level.getStructureManager().get(nbtLocation);
        if (template.isEmpty()) return List.of();

        List<ConnectionPoint> points = new ArrayList<>();
        for (StructureTemplate.StructureBlockInfo info :
                template.get().filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), Blocks.JIGSAW)) {
            if (info.nbt() == null) continue;
            BlockPos rotatedRel = StructureTemplate.transform(info.pos(), Mirror.NONE, rotation, BlockPos.ZERO);
            BlockPos worldPos = originPos.offset(rotatedRel);
            Direction rawDir = info.state().getValue(JigsawBlock.ORIENTATION).front();
            Direction rotatedDir = rotation.rotate(rawDir);
            String target = info.nbt().getString("target");
            points.add(new ConnectionPoint(worldPos, rotatedDir, target, 0L, originPos));
        }
        return points;
    }

    // Reads jigsaw blocks from a placed template to extract new ConnectionPoints in world coords.
    // Skips the entry jigsaw (at usedConnectorWorldPos) and terminators (pool = empty or minecraft:empty).
    // terrainMatching: when true, the Y of each connector is corrected by scanning the world surface
    // at the connector XZ -- terrain-matched roads adjust each column independently so the template
    // mathematical Y (originPos.Y + localY) diverges from the actual placement Y on any slope.
    public static List<ConnectionPoint> readJigsawPoints(ServerLevel level, BlockPos originPos,
                                                          String defId, Rotation rotation,
                                                          BlockPos usedConnectorWorldPos,
                                                          boolean terrainMatching) {
        BuildingDef def = BuildingDataHandler.get(defId).orElse(null);
        if (def == null) return List.of();

        Optional<StructureTemplate> template = level.getStructureManager().get(def.nbt);
        if (template.isEmpty()) return List.of();

        List<ConnectionPoint> points = new ArrayList<>();
        for (StructureTemplate.StructureBlockInfo info :
                template.get().filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), Blocks.JIGSAW)) {
            if (info.nbt() == null) continue;

            // Skip terminators: connectors with no pool or the explicit empty pool
            String pool = info.nbt().getString("pool");
            if (pool.isEmpty() || pool.equals("minecraft:empty")) continue;

            BlockPos rotatedRel = StructureTemplate.transform(info.pos(), Mirror.NONE, rotation, BlockPos.ZERO);
            BlockPos worldPos = originPos.offset(rotatedRel);

            // Skip the entry connector that was consumed to attach this building
            if (worldPos.equals(usedConnectorWorldPos)) continue;

            // For terrain-matched structures (roads), originPos.Y is the terrain Y at the attachment
            // point only. Each column was placed at its own terrain Y by placeTerrainMatchedImpl.
            // Scan the world at the connector XZ to recover the actual Y where the block landed.
            if (terrainMatching) {
                int wx = worldPos.getX(), wz = worldPos.getZ();
                int scanStart = level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz) - 1;
                for (int y = scanStart; y >= level.getMinBuildHeight(); y--) {
                    BlockState bs = level.getBlockState(new BlockPos(wx, y, wz));
                    if (!bs.isAir() && !bs.is(SchematicConstants.SCAN_IGNORE)) {
                        worldPos = new BlockPos(wx, y, wz);
                        break;
                    }
                }
            }

            Direction rawDir = info.state().getValue(JigsawBlock.ORIENTATION).front();
            Direction rotatedDir = rotation.rotate(rawDir);
            String target = info.nbt().getString("target");
            points.add(new ConnectionPoint(worldPos, rotatedDir, target, 0L, originPos));
        }
        return points;
    }

    // Reads jigsaw connection points from a specific NBT resource (used for upgrade-level NBTs).
    // Skips terminators; includes all non-terminator jigsaw blocks found in the template.
    public static List<ConnectionPoint> readJigsawPointsFromNbt(ServerLevel level, BlockPos originPos,
                                                                  ResourceLocation nbtLocation, Rotation rotation) {
        Optional<StructureTemplate> template = level.getStructureManager().get(nbtLocation);
        if (template.isEmpty()) return List.of();

        List<ConnectionPoint> points = new ArrayList<>();
        for (StructureTemplate.StructureBlockInfo info :
                template.get().filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), Blocks.JIGSAW)) {
            if (info.nbt() == null) continue;
            String pool = info.nbt().getString("pool");
            if (pool.isEmpty() || pool.equals("minecraft:empty")) continue;

            BlockPos rotatedRel = StructureTemplate.transform(info.pos(), Mirror.NONE, rotation, BlockPos.ZERO);
            BlockPos worldPos = originPos.offset(rotatedRel);
            Direction rawDir = info.state().getValue(JigsawBlock.ORIENTATION).front();
            Direction rotatedDir = rotation.rotate(rawDir);
            String target = info.nbt().getString("target");
            points.add(new ConnectionPoint(worldPos, rotatedDir, target, 0L, originPos));
        }
        return points;
    }

    // Returns the world position of the primary entry jigsaw for NPC navigation.
    // Prefers receiver jigsaws (pool = minecraft:empty) since they mark building entrances,
    // then falls back to any extensor jigsaw. Returns null only for buildings with no jigsaw at all
    // (lone buildings with no network connection -- cannot crash, just walk to worldPos instead).
    public static BlockPos readEntryJigsawPos(ServerLevel level, BlockPos originPos,
                                                         ResourceLocation nbtLocation, Rotation rotation) {
        Optional<StructureTemplate> template = level.getStructureManager().get(nbtLocation);
        if (template.isEmpty()) return null;

        BlockPos receiverPos = null;
        BlockPos extensorPos = null;
        for (StructureTemplate.StructureBlockInfo info :
                template.get().filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), Blocks.JIGSAW)) {
            if (info.nbt() == null) continue;
            BlockPos rotatedRel = StructureTemplate.transform(info.pos(), Mirror.NONE, rotation, BlockPos.ZERO);
            BlockPos worldPos = originPos.offset(rotatedRel);
            String pool = info.nbt().getString("pool");
            boolean isReceiver = pool.isEmpty() || pool.equals("minecraft:empty");
            if (isReceiver && receiverPos == null) receiverPos = worldPos;
            else if (!isReceiver && extensorPos == null) extensorPos = worldPos;
            if (receiverPos != null) break; // receiver found -- highest priority, stop scanning
        }
        return receiverPos != null ? receiverPos : extensorPos;
    }
}

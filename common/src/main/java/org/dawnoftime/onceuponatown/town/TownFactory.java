package org.dawnoftime.onceuponatown.town;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.dawnoftime.onceuponatown.building.schematic.ConnectorReader;
import org.dawnoftime.onceuponatown.datapack.BuildingDataHandler;
import org.dawnoftime.onceuponatown.registry.BlockRegistry;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Founds a town from the pieces of a village, used by world generation and by the Village Banner.
// Everything is read from the NBT templates and never from the world, so it can run while chunks are generating.
public final class TownFactory {

    // One structure piece placed in the world. nbt is null for a piece that is not a single template.
    // entryPos is null when the doorstep has to be resolved later from the template.
    public record Piece(@Nullable ResourceLocation nbt, BlockPos origin, Rotation rotation,
                        BoundingBox bb, @Nullable BlockPos entryPos) {}

    public record FoundedTown(BlockPos anchorPos, BuildingDef starter, Town town) {}

    private TownFactory() {}

    // The first piece is the starter. Returns null when it is not a building holding a town anchor,
    // which means the structure is not a village.
    public static @Nullable FoundedTown create(ServerLevel level, List<Piece> pieces) {
        // Step 1: detect.
        Piece starterPiece = pieces.get(0);
        BuildingDef starter = BuildingDataHandler.getByNbt(starterPiece.nbt()).orElse(null);
        if (starter == null) return null;
        BlockPos anchorPos = findAnchor(level, starterPiece);
        if (anchorPos == null) return null;

        // Step 2: map. All connectors are collected first, to know which ones a neighbor already uses.
        List<List<ConnectionPoint>> connectors = new ArrayList<>();
        Set<BlockPos> jigsawPositions = new HashSet<>();
        for (Piece piece : pieces) {
            List<ConnectionPoint> points = BuildingDataHandler.getByNbt(starter.namespace, piece.nbt()).isPresent()
                ? ConnectorReader.readJigsawPointsAll(level, piece.origin(), piece.nbt(), piece.rotation())
                : List.of();
            connectors.add(points);
            points.forEach(point -> jigsawPositions.add(point.pos()));
        }

        Town town = new Town();
        // One entry per piece, null for a decoration.
        List<PlacedBuilding> placed = new ArrayList<>();
        for (int i = 0; i < pieces.size(); i++) {
            Piece piece = pieces.get(i);
            BuildingDef def = BuildingDataHandler.getByNbt(starter.namespace, piece.nbt()).orElse(null);
            if (def == null) {
                // Decoration: not managed by the town, but nothing may be built over it.
                town.addBlockedZone(piece.bb());
                placed.add(null);
                continue;
            }
            // A connector is free when no other jigsaw sits one block ahead of it.
            List<ConnectionPoint> free = connectors.get(i).stream()
                .filter(point -> !jigsawPositions.contains(point.pos().relative(point.direction())))
                .toList();
            placed.add(town.registerBuilding(piece.origin(), def.id, free, piece.bb(), piece.rotation(), List.of(), piece.entryPos()));
        }

        // A generated building closed the connectors facing one of its jigsaws: they come back if it is demolished.
        for (int i = 0; i < pieces.size(); i++) {
            if (placed.get(i) == null) continue;
            for (int k = 0; k < pieces.size(); k++) {
                if (k == i) continue;
                for (ConnectionPoint point : connectors.get(k)) {
                    if (facesAny(point, connectors.get(i))) town.closeConnection(placed.get(i), point);
                }
            }
        }

        // Step 3: found. The starter gives the culture, its era 0 file the orientation and the limits.
        town.initFromEraDef(starter.namespace);
        for (ItemCost cost : starter.initialStock) town.addStock(cost.item(), cost.amount());
        return new FoundedTown(anchorPos, starter, town);
    }

    // Only XZ is compared: terrain matched roads follow the ground, so template heights may not line up.
    private static boolean facesAny(ConnectionPoint point, List<ConnectionPoint> jigsaws) {
        if (!point.direction().getAxis().isHorizontal()) return false;
        BlockPos ahead = point.pos().relative(point.direction());
        return jigsaws.stream().anyMatch(j -> j.pos().getX() == ahead.getX() && j.pos().getZ() == ahead.getZ());
    }

    private static @Nullable BlockPos findAnchor(ServerLevel level, Piece piece) {
        StructureTemplate template = level.getStructureManager().get(piece.nbt()).orElseThrow();
        for (StructureTemplate.StructureBlockInfo info :
                template.filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), BlockRegistry.TOWN_ANCHOR)) {
            return piece.origin().offset(
                StructureTemplate.transform(info.pos(), Mirror.NONE, piece.rotation(), BlockPos.ZERO));
        }
        return null;
    }
}

package org.dawnoftime.onceuponatown.mixin;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import org.dawnoftime.onceuponatown.town.LevelTowns;
import org.dawnoftime.onceuponatown.town.TownFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

@Mixin(StructureStart.class)
public class ChunkGeneratorMixin {

    @Inject(
        method = "placeInChunk",
        at = @At("RETURN")
    )
    private void onStructurePlaced(WorldGenLevel level, StructureManager manager,
                                    ChunkGenerator generator, RandomSource random,
                                    BoundingBox chunkBB, ChunkPos chunkPos, CallbackInfo ci) {
        StructureStart self = (StructureStart)(Object)this;
        // Called once per chunk touched by the structure: only the start chunk founds the town.
        if (!chunkPos.equals(self.getChunkPos())) return;

        List<TownFactory.Piece> pieces = new ArrayList<>();
        for (StructurePiece piece : self.getPieces()) {
            if (!(piece instanceof PoolElementStructurePiece poolPiece)) continue;
            ResourceLocation nbt = poolPiece.getElement() instanceof SinglePoolElement element
                ? ((SinglePoolElementAccessor) element).ouat$getTemplate().left().orElse(null)
                : null;
            pieces.add(new TownFactory.Piece(nbt, poolPiece.getPosition(), poolPiece.getRotation(),
                poolPiece.getBoundingBox(), null));
        }
        if (pieces.isEmpty()) return;

        ServerLevel serverLevel = level.getLevel();
        TownFactory.FoundedTown founded = TownFactory.create(serverLevel, pieces);
        if (founded == null) return;

        // World generation runs on a worker thread, the town data belongs to the server thread.
        serverLevel.getServer().execute(() ->
            LevelTowns.get(serverLevel).registerTown(founded.anchorPos(), founded.town()));
    }
}

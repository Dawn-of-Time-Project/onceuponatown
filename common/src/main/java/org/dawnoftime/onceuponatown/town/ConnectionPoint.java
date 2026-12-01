package org.dawnoftime.onceuponatown.town;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;

// sourcePos is the world position of the piece that provides the connector.
public record ConnectionPoint(BlockPos pos, Direction direction, String targetName, long insertionOrder,
                              BlockPos sourcePos) {

    public CompoundTag toNbt() {
        CompoundTag tag = new CompoundTag();
        tag.put("Pos", NbtUtils.writeBlockPos(pos));
        tag.putString("Dir", direction.getName());
        tag.putString("Pool", targetName);
        tag.putLong("Order", insertionOrder);
        tag.put("Source", NbtUtils.writeBlockPos(sourcePos));
        return tag;
    }

    public static ConnectionPoint fromNbt(CompoundTag tag) {
        Direction dir = Direction.byName(tag.getString("Dir"));
        return new ConnectionPoint(NbtUtils.readBlockPos(tag.getCompound("Pos")),
            dir != null ? dir : Direction.NORTH, tag.getString("Pool"), tag.getLong("Order"),
            NbtUtils.readBlockPos(tag.getCompound("Source")));
    }
}

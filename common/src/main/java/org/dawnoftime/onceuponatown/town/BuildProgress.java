package org.dawnoftime.onceuponatown.town;

import net.minecraft.nbt.CompoundTag;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

// Part of an active build that a resumed build cannot recompute from the world.
// Shared between the ActiveBuildState saved with the town and the running builder action.
public final class BuildProgress {
    // True once the one-time preparation is done: terrain carving and underground part, or road column offsets.
    private boolean prepared = false;
    // Terrain-matched builds only: Y offset of each template column, keyed by its rotated local XZ.
    private final Map<Long, Integer> columnOffsets = new HashMap<>();
    // Number of template entities already spawned.
    private int spawnedEntities = 0;

    public boolean isPrepared()                  { return prepared; }
    public void markPrepared()                   { prepared = true; }
    public Map<Long, Integer> getColumnOffsets() { return Collections.unmodifiableMap(columnOffsets); }
    public void setColumnOffsets(Map<Long, Integer> offsets) {
        columnOffsets.clear();
        columnOffsets.putAll(offsets);
    }
    public int getSpawnedEntities()              { return spawnedEntities; }
    public void addSpawnedEntity()               { spawnedEntities++; }

    CompoundTag toNbt() {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("Prepared", prepared);
        tag.putInt("SpawnedEntities", spawnedEntities);
        long[] columns = new long[columnOffsets.size()];
        int[] offsets = new int[columnOffsets.size()];
        int i = 0;
        for (Map.Entry<Long, Integer> e : columnOffsets.entrySet()) {
            columns[i] = e.getKey();
            offsets[i] = e.getValue();
            i++;
        }
        tag.putLongArray("Columns", columns);
        tag.putIntArray("ColumnOffsets", offsets);
        return tag;
    }

    static BuildProgress fromNbt(CompoundTag tag) {
        BuildProgress progress = new BuildProgress();
        progress.prepared = tag.getBoolean("Prepared");
        progress.spawnedEntities = tag.getInt("SpawnedEntities");
        long[] columns = tag.getLongArray("Columns");
        int[] offsets = tag.getIntArray("ColumnOffsets");
        for (int i = 0; i < columns.length; i++) progress.columnOffsets.put(columns[i], offsets[i]);
        return progress;
    }
}

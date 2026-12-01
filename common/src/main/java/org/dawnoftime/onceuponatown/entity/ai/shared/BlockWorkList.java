package org.dawnoftime.onceuponatown.entity.ai.shared;

import net.minecraft.core.BlockPos;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;

// Positions an NPC has to work on, each with an optional value (the block to replant, the sapling state...).
// "Take one in reach, else walk to the nearest" is the same for every block job, so it lives here.
public final class BlockWorkList<T> {

    private final Map<BlockPos, T> entries = new LinkedHashMap<>();

    public void add(BlockPos pos, @Nullable T value) { entries.put(pos, value); }

    public void add(BlockPos pos) { entries.put(pos, null); }

    public boolean isEmpty() { return entries.isEmpty(); }

    public void clear() { entries.clear(); }

    public boolean contains(BlockPos pos) { return entries.containsKey(pos); }

    public @Nullable T get(BlockPos pos) { return entries.get(pos); }

    // Removes the position and returns its value.
    public @Nullable T remove(BlockPos pos) { return entries.remove(pos); }

    // First position within reach of the NPC, positions that are no longer valid are dropped on the way.
    public @Nullable BlockPos pickInReach(Npc npc, double reach, Predicate<BlockPos> valid) {
        double reachSq = reach * reach;
        Iterator<BlockPos> it = entries.keySet().iterator();
        while (it.hasNext()) {
            BlockPos pos = it.next();
            if (!valid.test(pos)) { it.remove(); continue; }
            if (distSq(npc, pos) <= reachSq) return pos;
        }
        return null;
    }

    public @Nullable BlockPos nearest(Npc npc) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos pos : entries.keySet()) {
            double d = distSq(npc, pos);
            if (d < bestDist) { bestDist = d; best = pos; }
        }
        return best;
    }

    // Keeps the entries, nearest first.
    public void sortByDistance(Npc npc) {
        ArrayList<Map.Entry<BlockPos, T>> sorted = new ArrayList<>(entries.entrySet());
        sorted.sort((a, b) -> Double.compare(distSq(npc, a.getKey()), distSq(npc, b.getKey())));
        Map<BlockPos, T> copy = new LinkedHashMap<>();
        for (Map.Entry<BlockPos, T> e : sorted) copy.put(e.getKey(), e.getValue());
        entries.clear();
        entries.putAll(copy);
    }

    private static double distSq(Npc npc, BlockPos pos) {
        return npc.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }
}

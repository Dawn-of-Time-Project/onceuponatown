package org.dawnoftime.onceuponatown.progress;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import org.dawnoftime.onceuponatown.town.Town;

import java.util.HashSet;
import java.util.Set;

// Progression of one player in one world, saved in its own file: data/ouat_progress_<uuid>.dat
public class PlayerProgress extends SavedData {

    private static final String DATA_PREFIX = "ouat_progress_";

    private final Set<String> discovered = new HashSet<>();
    private final Set<String> mastered = new HashSet<>();

    public static PlayerProgress get(ServerPlayer player) {
        return player.getServer().overworld().getDataStorage().computeIfAbsent(
            PlayerProgress::fromNbt, PlayerProgress::new, DATA_PREFIX + player.getStringUUID());
    }

    // Called when the player receives the buildings of a village: records what the village shows
    // and adds the whole progression to the packet
    public static void recordVisit(ServerPlayer player, Town town, CompoundTag packet) {
        PlayerProgress progress = get(player);
        progress.add(town.getDiscoverableBuildingIds(), town.getMasteredBuildingIds());
        packet.put("PlayerProgress", progress.save(new CompoundTag()));
    }

    private void add(Set<String> newDiscovered, Set<String> newMastered) {
        boolean changed = discovered.addAll(newDiscovered);
        changed |= mastered.addAll(newMastered);
        if (changed) setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.put("Discovered", toList(discovered));
        tag.put("Mastered", toList(mastered));
        return tag;
    }

    private static PlayerProgress fromNbt(CompoundTag tag) {
        PlayerProgress progress = new PlayerProgress();
        tag.getList("Discovered", Tag.TAG_STRING).forEach(t -> progress.discovered.add(t.getAsString()));
        tag.getList("Mastered", Tag.TAG_STRING).forEach(t -> progress.mastered.add(t.getAsString()));
        return progress;
    }

    private static ListTag toList(Set<String> ids) {
        ListTag list = new ListTag();
        ids.forEach(id -> list.add(StringTag.valueOf(id)));
        return list;
    }
}

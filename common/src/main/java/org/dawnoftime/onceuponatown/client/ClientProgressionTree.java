package org.dawnoftime.onceuponatown.client;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

// Client-side mirror of the progression tree, synced once on player login via S2CBuildingDefsPacket.
public class ClientProgressionTree {

    public record Building(String id, String iconItem, boolean signature) {}

    // parent is the orientation of the step one era earlier, empty for a starting step.
    // townHall is null for every other step.
    public record Step(String culture, int era, String orientation, String parent, String label,
                       Building townHall, List<Building> buildings) {}

    private static final List<Step> STEPS = new ArrayList<>();

    public static void setFromNbt(ListTag list) {
        STEPS.clear();
        for (Tag raw : list) {
            CompoundTag tag = (CompoundTag) raw;
            List<Building> buildings = new ArrayList<>();
            for (Tag rawBuilding : tag.getList("Buildings", Tag.TAG_COMPOUND)) {
                buildings.add(readBuilding((CompoundTag) rawBuilding));
            }
            Building townHall = tag.contains("TownHall") ? readBuilding(tag.getCompound("TownHall")) : null;
            STEPS.add(new Step(tag.getString("Culture"), tag.getInt("Era"), tag.getString("Orientation"),
                tag.getString("Parent"), tag.getString("Label"), townHall, buildings));
        }
    }

    private static Building readBuilding(CompoundTag tag) {
        return new Building(tag.getString("Id"), tag.getString("Icon"), tag.getBoolean("Signature"));
    }

    public static List<Step> of(String culture) {
        return STEPS.stream().filter(step -> step.culture().equals(culture)).toList();
    }
}

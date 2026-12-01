package org.dawnoftime.onceuponatown.datapack;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.dawnoftime.onceuponatown.Ids;
import org.dawnoftime.onceuponatown.town.BuildingDef;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

// Progression tree of every culture, derived from the era files. A step is one era of one orientation.
public final class ProgressionTree {

    // parent is the orientation of the step one era earlier, empty for a starting step.
    // townHallId is empty for every other step.
    private record Step(String culture, int era, String orientation, String parent, String label,
                        String townHallId, List<String> buildingIds) {
        private String parentKey() { return key(era - 1, parent); }
    }

    private ProgressionTree() {}

    public static ListTag toNbt() {
        ListTag list = new ListTag();
        for (Step step : build()) {
            CompoundTag tag = new CompoundTag();
            tag.putString("Culture", step.culture());
            tag.putInt("Era", step.era());
            tag.putString("Orientation", step.orientation());
            tag.putString("Parent", step.parent());
            tag.putString("Label", step.label());
            ListTag buildings = new ListTag();
            for (String id : step.buildingIds()) {
                BuildingDataHandler.get(id).ifPresent(def -> buildings.add(buildingTag(def)));
            }
            tag.put("Buildings", buildings);
            BuildingDataHandler.get(step.townHallId())
                .ifPresent(def -> tag.put("TownHall", buildingTag(def)));
            list.add(tag);
        }
        return list;
    }

    private static CompoundTag buildingTag(BuildingDef def) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Id", def.id);
        tag.putString("Icon", def.iconItem);
        tag.putBoolean("Signature", def.signature);
        return tag;
    }

    private static String key(int era, String orientation) {
        return era + "|" + orientation;
    }

    private static List<Step> build() {
        Map<String, Step> steps = new LinkedHashMap<>();
        for (EraDef start : EraTransitionDataHandler.getEraDefs()) {
            String culture = Ids.culture(start.orientation);
            Set<String> gated = EraTransitionDataHandler.getAllGatedBuildingIds(culture);
            List<String> ids = BuildingDataHandler.getAll(culture).stream()
                // Every building available from the start, the Town Hall having its own box
                .filter(def -> !def.terrainMatching && !"town_center".equals(def.category) && !gated.contains(def.id))
                .map(def -> def.id)
                .sorted(Comparator.<String>comparingInt(id -> BuildingListDataHandler.getIndex(culture, id))
                    .thenComparing(Function.identity()))
                .toList();
            steps.put(key(start.era, start.orientation),
                new Step(culture, start.era, start.orientation, "", start.orientationLabel,
                    start.starterBuildingId, ids));
        }
        // Eras in order, so the parent of a transition always exists before it
        EraTransitionDataHandler.getAll().stream()
            .sorted(Comparator.<EraTransitionDef>comparingInt(t -> t.fromEra).thenComparing(t -> t.id))
            .forEach(t -> {
                List<Step> parents = steps.values().stream()
                    .filter(p -> p.culture().equals(t.namespace) && p.era() == t.fromEra
                        && (t.fromOrientation.isEmpty() || t.fromOrientation.equals(p.orientation())))
                    .toList();
                for (Step parent : parents) {
                    String orientation = t.nextOrientation.isEmpty() ? parent.orientation() : t.nextOrientation;
                    steps.putIfAbsent(key(t.fromEra + 1, orientation), new Step(t.namespace, t.fromEra + 1,
                        orientation, parent.orientation(), t.orientationLabel, "", t.unlockedBuildingIds));
                }
            });
        // The ends of the branches that unlock nothing are not shown
        boolean removed;
        do {
            Set<String> parentKeys = steps.values().stream()
                .filter(s -> !s.parent().isEmpty())
                .map(Step::parentKey)
                .collect(Collectors.toSet());
            removed = steps.values().removeIf(s -> s.buildingIds().isEmpty()
                && !parentKeys.contains(key(s.era(), s.orientation())));
        } while (removed);
        return new ArrayList<>(steps.values());
    }
}

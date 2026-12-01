package org.dawnoftime.onceuponatown.entity.ai.work;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.Shearable;
import net.minecraft.world.phys.AABB;
import org.dawnoftime.onceuponatown.datapack.BreederConfigDataHandler;
import org.dawnoftime.onceuponatown.datapack.BuildingDataHandler;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.town.BuildingDef;
import org.dawnoftime.onceuponatown.town.PlacedBuilding;
import org.dawnoftime.onceuponatown.town.Town;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

// Work exists when a building holds a shearable animal (if the job shears), else breedable animals under the herd cap.
public final class HerderWorkFinder implements WorkFinder {

    @Override
    public @Nullable WorkOrder find(ServerLevel level, Town town, String jobId, Npc npc, Set<Long> takenBuildings) {
        BreederConfigDataHandler.Config cfg = BreederConfigDataHandler.get(jobId);
        if (cfg == null) return null;
        for (PlacedBuilding building : town.getBuildings()) {
            if (building.bb == null || !cfg.workBuildings.contains(building.defId)) continue;
            if (takenBuildings.contains(building.worldPos.asLong())) continue;
            WorkOrder order = scan(level, building, cfg);
            if (order != null) return order;
        }
        return null;
    }

    private static @Nullable WorkOrder scan(ServerLevel level, PlacedBuilding building, BreederConfigDataHandler.Config cfg) {
        AABB aabb = new AABB(
            building.bb.minX(), building.bb.minY(), building.bb.minZ(),
            building.bb.maxX() + 1, building.bb.maxY() + 1, building.bb.maxZ() + 1);

        if (cfg.canShear) {
            List<Animal> shearable = level.getEntitiesOfClass(Animal.class, aabb,
                e -> e.getType() == cfg.entityType && e instanceof Shearable s && s.readyForShearing());
            if (!shearable.isEmpty()) {
                List<UUID> ids = new ArrayList<>();
                for (Animal a : shearable) ids.add(a.getUUID());
                return new WorkOrder.Herd(building, true, ids);
            }
        }

        BuildingDef def = BuildingDataHandler.get(building.defId).orElse(null);
        if (def == null) return null;
        int maxHerds = def.resolveAtLevel(building.getUpgradeLevel()).resolvedMaxHerds();
        if (maxHerds == 0) return null;
        List<Animal> all = level.getEntitiesOfClass(Animal.class, aabb, e -> e.getType() == cfg.entityType);
        if (all.size() >= maxHerds) return null;
        List<UUID> breedable = new ArrayList<>();
        for (Animal a : all) {
            if (a.getAge() == 0 && !a.isInLove() && a.canFallInLove()) breedable.add(a.getUUID());
        }
        return breedable.isEmpty() ? null : new WorkOrder.Herd(building, false, breedable);
    }
}

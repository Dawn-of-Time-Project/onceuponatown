package org.dawnoftime.onceuponatown.tick;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.dawnoftime.onceuponatown.datapack.BuildingDataHandler;
import org.dawnoftime.onceuponatown.entity.ai.AbstractNpcJob;
import org.dawnoftime.onceuponatown.network.NetworkHelper;
import org.dawnoftime.onceuponatown.town.BuildingDef;
import org.dawnoftime.onceuponatown.town.FoodRegistry;
import org.dawnoftime.onceuponatown.town.ItemCost;
import org.dawnoftime.onceuponatown.town.LevelTowns;
import org.dawnoftime.onceuponatown.town.PlacedBuilding;
import org.dawnoftime.onceuponatown.town.Town;
import org.dawnoftime.onceuponatown.town.TownInventory;
import org.dawnoftime.onceuponatown.town.TownLogEntry;
import org.dawnoftime.onceuponatown.town.TownLogEntry.TownLogType;

import org.dawnoftime.onceuponatown.entity.Npc;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class FoodManager {

    // Fires when the day clock crosses a tick listed in feeding_schedule (ticks within a Minecraft day).
    // gameTime is only used for the per-NPC delays, which are durations.
    public static void tick(Town town, ServerLevel level, long gameTime, long anchorKey) {
        dispatchDueMealOrders(town, level, gameTime);
        if (!feedingTimeCrossed(town, level)) return;
        run(town, level, gameTime, anchorKey);
    }

    // Compares the day clock with its value at the previous check, so a feeding time is never missed
    // when the clock jumps forward (/time set, sleeping through the night). A backward jump fires nothing.
    private static boolean feedingTimeCrossed(Town town, ServerLevel level) {
        long now = level.getDayTime();
        long prev = town.getLastFoodClock();
        town.setLastFoodClock(now);
        if (prev < 0 || now <= prev) return false;
        prev = Math.max(prev, now - AbstractNpcJob.DAY_TICKS);
        long dayStart = (now / AbstractNpcJob.DAY_TICKS) * AbstractNpcJob.DAY_TICKS;
        for (long scheduled : FoodRegistry.getFeedingSchedule(town.getCultureNamespace())) {
            for (long t : new long[] { dayStart + scheduled, dayStart - AbstractNpcJob.DAY_TICKS + scheduled }) {
                if (t > prev && t <= now) return true;
            }
        }
        return false;
    }

    // Debug: bypasses the schedule check and runs the meal immediately.
    public static void forceRun(Town town, ServerLevel level, long anchorKey) {
        run(town, level, level.getGameTime(), anchorKey);
    }

    // Mealtime: gives each NPC its own delay. NPCs keep working until their delay falls.
    private static void scheduleMealOrders(Town town, ServerLevel level, long gameTime) {
        for (String jobId : town.getTargetNpcCounts().keySet()) {
            for (UUID id : town.getNpcsByJob(jobId)) {
                if (!(level.getEntity(id) instanceof Npc npc)) continue;
                AbstractNpcJob job = npc.getNpcJob();
                if (job == null) continue;
                town.getMealOrderTimes().put(id, gameTime + job.getMealDelay());
            }
        }
    }

    // Delay fell: tell the NPC to stop and go eat.
    private static void dispatchDueMealOrders(Town town, ServerLevel level, long gameTime) {
        Map<UUID, Long> orders = town.getMealOrderTimes();
        if (orders.isEmpty()) return;
        Iterator<Map.Entry<UUID, Long>> it = orders.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Long> e = it.next();
            if (gameTime < e.getValue()) continue;
            it.remove();
            if (!(level.getEntity(e.getKey()) instanceof Npc npc)) continue;
            AbstractNpcJob job = npc.getNpcJob();
            if (job != null) job.orderMeal();
        }
    }

    private static void run(Town town, ServerLevel level, long gameTime, long anchorKey) {
        scheduleMealOrders(town, level, gameTime);
        TownInventory inv = town.getTownInventory();

        // Resident section: compute demand and drain from resident food pool (strongest FUV first).
        float totalFoodDemandFloat = 0f;
        int totalResidentsCounted = 0;
        for (PlacedBuilding building : town.getBuildings()) {
            BuildingDef def = BuildingDataHandler.get(building.getDefId()).orElse(null);
            if (def == null) continue;
            BuildingDef.ResolvedBuildingStats stats = def.resolveAtLevel(building.getUpgradeLevel());
            int res = stats.resolvedResidents();
            if (res > 0) {
                totalResidentsCounted += res;
                totalFoodDemandFloat += res * FoodRegistry.getUnitsPerResident(town.getCultureNamespace());
            }
        }
        int foodUnitsToDrain = (int) Math.ceil(totalFoodDemandFloat);

        int availableFoodUnits = 0;
        for (Map.Entry<net.minecraft.world.item.Item, Integer> fEntry : FoodRegistry.residentEntriesInOrder(town.getCultureNamespace())) {
            availableFoodUnits += inv.getStock(fEntry.getKey()) * fEntry.getValue();
        }

        int newActiveResidents;
        if (foodUnitsToDrain == 0) {
            newActiveResidents = totalResidentsCounted;
        } else if (availableFoodUnits >= foodUnitsToDrain) {
            newActiveResidents = totalResidentsCounted;
        } else {
            newActiveResidents = (int) Math.floor((float) availableFoodUnits * totalResidentsCounted / totalFoodDemandFloat);
        }
        newActiveResidents = Math.max(0, Math.min(totalResidentsCounted, newActiveResidents));

        int toDrainUnits = Math.min(foodUnitsToDrain, availableFoodUnits);
        if (toDrainUnits > 0) {
            List<ItemCost> drainCosts = new ArrayList<>();
            int remaining = toDrainUnits;
            for (Map.Entry<net.minecraft.world.item.Item, Integer> fEntry : FoodRegistry.residentEntriesInOrder(town.getCultureNamespace())) {
                if (remaining <= 0) break;
                net.minecraft.world.item.Item foodItem = fEntry.getKey();
                int fuv = fEntry.getValue();
                int stock = inv.getStock(foodItem);
                if (stock == 0) continue;
                int unitsFromThis = stock * fuv;
                if (unitsFromThis >= remaining) {
                    drainCosts.add(new ItemCost(foodItem, (int) Math.ceil((double) remaining / fuv)));
                    remaining = 0;
                } else {
                    drainCosts.add(new ItemCost(foodItem, stock));
                    remaining -= unitsFromThis;
                }
            }
            if (!drainCosts.isEmpty()) inv.removeStock(drainCosts);
        }

        int prevActive = town.getActiveResidents();
        town.setActiveResidents(newActiveResidents);

        // Herd section: independent pool from herd food list (strongest FUV first).
        // availableHerdFoodUnits is computed before any herd drains; buildings compete sequentially.
        int availableHerdFoodUnits = 0;
        for (Map.Entry<net.minecraft.world.item.Item, Integer> fEntry : FoodRegistry.herdEntriesInOrder(town.getCultureNamespace())) {
            availableHerdFoodUnits += inv.getStock(fEntry.getKey()) * fEntry.getValue();
        }
        int totalHerdDrained = 0;
        boolean herdChanged = false;
        for (PlacedBuilding building : town.getBuildings()) {
            BuildingDef def = BuildingDataHandler.get(building.getDefId()).orElse(null);
            if (def == null) continue;
            BuildingDef.ResolvedBuildingStats stats = def.resolveAtLevel(building.getUpgradeLevel());
            int effectiveAnimals = stats.resolvedMaxHerds() > 0 ? stats.resolvedMaxHerds() : stats.resolvedHerd();
            if (effectiveAnimals <= 0) continue;
            boolean wasFed = building.isHerdFed();
            int demand = (int) Math.ceil(effectiveAnimals * FoodRegistry.getUnitsPerAnimal(town.getCultureNamespace()));
            if (demand == 0) {
                building.setHerdFed(true);
            } else if (availableHerdFoodUnits >= demand) {
                List<ItemCost> herdDrain = new ArrayList<>();
                int herdRemaining = demand;
                for (Map.Entry<net.minecraft.world.item.Item, Integer> fEntry : FoodRegistry.herdEntriesInOrder(town.getCultureNamespace())) {
                    if (herdRemaining <= 0) break;
                    net.minecraft.world.item.Item foodItem = fEntry.getKey();
                    int fuv = fEntry.getValue();
                    int stock = inv.getStock(foodItem);
                    if (stock == 0) continue;
                    int unitsFromThis = stock * fuv;
                    if (unitsFromThis >= herdRemaining) {
                        herdDrain.add(new ItemCost(foodItem, (int) Math.ceil((double) herdRemaining / fuv)));
                        herdRemaining = 0;
                    } else {
                        herdDrain.add(new ItemCost(foodItem, stock));
                        herdRemaining -= unitsFromThis;
                    }
                }
                if (!herdDrain.isEmpty()) inv.removeStock(herdDrain);
                availableHerdFoodUnits -= demand;
                totalHerdDrained += demand;
                building.setHerdFed(true);
            } else {
                building.setHerdFed(false);
            }
            if (building.isHerdFed() != wasFed) herdChanged = true;
        }

        int totalConsumed = toDrainUnits + totalHerdDrained;
        if (totalConsumed > 0) {
            BlockPos anchorPos = BlockPos.of(anchorKey);
            TownLogEntry foodLog = new TownLogEntry(TownLogType.FOOD_CONSUMED, String.valueOf(totalConsumed), level.getGameTime());
            town.addLogEntry(foodLog);
            NetworkHelper.pushLogEntryToWatchers(level, town, anchorPos, foodLog);
        }

        LevelTowns.get(level).markDirty();

        // Push citizen update when active residents or any herd fed status changed.
        if (newActiveResidents != prevActive || herdChanged) {
            BlockPos anchorPos = BlockPos.of(anchorKey);
            NetworkHelper.pushCitizenUpdateToWatchers(level, town, anchorPos);
        }
    }
}

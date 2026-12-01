package org.dawnoftime.onceuponatown.entity.ai.shared;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.dawnoftime.onceuponatown.datapack.BuildingDataHandler;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.town.FoodRegistry;
import org.dawnoftime.onceuponatown.town.PlacedBuilding;
import org.dawnoftime.onceuponatown.town.Town;

import java.util.Map;

// Everything about a meal for one NPC: destination, walk, animation clock, sound, particles.
// The NPC executes orders: the system calls begin(), then tick() until it returns true (meal over).
// The server owns the animation phase and syncs it through Npc; the client only reads it.
public class NpcMeal {

    public static final double ARRIVAL_RADIUS = 2.0;

    // Animation values shared by server (sound, particles) and client (head pose).
    public static final int CYCLE_TICKS = 200;
    public static final int CYCLES = 3;
    public static final int TOTAL_TICKS = CYCLE_TICKS * CYCLES;
    public static final int ACTIVE_START = 10;
    public static final int ACTIVE_END = 60;
    public static final int BITE_INTERVAL = 12;
    public static final int PARTICLE_INTERVAL = 3;

    public static boolean isActivePhase(int phase) {
        return phase >= ACTIVE_START && phase < ACTIVE_END;
    }

    private final Npc npc;
    private NavOrder goTo = null;
    private int elapsed = 0;
    // Building chosen as meal spot, null when the destination is not one.
    private BlockPos spotBuildingPos = null;

    public boolean isAt(BlockPos buildingPos) { return buildingPos.equals(spotBuildingPos); }

    public NpcMeal(Npc npc) {
        this.npc = npc;
    }

    // Starts the walk. destinationOverride (e.g. builder worksite entrance) replaces the nearest meal spot.
    public void begin(Town town, double walkSpeed, BlockPos destinationOverride) {
        elapsed = 0;
        spotBuildingPos = null;
        BlockPos spot = destinationOverride != null ? destinationOverride : findNearestSpot(town);
        goTo = spot != null ? NavOrder.tolerance(npc, spot, walkSpeed, ARRIVAL_RADIUS, "meal_spot") : null;
    }

    // Returns true once the meal is over and the NPC must go back to work.
    public boolean tick(Town town) {
        if (!npc.isEating()) {
            if (goTo != null) {
                NavOrder.State s = goTo.tick();
                if (s == NavOrder.State.PENDING) return false;
                // Blocked for good: the NPC eats where it stands, the meal must not be skipped.
                if (s == NavOrder.State.BLOCKED) goTo.logGiveUp();
            }
            goTo = null;
            startEating(town);
            return false;
        }

        elapsed++;
        int phase = elapsed % CYCLE_TICKS;
        npc.setEatPhase(phase);
        if (isActivePhase(phase)) {
            if ((phase - ACTIVE_START) % BITE_INTERVAL == 0) {
                npc.playSound(SoundEvents.GENERIC_EAT, 0.5f, 0.9f + npc.getRandom().nextFloat() * 0.2f);
            }
            if (phase % PARTICLE_INTERVAL == 0) {
                ItemStack held = npc.getMainHandItem();
                if (!held.isEmpty()) npc.triggerEatParticles(held);
            }
        }
        return elapsed >= TOTAL_TICKS;
    }

    public void reset() {
        if (goTo != null) npc.cancelNavOrder();
        goTo = null;
        elapsed = 0;
        spotBuildingPos = null;
        npc.setEating(false);
    }

    private void startEating(Town town) {
        npc.getNavigation().stop();
        Item food = selectFood(town);
        if (food != null) npc.holdInMainHand(new ItemStack(food));
        elapsed = 0;
        npc.setEatPhase(0);
        npc.setEating(true);
    }

    private static Item selectFood(Town town) {
        for (Map.Entry<Item, Integer> entry : FoodRegistry.residentEntriesInOrder(town.getCultureNamespace())) {
            if (town.getTownInventory().getStock(entry.getKey()) > 0) return entry.getKey();
        }
        return null;
    }

    private BlockPos findNearestSpot(Town town) {
        if (!(npc.level() instanceof ServerLevel level)) return null;
        PlacedBuilding best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (PlacedBuilding b : town.getBuildings()) {
            if (!BuildingDataHandler.get(b.defId).map(def -> def.mealSpot).orElse(false)) continue;
            double d = npc.blockPosition().distSqr(b.worldPos);
            if (d < bestDistSq) { bestDistSq = d; best = b; }
        }
        if (best == null) return null;
        spotBuildingPos = best.worldPos;
        return BuildingEntryNav.resolveEntryPos(level, best);
    }
}

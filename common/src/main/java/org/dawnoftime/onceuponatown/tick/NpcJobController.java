package org.dawnoftime.onceuponatown.tick;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.entity.ai.AbstractNpcJob;
import org.dawnoftime.onceuponatown.entity.ai.AbstractNpcJob.NpcBaseState;
import org.dawnoftime.onceuponatown.entity.ai.ActivityDef;
import org.dawnoftime.onceuponatown.entity.ai.NpcJobRegistry;
import org.dawnoftime.onceuponatown.entity.ai.builder.BuilderJob;
import org.dawnoftime.onceuponatown.entity.ai.shared.ActivityInstance;
import org.dawnoftime.onceuponatown.entity.ai.work.WorkFinder;
import org.dawnoftime.onceuponatown.entity.ai.work.WorkOrder;
import org.dawnoftime.onceuponatown.town.PlacedBuilding;
import org.dawnoftime.onceuponatown.town.Town;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

// The single controller of every NPC job: the controller decides, the villager executes.
// Main work first, else a secondary activity, else wander. A finder (entity/ai/work) builds the complete order.
public final class NpcJobController {

    private static final int SCAN_INTERVAL_TICKS = 200;
    // A change of the town (construction queue, finished construction) gets an extra pass at the next full second.
    private static final int CHANGE_INTERVAL_TICKS = 20;

    private NpcJobController() {}

    // "I am free" from one villager: bed inside its sleep window, else main work, else an activity, else wander.
    public static void onVillagerFree(AbstractNpcJob job, @Nullable Town town, ServerLevel level) {
        if (town == null) { job.enterWander(); return; }
        if (SleepManager.sendToBedIfDue(job, town, level)) return;

        if (job instanceof BuilderJob builder) {
            if (builder.tryAssignFromQueue(level, town)) return;
        } else {
            WorkFinder finder = NpcJobRegistry.finderOf(job.getJobId());
            if (finder != null) {
                WorkOrder order = finder.find(level, town, job.getJobId(), job.getNpc(),
                    takenBuildings(town, level, job.getJobId(), job));
                if (order != null) {
                    job.receiveOrder(order, level, town);
                    return;
                }
            }
        }

        if (!startActivity(job, town, level)) job.enterWander();
    }

    // Every 200 ticks and after a change of the town, per job id: main work for the free villagers, then
    // activities for the ones still wandering.
    public static void tick(Town town, ServerLevel level, long gameTime, long anchorKey) {
        if (gameTime % CHANGE_INTERVAL_TICKS != 0) return;
        // Read on every second, so a periodic pass also absorbs a pending change.
        boolean changed = town.consumeWorkChanged();
        if (!changed && gameTime % SCAN_INTERVAL_TICKS != 0) return;

        // Always run resume on a pass to catch builders loaded from a save.
        BuildWorkManager.tryResume(town, level, BlockPos.of(anchorKey), gameTime);

        for (String jobId : NpcJobRegistry.allIds()) runPass(town, level, jobId);
    }

    private static void runPass(Town town, ServerLevel level, String jobId) {
        List<AbstractNpcJob> wander = new ArrayList<>();
        List<AbstractNpcJob> secondary = new ArrayList<>();
        Set<Long> taken = new HashSet<>();
        for (UUID id : town.getNpcsByJob(jobId)) {
            AbstractNpcJob job = jobOf(level, id);
            if (job == null) continue;
            switch (job.getBaseState()) {
                case WANDER -> wander.add(job);
                case SECONDARY -> secondary.add(job);
                case MAIN -> {
                    long building = job.getAssignedBuildingId();
                    if (building != -1L) taken.add(building);
                }
                default -> {}
            }
        }
        // No villager can take main work or an activity.
        if (wander.isEmpty() && secondary.isEmpty()) return;

        // Main work goes to a wandering villager first, then to one in an activity.
        List<AbstractNpcJob> free = new ArrayList<>(wander);
        free.addAll(secondary);
        WorkFinder finder = NpcJobRegistry.finderOf(jobId);
        for (AbstractNpcJob job : free) {
            if (job instanceof BuilderJob builder) {
                // Each free builder takes its own queue entry.
                if (builder.tryAssignFromQueue(level, town)) wander.remove(job);
                continue;
            }
            if (finder == null) break;
            WorkOrder order = finder.find(level, town, jobId, job.getNpc(), taken);
            if (order == null) break;
            job.receiveOrder(order, level, town);
            taken.add(order.building().worldPos.asLong());
            wander.remove(job);
        }

        // Villagers still wandering get an activity, tried one by one until one starts.
        for (AbstractNpcJob job : wander) {
            if (job.getBaseState() == NpcBaseState.WANDER) startActivity(job, town, level);
        }
    }

    // Buildings worked by another villager of the job.
    private static Set<Long> takenBuildings(Town town, ServerLevel level, String jobId, AbstractNpcJob except) {
        Set<Long> taken = new HashSet<>();
        for (UUID id : town.getNpcsByJob(jobId)) {
            AbstractNpcJob job = jobOf(level, id);
            if (job == null || job == except || job.getBaseState() != NpcBaseState.MAIN) continue;
            long building = job.getAssignedBuildingId();
            if (building != -1L) taken.add(building);
        }
        return taken;
    }

    private static @Nullable AbstractNpcJob jobOf(ServerLevel level, UUID id) {
        Entity e = level.getEntity(id);
        return e instanceof Npc npc ? npc.getNpcJob() : null;
    }

    private static boolean startActivity(AbstractNpcJob job, Town town, ServerLevel level) {
        for (ActivityInstance c : collectSecondaryBuildings(town, job.getSecondaryActivities())) {
            job.receiveSecondaryAssignment(c.def, c.targetBuilding, level, town);
            if (job.getBaseState() == NpcBaseState.SECONDARY) return true;
        }
        return false;
    }

    private static List<ActivityInstance> collectSecondaryBuildings(Town town, List<ActivityDef> activities) {
        List<ActivityInstance> result = new ArrayList<>();
        for (PlacedBuilding building : town.getBuildings()) {
            if (building.bb == null) continue;
            for (ActivityDef def : activities) {
                if (!def.requiredBuilding().equals(building.defId)) continue;
                result.add(new ActivityInstance(def, building, null));
            }
        }
        // Random order so the early exit rotates between the available activities.
        Collections.shuffle(result);
        return result;
    }
}

package org.dawnoftime.onceuponatown.tick;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.entity.ai.AbstractNpcJob;
import org.dawnoftime.onceuponatown.entity.ai.AbstractNpcJob.NpcBaseState;
import org.dawnoftime.onceuponatown.entity.ai.shared.BuildingEntryNav;
import org.dawnoftime.onceuponatown.entity.ai.shared.NpcSleep;
import org.dawnoftime.onceuponatown.entity.ai.shared.SleepConfig;
import org.dawnoftime.onceuponatown.entity.ai.shared.SleepSpot;
import org.dawnoftime.onceuponatown.town.PlacedBuilding;
import org.dawnoftime.onceuponatown.town.Town;

import java.util.Map;
import java.util.UUID;

// Decides who sleeps. Called once per second per town: for each loaded NPC it compares the wanted
// state (inside its own sleep window or not) with the real state, and gives an order on any difference.
// The same check covers normal bedtime, /time set, reloads and NPCs that were in unloaded chunks.
public class SleepManager {

    public static void tick(Town town, ServerLevel level) {
        Map<UUID, BlockPos> claims = town.getBedClaims();

        for (String jobId : town.getTargetNpcCounts().keySet()) {
            for (UUID id : town.getNpcsByJob(jobId)) {
                if (!(level.getEntity(id) instanceof Npc npc)) continue;
                AbstractNpcJob job = npc.getNpcJob();
                if (job == null) continue;
                SleepConfig cfg = job.getSleepConfig();
                if (cfg == null) continue;

                NpcBaseState state = job.getBaseState();

                if (shouldSleep(level, job, cfg)) {
                    if (state == NpcBaseState.SLEEPING || state == NpcBaseState.EATING) continue;
                    sendToBed(level, town, job, cfg);
                } else if (state == NpcBaseState.SLEEPING || npc.isSleeping()) {
                    claims.remove(id);
                    job.orderWake(level, town);
                }
            }
        }
    }

    // For a villager that is free: inside its sleep window it gets its bed order at once instead of new work.
    public static boolean sendToBedIfDue(AbstractNpcJob job, Town town, ServerLevel level) {
        SleepConfig cfg = job.getSleepConfig();
        if (cfg == null || !shouldSleep(level, job, cfg)) return false;
        sendToBed(level, town, job, cfg);
        return true;
    }

    private static boolean shouldSleep(ServerLevel level, AbstractNpcJob job, SleepConfig cfg) {
        long dayTime = level.getDayTime() % AbstractNpcJob.DAY_TICKS;
        return cfg.getBedtime() >= 0 && isSleepTime(dayTime, cfg, job.getSleepDelay(), job.getWakeDelay());
    }

    private static void sendToBed(ServerLevel level, Town town, AbstractNpcJob job, SleepConfig cfg) {
        Npc npc = job.getNpc();
        UUID id = npc.getUUID();
        BlockPos inBed = npc.getSleepingPos().orElse(null);
        SleepSpot spot = inBed != null ? SleepSpot.inBed(inBed) : findSpot(level, town, id, cfg);
        if (spot != null) town.getBedClaims().put(id, spot.bed());
        job.orderSleep(spot, cfg.getWalkSpeed());
    }

    // Handles midnight wrap-around: e.g. bedtime=13000 wakeup=1000 spans past midnight.
    private static boolean isSleepTime(long dayTime, SleepConfig cfg, int sleepDelay, int wakeDelay) {
        int sleep = cfg.getBedtime() + sleepDelay;
        int wake = cfg.getWakeupTime() + wakeDelay;
        if (sleep > wake) return dayTime >= sleep || dayTime < wake;
        return dayTime >= sleep && dayTime < wake;
    }

    // Resolved once per night per NPC. Rest buildings are tried in the JSON order,
    // the first free bed with a reachable standing position wins.
    private static SleepSpot findSpot(ServerLevel level, Town town, UUID self, SleepConfig cfg) {
        for (String defId : cfg.getRestBuildings()) {
            for (PlacedBuilding building : town.getBuildings()) {
                if (!defId.equals(building.defId) || building.bb == null) continue;
                if (!level.hasChunksAt(building.bb.minX(), building.bb.minZ(), building.bb.maxX(), building.bb.maxZ())) continue;
                for (BlockPos head : NpcSleep.findBeds(level, building.bb)) {
                    if (isClaimed(level, town, head, self)) continue;
                    BlockPos stand = NpcSleep.findStandingPos(level, head);
                    if (stand == null) continue;
                    return new SleepSpot(head, stand, BuildingEntryNav.resolveEntryPos(level, building));
                }
            }
        }
        return null;
    }

    // A claim only counts while its owner is loaded, so claims of removed or unloaded NPCs never block a bed.
    private static boolean isClaimed(ServerLevel level, Town town, BlockPos head, UUID self) {
        for (Map.Entry<UUID, BlockPos> e : town.getBedClaims().entrySet()) {
            if (e.getKey().equals(self) || !e.getValue().equals(head)) continue;
            if (level.getEntity(e.getKey()) != null) return true;
        }
        return false;
    }
}

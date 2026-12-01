package org.dawnoftime.onceuponatown.entity.ai.herder;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.AABB;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.entity.ai.AbstractNpcJob;
import org.dawnoftime.onceuponatown.entity.ai.ActivityDef;
import org.dawnoftime.onceuponatown.entity.ai.shared.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.dawnoftime.onceuponatown.entity.ai.work.WorkOrder;
import org.dawnoftime.onceuponatown.town.PlacedBuilding;
import org.dawnoftime.onceuponatown.town.Town;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public abstract class AbstractHerderJob<C extends SleepConfig & WorkConfig & HerderConfig>
        extends AbstractNpcJob {

    private static final Logger LOGGER = LoggerFactory.getLogger(AbstractHerderJob.class);
    private static final int APPROACH_TIMEOUT_TICKS = 1200;
    private static final double ANIMAL_RETARGET_DIST_SQ = 4.0;

    protected enum WorkState { ENTERING_BUILDING, APPROACHING_ANIMAL, PERFORMING_ACTION }

    protected WorkState workState = WorkState.ENTERING_BUILDING;

    protected List<UUID> animalWorkList = new ArrayList<>();
    protected int animalCursor = 0;
    protected int actionDelayCounter = 0;
    private int actionDelayTarget = 0;
    protected UUID currentAnimalId = null;
    private PlacedBuilding currentBuilding = null;
    private EntryThenTargetNav entryNav = null;
    private NavOrder animalNav = null;
    private int approachTicks = 0;

    protected AbstractHerderJob(Npc npc) {
        super(npc);
    }

    protected abstract C getConfig();

    // Called when an order arrives, before the walk starts: the job reads the mode and takes its tool.
    protected abstract void onHerdOrder(WorkOrder.Herd order, C cfg);

    protected abstract boolean isAnimalReady(@Nullable Entity entity);

    protected abstract void performOnAnimal(Entity animal, C cfg, ServerLevel level);

    protected abstract int getActionDelay(C cfg);

    protected static AABB buildingAabb(PlacedBuilding building) {
        return new AABB(
            building.bb.minX(), building.bb.minY(), building.bb.minZ(),
            building.bb.maxX() + 1, building.bb.maxY() + 1, building.bb.maxZ() + 1
        );
    }

    @Override
    protected void onEnterSleep() {
        assignedBuilding = null;
    }

    @Override
    protected void onEnterEating(Town town) {
        assignedBuilding = null;
    }

    @Override
    protected void onResetWork() {
        animalWorkList.clear();
        animalCursor = 0;
        actionDelayTarget = 0;
        currentAnimalId = null;
        currentBuilding = null;
        entryNav = null;
        animalNav = null;
    }

    @Override
    protected void startOrder(WorkOrder order, ServerLevel level, Town town) {
        WorkOrder.Herd herd = (WorkOrder.Herd) order;
        C cfg = getConfig();
        onHerdOrder(herd, cfg);
        animalWorkList = new ArrayList<>(herd.animals());
        animalCursor = 0;
        currentBuilding = herd.building();
        entryNav = new EntryThenTargetNav(
            NavOrder.exact(npc, BuildingEntryNav.resolveEntryPos(level, herd.building()), cfg.getWalkSpeed(), "herder_building_entry"),
            () -> null);
        workState = WorkState.ENTERING_BUILDING;
    }

    @Override
    protected SleepConfig tickConfig() { return getConfig(); }

    @Override
    @SuppressWarnings("unchecked")
    protected void tickMain(ServerLevel level, Town town, SleepConfig sleepCfg) {
        C cfg = (C) sleepCfg;
        switch (workState) {
            case ENTERING_BUILDING  -> tickEnteringBuilding(level, town, cfg);
            case APPROACHING_ANIMAL -> tickApproachingAnimal(level, town, cfg);
            case PERFORMING_ACTION  -> tickPerformingAction(level, town, cfg);
        }
    }

    private void tickEnteringBuilding(ServerLevel level, Town town, C cfg) {
        EntryThenTargetNav.State s = entryNav.tick();
        if (s == EntryThenTargetNav.State.PENDING) return;
        if (s == EntryThenTargetNav.State.BLOCKED) {
            onMainWorkComplete(level, town);
            return;
        }
        entryNav = null;
        currentBuilding = null;
        startNextAnimal(level, town, cfg);
    }

    protected void startNextAnimal(ServerLevel level, Town town, C cfg) {
        while (animalCursor < animalWorkList.size()) {
            UUID id = animalWorkList.get(animalCursor);
            Entity entity = level.getEntity(id);
            if (isAnimalReady(entity)) {
                currentAnimalId = id;
                BlockPos animalBlock = BlockPos.containing(entity.getX(), entity.getY(), entity.getZ());
                animalNav = NavOrder.chase(npc, animalBlock, cfg.getWalkSpeed(), cfg.getWorkReach(), "herder_animal");
                approachTicks = 0;
                workState = WorkState.APPROACHING_ANIMAL;
                return;
            }
            animalCursor++;
        }
        npc.freeHands();
        onMainWorkComplete(level, town);
    }

    @Override
    protected void clearMainWork() {
        animalWorkList.clear();
        animalCursor = 0;
        currentAnimalId = null;
        currentBuilding = null;
        entryNav = null;
        animalNav = null;
    }

    private void tickApproachingAnimal(ServerLevel level, Town town, C cfg) {
        Entity entity = level.getEntity(currentAnimalId);
        if (!isAnimalReady(entity)) {
            animalCursor++;
            startNextAnimal(level, town, cfg);
            return;
        }
        npc.getLookControl().setLookAt(entity.getX(), entity.getEyeY(), entity.getZ(), 10f, 10f);

        double r = cfg.getWorkReach();
        if (npc.distanceToSqr(entity.position()) <= r * r) {
            npc.cancelNavOrder();
            npc.getNavigation().stop();
            animalNav = null;
            actionDelayCounter = 0;
            actionDelayTarget = getActionDelay(cfg);
            workState = WorkState.PERFORMING_ACTION;
            return;
        }

        // An animal that cannot be reached in time is skipped.
        if (++approachTicks > APPROACH_TIMEOUT_TICKS) {
            LOGGER.warn("[OUAT-NAV] Animal skipped, unreachable: npc={} animal={}", npc.getUUID(), currentAnimalId);
            skipCurrentAnimal(level, town, cfg);
            return;
        }

        BlockPos animalPos = BlockPos.containing(entity.getX(), entity.getY(), entity.getZ());
        if (animalNav == null) {
            animalNav = NavOrder.chase(npc, animalPos, cfg.getWalkSpeed(), r, "herder_animal");
        } else if (animalPos.distSqr(animalNav.target()) > ANIMAL_RETARGET_DIST_SQ) {
            // Moving target: order again toward the new position.
            animalNav.retarget(animalPos);
        }

        // Arrival is also detected by the distance check at the top of this method, a blocked answer is
        // retried by the order itself toward the animal's current block.
        animalNav.tick();
    }

    private void skipCurrentAnimal(ServerLevel level, Town town, C cfg) {
        npc.cancelNavOrder();
        animalNav = null;
        animalCursor++;
        startNextAnimal(level, town, cfg);
    }

    private void tickPerformingAction(ServerLevel level, Town town, C cfg) {
        Entity entity = level.getEntity(currentAnimalId);
        if (entity != null) {
            npc.getLookControl().setLookAt(entity.getX(), entity.getEyeY(), entity.getZ(), 10f, 10f);
        }
        actionDelayCounter++;
        if (actionDelayCounter < actionDelayTarget) return;
        actionDelayCounter = 0;
        if (isAnimalReady(entity)) {
            performOnAnimal(entity, cfg, level);
        }
        animalCursor++;
        currentAnimalId = null;
        startNextAnimal(level, town, cfg);
    }
}

package org.dawnoftime.onceuponatown.entity.ai.standbased;

import net.minecraft.server.level.ServerLevel;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.entity.ai.AbstractNpcJob;
import org.dawnoftime.onceuponatown.entity.ai.ActivityDef;
import org.dawnoftime.onceuponatown.entity.ai.shared.BuildingEntryNav;
import org.dawnoftime.onceuponatown.entity.ai.shared.EntryThenTargetNav;
import org.dawnoftime.onceuponatown.entity.ai.shared.NavOrder;
import org.dawnoftime.onceuponatown.entity.ai.shared.SleepConfig;
import org.dawnoftime.onceuponatown.entity.ai.shared.StandJobConfig;
import org.dawnoftime.onceuponatown.entity.ai.work.WorkOrder;
import org.dawnoftime.onceuponatown.town.StandSlot;
import org.dawnoftime.onceuponatown.town.Town;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public abstract class AbstractStandBasedJob extends AbstractNpcJob {

    protected @Nullable StandSlot heldSlot = null;
    private @Nullable EntryThenTargetNav nav = null;
    private boolean atWork = false;

    protected AbstractStandBasedJob(Npc npc) { super(npc); }

    protected abstract @Nullable StandJobConfig resolveConfig();

    public @Nullable StandJobConfig getConfig() { return resolveConfig(); }

    protected void onArrivalAtStand() {}

    protected abstract void tickAtWork(Town town, StandJobConfig cfg);

    protected boolean retainStandDuringEat() { return false; }

    @Override
    public List<ActivityDef> getSecondaryActivities() {
        StandJobConfig cfg = resolveConfig();
        return cfg != null ? cfg.getSecondaryActivities() : List.of();
    }

    @Override
    protected void startOrder(WorkOrder order, ServerLevel level, Town town) {
        this.heldSlot = ((WorkOrder.Stand) order).slot();
        StandJobConfig cfg = resolveConfig();
        double speed = cfg != null ? cfg.getWalkSpeed() : 0.6;
        NavOrder entry = NavOrder.exact(npc, BuildingEntryNav.resolveEntryPos(level, order.building()), speed, "stand_building_entry");
        nav = new EntryThenTargetNav(entry, () -> NavOrder.exact(npc, heldSlot.position, speed, "stand_slot"));
        atWork = false;
    }

    @Override
    public void onRemoved() {
        if (npc.level() instanceof ServerLevel level) {
            Town town = findTown(level, npc);
            if (town != null) town.releaseStand(npc.getUUID());
        }
        heldSlot = null;
        assignedBuilding = null;
        atWork = false;
        nav = null;
        super.onRemoved();
    }

    @Override
    protected SleepConfig tickConfig() { return resolveConfig(); }

    @Override
    protected void onEnterSleep() {
        if (heldSlot == null) return;
        ServerLevel level = npc.level() instanceof ServerLevel sl ? sl : null;
        releaseStand(level != null ? findTown(level, npc) : null);
    }

    @Override
    protected void onEnterEating(Town town) {
        if (!retainStandDuringEat()) {
            releaseStand(town);
        } else {
            nav = null;
        }
    }

    @Override
    protected void onResetWork() {
        atWork = false;
        nav = null;
    }

    @Override
    protected void tickMain(ServerLevel level, Town town, SleepConfig sleepCfg) {
        StandJobConfig cfg = (StandJobConfig) sleepCfg;
        if (heldSlot == null) { releaseAndDispatch(level, town); return; }
        if (nav != null) {
            EntryThenTargetNav.State s = nav.tick();
            if (s == EntryThenTargetNav.State.PENDING) return;
            // The order cannot be fulfilled: free the slot and ask the controller for a new assignment.
            if (s == EntryThenTargetNav.State.BLOCKED) { releaseAndDispatch(level, town); return; }
            nav = null;
            atWork = true;
            onArrivalAtStand();
        }
        if (atWork) tickAtWork(town, cfg);
    }

    // Sleep and meal are system orders: the stand is freed, the villager comes back in WANDER afterwards.
    private void releaseStand(@Nullable Town town) {
        if (heldSlot != null && town != null) town.releaseStand(npc.getUUID());
        heldSlot = null;
        assignedBuilding = null;
        atWork = false;
        nav = null;
    }

    protected final void releaseAndDispatch(ServerLevel level, @Nullable Town town) {
        releaseStand(town);
        if (level != null && town != null) {
            dispatchFromController(level, town);
        } else {
            enterWander();
        }
    }
}

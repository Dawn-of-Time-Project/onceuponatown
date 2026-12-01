package org.dawnoftime.onceuponatown.entity.ai.shared;

import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

// "Walk to the entry of a building, then to a target": the two orders and their answers in one place.
// The second order is created when the first one arrives, a null order means there is nothing more to walk.
public final class EntryThenTargetNav {

    public enum State { PENDING, ARRIVED, BLOCKED }

    private @Nullable NavOrder entry;
    private @Nullable NavOrder target = null;
    private final Supplier<NavOrder> targetLeg;

    public EntryThenTargetNav(NavOrder entry, Supplier<NavOrder> targetLeg) {
        this.entry = entry;
        this.targetLeg = targetLeg;
    }

    // Reads the answer of the current order, a final blocked answer is logged once here.
    public State tick() {
        if (entry != null) {
            NavOrder.State s = entry.tick();
            if (s == NavOrder.State.PENDING) return State.PENDING;
            if (s == NavOrder.State.BLOCKED) { entry.logGiveUp(); return State.BLOCKED; }
            entry = null;
            target = targetLeg.get();
        }
        if (target != null) {
            NavOrder.State s = target.tick();
            if (s == NavOrder.State.PENDING) return State.PENDING;
            if (s == NavOrder.State.BLOCKED) { target.logGiveUp(); return State.BLOCKED; }
            target = null;
        }
        return State.ARRIVED;
    }
}

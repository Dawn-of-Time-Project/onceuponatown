package org.dawnoftime.onceuponatown.entity.ai.shared;

import net.minecraft.core.BlockPos;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// One navigation order and its answer. The order is issued through Npc.goTo, the single observation
// point of the navigation. Jobs hold a NavOrder and read its state: no job polls the pathfinder.
//
// Modes (see docs/npc-navigation-unification.md):
//  - exact: radius 0, the NPC must stand on the cell.
//  - tolerance: radius r, a place several NPCs may crowd.
//  - reach: radius r, be within work reach of a block or an entity.
//
// A blocked answer is retried a limited number of times after a delay (a crowded path or a closed door
// is often temporary). When the retries are used up the state stays BLOCKED and the owner decides.
public final class NavOrder implements NavListener {

    private static final Logger LOGGER = LoggerFactory.getLogger(NavOrder.class);

    // One retry per second for the builder, as often as needed.
    public static final int BUILDER_RETRY_TICKS = 20;
    public static final int DEFAULT_RETRIES = 2;
    public static final int DEFAULT_RETRY_DELAY_TICKS = 60;

    public enum State { PENDING, ARRIVED, BLOCKED }

    private final Npc npc;
    private final double speed;
    private final double radius;
    private final String label;
    private BlockPos target;
    private int retriesLeft;
    private int retryDelay;
    private int cooldown = 0;
    private int blockedCount = 0;
    private boolean diagnoseDrops = true;
    private boolean dropLogged = false;
    private boolean reissueWhenDropped = false;
    private int dropCooldown = 0;
    private State state = State.PENDING;

    private NavOrder(Npc npc, BlockPos target, double speed, double radius, String label, int retries, int retryDelay) {
        this.npc = npc;
        this.target = target;
        this.speed = speed;
        this.radius = radius;
        this.label = label;
        this.retriesLeft = retries;
        this.retryDelay = retryDelay;
        issue();
    }

    // Go to this exact cell.
    public static NavOrder exact(Npc npc, BlockPos target, double speed, String label) {
        return new NavOrder(npc, target, speed, 0, label, DEFAULT_RETRIES, DEFAULT_RETRY_DELAY_TICKS);
    }

    // Exact order that is never given up: for the builder, whose work keeps the village running.
    // Unlimited retries, one per second, and an order that vanished without an answer is given again too.
    public static NavOrder exactPersistent(Npc npc, BlockPos target, double speed, String label) {
        NavOrder order = new NavOrder(npc, target, speed, 0, label, Integer.MAX_VALUE, BUILDER_RETRY_TICKS);
        order.reissueWhenDropped = true;
        return order;
    }

    // Go to this place, a position within radius is acceptable.
    public static NavOrder tolerance(Npc npc, BlockPos target, double speed, double radius, String label) {
        return new NavOrder(npc, target, speed, radius, label, DEFAULT_RETRIES, DEFAULT_RETRY_DELAY_TICKS);
    }

    // Be within work reach of this block or entity position.
    public static NavOrder reach(Npc npc, BlockPos target, double speed, double reach, String label) {
        return new NavOrder(npc, target, speed, reach, label, DEFAULT_RETRIES, DEFAULT_RETRY_DELAY_TICKS);
    }

    // Idle walk: no retry, the owner picks another destination when blocked.
    public static NavOrder wander(Npc npc, BlockPos target, double speed, double radius) {
        NavOrder order = new NavOrder(npc, target, speed, radius, "wander", 0, 0);
        order.diagnoseDrops = false;
        return order;
    }

    // Moving target: unlimited quick retries, the owner re-targets on the animal position.
    public static NavOrder chase(Npc npc, BlockPos target, double speed, double reach, String label) {
        return new NavOrder(npc, target, speed, reach, label, Integer.MAX_VALUE, 10);
    }

    // Returns PENDING while the NPC is walking or waiting for a retry, ARRIVED or a final BLOCKED otherwise.
    public State tick() {
        // The order is still pending but the NPC no longer holds it, so nobody will answer it.
        // The caller that dropped it is logged by Npc.cancelNavOrder / Npc.goTo.
        if (state == State.PENDING && diagnoseDrops && !npc.isNavOrderedBy(this)) {
            if (!dropLogged) {
                dropLogged = true;
                LOGGER.warn("[OUAT-NAV] Order dropped without answer: npc={} job={} from={} target={} radius={} hasOtherOrder={} lastFailure={}",
                    npc.getUUID(), label, npc.blockPosition(), target, radius, npc.hasNavOrder(), npc.getLastNavFailure());
            }
            if (reissueWhenDropped && --dropCooldown <= 0) {
                dropCooldown = retryDelay;
                issue();
            }
        }
        if (state == State.BLOCKED && retriesLeft > 0) {
            if (--cooldown <= 0) {
                if (retriesLeft != Integer.MAX_VALUE) retriesLeft--;
                issue();
            }
            return state == State.BLOCKED ? State.PENDING : state;
        }
        return state;
    }

    // Changes the destination (moving target) and orders again at once.
    public void retarget(BlockPos newTarget) {
        this.target = newTarget;
        issue();
    }

    public BlockPos target() { return target; }

    // Number of blocked answers received so far, including the ones that were retried.
    public int blockedCount() { return blockedCount; }

    public void cancel() {
        npc.cancelNavOrder();
        state = State.PENDING;
        retriesLeft = 0;
    }

    public void logGiveUp() {
        LOGGER.warn("[OUAT-NAV] Blocked for good: npc={} job={} from={} target={} radius={}",
            npc.getUUID(), label, npc.blockPosition(), target, radius);
    }

    private void issue() {
        state = State.PENDING;
        dropLogged = false;
        if (!npc.goTo(target, speed, radius, this) && state == State.PENDING) {
            onBlocked();
        }
    }

    @Override
    public void onArrived() {
        state = State.ARRIVED;
    }

    @Override
    public void onBlocked() {
        blockedCount++;
        // Diagnostic: first answer, then every 10th, so a silent loop is visible without flooding the log.
        if (blockedCount == 1 || blockedCount % 10 == 0) {
            LOGGER.warn("[OUAT-NAV] Blocked answer #{}: npc={} job={} from={} target={} radius={} reason={}",
                blockedCount, npc.getUUID(), label, npc.blockPosition(), target, radius, npc.getLastNavFailure());
        }
        state = State.BLOCKED;
        cooldown = retryDelay;
    }
}

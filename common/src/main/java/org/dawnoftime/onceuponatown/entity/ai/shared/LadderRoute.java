package org.dawnoftime.onceuponatown.entity.ai.shared;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.entity.ai.shared.LadderFinder.Direction2;
import org.dawnoftime.onceuponatown.entity.ai.shared.LadderFinder.LadderPlan;

// Drives one ladder crossing: GO (exact order to the base cell), ENTER, CLIMB, EXIT, DONE.
// Steps 2 to 4 are the movement itself and run in tick(), called each tick by the owner only while active.
public class LadderRoute implements NavListener {
    public interface Owner {
        void onRouteDone();
        void onRouteBlocked();
    }

    private enum Step { GO, ENTER, CLIMB, EXIT, DONE }

    private static final double HORIZONTAL_SPEED = 0.1;
    private static final double CLIMB_UP_SPEED = 0.2;
    private static final double CLIMB_DOWN_SPEED = -0.15;

    private final Npc npc;
    private final LadderPlan plan;
    private final double speed;
    private final Owner owner;
    private Step step = Step.GO;

    public LadderRoute(Npc npc, LadderPlan plan, double speed, Owner owner) {
        this.npc = npc;
        this.plan = plan;
        this.speed = speed;
        this.owner = owner;
    }

    public LadderPlan getPlan() { return plan; }

    // Separate from the constructor so the owner can store the route before any callback fires.
    public void start() {
        BlockPos first = plan.direction() == Direction2.UP ? plan.lowStand() : plan.highStand();
        if (!npc.goTo(first, speed, 0, this)) {
            owner.onRouteBlocked();
        }
    }

    @Override
    public void onArrived() {
        if (step != Step.GO) return;
        step = Step.ENTER;
        npc.setLadderRouteActive(true);
    }

    @Override
    public void onBlocked() {
        if (step != Step.GO) return;
        step = Step.DONE;
        owner.onRouteBlocked();
    }

    public void cancel() {
        step = Step.DONE;
        npc.cancelNavOrder();
        npc.setLadderRouteActive(false);
    }

    public void tick() {
        if (step == Step.GO || step == Step.DONE) return;

        Direction wall = plan.facing().getOpposite();
        BlockPos col = plan.ladderBottom();
        BlockPos pos = npc.blockPosition();
        boolean inColumn = pos.getX() == col.getX() && pos.getZ() == col.getZ();
        faceWall(wall);

        switch (step) {
            case ENTER -> {
                if (inColumn) {
                    step = Step.CLIMB;
                    pushClimb(wall);
                } else {
                    push(wall, 0.0);
                }
            }
            case CLIMB -> {
                boolean up = plan.direction() == Direction2.UP;
                boolean reached = up ? npc.getY() >= plan.highSurfaceY() : npc.getY() <= plan.lowSurfaceY();
                if (reached) {
                    step = Step.EXIT;
                    push(plan.facing(), 0.0);
                } else {
                    pushClimb(wall);
                }
            }
            case EXIT -> {
                BlockPos dest = plan.direction() == Direction2.UP ? plan.highStand() : plan.lowStand();
                if (pos.getX() == dest.getX() && pos.getZ() == dest.getZ()) {
                    step = Step.DONE;
                    npc.setDeltaMovement(Vec3.ZERO);
                    npc.setLadderRouteActive(false);
                    owner.onRouteDone();
                } else {
                    push(plan.facing(), 0.0);
                }
            }
            default -> {}
        }
    }

    private void pushClimb(Direction wall) {
        push(wall, plan.direction() == Direction2.UP ? CLIMB_UP_SPEED : CLIMB_DOWN_SPEED);
    }

    private void push(Direction dir, double vy) {
        npc.setDeltaMovement(dir.getStepX() * HORIZONTAL_SPEED, vy, dir.getStepZ() * HORIZONTAL_SPEED);
    }

    private void faceWall(Direction wall) {
        float yaw = wall.toYRot();
        npc.setYRot(yaw);
        npc.yBodyRot = yaw;
        npc.yHeadRot = yaw;
    }
}

package org.dawnoftime.onceuponatown.entity.ai;

import org.dawnoftime.onceuponatown.DisplayNames;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.entity.ai.shared.NavOrder;
import org.dawnoftime.onceuponatown.entity.ai.shared.NpcMeal;
import org.dawnoftime.onceuponatown.entity.ai.shared.NpcSleep;
import org.dawnoftime.onceuponatown.entity.ai.shared.NpcTrading;
import org.dawnoftime.onceuponatown.entity.ai.shared.SleepConfig;
import org.dawnoftime.onceuponatown.entity.ai.shared.SleepSpot;
import org.dawnoftime.onceuponatown.entity.ai.shared.NpcTimingProfile;
import org.dawnoftime.onceuponatown.entity.ai.shared.SecondaryActivityController;
import org.dawnoftime.onceuponatown.entity.ai.shared.TradeSettings;
import org.dawnoftime.onceuponatown.tick.NpcJobController;
import org.dawnoftime.onceuponatown.entity.ai.work.WorkOrder;
import org.dawnoftime.onceuponatown.town.LevelTowns;
import org.dawnoftime.onceuponatown.town.PlacedBuilding;
import org.dawnoftime.onceuponatown.town.Town;

import java.util.List;

public abstract class AbstractNpcJob implements NpcJob {

    public enum NpcBaseState { SLEEPING, EATING, MAIN, SECONDARY, WANDER }

    private static final int    WANDER_RADIUS = 10;
    private static final int    WANDER_HEIGHT = 7;
    private static final double WANDER_SPEED  = 0.5;
    private static final double WANDER_ARRIVAL_RADIUS = 1.5;
    private static final int    WANDER_BLOCKED_PAUSE_TICKS = 20;

    protected final Npc npc;
    protected final NpcTimingProfile timing;
    private final NpcSleep sleep;
    protected final SecondaryActivityController activityController = new SecondaryActivityController();
    private final NpcMeal meal;
    private boolean mealOrdered = false;
    protected NpcBaseState baseState = NpcBaseState.WANDER;
    // Building of the current main work, null when there is none.
    protected PlacedBuilding assignedBuilding = null;
    private NavOrder wanderOrder = null;
    private int wanderPause = 0;

    public NpcBaseState getBaseState() { return baseState; }

    public Npc getNpc() { return npc; }

    // "I am free": the only thing a villager tells the controller. Invoked at every end of work:
    // wake from sleep, exit eating, main work complete, activity over, spawn.
    protected final void dispatchFromController(ServerLevel level, Town town) {
        NpcJobController.onVillagerFree(this, town, level);
    }

    // Activities this job falls back on when it has no main work.
    public List<ActivityDef> getSecondaryActivities() { return List.of(); }

    protected AbstractNpcJob(Npc npc) {
        this.npc = npc;
        this.timing = new NpcTimingProfile(npc.getUUID());
        this.sleep = new NpcSleep(npc);
        this.meal = new NpcMeal(npc);
    }

    // Delay before this NPC receives its meal order, derived from its UUID. Read by the system only.
    public final int getMealDelay() { return timing.eatStartOffset; }

    // Delays that stagger this NPC's bedtime and wakeup, derived from its UUID. Read by the system only.
    public final int getSleepDelay() { return timing.sleepOffset; }
    public final int getWakeDelay() { return timing.wakeOffset; }

    // Read by the sleep system to know this NPC's sleep window. Null when the datapack has not loaded it.
    public final SleepConfig getSleepConfig() { return tickConfig(); }

    // --- Controller assignment API ---

    public final void enterWander() {
        baseState = NpcBaseState.WANDER;
    }

    public final void dispatchOnInit(ServerLevel level, Town town) {
        dispatchFromController(level, town);
    }

    public final boolean isAvailableForAssignment() {
        return baseState == NpcBaseState.WANDER;
    }

    public final long getAssignedBuildingId() {
        return assignedBuilding != null ? assignedBuilding.worldPos.asLong() : -1L;
    }

    // Loads the order into the job state. The villager never refuses an order.
    protected void startOrder(WorkOrder order, ServerLevel level, Town town) {}

    // Main work is finished or impossible: clear the assignment, let the job drop its own state, ask for a new one.
    protected final void onMainWorkComplete(ServerLevel level, Town town) {
        assignedBuilding = null;
        clearMainWork();
        dispatchFromController(level, town);
    }

    // Job specific state to drop when the main work ends.
    protected void clearMainWork() {}

    protected void onControllerAssignSecondary(ActivityDef def, PlacedBuilding building) {}

    public final void receiveOrder(WorkOrder order, ServerLevel level, Town town) {
        if (baseState == NpcBaseState.SECONDARY) activityController.cancel(npc);
        assignedBuilding = order.building();
        startOrder(order, level, town);
        baseState = NpcBaseState.MAIN;
    }

    public final void receiveSecondaryAssignment(ActivityDef def, PlacedBuilding building) {
        onControllerAssignSecondary(def, building);
        baseState = activityController.isActive() ? NpcBaseState.SECONDARY : NpcBaseState.WANDER;
    }

    public final void receiveSecondaryAssignment(ActivityDef def, PlacedBuilding building, ServerLevel level, Town town) {
        if (baseState == NpcBaseState.SECONDARY) activityController.cancel(npc);
        onControllerAssignSecondary(def, building, level, town);
        baseState = activityController.isActive() ? NpcBaseState.SECONDARY : NpcBaseState.WANDER;
    }

    protected void onControllerAssignSecondary(ActivityDef def, PlacedBuilding building, ServerLevel level, Town town) {
        activityController.startWith(town, npc, def, building);
    }

    // --- Trading ---

    // What this job declares about trading, NONE by default.
    protected TradeSettings tradeSettings() { return TradeSettings.NONE; }

    private boolean canTradeNow() {
        if (npc.getNavigation().isInProgress()) return false;
        if (tradeSettings().whileWorking()) return baseState != NpcBaseState.SLEEPING;
        return baseState == NpcBaseState.SECONDARY || baseState == NpcBaseState.WANDER;
    }

    private boolean shouldLookAtPlayer() {
        if (tradeSettings().whileWorking()) return baseState != NpcBaseState.SLEEPING;
        return baseState == NpcBaseState.SECONDARY || baseState == NpcBaseState.WANDER;
    }

    protected Component getTradeTitle() {
        return DisplayNames.npc(getJobId());
    }

    // The vanilla look goal of the NPC does the looking, the job only allows or forbids it.
    private void tickLookControl() {
        npc.setSuppressLookAtPlayer(!shouldLookAtPlayer());
    }

    @Override
    public final InteractionResult onPlayerInteract(Player player) {
        TradeSettings trade = tradeSettings();
        if (trade.scope() == TradeSettings.Scope.NONE || !canTradeNow()) return InteractionResult.PASS;
        if (!(npc.level() instanceof ServerLevel serverLevel)) return InteractionResult.PASS;

        Town town = findTown(serverLevel, npc);
        if (town == null) return InteractionResult.PASS;

        return NpcTrading.open(player, serverLevel, town, getTradeTitle(), trade)
            ? InteractionResult.SUCCESS : InteractionResult.PASS;
    }

    // --- Lifecycle hooks ---

    protected void onEnterSleep() {}

    protected void onResetWork() {}

    // Called when builder completes a build and needs to notify BuildWorkManager.
    protected void onWorkReadyResumed() {}

    // Meal destination override (e.g. the builder worksite entrance), or null to use the nearest meal spot.
    protected BlockPos mealDestinationOverride(Town town) { return null; }

    protected void onEnterEating(Town town) {}

    // --- Lifecycle ---

    public void onRemoved() {
        if (baseState == NpcBaseState.SECONDARY) activityController.cancel(npc);
    }

    // --- State transitions ---

    // System order: "stop what you are doing and go to bed". A null spot means no bed: the NPC waits standing.
    public final void orderSleep(SleepSpot spot, double walkSpeed) {
        if (baseState == NpcBaseState.SLEEPING) return;
        if (baseState == NpcBaseState.SECONDARY) activityController.cancel(npc);
        onEnterSleep();
        npc.cancelNavOrder();
        npc.getNavigation().stop();
        npc.freeHands();
        onResetWork();
        sleep.begin(spot, walkSpeed);
        baseState = NpcBaseState.SLEEPING;
    }

    // System order: "get up and go back to work".
    public final void orderWake(ServerLevel level, Town town) {
        sleep.wake();
        baseState = NpcBaseState.WANDER;
        dispatchFromController(level, town);
    }

    // System order: "stop what you are doing and go eat". Ignored while sleeping or already eating.
    // Executed on the NPC's next tick, when the walk speed config is available.
    public final void orderMeal() {
        if (baseState == NpcBaseState.SLEEPING || baseState == NpcBaseState.EATING) return;
        mealOrdered = true;
    }

    public final boolean isWorkingAt(BlockPos buildingPos) {
        return baseState == NpcBaseState.MAIN && assignedBuilding != null && assignedBuilding.worldPos.equals(buildingPos);
    }

    // System order: "this building is being demolished, drop whatever you do there".
    public final void orderLeave(PlacedBuilding building, ServerLevel level, Town town) {
        switch (baseState) {
            case MAIN -> {
                if (!isWorkingAt(building.worldPos)) return;
                npc.cancelNavOrder();
                npc.getNavigation().stop();
                npc.freeHands();
                onResetWork();
                baseState = NpcBaseState.WANDER;
                onMainWorkComplete(level, town);
            }
            case SECONDARY -> {
                if (!activityController.usesBuilding(building.worldPos)) return;
                activityController.cancel(npc);
                baseState = NpcBaseState.WANDER;
                dispatchFromController(level, town);
            }
            case EATING -> {
                if (meal.isAt(building.worldPos)) exitEating(level, town);
            }
            case SLEEPING -> {
                BlockPos bed = town.getBedClaims().get(npc.getUUID());
                if (bed == null || !building.bb.isInside(bed)) return;
                town.getBedClaims().remove(npc.getUUID());
                orderWake(level, town);
            }
            case WANDER -> {}
        }
    }

    private void enterEating(Town town, SleepConfig cfg) {
        if (baseState == NpcBaseState.SECONDARY) activityController.cancel(npc);
        npc.freeHands();
        onEnterEating(town);
        // Resolved before onResetWork(): the builder reads its active build to find the worksite entrance.
        BlockPos mealOverride = mealDestinationOverride(town);
        npc.cancelNavOrder();
        onResetWork();
        meal.begin(town, cfg.getWalkSpeed(), mealOverride);
        baseState = NpcBaseState.EATING;
    }

    private void exitEating(ServerLevel level, Town town) {
        meal.reset();
        npc.freeHands();
        npc.getNavigation().stop();
        baseState = NpcBaseState.WANDER;
        dispatchFromController(level, town);
    }

    // Config of this job, or null when the datapack has not loaded it. Used by the shared tick().
    protected abstract SleepConfig tickConfig();

    // Main work of the job, called only while the NPC is in the MAIN state.
    protected abstract void tickMain(ServerLevel level, Town town, SleepConfig cfg);

    // The single tick of every job: state dispatch is identical, only MAIN differs per job.
    @Override
    public final void tick() {
        if (!(npc.level() instanceof ServerLevel level)) return;
        SleepConfig cfg = tickConfig();
        if (cfg == null) return;
        Town town = findTown(level, npc);
        if (town == null) return;

        tickSharedPreamble(level, town, cfg);

        switch (baseState) {
            case SLEEPING  -> tickSleepingBase();
            case EATING    -> tickEatingBase(level, town);
            case SECONDARY -> tickSecondaryBase(level, town, cfg);
            case WANDER    -> maybeWander();
            case MAIN      -> tickMain(level, town, cfg);
        }
    }

    private void tickSharedPreamble(ServerLevel level, Town town, SleepConfig cfg) {
        if (mealOrdered) {
            mealOrdered = false;
            if (town != null && baseState != NpcBaseState.SLEEPING && baseState != NpcBaseState.EATING) {
                enterEating(town, cfg);
            }
        }
        tickLookControl();
    }

    protected final void tickSleepingBase() {
        sleep.tick();
    }

    protected final void tickEatingBase(ServerLevel level, Town town) {
        if (town == null || meal.tick(town)) exitEating(level, town);
    }

    protected final void tickSecondaryBase(ServerLevel level, Town town, SleepConfig cfg) {
        SecondaryActivityController.Result r = activityController.tick(level, town, npc, cfg.getWalkSpeed(), npc.isLookingAtPlayer());
        if (r == SecondaryActivityController.Result.NOT_FOUND) {
            dispatchFromController(level, town);
        }
    }

    public static final int DAY_TICKS = 24000;


    public static int speedToTicks(float speed) {
        return Math.max(1, (int)(speed * 20));
    }

    // A random delay between two speeds of the job json, in ticks.
    protected final int randomDelayTicks(float min, float max) {
        return speedToTicks(min + npc.getRandom().nextFloat() * (max - min));
    }

    protected final void maybeWander() {
        if (wanderOrder != null) {
            NavOrder.State state = wanderOrder.tick();
            if (state == NavOrder.State.PENDING && npc.hasNavOrder()) return;
            // Arrived or blocked: pick another destination after a short pause.
            if (state == NavOrder.State.BLOCKED) wanderPause = WANDER_BLOCKED_PAUSE_TICKS;
            wanderOrder = null;
        }
        if (wanderPause > 0) { wanderPause--; return; }
        Vec3 target = DefaultRandomPos.getPos(npc, WANDER_RADIUS, WANDER_HEIGHT);
        if (target != null) {
            wanderOrder = NavOrder.wander(npc, BlockPos.containing(target), WANDER_SPEED, WANDER_ARRIVAL_RADIUS);
        }
    }

}

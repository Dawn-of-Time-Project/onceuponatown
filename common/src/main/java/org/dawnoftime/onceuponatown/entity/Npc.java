package org.dawnoftime.onceuponatown.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.Vec3;
import java.util.List;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.pathfinder.PathFinder;
import org.dawnoftime.onceuponatown.entity.ai.OuatWalkNodeEvaluator;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import org.dawnoftime.onceuponatown.entity.ai.shared.NavListener;
import org.dawnoftime.onceuponatown.entity.ai.shared.NpcRescue;
import org.dawnoftime.onceuponatown.entity.ai.shared.OpenDoorGoal;
import org.dawnoftime.onceuponatown.entity.ai.NpcJob;
import org.dawnoftime.onceuponatown.entity.ai.NpcJobRegistry;
import org.dawnoftime.onceuponatown.entity.ai.AbstractNpcJob;
import org.dawnoftime.onceuponatown.town.LevelTowns;
import org.dawnoftime.onceuponatown.town.Town;

public class Npc extends PathfinderMob {
    private static final EntityDataAccessor<Boolean> DATA_IS_READING =
        SynchedEntityData.defineId(Npc.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_IS_EATING =
        SynchedEntityData.defineId(Npc.class, EntityDataSerializers.BOOLEAN);
    // Position inside the current eating cycle, owned by the server.
    private static final EntityDataAccessor<Integer> DATA_EAT_PHASE =
        SynchedEntityData.defineId(Npc.class, EntityDataSerializers.INT);
    // Incremented on each block placement; client reads changes to trigger the swing animation.
    private static final EntityDataAccessor<Integer> DATA_BUILD_GENERATION =
        SynchedEntityData.defineId(Npc.class, EntityDataSerializers.INT);
    // Synced so the client renderer can pick the correct clothes texture.
    private static final EntityDataAccessor<String> DATA_JOB_ID =
        SynchedEntityData.defineId(Npc.class, EntityDataSerializers.STRING);

    // Client-side animation state: written by NpcModel.setupAnim(), never synced or saved.
    public int clientLastBuildGeneration = -1;
    public float clientBuildPlacedAtAge = -1000f;

    private NpcJob job;
    private String jobId = "onceuponatown:builder";
    // Server-side countdown -- cleared to 0 when the reading animation ends.
    private int readingTicksRemaining = 0;
    private int itemPullCooldown = 0;
    // Set to true by the job while the NPC is actively placing blocks, so LookAtPlayerGoal is suppressed.
    private boolean suppressLookAtPlayer = false;
    private boolean lookingAtPlayer = false;
    // Anchor position of the town this builder belongs to; saved so the builder can self-validate on load.
    private BlockPos townAnchorPos = null;
    // Whether the anchor ownership check has been performed this session.
    private boolean anchorValidated = false;
    // Navigation order state (see goTo). Transient, never saved.
    private NavListener navListener = null;
    private static final org.slf4j.Logger NAV_LOGGER = org.slf4j.LoggerFactory.getLogger(Npc.class);
    private String lastNavFailure = null;
    private double navSpeed = 0.6;
    private boolean navPartial = false;
    // A partial leg must bring the NPC at least ~3 blocks closer, which guarantees the renewal loop ends.
    private static final double PARTIAL_LEG_MIN_GAIN_SQ = 9.0;
    private BlockPos navTarget = null;
    private double navReach = 0;
    // Cells already used by a rescue since the last arrival, so a second rescue picks another cell. Never saved.
    private final java.util.Set<BlockPos> usedRescueCells = new java.util.HashSet<>();
    // True while a ladder route moves the NPC by velocity; disables gravity. Never saved.
    private boolean ladderRouteActive = false;

    public Npc(EntityType<? extends Npc> type, Level level) {
        super(type, level);
        // Builders must never despawn naturally — Minecraft would silently remove them
        // when no player is nearby, breaking the town's builder UUID reference.
        setPersistenceRequired();
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DATA_IS_READING, false);
        this.entityData.define(DATA_IS_EATING, false);
        this.entityData.define(DATA_EAT_PHASE, 0);
        this.entityData.define(DATA_BUILD_GENERATION, 0);
        this.entityData.define(DATA_JOB_ID, "onceuponatown:builder");
    }

    @Override
    protected net.minecraft.world.entity.ai.navigation.PathNavigation createNavigation(Level level) {
        GroundPathNavigation nav = new GroundPathNavigation(this, level) {
            @Override
            protected PathFinder createPathFinder(int maxVisitedNodes) {
                this.nodeEvaluator = new OuatWalkNodeEvaluator();
                this.nodeEvaluator.setCanPassDoors(true);
                return new PathFinder(this.nodeEvaluator, maxVisitedNodes * 8);
            }

            // Vanilla refuses to compute a path while the mob is off the ground for a tick.
            @Override
            protected boolean canUpdatePath() {
                return true;
            }
        };
        nav.setCanOpenDoors(true);
        nav.setCanPassDoors(true);
        return nav;
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(1, new OpenDoorGoal(this));
        // Probability 1: a nearby player is looked at as long as the job allows it.
        this.goalSelector.addGoal(10, new LookAtPlayerGoal(this, Player.class, 8.0f, 1.0f) {
            @Override public boolean canUse()         { return !suppressLookAtPlayer && super.canUse(); }
            @Override public boolean canContinueToUse() { return !suppressLookAtPlayer && super.canContinueToUse(); }
            @Override public void start() { super.start(); lookingAtPlayer = true; }
            @Override public void stop()  { super.stop();  lookingAtPlayer = false; }
        });
    }

    // True while the look goal is turning the head toward a player. Jobs only look at their work target otherwise.
    public boolean isLookingAtPlayer() { return lookingAtPlayer; }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (!level().isClientSide && job != null) {
            InteractionResult result = job.onPlayerInteract(player);
            if (result != InteractionResult.PASS) return result;
        }
        return super.mobInteract(player, hand);
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide) {
            if (!anchorValidated && townAnchorPos != null && level() instanceof ServerLevel sl) {
                anchorValidated = true;
                Town town = LevelTowns.get(sl).getTownAt(townAnchorPos).orElse(null);
                if (town == null || !town.getNpcsByJob(jobId).contains(getUUID())) {
                    discard();
                    return;
                }
            }
            if (job == null) {
                // A job without a valid file is ignored: its villager does not stay in the world.
                if (!NpcJobRegistry.exists(jobId)) {
                    discard();
                    return;
                }
                job = NpcJobRegistry.create(jobId, this);
                if (job instanceof AbstractNpcJob abstractJob && level() instanceof ServerLevel sl && townAnchorPos != null) {
                    Town town = LevelTowns.get(sl).getTownAt(townAnchorPos).orElse(null);
                    if (town != null) abstractJob.dispatchOnInit(sl, town);
                }
            }
            if (navListener != null) checkNavOrder();
            job.tick();
            if (readingTicksRemaining > 0 && --readingTicksRemaining == 0) {
                entityData.set(DATA_IS_READING, false);
                setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            }
            if (--itemPullCooldown <= 0) {
                itemPullCooldown = 20;
                List<ItemEntity> nearbyItems = level().getEntitiesOfClass(ItemEntity.class, getBoundingBox().inflate(1.5));
                for (ItemEntity item : nearbyItems) {
                    Vec3 pull = position().subtract(item.position()).normalize().scale(0.15);
                    item.setDeltaMovement(item.getDeltaMovement().add(pull));
                    if (distanceTo(item) < 1.0f) item.discard();
                }
            }
        }
    }

    // Navigation order API. The system orders, the NPC answers through the listener.
    // reach == 0: exact order (accuracy 0), answers false immediately when no path reaches the cell.
    // reach > 0: reach order (block placement), answers false only when no path exists.
    // Later answers (onArrived / onBlocked) are delivered exactly once from tick().
    public boolean goTo(BlockPos target, double speed, double reach, NavListener listener) {
        cancelNavOrder();
        if (reach > 0 && distanceToSqr(Vec3.atCenterOf(target)) <= reach * reach) {
            usedRescueCells.clear();
            listener.onArrived();
            return true;
        }
        Path path = getNavigation().createPath(target, reach > 0 ? 1 : 0);
        if (path == null && NpcRescue.isBoxedIn(this) && NpcRescue.unstick(this, usedRescueCells)) {
            path = getNavigation().createPath(target, reach > 0 ? 1 : 0);
        }
        if (path == null) {
            lastNavFailure = "no path";
            logNoPath(target, reach);
            return false;
        }
        boolean partial = false;
        if (!path.canReach()) {
            // The pathfinder has a search range: a far target gives a truncated path. Such a leg is renewed
            // from its end when it brings the NPC clearly closer.
            Node end = path.getEndNode();
            double endDistSq = end != null ? end.asBlockPos().distSqr(target) : Double.MAX_VALUE;
            partial = end != null && path.getNodeCount() > 1 && endDistSq + PARTIAL_LEG_MIN_GAIN_SQ < blockPosition().distSqr(target);
            // An exact order needs the cell itself. A reach order still walks the path: its end may be within reach.
            if (!partial && reach <= 0) {
                lastNavFailure = "path cannot reach the cell, nodes=" + path.getNodeCount()
                    + " end=" + (end != null ? end.asBlockPos() : "none");
                return false;
            }
        }
        if (!getNavigation().moveTo(path, speed)) { lastNavFailure = "moveTo refused the path"; return false; }
        lastNavFailure = null;
        navListener = listener;
        navTarget = target;
        navReach = reach;
        navSpeed = speed;
        navPartial = partial;
        return true;
    }

    public boolean hasNavOrder() { return navListener != null; }

    // True while this listener owns the current order. False when the order was cancelled or replaced.
    public boolean isNavOrderedBy(NavListener listener) { return navListener == listener; }

    // Why the last goTo was refused, for diagnostics. Null when the last order was accepted.
    public String getLastNavFailure() { return lastNavFailure; }

    // Diagnostic: createPath returned null. Vanilla returns null when the mob cannot update its path
    // (not on ground, not in liquid, not a passenger), or when the pathfinder finds nothing at all.
    private void logNoPath(BlockPos target, double reach) {
        BlockPos feet = blockPosition();
        NAV_LOGGER.warn("[OUAT-NAV] createPath returned null: npc={} job={} pos={} target={} reach={} onGround={} inWater={} passenger={} "
                + "noPhysics={} feet={} below={} above={} targetState={} navInProgress={} dist={}",
            getUUID(), jobId, feet, target, reach, onGround(), isInWater(), isPassenger(),
            noPhysics, level().getBlockState(feet), level().getBlockState(feet.below()), level().getBlockState(feet.above()),
            level().getBlockState(target), getNavigation().isInProgress(),
            String.format("%.1f", Math.sqrt(distanceToSqr(Vec3.atCenterOf(target)))));
    }

    // Diagnostic: names the callers when an order that nobody answered is removed.
    private void logDroppedOrder(String how) {
        StackTraceElement[] st = new Throwable().getStackTrace();
        StringBuilder callers = new StringBuilder();
        for (int i = 2; i < Math.min(st.length, 8); i++) {
            String cls = st[i].getClassName();
            callers.append(cls.substring(cls.lastIndexOf('.') + 1)).append('.').append(st[i].getMethodName())
                .append(':').append(st[i].getLineNumber()).append(" < ");
        }
        NAV_LOGGER.info("[OUAT-NAV] Order {}: npc={} job={} pos={} target={} callers={}",
            how, getUUID(), jobId, blockPosition(), navTarget, callers);
    }

    public void cancelNavOrder() {
        if (navListener != null) {
            logDroppedOrder("cancelled");
            navListener = null;
            getNavigation().stop();
        }
    }

    private void checkNavOrder() {
        NavListener listener = navListener;
        if (navReach > 0 && distanceToSqr(Vec3.atCenterOf(navTarget)) <= navReach * navReach) {
            navListener = null;
            getNavigation().stop();
            usedRescueCells.clear();
            listener.onArrived();
        } else if (getNavigation().isDone()) {
            if (navPartial && !getNavigation().isStuck()) {
                // End of a partial leg: order again from here toward the real target.
                if (!goTo(navTarget, navSpeed, navReach, listener) && !tryRescue(listener)) listener.onBlocked();
                return;
            }
            boolean arrived = navReach <= 0 && !getNavigation().isStuck();
            if (!arrived) {
                lastNavFailure = "path ended, stuck=" + getNavigation().isStuck()
                    + " distToTarget=" + String.format("%.1f", Math.sqrt(distanceToSqr(Vec3.atCenterOf(navTarget))))
                    + " reach=" + navReach;
            }
            navListener = null;
            if (arrived) {
                usedRescueCells.clear();
                listener.onArrived();
            } else if (!tryRescue(listener)) {
                listener.onBlocked();
            }
        }
    }

    // Before answering blocked: when the NPC is boxed in, move it out and issue the same order again.
    private boolean tryRescue(NavListener listener) {
        BlockPos target = navTarget;
        if (target == null || !NpcRescue.isBoxedIn(this) || !NpcRescue.unstick(this, usedRescueCells)) return false;
        return goTo(target, navSpeed, navReach, listener);
    }

    public void setLadderRouteActive(boolean active) { this.ladderRouteActive = active; }

    @Override
    public boolean isNoGravity() {
        return ladderRouteActive || super.isNoGravity();
    }

    @Override
    public void remove(Entity.RemovalReason reason) {
        if (!level().isClientSide) {
            if (job instanceof AbstractNpcJob npcJob) npcJob.onRemoved();
        }
        super.remove(reason);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("JobId", jobId);
        if (townAnchorPos != null) tag.put("TownAnchorPos", NbtUtils.writeBlockPos(townAnchorPos));
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("JobId")) setJobId(tag.getString("JobId"));
        if (tag.contains("TownAnchorPos")) townAnchorPos = NbtUtils.readBlockPos(tag.getCompound("TownAnchorPos"));
    }

    public void setTownAnchorPos(BlockPos pos) { this.townAnchorPos = pos; }
    public BlockPos getTownAnchorPos() { return townAnchorPos; }

    public String getJobId() { return entityData.get(DATA_JOB_ID); }
    public void setJobId(String jobId) {
        this.jobId = jobId;
        entityData.set(DATA_JOB_ID, jobId);
    }

    @Override
    protected SoundEvent getAmbientSound() { return SoundEvents.VILLAGER_AMBIENT; }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.VILLAGER_HURT; }

    @Override
    protected SoundEvent getDeathSound() { return SoundEvents.VILLAGER_DEATH; }

    @Override
    public boolean causeFallDamage(float fallDistance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    protected boolean isAlwaysExperienceDropper() {
        return false;
    }

    @Override
    public boolean fireImmune() {
        return true;
    }

    @Override
    public boolean canBreatheUnderwater() {
        return false;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
            .add(Attributes.MAX_HEALTH, 20.0)
            .add(Attributes.MOVEMENT_SPEED, 0.5)
            .add(Attributes.FOLLOW_RANGE, 48.0);
    }

    // --- Hand and animation helpers called by BuildGoal ---

    // Starts the "reading plan" animation for the given number of ticks.
    // Puts the town scroll in the main hand; tick() clears it when the timer expires.
    public void startReading(int durationTicks) {
        setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(net.minecraft.world.item.Items.MAP));
        readingTicksRemaining = durationTicks;
        entityData.set(DATA_IS_READING, true);
        playSound(SoundEvents.BOOK_PAGE_TURN, 0.6f, 0.9f + getRandom().nextFloat() * 0.2f);
    }

    public void setEating(boolean v) {
        if (!v) this.entityData.set(DATA_EAT_PHASE, 0);
        this.entityData.set(DATA_IS_EATING, v);
    }
    public boolean isEating()      { return this.entityData.get(DATA_IS_EATING); }
    // Written by the server meal clock, read by the client model. Never computed client-side.
    public void setEatPhase(int phase) { this.entityData.set(DATA_EAT_PHASE, phase); }
    public int getEatPhase()       { return this.entityData.get(DATA_EAT_PHASE); }

    public AbstractNpcJob getNpcJob() { return job instanceof AbstractNpcJob a ? a : null; }

    // Spawns vanilla item-crumb particles in front of the NPC face (server-side call, broadcast to clients).
    public void triggerEatParticles(net.minecraft.world.item.ItemStack stack) {
        if (!(level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
        net.minecraft.world.phys.Vec3 look = getLookAngle();
        double forward = 0.5;
        sl.sendParticles(
            new net.minecraft.core.particles.ItemParticleOption(net.minecraft.core.particles.ParticleTypes.ITEM, stack),
            getX() + look.x * forward,
            getEyeY() - 0.2,
            getZ() + look.z * forward,
            4, 0.08, 0.04, 0.08, 0.03
        );
    }

    public void holdInMainHand(ItemStack stack) { setItemInHand(InteractionHand.MAIN_HAND, stack); }

    public void freeHands() {
        setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
    }

    // Called by BuildGoal each time a block is placed; increments the synced generation counter
    // so NpcModel.setupAnim() detects the change and triggers the swing animation on the client.
    public void notifyBlockPlaced() {
        entityData.set(DATA_BUILD_GENERATION, entityData.get(DATA_BUILD_GENERATION) + 1);
    }

    public void setSuppressLookAtPlayer(boolean suppress) { this.suppressLookAtPlayer = suppress; }

    public boolean isReading() { return entityData.get(DATA_IS_READING); }
    public int getBuildGeneration() { return entityData.get(DATA_BUILD_GENERATION); }

    // Sleep helpers: LivingEntity.setSleepingPos / clearSleepingPos are protected.
    public void startSleeping(BlockPos pos) {
        setSleepingPos(pos);
        setPose(Pose.SLEEPING);
        setXRot(0.0F);
        getNavigation().stop();
    }

    public void stopSleeping() {
        clearSleepingPos();
        setPose(Pose.STANDING);
    }
}

package org.dawnoftime.onceuponatown.entity.ai.builder;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.dawnoftime.onceuponatown.datapack.BuilderConfigDataHandler;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.entity.ai.AbstractNpcJob;
import org.dawnoftime.onceuponatown.entity.ai.ActivityDef;
import org.dawnoftime.onceuponatown.entity.ai.shared.SleepConfig;
import org.dawnoftime.onceuponatown.network.NetworkHelper;
import org.dawnoftime.onceuponatown.tick.BuildWorkManager;
import org.dawnoftime.onceuponatown.town.ActiveBuildState;
import org.dawnoftime.onceuponatown.town.LevelTowns;
import org.dawnoftime.onceuponatown.town.PlacedBuilding;
import org.dawnoftime.onceuponatown.town.QueueEntry;
import org.dawnoftime.onceuponatown.town.Town;
import org.dawnoftime.onceuponatown.town.TownLogEntry;
import org.dawnoftime.onceuponatown.town.TownLogEntry.TownLogType;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public class BuilderJob extends AbstractNpcJob {

    private BuildTask activeBuild = null;
    private QueueEntry activeQueueEntry = null;

    private final String jobId;

    public BuilderJob(Npc npc, String jobId) {
        super(npc);
        this.jobId = jobId;
    }

    @Override
    public String getJobId() { return jobId; }

    @Override
    public List<ActivityDef> getSecondaryActivities() {
        return BuilderConfigDataHandler.get(jobId).secondaryActivities;
    }

    // Main work of the builder comes from the construction queue, not from a building with work.
    public boolean tryAssignFromQueue(ServerLevel level, Town town) {
        BlockPos anchorPos = npc.getTownAnchorPos();
        long gameTime = level.getGameTime();

        if (baseState != NpcBaseState.SECONDARY) {
            // Resume any saved active build state before attempting new assignment.
            BuildWorkManager.tryResume(town, level, anchorPos, gameTime);
            // Resume may have assigned work to this builder, or it is still busy.
            if (!isAvailableForAssignment()) return true;
        }
        return BuildWorkManager.tryAssignOne(town, level, npc, this, anchorPos, gameTime);
    }

    public void receiveAssignment(BuildTask goal, QueueEntry entry) {
        if (baseState == NpcBaseState.SECONDARY) {
            activityController.cancel(npc);
        }
        this.activeBuild = goal;
        this.activeQueueEntry = entry;
        baseState = NpcBaseState.MAIN;
    }

    // The worksite lock is derived from Town.activeBuilds, which stays set while the builder sleeps or eats,
    // so resetting the in-memory goal here never frees the building for another builder.
    @Override
    protected void onResetWork() {
        if (activeBuild != null) activeBuild.cancel();
        activeBuild = null;
        activeQueueEntry = null;
    }

    @Override
    protected BlockPos mealDestinationOverride(Town town) {
        if (activeBuild != null) {
            int mySlot = town.getNpcSlot(jobId, npc.getUUID());
            ActiveBuildState saved = mySlot >= 0 ? town.getActiveBuild(mySlot) : null;
            if (saved != null && !BlockPos.ZERO.equals(saved.entryConnectorPos())) {
                return saved.entryConnectorPos().above();
            }
        }
        return null;
    }

    @Override
    protected SleepConfig tickConfig() { return BuilderConfigDataHandler.get(jobId); }

    @Override
    protected void tickMain(ServerLevel level, Town town, SleepConfig cfg) {
        if (activeBuild == null) { enterWander(); return; }
        // A demolition removed from the queue before the builder reached the site.
        if (activeQueueEntry instanceof QueueEntry.Demolish && town.findQueueIndex(activeQueueEntry.entryId()) < 0) {
            onResetWork();
            enterWander();
            dispatchFromController(level, town);
            return;
        }
        if (activeBuild.tick()) {
            BlockPos completedPos = activeBuild.getFinalPlacementPos();
            boolean failed = activeBuild.isFailed();
            QueueEntry completedEntry = activeQueueEntry;
            activeQueueEntry = null;
            activeBuild = null;

            int mySlot = town.getNpcSlot(jobId, npc.getUUID());
            if (mySlot >= 0) town.clearActiveBuild(mySlot);

            if (!failed && completedEntry != null) {
                String placedDefId = completedEntry instanceof QueueEntry.NewBuild nb ? nb.defId() : null;
                TownLogType doneType = completedEntry instanceof QueueEntry.Upgrade ? TownLogType.UPGRADE_DONE
                    : completedEntry instanceof QueueEntry.Demolish ? TownLogType.DEMOLITION_DONE : TownLogType.BUILD_DONE;
                String doneDefId = completedEntry instanceof QueueEntry.Repair ? "" : completedEntry.defId();
                town.consumeQueueEntry(completedEntry);
                if (placedDefId != null) town.onBuildingPlaced(placedDefId);
                TownLogEntry doneLog = new TownLogEntry(doneType, doneDefId, level.getGameTime());
                town.addLogEntry(doneLog);
                NetworkHelper.pushLogEntryToWatchers(level, town, npc.getTownAnchorPos(), doneLog);
                LevelTowns.get(level).markDirty();
            }

            town.removeUnderConstruction(completedPos);
            BlockPos anchor = npc.getTownAnchorPos();
            NetworkHelper.pushBuildingListToWatchers(level, town, anchor);
            NetworkHelper.pushStockToWatchers(level, town, anchor);
            if (completedEntry instanceof QueueEntry.NewBuild nb) {
                org.dawnoftime.onceuponatown.datapack.BuildingDataHandler.get(nb.defId()).ifPresent(def -> {
                    if (def.residents > 0 || def.spawnsNpcJob != null) {
                        NetworkHelper.pushCitizenUpdateToWatchers(level, town, anchor);
                    }
                });
            }

            // A finished construction may give work to the other idle villagers.
            town.markWorkChanged();

            // The builder is free before it says so: only a free builder gets its next work.
            enterWander();
            dispatchFromController(level, town);
        }
    }

}

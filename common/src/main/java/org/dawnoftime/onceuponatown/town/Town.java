package org.dawnoftime.onceuponatown.town;

import org.dawnoftime.onceuponatown.datapack.FeatureGateDataHandler;
import org.dawnoftime.onceuponatown.Ids;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.dawnoftime.onceuponatown.building.schematic.SchematicBlock;
import org.dawnoftime.onceuponatown.building.schematic.SchematicReader;
import org.dawnoftime.onceuponatown.datapack.BuildingDataHandler;
import org.dawnoftime.onceuponatown.town.StandSlot;
import org.dawnoftime.onceuponatown.datapack.EraDef;
import org.dawnoftime.onceuponatown.datapack.EraTransitionDataHandler;
import org.dawnoftime.onceuponatown.datapack.EraTransitionDef;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Optional;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

public class Town {

    private static final Logger LOGGER = LoggerFactory.getLogger(Town.class);

    public record UnderConstructionEntry(String defId, BlockPos worldPos, BoundingBox bb, Rotation rotation) {}

    private final List<PlacedBuilding> buildings = new ArrayList<>();
    private final List<ConnectionPoint> freeConnections = new ArrayList<>();
    private final Map<Item, Integer> reserveStock = new HashMap<>();
    private TownInventory cachedInventory;
    private boolean occupiedBoxesDirty = true;
    private List<BoundingBox> cachedOccupiedBoxes = null;
    private final List<UnderConstructionEntry> underConstruction = new ArrayList<>();
    // Bounding boxes reserved for pieces that have no building def (starter, vanilla pieces).
    // Must be serialized - the mixin that populates these only fires during world gen, not on reload.
    private final List<BoundingBox> blockedZones = new ArrayList<>();
    // Buildings being demolished: they no longer count, their place stays occupied until the end.
    private final List<PlacedBuilding> demolitionSites = new ArrayList<>();
    // Connectors taken by constructions in progress, keyed by the position of the construction.
    private final Map<BlockPos, ConnectionPoint> takenConnections = new HashMap<>();
    private TownNpcState npcState = new TownNpcState();
    private TownQueueState queueState = new TownQueueState();
    private String name = "Unknown Town";
    private TownQuestState questState = new TownQuestState();

    // Sliding window of the last 20 activity events; persisted to NBT.
    private final ArrayDeque<TownLogEntry> activityLog = new ArrayDeque<>();
    private static final int LOG_MAX = 20;

    // Players who opted in to receiving village log entries as chat messages. Persisted to NBT.
    private final Set<UUID> chatSubscribers = new HashSet<>();

    private TownEraState eraState = new TownEraState();
    // Monotonically increasing counter stamped onto each ConnectionPoint when added to freeConnections.
    // Allows sorting by insertion age: lower = older = closer to the village center.
    private long cpInsertionCounter = 0;

    // Active commerce contract: virtual production entries that tick like a real building.
    @Nullable
    private List<ContractEntry> activeContract = null;
    private final Map<Item, Integer> contractStock = new HashMap<>();

    private boolean medalClaimed = false;
    // Medal the village was founded with, player controlled villages only.
    @Nullable private MedalSnapshot foundingMedal = null;
    // Medal given to the village through its stock, one per village.
    @Nullable private MedalSnapshot receivedMedal = null;
    // The weight of the received medal is added once, when it can be computed.
    private boolean receivedWeightAdded = false;

    // Content of a Recognition Medal. The three id sets never overlap.
    public record MedalSnapshot(
        String namespace,
        String mainOrientation,
        String mainOrientationLabel,
        String currentOrientation,
        String currentOrientationLabel,
        String starterBuildingId,
        Set<String> buildingIds,
        Set<String> signatureIds,
        Set<String> violetIds,
        int weight,
        int baseWeight
    ) {
        public Set<String> allIds() {
            Set<String> ids = new HashSet<>(buildingIds);
            ids.addAll(signatureIds);
            ids.addAll(violetIds);
            return ids;
        }

        public CompoundTag toNbt() {
            CompoundTag tag = new CompoundTag();
            tag.putString("CultureNamespace", namespace);
            tag.putString("MainOrientation", mainOrientation);
            tag.putString("MainOrientationLabel", mainOrientationLabel);
            tag.putString("CurrentOrientation", currentOrientation);
            tag.putString("CurrentOrientationLabel", currentOrientationLabel);
            tag.putString("StarterBuildingId", starterBuildingId);
            tag.put("BuildingIds", toStringList(buildingIds));
            tag.put("SignatureIds", toStringList(signatureIds));
            tag.put("VioletIds", toStringList(violetIds));
            tag.putInt("Weight", weight);
            tag.putInt("BaseWeight", baseWeight);
            return tag;
        }

        public static MedalSnapshot fromNbt(CompoundTag tag) {
            return new MedalSnapshot(
                tag.getString("CultureNamespace"),
                tag.getString("MainOrientation"),
                tag.getString("MainOrientationLabel"),
                tag.getString("CurrentOrientation"),
                tag.getString("CurrentOrientationLabel"),
                tag.getString("StarterBuildingId"),
                toStringSet(tag, "BuildingIds"),
                toStringSet(tag, "SignatureIds"),
                toStringSet(tag, "VioletIds"),
                tag.getInt("Weight"),
                tag.getInt("BaseWeight")
            );
        }

        private static ListTag toStringList(Set<String> ids) {
            ListTag list = new ListTag();
            for (String id : ids) list.add(StringTag.valueOf(id));
            return list;
        }

        private static Set<String> toStringSet(CompoundTag tag, String key) {
            Set<String> ids = new HashSet<>();
            tag.getList(key, Tag.TAG_STRING).forEach(t -> ids.add(t.getAsString()));
            return ids;
        }
    }

    public record SignatureBuildingProgress(
        String defId, String iconItem,
        boolean accessible,
        boolean built, int currentLevel, int maxLevel, boolean maxed
    ) {}

    public Town() {
        this.cachedInventory = new TownInventory(buildings, reserveStock, this);
    }

    public PlacedBuilding registerBuilding(BlockPos worldPos, String defId, List<ConnectionPoint> connections, BoundingBox bb, Rotation rotation, List<BlockPos> obstaclePositions, @org.jetbrains.annotations.Nullable BlockPos entryPos) {
        PlacedBuilding placed = new PlacedBuilding(defId, worldPos, bb, rotation, obstaclePositions, entryPos);
        buildings.add(placed);
        occupiedBoxesDirty = true;
        // The connector this building was attached to, taken when its construction was assigned.
        ConnectionPoint taken = takenConnections.remove(worldPos);
        if (taken != null) placed.closedConnections.add(taken);
        for (ConnectionPoint cp : connections) addFreeConnection(cp, worldPos);
        // Connectors pointing into the new footprint cannot be used while the building stands.
        if (bb != null) {
            freeConnections.removeIf(cp -> {
                if (!bb.isInside(cp.pos().relative(cp.direction()))) return false;
                placed.closedConnections.add(cp);
                return true;
            });
        }
        return placed;
    }

    // Acquires the first free stand of standType across all buildings with the given defId.
    public @org.jetbrains.annotations.Nullable StandSlot acquireStand(String buildingDefId, String standType, java.util.UUID npcUuid) {
        for (PlacedBuilding building : buildings) {
            if (!building.defId.equals(buildingDefId)) continue;
            StandSlot slot = building.acquireStand(standType, npcUuid);
            if (slot != null) return slot;
        }
        return null;
    }

    // Releases any stand held by npcUuid across all buildings.
    public void releaseStand(java.util.UUID npcUuid) {
        for (PlacedBuilding building : buildings) {
            if (building.releaseStand(npcUuid)) return;
        }
    }

    public void addBlockedZone(BoundingBox bb) {
        blockedZones.add(bb);
        occupiedBoxesDirty = true;
    }

    public void addUnderConstruction(String defId, BlockPos pos, BoundingBox bb, Rotation rotation) {
        if (underConstruction.stream().noneMatch(e -> e.worldPos().equals(pos))) {
            underConstruction.add(new UnderConstructionEntry(defId, pos, bb, rotation));
            occupiedBoxesDirty = true;
        }
    }

    public void removeUnderConstruction(BlockPos pos) {
        underConstruction.removeIf(e -> e.worldPos().equals(pos));
        occupiedBoxesDirty = true;
    }

    public List<UnderConstructionEntry> getUnderConstructionBuildings() {
        return Collections.unmodifiableList(underConstruction);
    }

    // Returns the world bounding boxes of all placed buildings plus blocked zones plus in-progress builds.
    // Buildings from saves predating BB tracking have null bb - they are skipped.
    public List<BoundingBox> getOccupiedBoxes() {
        if (!occupiedBoxesDirty && cachedOccupiedBoxes != null) return cachedOccupiedBoxes;
        List<BoundingBox> all = new ArrayList<>();
        buildings.stream().map(b -> b.bb).filter(Objects::nonNull).forEach(all::add);
        all.addAll(blockedZones);
        underConstruction.stream().map(UnderConstructionEntry::bb).filter(Objects::nonNull).forEach(all::add);
        cachedOccupiedBoxes = all;
        occupiedBoxesDirty = false;
        return all;
    }

    // Transient meal delays: game time at which each NPC receives its "go eat" order. Not persisted.
    private final Map<UUID, Long> mealOrderTimes = new java.util.HashMap<>();

    public Map<UUID, Long> getMealOrderTimes() { return mealOrderTimes; }

    // Transient bed claims for the current night: NPC uuid -> bed head. Not persisted, rebuilt every night.
    private final Map<UUID, BlockPos> bedClaims = new java.util.HashMap<>();

    public Map<UUID, BlockPos> getBedClaims() { return bedClaims; }

    // Transient: day time seen at the previous meal check, used to detect that a feeding time was crossed.
    private long lastFoodClock = -1L;

    public long getLastFoodClock() { return lastFoodClock; }
    public void setLastFoodClock(long dayTime) { this.lastFoodClock = dayTime; }

    public void addFreeConnection(ConnectionPoint point, BlockPos sourcePos) {
        freeConnections.add(new ConnectionPoint(point.pos(), point.direction(), point.targetName(), cpInsertionCounter++, sourcePos));
    }

    // Takes a free connector for the construction starting at buildPos.
    public void useConnection(ConnectionPoint point, BlockPos buildPos) {
        freeConnections.remove(point);
        takenConnections.put(buildPos, point);
    }

    // Records a connector closed by a building generated with the village.
    public void closeConnection(PlacedBuilding building, ConnectionPoint point) {
        building.closedConnections.add(new ConnectionPoint(point.pos(), point.direction(), point.targetName(),
            cpInsertionCounter++, point.sourcePos()));
    }

    public List<ConnectionPoint> getAvailableConnectionPoints() {
        return Collections.unmodifiableList(freeConnections);
    }

    // Returns building defs available to build: the buildings of the town culture whose construction cost is met.
    public List<BuildingDef> getBuildableBuildings() {
        TownInventory inv = getTownInventory();
        return BuildingDataHandler.getAll(getCultureNamespace()).stream()
            .filter(def -> inv.hasStock(def.constructionCost))
            .toList();
    }

    // Computes committed weight: placed buildings + NewBuild entries in the player queue.
    // Queued-but-unplaced buildings are included so tryAddToConstructionQueue enforces the
    // cap against the full committed load, not just what is already physically in the world.
    public int getCurrentWeight() {
        int total = 0;
        for (PlacedBuilding b : buildings) {
            BuildingDef def = BuildingDataHandler.get(b.defId).orElse(null);
            if (def == null) continue;
            total += def.weight;
        }
        for (QueueEntry entry : queueState.getConstructionQueue()) {
            if (entry instanceof QueueEntry.NewBuild nb) {
                BuildingDef def = BuildingDataHandler.get(nb.defId()).orElse(null);
                if (def != null) total += def.weight;
            }
        }
        return total;
    }

    public int getCurrentEra()                              { return eraState.getCurrentEra(); }
    public String getCurrentEraPath()                       { return eraState.getCurrentEraPath(); }
    public String getCurrentOrientation()                   { return eraState.getCurrentOrientation(); }
    public String getMainOrientation()                      { return eraState.getMainOrientation(); }
    public String getCultureNamespace()                     { return eraState.getCultureNamespace(); }
    // Buildings unlocked by the eras of the village and by its medals.
    public Set<String> getUnlockedBuildingIds() {
        Set<String> ids = new HashSet<>(eraState.getUnlockedBuildingIds());
        if (foundingMedal != null) ids.addAll(foundingMedal.allIds());
        if (receivedMedal != null) ids.addAll(receivedMedal.allIds());
        return ids;
    }

    // Whether the catalog of the village lists this building. nextEraIds: the previews of the next era.
    public boolean isInCatalog(BuildingDef def, Set<String> gatedIds, Set<String> unlockedIds, Set<String> nextEraIds) {
        if (def.terrainMatching) return false;
        if ("town_center".equals(def.category)) return buildings.stream().anyMatch(b -> b.defId.equals(def.id));
        String culture = getCultureNamespace();
        if (!culture.isEmpty() && !def.namespace.equals(culture)) return unlockedIds.contains(def.id);
        return !gatedIds.contains(def.id) || unlockedIds.contains(def.id) || nextEraIds.contains(def.id);
    }

    public Set<String> getStandingBuildingIds() {
        Set<String> ids = new HashSet<>();
        for (PlacedBuilding b : buildings) ids.add(b.defId);
        return ids;
    }

    // What a player discovers by opening the hub: the buildings offered now, next era previews aside,
    // and the standing ones
    public Set<String> getDiscoverableBuildingIds() {
        Set<String> gatedIds = EraTransitionDataHandler.getAllGatedBuildingIds(getCultureNamespace());
        Set<String> unlockedIds = getUnlockedBuildingIds();
        Set<String> ids = getStandingBuildingIds();
        for (BuildingDef def : BuildingDataHandler.getAll()) {
            if (isInCatalog(def, gatedIds, unlockedIds, Set.of())) ids.add(def.id);
        }
        return ids;
    }

    // What a player masters by opening the hub: the buildings at max level of a player controlled village
    public Set<String> getMasteredBuildingIds() {
        Set<String> ids = new HashSet<>();
        if (!isPlayerControlled()) return ids;
        for (PlacedBuilding b : buildings) {
            BuildingDef def = BuildingDataHandler.get(b.defId).orElse(null);
            if (def != null && isAtMaxLevel(def, b.getUpgradeLevel())) ids.add(def.id);
        }
        return ids;
    }
    public int getCurrentMaxWeight()                        { return eraState.getCurrentMaxWeight(); }
    // A player controlled village has no era limit on upgrades.
    public int getCurrentMaxUpgradeLevel() {
        return isPlayerControlled() ? Integer.MAX_VALUE : eraState.getCurrentMaxUpgradeLevel();
    }

    public boolean isMedalClaimed()                   { return medalClaimed; }
    public void markMedalClaimed()                    { medalClaimed = true; }
    public boolean isMedalReceived()                  { return receivedMedal != null; }
    public @Nullable MedalSnapshot getReceivedMedal() { return receivedMedal; }
    // Medal of the Village Banner that founded the village, null for any other village
    public @Nullable MedalSnapshot getFoundingMedal() { return foundingMedal; }

    // Turns a new town into a player controlled village: no eras, the medal gives its buildings and weight.
    public void foundFromMedal(MedalSnapshot medal) {
        setAutonomyEnabled(false);
        foundingMedal = medal;
        eraState.addMaxWeight(medal.weight());
    }

    public void receiveMedal(MedalSnapshot medal) {
        receivedMedal = medal;
        addReceivedWeight();
    }

    // The medal this village would give now: the buildings standing in it, plus every violet it was given.
    public MedalSnapshot buildMedal() {
        Set<String> violetIds = new HashSet<>();
        if (foundingMedal != null) violetIds.addAll(foundingMedal.violetIds());
        if (receivedMedal != null) violetIds.addAll(receivedMedal.violetIds());
        Set<String> signatureIds = new HashSet<>();
        Set<String> buildingIds = new HashSet<>();
        for (PlacedBuilding b : buildings) {
            BuildingDef def = BuildingDataHandler.get(b.defId).orElse(null);
            // Town centers and roads never enter a medal.
            if (def == null || !isDemolishable(def)) continue;
            boolean maxed = isAtMaxLevel(def, b.getUpgradeLevel());
            if (maxed && isPlayerControlled()) violetIds.add(def.id);
            else if (!def.signature) buildingIds.add(def.id);
            else if (maxed) signatureIds.add(def.id);
        }
        buildingIds.removeAll(violetIds);
        signatureIds.removeAll(violetIds);
        Set<String> allIds = new HashSet<>(buildingIds);
        allIds.addAll(signatureIds);
        allIds.addAll(violetIds);
        int weight = weightOf(allIds);

        // A player controlled village keeps the orientations of its founding medal.
        if (foundingMedal != null) {
            return new MedalSnapshot(
                foundingMedal.namespace(),
                foundingMedal.mainOrientation(), foundingMedal.mainOrientationLabel(),
                foundingMedal.currentOrientation(), foundingMedal.currentOrientationLabel(),
                foundingMedal.starterBuildingId(),
                buildingIds, signatureIds, violetIds, weight, foundingMedal.baseWeight()
            );
        }

        String mainOri = eraState.getMainOrientation();
        EraDef rootDef = EraTransitionDataHandler.getEraDefByOrientation(mainOri);
        if (rootDef == null) {
            for (PlacedBuilding b : buildings) {
                EraDef candidate = EraTransitionDataHandler.getEraDefForStarter(b.defId);
                if (candidate != null) { rootDef = candidate; break; }
            }
        }
        String mainLabel = rootDef != null ? rootDef.orientationLabel : mainOri;
        String starterBuildingId = rootDef != null ? rootDef.starterBuildingId : "";
        int baseWeight = rootDef != null ? rootDef.initialMaxWeight : 0;

        String currentOri = eraState.getCurrentOrientation();
        String currentLabel = mainOri.equals(currentOri)
            ? mainLabel
            : EraTransitionDataHandler.getAll().stream()
                .filter(t -> t.nextOrientation.equals(currentOri))
                .map(t -> t.orientationLabel)
                .findFirst().orElse(currentOri);

        return new MedalSnapshot(
            eraState.getCultureNamespace(),
            mainOri, mainLabel,
            currentOri, currentLabel,
            starterBuildingId,
            buildingIds, signatureIds, violetIds, weight, baseWeight
        );
    }

    private static boolean isAtMaxLevel(BuildingDef def, int level) {
        return level >= Math.max(def.upgrades.size(), def.nbtLevels.size());
    }

    private static int weightOf(Set<String> ids) {
        return ids.stream()
            .mapToInt(id -> BuildingDataHandler.get(id).map(def -> def.weight).orElse(0))
            .sum();
    }

    // Adds the weight of the received medal buildings the village would not get otherwise.
    // An autonomous village waits until its branch is chosen.
    private void addReceivedWeight() {
        if (receivedMedal == null || receivedWeightAdded) return;
        Set<String> ids = receivedMedal.allIds();
        if (isPlayerControlled()) {
            if (foundingMedal != null) ids.removeAll(foundingMedal.allIds());
        } else {
            if (isBranchPending(getCurrentEra())) return;
            ids.retainAll(EraTransitionDataHandler.getAllGatedBuildingIds(getCultureNamespace()));
            ids.removeAll(getBranchBuildingIds());
        }
        eraState.addMaxWeight(weightOf(ids));
        receivedWeightAdded = true;
    }

    // True while a coming era transition can still change the orientation.
    private boolean isBranchPending(int era) {
        String orientation = getCurrentOrientation();
        for (EraTransitionDef t : EraTransitionDataHandler.getAvailableTransitions(era, orientation, getCultureNamespace())) {
            if (!t.nextOrientation.isEmpty() && !t.nextOrientation.equals(orientation)) return true;
            if (isBranchPending(era + 1)) return true;
        }
        return false;
    }

    // Every building the village unlocked or will unlock through its own eras, once its branch is chosen.
    private Set<String> getBranchBuildingIds() {
        Set<String> ids = new HashSet<>(eraState.getUnlockedBuildingIds());
        for (int era = getCurrentEra(); ; era++) {
            List<EraTransitionDef> next = EraTransitionDataHandler.getAvailableTransitions(
                era, getCurrentOrientation(), getCultureNamespace());
            if (next.isEmpty()) return ids;
            next.forEach(t -> ids.addAll(t.unlockedBuildingIds));
        }
    }

    public List<SignatureBuildingProgress> getSignatureBuildingProgress() {
        String ns = eraState.getCultureNamespace();
        int currentEra = eraState.getCurrentEra();
        Set<String> unlocked = getUnlockedBuildingIds();

        Set<String> reachableFuture = new HashSet<>();
        if (!isPlayerControlled()) {
            for (EraTransitionDef t : EraTransitionDataHandler.getAll()) {
                if (!t.namespace.equals(ns)) continue;
                if (t.fromEra < currentEra) continue;
                reachableFuture.addAll(t.unlockedBuildingIds);
            }
        }

        Set<String> visible = new HashSet<>(unlocked);
        visible.addAll(reachableFuture);

        return BuildingDataHandler.getAll(ns).stream()
            .filter(def -> def.signature && visible.contains(def.id))
            .map(def -> {
                int maxLevel = Math.max(def.upgrades.size(), def.nbtLevels.size());
                int current = buildings.stream()
                    .filter(b -> b.defId.equals(def.id))
                    .mapToInt(PlacedBuilding::getUpgradeLevel)
                    .max().orElse(-1);
                boolean built = current >= 0;
                boolean accessible = unlocked.contains(def.id) || built;
                boolean maxed = built && isAtMaxLevel(def, current);
                return new SignatureBuildingProgress(def.id, def.iconItem, accessible, built, current, maxLevel, maxed);
            })
            .toList();
    }
    public List<BoundingBox> getBlockedZones()              { return Collections.unmodifiableList(blockedZones); }
    // A building is busy while a builder slot holds an upgrade or repair state for it. Derived from the
    // persisted activeBuilds so it survives sleep, meals, restarts and builder replacement.
    public boolean isUnderUpgrade(BlockPos pos) {
        for (ActiveBuildState s : queueState.getActiveBuilds().values()) {
            if (s.fromLevel() != -1 && s.fromLevel() != ActiveBuildState.DEMOLITION && s.placementPos().equals(pos)) return true;
        }
        return false;
    }
    // True when any builder slot already holds the given queue entry (new build, upgrade or repair).
    public boolean isQueueEntryAssigned(long entryId) {
        if (entryId < 0) return false;
        for (ActiveBuildState s : queueState.getActiveBuilds().values()) {
            if (s.queueEntryId() == entryId) return true;
        }
        return false;
    }
    // Sets the culture, derives the orientation from the placed starter building, seeds the limits from the
    // matched era 0 data file and gives the town its first builder.
    public void initFromEraDef(String culture) {
        eraState.setCultureNamespace(culture);
        if (eraState.getCurrentOrientation().isEmpty()) {
            for (PlacedBuilding b : buildings) {
                EraDef eraDef = EraTransitionDataHandler.getEraDefForStarter(b.defId);
                if (eraDef != null) {
                    eraState.setCurrentOrientation(eraDef.orientation);
                    break;
                }
            }
        }
        eraState.initFromEraDef();
        npcState.incrementTargetNpcCount(getBuilderJobId());
    }
    // Job id of the builder of this culture.
    public String getBuilderJobId() { return Ids.of(getCultureNamespace(), "builder"); }
    // A player controlled village has no eras.
    public List<EraTransitionDef> getAvailableTransitions() {
        return isPlayerControlled() ? List.of() : eraState.getAvailableTransitions();
    }

    // Returns true if all prereqs for the given era transition are satisfied.
    public boolean meetsEraTransitionPrereqs(EraTransitionDef t) {
        int w = getCurrentWeight();
        if (w > getCurrentMaxWeight()) return false;
        if (t.requiredResidents > 0 && eraState.getActiveResidents() < t.requiredResidents) return false;
        for (BuildingDef.BuildingRequirement req : t.requiredBuildings) {
            long count = buildings.stream().filter(b -> b.defId.equals(req.defId())).count();
            if (count < req.count()) return false;
        }
        if (!getTownInventory().hasStock(t.resourceCost)) return false;
        return true;
    }

    // Performs the era transition identified by pathId. Returns true if successful.
    public boolean advanceEra(String pathId) {
        EraTransitionDef t = EraTransitionDataHandler.get(pathId).orElse(null);
        if (t == null) return false;
        List<EraTransitionDef> available = getAvailableTransitions();
        if (available.stream().noneMatch(a -> a.id.equals(pathId))) return false;
        if (!meetsEraTransitionPrereqs(t)) return false;
        getTownInventory().removeStock(t.resourceCost);
        eraState.setCurrentEra(eraState.getCurrentEra() + 1);
        eraState.addMaxWeight(t.weightCapIncrease);
        if (t.maxUpgradeLevel > 0) eraState.setCurrentMaxUpgradeLevel(Math.max(eraState.getCurrentMaxUpgradeLevel(), t.maxUpgradeLevel));
        eraState.setCurrentEraPath(t.id);
        if (!t.nextOrientation.isEmpty()) eraState.setCurrentOrientation(t.nextOrientation);
        eraState.addUnlockedBuildingIds(t.unlockedBuildingIds);
        t.unlockNpcCounts.forEach((jobId, count) ->
            npcState.addTargetNpcCount(jobId, count));
        if (!t.autoUpgradeIds.isEmpty()) {
            for (PlacedBuilding b : buildings) {
                if (t.autoUpgradeIds.contains(b.defId)) {
                    forceQueueUpgrade(b.worldPos);
                }
            }
        }
        addReceivedWeight();
        return true;
    }

    public List<String> getBoostedBuildingIds() { return eraState.getBoostedBuildingIds(); }

    // Called by the NPC after a NewBuild placement succeeds.
    // Stamps the orientation bonus multiplier onto the building if its defId is boosted.
    public void onBuildingPlaced(String defId) {
        if (buildings.isEmpty()) return;
        String orientation = eraState.getCurrentOrientation();
        if (orientation.isEmpty()) return;
        EraDef era = EraTransitionDataHandler.getEraDefByOrientation(orientation);
        if (era == null || !era.boostedBuildings.contains(defId)) return;
        buildings.get(buildings.size() - 1).setInstanceProductionMultiplier(era.boostMultiplier);
    }

    // Computed aggregate view: buildings + floating reserve + contract stock
    public TownInventory getTownInventory() {
        return cachedInventory;
    }

    public @Nullable List<ContractEntry> getActiveContract() { return activeContract; }

    public void setActiveContract(List<ContractEntry> entries) {
        this.activeContract = entries;
        this.contractStock.clear();
    }

    public void clearContract() {
        this.activeContract = null;
        contractStock.forEach((item, amount) -> reserveStock.merge(item, amount, Integer::sum));
        this.contractStock.clear();
    }

    public Map<Item, Integer> getContractStock() { return contractStock; }

    public void addContractStock(Item item, int amount) {
        contractStock.merge(item, amount, Integer::sum);
    }

    public void removeContractStock(Item item, int amount) {
        int current = contractStock.getOrDefault(item, 0);
        int remaining = current - amount;
        if (remaining <= 0) contractStock.remove(item);
        else contractStock.put(item, remaining);
    }

    // Player command injection - into first building if available, otherwise into reserve
    public void addStock(Item item, int quantity) {
        if (!buildings.isEmpty()) {
            buildings.get(0).forceAdd(item, quantity);
        } else {
            reserveStock.merge(item, quantity, Integer::sum);
        }
    }

    // Returns {NWCorner, SECorner} as BlockPos array derived from all occupied boxes.
    // Y is set to 0 - the map is purely 2D (XZ plane). Returns null if no boxes exist.
    public BlockPos[] getMapBounds() {
        List<BoundingBox> boxes = getOccupiedBoxes();
        if (boxes.isEmpty()) return null;
        int minX = boxes.stream().mapToInt(BoundingBox::minX).min().getAsInt();
        int minZ = boxes.stream().mapToInt(BoundingBox::minZ).min().getAsInt();
        int maxX = boxes.stream().mapToInt(BoundingBox::maxX).max().getAsInt();
        int maxZ = boxes.stream().mapToInt(BoundingBox::maxZ).max().getAsInt();
        return new BlockPos[]{ new BlockPos(minX, 0, minZ), new BlockPos(maxX, 0, maxZ) };
    }

    // -------------------------------------------------------------------------
    // Player construction queue
    // -------------------------------------------------------------------------

    public List<QueueEntry> getConstructionQueue()              { return queueState.getConstructionQueue(); }
    public int findQueueIndex(long entryId)                     { return queueState.findQueueIndex(entryId); }
    public void consumeQueueEntry(QueueEntry entry)             { queueState.consumeQueueEntry(entry); }
    public void markWorkChanged()                               { queueState.markWorkChanged(); }
    public boolean consumeWorkChanged()                         { return queueState.consumeWorkChanged(); }
    public String getNextAutoBuildTarget(List<EraTransitionDef.AutoBuildEntry> seq) { return queueState.getNextAutoBuildTarget(seq, buildings); }

    // Returns false if the NewBuild entry cannot be added: queue full, weight cap exceeded,
    // prerequisites unmet, or insufficient stock (depending on which checks are requested).
    private boolean canAddNewBuild(BuildingDef def, boolean checkWeight, boolean checkPrereqs, boolean checkStock) {
        if (queueState.getConstructionQueue().size() >= TownQueueState.QUEUE_CAPACITY) return false;
        if (checkWeight && getCurrentWeight() + def.weight > getCurrentMaxWeight()) return false;
        if (checkPrereqs && !meetsPrerequisites(def)) return false;
        if (checkStock && !getTownInventory().hasStock(def.constructionCost)) return false;
        return true;
    }

    // Deducts cost from inventory (unless planned), reserves it in the queue slot, and appends a NewBuild entry.
    private void enqueueNewBuild(BuildingDef def, boolean locked, boolean planned, boolean residentTrack) {
        if (!planned) {
            getTownInventory().removeStock(def.constructionCost);
            queueState.reserveStock(def.constructionCost);
        }
        queueState.addEntry(new QueueEntry.NewBuild(queueState.nextEntryId(), def.id, locked, planned, residentTrack));
    }

    // False for a building gated behind an era transition that the town has not unlocked yet.
    public boolean isBuildingUnlocked(String defId) {
        return !EraTransitionDataHandler.getAllGatedBuildingIds(getCultureNamespace()).contains(defId)
            || getUnlockedBuildingIds().contains(defId);
    }

    // Checks affordability (available stock minus already-reserved amounts), reserves resources,
    // and appends a NewBuild entry to the queue. Returns false if locked, unaffordable or queue is full.
    public boolean tryAddToConstructionQueue(String defId) {
        BuildingDef def = BuildingDataHandler.get(defId).orElse(null);
        if (def == null || !isBuildingUnlocked(defId) || !canAddNewBuild(def, true, false, true)) return false;
        enqueueNewBuild(def, false, false, false);
        return true;
    }

    // Like tryAddToConstructionQueue but marks the entry locked (autonomy-injected).
    // Locked entries cannot be removed by the player and are tracked by EraManager.
    public boolean tryAddToConstructionQueueLocked(String defId) {
        BuildingDef def = BuildingDataHandler.get(defId).orElse(null);
        if (def == null || !canAddNewBuild(def, true, false, true)) return false;
        enqueueNewBuild(def, true, false, false);
        return true;
    }

    // Adds a locked planned entry for the given building without reserving stock.
    // The builder will skip it; EraManager promotes it once resources become available.
    public boolean tryAddPlannedEntry(String defId) {
        BuildingDef def = BuildingDataHandler.get(defId).orElse(null);
        if (def == null || !canAddNewBuild(def, true, true, false)) return false;
        enqueueNewBuild(def, true, true, false);
        return true;
    }

    // Promotes a planned entry to a real locked entry by reserving its stock.
    // Returns false if no planned entry for defId exists or stock is insufficient.
    public boolean tryPromotePlannedEntry(String defId) {
        BuildingDef def = BuildingDataHandler.get(defId).orElse(null);
        if (def == null) return false;
        TownInventory inv = getTownInventory();
        if (!inv.hasStock(def.constructionCost)) return false;
        if (!queueState.promotePlannedEntry(defId)) return false;
        inv.removeStock(def.constructionCost);
        queueState.reserveStock(def.constructionCost);
        return true;
    }

    // Counts placed residents plus residents pending from resident-track queue entries.
    public int computeEffectiveResidents() {
        int total = getTotalResidents();
        for (QueueEntry e : getConstructionQueue()) {
            if (e instanceof QueueEntry.NewBuild nb && nb.residentTrack()) {
                BuildingDef def = BuildingDataHandler.get(nb.defId()).orElse(null);
                if (def != null) total += def.residents;
            }
        }
        return total;
    }

    // Reserves stock and injects a resident-track locked entry (slot R, stock ready).
    public boolean tryAddLockedResidentEntry(String defId) {
        BuildingDef def = BuildingDataHandler.get(defId).orElse(null);
        if (def == null || !canAddNewBuild(def, true, true, true)) return false;
        enqueueNewBuild(def, true, false, true);
        return true;
    }

    // Injects a resident-track planned entry (slot R, stock not yet available).
    public boolean tryAddPlannedResidentEntry(String defId) {
        BuildingDef def = BuildingDataHandler.get(defId).orElse(null);
        if (def == null || !canAddNewBuild(def, true, true, false)) return false;
        enqueueNewBuild(def, true, true, true);
        return true;
    }

    // Promotes a resident-planned entry for defId once stock is available.
    // Structurally identical to tryPromotePlannedEntry -- delegates to it.
    public boolean tryPromoteResidentEntry(String defId) {
        return tryPromotePlannedEntry(defId);
    }

    public QueueEntry.NewBuild getPlannedResidentEntry()  { return queueState.findPlannedResidentEntry(); }
    public boolean hasRealResidentLockedEntry()           { return queueState.hasRealResidentLockedEntry(); }

    // -- Autonomy upgrade slot (slot U) --

    // Reserves stock and injects a locked Upgrade entry for the autonomy upgrade slot.
    public boolean tryAddLockedUpgradeEntry(BlockPos worldPos) {
        PlacedBuilding building = buildings.stream().filter(b -> b.worldPos.equals(worldPos)).findFirst().orElse(null);
        if (building == null) return false;
        if (isDemolitionQueued(worldPos)) return false;
        BuildingDef def = BuildingDataHandler.get(building.defId).orElse(null);
        if (def == null || (def.upgrades.isEmpty() && def.nbtLevels.isEmpty())) return false;
        int effectiveLevel = building.getUpgradeLevel();
        if (effectiveLevel >= getCurrentMaxUpgradeLevel()) return false;
        int maxLevel = Math.max(def.upgrades.size(), def.nbtLevels.size());
        if (effectiveLevel >= maxLevel) return false;
        if (queueState.getConstructionQueue().size() >= TownQueueState.QUEUE_CAPACITY) return false;
        List<ItemCost> cost = effectiveLevel < def.upgrades.size() ? def.upgrades.get(effectiveLevel).upgradeCost() : List.of();
        TownInventory inv = getTownInventory();
        if (!inv.hasStock(cost)) return false;
        inv.removeStock(cost);
        queueState.reserveStock(cost);
        queueState.addEntry(new QueueEntry.Upgrade(queueState.nextEntryId(), building.defId, worldPos, effectiveLevel, true, false, false));
        return true;
    }

    // Injects a planned (no stock reserved) locked Upgrade entry for the autonomy upgrade slot.
    public boolean tryAddPlannedUpgradeEntry(BlockPos worldPos) {
        PlacedBuilding building = buildings.stream().filter(b -> b.worldPos.equals(worldPos)).findFirst().orElse(null);
        if (building == null) return false;
        if (isDemolitionQueued(worldPos)) return false;
        BuildingDef def = BuildingDataHandler.get(building.defId).orElse(null);
        if (def == null || (def.upgrades.isEmpty() && def.nbtLevels.isEmpty())) return false;
        int effectiveLevel = building.getUpgradeLevel();
        if (effectiveLevel >= getCurrentMaxUpgradeLevel()) return false;
        int maxLevel = Math.max(def.upgrades.size(), def.nbtLevels.size());
        if (effectiveLevel >= maxLevel) return false;
        if (queueState.getConstructionQueue().size() >= TownQueueState.QUEUE_CAPACITY) return false;
        queueState.addEntry(new QueueEntry.Upgrade(queueState.nextEntryId(), building.defId, worldPos, effectiveLevel, true, true, false));
        return true;
    }

    // Promotes the planned autonomous upgrade entry to real once stock is available.
    public boolean tryPromotePlannedUpgrade() {
        QueueEntry.Upgrade planned = queueState.findPlannedAutonomousUpgrade();
        if (planned == null) return false;
        BuildingDef def = BuildingDataHandler.get(planned.defId()).orElse(null);
        if (def == null) return false;
        List<ItemCost> cost = planned.fromLevel() < def.upgrades.size()
            ? def.upgrades.get(planned.fromLevel()).upgradeCost() : List.of();
        TownInventory inv = getTownInventory();
        if (!inv.hasStock(cost)) return false;
        if (!queueState.promoteAutonomousUpgradeEntry()) return false;
        inv.removeStock(cost);
        queueState.reserveStock(cost);
        return true;
    }

    public QueueEntry.Upgrade getPlannedAutonomousUpgrade()   { return queueState.findPlannedAutonomousUpgrade(); }
    public boolean hasRealAutonomousUpgradeEntry()            { return queueState.hasRealAutonomousUpgradeEntry(); }
    public int countLockedUpgradeBuildings()                  { return queueState.countLockedUpgradeBuildings(); }

    // Removes all locked NewBuild entries whose defId is absent from newSequence.
    // Called when the player switches the autonomy path so orphaned locks are cancelled.
    public void cancelOrphanedLockedEntries(List<EraTransitionDef.AutoBuildEntry> newSequence) {
        Map<Item, Integer> refunds = queueState.cancelOrphanedLockedEntries(newSequence);
        refunds.forEach((item, qty) -> reserveStock.merge(item, qty, Integer::sum));
    }

    public boolean isAutonomyEnabled()                  { return eraState.isAutonomyEnabled(); }
    public void setAutonomyEnabled(boolean v)           { eraState.setAutonomyEnabled(v); }
    public boolean isPlayerControlled()                 { return !eraState.isAutonomyEnabled(); }
    public FeatureGates getFeatureGates() { return FeatureGateDataHandler.get(getCultureNamespace()); }
    public boolean isLocked(FeatureGates.Feature feature) {
        return getFeatureGates().lock(feature, getCurrentEra(), isPlayerControlled()) != null;
    }
    public int getOpenTradeSlots() { return getFeatureGates().openTradeSlots(getCurrentEra(), isPlayerControlled()); }
    public boolean isAutoUpgradeEnabled()               { return eraState.isAutoUpgradeEnabled(); }
    public void setAutoUpgradeEnabled(boolean v)        { eraState.setAutoUpgradeEnabled(v); }
    public int getBuildPriority()                       { return eraState.getBuildPriority(); }
    public void setBuildPriority(int v)                 { eraState.setBuildPriority(v); markWorkChanged(); }
    public String getAutonomyChosenTransitionId()       { return eraState.getAutonomyChosenTransitionId(); }
    public void setAutonomyChosenTransitionId(String v) { eraState.setAutonomyChosenTransitionId(v); }

    // Checks affordability and appends an Upgrade entry to the queue.
    // Returns false if: building not found, already at max level, upgrade already pending,
    // queue full, or insufficient stock. Only one upgrade per building can be queued at a time.
    public boolean tryQueueUpgrade(BlockPos worldPos) {
        PlacedBuilding building = null;
        for (PlacedBuilding b : buildings) {
            if (b.worldPos.equals(worldPos)) { building = b; break; }
        }
        if (building == null) return false;
        if (isDemolitionQueued(worldPos)) return false;

        BuildingDef def = BuildingDataHandler.get(building.defId).orElse(null);
        if (def == null || (def.upgrades.isEmpty() && def.nbtLevels.isEmpty())) return false;

        // Block if an upgrade for this building is already pending in the queue.
        for (QueueEntry entry : queueState.getConstructionQueue()) {
            if (entry instanceof QueueEntry.Upgrade u && u.buildingWorldPos().equals(worldPos)) {
                return false;
            }
        }

        int effectiveLevel = building.getUpgradeLevel();
        if (effectiveLevel >= getCurrentMaxUpgradeLevel()) return false;
        int maxLevel = Math.max(def.upgrades.size(), def.nbtLevels.size());
        if (effectiveLevel >= maxLevel) return false;
        if (queueState.getConstructionQueue().size() >= TownQueueState.QUEUE_CAPACITY) return false;

        // Visual-only upgrades (nbt_levels only, no stat upgrades) are free -- cost already paid by era advance.
        List<ItemCost> cost = effectiveLevel < def.upgrades.size()
            ? def.upgrades.get(effectiveLevel).upgradeCost()
            : List.of();
        TownInventory inv = getTownInventory();
        if (!inv.hasStock(cost)) return false;

        inv.removeStock(cost);
        queueState.reserveStock(cost);
        queueState.addEntry(new QueueEntry.Upgrade(queueState.nextEntryId(), building.defId, worldPos, effectiveLevel, false, false, false));
        return true;
    }

    // Queues a repair task for a building whose world state diverges from its stored template.
    // Free (no cost). Returns false if: not found, under upgrade, already has repair/upgrade queued,
    // queue full, or world scan finds zero mismatches.
    public boolean tryQueueRepair(BlockPos worldPos, ServerLevel level) {
        PlacedBuilding building = buildings.stream()
            .filter(b -> b.worldPos.equals(worldPos)).findFirst().orElse(null);
        if (building == null) return false;
        if (isDemolitionQueued(worldPos)) return false;

        BuildingDef def = BuildingDataHandler.get(building.defId).orElse(null);
        if (def == null) return false;

        if (isUnderUpgrade(worldPos)) return false;

        for (QueueEntry entry : queueState.getConstructionQueue()) {
            if (entry instanceof QueueEntry.Repair r && r.buildingWorldPos().equals(worldPos)) return false;
            if (entry instanceof QueueEntry.Upgrade u && u.buildingWorldPos().equals(worldPos)) return false;
        }

        if (queueState.getConstructionQueue().size() >= TownQueueState.QUEUE_CAPACITY) return false;

        int upgradeLevel = building.getUpgradeLevel();
        ResourceLocation nbtPath = (upgradeLevel == 0)
            ? def.nbt
            : (upgradeLevel - 1 < def.nbtLevels.size() ? def.nbtLevels.get(upgradeLevel - 1).nbt() : null);
        if (nbtPath == null) return false;

        Optional<StructureTemplate> templateOpt = level.getStructureManager().get(nbtPath);
        if (templateOpt.isEmpty()) return false;

        List<SchematicBlock> templateBlocks = SchematicReader.readSortedBlocks(templateOpt.get(), building.rotation).blocks();
        boolean anyMismatch = templateBlocks.stream().anyMatch(b ->
            !level.getBlockState(building.worldPos.offset(b.localPos())).equals(b.state()));
        if (!anyMismatch) return false;

        queueState.addEntry(new QueueEntry.Repair(queueState.nextEntryId(), def.id, worldPos));
        return true;
    }

    // Free upgrade bypassing resource check -- cost absorbed by era transition.
    // Still verifies: building exists, not at max level, queue not full.
    public boolean forceQueueUpgrade(BlockPos worldPos) {
        PlacedBuilding building = null;
        for (PlacedBuilding b : buildings) {
            if (b.worldPos.equals(worldPos)) { building = b; break; }
        }
        if (building == null) return false;
        if (isDemolitionQueued(worldPos)) return false;

        BuildingDef def = BuildingDataHandler.get(building.defId).orElse(null);
        if (def == null || (def.upgrades.isEmpty() && def.nbtLevels.isEmpty())) return false;

        int effectiveLevel = building.getUpgradeLevel();
        for (QueueEntry entry : queueState.getConstructionQueue()) {
            if (entry instanceof QueueEntry.Upgrade u && u.buildingWorldPos().equals(worldPos)) {
                effectiveLevel++;
            }
        }

        int maxLevel = Math.max(def.upgrades.size(), def.nbtLevels.size());
        if (effectiveLevel >= maxLevel) return false;
        if (queueState.getConstructionQueue().size() >= TownQueueState.QUEUE_CAPACITY) return false;

        queueState.addEntry(new QueueEntry.Upgrade(queueState.nextEntryId(), building.defId, worldPos, effectiveLevel, true, false, true));
        return true;
    }

    // Removes entry at index, restoring its reserved resources to the floating reserve.
    // Locked entries (autonomy-injected) and started demolitions cannot be removed by the player.
    public boolean removeFromConstructionQueue(int index) {
        if (index < 0 || index >= queueState.getConstructionQueue().size()) return false;
        QueueEntry entry = queueState.getConstructionQueue().get(index);
        if (entry.locked()) return false;
        if (entry instanceof QueueEntry.Demolish demolish) {
            if (demolish.started()) return false;
            queueState.clearActiveBuildOf(demolish.entryId());
        }
        popAndRefund(index);
        return true;
    }

    private void popAndRefund(int index) {
        List<ItemCost> refund = queueState.popEntry(index);
        for (ItemCost cost : refund) {
            int reserved = queueState.getQueueReservedStock().getOrDefault(cost.item(), 0);
            int toRestore = Math.min(reserved, cost.amount());
            if (toRestore > 0) {
                queueState.getQueueReservedStock().put(cost.item(), reserved - toRestore);
                reserveStock.merge(cost.item(), toRestore, Integer::sum);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Demolition
    // -------------------------------------------------------------------------

    public static boolean isDemolishable(BuildingDef def) {
        return !def.terrainMatching && !"town_center".equals(def.category);
    }

    public @Nullable PlacedBuilding findBuilding(BlockPos worldPos) {
        return buildings.stream().filter(b -> b.worldPos.equals(worldPos)).findFirst().orElse(null);
    }

    public @Nullable PlacedBuilding findDemolitionSite(BlockPos worldPos) {
        return demolitionSites.stream().filter(b -> b.worldPos.equals(worldPos)).findFirst().orElse(null);
    }

    public boolean isDemolitionQueued(BlockPos worldPos) {
        return queueState.getConstructionQueue().stream()
            .anyMatch(e -> e instanceof QueueEntry.Demolish d && d.buildingWorldPos().equals(worldPos));
    }

    // True while any builder slot works at this position: first construction, upgrade, repair or demolition.
    public boolean hasActiveBuildAt(BlockPos worldPos) {
        return queueState.getActiveBuilds().values().stream().anyMatch(s -> s.placementPos().equals(worldPos));
    }

    // Targets a placed building or a first construction. Waiting upgrades and repairs of the target leave the
    // queue, the ones a builder works on are finished first.
    public boolean tryQueueDemolition(BlockPos worldPos) {
        PlacedBuilding building = findBuilding(worldPos);
        String defId = building != null ? building.defId : underConstruction.stream()
            .filter(e -> e.worldPos().equals(worldPos))
            .map(UnderConstructionEntry::defId)
            .findFirst().orElse(null);
        if (defId == null) return false;
        BuildingDef def = BuildingDataHandler.get(defId).orElse(null);
        if (def == null || !isDemolishable(def) || isDemolitionQueued(worldPos)) return false;
        if (queueState.getConstructionQueue().size() >= TownQueueState.QUEUE_CAPACITY) return false;
        for (int i = queueState.getConstructionQueue().size() - 1; i >= 0; i--) {
            QueueEntry entry = queueState.getConstructionQueue().get(i);
            boolean targetsIt = (entry instanceof QueueEntry.Upgrade u && u.buildingWorldPos().equals(worldPos))
                || (entry instanceof QueueEntry.Repair r && r.buildingWorldPos().equals(worldPos));
            if (targetsIt && !isQueueEntryAssigned(entry.entryId())) popAndRefund(i);
        }
        queueState.addEntry(new QueueEntry.Demolish(queueState.nextEntryId(), defId, worldPos, false));
        return true;
    }

    // The builder reached the site: from now on the building counts for nothing. Its place stays occupied.
    public void startDemolition(long entryId, PlacedBuilding building) {
        BuildingDef def = BuildingDataHandler.get(building.defId).orElseThrow();
        buildings.remove(building);
        demolitionSites.add(building);
        addUnderConstruction(building.defId, building.worldPos, building.bb, building.rotation);
        building.takeStock().forEach((item, qty) -> reserveStock.merge(item, qty, Integer::sum));
        getTownInventory().addStock(def.costOfLevel(building.getUpgradeLevel()));
        setActiveResidents(Math.min(getActiveResidents(), getTotalResidents()));
        queueState.markDemolitionStarted(entryId);
    }

    public void finishDemolition(PlacedBuilding site) {
        demolitionSites.remove(site);
        removeUnderConstruction(site.worldPos);
        releaseConnections(site);
    }

    // The connectors of the demolished building disappear. The ones its arrival closed come back
    // when the piece providing them still stands.
    private void releaseConnections(PlacedBuilding gone) {
        Predicate<ConnectionPoint> fromGone = c -> c.sourcePos().equals(gone.worldPos);
        freeConnections.removeIf(fromGone);
        takenConnections.values().removeIf(fromGone);
        buildings.forEach(b -> b.closedConnections.removeIf(fromGone));
        demolitionSites.forEach(b -> b.closedConnections.removeIf(fromGone));
        for (ConnectionPoint closed : gone.closedConnections) {
            if (findBuilding(closed.sourcePos()) == null) continue;
            if (freeConnections.stream().noneMatch(c -> c.pos().equals(closed.pos()))) freeConnections.add(closed);
        }
    }

    public void removeNpcSlot(String jobId, int slot) { npcState.removeNpc(jobId, slot); }

    // Sums resolved residents (including upgrade bonuses) for all placed buildings.
    public int getTotalResidents() {
        int total = 0;
        for (PlacedBuilding b : buildings) {
            BuildingDef def = BuildingDataHandler.get(b.defId).orElse(null);
            if (def == null) continue;
            total += def.resolveAtLevel(b.getUpgradeLevel()).resolvedResidents();
        }
        return total;
    }

    // Computes total food units demanded per day across all residential and herd buildings (unrounded float).
    public float computeTotalFoodDemandFloat() {
        float total = 0f;
        for (PlacedBuilding b : buildings) {
            BuildingDef def = BuildingDataHandler.get(b.defId).orElse(null);
            if (def == null) continue;
            BuildingDef.ResolvedBuildingStats stats = def.resolveAtLevel(b.getUpgradeLevel());
            if (stats.resolvedResidents() > 0) {
                total += stats.resolvedResidents() * FoodRegistry.getUnitsPerResident(getCultureNamespace());
            }
            int effectiveAnimals = stats.resolvedMaxHerds() > 0 ? stats.resolvedMaxHerds() : stats.resolvedHerd();
            if (effectiveAnimals > 0) {
                total += effectiveAnimals * FoodRegistry.getUnitsPerAnimal(getCultureNamespace());
            }
        }
        return total;
    }

    // Sums resolved herd count across all placed buildings.
    public int getTotalHerd() {
        int total = 0;
        for (PlacedBuilding b : buildings) {
            BuildingDef def = BuildingDataHandler.get(b.defId).orElse(null);
            if (def == null) continue;
            total += def.resolveAtLevel(b.getUpgradeLevel()).resolvedHerd();
        }
        return total;
    }

    // Sums resolved herd count for buildings whose herd was fed at last dawn.
    public int getActiveHerd() {
        int total = 0;
        for (PlacedBuilding b : buildings) {
            BuildingDef def = BuildingDataHandler.get(b.defId).orElse(null);
            if (def == null) continue;
            int h = def.resolveAtLevel(b.getUpgradeLevel()).resolvedHerd();
            if (h > 0 && b.isHerdFed()) total += h;
        }
        return total;
    }

    public int getActiveResidents()         { return eraState.getActiveResidents(); }
    public void setActiveResidents(int v)   { eraState.setActiveResidents(v); }

    // Village wide production multiplier: 1 + the bonuses of the buildings whose resident requirement is met.
    public double getProductionMultiplier() {
        double bonus = 0.0;
        for (PlacedBuilding b : buildings) {
            BuildingDef def = BuildingDataHandler.get(b.defId).orElse(null);
            if (def == null) continue;
            if (def.requiredResidents <= 0 || getActiveResidents() >= def.requiredResidents) {
                bonus += b.resolvedProductionBonus(def);
            }
        }
        return 1.0 + bonus;
    }

    // Returns true if all prerequisites of the given def are currently satisfied.
    // Uses activeResidents (fed population) instead of total residents.
    public boolean meetsPrerequisites(BuildingDef def) {
        if (def.requiredResidents > 0 && eraState.getActiveResidents() < def.requiredResidents) return false;
        for (BuildingDef.BuildingRequirement req : def.requiredBuildings) {
            long count = buildings.stream().filter(b -> b.defId.equals(req.defId())).count();
            if (count < req.count()) return false;
        }
        return true;
    }

    // Returns hub data: map + era + catalog + stock + queue + summary + quests.
    public CompoundTag getHubData(BlockPos anchorPos, ServerLevel level) {
        return new TownHubDataBuilder(this, level).buildHubData(anchorPos);
    }

    // -------------------------------------------------------------------------
    // Targeted serialization helpers (used by targeted S2C packets)
    // -------------------------------------------------------------------------

    public CompoundTag getStockUpdateData(BlockPos anchorPos) {
        return new TownHubDataBuilder(this, null).buildStockUpdateData(anchorPos);
    }

    public CompoundTag getBuildingListData(BlockPos anchorPos) {
        return new TownHubDataBuilder(this, null).buildBuildingListData(anchorPos);
    }

    public CompoundTag getQuestUpdateData(BlockPos anchorPos) {
        return new TownHubDataBuilder(this, null).buildQuestUpdateData(anchorPos);
    }

    public CompoundTag getEraUpdateData(BlockPos anchorPos) {
        return new TownHubDataBuilder(this, null).buildEraUpdateData(anchorPos);
    }

    public CompoundTag getCitizenUpdateData(BlockPos anchorPos, ServerLevel level) {
        return new TownHubDataBuilder(this, level).buildCitizenUpdateData(anchorPos);
    }

    // -------------------------------------------------------------------------
    // Quest management
    // -------------------------------------------------------------------------

    // -------------------------------------------------------------------------
    // Activity log
    // -------------------------------------------------------------------------

    public void addLogEntry(TownLogEntry entry) {
        if (activityLog.size() >= LOG_MAX) activityLog.pollFirst();
        activityLog.addLast(entry);
    }

    public List<TownLogEntry> getActivityLog() {
        return List.copyOf(activityLog);
    }

    public void addChatSubscriber(UUID playerId)    { chatSubscribers.add(playerId); }
    public void removeChatSubscriber(UUID playerId) { chatSubscribers.remove(playerId); }
    public boolean isChatSubscriber(UUID playerId)  { return chatSubscribers.contains(playerId); }
    public Set<UUID> getChatSubscribers()           { return Collections.unmodifiableSet(chatSubscribers); }

    public List<Quest> getActiveQuests()                    { return questState.getActiveQuests(); }
    public void addQuest(Quest q)                           { questState.addQuest(q); }
    public void removeQuest(String questId)                 { questState.removeQuest(questId); }
    public Map<String, Long> getQuestDefLastCompleted()     { return questState.getQuestDefLastCompleted(); }
    public boolean cleanupOrphanedQuestData(Set<String> v)  { return questState.cleanupOrphanedQuestData(v); }

    // Tries to add item to town stock without checking the accepted set.
    // Used after quest consumption to route any remainder into stock.
    public int tryAddToStockUnchecked(Item item, int amount) {
        TownInventory inv = getTownInventory();
        int maxStock = inv.getMaxStock(item);
        if (maxStock == 0) maxStock = 999;
        int room = maxStock - inv.getStock(item);
        if (room <= 0) return 0;
        int toAdd = Math.min(amount, room);
        inv.addStock(List.of(new ItemCost(item, toAdd)));
        return toAdd;
    }

    // Collects all items produced or transformed by currently placed buildings in this town.
    // Used server-side to validate deposit requests.
    public Set<Item> buildAcceptedItemSet() {
        Set<Item> accepted = new HashSet<>();
        for (PlacedBuilding b : buildings) {
            BuildingDataHandler.get(b.defId).ifPresent(def -> {
                def.production.forEach(p -> accepted.add(p.item()));
                def.transformations.forEach(t -> accepted.add(t.outputItem()));
            });
        }
        return accepted;
    }

    public Map<Item, Integer> getReserveStock() { return reserveStock; }

    public List<PlacedBuilding> getBuildings() { return buildings; }

    public List<UUID> getNpcsByJob(String jobId)           { return npcState.getNpcsByJob(jobId); }
    public int getTargetNpcCount(String jobId)             { return npcState.getTargetNpcCount(jobId); }
    public Map<String, Integer> getTargetNpcCounts()       { return npcState.getTargetNpcCounts(); }
    public void incrementTargetNpcCount(String jobId)      { npcState.incrementTargetNpcCount(jobId); }
    public void setNpcIdAtSlot(String j, int s, UUID id)   { npcState.setNpcIdAtSlot(j, s, id); }
    public int getNpcSlot(String jobId, UUID id)           { return npcState.getNpcSlot(jobId, id); }
    public UUID getNpcAtSlot(String jobId, int slot)       { return npcState.getNpcAtSlot(jobId, slot); }

    public void setActiveBuild(int slot, ActiveBuildState s)    { queueState.setActiveBuild(slot, s); }
    public void clearActiveBuild(int slot)                      { queueState.clearActiveBuild(slot); }
    public ActiveBuildState getActiveBuild(int slot)            { return queueState.getActiveBuild(slot); }
    public Map<Integer, ActiveBuildState> getActiveBuilds()     { return queueState.getActiveBuilds(); }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public CompoundTag toNbt() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Name", name);
        tag.put("NpcState", npcState.toNbt());
        ListTag buildingsTag = new ListTag();
        buildings.forEach(b -> buildingsTag.add(b.toNbt()));
        tag.put("Buildings", buildingsTag);
        ListTag connTag = new ListTag();
        freeConnections.forEach(c -> connTag.add(c.toNbt()));
        tag.put("FreeConnections", connTag);
        ListTag sitesTag = new ListTag();
        demolitionSites.forEach(b -> sitesTag.add(b.toNbt()));
        tag.put("DemolitionSites", sitesTag);
        ListTag takenTag = new ListTag();
        takenConnections.forEach((buildPos, c) -> {
            CompoundTag taken = c.toNbt();
            taken.put("BuildPos", NbtUtils.writeBlockPos(buildPos));
            takenTag.add(taken);
        });
        tag.put("TakenConnections", takenTag);
        CompoundTag reserveTag = new CompoundTag();
        reserveStock.forEach((item, qty) ->
            reserveTag.putInt(BuiltInRegistries.ITEM.getKey(item).toString(), qty));
        tag.put("ReserveStock", reserveTag);
        ListTag zonesTag = new ListTag();
        for (BoundingBox bb : blockedZones) {
            CompoundTag zTag = new CompoundTag();
            zTag.putInt("MinX", bb.minX()); zTag.putInt("MinY", bb.minY()); zTag.putInt("MinZ", bb.minZ());
            zTag.putInt("MaxX", bb.maxX()); zTag.putInt("MaxY", bb.maxY()); zTag.putInt("MaxZ", bb.maxZ());
            zonesTag.add(zTag);
        }
        tag.put("BlockedZones", zonesTag);
        ListTag ucTag = new ListTag();
        for (UnderConstructionEntry uc : underConstruction) {
            if (uc.bb() == null) continue;
            CompoundTag ucEntry = new CompoundTag();
            ucEntry.putString("DefId", uc.defId());
            ucEntry.put("Pos", NbtUtils.writeBlockPos(uc.worldPos()));
            ucEntry.putString("Rotation", uc.rotation().name());
            ucEntry.putInt("MinX", uc.bb().minX()); ucEntry.putInt("MinY", uc.bb().minY()); ucEntry.putInt("MinZ", uc.bb().minZ());
            ucEntry.putInt("MaxX", uc.bb().maxX()); ucEntry.putInt("MaxY", uc.bb().maxY()); ucEntry.putInt("MaxZ", uc.bb().maxZ());
            ucTag.add(ucEntry);
        }
        tag.put("UnderConstruction", ucTag);
        tag.put("EraState", eraState.toNbt());
        tag.put("QuestState", questState.toNbt());
        tag.put("QueueState", queueState.toNbt());
        if (!activityLog.isEmpty()) {
            ListTag logTag = new ListTag();
            for (TownLogEntry e : activityLog) {
                CompoundTag lt = new CompoundTag();
                lt.putString("Type", e.type().name());
                lt.putString("Param", e.param());
                lt.putLong("Tick", e.gameTick());
                logTag.add(lt);
            }
            tag.put("ActivityLog", logTag);
        }
        if (!chatSubscribers.isEmpty()) {
            ListTag subsTag = new ListTag();
            chatSubscribers.forEach(id -> subsTag.add(StringTag.valueOf(id.toString())));
            tag.put("ChatSubscribers", subsTag);
        }
        tag.putLong("CpInsertionCounter", cpInsertionCounter);
        if (activeContract != null) {
            ListTag contractList = new ListTag();
            for (ContractEntry e : activeContract) contractList.add(e.toNbt());
            tag.put("ActiveContract", contractList);

            CompoundTag cStock = new CompoundTag();
            contractStock.forEach((item, count) ->
                cStock.putInt(BuiltInRegistries.ITEM.getKey(item).toString(), count));
            tag.put("ContractStock", cStock);
        }
        if (medalClaimed) tag.putBoolean("MedalClaimed", true);
        if (foundingMedal != null) tag.put("FoundingMedal", foundingMedal.toNbt());
        if (receivedMedal != null) tag.put("ReceivedMedal", receivedMedal.toNbt());
        if (receivedWeightAdded) tag.putBoolean("ReceivedWeightAdded", true);
        return tag;
    }

    public static Town fromNbt(CompoundTag tag) {
        Town town = new Town();
        town.name = tag.contains("Name") ? tag.getString("Name") : "Unknown Town";
        town.npcState = TownNpcState.fromNbt(tag.contains("NpcState") ? tag.getCompound("NpcState") : new CompoundTag());
        tag.getList("Buildings", Tag.TAG_COMPOUND)
            .forEach(t -> town.buildings.add(PlacedBuilding.fromNbt((CompoundTag) t)));
        tag.getList("FreeConnections", Tag.TAG_COMPOUND)
            .forEach(t -> town.freeConnections.add(ConnectionPoint.fromNbt((CompoundTag) t)));
        tag.getList("DemolitionSites", Tag.TAG_COMPOUND)
            .forEach(t -> town.demolitionSites.add(PlacedBuilding.fromNbt((CompoundTag) t)));
        tag.getList("TakenConnections", Tag.TAG_COMPOUND).forEach(t -> {
            CompoundTag taken = (CompoundTag) t;
            town.takenConnections.put(NbtUtils.readBlockPos(taken.getCompound("BuildPos")), ConnectionPoint.fromNbt(taken));
        });
        town.cpInsertionCounter = tag.contains("CpInsertionCounter") ? tag.getLong("CpInsertionCounter") : (long) town.freeConnections.size();
        if (tag.contains("ReserveStock")) {
            CompoundTag reserveTag = tag.getCompound("ReserveStock");
            for (String key : reserveTag.getAllKeys()) {
                Item item = BuiltInRegistries.ITEM.get(new ResourceLocation(key));
                town.reserveStock.put(item, reserveTag.getInt(key));
            }
        }
        tag.getList("BlockedZones", Tag.TAG_COMPOUND).forEach(t -> {
            CompoundTag zTag = (CompoundTag) t;
            town.blockedZones.add(new BoundingBox(
                zTag.getInt("MinX"), zTag.getInt("MinY"), zTag.getInt("MinZ"),
                zTag.getInt("MaxX"), zTag.getInt("MaxY"), zTag.getInt("MaxZ")
            ));
        });
        if (tag.contains("UnderConstruction")) {
            tag.getList("UnderConstruction", Tag.TAG_COMPOUND).forEach(t -> {
                CompoundTag uc = (CompoundTag) t;
                String defId = uc.getString("DefId");
                BlockPos pos = NbtUtils.readBlockPos(uc.getCompound("Pos"));
                Rotation rotation;
                try { rotation = Rotation.valueOf(uc.getString("Rotation")); }
                catch (IllegalArgumentException e) { rotation = Rotation.NONE; }
                BoundingBox bb = new BoundingBox(
                    uc.getInt("MinX"), uc.getInt("MinY"), uc.getInt("MinZ"),
                    uc.getInt("MaxX"), uc.getInt("MaxY"), uc.getInt("MaxZ")
                );
                town.underConstruction.add(new UnderConstructionEntry(defId, pos, bb, rotation));
            });
        }
        town.eraState = TownEraState.fromNbt(tag.contains("EraState") ? tag.getCompound("EraState") : new CompoundTag());
        town.questState = TownQuestState.fromNbt(tag.contains("QuestState") ? tag.getCompound("QuestState") : new CompoundTag());
        town.queueState = TownQueueState.fromNbt(tag.contains("QueueState") ? tag.getCompound("QueueState") : new CompoundTag());
        if (tag.contains("ActivityLog")) {
            tag.getList("ActivityLog", Tag.TAG_COMPOUND).forEach(t -> {
                CompoundTag lt = (CompoundTag) t;
                try {
                    TownLogEntry.TownLogType type = TownLogEntry.TownLogType.valueOf(lt.getString("Type"));
                    town.activityLog.addLast(new TownLogEntry(type, lt.getString("Param"), lt.getLong("Tick")));
                } catch (IllegalArgumentException ignored) {}
            });
        }
        if (tag.contains("ChatSubscribers")) {
            tag.getList("ChatSubscribers", Tag.TAG_STRING).forEach(t -> {
                try { town.chatSubscribers.add(UUID.fromString(t.getAsString())); }
                catch (IllegalArgumentException ignored) {}
            });
        }
        if (tag.contains("ActiveContract")) {
            ListTag contractList = tag.getList("ActiveContract", Tag.TAG_COMPOUND);
            List<ContractEntry> entries = new ArrayList<>();
            for (int i = 0; i < contractList.size(); i++)
                entries.add(ContractEntry.fromNbt(contractList.getCompound(i)));
            town.activeContract = entries;
        }
        if (tag.contains("ContractStock")) {
            CompoundTag cStock = tag.getCompound("ContractStock");
            for (String key : cStock.getAllKeys()) {
                Item item = BuiltInRegistries.ITEM.get(new ResourceLocation(key));
                if (item != null) town.contractStock.put(item, cStock.getInt(key));
            }
        }
        town.medalClaimed = tag.getBoolean("MedalClaimed");
        if (tag.contains("FoundingMedal")) town.foundingMedal = MedalSnapshot.fromNbt(tag.getCompound("FoundingMedal"));
        if (tag.contains("ReceivedMedal")) town.receivedMedal = MedalSnapshot.fromNbt(tag.getCompound("ReceivedMedal"));
        town.receivedWeightAdded = tag.getBoolean("ReceivedWeightAdded");
        return town;
    }
}

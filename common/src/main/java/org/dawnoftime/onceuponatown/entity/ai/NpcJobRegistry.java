package org.dawnoftime.onceuponatown.entity.ai;

import org.dawnoftime.onceuponatown.Ids;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;
import org.dawnoftime.onceuponatown.datapack.BeekeeperConfigDataHandler;
import org.dawnoftime.onceuponatown.datapack.BreederConfigDataHandler;
import org.dawnoftime.onceuponatown.datapack.BuilderConfigDataHandler;
import org.dawnoftime.onceuponatown.datapack.FarmerConfigDataHandler;
import org.dawnoftime.onceuponatown.datapack.JobConfigParser;
import org.dawnoftime.onceuponatown.datapack.LumberjackConfigDataHandler;
import org.dawnoftime.onceuponatown.datapack.MerchantConfigDataHandler;
import org.dawnoftime.onceuponatown.datapack.StandConfigDataHandler;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.entity.ai.beekeeper.BeekeeperJob;
import org.dawnoftime.onceuponatown.entity.ai.builder.BuilderJob;
import org.dawnoftime.onceuponatown.entity.ai.farmer.CropFarmerJob;
import org.dawnoftime.onceuponatown.entity.ai.herder.BreederJob;
import org.dawnoftime.onceuponatown.entity.ai.lumberjack.LumberjackJob;
import org.dawnoftime.onceuponatown.entity.ai.merchant.MerchantJob;
import org.dawnoftime.onceuponatown.entity.ai.standbased.StandJob;
import org.dawnoftime.onceuponatown.entity.ai.work.BeekeeperWorkFinder;
import org.dawnoftime.onceuponatown.entity.ai.work.CropWorkFinder;
import org.dawnoftime.onceuponatown.entity.ai.work.HerderWorkFinder;
import org.dawnoftime.onceuponatown.entity.ai.work.LumberjackWorkFinder;
import org.dawnoftime.onceuponatown.entity.ai.work.StandWorkFinder;
import org.dawnoftime.onceuponatown.entity.ai.work.WorkFinder;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// Every file data/<culture>/jobs/<name>.json declares the job "<culture>:<name>": its "type" picks the behavior (Java),
// the rest of the file configures it. A new job of an existing type needs no Java.
public class NpcJobRegistry {

    public static final String TYPE_BUILDER = "builder";
    public static final String TYPE_STAND = "stand";
    public static final String TYPE_MERCHANT = "merchant";
    public static final String TYPE_CROP_FARMER = "crop_farmer";
    public static final String TYPE_HERDER = "herder";
    public static final String TYPE_LUMBERJACK = "lumberjack";
    public static final String TYPE_BEEKEEPER = "beekeeper";

    private static final WorkFinder STAND_FINDER = new StandWorkFinder();
    private static final WorkFinder CROP_FINDER = new CropWorkFinder();
    private static final WorkFinder HERDER_FINDER = new HerderWorkFinder();
    private static final WorkFinder LUMBERJACK_FINDER = new LumberjackWorkFinder();
    private static final WorkFinder BEEKEEPER_FINDER = new BeekeeperWorkFinder();

    private static final Logger LOGGER = LoggerFactory.getLogger(NpcJobRegistry.class);
    private static final String JOBS_FOLDER = "jobs";

    // jobId -> type, only for jobs whose json was loaded without error.
    private static final Map<String, String> TYPES = new LinkedHashMap<>();

    public static void reload(MinecraftServer server) {
        TYPES.clear();
        BuilderConfigDataHandler.clear();
        MerchantConfigDataHandler.clear();
        StandConfigDataHandler.clear();
        FarmerConfigDataHandler.clear();
        BreederConfigDataHandler.clear();
        LumberjackConfigDataHandler.clear();
        BeekeeperConfigDataHandler.clear();

        Map<ResourceLocation, Resource> files = server.getResourceManager()
            .listResources(JOBS_FOLDER, rl -> rl.getPath().endsWith(".json"));
        for (Map.Entry<ResourceLocation, Resource> entry : files.entrySet()) {
            String path = entry.getKey().getPath();
            String jobId = Ids.own(entry.getKey().getNamespace(),
                path.substring(JOBS_FOLDER.length() + 1, path.length() - ".json".length()));
            try (InputStreamReader reader = new InputStreamReader(entry.getValue().open())) {
                JsonObject json = JobConfigParser.GSON.fromJson(reader, JsonObject.class);
                String type = json.get("type").getAsString();
                load(type, jobId, json);
                // Registered after parsing: a job with a broken file does not exist, its NPC is never spawned.
                TYPES.put(jobId, type);
            } catch (Exception e) {
                LOGGER.error("[OUAT] Failed to load {} : {} -- job {} is ignored", entry.getKey(), e.getMessage(), jobId);
            }
        }
    }

    private static void load(String type, String jobId, JsonObject json) {
        switch (type) {
            case TYPE_BUILDER     -> BuilderConfigDataHandler.load(jobId, json);
            case TYPE_MERCHANT    -> MerchantConfigDataHandler.load(jobId, json);
            case TYPE_STAND       -> StandConfigDataHandler.load(jobId, json);
            case TYPE_CROP_FARMER -> FarmerConfigDataHandler.load(jobId, json);
            case TYPE_HERDER      -> BreederConfigDataHandler.load(jobId, json);
            case TYPE_LUMBERJACK  -> LumberjackConfigDataHandler.load(jobId, json);
            case TYPE_BEEKEEPER   -> BeekeeperConfigDataHandler.load(jobId, json);
            default -> throw new IllegalArgumentException("Unknown job type: " + type);
        }
    }

    public static boolean exists(String jobId) {
        return TYPES.containsKey(jobId);
    }

    public static List<String> allIds() {
        return new ArrayList<>(TYPES.keySet());
    }

    public static List<String> idsOfType(String type) {
        List<String> ids = new ArrayList<>();
        for (Map.Entry<String, String> e : TYPES.entrySet()) {
            if (e.getValue().equals(type)) ids.add(e.getKey());
        }
        return ids;
    }

    // The finder of the main work of a job, null for the builder (its finder is BuildWorkManager).
    public static @Nullable WorkFinder finderOf(String jobId) {
        String type = TYPES.get(jobId);
        if (type == null) return null;
        return switch (type) {
            case TYPE_STAND, TYPE_MERCHANT -> STAND_FINDER;
            case TYPE_CROP_FARMER -> CROP_FINDER;
            case TYPE_HERDER      -> HERDER_FINDER;
            case TYPE_LUMBERJACK  -> LUMBERJACK_FINDER;
            case TYPE_BEEKEEPER   -> BEEKEEPER_FINDER;
            default -> null;
        };
    }

    public static NpcJob create(String jobId, Npc npc) {
        String type = TYPES.get(jobId);
        if (type == null) throw new IllegalArgumentException("Unknown job: " + jobId);
        return switch (type) {
            case TYPE_BUILDER     -> new BuilderJob(npc, jobId);
            case TYPE_MERCHANT    -> new MerchantJob(npc, jobId);
            case TYPE_STAND       -> new StandJob(npc, jobId);
            case TYPE_CROP_FARMER -> new CropFarmerJob(npc, jobId);
            case TYPE_HERDER      -> new BreederJob(npc, jobId);
            case TYPE_LUMBERJACK  -> new LumberjackJob(npc, jobId);
            case TYPE_BEEKEEPER   -> new BeekeeperJob(npc, jobId);
            default -> throw new IllegalArgumentException("Unknown job type: " + type);
        };
    }
}

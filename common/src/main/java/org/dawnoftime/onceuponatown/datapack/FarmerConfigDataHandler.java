package org.dawnoftime.onceuponatown.datapack;

import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import org.dawnoftime.onceuponatown.entity.ai.ActivityDef;
import org.dawnoftime.onceuponatown.entity.ai.shared.SleepConfig;
import org.dawnoftime.onceuponatown.entity.ai.shared.TradeSettings;
import org.dawnoftime.onceuponatown.entity.ai.shared.WorkConfig;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class FarmerConfigDataHandler {

    public static final class Config implements SleepConfig, WorkConfig {
        public final Block cropBlock;
        public final Item seedItem;
        public final double walkSpeed;
        public final double workReach;
        public final float harvestSpeedMin;
        public final float harvestSpeedMax;
        public final float plantSpeedMin;
        public final float plantSpeedMax;
        public final List<String> farmBuildings;
        public final List<ActivityDef> secondaryActivities;
        public final TradeSettings trade;
        public final int bedtime;
        public final int wakeupTime;
        public final List<String> restBuildings;

        public Config(Block cropBlock, Item seedItem,
                      double walkSpeed, double workReach,
                      float harvestSpeedMin, float harvestSpeedMax,
                      float plantSpeedMin, float plantSpeedMax,
                      List<String> farmBuildings, List<ActivityDef> secondaryActivities,
                      TradeSettings trade,
                      int bedtime, int wakeupTime, List<String> restBuildings) {
            this.cropBlock = cropBlock;
            this.seedItem = seedItem;
            this.walkSpeed = walkSpeed;
            this.workReach = workReach;
            this.harvestSpeedMin = harvestSpeedMin;
            this.harvestSpeedMax = harvestSpeedMax;
            this.plantSpeedMin = plantSpeedMin;
            this.plantSpeedMax = plantSpeedMax;
            this.farmBuildings = farmBuildings;
            this.secondaryActivities = secondaryActivities;
            this.trade = trade;
            this.bedtime = bedtime;
            this.wakeupTime = wakeupTime;
            this.restBuildings = restBuildings;
        }

        @Override public int getBedtime()                           { return bedtime; }
        @Override public int getWakeupTime()                        { return wakeupTime; }
        @Override public List<String> getRestBuildings()            { return restBuildings; }
        @Override public double getWalkSpeed()                      { return walkSpeed; }
        @Override public double getWorkReach()                      { return workReach; }
        @Override public List<String> getWorkBuildings()            { return farmBuildings; }
        public List<ActivityDef> getSecondaryActivities()           { return secondaryActivities; }
    }

    private static final Map<String, Config> configs = new HashMap<>();

    public static Config get(String jobId) { return configs.get(jobId); }

    public static void clear() { configs.clear(); }

    public static void load(String jobId, JsonObject json) {
        configs.put(jobId, parseConfig(jobId, json));
    }

    private static Config parseConfig(String jobId, JsonObject json) {
        var harvestSpeed = json.getAsJsonArray("harvest_speed");
        var plantSpeed   = json.getAsJsonArray("plant_speed");
        String cropId = json.get("crop_block").getAsString();
        Block cropBlock = BuiltInRegistries.BLOCK.getOptional(new ResourceLocation(cropId))
            .orElseThrow(() -> new IllegalArgumentException("Unknown crop block: " + cropId));
        String seedId = json.get("seed_item").getAsString();
        Item seedItem = BuiltInRegistries.ITEM.getOptional(new ResourceLocation(seedId))
            .orElseThrow(() -> new IllegalArgumentException("Unknown seed item: " + seedId));
        return new Config(
            cropBlock,
            seedItem,
            json.get("walk_speed").getAsDouble(),
            json.get("work_reach").getAsDouble(),
            harvestSpeed.get(0).getAsFloat(),
            harvestSpeed.get(1).getAsFloat(),
            plantSpeed.get(0).getAsFloat(),
            plantSpeed.get(1).getAsFloat(),
            JobConfigParser.parseIdList(jobId, json, "farm_buildings"),
            JobConfigParser.parseSecondaryActivities(jobId, json),
            JobConfigParser.parseTrade(jobId, json),
            JobConfigParser.optInt(json, "bedtime", -1),
            JobConfigParser.optInt(json, "wakeup_time", -1),
            JobConfigParser.parseIdList(jobId, json, "rest_buildings")
        );
    }
}

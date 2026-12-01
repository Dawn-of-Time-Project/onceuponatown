package org.dawnoftime.onceuponatown.datapack;

import java.util.Map;
import java.util.HashMap;
import com.google.gson.JsonObject;
import org.dawnoftime.onceuponatown.entity.ai.ActivityDef;
import org.dawnoftime.onceuponatown.entity.ai.shared.SleepConfig;
import org.dawnoftime.onceuponatown.entity.ai.shared.TradeSettings;
import org.dawnoftime.onceuponatown.entity.ai.shared.WorkConfig;

import java.util.List;

public class LumberjackConfigDataHandler {

    public static final class Config implements SleepConfig, WorkConfig {
        public final double walkSpeed;
        public final double workReach;
        public final float chopSpeedMin;
        public final float chopSpeedMax;
        public final float plantSpeedMin;
        public final float plantSpeedMax;
        public final List<String> woodSourceBuildings;
        public final List<ActivityDef> secondaryActivities;
        public final TradeSettings trade;
        public final int bedtime;
        public final int wakeupTime;
        public final List<String> restBuildings;

        public Config(double walkSpeed, double workReach,
                      float chopSpeedMin, float chopSpeedMax,
                      float plantSpeedMin, float plantSpeedMax,
                      List<String> woodSourceBuildings, List<ActivityDef> secondaryActivities,
                      TradeSettings trade,
                      int bedtime, int wakeupTime, List<String> restBuildings) {
            this.walkSpeed = walkSpeed;
            this.workReach = workReach;
            this.chopSpeedMin = chopSpeedMin;
            this.chopSpeedMax = chopSpeedMax;
            this.plantSpeedMin = plantSpeedMin;
            this.plantSpeedMax = plantSpeedMax;
            this.woodSourceBuildings = woodSourceBuildings;
            this.secondaryActivities = secondaryActivities;
            this.trade = trade;
            this.bedtime = bedtime;
            this.wakeupTime = wakeupTime;
            this.restBuildings = restBuildings;
        }

        @Override public int getBedtime()                 { return bedtime; }
        @Override public int getWakeupTime()              { return wakeupTime; }
        @Override public List<String> getRestBuildings()  { return restBuildings; }
        @Override public double getWalkSpeed()            { return walkSpeed; }
        @Override public double getWorkReach()            { return workReach; }
        @Override public List<String> getWorkBuildings()  { return woodSourceBuildings; }
    }

    private static final Map<String, Config> configs = new HashMap<>();

    public static Config get(String jobId) { return configs.get(jobId); }

    public static void clear() { configs.clear(); }

    public static void load(String jobId, JsonObject json) {
        var chopSpeed  = json.getAsJsonArray("chop_speed");
        var plantSpeed = json.getAsJsonArray("plant_speed");
        configs.put(jobId, new Config(
            json.get("walk_speed").getAsDouble(),
            json.get("work_reach").getAsDouble(),
            chopSpeed.get(0).getAsFloat(),
            chopSpeed.get(1).getAsFloat(),
            plantSpeed.get(0).getAsFloat(),
            plantSpeed.get(1).getAsFloat(),
            JobConfigParser.parseIdList(jobId, json, "wood_source_buildings"),
            JobConfigParser.parseSecondaryActivities(jobId, json),
            JobConfigParser.parseTrade(jobId, json),
            JobConfigParser.optInt(json, "bedtime", -1),
            JobConfigParser.optInt(json, "wakeup_time", -1),
            JobConfigParser.parseIdList(jobId, json, "rest_buildings")
        ));
    }
}

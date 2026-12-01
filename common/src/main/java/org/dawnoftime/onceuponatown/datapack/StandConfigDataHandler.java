package org.dawnoftime.onceuponatown.datapack;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.dawnoftime.onceuponatown.entity.ai.ActivityDef;
import org.dawnoftime.onceuponatown.entity.ai.shared.StandJobConfig;
import org.dawnoftime.onceuponatown.entity.ai.shared.TradeSettings;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

// Config of every job of type "stand" (miner, toolsmith...), one entry per job id.
public class StandConfigDataHandler {

    public static final class Config implements StandJobConfig {
        public final double walkSpeed;
        public final float workSpeedMin;
        public final float workSpeedMax;
        public final String workStandType;
        // Item held at work when the stand does not define its own tool. Null means empty hands.
        public final String tool;
        public final TradeSettings trade;
        public final List<String> workBuildings;
        public final List<ActivityDef> secondaryActivities;
        public final int bedtime;
        public final int wakeupTime;
        public final List<String> restBuildings;

        public Config(double walkSpeed, float workSpeedMin, float workSpeedMax,
                      String workStandType, String tool, TradeSettings trade,
                      List<String> workBuildings, List<ActivityDef> secondaryActivities,
                      int bedtime, int wakeupTime, List<String> restBuildings) {
            this.walkSpeed           = walkSpeed;
            this.workSpeedMin        = workSpeedMin;
            this.workSpeedMax        = workSpeedMax;
            this.workStandType       = workStandType;
            this.tool                = tool;
            this.trade               = trade;
            this.workBuildings       = workBuildings;
            this.secondaryActivities = secondaryActivities;
            this.bedtime             = bedtime;
            this.wakeupTime          = wakeupTime;
            this.restBuildings       = restBuildings;
        }

        @Override public int getBedtime()                           { return bedtime; }
        @Override public int getWakeupTime()                        { return wakeupTime; }
        @Override public List<String> getRestBuildings()            { return restBuildings; }
        @Override public double getWalkSpeed()                      { return walkSpeed; }
        @Override public List<String> getWorkBuildings()            { return workBuildings; }
        @Override public String getWorkStandType()                  { return workStandType; }
        @Override public List<ActivityDef> getSecondaryActivities() { return secondaryActivities; }
    }

    private static final Map<String, Config> configs = new HashMap<>();

    public static Config get(String jobId) { return configs.get(jobId); }

    public static void clear() { configs.clear(); }

    public static void load(String jobId, JsonObject json) {
        float workSpeedMin = 0.5f;
        float workSpeedMax = 1.5f;
        if (json.has("work_speed")) {
            JsonArray arr = json.getAsJsonArray("work_speed");
            workSpeedMin = arr.get(0).getAsFloat();
            workSpeedMax = arr.get(1).getAsFloat();
        }
        configs.put(jobId, new Config(
            json.get("walk_speed").getAsDouble(),
            workSpeedMin,
            workSpeedMax,
            json.get("work_stand_type").getAsString(),
            json.has("tool") ? JobConfigParser.parseResourceId(json, "tool") : null,
            JobConfigParser.parseTrade(jobId, json),
            JobConfigParser.parseIdList(jobId, json, "work_buildings"),
            JobConfigParser.parseSecondaryActivities(jobId, json),
            JobConfigParser.optInt(json, "bedtime", -1),
            JobConfigParser.optInt(json, "wakeup_time", -1),
            JobConfigParser.parseIdList(jobId, json, "rest_buildings")
        ));
    }
}

package org.dawnoftime.onceuponatown.datapack;

import java.util.Map;
import java.util.HashMap;
import com.google.gson.JsonObject;
import org.dawnoftime.onceuponatown.entity.ai.ActivityDef;
import org.dawnoftime.onceuponatown.entity.ai.shared.SleepConfig;
import org.dawnoftime.onceuponatown.entity.ai.shared.StandJobConfig;
import org.dawnoftime.onceuponatown.entity.ai.shared.TradeSettings;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public class MerchantConfigDataHandler {

    public static final class Config implements StandJobConfig {
        public final double walkSpeed;
        public final List<String> workBuildings;
        public final List<String> restBuildings;
        public final int bedtime;
        public final int wakeupTime;
        // Stand type the merchant occupies in its work building. Null = fall back to block scan (legacy).
        public final @Nullable String workStandType;
        public final List<ActivityDef> secondaryActivities;
        public final TradeSettings trade;

        public Config(double walkSpeed, List<String> workBuildings,
                      List<String> restBuildings, int bedtime, int wakeupTime,
                      @Nullable String workStandType, List<ActivityDef> secondaryActivities,
                      TradeSettings trade) {
            this.walkSpeed = walkSpeed;
            this.workBuildings = workBuildings;
            this.restBuildings = restBuildings;
            this.bedtime = bedtime;
            this.wakeupTime = wakeupTime;
            this.workStandType = workStandType;
            this.secondaryActivities = secondaryActivities;
            this.trade = trade;
        }

        @Override public int getBedtime()                          { return bedtime; }
        @Override public int getWakeupTime()                       { return wakeupTime; }
        @Override public List<String> getRestBuildings()           { return restBuildings; }
        @Override public double getWalkSpeed()                     { return walkSpeed; }
        @Override public List<String> getWorkBuildings()           { return workBuildings; }
        @Override public String getWorkStandType()                 { return workStandType; }
        @Override public List<ActivityDef> getSecondaryActivities(){ return secondaryActivities; }
    }

    private static final Map<String, Config> configs = new HashMap<>();

    public static Config get(String jobId) { return configs.get(jobId); }

    public static void clear() { configs.clear(); }

    public static void load(String jobId, JsonObject json) {
        configs.put(jobId, new Config(
            json.get("walk_speed").getAsDouble(),
            JobConfigParser.parseIdList(jobId, json, "work_buildings"),
            JobConfigParser.parseIdList(jobId, json, "rest_buildings"),
            JobConfigParser.optInt(json, "bedtime", -1),
            JobConfigParser.optInt(json, "wakeup_time", -1),
            json.has("work_stand_type") ? json.get("work_stand_type").getAsString() : null,
            JobConfigParser.parseSecondaryActivities(jobId, json),
            JobConfigParser.parseTrade(jobId, json)
        ));
    }
}

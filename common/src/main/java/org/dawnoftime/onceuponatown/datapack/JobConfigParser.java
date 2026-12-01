package org.dawnoftime.onceuponatown.datapack;

import org.dawnoftime.onceuponatown.Ids;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import org.dawnoftime.onceuponatown.entity.ai.ActivityDef;
import org.dawnoftime.onceuponatown.entity.ai.AnimationType;
import org.dawnoftime.onceuponatown.entity.ai.shared.TradeSettings;

import java.util.ArrayList;
import java.util.List;

public final class JobConfigParser {

    public static final Gson GSON = new GsonBuilder().create();

    private JobConfigParser() {}

    public static List<ActivityDef> parseSecondaryActivities(String jobId, JsonObject json) {
        List<ActivityDef> list = new ArrayList<>();
        if (!json.has("secondary_activities")) return list;
        for (JsonElement el : json.getAsJsonArray("secondary_activities")) {
            JsonObject obj = el.getAsJsonObject();
            list.add(new ActivityDef(
                Ids.of(Ids.culture(jobId), obj.get("requiredBuilding").getAsString()),
                parseResourceId(obj, "heldItem"),
                AnimationType.valueOf(obj.get("animationType").getAsString()),
                obj.has("target_block") ? parseResourceId(obj, "target_block") : null,
                obj.has("stand_type") ? obj.get("stand_type").getAsString() : null,
                optDbl(obj, "work_reach", 2.0)
            ));
        }
        return list;
    }

    // Trading of a job: "trade_scope" (none, building, village), "production_buildings" for the building scope,
    // "sells_contracts" and "trade_while_working". Without "trade_scope", a job trades the production of
    // its "production_buildings" when it lists some.
    public static TradeSettings parseTrade(String jobId, JsonObject json) {
        List<String> productionBuildings = parseIdList(jobId, json, "production_buildings");
        TradeSettings.Scope scope = productionBuildings.isEmpty() ? TradeSettings.Scope.NONE : TradeSettings.Scope.BUILDING;
        if (json.has("trade_scope")) {
            scope = TradeSettings.Scope.valueOf(json.get("trade_scope").getAsString().toUpperCase());
        }
        boolean sellsContracts = json.has("sells_contracts") && json.get("sells_contracts").getAsBoolean();
        boolean whileWorking = json.has("trade_while_working") && json.get("trade_while_working").getAsBoolean();
        return new TradeSettings(scope, productionBuildings, sellsContracts, whileWorking);
    }

    // A list of building names written in a job file, which belong to the culture of that job.
    public static List<String> parseIdList(String jobId, JsonObject json, String key) {
        List<String> list = new ArrayList<>();
        if (json.has(key)) json.getAsJsonArray(key).forEach(e -> list.add(Ids.of(Ids.culture(jobId), e.getAsString())));
        return list;
    }

    // An item or block id of a datapack file. A malformed id rejects the file at load instead of crashing in game.
    public static String parseResourceId(JsonObject json, String key) {
        return new ResourceLocation(json.get(key).getAsString()).toString();
    }

    public static int optInt(JsonObject json, String key, int def) {
        return json.has(key) ? json.get(key).getAsInt() : def;
    }

    public static double optDbl(JsonObject json, String key, double def) {
        return json.has(key) ? json.get(key).getAsDouble() : def;
    }
}

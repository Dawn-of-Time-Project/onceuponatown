package org.dawnoftime.onceuponatown.datapack;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.ResourceManager;
import org.dawnoftime.onceuponatown.town.FeatureGates;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStreamReader;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

// Loads the optional config/feature_gates.json of each culture. No file means nothing is locked.
public class FeatureGateDataHandler {

    private static final Gson GSON = new GsonBuilder().create();
    private static final Logger LOGGER = LoggerFactory.getLogger(FeatureGateDataHandler.class);
    private static final Map<String, FeatureGates> BY_CULTURE = new HashMap<>();

    public static void reload(MinecraftServer server) {
        BY_CULTURE.clear();
        ResourceManager rm = server.getResourceManager();
        var resources = rm.listResources("config", path -> path.getPath().endsWith("feature_gates.json"));
        for (var entry : resources.entrySet()) {
            try (InputStreamReader reader = new InputStreamReader(entry.getValue().open())) {
                BY_CULTURE.put(entry.getKey().getNamespace(), parse(GSON.fromJson(reader, JsonObject.class)));
            } catch (Exception e) {
                LOGGER.error("[OUAT] Failed to load feature_gates.json: {}", e.getMessage());
            }
        }
    }

    private static FeatureGates parse(JsonObject json) {
        Map<FeatureGates.Feature, Integer> minEras = new EnumMap<>(FeatureGates.Feature.class);
        for (FeatureGates.Feature feature : FeatureGates.Feature.values()) {
            if (!json.has(feature.key)) continue;
            JsonObject gate = json.getAsJsonObject(feature.key);
            if (gate.has("player_controlled_only") && gate.get("player_controlled_only").getAsBoolean()) {
                minEras.put(feature, FeatureGates.PLAYER_CONTROLLED_ONLY);
            } else if (gate.has("min_era")) {
                minEras.put(feature, gate.get("min_era").getAsInt());
            }
        }
        int[] tradeSlots = new int[0];
        if (json.has("trade_slots")) {
            JsonArray array = json.getAsJsonArray("trade_slots");
            tradeSlots = new int[array.size()];
            for (int i = 0; i < array.size(); i++) tradeSlots[i] = array.get(i).getAsInt();
        }
        return new FeatureGates(minEras, tradeSlots);
    }

    public static FeatureGates get(String culture) {
        return BY_CULTURE.getOrDefault(culture, FeatureGates.NONE);
    }
}

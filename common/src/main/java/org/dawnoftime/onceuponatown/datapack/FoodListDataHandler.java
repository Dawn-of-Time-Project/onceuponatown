package org.dawnoftime.onceuponatown.datapack;

import java.util.HashMap;
import java.util.Collections;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.Item;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// Loads food_list.json from the config datapack folder.
// Insertion order is preserved; accessors return pre-reversed lists (strongest FUV first).
// Each culture has its own food list: data/<culture>/config/food_list.json.
public class FoodListDataHandler {

    private static final Gson GSON = new GsonBuilder().create();
    private static final Logger LOGGER = LoggerFactory.getLogger(FoodListDataHandler.class);

    // Food entries are ordered strongest first (reverse of the file order).
    public record FoodList(List<Map.Entry<Item, Integer>> residentFood, List<Map.Entry<Item, Integer>> herdFood,
                           List<Long> feedingSchedule, float unitsPerResident, float unitsPerAnimal) {}

    private static final FoodList NONE = new FoodList(List.of(), List.of(), List.of(), 1.0f, 1.0f);
    private static final Map<String, FoodList> BY_CULTURE = new HashMap<>();

    public static void reload(MinecraftServer server) {
        BY_CULTURE.clear();
        ResourceManager rm = server.getResourceManager();
        var resources = rm.listResources("config", path -> path.getPath().endsWith("food_list.json"));
        for (var entry : resources.entrySet()) {
            try (InputStreamReader reader = new InputStreamReader(entry.getValue().open())) {
                BY_CULTURE.put(entry.getKey().getNamespace(), parse(GSON.fromJson(reader, JsonObject.class)));
            } catch (Exception e) {
                LOGGER.error("[OUAT] Failed to load food_list.json: {}", e.getMessage());
            }
        }
    }

    private static FoodList parse(JsonObject json) {
        List<Long> schedule = new ArrayList<>();
        if (json.has("feeding_schedule")) {
            for (var el : json.getAsJsonArray("feeding_schedule")) {
                schedule.add(el.getAsLong());
            }
        }
        float unitsPerResident = json.has("units_per_resident") ? json.get("units_per_resident").getAsFloat() : 1.0f;
        float unitsPerAnimal   = json.has("units_per_animal")   ? json.get("units_per_animal").getAsFloat()   : 1.0f;
        return new FoodList(parseItemList(json, "resident_food"), parseItemList(json, "herd_food"),
            List.copyOf(schedule), unitsPerResident, unitsPerAnimal);
    }

    private static List<Map.Entry<Item, Integer>> parseItemList(JsonObject json, String key) {
        LinkedHashMap<Item, Integer> map = new LinkedHashMap<>();
        if (json.has(key)) {
            for (var el : json.getAsJsonArray(key)) {
                JsonObject obj = el.getAsJsonObject();
                ResourceLocation rl = new ResourceLocation(obj.get("item").getAsString());
                int fuv = obj.get("fuv").getAsInt();
                Item item = BuiltInRegistries.ITEM.getOptional(rl).orElse(null);
                if (item == null) continue;
                map.put(item, fuv);
            }
        }
        List<Map.Entry<Item, Integer>> entries = new ArrayList<>(map.entrySet());
        Collections.reverse(entries);
        return List.copyOf(entries);
    }

    public static FoodList get(String culture) {
        return BY_CULTURE.getOrDefault(culture, NONE);
    }
}

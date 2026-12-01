package org.dawnoftime.onceuponatown.datapack;

import java.util.HashMap;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.Item;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStreamReader;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

// Loads data/<culture>/config/trade_prices.json, the economy of a culture.
// "prices": which items can be traded at the village hub and their emerald buy/sell prices.
// buy = emeralds player pays to receive 1 unit from village.
// sell = emeralds player receives for sending 1 unit to village.
// "base_trade_slots": offers a villager shows on each side before any building bonus.
// "contract": "price" in emeralds and "base_ratio", the share of the daily village production it ships
// before any building bonus. A missing value is 0, and a contract without a price is not sold.
public class TradePriceDataHandler {

    private static final Gson GSON = new GsonBuilder().create();
    private static final Logger LOGGER = LoggerFactory.getLogger(TradePriceDataHandler.class);

    // prices: int[0] = buy price, int[1] = sell price, int[2] = lot quantity (default 1)
    private record Economy(Map<Item, int[]> prices, int baseTradeSlots, int contractPrice, float baseContractRatio) {}

    private static final Economy NO_ECONOMY = new Economy(Map.of(), 0, 0, 0f);
    private static final Map<String, Economy> BY_CULTURE = new HashMap<>();

    public static void reload(MinecraftServer server) {
        BY_CULTURE.clear();
        ResourceManager rm = server.getResourceManager();
        var resources = rm.listResources("config", path -> path.getPath().endsWith("trade_prices.json"));
        for (var entry : resources.entrySet()) {
            try (InputStreamReader reader = new InputStreamReader(entry.getValue().open())) {
                JsonObject json = GSON.fromJson(reader, JsonObject.class);
                LinkedHashMap<Item, int[]> prices = new LinkedHashMap<>();
                if (json.has("prices")) {
                    for (var el : json.getAsJsonArray("prices")) {
                        JsonObject obj = el.getAsJsonObject();
                        String itemId = obj.get("item").getAsString();
                        int buy      = obj.get("buy").getAsInt();
                        int sell     = obj.get("sell").getAsInt();
                        int quantity = obj.has("quantity") ? Math.max(1, obj.get("quantity").getAsInt()) : 1;
                        Item item = BuiltInRegistries.ITEM.getOptional(new ResourceLocation(itemId)).orElse(null);
                        if (item == null) continue;
                        prices.put(item, new int[]{ buy, sell, quantity });
                    }
                }
                JsonObject contract = json.has("contract") ? json.getAsJsonObject("contract") : new JsonObject();
                BY_CULTURE.put(entry.getKey().getNamespace(), new Economy(
                    Collections.unmodifiableMap(prices),
                    JobConfigParser.optInt(json, "base_trade_slots", 0),
                    JobConfigParser.optInt(contract, "price", 0),
                    (float) JobConfigParser.optDbl(contract, "base_ratio", 0.0)
                ));
            } catch (Exception e) {
                LOGGER.error("[OUAT] Failed to load trade_prices.json: {}", e.getMessage());
            }
        }
    }

    private static Economy economy(String culture) {
        return BY_CULTURE.getOrDefault(culture, NO_ECONOMY);
    }

    private static Map<Item, int[]> prices(String culture) {
        return economy(culture).prices();
    }

    public static int getBaseTradeSlots(String culture) { return economy(culture).baseTradeSlots(); }

    public static int getContractPrice(String culture) { return economy(culture).contractPrice(); }

    public static float getBaseContractRatio(String culture) { return economy(culture).baseContractRatio(); }

    public static int getBuyPrice(String culture, Item item) {
        int[] p = prices(culture).get(item);
        return p != null ? p[0] : 0;
    }

    public static int getSellPrice(String culture, Item item) {
        int[] p = prices(culture).get(item);
        return p != null ? p[1] : 0;
    }

    public static int getQuantity(String culture, Item item) {
        int[] p = prices(culture).get(item);
        return p != null ? p[2] : 1;
    }

    public static Set<Item> getAllPricedItems(String culture) {
        return prices(culture).keySet();
    }

    // Serializes the price list of a culture for client sync (embedded in hub packet).
    public static CompoundTag buildPricesTag(String culture) {
        CompoundTag tag = new CompoundTag();
        prices(culture).forEach((item, prices) -> {
            String id = BuiltInRegistries.ITEM.getKey(item).toString();
            CompoundTag entry = new CompoundTag();
            entry.putInt("buy", prices[0]);
            entry.putInt("sell", prices[1]);
            entry.putInt("quantity", prices[2]);
            tag.put(id, entry);
        });
        return tag;
    }
}

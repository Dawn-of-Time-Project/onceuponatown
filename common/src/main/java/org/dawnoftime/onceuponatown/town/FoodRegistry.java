package org.dawnoftime.onceuponatown.town;

import net.minecraft.world.item.Item;
import org.dawnoftime.onceuponatown.datapack.FoodListDataHandler;

import java.util.List;
import java.util.Map;

// Thin facade over FoodListDataHandler. Data is fully driven by the food_list.json of each culture.
public class FoodRegistry {

    public static List<Map.Entry<Item, Integer>> residentEntriesInOrder(String culture) {
        return FoodListDataHandler.get(culture).residentFood();
    }

    public static List<Map.Entry<Item, Integer>> herdEntriesInOrder(String culture) {
        return FoodListDataHandler.get(culture).herdFood();
    }

    public static List<Long> getFeedingSchedule(String culture) {
        return FoodListDataHandler.get(culture).feedingSchedule();
    }

    public static float getUnitsPerResident(String culture) { return FoodListDataHandler.get(culture).unitsPerResident(); }
    public static float getUnitsPerAnimal(String culture)   { return FoodListDataHandler.get(culture).unitsPerAnimal(); }
}

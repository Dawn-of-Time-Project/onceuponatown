package org.dawnoftime.onceuponatown.client.screen;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import org.dawnoftime.onceuponatown.client.gui.widgets.NbtPreviewWidget;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.dawnoftime.onceuponatown.client.gui.tooltip.BuildingProductionTooltip;
import org.dawnoftime.onceuponatown.screen.TownHubMenu;

import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

class TownHubTypes {

    record BuildingEntry(String id, String category, String iconItem,
                         List<CostEntry> cost,
                         List<CostEntry> playerCost,
                         List<BuildingProductionTooltip.Row> productionRows,
                         List<ProductionCell> productionCells,
                         int requiredResidents,
                         List<ReqBuildingEntry> requiredBuildings,
                         double productionBonus,
                         int maxResidents,
                         boolean nextEra,
                         String nbtPath,
                         boolean hasBuilt,
                         List<String> nbtLevels,
                         int builtCount,
                         int weight,
                         List<AddsCell> addsCells) {}

    // kind: "job", "residents", "herd" or "bonus". id is the job id for kind "job". Values for bonus are percents.
    record AddsCell(String kind, String id, int now, int max) {}

    record CostEntry(String itemId, int amount) {}
    record ReqBuildingEntry(String defId, int required, int have) {}
    record ProductionCell(Item item, int amount, int seconds, boolean locked) {}

    record UpgradeBuildingEntry(String defId, long worldPosLong, int upgradeLevel,
                                String category, String iconItem) {}

    record ClientQueueEntry(String type, String defId, long buildingWorldPos,
                            boolean locked, boolean residentTrack, long entryId, boolean started) {
        boolean isUpgrade()       { return "upgrade".equals(type); }
        boolean isRepair()        { return "repair".equals(type); }
        boolean isDemolition()    { return "demolish".equals(type); }
    }

    // -------------------------------------------------------------------------
    // Shared context passed to tab render/click methods.
    // Built once per frame (or click) in TownHubScreen; tabs are read-only.
    // -------------------------------------------------------------------------
    record TownHubTabContext(
        net.minecraft.core.BlockPos anchorPos,
        int currentEra,
        int activeResidents,
        int currentWeight,
        int maxWeight,
        List<String> boostedBuildingIds,
        Map<String, Integer> stockSnapshot,
        List<ClientQueueEntry> constructionQueue,
        List<UpgradeBuildingEntry> upgradedBuildings,
        net.minecraft.client.gui.Font font,
        TownHubMenu menu,
        List<BuildingEntry> buildingCatalog,
        int maxUpgradeLevel,
        java.util.Set<Long> activeEntryIds,
        boolean autoUpgradeEnabled,
        int buildPriority
    ) {}

    static int categoryColor(String category) {
        return switch (category) {
            case "town_center" -> 0xFFFFAA00;
            case "jobs"        -> 0xFFCC3333;
            case "gardens"     -> 0xFF33AA33;
            case "naturals"    -> 0xFF666666;
            case "buildings"   -> 0xFF885533;
            case "player"      -> 0xFF3377FF;
            default            -> 0xFF888888;
        };
    }

    static int dim(int argb) {
        int a = (argb >> 24) & 0xFF;
        int r = ((argb >> 16) & 0xFF) / 2;
        int g = ((argb >> 8) & 0xFF) / 2;
        int b = (argb & 0xFF) / 2;
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    static String formatId(String id) {
        if (id == null || id.isEmpty()) return id;
        String[] parts = id.split("_");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (!sb.isEmpty()) sb.append(" ");
            if (!part.isEmpty()) sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return sb.toString();
    }

    static void renderItemIcon(GuiGraphics g, String iconItemId, int x, int y) {
        try {
            Item item = BuiltInRegistries.ITEM.get(new ResourceLocation(iconItemId));
            if (item != Items.AIR) {
                g.renderFakeItem(new ItemStack(item), x, y);
            }
        } catch (Exception ignored) {}
    }

    static void drawPadlockIcon(GuiGraphics g, int bx, int by) {
        NbtPreviewWidget.drawPadlockIcon(g, bx, by);
    }

    // Loads item ordering from trade_prices.json; items absent from the list fall back to the end.
    static List<String> loadTradePriceOrder() {
        List<String> order = new ArrayList<>();
        try (var stream = TownHubTypes.class.getResourceAsStream("/data/onceuponatown/config/trade_prices.json")) {
            if (stream == null) return order;
            var json = com.google.gson.JsonParser.parseReader(new InputStreamReader(stream)).getAsJsonObject();
            for (var elem : json.getAsJsonArray("prices"))
                order.add(elem.getAsJsonObject().get("item").getAsString());
        } catch (Exception ignored) {}
        return order;
    }
}

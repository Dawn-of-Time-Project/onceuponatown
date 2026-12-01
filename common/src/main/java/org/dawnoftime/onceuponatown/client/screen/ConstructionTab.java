package org.dawnoftime.onceuponatown.client.screen;

import org.dawnoftime.onceuponatown.client.ClientTownGates;
import org.dawnoftime.onceuponatown.client.gui.LockOverlay;
import org.dawnoftime.onceuponatown.town.FeatureGates.Feature;
import org.dawnoftime.onceuponatown.DisplayNames;
import org.dawnoftime.onceuponatown.PlayerItems;
import org.dawnoftime.onceuponatown.client.gui.widgets.DraggableWidget;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.locale.Language;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.dawnoftime.onceuponatown.client.gui.tooltip.BuildingProductionTooltip;
import org.dawnoftime.onceuponatown.client.gui.widgets.EraProgressDraggableWidget;
import org.dawnoftime.onceuponatown.client.gui.widgets.InfoPanel;
import org.dawnoftime.onceuponatown.client.gui.widgets.NbtPreviewWidget;
import org.dawnoftime.onceuponatown.network.NetworkHelper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.dawnoftime.onceuponatown.client.screen.TownHubTypes.*;

class ConstructionTab {

    private static final ResourceLocation TEXTURE_CONSTRUCTION =
        new ResourceLocation("onceuponatown", "textures/gui/town_construction.png");

    private static final ResourceLocation ICONS_TEXTURE =
        new ResourceLocation("onceuponatown", "textures/gui/icons.png");

    // Priority icons in town_construction.png (10x10, u=200): upgrades v=3, constructions v=14, none v=25.
    private static final int[] PRIORITY_ICON_V = {25, 14, 3};
    private static final int PRIORITY_BTN_X = 155;
    private static final int PRIORITY_BTN_Y = 5;

    private static final List<String> TRADE_PRICE_ORDER = loadTradePriceOrder();

    private static final int PANEL_W            = 176;
    private static final int QUEUE_GRID_X       = 8;
    private static final int QUEUE_GRID_Y       = 8;
    private static final int QUEUE_COLS         = 9;
    private static final int AVAIL_GRID_Y_ROW0  = 140;
    private static final int CATALOG_ROWS       = 3;
    private static final int AVAIL_COLS         = 9;
    private static final int CELL               = 18;
    private static final int COLOR_SLOT_EMPTY   = 0x20FFFFFF;
    private static final int COLOR_UNKNOWN      = 0xFF888888;
    private static final int SLIDER_TRACK_W     = 120;

    private final List<BuildingEntry> buildingCatalog = new ArrayList<>();
    private List<BuildingEntry> visibleCatalog = new ArrayList<>();
    private String lastRenderedSelectedPath = "##uninitialized##";
    private int catalogScrollOffset = 0;
    private int hoveredQueueSlot = -1;
    private int hoveredCatalogSlot = -1;
    private String selectedCatalogBuildingId = null;
    private NbtPreviewWidget constructionPreview = null;

    private List<Component> pendingGridTooltip = null;
    private int pendingGridTooltipX, pendingGridTooltipY;
    private boolean hoveredInfoIcon = false;
    private boolean showInfoText = false;
    private int infoScroll = 0;
    private int infoMaxScroll = 0;

    private boolean expandedViewOpen = false;
    private NbtPreviewWidget expandedWidget = null;
    private int expandedViewLevel = 0;
    private int expandedPanelX = 0, expandedPanelY = 0, expandedPanelSize = 0;
    private boolean sliderDragging = false;
    private List<UpgradeBuildingEntry> cachedUpgradedBuildings = List.of();

    // --- Public API ---

    boolean isExpandedViewOpen() { return expandedViewOpen; }
    List<BuildingEntry> getBuildingCatalog() { return buildingCatalog; }

    void selectBuilding(String defId, int leftPos, int topPos, List<TownHubTypes.UpgradeBuildingEntry> upgradedBuildings,
                        BlockPos anchorPos) {
        BuildingEntry entry = findCatalogEntry(defId);
        if (entry != null) {
            selectedCatalogBuildingId = defId;
            updateConstructionPreview(entry, leftPos, topPos, upgradedBuildings, anchorPos);
        }
    }

    void parseCatalogFromHubData(CompoundTag hub) {
        buildingCatalog.clear();
        hub.getList("BuildingCatalog", Tag.TAG_COMPOUND).forEach(raw -> {
            CompoundTag dt = (CompoundTag) raw;
            String id = dt.getString("Id");
            String category = dt.getString("Category");
            String iconItem = dt.getString("IconItem");
            List<CostEntry> cost = new ArrayList<>();
            dt.getList("ConstructionCost", Tag.TAG_COMPOUND).forEach(cr -> {
                CompoundTag ct = (CompoundTag) cr;
                cost.add(new CostEntry(ct.getString("Item"), ct.getInt("Amount")));
            });
            List<CostEntry> playerCost = new ArrayList<>();
            dt.getList("PlayerCost", Tag.TAG_COMPOUND).forEach(cr -> {
                CompoundTag ct = (CompoundTag) cr;
                playerCost.add(new CostEntry(ct.getString("Item"), ct.getInt("Amount")));
            });

            int currentLevel = dt.getInt("CurrentLevel");
            List<BuildingProductionTooltip.Row> productionRows = new ArrayList<>();
            List<ProductionCell> productionCells = new ArrayList<>();
            ListTag prod = dt.getList("Production", Tag.TAG_COMPOUND);
            if (!prod.isEmpty()) {
                productionRows.add(new BuildingProductionTooltip.Row(null,
                    Component.translatable("onceuponatown.tooltip.produces")));
                for (Tag t : prod) {
                    CompoundTag pt = (CompoundTag) t;
                    String itemId     = pt.getString("Item");
                    int amount        = pt.getInt("Amount");
                    int seconds       = pt.getInt("EveryTicks") / 20;
                    int capacityItems = pt.getInt("CapacityItems");
                    int unlockAtLevel = pt.getInt("UnlockAtLevel");
                    boolean locked    = unlockAtLevel >= 0 && currentLevel < unlockAtLevel;
                    Item item         = BuiltInRegistries.ITEM.get(new ResourceLocation(itemId));
                    MutableComponent text = Component.literal("")
                        .append(Component.translatable(item.getDescriptionId()))
                        .append(Component.literal(" " + amount + "/" + seconds + "s"));
                    if (capacityItems > 0) {
                        text = text.append(Component.literal(" | max " + capacityItems));
                    }
                    text = text.withStyle(ChatFormatting.GRAY);
                    productionRows.add(new BuildingProductionTooltip.Row(new ItemStack(item), text, locked));
                    productionCells.add(new ProductionCell(item, amount, seconds, locked));
                }
            }
            ListTag transforms = dt.getList("Transformations", Tag.TAG_COMPOUND);
            if (!transforms.isEmpty()) {
                productionRows.add(new BuildingProductionTooltip.Row(null,
                    Component.translatable("onceuponatown.tooltip.transforms")));
                for (Tag t : transforms) {
                    CompoundTag tt = (CompoundTag) t;
                    String outputId          = tt.getString("OutputItem");
                    int outputAmount         = tt.getInt("OutputAmount");
                    int outputCapacityItems  = tt.getInt("OutputCapacityItems");
                    int seconds              = tt.getInt("EveryTicks") / 20;
                    int unlockAtLevel        = tt.getInt("UnlockAtLevel");
                    boolean locked           = unlockAtLevel >= 0 && currentLevel < unlockAtLevel;
                    Item outputItem          = BuiltInRegistries.ITEM.get(new ResourceLocation(outputId));
                    MutableComponent text = Component.literal("")
                        .append(Component.translatable(outputItem.getDescriptionId()))
                        .append(Component.literal(" " + outputAmount + "/" + seconds + "s"));
                    if (outputCapacityItems > 0) {
                        text = text.append(Component.literal(" | max " + outputCapacityItems));
                    }
                    text = text.withStyle(ChatFormatting.GRAY);
                    productionRows.add(new BuildingProductionTooltip.Row(new ItemStack(outputItem), text, locked));
                    productionCells.add(new ProductionCell(outputItem, outputAmount, seconds, locked));
                }
            }
            double productionBonus = dt.getDouble("ProductionBonus");
            if (productionBonus > 0) {
                productionRows.add(new BuildingProductionTooltip.Row(null,
                    Component.translatable("onceuponatown.tooltip.perks")));
                int percent = (int) Math.round(productionBonus * 100);
                productionRows.add(new BuildingProductionTooltip.Row(new ItemStack(Items.NETHER_STAR),
                    Component.translatable("onceuponatown.tooltip.production_bonus", percent)
                        .withStyle(ChatFormatting.GRAY)));
            }
            List<AddsCell> addsCells = new ArrayList<>();
            String spawnsJob = dt.getString("SpawnsJob");
            if (!spawnsJob.isEmpty()) addsCells.add(new AddsCell("job", spawnsJob, 1, 1));
            int resNow = dt.getInt("ResidentsNow");
            int resMax = dt.getInt("ResidentsMax");
            if (resMax > 0) addsCells.add(new AddsCell("residents", "", resNow, resMax));
            int herdNow = dt.getInt("HerdNow");
            int herdMax = dt.getInt("HerdMax");
            if (herdMax > 0) addsCells.add(new AddsCell("herd", "", herdNow, herdMax));
            int bonusNow = (int) Math.round(dt.getDouble("BonusNow") * 100);
            int bonusMax = (int) Math.round(dt.getDouble("BonusMax") * 100);
            if (bonusMax > 0) addsCells.add(new AddsCell("bonus", "", bonusNow, bonusMax));
            int residents = dt.getInt("Residents");
            if (residents > 0) {
                productionRows.add(new BuildingProductionTooltip.Row(null,
                    Component.translatable("onceuponatown.tooltip.adds")));
                Item villagerEgg = BuiltInRegistries.ITEM.get(
                    new ResourceLocation("minecraft:villager_spawn_egg"));
                productionRows.add(new BuildingProductionTooltip.Row(new ItemStack(villagerEgg),
                    Component.translatable("onceuponatown.tooltip.residents", residents)
                        .withStyle(ChatFormatting.GRAY)));
            }
            int herd = dt.getInt("Herd");
            if (herd > 0) {
                if (residents == 0) {
                    productionRows.add(new BuildingProductionTooltip.Row(null,
                        Component.translatable("onceuponatown.tooltip.adds")));
                }
                Item pigEgg = BuiltInRegistries.ITEM.get(new ResourceLocation("minecraft:pig_spawn_egg"));
                productionRows.add(new BuildingProductionTooltip.Row(new ItemStack(pigEgg),
                    Component.translatable("onceuponatown.tooltip.herd", herd)
                        .withStyle(ChatFormatting.GRAY)));
            }

            int requiredResidents = dt.getInt("RequiredResidents");
            List<ReqBuildingEntry> requiredBuildings = new ArrayList<>();
            dt.getList("RequiredBuildings", Tag.TAG_COMPOUND).forEach(rt -> {
                CompoundTag req = (CompoundTag) rt;
                requiredBuildings.add(new ReqBuildingEntry(
                    req.getString("DefId"), req.getInt("Count"), req.getInt("Have")));
            });

            int maxResidents = dt.getInt("MaxResidents");
            boolean nextEra       = dt.getBoolean("NextEra");
            String nbtPath        = dt.getString("Nbt");
            boolean hasBuilt      = dt.getBoolean("HasBuilt");
            int builtCount        = dt.getInt("BuiltCount");
            List<String> nbtLevels = new ArrayList<>();
            dt.getList("NbtLevels", Tag.TAG_STRING).forEach(t -> nbtLevels.add(t.getAsString()));
            int weight            = dt.contains("Weight") ? dt.getInt("Weight") : 1;

            Map<String, Integer> sortIndex = new HashMap<>();
            for (int i = 0; i < TRADE_PRICE_ORDER.size(); i++) sortIndex.put(TRADE_PRICE_ORDER.get(i), i);
            productionCells.sort((a, b) -> Integer.compare(
                sortIndex.getOrDefault(BuiltInRegistries.ITEM.getKey(a.item()).toString(), Integer.MAX_VALUE),
                sortIndex.getOrDefault(BuiltInRegistries.ITEM.getKey(b.item()).toString(), Integer.MAX_VALUE)
            ));

            buildingCatalog.add(new BuildingEntry(id, category, iconItem, cost, playerCost, productionRows,
                productionCells, requiredResidents, requiredBuildings,
                productionBonus, maxResidents, nextEra,
                nbtPath, hasBuilt, nbtLevels, builtCount, weight, addsCells));
        });
        // Do NOT rebuild visible catalog here; TownHubScreen calls tickEraPathChange after
    }

    void tickEraPathChange(String currentPath, List<EraProgressDraggableWidget.EraPathOption> eraTransitions) {
        boolean samePath = (currentPath == null && lastRenderedSelectedPath == null)
            || (currentPath != null && currentPath.equals(lastRenderedSelectedPath));
        if (samePath) return;
        rebuildVisibleCatalog(currentPath, eraTransitions);
        catalogScrollOffset = 0;
        if (selectedCatalogBuildingId != null) {
            boolean stillVisible = visibleCatalog.stream().anyMatch(e -> e.id().equals(selectedCatalogBuildingId));
            if (!stillVisible) { selectedCatalogBuildingId = null; constructionPreview = null; }
        }
    }

    void onTabLeave() {
        catalogScrollOffset = 0;
        constructionPreview = null;
    }

    // --- Render ---

    void render(GuiGraphics g, int leftPos, int topPos, int mx, int my, TownHubTabContext ctx) {
        hoveredQueueSlot = -1;
        hoveredCatalogSlot = -1;
        pendingGridTooltip = null;
        hoveredInfoIcon = false;

        // Zone C: queue row
        for (int col = 0; col < QUEUE_COLS; col++) {
            int sx = leftPos + QUEUE_GRID_X + col * CELL;
            int sy = topPos + QUEUE_GRID_Y + CELL - 8;

            if (col < ctx.constructionQueue().size()) {
                ClientQueueEntry qe = ctx.constructionQueue().get(col);
                BuildingEntry entry = findCatalogEntry(qe.defId());
                int color = entry != null ? TownHubTypes.categoryColor(entry.category()) : COLOR_UNKNOWN;
                g.fill(sx, sy, sx + CELL - 2, sy + CELL - 2, color);
                if (entry != null) TownHubTypes.renderItemIcon(g, entry.iconItem(), sx, sy);
                if (qe.isUpgrade()) {
                    g.pose().pushPose();
                    g.pose().translate(0, 0, 300);
                    String badge = "UP";
                    g.pose().scale(0.5f, 0.5f, 1.0f);
                    g.drawString(ctx.font(), badge, (sx + CELL - 3) * 2 - ctx.font().width(badge), (sy + CELL - 8) * 2, 0xFFFFFF, true);
                    g.pose().popPose();
                }
                if (qe.isRepair()) {
                    g.pose().pushPose();
                    g.pose().translate(0, 0, 300);
                    String badge = "FIX";
                    g.pose().scale(0.5f, 0.5f, 1.0f);
                    g.drawString(ctx.font(), badge, (sx + CELL - 3) * 2 - ctx.font().width(badge), (sy + CELL - 8) * 2, 0xFFFFFF, true);
                    g.pose().popPose();
                }
                if (qe.isDemolition()) {
                    g.pose().pushPose();
                    g.pose().translate(0, 0, 300);
                    String badge = "DEL";
                    g.pose().scale(0.5f, 0.5f, 1.0f);
                    g.drawString(ctx.font(), badge, (sx + CELL - 3) * 2 - ctx.font().width(badge), (sy + CELL - 8) * 2, 0xFFFFFF, true);
                    g.pose().popPose();
                }
                if (qe.locked()) {
                    g.pose().pushPose();
                    g.pose().translate(0, 0, 300);
                    TownHubTypes.drawPadlockIcon(g, sx, sy);
                    g.pose().popPose();
                }
                if (qe.entryId() != 0 && ctx.activeEntryIds().contains(qe.entryId())) {
                    g.pose().pushPose();
                    g.pose().translate(0, 0, 500);
                    RenderSystem.enableBlend();
                    RenderSystem.defaultBlendFunc();
                    g.blit(TEXTURE_CONSTRUCTION, sx + 4, sy + CELL - 3, 8, 6, 177f, 74f, 8, -6, 256, 256);
                    g.pose().popPose();
                }
            } else {
                g.fill(sx, sy, sx + CELL - 2, sy + CELL - 2, COLOR_SLOT_EMPTY);
            }

            if (mx >= sx && mx < sx + CELL && my >= sy && my < sy + CELL) {
                g.fill(sx, sy, sx + CELL, sy + CELL, DraggableWidget.HOVER_COLOR);
                hoveredQueueSlot = col;
            }
        }

        // Zone B: building info panel
        renderConstructionInfoPanel(g, leftPos, topPos, mx, my, ctx);

        // Build priority button (top-right corner, same spot as the toggles of the other tabs)
        int prioX = leftPos + PRIORITY_BTN_X;
        int prioY = topPos + PRIORITY_BTN_Y;
        int prioIdx = Math.max(0, Math.min(2, ctx.buildPriority()));
        g.blit(TEXTURE_CONSTRUCTION, prioX, prioY, 200, PRIORITY_ICON_V[prioIdx], 10, 10);
        if (ClientTownGates.isLocked(Feature.BUILD_PRIORITY)) LockOverlay.padlock(g, prioX, prioY, 10, 10);
        else if (isOverPriorityButton(mx, my, leftPos, topPos)) g.fill(prioX, prioY, prioX + 10, prioY + 10, DraggableWidget.HOVER_COLOR);

        // Zone A: catalog grid
        int visibleStart = catalogScrollOffset * AVAIL_COLS;
        int[] rowYOffsets = {AVAIL_GRID_Y_ROW0, AVAIL_GRID_Y_ROW0 + 18, AVAIL_GRID_Y_ROW0 + 36};
        for (int row = 0; row < CATALOG_ROWS; row++) {
            for (int col = 0; col < AVAIL_COLS; col++) {
                int catalogIdx = visibleStart + row * AVAIL_COLS + col;
                int sx = leftPos + QUEUE_GRID_X + col * CELL;
                int sy = topPos + rowYOffsets[row];

                if (catalogIdx < visibleCatalog.size()) {
                    BuildingEntry entry = visibleCatalog.get(catalogIdx);
                    boolean affordable = isAffordable(entry, ctx.currentWeight(), ctx.maxWeight(), ctx.stockSnapshot())
                        && meetsPrerequisites(entry, ctx.activeResidents());
                    boolean selected = entry.id().equals(selectedCatalogBuildingId);
                    int color = affordable
                        ? TownHubTypes.categoryColor(entry.category())
                        : TownHubTypes.dim(TownHubTypes.categoryColor(entry.category()));
                    g.fill(sx, sy, sx + CELL - 2, sy + CELL - 2, color);
                    if (selected) g.fill(sx, sy, sx + CELL - 2, sy + CELL - 2, 0x40FFFFFF);
                    TownHubTypes.renderItemIcon(g, entry.iconItem(), sx, sy);
                    if (entry.nextEra()) {
                        g.fill(sx, sy, sx + CELL - 2, sy + CELL - 2, 0x99111111);
                        g.pose().pushPose();
                        g.pose().translate(0, 0, 200);
                        TownHubTypes.drawPadlockIcon(g, sx, sy);
                        g.pose().popPose();
                    }

                    if (ctx.boostedBuildingIds().contains(entry.id())) {
                        g.pose().pushPose();
                        g.pose().translate(0, 0, 300);
                        int bx = sx + 1;
                        int by = sy + 1;
                        int bc = 0xFFFFDD44;
                        g.fill(bx + 1, by,     bx + 2, by + 1, bc);
                        g.fill(bx,     by + 1, bx + 3, by + 2, bc);
                        g.fill(bx + 1, by + 2, bx + 2, by + 3, bc);
                        g.pose().popPose();
                    }

                    if (entry.builtCount() > 0) {
                        g.pose().pushPose();
                        g.pose().translate(0, 0, 300);
                        g.pose().scale(0.5f, 0.5f, 1.0f);
                        String countText = String.valueOf(entry.builtCount());
                        int textW = ctx.font().width(countText);
                        g.drawString(ctx.font(), countText, (sx + CELL - 3) * 2 - textW, (sy + CELL - 8) * 2, 0xFFFFFF, true);
                        g.pose().popPose();
                    }
                } else {
                    g.fill(sx, sy, sx + CELL - 2, sy + CELL - 2, COLOR_SLOT_EMPTY);
                }

                if (mx >= sx && mx < sx + CELL && my >= sy && my < sy + CELL) {
                    g.fill(sx, sy, sx + CELL, sy + CELL, DraggableWidget.HOVER_COLOR);
                    hoveredCatalogSlot = visibleStart + row * AVAIL_COLS + col;
                }
            }
        }

        // Scroll indicator
        int totalRows = (visibleCatalog.size() + AVAIL_COLS - 1) / AVAIL_COLS;
        if (totalRows > CATALOG_ROWS) {
            String scrollText = (catalogScrollOffset + 1) + "/" + (totalRows - CATALOG_ROWS + 1);
            int scrollY = topPos + 208 - ctx.font().lineHeight - 2;
            g.drawString(ctx.font(), scrollText, leftPos + QUEUE_GRID_X + AVAIL_COLS * CELL - ctx.font().width(scrollText),
                scrollY, 0xFFFFFFFF, true);
        }
    }

    void renderWeightBar(GuiGraphics g, int leftPos, int topPos, int mx, int my, TownHubTabContext ctx) {
        int barX = leftPos + 7;
        int barH = 5;
        int barY = topPos + 208;
        int barW = QUEUE_COLS * CELL;

        // Empty bar background (u=1, v=223 in town_construction.png)
        g.blit(TEXTURE_CONSTRUCTION, barX, barY, barW, barH, 1f, 223f, barW, barH, 256, 256);

        boolean overfull = ctx.currentWeight() >= ctx.maxWeight();
        float fill = ctx.maxWeight() > 0 ? Math.min(1f, (float) ctx.currentWeight() / ctx.maxWeight()) : 0f;
        int fillPx = (int)(barW * fill);

        // Full bar cropped to fill progress (u=1, v=228), red tint when overfull
        if (fillPx > 0) {
            if (overfull) RenderSystem.setShaderColor(1f, 0.2f, 0.2f, 1f);
            g.blit(TEXTURE_CONSTRUCTION, barX, barY, fillPx, barH, 1f, 228f, fillPx, barH, 256, 256);
            if (overfull) RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        }

        // Ghost preview: same full bar texture at 50% opacity for the hovered building weight
        if (hoveredCatalogSlot >= 0 && hoveredCatalogSlot < visibleCatalog.size()) {
            BuildingEntry hov = visibleCatalog.get(hoveredCatalogSlot);
            int weightDelta = hov.weight();
            if (weightDelta > 0 && ctx.maxWeight() > 0) {
                float ghostFrac = (float) weightDelta / ctx.maxWeight();
                int ghostPx = (int)(barW * Math.min(1f - fill, ghostFrac));
                if (ghostPx > 0) {
                    RenderSystem.enableBlend();
                    RenderSystem.defaultBlendFunc();
                    RenderSystem.setShaderColor(1f, 1f, 1f, 0.5f);
                    g.blit(TEXTURE_CONSTRUCTION, barX + fillPx, barY, ghostPx, barH, 1f + fillPx, 228f, ghostPx, barH, 256, 256);
                    RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                }
            }
        }

        String label = Component.translatable("onceuponatown.catalog.space_remaining").getString()
                + " : " + ctx.currentWeight() + "/" + ctx.maxWeight();
        g.drawString(ctx.font(), label, leftPos + QUEUE_GRID_X, barY - ctx.font().lineHeight - 2, 0xFFFFFFFF, true);
    }

    void renderTooltips(GuiGraphics g, int leftPos, int topPos, int mx, int my, TownHubTabContext ctx) {
        if (isOverPriorityButton(mx, my, leftPos, topPos)) {
            String suffix = switch (ctx.buildPriority()) {
                case 1 -> "constructions";
                case 2 -> "upgrades";
                default -> "free";
            };
            Component stateLabel = Component.translatable("onceuponatown.ui.build_priority.tooltip." + suffix)
                .withStyle(ctx.buildPriority() == 0 ? ChatFormatting.GRAY : ChatFormatting.GREEN);
            g.renderComponentTooltip(ctx.font(), LockOverlay.withReason(List.of(
                Component.translatable("onceuponatown.ui.build_priority.tooltip"),
                stateLabel
            ), ClientTownGates.lock(Feature.BUILD_PRIORITY)), mx, my);
            return;
        }
        if (hoveredQueueSlot >= 0 && hoveredQueueSlot < ctx.constructionQueue().size()) {
            ClientQueueEntry qe = ctx.constructionQueue().get(hoveredQueueSlot);
            List<Component> lines = new ArrayList<>();
            if (qe.isUpgrade()) {
                lines.add(Component.literal("Upgrade: ").append(DisplayNames.building(qe.defId())));
            } else if (qe.isDemolition()) {
                lines.add(Component.literal("Demolition: ").append(DisplayNames.building(qe.defId())));
            } else if (qe.isRepair()) {
                lines.add(Component.literal("Repair: ").append(DisplayNames.building(qe.defId())));
            } else {
                lines.add(DisplayNames.building(qe.defId()));
            }
            if (qe.locked()) {
                lines.add(Component.translatable("onceuponatown.ui.construction.village_locked").withStyle(s -> s.withColor(DraggableWidget.TOOLTIP_GRAY)));
            } else if (!qe.started()) {
                lines.add(Component.literal("Shift + Right-click to remove").withStyle(s -> s.withColor(0x888888)));
            }
            g.renderComponentTooltip(ctx.font(), lines, mx, my);
        } else if (hoveredCatalogSlot >= 0 && hoveredCatalogSlot < visibleCatalog.size()) {
            BuildingEntry entry = visibleCatalog.get(hoveredCatalogSlot);
            List<Component> lines = new ArrayList<>();
            lines.add(DisplayNames.building(entry.id()));
            int catColor = TownHubTypes.categoryColor(entry.category()) & 0x00FFFFFF;
            lines.add(Component.literal(TownHubTypes.formatId(entry.category())).withStyle(s -> s.withColor(catColor)));
            if (entry.nextEra()) {
                lines.add(Component.translatable("onceuponatown.ui.construction.next_era").withStyle(s -> s.withColor(0xAAAAAA)));
                g.renderComponentTooltip(ctx.font(), lines, mx, my);
                return;
            }
            for (CostEntry ce : entry.cost()) {
                int have = ctx.stockSnapshot().getOrDefault(ce.itemId(), 0);
                boolean ok = have >= ce.amount();
                int color = ok ? 0x55FF55 : 0xFF5555;
                String itemName = ce.itemId().contains(":")
                    ? ce.itemId().substring(ce.itemId().indexOf(':') + 1) : ce.itemId();
                lines.add(Component.literal(have + "/" + ce.amount() + " " + TownHubTypes.formatId(itemName))
                    .withStyle(s -> s.withColor(color)));
            }
            if (!entry.playerCost().isEmpty()) {
                lines.add(Component.literal("Player").withStyle(s -> s.withColor(0xAAAAAA).withItalic(true)));
                var mc = Minecraft.getInstance();
                for (CostEntry ce : entry.playerCost()) {
                    Item pcItem = BuiltInRegistries.ITEM.get(new ResourceLocation(ce.itemId()));
                    int have = mc.player != null ? PlayerItems.count(mc.player, pcItem) : 0;
                    boolean ok = have >= ce.amount();
                    int color = ok ? 0x55FF55 : 0xFF5555;
                    String itemName = ce.itemId().contains(":")
                        ? ce.itemId().substring(ce.itemId().indexOf(':') + 1) : ce.itemId();
                    lines.add(Component.literal(have + "/" + ce.amount() + " " + TownHubTypes.formatId(itemName))
                        .withStyle(s -> s.withColor(color)));
                }
            }
            if (entry.requiredResidents() > 0) {
                boolean met = ctx.activeResidents() >= entry.requiredResidents();
                lines.add(Component.literal(ctx.activeResidents() + "/" + entry.requiredResidents() + " active residents")
                    .withStyle(s -> s.withColor(met ? 0x55FF55 : 0xFF5555)));
            }
            for (ReqBuildingEntry req : entry.requiredBuildings()) {
                boolean met = req.have() >= req.required();
                lines.add(Component.literal(req.have() + "/" + req.required() + " ").append(DisplayNames.building(req.defId()))
                    .withStyle(s -> s.withColor(met ? 0x55FF55 : 0xFF5555)));
            }
            int wCost = entry.weight();
            boolean weightOk = ctx.currentWeight() + wCost <= ctx.maxWeight();
            lines.add(Component.literal(wCost + " weight")
                .withStyle(s -> s.withColor(weightOk ? 0x55FF55 : 0xFF5555)));
            g.renderComponentTooltip(ctx.font(), lines, mx, my);
        } else if (pendingGridTooltip != null) {
            g.renderComponentTooltip(ctx.font(), pendingGridTooltip, pendingGridTooltipX, pendingGridTooltipY);
        } else if (hoveredInfoIcon && selectedCatalogBuildingId != null) {
            g.renderComponentTooltip(ctx.font(), List.of(
                Component.translatable(showInfoText
                    ? "onceuponatown.ui.building_info.tooltip.back"
                    : "onceuponatown.ui.building_info.tooltip")
            ), mx, my);
        }
    }

    void renderExpandedView(GuiGraphics g, int screenW, int screenH, int mx, int my, Font font) {
        g.fill(0, 0, screenW, screenH, 0xC0000000);
        if (expandedWidget != null) expandedWidget.render(g, mx, my, 0f);

        BuildingEntry sel = selectedCatalogBuildingId != null ? findCatalogEntry(selectedCatalogBuildingId) : null;
        if (sel == null) return;

        int totalLevels = 1 + sel.nbtLevels().size();
        if (totalLevels > 1) {
            int navY = expandedPanelY + expandedPanelSize + 12;
            int cx = screenW / 2;
            int trackLeft = cx - SLIDER_TRACK_W / 2;
            int trackY = navY + 14;

            String levelText = "Level " + (expandedViewLevel + 1) + " / " + totalLevels;
            g.drawCenteredString(font, levelText, cx, navY + 2, 0xFFCCCCCC);

            g.fill(trackLeft, trackY, trackLeft + SLIDER_TRACK_W, trackY + 4, 0xFF333333);

            int thumbX = trackLeft + (expandedViewLevel * SLIDER_TRACK_W) / (totalLevels - 1);
            if (thumbX > trackLeft) g.fill(trackLeft, trackY, thumbX, trackY + 4, 0xFF888888);

            boolean thumbHover = mx >= thumbX - 4 && mx < thumbX + 4 && my >= trackY - 4 && my < trackY + 8;
            g.fill(thumbX - 4, trackY - 4, thumbX + 4, trackY + 8, thumbHover || sliderDragging ? 0xFFCCCCCC : 0xFFAAAAAA);
        }

        g.drawCenteredString(font, "ESC to close", screenW / 2,
            expandedPanelY + expandedPanelSize + (totalLevels > 1 ? 40 : 14), 0xFF666666);
    }

    // --- Input handlers ---

    boolean handleClick(double mX, double mY, int button,
                        int leftPos, int topPos, int screenW, int screenH,
                        TownHubTabContext ctx) {
        if (expandedViewOpen) {
            if (button == 0) handleExpandedViewClick(mX, mY, screenW, ctx);
            return true;
        }
        // Build priority button cycles free -> constructions first -> upgrades first
        if (button == 0 && isOverPriorityButton(mX, mY, leftPos, topPos)) {
            if (!ClientTownGates.isLocked(Feature.BUILD_PRIORITY)) {
                NetworkHelper.sendCycleBuildPriorityPacket.accept(ctx.anchorPos());
            }
            return true;
        }
        // Queue slot: shift + right-click removes
        if (button == 1 && Screen.hasShiftDown() && hoveredQueueSlot >= 0
                && hoveredQueueSlot < ctx.constructionQueue().size()
                && !ctx.constructionQueue().get(hoveredQueueSlot).locked()) {
            NetworkHelper.sendRemoveQueuedBuildingPacket.accept(ctx.anchorPos(), hoveredQueueSlot);
            return true;
        }
        // Info button: swaps the preview zone between the 3D view and the description text
        if (button == 0 && selectedCatalogBuildingId != null && hasInfoText(selectedCatalogBuildingId)) {
            int iconX = leftPos + 9;
            int iconY = topPos + 114;
            if (mX >= iconX && mX < iconX + 8 && mY >= iconY && mY < iconY + 8) {
                showInfoText = !showInfoText;
                infoScroll = 0;
                return true;
            }
        }
        // Expand button: opens fullscreen NBT view for selected building
        if (button == 0 && !showInfoText && selectedCatalogBuildingId != null && constructionPreview != null) {
            int expBtnX = leftPos + 63;
            int expBtnY = topPos + 109;
            if (mX >= expBtnX && mX < expBtnX + 16 && mY >= expBtnY && mY < expBtnY + 16) {
                openExpandedView(screenW, screenH, ctx);
                return true;
            }
        }
        // Construction preview: forward clicks so drag-to-rotate works
        if (!showInfoText && constructionPreview != null && constructionPreview.mouseClicked(mX, mY, button)) return true;
        // Catalog slot: left-click selects and populates Zone B
        if (button == 0 && hoveredCatalogSlot >= 0 && hoveredCatalogSlot < visibleCatalog.size()) {
            BuildingEntry catalogEntry = visibleCatalog.get(hoveredCatalogSlot);
            if (!catalogEntry.id().equals(selectedCatalogBuildingId)) {
                showInfoText = false;
                infoScroll = 0;
            }
            selectedCatalogBuildingId = catalogEntry.id();
            updateConstructionPreview(catalogEntry, leftPos, topPos, ctx.upgradedBuildings(), ctx.anchorPos());
            return true;
        }
        // Construct button: left-click queues the selected building
        if (button == 0) {
            int btnW = 46;
            int btnX = leftPos + QUEUE_GRID_X + (AVAIL_COLS * CELL) - 2 - btnW;
            int btnY = topPos + 126;
            if (mX >= btnX && mX < btnX + btnW && mY >= btnY && mY < btnY + 11) {
                BuildingEntry sel = selectedCatalogBuildingId != null ? findCatalogEntry(selectedCatalogBuildingId) : null;
                if (canConstruct(sel, ctx)) {
                    NetworkHelper.sendQueueBuildingPacket.accept(ctx.anchorPos(), sel.id());
                }
                return true;
            }
        }
        // Block item interaction in construction tab
        return true;
    }

    boolean handleDrag(double mX, double mY, int button, double dX, double dY) {
        if (expandedViewOpen) {
            if (sliderDragging) {
                BuildingEntry sel = selectedCatalogBuildingId != null ? findCatalogEntry(selectedCatalogBuildingId) : null;
                if (sel != null) {
                    int totalLevels = 1 + sel.nbtLevels().size();
                    int cx = expandedPanelX + expandedPanelSize / 2;
                    int trackLeft = cx - SLIDER_TRACK_W / 2;
                    int newLevel = computeSliderLevel((int) mX, trackLeft, totalLevels);
                    if (newLevel != expandedViewLevel) {
                        expandedViewLevel = newLevel;
                        applyExpandedLevel(sel, cachedUpgradedBuildings);
                    }
                }
                return true;
            }
            if (expandedWidget != null) expandedWidget.mouseDragged(mX, mY, button, dX, dY);
            return true;
        }
        if (!showInfoText && constructionPreview != null) return constructionPreview.mouseDragged(mX, mY, button, dX, dY);
        return true;
    }

    boolean handleRelease(double mX, double mY, int button) {
        if (expandedViewOpen) {
            if (sliderDragging) {
                sliderDragging = false;
                return true;
            }
            if (expandedWidget != null) expandedWidget.mouseReleased(mX, mY, button);
            return true;
        }
        if (!showInfoText && constructionPreview != null && constructionPreview.mouseReleased(mX, mY, button)) return true;
        return true;
    }

    boolean handleScroll(double mX, double mY, double delta) {
        if (expandedViewOpen && expandedWidget != null) {
            expandedWidget.mouseScrolled(mX, mY, delta);
            return true;
        }
        if (showInfoText && infoZoneHit(mX, mY)) {
            infoScroll = Math.max(0, Math.min(infoMaxScroll, infoScroll - (int) Math.signum(delta) * 9));
            return true;
        }
        if (!showInfoText && constructionPreview != null && constructionPreview.mouseScrolled(mX, mY, delta)) return true;
        int totalRows = (visibleCatalog.size() + AVAIL_COLS - 1) / AVAIL_COLS;
        int maxOffset = Math.max(0, totalRows - CATALOG_ROWS);
        catalogScrollOffset = Math.max(0, Math.min(maxOffset, catalogScrollOffset - (int) Math.signum(delta)));
        return true;
    }

    boolean handleKeyPress(int keyCode) {
        if (expandedViewOpen && keyCode == 256) { // GLFW_KEY_ESCAPE
            expandedViewOpen = false;
            expandedWidget = null;
            sliderDragging = false;
            return true;
        }
        return false;
    }

    // --- Private ---

    private static boolean isOverPriorityButton(double mx, double my, int leftPos, int topPos) {
        int x = leftPos + PRIORITY_BTN_X;
        int y = topPos + PRIORITY_BTN_Y;
        return mx >= x && mx < x + 10 && my >= y && my < y + 10;
    }

    private void rebuildVisibleCatalog(String selectedPath,
                                       List<EraProgressDraggableWidget.EraPathOption> transitions) {
        lastRenderedSelectedPath = selectedPath;
        if (selectedPath == null || transitions.isEmpty()) {
            visibleCatalog = new ArrayList<>(buildingCatalog);
            return;
        }
        Set<String> allowedIds = null;
        for (EraProgressDraggableWidget.EraPathOption opt : transitions) {
            if (opt.id().equals(selectedPath)) {
                allowedIds = new HashSet<>();
                for (EraProgressDraggableWidget.UnlockEntry u : opt.unlocked()) {
                    allowedIds.add(u.defId());
                }
                break;
            }
        }
        if (allowedIds == null) {
            visibleCatalog = new ArrayList<>(buildingCatalog);
            return;
        }
        final Set<String> allowed = allowedIds;
        List<BuildingEntry> filtered = new ArrayList<>();
        for (BuildingEntry e : buildingCatalog) {
            if (!e.nextEra() || allowed.contains(e.id())) filtered.add(e);
        }
        visibleCatalog = filtered;
    }

    private void renderConstructionInfoPanel(GuiGraphics g, int leftPos, int topPos,
                                             int mx, int my, TownHubTabContext ctx) {
        BuildingEntry sel = selectedCatalogBuildingId != null ? findCatalogEntry(selectedCatalogBuildingId) : null;

        g.drawString(ctx.font(), "Preview", leftPos + 8,  topPos + 42, 0xFFFFFFFF, true);
        g.drawString(ctx.font(), Component.translatable("onceuponatown.tooltip.adds").getString(), leftPos + 80, topPos + 42, 0xFFFFFFFF, true);

        if (sel != null) {

            infoZoneX = leftPos + 8;
            infoZoneY = topPos + 44;
            boolean textMode = showInfoText && hasInfoText(sel.id());

            // 3D NBT preview fills the left zone, or the description text when toggled
            if (textMode) {
                renderInfoText(g, sel.id(), ctx.font());
            } else if (constructionPreview != null) {
                constructionPreview.render(g, mx, my, 0f);
            }

            // Right zone: 5-column x 4-row production grid
            int[] colXs = { leftPos + 80, leftPos + 98, leftPos + 116, leftPos + 134, leftPos + 152 };
            int[] rowYs = { topPos + 54,  topPos + 72,  topPos + 90,   topPos + 108 };
            List<ProductionCell> cells = sel.productionCells();
            int cellIdx = 0;
            outer:
            for (int row = 0; row < 4; row++) {
                for (int col = 0; col < 5; col++) {
                    if (cellIdx >= cells.size()) break outer;
                    ProductionCell cell = cells.get(cellIdx++);
                    int cx = colXs[col];
                    int cy = rowYs[row];
                    boolean hover = mx >= cx && mx < cx + 16 && my >= cy && my < cy + 16;
                    if (hover) {
                        g.fill(cx, cy, cx + 16, cy + 16, DraggableWidget.HOVER_COLOR);
                        List<Component> tip = new ArrayList<>();
                        tip.add(cell.item().getDefaultInstance().getHoverName().copy()
                            .withStyle(s -> s.withColor(0xFFFFFFFF)));
                        if (cell.seconds() > 0) {
                            tip.add(Component.literal(cell.amount() + "/" + cell.seconds() + "s")
                                .withStyle(ChatFormatting.GRAY));
                        }
                        pendingGridTooltip = tip;
                        pendingGridTooltipX = mx;
                        pendingGridTooltipY = my;
                    }
                    ItemStack stack = new ItemStack(cell.item(), cell.amount());
                    g.renderFakeItem(stack, cx, cy);
                    g.renderItemDecorations(ctx.font(), stack, cx, cy);
                    if (cell.locked()) {
                        g.pose().pushPose();
                        g.pose().translate(0, 0, 200);
                        NbtPreviewWidget.drawPadlockIcon(g, cx, cy);
                        g.pose().popPose();
                    }
                }
            }

            // "Adds" slots follow the production cells
            List<AddsCell> adds = sel.addsCells();
            for (int k = 0; k < adds.size(); k++) {
                int slot = cells.size() + k;
                if (slot >= 20) break;
                AddsCell ac = adds.get(k);
                int cx = colXs[slot % 5];
                int cy = rowYs[slot / 5];
                boolean hover = mx >= cx && mx < cx + 16 && my >= cy && my < cy + 16;
                if (hover) {
                    g.fill(cx, cy, cx + 16, cy + 16, DraggableWidget.HOVER_COLOR);
                    pendingGridTooltip = buildAddsTooltip(ac);
                    pendingGridTooltipX = mx;
                    pendingGridTooltipY = my;
                }
                int badge = ac.now();
                if ("bonus".equals(ac.kind())) {
                    g.renderFakeItem(new ItemStack(Items.NETHER_STAR), cx, cy);
                } else {
                    float[] uv = switch (ac.kind()) {
                        case "residents" -> new float[]{16f, 64f};
                        case "herd"      -> new float[]{0f, 64f};
                        default          -> InfoPanel.jobIconUV(ac.id());
                    };
                    RenderSystem.enableBlend();
                    RenderSystem.defaultBlendFunc();
                    g.blit(ICONS_TEXTURE, cx, cy, 16, 16, uv[0], uv[1], 16, 16, 128, 128);
                    RenderSystem.disableBlend();
                }
                if (!"job".equals(ac.kind()) && badge > 0) {
                    String txt = String.valueOf(badge);
                    g.pose().pushPose();
                    g.pose().translate(0, 0, 200);
                    g.drawString(ctx.font(), txt, cx + 17 - ctx.font().width(txt), cy + 9, 0xFFFFFFFF, true);
                    g.pose().popPose();
                }
            }
        }

        // Construct button
        int btnW = 37;
        int btnX = leftPos + QUEUE_GRID_X + (AVAIL_COLS * CELL) - 2 - btnW + 1;
        int btnY = topPos + 127;
        int btnH = 10;
        boolean canConstruct = canConstruct(sel, ctx);
        boolean btnHover = canConstruct && mx >= btnX && mx < btnX + btnW && my >= btnY && my < btnY + btnH;
        String btnText = "Build";
        if (canConstruct) {
            g.blit(TEXTURE_CONSTRUCTION, btnX, btnY, btnW, btnH, 177f, 45f, btnW, btnH, 256, 256);
            if (btnHover) g.fill(btnX, btnY, btnX + btnW, btnY + btnH, DraggableWidget.HOVER_COLOR);
            g.drawString(ctx.font(), btnText, btnX + (btnW - ctx.font().width(btnText)) / 2, btnY + 1, 0xFFFFFFFF, true);
        } else {
            g.blit(TEXTURE_CONSTRUCTION, btnX, btnY, btnW, btnH, 177f, 56f, btnW, btnH, 256, 256);
            g.drawString(ctx.font(), btnText, btnX + (btnW - ctx.font().width(btnText)) / 2, btnY + 1, 0xFFFFFFFF, true);
        }

        // Expand button: bottom-right corner of the NBT preview zone
        if (sel != null && constructionPreview != null && !showInfoText) {
            int expBtnX = leftPos + 63;
            int expBtnY = topPos + 109;
            boolean expHover = mx >= expBtnX && mx < expBtnX + 16 && my >= expBtnY && my < expBtnY + 16;
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            if (expHover) g.fill(expBtnX, expBtnY, expBtnX + 16, expBtnY + 16, DraggableWidget.HOVER_COLOR);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            g.blit(TEXTURE_CONSTRUCTION, expBtnX, expBtnY, 16, 16, 177f, 1f, 16, 16, 256, 256);
            g.pose().popPose();
        }

        // Info icon: bottom-left of preview zone, 2px padding from border
        if (sel != null) {
            if (hasInfoText(sel.id())) {
                int iconX = leftPos + 9;
                int iconY = topPos + 114;
                hoveredInfoIcon = mx >= iconX && mx < iconX + 8 && my >= iconY && my < iconY + 8;
                g.pose().pushPose();
                g.pose().translate(0, 0, 200);
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                g.blit(ICONS_TEXTURE, iconX, iconY, 8, 8, 20f, 36f, 8, 8, 128, 128);
                if (hoveredInfoIcon) g.fill(iconX, iconY, iconX + 8, iconY + 8, DraggableWidget.HOVER_COLOR);
                g.pose().popPose();
            }
        }
    }

    private int infoZoneX = 0;
    private int infoZoneY = 0;

    private static boolean hasInfoText(String defId) {
        return Language.getInstance().has(DisplayNames.buildingDescriptionKey(defId));
    }

    private boolean infoZoneHit(double mX, double mY) {
        return mX >= infoZoneX && mX < infoZoneX + 76 && mY >= infoZoneY && mY < infoZoneY + 82;
    }

    private void renderInfoText(GuiGraphics g, String defId, Font font) {
        String raw = Language.getInstance().getOrDefault(DisplayNames.buildingDescriptionKey(defId));
        List<net.minecraft.util.FormattedCharSequence> lines = font.split(Component.literal(raw), 66);
        int clipTop = infoZoneY + 11;
        int clipBottom = infoZoneY + 80;
        int visibleH = clipBottom - clipTop;
        int contentH = lines.size() * font.lineHeight;
        infoMaxScroll = Math.max(0, contentH - visibleH);
        infoScroll = Math.min(infoScroll, infoMaxScroll);
        g.enableScissor(infoZoneX - 1, clipTop, infoZoneX + 71, clipBottom);
        int y = clipTop - infoScroll;
        for (net.minecraft.util.FormattedCharSequence line : lines) {
            g.drawString(font, line, infoZoneX + 1, y, 0xFFFFFFFF, true);
            y += font.lineHeight;
        }
        g.disableScissor();
    }

    private static List<Component> buildAddsTooltip(AddsCell ac) {
        List<Component> tip = new ArrayList<>();
        int white = 0xFFFFFFFF;
        switch (ac.kind()) {
            case "job" -> addsTooltipLines(tip, DisplayNames.job(ac.id()), ac, "");
            case "residents" -> addsTooltipLines(tip, Component.translatable("onceuponatown.tooltip.adds_residents"), ac, "");
            case "herd" -> addsTooltipLines(tip, Component.translatable("onceuponatown.tooltip.adds_herd"), ac, "");
            default -> addsTooltipLines(tip, Component.translatable("onceuponatown.tooltip.adds_production"), ac, "%");
        }
        return tip;
    }

    private static void addsTooltipLines(List<Component> tip, MutableComponent title, AddsCell ac, String suffix) {
        tip.add(title.withStyle(s -> s.withColor(0xFFFFFFFF)));
        tip.add(Component.literal(ac.now() + "/" + ac.max() + suffix).withStyle(ChatFormatting.GRAY));
    }

    private void updateConstructionPreview(BuildingEntry entry, int leftPos, int topPos,
                                           List<TownHubTypes.UpgradeBuildingEntry> upgradedBuildings,
                                           BlockPos anchorPos) {
        if (constructionPreview == null) {
            constructionPreview = new NbtPreviewWidget(leftPos + 8, topPos + 44, 76, 82);
        }
        if (entry == null) {
            constructionPreview = null;
            return;
        }
        constructionPreview.setAnchorPos(anchorPos);
        int maxUnlocked = getMaxUnlockedForSelected(entry, upgradedBuildings);
        int totalLevels = 1 + entry.nbtLevels().size();
        int previewLevel = entry.hasBuilt() ? Math.min(maxUnlocked, totalLevels - 1) : 0;
        String nbt = (previewLevel == 0 || entry.nbtLevels().isEmpty())
            ? entry.nbtPath()
            : entry.nbtLevels().get(Math.min(previewLevel - 1, entry.nbtLevels().size() - 1));
        constructionPreview.setStructure(nbt);
        constructionPreview.setLocked(entry.nextEra() || !entry.hasBuilt());
    }

    BuildingEntry findCatalogEntry(String defId) {
        for (BuildingEntry e : buildingCatalog) {
            if (e.id().equals(defId)) return e;
        }
        return null;
    }

    // Shared by the Build button rendering and its click, so a greyed out button never does anything.
    private boolean canConstruct(BuildingEntry sel, TownHubTabContext ctx) {
        return sel != null && !sel.nextEra()
            && !("town_center".equals(sel.category()) && sel.hasBuilt())
            && isAffordable(sel, ctx.currentWeight(), ctx.maxWeight(), ctx.stockSnapshot())
            && meetsPrerequisites(sel, ctx.activeResidents());
    }

    private boolean meetsPrerequisites(BuildingEntry entry, int activeResidents) {
        if (entry.requiredResidents() > 0 && activeResidents < entry.requiredResidents()) return false;
        for (ReqBuildingEntry req : entry.requiredBuildings()) {
            if (req.have() < req.required()) return false;
        }
        return true;
    }

    private boolean isAffordable(BuildingEntry entry, int currentWeight, int maxWeight,
                                  Map<String, Integer> stockSnapshot) {
        for (CostEntry ce : entry.cost()) {
            if (stockSnapshot.getOrDefault(ce.itemId(), 0) < ce.amount()) return false;
        }
        if (!entry.playerCost().isEmpty()) {
            var mc = Minecraft.getInstance();
            if (mc.player != null) {
                for (CostEntry ce : entry.playerCost()) {
                    Item item = BuiltInRegistries.ITEM.get(new ResourceLocation(ce.itemId()));
                    if (PlayerItems.count(mc.player, item) < ce.amount()) return false;
                }
            }
        }
        return currentWeight + entry.weight() <= maxWeight;
    }

    private void openExpandedView(int screenW, int screenH, TownHubTabContext ctx) {
        BuildingEntry sel = selectedCatalogBuildingId != null ? findCatalogEntry(selectedCatalogBuildingId) : null;
        if (sel == null) return;
        expandedPanelSize = Math.min(screenW, screenH) - 60;
        expandedPanelX = (screenW - expandedPanelSize) / 2;
        expandedPanelY = (screenH - expandedPanelSize) / 2 - 15;
        expandedWidget = new NbtPreviewWidget(expandedPanelX, expandedPanelY, expandedPanelSize, expandedPanelSize);
        expandedWidget.setAnchorPos(ctx.anchorPos());
        expandedWidget.setScale(expandedPanelSize / 10.0f);
        cachedUpgradedBuildings = ctx.upgradedBuildings();
        int maxUnlocked = getMaxUnlockedForSelected(sel, cachedUpgradedBuildings);
        int totalLevels = 1 + sel.nbtLevels().size();
        expandedViewLevel = sel.hasBuilt() ? Math.min(maxUnlocked, totalLevels - 1) : 0;
        applyExpandedLevel(sel, cachedUpgradedBuildings);
        expandedViewOpen = true;
    }

    private int getMaxUnlockedForSelected(BuildingEntry sel, List<UpgradeBuildingEntry> upgraded) {
        if (!sel.hasBuilt()) return 0;
        int max = 0;
        for (UpgradeBuildingEntry u : upgraded) {
            if (u.defId().equals(sel.id())) max = Math.max(max, u.upgradeLevel());
        }
        return max;
    }

    private void applyExpandedLevel(BuildingEntry sel, List<UpgradeBuildingEntry> upgraded) {
        if (expandedWidget == null) return;
        int maxUnlocked = getMaxUnlockedForSelected(sel, upgraded);
        boolean locked = !sel.hasBuilt() || expandedViewLevel > maxUnlocked;
        String nbt = (expandedViewLevel == 0 || sel.nbtLevels().isEmpty())
            ? sel.nbtPath()
            : sel.nbtLevels().get(Math.min(expandedViewLevel - 1, sel.nbtLevels().size() - 1));
        expandedWidget.setStructure(nbt);
        expandedWidget.setLocked(locked);
    }

    private void handleExpandedViewClick(double mX, double mY, int screenW, TownHubTabContext ctx) {
        cachedUpgradedBuildings = ctx.upgradedBuildings();
        BuildingEntry sel = selectedCatalogBuildingId != null ? findCatalogEntry(selectedCatalogBuildingId) : null;
        if (sel == null) return;
        int totalLevels = 1 + sel.nbtLevels().size();
        if (totalLevels > 1) {
            int navY = expandedPanelY + expandedPanelSize + 12;
            int trackY = navY + 14;
            int cx = screenW / 2;
            int trackLeft = cx - SLIDER_TRACK_W / 2;
            boolean onSlider = mX >= trackLeft - 4 && mX <= trackLeft + SLIDER_TRACK_W + 4
                && mY >= trackY - 4 && mY < trackY + 8;
            if (onSlider) {
                sliderDragging = true;
                int newLevel = computeSliderLevel((int) mX, trackLeft, totalLevels);
                if (newLevel != expandedViewLevel) {
                    expandedViewLevel = newLevel;
                    applyExpandedLevel(sel, cachedUpgradedBuildings);
                }
                return;
            }
        }
        if (expandedWidget != null) expandedWidget.mouseClicked(mX, mY, 0);
    }

    private int computeSliderLevel(int mouseX, int trackLeft, int totalLevels) {
        if (totalLevels <= 1) return 0;
        float t = (float)(mouseX - trackLeft) / SLIDER_TRACK_W;
        return Math.round(Math.max(0f, Math.min(1f, t)) * (totalLevels - 1));
    }

}

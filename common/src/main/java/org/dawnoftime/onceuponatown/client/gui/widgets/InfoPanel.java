package org.dawnoftime.onceuponatown.client.gui.widgets;

import org.dawnoftime.onceuponatown.DisplayNames;
import org.dawnoftime.onceuponatown.Ids;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import org.dawnoftime.onceuponatown.client.renderer.PingRenderer;
import org.dawnoftime.onceuponatown.town.TownLogEntry;

import java.io.InputStreamReader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Info and Log tabs of the hub widget: village summary, workers and production on one side, the activity log on the other.
public class InfoPanel extends HubPanel {

    private static final ResourceLocation BACKGROUND_TEX =
        new ResourceLocation("onceuponatown", "textures/gui/widget_hub.png");
    private static final int TEX_SIZE = 256;

    private static final int ITEM_H      = 16;
    private static final int CELL_SIZE   = 18;
    private static final int PADDING     = 3;
    private static final int MAX_COLS    = CONTENT_W / CELL_SIZE;   // 8

    // Section title ribbon (182x17 in the sheet): as wide as the board plus SEC_OVERHANG px on each side, so it wraps
    // the page like a marker. It is drawn over the board frame, vertically clipped to the content view.
    private static final int SEC_U = 0;
    private static final int SEC_V = 220;
    private static final int SEC_W = 182;
    private static final int SEC_H = 17;
    private static final int SEC_OVERHANG = 3;
    private static final int SEC_TEXT_DX = 16;   // text offset from the board's left edge

    private static final int COLOR_SECTION_TEXT = 0xFFFFFFFF;
    private static final int COLOR_BODY_TEXT    = 0xFFFFFFFF;

    private static final ResourceLocation ICONS_TEXTURE =
        new ResourceLocation("onceuponatown", "textures/gui/icons.png");
    private static final ResourceLocation TEXTURE_UPGRADE =
        new ResourceLocation("onceuponatown", "textures/gui/town_upgrade.png");

    private static final List<String> TRADE_PRICE_ORDER = loadTradePriceOrder();

    private static List<String> loadTradePriceOrder() {
        List<String> order = new ArrayList<>();
        try (var stream = InfoPanel.class.getResourceAsStream("/data/onceuponatown/config/trade_prices.json")) {
            if (stream == null) return order;
            var json = com.google.gson.JsonParser.parseReader(new InputStreamReader(stream)).getAsJsonObject();
            for (var elem : json.getAsJsonArray("prices"))
                order.add(elem.getAsJsonObject().get("item").getAsString());
        } catch (Exception ignored) {}
        return order;
    }

    // false = Info, true = Log
    private boolean showLogs = false;

    // Activity log entries: newest first (index 0 = most recent)
    private final ArrayDeque<TownLogEntry> logEntries = new ArrayDeque<>();

    private enum RowType { WORKERS_ROW, ITEM, SECTION_HEADER, PROD_GRID, TRANSFORM_GRID, LOG_LINE }
    // group: log entry index shared by all wrapped lines of one entry (-1 for non-log rows)
    private record Row(ItemStack icon, Component text, RowType type, List<Component> tooltip, FormattedCharSequence fcs, ResourceLocation tex, int texU, int texV, int texW, int texH, int group) {
        Row(ItemStack icon, Component text, RowType type) { this(icon, text, type, null, null, null, 0, 0, 16, 16, -1); }
        Row(ItemStack icon, Component text, RowType type, List<Component> tooltip) { this(icon, text, type, tooltip, null, null, 0, 0, 16, 16, -1); }
        Row(FormattedCharSequence fcs, int group) { this(null, null, RowType.LOG_LINE, null, fcs, null, 0, 0, 16, 16, group); }
        Row(FormattedCharSequence fcs, ResourceLocation tex, int texU, int texV, int group) { this(null, null, RowType.LOG_LINE, null, fcs, tex, texU, texV, 16, 16, group); }
        Row(ResourceLocation tex, int texU, int texV, Component text, RowType type, List<Component> tooltip) { this(null, text, type, tooltip, null, tex, texU, texV, 16, 16, -1); }
        Row(ResourceLocation tex, int texU, int texV, int texW, int texH, Component text, RowType type, List<Component> tooltip) { this(null, text, type, tooltip, null, tex, texU, texV, texW, texH, -1); }
    }

    // Grid cells for production and transformation sections
    private record GridCell(ItemStack stack, boolean locked, int perMin) {}
    private record WorkerEntry(String jobId, BlockPos pos) {}

    private final List<Row>         rows            = new ArrayList<>();
    private final List<GridCell>    productionCells = new ArrayList<>();
    private final List<GridCell>    transformCells  = new ArrayList<>();
    private final List<WorkerEntry> workerEntries   = new ArrayList<>();

    // Deferred tooltip (set during scissored render, drawn after disableScissor)
    private List<Component> pendingTooltipLines = null;
    private int             pendingTooltipX     = 0;
    private int             pendingTooltipY     = 0;

    private CompoundTag cachedMapData;
    private CompoundTag cachedSummaryData;

    InfoPanel(CompoundTag mapData, CompoundTag summaryData) {
        this.cachedMapData = mapData;
        this.cachedSummaryData = summaryData;
        buildRows(mapData, summaryData);
    }

    void updateCitizenData(int totalResidents, int activeResidents, int totalFoodDemand,
                                   int totalHerd, int activeHerd, ListTag workersTag) {
        cachedSummaryData.putInt("TotalResidents", totalResidents);
        cachedSummaryData.putInt("ActiveResidents", activeResidents);
        cachedSummaryData.putInt("TotalFoodDemand", totalFoodDemand);
        cachedSummaryData.putInt("TotalHerd", totalHerd);
        cachedSummaryData.putInt("ActiveHerd", activeHerd);
        cachedSummaryData.put("Workers", workersTag);
        rows.clear();
        buildRows(cachedMapData, cachedSummaryData);
    }

    void setShowLogs(boolean logs) {
        if (showLogs == logs) return;
        showLogs = logs;
        rows.clear();
        buildRows(cachedMapData, cachedSummaryData);
        scrollPx = 0;
    }

    // -------------------------------------------------------------------------
    // Log entry management
    // -------------------------------------------------------------------------

    void appendLogEntry(TownLogEntry entry) {
        logEntries.addFirst(entry);
        if (logEntries.size() > 20) logEntries.removeLast();
        if (showLogs) {
            rows.clear();
            buildRows(cachedMapData, cachedSummaryData);
        }
    }

    // Loads the initial log snapshot (oldest to newest order) received from the hub packet.
    void loadInitialLog(List<TownLogEntry> entries) {
        logEntries.clear();
        // entries is oldest-first from the server; insert newest-first into the deque
        for (int i = entries.size() - 1; i >= 0; i--) {
            logEntries.addLast(entries.get(i));
        }
        if (showLogs) {
            rows.clear();
            buildRows(cachedMapData, cachedSummaryData);
        }
    }


    // -------------------------------------------------------------------------
    // Row building
    // -------------------------------------------------------------------------

    private void buildRows(CompoundTag mapData, CompoundTag summaryData) {
        productionCells.clear();
        transformCells.clear();
        workerEntries.clear();

        if (showLogs) {
            if (logEntries.isEmpty()) {
                rows.add(new Row(null, Component.literal("No activity yet.").withStyle(s -> s.withColor(COLOR_BODY_TEXT)), RowType.ITEM));
            } else {
                var font = Minecraft.getInstance().font;
                int wrapWidth = CONTENT_W - 24;
                int group = 0;
                for (TownLogEntry e : logEntries) {
                    int[] uv = e.iconUV();
                    boolean first = true;
                    for (FormattedCharSequence line : font.split(e.toComponent().withStyle(st -> st.withColor(COLOR_BODY_TEXT)), wrapWidth)) {
                        rows.add(first && uv != null
                            ? new Row(line, ICONS_TEXTURE, uv[0], uv[1], group)
                            : new Row(line, group));
                        first = false;
                    }
                    group++;
                }
            }
            totalH = PADDING;
            for (Row r : rows) totalH += rowHeight(r);
            totalH += PADDING;
            return;
        }

        String orientation  = summaryData.getString("Orientation");
        int totalResidents  = summaryData.getInt("TotalResidents");
        int activeResidents = summaryData.getInt("ActiveResidents");
        int totalFoodDemand = summaryData.getInt("TotalFoodDemand");
        int totalHerd       = summaryData.getInt("TotalHerd");
        int activeHerd      = summaryData.getInt("ActiveHerd");

        rows.add(new Row(null,
            Component.literal("Orientation: " + capitalize(Ids.name(orientation)))
                .withStyle(s -> s.withColor(COLOR_SECTION_TEXT)),
            RowType.SECTION_HEADER));

        if (totalResidents > 0) {
            MutableComponent txt = Component.literal("Residents: " + activeResidents + "/" + totalResidents)
                .withStyle(s -> s.withColor(COLOR_BODY_TEXT));
            List<Component> resTooltip = tooltipLines("onceuponatown.tooltip.summary.residents", 6);
            rows.add(new Row(ICONS_TEXTURE, 16, 64, txt, RowType.ITEM, resTooltip));
        }

        if (totalHerd > 0) {
            MutableComponent txt = Component.literal("Herds: " + activeHerd + "/" + totalHerd)
                .withStyle(s -> s.withColor(COLOR_BODY_TEXT));
            List<Component> herdTooltip = tooltipLines("onceuponatown.tooltip.summary.herd", 4);
            rows.add(new Row(ICONS_TEXTURE, 0, 64, txt, RowType.ITEM, herdTooltip));
        }

        if (totalFoodDemand > 0) {
            rows.add(new Row(ICONS_TEXTURE, 36, 68, 8, 8,
                Component.literal("Food units: " + totalFoodDemand + "/day").withStyle(s -> s.withColor(COLOR_BODY_TEXT)),
                RowType.ITEM, tooltipLines("onceuponatown.tooltip.summary.food", 4)));
        }

        ListTag workersTag = summaryData.getList("Workers", Tag.TAG_COMPOUND);
        for (Tag rawW : workersTag) {
            CompoundTag w = (CompoundTag) rawW;
            workerEntries.add(new WorkerEntry(
                w.getString("JobId"),
                new BlockPos(w.getInt("PosX"), w.getInt("PosY"), w.getInt("PosZ"))
            ));
        }
        if (!workerEntries.isEmpty()) {
            rows.add(new Row(null,
                Component.translatable("onceuponatown.summary.workers")
                    .withStyle(s -> s.withColor(COLOR_SECTION_TEXT)),
                RowType.SECTION_HEADER));
            rows.add(new Row(null, null, RowType.WORKERS_ROW));
        }

        // Exact per minute rates summed over all buildings, rounded only for display.
        Map<String, Double> prodData         = new LinkedHashMap<>();
        Map<String, Double> lockedProdData   = new LinkedHashMap<>();
        Map<String, Double> transforms       = new LinkedHashMap<>();
        Map<String, Double> lockedTransforms = new LinkedHashMap<>();

        ListTag elements = mapData.getList("Elements", Tag.TAG_COMPOUND);
        for (Tag rawEl : elements) {
            CompoundTag el = (CompoundTag) rawEl;
            if (el.getByte("Category") != 2) continue;

            for (Tag rawP : el.getList("Production", Tag.TAG_COMPOUND)) {
                CompoundTag pt = (CompoundTag) rawP;
                (pt.getBoolean("Locked") ? lockedProdData : prodData)
                    .merge(pt.getString("Item"), pt.getDouble("PerMin"), Double::sum);
            }

            for (Tag rawT : el.getList("Transforms", Tag.TAG_COMPOUND)) {
                CompoundTag tt = (CompoundTag) rawT;
                (tt.getBoolean("Locked") ? lockedTransforms : transforms)
                    .merge(tt.getString("OutputItem"), tt.getDouble("PerMin"), Double::sum);
            }
        }

        if (!prodData.isEmpty() || !lockedProdData.isEmpty()) {
            rows.add(new Row(null, Component.literal("Produces/min").withStyle(s -> s.withColor(COLOR_SECTION_TEXT)), RowType.SECTION_HEADER));
            rows.add(new Row(null, null, RowType.PROD_GRID));
            Set<String> sortedProd = new LinkedHashSet<>();
            for (String id : TRADE_PRICE_ORDER) { if (prodData.containsKey(id)) sortedProd.add(id); }
            sortedProd.addAll(prodData.keySet());
            for (String itemId : sortedProd) {
                Item item = BuiltInRegistries.ITEM.get(new ResourceLocation(itemId));
                int perMin = perMinCount(prodData.get(itemId));
                productionCells.add(new GridCell(new ItemStack(item, perMin), false, perMin));
            }
            Set<String> sortedLockedProd = new LinkedHashSet<>();
            for (String id : TRADE_PRICE_ORDER) { if (lockedProdData.containsKey(id) && !prodData.containsKey(id)) sortedLockedProd.add(id); }
            for (String id : lockedProdData.keySet()) { if (!prodData.containsKey(id)) sortedLockedProd.add(id); }
            for (String itemId : sortedLockedProd) {
                Item item = BuiltInRegistries.ITEM.get(new ResourceLocation(itemId));
                int perMin = perMinCount(lockedProdData.get(itemId));
                productionCells.add(new GridCell(new ItemStack(item, perMin), true, perMin));
            }
        }

        if (!transforms.isEmpty() || !lockedTransforms.isEmpty()) {
            rows.add(new Row(null, Component.literal("Transforms/min").withStyle(s -> s.withColor(COLOR_SECTION_TEXT)), RowType.SECTION_HEADER));
            rows.add(new Row(null, null, RowType.TRANSFORM_GRID));
            Set<String> sortedTransforms = new LinkedHashSet<>();
            for (String id : TRADE_PRICE_ORDER) { if (transforms.containsKey(id)) sortedTransforms.add(id); }
            sortedTransforms.addAll(transforms.keySet());
            for (String itemId : sortedTransforms) {
                Item item = BuiltInRegistries.ITEM.get(new ResourceLocation(itemId));
                int perMin = perMinCount(transforms.get(itemId));
                transformCells.add(new GridCell(new ItemStack(item, perMin), false, perMin));
            }
            Set<String> sortedLockedTransforms = new LinkedHashSet<>();
            for (String id : TRADE_PRICE_ORDER) { if (lockedTransforms.containsKey(id) && !transforms.containsKey(id)) sortedLockedTransforms.add(id); }
            for (String id : lockedTransforms.keySet()) { if (!transforms.containsKey(id)) sortedLockedTransforms.add(id); }
            for (String itemId : sortedLockedTransforms) {
                Item item = BuiltInRegistries.ITEM.get(new ResourceLocation(itemId));
                int perMin = perMinCount(lockedTransforms.get(itemId));
                transformCells.add(new GridCell(new ItemStack(item, perMin), true, perMin));
            }
        }

        totalH = PADDING;
        for (Row r : rows) totalH += rowHeight(r);
        totalH += PADDING;
    }

    // Per minute rate as a displayed integer, minimum 1.
    private static int perMinCount(double perMin) {
        return (int) Math.max(1, Math.round(perMin));
    }

    private int rowHeight(Row r) {
        return switch (r.type()) {
            case WORKERS_ROW    -> gridHeight(workerEntries.size());
            case SECTION_HEADER -> SEC_H;
            case PROD_GRID      -> gridHeight(productionCells.size());
            case TRANSFORM_GRID -> gridHeight(transformCells.size());
            case ITEM, LOG_LINE -> ITEM_H;
        };
    }

    private static int gridHeight(int cellCount) {
        if (cellCount == 0) return 0;
        return (int) Math.ceil(cellCount / (double) MAX_COLS) * CELL_SIZE;
    }

    // -------------------------------------------------------------------------
    // Rendering
    // -------------------------------------------------------------------------

    @Override
    protected void renderContent(GuiGraphics g, int bx, int by, int bw, int bh,
                                  int mx, int my, float delta) {
        pendingTooltipLines = null;

        int cx = bx + CONTENT_X;
        int cy = by + CONTENT_Y;
        int cw = INNER_W;
        int ch = VIEW_H;
        int contentW = CONTENT_W;

        g.enableScissor(cx, cy, cx + contentW, cy + ch);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();

        var font = Minecraft.getInstance().font;
        int rowY = cy + PADDING - scrollPx;
        List<Object[]> sectionHeaders = new ArrayList<>();

        // Log hover: find the entry (group) under the mouse so all its wrapped lines highlight together
        int hoveredGroup = -1;
        if (showLogs && mx >= cx && mx < cx + contentW && my >= cy && my < cy + ch) {
            int probeY = rowY;
            for (Row row : rows) {
                int rh = rowHeight(row);
                if (row.type() == RowType.LOG_LINE && my >= probeY && my < probeY + rh) {
                    hoveredGroup = row.group();
                    break;
                }
                probeY += rh;
            }
        }

        for (Row row : rows) {
            int rh = rowHeight(row);
            if (rowY + rh > cy && rowY < cy + ch) {
                switch (row.type()) {
                    case WORKERS_ROW    -> renderWorkersRow(g, cx, rowY, mx, my);
                    case SECTION_HEADER -> sectionHeaders.add(new Object[]{ rowY, row.text() });
                    case PROD_GRID      -> renderGrid(g, productionCells, cx, rowY, contentW, mx, my);
                    case TRANSFORM_GRID -> renderGrid(g, transformCells,  cx, rowY, contentW, mx, my);
                    case ITEM           -> {
                        if (row.tex() != null) {
                            int dw = row.texW(), dh = row.texH();
                            int offX = (16 - dw) / 2, offY = (16 - dh) / 2;
                            g.blit(row.tex(), cx + 2 + offX, rowY + offY, dw, dh, (float) row.texU(), (float) row.texV(), dw, dh, 128, 128);
                            g.drawString(font, row.text(), cx + 20, rowY + 4, COLOR_BODY_TEXT, true);
                        } else if (row.icon() != null && !row.icon().isEmpty()) {
                            g.renderFakeItem(row.icon(), cx + 2, rowY);
                            g.drawString(font, row.text(), cx + 20, rowY + 4, COLOR_BODY_TEXT, true);
                        } else {
                            g.drawString(font, row.text(), cx + 4, rowY + 2, COLOR_BODY_TEXT, true);
                        }
                        if (row.tooltip() != null
                                && mx >= cx && mx < cx + contentW
                                && my >= rowY && my < rowY + ITEM_H) {
                            g.fill(cx, rowY, cx + contentW, rowY + ITEM_H, DraggableWidget.HOVER_COLOR);
                            pendingTooltipLines = row.tooltip();
                            pendingTooltipX = mx;
                            pendingTooltipY = my;
                        }
                    }
                    case LOG_LINE -> {
                        if (row.group() == hoveredGroup) {
                            g.fill(cx, rowY, cx + contentW, rowY + rh, DraggableWidget.HOVER_COLOR);
                        }
                        if (row.tex() != null) {
                            g.blit(row.tex(), cx + 2, rowY, 16, 16, (float) row.texU(), (float) row.texV(), 16, 16, 128, 128);
                        }
                        if (row.fcs() != null) {
                            g.drawString(font, row.fcs(), cx + 20, rowY + 4, COLOR_BODY_TEXT, true);
                        }
                    }
                }
            }
            rowY += rh;
        }

        g.disableScissor();

        // Section ribbons: second pass, clipped on the view height only so they can overhang the board on both sides
        if (!sectionHeaders.isEmpty()) {
            g.enableScissor(bx - SEC_OVERHANG, cy, bx + BOARD_W + SEC_OVERHANG, cy + ch);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            for (Object[] h : sectionHeaders) {
                int ry = (Integer) h[0];
                g.blit(BACKGROUND_TEX, bx - SEC_OVERHANG, ry, (float) SEC_U, (float) SEC_V, SEC_W, SEC_H, TEX_SIZE, TEX_SIZE);
                g.drawString(font, (Component) h[1], bx + SEC_TEXT_DX, ry + 3, COLOR_SECTION_TEXT, true);
            }
            g.disableScissor();
        }

        if (pendingTooltipLines != null) {
            g.renderComponentTooltip(Minecraft.getInstance().font,
                pendingTooltipLines, pendingTooltipX, pendingTooltipY);
        }

        renderScrollbar(g, mx, my);
    }

    private void renderGrid(GuiGraphics g, List<GridCell> cells, int cx, int rowY, int contentW, int mx, int my) {
        for (int i = 0; i < cells.size(); i++) {
            int col   = i % MAX_COLS;
            int row   = i / MAX_COLS;
            int cellX = cx + col * CELL_SIZE;
            int cellY = rowY + row * CELL_SIZE;
            GridCell cell = cells.get(i);
            boolean hover = mx >= cellX + 1 && mx < cellX + 17
                         && my >= cellY + 1 && my < cellY + 17;
            if (hover) {
                g.fill(cellX + 1, cellY + 1, cellX + 17, cellY + 17, DraggableWidget.HOVER_COLOR);
                pendingTooltipLines = List.of(
                    cell.stack().getHoverName().copy().withStyle(s -> s.withColor(0xFFFFFFFF)),
                    Component.translatable("onceuponatown.tooltip.summary.per_min", cell.perMin()).withStyle(s -> s.withColor(DraggableWidget.TOOLTIP_GRAY))
                );
                pendingTooltipX = mx;
                pendingTooltipY = my;
            }
            g.renderFakeItem(cell.stack(), cellX + 1, cellY + 1);
            g.renderItemDecorations(Minecraft.getInstance().font, cell.stack(), cellX + 1, cellY + 1);
            if (cell.locked()) {
                g.pose().pushPose();
                g.pose().translate(0, 0, 200);
                NbtPreviewWidget.drawPadlockIcon(g, cellX + 1, cellY + 1);
                g.pose().popPose();
            }
        }
    }

    public static float[] jobIconUV(String jobId) {
        return switch (Ids.name(jobId)) {
            case "swineherd", "cowherd" -> new float[]{48f, 48f};
            case "beekeeper"            -> new float[]{0f,  48f};
            case "lumberjack"           -> new float[]{16f, 48f};
            case "shepherd"             -> new float[]{32f, 48f};
            case "builder"              -> new float[]{48f, 32f};
            case "merchant"             -> new float[]{64f, 16f};
            case "miner"                -> new float[]{64f, 0f};
            case "toolsmith"            -> new float[]{64f, 48f};
            case "potato_farmer",
                 "wheat_farmer"         -> new float[]{64f, 32f};
            default                     -> new float[]{48f, 48f};
        };
    }

    private void renderWorkersRow(GuiGraphics g, int cx, int rowY, int mx, int my) {
        for (int i = 0; i < workerEntries.size(); i++) {
            int col   = i % MAX_COLS;
            int row   = i / MAX_COLS;
            int iconX = cx + col * CELL_SIZE + 1;
            int iconY = rowY + row * CELL_SIZE + 1;
            boolean hover = mx >= iconX && mx < iconX + 16 && my >= iconY && my < iconY + 16;
            if (hover) {
                g.fill(iconX, iconY, iconX + 16, iconY + 16, DraggableWidget.HOVER_COLOR);
                String jobId = workerEntries.get(i).jobId();
                pendingTooltipLines = List.of(
                    DisplayNames.job(jobId)
                        .withStyle(s -> s.withColor(0xFFFFFFFF)),
                    Component.translatable("onceuponatown.tooltip.summary.locate")
                        .withStyle(ChatFormatting.DARK_GRAY)
                );
                pendingTooltipX = mx;
                pendingTooltipY = my;
            }
            float[] uv = jobIconUV(workerEntries.get(i).jobId());
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            g.blit(ICONS_TEXTURE, iconX, iconY, 16, 16, uv[0], uv[1], 16, 16, 128, 128);
            RenderSystem.disableBlend();
        }
    }

    // -------------------------------------------------------------------------
    // Mouse interaction
    // -------------------------------------------------------------------------

    @Override
    protected boolean contentMouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && Screen.hasShiftDown()) {
            int testY = y + CONTENT_Y + PADDING - scrollPx;
            for (Row row : rows) {
                if (row.type() == RowType.WORKERS_ROW) {
                    for (int i = 0; i < workerEntries.size(); i++) {
                        int col   = i % MAX_COLS;
                        int rowI  = i / MAX_COLS;
                        int iconX = x + CONTENT_X + col * CELL_SIZE + 1;
                        int iconY = testY + rowI * CELL_SIZE + 1;
                        if (mouseX >= iconX && mouseX < iconX + 16
                                && mouseY >= iconY && mouseY < iconY + 16) {
                            PingRenderer.addPing(workerEntries.get(i).pos());
                            return true;
                        }
                    }
                    break;
                }
                testY += rowHeight(row);
            }
        }
        if (scrollbarClicked(mouseX, mouseY, button)) return true;
        return isMouseOver(mouseX, mouseY);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    // Builds a white tooltip from the lang keys key.1 ... key.count
    private static List<Component> tooltipLines(String key, int count) {
        List<Component> lines = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            lines.add(Component.translatable(key + "." + i).withStyle(s -> s.withColor(0xFFFFFFFF)));
        }
        return lines;
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) return "Unknown";
        return Character.toUpperCase(s.charAt(0)) + s.substring(1).toLowerCase();
    }

}

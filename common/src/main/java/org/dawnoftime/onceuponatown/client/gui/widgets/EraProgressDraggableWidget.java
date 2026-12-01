package org.dawnoftime.onceuponatown.client.gui.widgets;

import org.dawnoftime.onceuponatown.DisplayNames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import org.dawnoftime.onceuponatown.client.ClientSessionState;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public class EraProgressDraggableWidget extends DraggableWidget {

    private static final int COLOR_TEXT        = 0xFFFFFFFF;
    // Overlays on top of the parchment, only on the Select buttons
    private static final int COLOR_BTN          = 0x30000000;
    private static final int COLOR_BTN_SELECTED = 0x66000000;

    // widget_era.png: notebook cut in 3 columns x 4 rows (2px guides between pieces, never drawn).
    // Columns: left (ring 1), middle (one extra ring, repeated), right (last ring).
    // Rows: top (rings, title band), tall band (tear decoration), short band (plain, cropped to any height), bottom.
    private static final ResourceLocation ERA_TEX = new ResourceLocation("onceuponatown", "textures/gui/widget_era.png");
    private static final int ERA_TEX_SIZE = 256;
    private static final int COL_L_U = 0,  COL_L_W = 37;
    private static final int COL_M_U = 39, COL_M_W = 39;
    private static final int COL_R_U = 80, COL_R_W = 44;
    private static final int ROW_TOP_V = 0,    ROW_TOP_H = 40;
    private static final int ROW_TALL_V = 42,  ROW_TALL_H = 41;
    private static final int ROW_SHORT_V = 85, ROW_SHORT_H = 20;
    private static final int ROW_BOT_V = 107,  ROW_BOT_H = 25;
    // Red seal stamped on the selected era, placed from the bottom right corner of its notebook
    private static final int SEAL_U = 128, SEAL_V = 37, SEAL_SIZE = 37;
    // Negative margins: the seal sticks out on the right and its ribbons hang below the notebook
    private static final int SEAL_MARGIN_RIGHT  = -3;
    private static final int SEAL_MARGIN_BOTTOM = -10;

    private static final int INSET_X      = 9;   // paper margin on the left and on the right
    private static final int RING_ZONE_H  = 26;  // height of the strip with the rings, used to drag the widget
    private static final int CLOSE_RAISE  = 3;   // close button bottom sits 2px above the top border (at y=9) of the paper
    private static final int CLOSE_RIGHT  = 0;   // close button right edge aligned with the notebook edge
    private static final int CONTENT_TOP  = 24;  // top of the cards
    private static final int BOTTOM_PAD   = 9;   // space between the cards and the bottom of the notebook
    private static final int CLOSE_W      = 10;
    private static final int NOTEBOOK_GAP = 5;   // empty space between two notebooks

    private static final String EMPTY_CARD_ICON  = "minecraft:barrier";
    private static final String EMPTY_CARD_LABEL = "Max Era";
    // Two lines so the notebook stays narrow, in portrait format like the other ones
    private static final String EMPTY_CARD_COND  = "No transition";
    private static final String EMPTY_CARD_COND2 = "available";

    // GAP: between blocks inside a card; INNER_GAP: between condition rows
    private static final int GAP               = 5;
    private static final int CARD_PAD_X        = 4;
    private static final int CARD_PAD_Y        = 2;
    private static final int INNER_GAP         = 1;
    private static final int BTN_H             = 12;
    private static final int FONT_H            = 9;
    private static final int ICON_SIZE         = 16;
    // Validation icons in widget_era.png (9x9): ticked at (129,10), unticked at (129,20)
    private static final int CHECK_U           = 129;
    private static final int CHECK_V_MET       = 10;
    private static final int CHECK_V_UNMET     = 20;
    private static final int DOT_W             = 9;
    private static final int DOT_TEXT_GAP      = 3;

    public record CostRow(String itemId, int amount, int have) {}
    public record ReqBuildRow(String defId, int count, int have) {}
    public record SimpleCost(String itemId, int amount) {}
    public record SimpleReq(String defId, int count) {}

    public record UnlockEntry(
        String defId, String iconItem, String category,
        List<SimpleCost> cost, int requiredResidents,
        List<SimpleReq> requiredBuildings, boolean hasProduction
    ) {
        public String buildingName() { return DisplayNames.building(defId).getString(); }
    }

    public record EraPathOption(
        String id,
        String orientationLabel,
        String iconItem,
        boolean prereqsMet,
        List<CostRow> resourceCost,
        int requiredResidents,
        int activeResidents,
        boolean residentsMet,
        List<ReqBuildRow> requiredBuildings,
        List<UnlockEntry> unlocked
    ) {}

    private List<EraPathOption> pathOptions = new ArrayList<>();
    private String selectedPathId = null;
    private final Consumer<String> onSelectPath;

    private final List<CardBounds> cardBounds = new ArrayList<>();
    private final List<int[]> selectBtnBounds = new ArrayList<>();

    private record CardBounds(int x, int y, int w, int h, int cardIndex) {}

    public EraProgressDraggableWidget(int x, int y, int freeZoneMaxX, int screenH,
                                       int currentEra, List<EraPathOption> pathOptions,
                                       Consumer<String> onSelectPath) {
        super(x, y, computeWidgetW(pathOptions), computeWidgetH(pathOptions), freeZoneMaxX, screenH);
        setFixedSize(computeWidgetW(pathOptions), computeWidgetH(pathOptions));
        this.pathOptions = new ArrayList<>(pathOptions);
        this.onSelectPath = onSelectPath;
        this.selectedPathId = ClientSessionState.selectedEraPathId;
    }

    public void updateData(int currentEra, List<EraPathOption> pathOptions) {
        this.pathOptions = new ArrayList<>(pathOptions);
        setFixedSize(computeWidgetW(pathOptions), computeWidgetH(pathOptions));
        if (selectedPathId != null && pathOptions.stream().noneMatch(p -> p.id().equals(selectedPathId))) {
            selectedPathId = null;
        }
    }

    public void applyServerPreselection(String autonomyChosenId) {
        if (autonomyChosenId == null || autonomyChosenId.isEmpty()) return;
        if (ClientSessionState.selectedEraPathId != null) return;
        if (pathOptions.stream().noneMatch(p -> p.id().equals(autonomyChosenId))) return;
        selectedPathId = autonomyChosenId;
        ClientSessionState.selectedEraPathId = selectedPathId;
    }

    public void updateResidents(int activeResidents) {
        List<EraPathOption> updated = new ArrayList<>();
        for (EraPathOption opt : pathOptions) {
            boolean newResidentsMet = opt.requiredResidents() <= 0 || activeResidents >= opt.requiredResidents();
            boolean resourcesMet = opt.resourceCost().stream().allMatch(cr -> cr.have() >= cr.amount());
            boolean buildingsMet = opt.requiredBuildings().stream().allMatch(rb -> rb.have() >= rb.count());
            boolean newPrereqsMet = resourcesMet && newResidentsMet && buildingsMet;
            updated.add(new EraPathOption(
                opt.id(), opt.orientationLabel(), opt.iconItem(),
                newPrereqsMet,
                opt.resourceCost(), opt.requiredResidents(), activeResidents,
                newResidentsMet, opt.requiredBuildings(), opt.unlocked()
            ));
        }
        this.pathOptions = updated;
    }

    // -------------------------------------------------------------------------
    // Layout computation
    // -------------------------------------------------------------------------

    // Only the required amount is shown, the dot color tells whether it is reached
    private static String costText(CostRow cr) { return cr.amount() + " " + formatItemId(cr.itemId()); }
    private static String residentsText(EraPathOption opt) { return opt.requiredResidents() + " residents"; }
    private static String buildingText(ReqBuildRow rb) { return rb.count() + " " + DisplayNames.building(rb.defId()).getString(); }

    private static int maxCondTextW(EraPathOption opt) {
        var font = Minecraft.getInstance().font;
        int max = 0;
        for (CostRow cr : opt.resourceCost())
            max = Math.max(max, font.width(costText(cr)));
        if (opt.requiredResidents() > 0)
            max = Math.max(max, font.width(residentsText(opt)));
        for (ReqBuildRow rb : opt.requiredBuildings())
            max = Math.max(max, font.width(buildingText(rb)));
        return max;
    }

    private static int computeCardW(EraPathOption opt) {
        var font = Minecraft.getInstance().font;
        int headerW = Math.max(ICON_SIZE, font.width(opt.orientationLabel()));
        int condW   = DOT_W + DOT_TEXT_GAP + maxCondTextW(opt);
        return Math.max(headerW, condW) + CARD_PAD_X * 2;
    }

    private static int emptyCardW() {
        var font = Minecraft.getInstance().font;
        int condW   = Math.max(font.width(EMPTY_CARD_COND), font.width(EMPTY_CARD_COND2));
        int headerW = Math.max(ICON_SIZE, font.width(EMPTY_CARD_LABEL));
        return Math.max(condW, headerW) + CARD_PAD_X * 2;
    }

    // Plain text, no bullet: it is not a prerequisite. Extra padding above and below makes the notebook taller.
    private static final int EMPTY_PAD_Y = 14;

    private static int emptyContentH() {
        return ICON_SIZE + GAP + FONT_H + GAP + FONT_H + INNER_GAP + FONT_H;
    }

    private static int computeEmptyCardH() {
        return EMPTY_PAD_Y * 2 + emptyContentH();
    }

    private static int computeCardH(EraPathOption opt) {
        int numConds = opt.resourceCost().size()
            + (opt.requiredResidents() > 0 ? 1 : 0)
            + opt.requiredBuildings().size();
        int h = CARD_PAD_Y + ICON_SIZE + GAP + FONT_H + GAP;
        if (numConds > 0)
            h += numConds * FONT_H + (numConds - 1) * INNER_GAP + GAP;
        h += BTN_H + CARD_PAD_Y;
        return h;
    }

    private static int computeCardsH(List<EraPathOption> options) {
        if (options.isEmpty()) return computeEmptyCardH();
        return options.stream().mapToInt(EraProgressDraggableWidget::computeCardH).max().orElse(60);
    }

    // Width of one notebook: the smallest one (2 rings) plus as many middle columns as the content needs
    private static int notebookW(int innerNeeded) {
        int needed = innerNeeded + INSET_X * 2;
        int base = COL_L_W + COL_R_W;
        int mids = Math.max(0, (needed - base + COL_M_W - 1) / COL_M_W);
        return base + mids * COL_M_W;
    }

    // One notebook per path, side by side. The close button sits in the last one.
    private static List<Integer> notebookWidths(List<EraPathOption> options) {
        List<Integer> widths = new ArrayList<>();
        if (options.isEmpty()) {
            widths.add(notebookW(emptyCardW()));
            return widths;
        }
        for (EraPathOption opt : options) widths.add(notebookW(computeCardW(opt)));
        return widths;
    }

    public static int computeWidgetW(List<EraPathOption> options) {
        List<Integer> widths = notebookWidths(options);
        int total = NOTEBOOK_GAP * (widths.size() - 1);
        for (int w : widths) total += w;
        return total;
    }

    // Height of the bands added between the top and the bottom pieces
    private static int midBandH(List<EraPathOption> options) {
        return Math.max(0, CONTENT_TOP + computeCardsH(options) + BOTTOM_PAD - ROW_TOP_H - ROW_BOT_H);
    }

    public static int computeWidgetH(List<EraPathOption> options) {
        return ROW_TOP_H + midBandH(options) + ROW_BOT_H;
    }

    // -------------------------------------------------------------------------
    // Background and title
    // -------------------------------------------------------------------------

    @Override
    protected int rightMargin() { return 0; }

    // Close button above the paper, right of the last ring
    @Override
    protected int closeBtnX() { return x + width - CLOSE_W - CLOSE_RIGHT; }

    @Override
    protected int closeBtnY() { return y - CLOSE_RAISE; }

    // The ring strip of each notebook can be grabbed to move the widget
    @Override
    protected List<int[]> dragZones() {
        List<int[]> zones = new ArrayList<>();
        int nx = x;
        for (int w : notebookWidths(pathOptions)) {
            zones.add(new int[]{ nx, y, w, RING_ZONE_H });
            nx += w + NOTEBOOK_GAP;
        }
        return zones;
    }

    @Override
    protected boolean onTitleBarClick(double mouseX, double mouseY) {
        return false;
    }

    @Override
    protected void renderBackground(GuiGraphics g, int bx, int by, int bw, int bh) {
        int nx = bx;
        List<Integer> widths = notebookWidths(pathOptions);
        for (int i = 0; i < widths.size(); i++) {
            int w = widths.get(i);
            drawNotebook(g, nx, by, w, bh);
            // Drawn with the background so the card texts stay readable above it
            if (i < pathOptions.size() && isSelected(pathOptions.get(i))) {
                piece(g, nx + w - SEAL_MARGIN_RIGHT - SEAL_SIZE, by + bh - SEAL_MARGIN_BOTTOM - SEAL_SIZE,
                    SEAL_U, SEAL_V, SEAL_SIZE, SEAL_SIZE);
            }
            nx += w + NOTEBOOK_GAP;
        }
    }

    // A single path is always selected, otherwise the player picks one
    private boolean isSelected(EraPathOption opt) {
        return pathOptions.size() == 1 || opt.id().equals(selectedPathId);
    }

    private static void drawNotebook(GuiGraphics g, int bx, int by, int bw, int bh) {
        int mids = Math.max(0, (bw - COL_L_W - COL_R_W) / COL_M_W);
        drawRow(g, bx, by, ROW_TOP_V, ROW_TOP_H, mids);
        int cy = by + ROW_TOP_H;
        int mid = bh - ROW_TOP_H - ROW_BOT_H;
        if (mid >= ROW_TALL_H) {
            drawRow(g, bx, cy, ROW_TALL_V, ROW_TALL_H, mids);
            cy += ROW_TALL_H;
            mid -= ROW_TALL_H;
        }
        // The short band is plain, so it can be cropped to any height
        while (mid > 0) {
            int h = Math.min(ROW_SHORT_H, mid);
            drawRow(g, bx, cy, ROW_SHORT_V, h, mids);
            cy += h;
            mid -= h;
        }
        drawRow(g, bx, cy, ROW_BOT_V, ROW_BOT_H, mids);
    }

    private static void drawRow(GuiGraphics g, int x, int y, int v, int h, int mids) {
        piece(g, x, y, COL_L_U, v, COL_L_W, h);
        int dx = x + COL_L_W;
        for (int i = 0; i < mids; i++) {
            piece(g, dx, y, COL_M_U, v, COL_M_W, h);
            dx += COL_M_W;
        }
        piece(g, dx, y, COL_R_U, v, COL_R_W, h);
    }

    private static void piece(GuiGraphics g, int dx, int dy, int u, int v, int w, int h) {
        g.blit(ERA_TEX, dx, dy, (float) u, (float) v, w, h, ERA_TEX_SIZE, ERA_TEX_SIZE);
    }

    // -------------------------------------------------------------------------
    // Content rendering
    // -------------------------------------------------------------------------

    @Override
    protected void renderContent(GuiGraphics g, int cx, int cy, int cw, int ch,
                                  int mx, int my, float delta) {
        var font = Minecraft.getInstance().font;

        cardBounds.clear();
        selectBtnBounds.clear();

        int cardsY = cy + CONTENT_TOP;
        List<Integer> widths = notebookWidths(pathOptions);

        if (pathOptions.isEmpty()) {
            int areaW = widths.get(0) - INSET_X * 2;
            renderEmptyCard(g, font, cx + INSET_X, cardsY, areaW, computeEmptyCardH(), mx, my);
            return;
        }

        int maxCardH = computeCardsH(pathOptions);

        // One card per notebook, filling its paper area
        int nx = cx;
        for (int ci = 0; ci < pathOptions.size(); ci++) {
            int areaW = widths.get(ci) - INSET_X * 2;
            renderCard(g, font, nx + INSET_X, cardsY, areaW, maxCardH, mx, my, pathOptions.get(ci), ci);
            nx += widths.get(ci) + NOTEBOOK_GAP;
        }
    }

    private void renderCard(GuiGraphics g, net.minecraft.client.gui.Font font,
                             int cx, int cy, int cw, int fixedH,
                             int mx, int my, EraPathOption opt, int cardIdx) {
        cardBounds.add(new CardBounds(cx, cy, cw, fixedH, cardIdx));

        int rowY = cy + CARD_PAD_Y;

        // Block 1: icon centered, title centered below
        renderItemIcon(g, opt.iconItem(), cx + (cw - ICON_SIZE) / 2, rowY);
        rowY += ICON_SIZE + GAP;
        g.drawString(font, opt.orientationLabel(), cx + (cw - font.width(opt.orientationLabel())) / 2, rowY, COLOR_TEXT, true);
        rowY += FONT_H + GAP;

        // Block 2: conditions, centered as a block
        int blockW = DOT_W + DOT_TEXT_GAP + maxCondTextW(opt);
        int blockX = cx + (cw - blockW) / 2;

        boolean firstCond = true;
        for (CostRow cr : opt.resourceCost()) {
            if (!firstCond) rowY += INNER_GAP;
            renderCondRow(g, font, blockX, rowY, costText(cr), cr.have() >= cr.amount());
            rowY += FONT_H;
            firstCond = false;
        }
        if (opt.requiredResidents() > 0) {
            if (!firstCond) rowY += INNER_GAP;
            renderCondRow(g, font, blockX, rowY, residentsText(opt), opt.residentsMet());
            rowY += FONT_H;
            firstCond = false;
        }
        for (ReqBuildRow rb : opt.requiredBuildings()) {
            if (!firstCond) rowY += INNER_GAP;
            renderCondRow(g, font, blockX, rowY, buildingText(rb), rb.have() >= rb.count());
            rowY += FONT_H;
            firstCond = false;
        }

        // No button without a choice to make, the card keeps the same height
        if (pathOptions.size() < 2) return;

        // Button anchored to bottom so all cards align
        int btnY = cy + fixedH - CARD_PAD_Y - BTN_H;
        int btnW = cw - CARD_PAD_X * 2;
        int btnX = cx + CARD_PAD_X;
        boolean isSelected = isSelected(opt);
        boolean btnHover = mx >= btnX && mx < btnX + btnW && my >= btnY && my < btnY + BTN_H;

        int btnColor = isSelected ? COLOR_BTN_SELECTED : COLOR_BTN;
        g.fill(btnX, btnY, btnX + btnW, btnY + BTN_H, btnColor);
        if (btnHover && !isSelected) g.fill(btnX, btnY, btnX + btnW, btnY + BTN_H, HOVER_COLOR);
        String btnText = isSelected ? "Selected" : "Select";
        g.drawString(font, btnText, btnX + (btnW - font.width(btnText)) / 2, btnY + 2, COLOR_TEXT, true);
        selectBtnBounds.add(new int[]{ btnX, btnY, btnW, BTN_H, cardIdx });
    }

    private void renderEmptyCard(GuiGraphics g, net.minecraft.client.gui.Font font,
                                  int cx, int cy, int cw, int fixedH,
                                  int mx, int my) {
        // Content centered vertically in the card
        int rowY = cy + (fixedH - emptyContentH()) / 2;

        renderItemIcon(g, EMPTY_CARD_ICON, cx + (cw - ICON_SIZE) / 2, rowY);
        rowY += ICON_SIZE + GAP;

        g.drawString(font, EMPTY_CARD_LABEL, cx + (cw - font.width(EMPTY_CARD_LABEL)) / 2, rowY, COLOR_TEXT, true);
        rowY += FONT_H + GAP;

        g.drawString(font, EMPTY_CARD_COND, cx + (cw - font.width(EMPTY_CARD_COND)) / 2, rowY, COLOR_TEXT, true);
        g.drawString(font, EMPTY_CARD_COND2, cx + (cw - font.width(EMPTY_CARD_COND2)) / 2, rowY + FONT_H + INNER_GAP, COLOR_TEXT, true);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static void renderCondRow(GuiGraphics g, net.minecraft.client.gui.Font font,
                                       int x, int y, String text, boolean met) {
        piece(g, x, y, CHECK_U, met ? CHECK_V_MET : CHECK_V_UNMET, DOT_W, DOT_W);
        g.drawString(font, text, x + DOT_W + DOT_TEXT_GAP, y, COLOR_TEXT, true);
    }

    private static void renderItemIcon(GuiGraphics g, String iconItemId, int x, int y) {
        try {
            Item item = BuiltInRegistries.ITEM.get(new ResourceLocation(iconItemId));
            if (item != net.minecraft.world.item.Items.AIR) {
                g.renderFakeItem(new ItemStack(item), x, y);
            }
        } catch (Exception ignored) {}
    }

    @Override
    protected boolean contentMouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return isMouseOver(mouseX, mouseY);

        if (pathOptions.size() > 1) {
            for (int[] bb : selectBtnBounds) {
                if (mouseX >= bb[0] && mouseX < bb[0] + bb[2]
                        && mouseY >= bb[1] && mouseY < bb[1] + bb[3]) {
                    int cardIdx = bb[4];
                    if (cardIdx < pathOptions.size()) {
                        selectedPathId = pathOptions.get(cardIdx).id();
                        ClientSessionState.selectedEraPathId = selectedPathId;
                        if (onSelectPath != null) onSelectPath.accept(selectedPathId);
                    }
                    return true;
                }
            }
        }

        return isMouseOver(mouseX, mouseY);
    }

    private static String formatItemId(String itemId) {
        String name = itemId.contains(":") ? itemId.substring(itemId.indexOf(':') + 1) : itemId;
        String[] parts = name.split("_");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (!sb.isEmpty()) sb.append(" ");
            if (!part.isEmpty()) sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return sb.toString();
    }
}

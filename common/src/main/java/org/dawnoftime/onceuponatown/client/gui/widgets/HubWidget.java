package org.dawnoftime.onceuponatown.client.gui.widgets;

import org.dawnoftime.onceuponatown.client.ClientTownGates;
import org.dawnoftime.onceuponatown.client.gui.LockOverlay;
import org.dawnoftime.onceuponatown.town.FeatureGates.Feature;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.dawnoftime.onceuponatown.town.TownLogEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

// The village notebook: one board (widget_hub.png) with four tabs drawn as ribbons on its right side.
// Info and Log share the info panel, Task has the quest panel, Medal has its own panel.
public class HubWidget extends DraggableWidget {

    public static final int WIDGET_W = HubPanel.BOARD_W;
    public static final int HEIGHT   = HubPanel.BOARD_H;

    // Tabs in the order of the ribbons in the texture (top to bottom: red, blue, purple, then the green one)
    public enum Tab {
        INFO("Info"), LOG("Log"), TASK("Task"), MEDAL("Medal");

        final String label;
        Tab(String label) { this.label = label; }
    }

    private static final ResourceLocation TEXTURE =
        new ResourceLocation("onceuponatown", "textures/gui/widget_hub.png");
    private static final int TEX_SIZE = 256;
    private static final int BAR_RAISE = 3;
    private static final int TOP_ZONE_W = 172;
    private static final int TOP_ZONE_H = 26;

    // Ribbon sprites in the sheet, one per tab. They sit on the right of the board, drawn behind it: the flat left
    // end is hidden, the swallowtail points outward. The selected ribbon is pulled out of the board by RIBBON_PULL px.
    private static final int RIBBON_U = 178;
    private static final int[] RIBBON_V = { 10, 25, 40, 70 };
    private static final int[] RIBBON_W = { 40, 40, 40, 40 };
    private static final int RIBBON_H = 13;
    private static final int RIBBON_FIRST_TOP = 15;          // 5px under the board's top frame
    private static final int RIBBON_STEP = 18;               // 5px between two ribbons
    private static final int RIBBON_PULL = 3;
    private static final int RIBBON_TEXT_DX = 5;              // label start, relative to the left edge of the sprite
    private static final int RIBBON_TEXT_DY = 3;
    private static final float RIBBON_HOVER_BRIGHTNESS = 1.2f;
    private static final int RIBBON_MAX_W = 40;

    // Bell sprite with its vibration particles (23x16 in the sheet). The particles are part of the sprite and are
    // only skipped when the notifications are off: left x=177..181 and right x=194..199 on rows y=90..96.
    private static final int BELL_U = 177;
    private static final int BELL_V = 85;
    private static final int BELL_W = 23;
    private static final int BELL_H = 16;
    // Position of the bell on the Log tab, relative to the board's top-right corner (centered in the top corner)
    private static final int BELL_FROM_RIGHT = 41;
    private static final int BELL_TOP = 0;

    private static final int COL_WHITE = 0xFFFFFFFF;

    // Chat broadcast toggle: set from the server on hub open, toggled locally on click
    public static boolean chatBroadcastEnabled = false;

    // Tab shown the next time the notebook is created (kept for the whole session)
    private static Tab lastTab = Tab.INFO;

    private final InfoPanel info;
    private final QuestPanel quest;
    private final MedalPanel medal;
    private final Runnable onBroadcastToggled;

    private Tab tab;
    private int lastMouseX = -1, lastMouseY = -1;

    public HubWidget(int x, int y, int freeZoneMaxX, int screenH, CompoundTag hub, BlockPos anchor,
                     Runnable onBroadcastToggled, Consumer<BlockPos> onClaimMedal) {
        super(x, y, WIDGET_W, HEIGHT, freeZoneMaxX, screenH);
        setFixedSize(WIDGET_W, HEIGHT);
        this.onBroadcastToggled = onBroadcastToggled;

        info = new InfoPanel(hub.getCompound("MapData"), hub.getCompound("SummaryData"));
        if (hub.contains("ActivityLog")) info.loadInitialLog(parseActivityLog(hub));

        quest = new QuestPanel();
        List<CompoundTag> questTags = new ArrayList<>();
        hub.getList("Quests", Tag.TAG_COMPOUND).forEach(t -> questTags.add((CompoundTag) t));
        quest.setQuests(questTags, anchor);

        CompoundTag progression = hub.contains("ProgressionData") ? hub.getCompound("ProgressionData") : new CompoundTag();
        medal = new MedalPanel(progression, anchor, onClaimMedal);

        selectTab(lastTab);
    }

    // -------------------------------------------------------------------------
    // Data updates
    // -------------------------------------------------------------------------

    public void selectTab(Tab newTab) {
        tab = newTab;
        lastTab = newTab;
        info.setShowLogs(newTab == Tab.LOG);
    }


    public void setQuests(List<CompoundTag> tags, BlockPos anchor) {
        quest.setQuests(tags, anchor);
    }

    public void updateProgression(CompoundTag progressionData) {
        medal.updateData(progressionData);
    }

    public void updateCitizenData(int totalResidents, int activeResidents, int totalFoodDemand,
                                  int totalHerd, int activeHerd, ListTag workersTag) {
        info.updateCitizenData(totalResidents, activeResidents, totalFoodDemand, totalHerd, activeHerd, workersTag);
    }

    public void appendLogEntry(TownLogEntry entry) {
        info.appendLogEntry(entry);
    }

    private static List<TownLogEntry> parseActivityLog(CompoundTag hub) {
        List<TownLogEntry> result = new ArrayList<>();
        hub.getList("ActivityLog", Tag.TAG_COMPOUND).forEach(raw -> {
            CompoundTag lt = (CompoundTag) raw;
            try {
                TownLogEntry.TownLogType type = TownLogEntry.TownLogType.valueOf(lt.getString("Type"));
                result.add(new TownLogEntry(type, lt.getString("Param"), lt.getLong("Tick")));
            } catch (IllegalArgumentException ignored) {}
        });
        return result;
    }

    // -------------------------------------------------------------------------
    // Active panel
    // -------------------------------------------------------------------------

    private HubPanel panel() {
        HubPanel p = switch (tab) {
            case INFO, LOG -> info;
            case TASK -> quest;
            case MEDAL -> medal;
        };
        p.setOrigin(x, y);
        return p;
    }

    // -------------------------------------------------------------------------
    // Ribbons
    // -------------------------------------------------------------------------

    private boolean isSelected(int index) {
        return tab.ordinal() == index;
    }

    // Left edge of the ribbon sprite: idle ribbons are tucked RIBBON_PULL px behind the board
    private int ribbonX(int index) {
        return x + WIDGET_W - (isSelected(index) ? 0 : RIBBON_PULL);
    }

    private int ribbonTop(int index) {
        return y + RIBBON_FIRST_TOP + index * RIBBON_STEP;
    }

    // Clickable area: the part of the ribbon that sticks out of the board
    private boolean ribbonHit(int index, double mouseX, double mouseY) {
        int left = x + WIDGET_W;
        int top = ribbonTop(index);
        return mouseX >= left && mouseX < ribbonX(index) + RIBBON_W[index]
            && mouseY >= top && mouseY < top + RIBBON_H;
    }

    // -------------------------------------------------------------------------
    // Bell (Log tab only)
    // -------------------------------------------------------------------------

    private int bellX() { return x + WIDGET_W - BELL_FROM_RIGHT; }
    private int bellY() { return y + BELL_TOP; }

    private boolean bellHit(double mouseX, double mouseY) {
        return tab == Tab.LOG
            && mouseX >= bellX() && mouseX < bellX() + BELL_W
            && mouseY >= bellY() && mouseY < bellY() + BELL_H;
    }

    // Draws the bell sprite. When it is not ringing, the vibration particles are left out by skipping their zones.
    private void drawBell(GuiGraphics g, int dx, int dy, boolean ringing) {
        if (ringing) {
            bellPiece(g, dx, dy, 0, 0, BELL_W, BELL_H);
            return;
        }
        bellPiece(g, dx, dy, 0, 0, BELL_W, 5);                 // rows y=85..89, no particles
        bellPiece(g, dx, dy, 5, 5, 12, 6);                     // rows y=90..95, bell body only (x=182..193)
        bellPiece(g, dx, dy, 5, 11, 18, 1);                    // row y=96, from the bell side to the right shadow
        bellPiece(g, dx, dy, 0, 12, BELL_W, BELL_H - 12);      // rows y=97..100, no particles
    }

    // Copies a (w x h) part of the bell sprite starting at local (lx, ly) to (dx + lx, dy + ly)
    private void bellPiece(GuiGraphics g, int dx, int dy, int lx, int ly, int w, int h) {
        g.blit(TEXTURE, dx + lx, dy + ly, (float) (BELL_U + lx), (float) (BELL_V + ly), w, h, TEX_SIZE, TEX_SIZE);
    }

    // -------------------------------------------------------------------------
    // Rendering
    // -------------------------------------------------------------------------

    // The ribbons stick out on the right of the board
    @Override
    protected int rightMargin() { return RIBBON_MAX_W; }

    // Buttons band raised above the top of the texture
    @Override
    protected int barTop() { return y - BAR_RAISE; }

    // The whole top section of the board can be grabbed to move the notebook
    @Override
    protected List<int[]> dragZones() {
        return List.of(new int[]{ x, y - BAR_RAISE, TOP_ZONE_W, TOP_ZONE_H + BAR_RAISE });
    }

    // Close button flush with the right edge of the board
    @Override
    protected int closeBtnX() { return x + WIDGET_W - 10; }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        super.render(g, mouseX, mouseY, delta);
        Component medalLock = ClientTownGates.lock(Feature.MEDAL);
        if (medalLock != null && ribbonHit(Tab.MEDAL.ordinal(), mouseX, mouseY)) {
            g.renderComponentTooltip(Minecraft.getInstance().font,
                LockOverlay.withReason(List.of(), medalLock), mouseX, mouseY);
        }
        if (bellHit(mouseX, mouseY)) {
            // Same small tooltip as the other toggle buttons: a title and the current state
            Component state = chatBroadcastEnabled
                ? Component.translatable("onceuponatown.ui.notification_toggle.tooltip.on").withStyle(ChatFormatting.GREEN)
                : Component.translatable("onceuponatown.ui.notification_toggle.tooltip.off").withStyle(ChatFormatting.GRAY);
            g.renderComponentTooltip(Minecraft.getInstance().font, List.of(
                Component.translatable("onceuponatown.ui.notification_toggle.tooltip"), state), mouseX, mouseY);
        }
    }

    @Override
    protected void renderBackground(GuiGraphics g, int bx, int by, int bw, int bh) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        // Ribbons first: they sit behind the board
        for (int i = 0; i < Tab.values().length; i++) {
            boolean hover = ribbonHit(i, lastMouseX, lastMouseY);
            if (hover) RenderSystem.setShaderColor(RIBBON_HOVER_BRIGHTNESS, RIBBON_HOVER_BRIGHTNESS, RIBBON_HOVER_BRIGHTNESS, 1f);
            g.blit(TEXTURE, ribbonX(i), ribbonTop(i), (float) RIBBON_U, (float) RIBBON_V[i],
                RIBBON_W[i], RIBBON_H, TEX_SIZE, TEX_SIZE);
            if (hover) RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        }
        g.blit(TEXTURE, bx, by, 0f, 0f, WIDGET_W, HEIGHT, TEX_SIZE, TEX_SIZE);
    }

    // Labels and the bell are drawn over the ribbons and the board, before the panel content
    @Override
    protected void renderTitleBarExtras(GuiGraphics g, int mouseX, int mouseY) {
        var font = Minecraft.getInstance().font;
        for (int i = 0; i < Tab.values().length; i++) {
            String label = Tab.values()[i].label;
            // Same local offset for every ribbon, so the labels all start on the same pixel
            int textX = ribbonX(i) + RIBBON_TEXT_DX;
            g.drawString(font, label, textX, ribbonTop(i) + RIBBON_TEXT_DY, COL_WHITE, true);
        }
        int medalIndex = Tab.MEDAL.ordinal();
        if (ClientTownGates.isLocked(Feature.MEDAL)) {
            LockOverlay.padlock(g, ribbonX(medalIndex), ribbonTop(medalIndex), RIBBON_W[medalIndex], RIBBON_H);
        }
        if (tab == Tab.LOG) {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            boolean hover = bellHit(lastMouseX, lastMouseY);
            if (hover) RenderSystem.setShaderColor(RIBBON_HOVER_BRIGHTNESS, RIBBON_HOVER_BRIGHTNESS, RIBBON_HOVER_BRIGHTNESS, 1f);
            drawBell(g, bellX(), bellY(), chatBroadcastEnabled);
            if (hover) RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        }
    }

    @Override
    protected void renderContent(GuiGraphics g, int cx, int cy, int cw, int ch,
                                 int mouseX, int mouseY, float delta) {
        panel().renderContent(g, cx, cy, cw, ch, mouseX, mouseY, delta);
    }

    // -------------------------------------------------------------------------
    // Input
    // -------------------------------------------------------------------------

    @Override
    protected boolean onTitleBarClick(double mouseX, double mouseY) {
        if (bellHit(mouseX, mouseY)) {
            chatBroadcastEnabled = !chatBroadcastEnabled;
            if (onBroadcastToggled != null) onBroadcastToggled.run();
            return true;
        }
        for (int i = 0; i < Tab.values().length; i++) {
            if (ribbonHit(i, mouseX, mouseY)) {
                selectTab(Tab.values()[i]);
                return true;
            }
        }
        return false;
    }

    @Override
    protected boolean contentMouseClicked(double mouseX, double mouseY, int button) {
        return panel().contentMouseClicked(mouseX, mouseY, button);
    }

    @Override
    protected boolean contentMouseDragged(double mX, double mY, int button, double dX, double dY) {
        return panel().contentMouseDragged(mX, mY, button, dX, dY);
    }

    @Override
    protected boolean contentMouseReleased(double mouseX, double mouseY, int button) {
        return panel().contentMouseReleased(mouseX, mouseY, button);
    }

    @Override
    protected boolean contentMouseScrolled(double mouseX, double mouseY, double delta) {
        return panel().contentMouseScrolled(mouseX, mouseY, delta);
    }
}

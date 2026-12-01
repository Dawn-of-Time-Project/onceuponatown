package org.dawnoftime.onceuponatown.client.gui.widgets;

import org.dawnoftime.onceuponatown.client.ClientTownGates;
import org.dawnoftime.onceuponatown.client.gui.LockOverlay;
import org.dawnoftime.onceuponatown.town.FeatureGates.Feature;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

public class MapDraggableWidget extends DraggableWidget {

    // widget_map.png is the whole fixed design, drawn at (0,0) of a 256x256 sheet, no separate header.
    // The map widget covers a fixed 126x141 area on top of it, everything around is decoration.
    public static final int WIDGET_W = 183;
    public static final int WIDGET_H = 177;
    private static final int MAP_X = 28;
    private static final int MAP_Y = 18;
    private static final int MAP_W = 126;
    private static final int MAP_H = 141;
    static final int TEX_SIZE = 256;
    private static final int REPAIR_SIZE = 12;
    private static final int REPAIR_X = 133;
    private static final int REPAIR_Y = 147;
    private static final int REPAIR_U = 190;
    private static final int REPAIR_V = 15;
    private static final int DEMOLISH_X = REPAIR_X - REPAIR_SIZE - 4;
    private static final int DEMOLISH_U = 190;
    private static final int DEMOLISH_V = 30;
    private static final int CLOSE_GAP = 2;
    // Drag zones, relative to the texture
    private static final int TOP_ZONE_H = 20;
    private static final int LEFT_ZONE_W = 29;
    private static final int RIGHT_ZONE_W = 30;
    static final ResourceLocation BACKGROUND_TEX =
        new ResourceLocation("onceuponatown", "textures/gui/widget_map.png");

    private final TownMapWidget mapWidget;

    public MapDraggableWidget(int x, int y, int freeZoneMaxX, int screenH, CompoundTag mapData) {
        super(x, y, WIDGET_W, WIDGET_H, freeZoneMaxX, screenH);
        setFixedSize(WIDGET_W, WIDGET_H);
        this.mapWidget = new TownMapWidget(this.x + MAP_X, this.y + MAP_Y, MAP_W, MAP_H, mapData);
    }

    @Override
    protected void renderBackground(GuiGraphics g, int bx, int by, int bw, int bh) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.blit(BACKGROUND_TEX, bx, by, 0f, 0f, WIDGET_W, WIDGET_H, TEX_SIZE, TEX_SIZE);
    }

    // Close button floats above the texture, with a gap between its bottom and the top of the map
    @Override
    protected int closeBtnY() { return y - CLOSE_GAP - 10; }

    @Override
    protected int closeBtnX() { return x + WIDGET_W - 10; }

    // Areas the player can grab to move the map: the top strip and the two rolled edges
    @Override
    protected List<int[]> dragZones() {
        return List.of(
            new int[]{ x, y, WIDGET_W, TOP_ZONE_H },
            new int[]{ x, y, LEFT_ZONE_W, WIDGET_H },
            new int[]{ x + WIDGET_W - RIGHT_ZONE_W, y, RIGHT_ZONE_W, WIDGET_H }
        );
    }

    // Demolition and repair buttons: 12x12, in the bottom right corner of the map area
    private int repairBtnX() { return x + REPAIR_X; }
    private int demolishBtnX() { return x + DEMOLISH_X; }
    private int repairBtnY() { return y + REPAIR_Y; }

    private boolean overButton(int btnX, double mx, double my) {
        return mx >= btnX && mx < btnX + REPAIR_SIZE
            && my >= repairBtnY() && my < repairBtnY() + REPAIR_SIZE;
    }

    @Override
    protected boolean onTitleBarClick(double mouseX, double mouseY) {
        if (overButton(repairBtnX(), mouseX, mouseY)) {
            if (!ClientTownGates.isLocked(Feature.MAP_REPAIR)) mapWidget.toggleRepairMode();
            return true;
        }
        if (overButton(demolishBtnX(), mouseX, mouseY)) {
            if (!ClientTownGates.isLocked(Feature.MAP_DEMOLITION)) mapWidget.toggleDemolishMode();
            return true;
        }
        return false;
    }

    public void updateMapData(CompoundTag mapData) {
        mapWidget.updateMapData(mapData);
    }

    public void setOnBuildingClicked(BiConsumer<Long, String> callback) {
        mapWidget.setOnBuildingClicked(callback);
    }

    public void setOnBuildingRightClicked(Consumer<Long> callback) {
        mapWidget.setOnBuildingRightClicked(callback);
    }

    public void setOnBuildingRepairClicked(Consumer<Long> callback) {
        mapWidget.setOnBuildingRepairClicked(callback);
    }

    public void setOnBuildingDemolishClicked(Consumer<Long> callback) {
        mapWidget.setOnBuildingDemolishClicked(callback);
    }

    @Override
    protected void onMoved() {
        mapWidget.reposition(x + MAP_X, y + MAP_Y, MAP_W, MAP_H);
    }

    @Override
    protected void renderContent(GuiGraphics g, int cx, int cy, int cw, int ch,
                                  int mouseX, int mouseY, float delta) {
        mapWidget.render(g, mouseX, mouseY, delta);

        int bx = repairBtnX();
        int by = repairBtnY();
        // Raised above the building icons of the map
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        g.blit(BACKGROUND_TEX, bx, by, REPAIR_U, REPAIR_V, REPAIR_SIZE, REPAIR_SIZE, TEX_SIZE, TEX_SIZE);
        if (mapWidget.isRepairMode()) {
            g.fill(bx, by, bx + REPAIR_SIZE, by + REPAIR_SIZE, 0x66FFFFFF);
        }
        g.pose().popPose();
        Component repairLock = ClientTownGates.lock(Feature.MAP_REPAIR);
        if (repairLock != null) LockOverlay.padlock(g, bx, by, REPAIR_SIZE, REPAIR_SIZE);
        if (overButton(bx, mouseX, mouseY)) {
            g.renderComponentTooltip(Minecraft.getInstance().font, LockOverlay.withReason(List.of(
                net.minecraft.network.chat.Component.translatable("onceuponatown.ui.repair_button.tooltip"),
                net.minecraft.network.chat.Component.translatable("onceuponatown.ui.repair_button.tooltip.sub")
                    .withStyle(net.minecraft.ChatFormatting.GRAY),
                net.minecraft.network.chat.Component.translatable("onceuponatown.ui.repair_button.tooltip.sub2")
                    .withStyle(net.minecraft.ChatFormatting.GRAY)
            ), repairLock), mouseX, mouseY);
        }

        int dx = demolishBtnX();
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        g.blit(BACKGROUND_TEX, dx, by, DEMOLISH_U, DEMOLISH_V, REPAIR_SIZE, REPAIR_SIZE, TEX_SIZE, TEX_SIZE);
        if (mapWidget.isDemolishMode()) {
            g.fill(dx, by, dx + REPAIR_SIZE, by + REPAIR_SIZE, 0x66FFFFFF);
        }
        g.pose().popPose();
        Component demolishLock = ClientTownGates.lock(Feature.MAP_DEMOLITION);
        if (demolishLock != null) LockOverlay.padlock(g, dx, by, REPAIR_SIZE, REPAIR_SIZE);
        if (overButton(dx, mouseX, mouseY)) {
            g.renderComponentTooltip(Minecraft.getInstance().font, LockOverlay.withReason(List.of(
                Component.translatable("onceuponatown.ui.demolish_button.tooltip"),
                Component.translatable("onceuponatown.ui.demolish_button.tooltip.sub")
                    .withStyle(net.minecraft.ChatFormatting.GRAY),
                Component.translatable("onceuponatown.ui.demolish_button.tooltip.sub2")
                    .withStyle(net.minecraft.ChatFormatting.GRAY)
            ), demolishLock), mouseX, mouseY);
        }
    }

    @Override
    protected boolean contentMouseClicked(double mouseX, double mouseY, int button) {
        return mapWidget.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    protected boolean contentMouseDragged(double mX, double mY, int button, double dX, double dY) {
        return mapWidget.mouseDragged(mX, mY, button, dX, dY);
    }

    @Override
    protected boolean contentMouseReleased(double mouseX, double mouseY, int button) {
        return mapWidget.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    protected boolean contentMouseScrolled(double mouseX, double mouseY, double delta) {
        return mapWidget.mouseScrolled(mouseX, mouseY, delta);
    }
}

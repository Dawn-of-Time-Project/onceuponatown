package org.dawnoftime.onceuponatown.client.gui.widgets;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

public abstract class DraggableWidget implements Renderable, GuiEventListener {

    public static final int TITLE_BAR_H = 12;

    /** Grey used for the secondary line of tooltips and labels (production rate, locked, level details). */
    public static final int TOOLTIP_GRAY = 0xAAAAAA;

    /** The only hover highlight of the interface: a subtle white veil drawn over the hovered element. */
    public static final int HOVER_COLOR = 0x18FFFFFF;

    // Space the widget needs on screen outside its bounds (left, bottom, and right by default)
    private static final int MARGIN_LEFT = 5;
    private static final int MARGIN_BOTTOM = 3;
    private static final int MARGIN_RIGHT = 9;
    private static final int CLOSE_BTN_W = 10;

    // Close button sprite in icons.png (128x128 atlas)
    private static final ResourceLocation ICONS_TEXTURE =
        new ResourceLocation("onceuponatown", "textures/gui/icons.png");
    private static final int CLOSE_ICON_U = 3;
    private static final int CLOSE_ICON_V = 83;

    protected int x, y, width, height;

    // Subclasses can disable the close button or position clamping
    protected boolean showCloseButton = true;
    protected boolean clampPosition   = true;

    private boolean dragging = false;
    private int dragStartMouseX, dragStartMouseY;
    private int dragStartX, dragStartY;
    private boolean closed = false;
    private boolean focused = false;

    private final int freeZoneMaxX;
    private final int screenHeight;

    public DraggableWidget(int x, int y, int width, int height, int freeZoneMaxX, int screenHeight) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        this.freeZoneMaxX = freeZoneMaxX;
        this.screenHeight = screenHeight;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        renderBackground(g, x, y, width, height);
        renderTitleBar(g, mouseX, mouseY);
        renderContent(g, x, y, width, height, mouseX, mouseY, delta);
    }

    private void renderTitleBar(GuiGraphics g, int mouseX, int mouseY) {
        renderTitleBarExtras(g, mouseX, mouseY);
        if (showCloseButton) {
            int btnX = closeBtnX();
            int btnY = closeBtnY();
            boolean hoverClose = isOverCloseButton(mouseX, mouseY);
            g.blit(ICONS_TEXTURE, btnX, btnY, CLOSE_BTN_W, CLOSE_BTN_W,
                CLOSE_ICON_U, CLOSE_ICON_V, CLOSE_BTN_W, CLOSE_BTN_W, 128, 128);
            if (hoverClose) {
                g.fill(btnX, btnY, btnX + CLOSE_BTN_W, btnY + CLOSE_BTN_W, HOVER_COLOR);
            }
        }
    }

    // Each widget draws its own fixed-size texture
    protected abstract void renderBackground(GuiGraphics g, int bx, int by, int bw, int bh);

    // Space needed on the right of the widget for decorations sticking out (keeps them on screen)
    protected int rightMargin() { return MARGIN_RIGHT; }
    // Top of the 12px band holding the close button, the tabs and the drag zone
    protected int barTop() { return y; }

    protected void renderTitleBarExtras(GuiGraphics g, int mouseX, int mouseY) {}

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && showCloseButton && isOverCloseButton(mouseX, mouseY)) {
            onClose();
            return true;
        }
        if (button == 0 && onTitleBarClick(mouseX, mouseY)) {
            return true;
        }
        if (button == 0 && isOverDragZone(mouseX, mouseY)) {
            dragging = true;
            dragStartMouseX = (int) mouseX;
            dragStartMouseY = (int) mouseY;
            dragStartX = x;
            dragStartY = y;
            return true;
        }
        return contentMouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mX, double mY, int button, double dX, double dY) {
        if (dragging) {
            x = clampX(dragStartX + (int)(mX - dragStartMouseX));
            y = clampY(dragStartY + (int)(mY - dragStartMouseY));
            onMoved();
            return true;
        }
        return contentMouseDragged(mX, mY, button, dX, dY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (dragging && button == 0) {
            dragging = false;
            return true;
        }
        return contentMouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        return contentMouseScrolled(mouseX, mouseY, delta);
    }

    protected void onClose() { closed = true; }
    protected void onMoved() {}

    public boolean isClosed() { return closed; }
    public boolean isDragging() { return dragging; }
    public int getX() { return x; }
    public int getY() { return y; }
    // Exact size of the widget texture
    protected void setFixedSize(int w, int h) { this.width = w; this.height = h; }

    @Override
    public boolean isFocused() { return focused; }

    @Override
    public void setFocused(boolean focused) { this.focused = focused; }

    @Override
    public boolean isMouseOver(double mouseX, double mouseY) {
        return mouseX >= x && mouseX < x + width && mouseY >= topEdge() && mouseY < y + height;
    }

    // Highest point of the widget, including the band and the close button when they stick out above the texture
    private int topEdge() {
        int top = Math.min(y, barTop());
        return showCloseButton ? Math.min(top, closeBtnY()) : top;
    }

    // True when the mouse is inside one of the zones the player can grab to move the widget
    private boolean isOverDragZone(double mouseX, double mouseY) {
        for (int[] z : dragZones()) {
            if (mouseX >= z[0] && mouseX < z[0] + z[2] && mouseY >= z[1] && mouseY < z[1] + z[3]) return true;
        }
        return false;
    }

    // Zones that start a drag, as {x, y, width, height} in screen coordinates. By default the title band;
    // widgets with a fixed texture override this with their own areas (rings, rolled edges...).
    protected List<int[]> dragZones() {
        return List.of(new int[]{ x, barTop(), width, TITLE_BAR_H });
    }

    private boolean isOverCloseButton(double mouseX, double mouseY) {
        int btnX = closeBtnX();
        int btnY = closeBtnY();
        return mouseX >= btnX && mouseX < btnX + CLOSE_BTN_W && mouseY >= btnY && mouseY < btnY + CLOSE_BTN_W;
    }

    protected int closeBtnX() { return x + width - CLOSE_BTN_W - 1; }
    protected int closeBtnY() { return barTop() + 1; }

    protected boolean onTitleBarClick(double mouseX, double mouseY) { return false; }

    // Keeps the skin decorations (sticking out of the widget) inside the free zone
    private int clampX(int nx) {
        return clampPosition
            ? Math.max(MARGIN_LEFT, Math.min(freeZoneMaxX - width - rightMargin(), nx))
            : nx;
    }
    private int clampY(int ny) {
        return clampPosition ? Math.max(Math.max(0, y - topEdge()), Math.min(screenHeight - height - MARGIN_BOTTOM, ny)) : ny;
    }

    protected abstract void renderContent(GuiGraphics g, int cx, int cy, int cw, int ch,
                                           int mouseX, int mouseY, float delta);

    protected boolean contentMouseClicked(double mouseX, double mouseY, int button) { return false; }
    protected boolean contentMouseDragged(double mX, double mY, int button, double dX, double dY) { return false; }
    protected boolean contentMouseReleased(double mouseX, double mouseY, int button) { return false; }
    protected boolean contentMouseScrolled(double mouseX, double mouseY, double delta) { return false; }
}

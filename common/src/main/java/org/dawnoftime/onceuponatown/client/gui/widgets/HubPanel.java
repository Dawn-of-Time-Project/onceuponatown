package org.dawnoftime.onceuponatown.client.gui.widgets;

import net.minecraft.client.gui.GuiGraphics;

// Content of one or several tabs of the HubWidget. A panel never draws the board, the ribbons or the close button:
// the host does. Its origin (top-left corner of the board) is pushed by the host before every render or input call.
// The vertical scrollbar (render, thumb drag, wheel) is shared by every panel.
abstract class HubPanel {

    // Size of the board in widget_hub.png
    static final int BOARD_W = 176;
    static final int BOARD_H = 218;

    // Content display area (also the scissor), relative to the board's top-left corner.
    // The scrollbar strip is part of it, so the layout never changes with or without scroll.
    static final int CONTENT_X = 10;
    static final int CONTENT_Y = 26;
    static final int INNER_W   = 151;
    static final int VIEW_H    = 179;
    static final int SCROLLBAR_W = 6;
    static final int CONTENT_W   = INNER_W - SCROLLBAR_W;   // 145
    // The scrollbar track is drawn this many px to the right of the content area
    static final int TRACK_DX    = 3;

    private static final int SCROLL_THUMB_MIN_H = 12;
    private static final int COL_TRACK = 0x1A000000;
    private static final int COL_THUMB = 0x80555555;

    protected int x, y;

    // Scroll state: totalH is the height of the whole content, scrollPx the current offset
    protected int scrollPx = 0;
    protected int totalH   = 0;

    private boolean draggingScrollbar = false;
    private double  dragStartMouseY   = 0;
    private int     dragStartScrollPx = 0;

    final void setOrigin(int x, int y) {
        this.x = x;
        this.y = y;
    }

    boolean isMouseOver(double mouseX, double mouseY) {
        return mouseX >= x && mouseX < x + BOARD_W && mouseY >= y && mouseY < y + BOARD_H;
    }

    // Height of the scrolling area (the panel can reserve part of the view for something else)
    protected int scrollViewH() { return VIEW_H; }

    // cx, cy is the board's top-left corner, cw and ch the board size
    protected abstract void renderContent(GuiGraphics g, int cx, int cy, int cw, int ch,
                                          int mouseX, int mouseY, float delta);

    protected boolean contentMouseClicked(double mouseX, double mouseY, int button) { return false; }

    // -------------------------------------------------------------------------
    // Shared scrollbar
    // -------------------------------------------------------------------------

    protected final void clampScroll() {
        scrollPx = Math.max(0, Math.min(scrollPx, Math.max(0, totalH - scrollViewH())));
    }

    private int thumbH() {
        int vh = scrollViewH();
        return Math.max(SCROLL_THUMB_MIN_H, vh * vh / totalH);
    }

    private int thumbY() {
        int vh = scrollViewH();
        return y + CONTENT_Y + (int) ((long) scrollPx * (vh - thumbH()) / (totalH - vh));
    }

    private int trackX() { return x + CONTENT_X + CONTENT_W + TRACK_DX; }

    private boolean overThumb(double mouseX, double mouseY) {
        int ty = thumbY();
        return mouseX >= trackX() && mouseX < x + CONTENT_X + INNER_W + TRACK_DX
            && mouseY >= ty && mouseY < ty + thumbH();
    }

    // Draws the track and the thumb; does nothing when the content fits
    protected final void renderScrollbar(GuiGraphics g, int mouseX, int mouseY) {
        int vh = scrollViewH();
        if (totalH <= vh) return;
        int cy       = y + CONTENT_Y;
        int trackX   = trackX();
        int trackEnd = x + CONTENT_X + INNER_W + TRACK_DX;
        int ty       = thumbY();
        int th       = thumbH();

        g.fill(trackX, cy, trackEnd, cy + vh, COL_TRACK);
        g.fill(trackX, ty, trackEnd, ty + th, COL_THUMB);
        if (draggingScrollbar || overThumb(mouseX, mouseY)) {
            g.fill(trackX, ty, trackEnd, ty + th, DraggableWidget.HOVER_COLOR);
        }
    }

    // Returns true when the click grabbed the thumb
    protected final boolean scrollbarClicked(double mouseX, double mouseY, int button) {
        if (button != 0 || totalH <= scrollViewH() || !overThumb(mouseX, mouseY)) return false;
        draggingScrollbar = true;
        dragStartMouseY   = mouseY;
        dragStartScrollPx = scrollPx;
        return true;
    }

    protected boolean contentMouseDragged(double mX, double mY, int button, double dX, double dY) {
        if (!draggingScrollbar || button != 0) return false;
        int vh = scrollViewH();
        double trackRange = vh - thumbH();
        if (trackRange > 0) {
            int maxScroll = Math.max(0, totalH - vh);
            scrollPx = (int) Math.max(0, Math.min(maxScroll,
                dragStartScrollPx + (mY - dragStartMouseY) * maxScroll / trackRange));
        }
        return true;
    }

    protected boolean contentMouseReleased(double mouseX, double mouseY, int button) {
        if (!draggingScrollbar || button != 0) return false;
        draggingScrollbar = false;
        return true;
    }

    protected boolean contentMouseScrolled(double mouseX, double mouseY, double delta) {
        if (!isMouseOver(mouseX, mouseY)) return false;
        scrollPx = scrollPx - (int) (delta * 10);
        clampScroll();
        return true;
    }
}

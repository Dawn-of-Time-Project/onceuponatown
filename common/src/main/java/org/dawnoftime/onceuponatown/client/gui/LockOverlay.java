package org.dawnoftime.onceuponatown.client.gui;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.dawnoftime.onceuponatown.client.gui.widgets.NbtPreviewWidget;

import java.util.ArrayList;
import java.util.List;

// Visuals of a locked element: same padlock everywhere, veil for zones, one red tooltip line
public final class LockOverlay {

    private static final int VEIL_COLOR = 0x4D000000; // 30% black
    private static final int Z = 350;                 // above items and badges, below tooltips

    // Padlock centered on the given area, at its native size
    public static void padlock(GuiGraphics g, int x, int y, int w, int h) {
        g.pose().pushPose();
        g.pose().translate(0, 0, Z);
        NbtPreviewWidget.drawPadlockIcon(g, x + (w - 16) / 2, y + (h - 16) / 2);
        g.pose().popPose();
    }

    public static void veil(GuiGraphics g, int x, int y, int w, int h) {
        g.pose().pushPose();
        g.pose().translate(0, 0, Z);
        g.fill(x, y, x + w, y + h, VEIL_COLOR);
        g.pose().popPose();
        padlock(g, x, y, w, h);
    }

    // Usual tooltip lines followed by the lock reason, unchanged when the reason is null.
    // Tooltips do not wrap text: each "\n" of the translated reason starts a new line.
    public static List<Component> withReason(List<Component> lines, Component reason) {
        List<Component> result = new ArrayList<>(lines);
        if (reason != null) {
            for (String line : reason.getString().split("\n")) {
                result.add(Component.literal(line).withStyle(ChatFormatting.RED));
            }
        }
        return result;
    }
}

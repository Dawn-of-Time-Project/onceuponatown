package org.dawnoftime.onceuponatown.client.gui.tooltip;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.network.chat.Component;
import org.dawnoftime.onceuponatown.DisplayNames;
import org.dawnoftime.onceuponatown.town.Town;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

// Orientation, culture and unlocked buildings of a medal: one titled section per category, names in columns.
public class ClientMedalTooltip implements ClientTooltipComponent {

    private static final int COLUMNS    = 3;
    private static final int LINE_H     = 10;
    private static final int GAP        = 4;
    private static final int INDENT     = 8;
    private static final int COLUMN_GAP = 10;
    private static final int TEXT_COLOR = 0xFFFFFFFF;

    private record Section(Component title, List<Component> names) {
        int rows() { return (names.size() + COLUMNS - 1) / COLUMNS; }
    }

    private final List<Component> header = new ArrayList<>();
    private final List<Section> sections = new ArrayList<>();
    private final Component unlockedTitle =
        Component.translatable("onceuponatown.tooltip.medal.unlocked_buildings").append(":");

    public ClientMedalTooltip(MedalTooltip data) {
        Town.MedalSnapshot medal = data.medal();
        String main = medal.mainOrientationLabel();
        String current = medal.currentOrientationLabel();
        String orientation = main.equals(current) ? main : current + " (" + main + ")";
        header.add(Component.translatable("onceuponatown.tooltip.medal.orientation").append(": " + orientation));
        header.add(Component.translatable("onceuponatown.tooltip.medal.culture").append(": " + medal.namespace()));
        addSection("onceuponatown.tooltip.medal.permanent", ChatFormatting.LIGHT_PURPLE, medal.violetIds());
        addSection("onceuponatown.tooltip.medal.signature", ChatFormatting.GOLD, medal.signatureIds());
        addSection("onceuponatown.tooltip.medal.standard", ChatFormatting.GRAY, medal.buildingIds());
    }

    // Empty categories are not listed.
    private void addSection(String titleKey, ChatFormatting color, Set<String> ids) {
        if (ids.isEmpty()) return;
        List<Component> names = ids.stream()
            .<Component>map(DisplayNames::building)
            .sorted(Comparator.comparing((Component name) -> name.getString(), String.CASE_INSENSITIVE_ORDER))
            .toList();
        sections.add(new Section(Component.translatable(titleKey).withStyle(color), names));
    }

    @Override
    public int getHeight() {
        int height = header.size() * LINE_H;
        if (!sections.isEmpty()) height += GAP + LINE_H;
        for (Section section : sections) height += GAP + (1 + section.rows()) * LINE_H;
        // Space before the lines added by the item
        return height + GAP;
    }

    @Override
    public int getWidth(Font font) {
        int width = 0;
        for (Component line : header) width = Math.max(width, font.width(line));
        if (!sections.isEmpty()) width = Math.max(width, font.width(unlockedTitle));
        int columnW = columnWidth(font);
        for (Section section : sections) {
            width = Math.max(width, font.width(section.title()));
            width = Math.max(width, INDENT + Math.min(section.names().size(), COLUMNS) * columnW - COLUMN_GAP);
        }
        return width;
    }

    // Same width in every section, so that the columns stay aligned.
    private int columnWidth(Font font) {
        int widest = 0;
        for (Section section : sections) {
            for (Component name : section.names()) widest = Math.max(widest, font.width(name));
        }
        return widest + COLUMN_GAP;
    }

    @Override
    public void renderImage(Font font, int x, int y, GuiGraphics g) {
        int lineY = y;
        for (Component line : header) {
            g.drawString(font, line, x, lineY, TEXT_COLOR);
            lineY += LINE_H;
        }
        if (sections.isEmpty()) return;
        lineY += GAP;
        g.drawString(font, unlockedTitle, x, lineY, TEXT_COLOR);
        lineY += LINE_H;
        int columnW = columnWidth(font);
        for (Section section : sections) {
            lineY += GAP;
            g.drawString(font, section.title(), x, lineY, TEXT_COLOR);
            lineY += LINE_H;
            for (int i = 0; i < section.names().size(); i++) {
                g.drawString(font, section.names().get(i),
                    x + INDENT + (i % COLUMNS) * columnW, lineY + (i / COLUMNS) * LINE_H, TEXT_COLOR);
            }
            lineY += section.rows() * LINE_H;
        }
    }
}

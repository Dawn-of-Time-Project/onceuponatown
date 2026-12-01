package org.dawnoftime.onceuponatown.client.gui.widgets;

import org.dawnoftime.onceuponatown.client.ClientTownGates;
import org.dawnoftime.onceuponatown.client.gui.LockOverlay;
import org.dawnoftime.onceuponatown.town.FeatureGates.Feature;
import org.dawnoftime.onceuponatown.DisplayNames;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.dawnoftime.onceuponatown.Ouat;
import org.dawnoftime.onceuponatown.item.RecognitionMedalItem;
import org.dawnoftime.onceuponatown.registry.ItemRegistry;
import org.dawnoftime.onceuponatown.town.Town;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

// Medal tab of the hub widget: signature building progression and the recognition medal claim.
class MedalPanel extends HubPanel {

    private static final ResourceLocation TEXTURE_ICONS =
        new ResourceLocation(Ouat.MOD_ID, "textures/gui/icons.png");
    private static final ResourceLocation TEXTURE_CONSTRUCTION =
        new ResourceLocation(Ouat.MOD_ID, "textures/gui/town_construction.png");

    private static final int ROW_H       = 22;
    private static final int CLAIM_H     = 36;
    private static final int PAD         = 4;
    private static final int FONT_H      = 9;
    private static final int BAR_H       = 5;
    private static final int BAR_CAP_W   = 3;
    private static final int BAR_TEX_W   = 162;

    // Color palette
    private static final int COL_ROW_ALT  = 0x08FFFFFF;
    // Single text color for every label of the widget (building names, level, empty state)
    private static final int COL_TEXT     = 0xFFFFFFFF;
    private static final int COL_BTN_CL_TX   = 0xFFFFFFFF;
    private static final int COL_BTN_NO_TX   = 0xFFFFFFFF;
    private static final int COL_BTN_DN_TX   = 0xFFFFFFFF;

    public record BuildingRow(
        String defId, String iconItem,
        boolean accessible, boolean built,
        int currentLevel, int maxLevel, boolean maxed
    ) {}

    private List<BuildingRow> rows = new ArrayList<>();
    private boolean medalClaimed = false;
    private Town.MedalSnapshot medal;
    private boolean medalReady = false;
    private final BlockPos anchorPos;
    private final Consumer<BlockPos> onClaimMedal;

    // Hit boxes recomputed each render frame
    private int[] claimBtnBounds = null;  // {x1, y1, x2, y2}

    // Tooltip collected during renderContent, flushed at the end
    private String pendingTooltip = null;
    private int pendingTooltipX, pendingTooltipY;
    private ItemStack pendingMedalTooltip = null;

    MedalPanel(CompoundTag progressionData, BlockPos anchorPos, Consumer<BlockPos> onClaimMedal) {
        this.anchorPos    = anchorPos;
        this.onClaimMedal = onClaimMedal;
        parseData(progressionData);
    }

    void updateData(CompoundTag progressionData) {
        parseData(progressionData);
        clampScroll();
    }

    private void parseData(CompoundTag data) {
        if (data == null) return;
        medalClaimed = data.getBoolean("MedalClaimed");
        medal = Town.MedalSnapshot.fromNbt(data.getCompound("Medal"));
        medalReady = data.getBoolean("MedalReady");
        rows.clear();
        ListTag list = data.getList("SignatureBuildings", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            rows.add(new BuildingRow(
                t.getString("DefId"),
                t.getString("IconItem"),
                t.getBoolean("Accessible"),
                t.getBoolean("Built"),
                t.getInt("CurrentLevel"),
                t.getInt("MaxLevel"),
                t.getBoolean("Maxed")
            ));
        }
        totalH = Math.max(ROW_H, rows.size() * ROW_H);
    }

    // Rows area: the board's view minus the claim section at the bottom
    private static final int SCROLL_H = VIEW_H - CLAIM_H;

    @Override
    protected int scrollViewH() { return SCROLL_H; }

    @Override
    protected void renderContent(GuiGraphics g, int bx, int by, int bw, int bh,
                                  int mouseX, int mouseY, float delta) {
        pendingTooltip = null;
        pendingMedalTooltip = null;

        int cx = bx + CONTENT_X;
        int cy = by + CONTENT_Y;
        int cw = INNER_W;
        int scrollH  = SCROLL_H;
        int contentW = CONTENT_W;

        g.enableScissor(cx, cy, cx + contentW, cy + scrollH);

        if (rows.isEmpty()) {
            g.drawString(Minecraft.getInstance().font, "No signature buildings",
                cx + PAD, cy + 6, COL_TEXT, true);
        } else {
            int ry = cy - scrollPx;
            for (int i = 0; i < rows.size(); i++) {
                if (ry + ROW_H > cy && ry < cy + scrollH) {
                    renderRow(g, cx, ry, contentW, i, mouseX, mouseY);
                }
                ry += ROW_H;
            }
        }

        g.disableScissor();

        renderScrollbar(g, mouseX, mouseY);

        renderClaimSection(g, cx, cy + scrollH, cw, mouseX, mouseY);
        Component lock = ClientTownGates.lock(Feature.MEDAL);
        if (lock != null) LockOverlay.veil(g, cx, cy, cw, VIEW_H);

        Minecraft mc = Minecraft.getInstance();
        if (pendingMedalTooltip != null) {
            // Same tooltip as the medal item, name included
            g.renderTooltip(mc.font,
                LockOverlay.withReason(Screen.getTooltipFromItem(mc, pendingMedalTooltip), lock),
                pendingMedalTooltip.getTooltipImage(), pendingTooltipX, pendingTooltipY);
        } else if (pendingTooltip != null) {
            g.renderComponentTooltip(mc.font,
                LockOverlay.withReason(List.of(Component.literal(pendingTooltip)), lock),
                pendingTooltipX, pendingTooltipY);
        } else if (lock != null && mouseX >= cx && mouseX < cx + cw && mouseY >= cy && mouseY < cy + VIEW_H) {
            g.renderComponentTooltip(mc.font,
                LockOverlay.withReason(List.of(), lock), mouseX, mouseY);
        }
    }

    private void renderRow(GuiGraphics g, int cx, int cy, int cw, int index, int mx, int my) {
        BuildingRow row = rows.get(index);

        if (index % 2 == 0) g.fill(cx, cy, cx + cw, cy + ROW_H, COL_ROW_ALT);
        boolean hovered = row.accessible()
            && mx >= cx && mx < cx + cw && my >= cy && my < cy + ROW_H;
        if (hovered) g.fill(cx, cy, cx + cw, cy + ROW_H, DraggableWidget.HOVER_COLOR);

        int iconX = cx + PAD;
        int iconY = cy + 3;

        if (!row.iconItem().isEmpty()) {
            try {
                Item item = BuiltInRegistries.ITEM.get(new ResourceLocation(row.iconItem()));
                if (item != Items.AIR) g.renderFakeItem(new ItemStack(item), iconX, iconY);
            } catch (Exception ignored) {}
        }
        if (!row.accessible()) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            NbtPreviewWidget.drawPadlockIcon(g, iconX, iconY);
            g.pose().popPose();
        }

        // Green tick over the icon once the building reached its max level
        if (row.accessible() && row.built() && row.maxed()) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            g.blit(TEXTURE_ICONS, iconX, iconY, 16, 16, 64f, 80f, 16, 16, 128, 128);
            g.pose().popPose();
        }

        // Level label
        String levelStr;
        if (!row.accessible()) {
            levelStr = "";
        } else if (!row.built() || row.currentLevel() < 0) {
            levelStr = "";
        } else if (row.maxLevel() <= 0) {
            levelStr = "";
        } else if (row.maxed()) {
            levelStr = "";
        } else {
            levelStr = row.currentLevel() + "/" + row.maxLevel();
        }

        int textY    = cy + 3;
        int textX    = iconX + 16 + PAD;
        int barW     = cw - PAD - (textX - cx) - PAD;   // progress bar fills the rest of the row
        int barRight = textX + barW;
        int levelW   = Minecraft.getInstance().font.width(levelStr);
        int levelX   = barRight - PAD - levelW;

        // Building name (translatable, trimmed to available width)
        String rawName = buildingName(row);
        int maxNameW   = levelStr.isEmpty() ? (barRight - PAD - textX - 2) : (levelX - textX - 2);
        String dispName = trim(rawName, maxNameW);

        g.drawString(Minecraft.getInstance().font, dispName, textX, textY, COL_TEXT, true);
        if (!levelStr.isEmpty()) {
            g.drawString(Minecraft.getInstance().font, levelStr, levelX, textY, COL_TEXT, true);
        }

        if (hovered && !dispName.equals(rawName)) {
            pendingTooltip  = rawName;
            pendingTooltipX = mx;
            pendingTooltipY = my;
        }

        // Progress bar aligned with text column; caps are copied from both ends of the texture, the middle is cropped
        int barY = cy + ROW_H - BAR_H - 2;
        int barX = textX;

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.blit(TEXTURE_CONSTRUCTION, barX, barY, BAR_CAP_W, BAR_H, 1f, 223f, BAR_CAP_W, BAR_H, 256, 256);
        g.blit(TEXTURE_CONSTRUCTION, barX + BAR_CAP_W, barY, barW - 2 * BAR_CAP_W, BAR_H,
            (float) (1 + BAR_CAP_W), 223f, barW - 2 * BAR_CAP_W, BAR_H, 256, 256);
        g.blit(TEXTURE_CONSTRUCTION, barX + barW - BAR_CAP_W, barY, BAR_CAP_W, BAR_H,
            (float) (1 + BAR_TEX_W - BAR_CAP_W), 223f, BAR_CAP_W, BAR_H, 256, 256);

        int fillW = 0;
        if (row.built() && row.currentLevel() >= 0) {
            if (row.maxed() || row.maxLevel() <= 0) {
                fillW = barW;
            } else {
                fillW = Math.max(0, Math.min(barW,
                    (int)((float)row.currentLevel() / row.maxLevel() * barW)));
            }
        }
        if (fillW >= barW) {
            g.blit(TEXTURE_CONSTRUCTION, barX, barY, barW - BAR_CAP_W, BAR_H, 1f, 228f, barW - BAR_CAP_W, BAR_H, 256, 256);
            g.blit(TEXTURE_CONSTRUCTION, barX + barW - BAR_CAP_W, barY, BAR_CAP_W, BAR_H,
                (float) (1 + BAR_TEX_W - BAR_CAP_W), 228f, BAR_CAP_W, BAR_H, 256, 256);
        } else if (fillW > 0) {
            g.blit(TEXTURE_CONSTRUCTION, barX, barY, fillW, BAR_H, 1f, 228f, fillW, BAR_H, 256, 256);
        }
    }

    private void renderClaimSection(GuiGraphics g, int cx, int cy, int cw, int mx, int my) {
        int slotX = cx + PAD;
        int slotY = cy + (CLAIM_H - 16) / 2;
        boolean slotHover = mx >= slotX && mx < slotX + 16 && my >= slotY && my < slotY + 16;

        if (!medalClaimed && medalReady && ItemRegistry.RECOGNITION_MEDAL != null) {
            if (slotHover) g.fill(slotX, slotY, slotX + 16, slotY + 16, DraggableWidget.HOVER_COLOR);
            g.renderFakeItem(new ItemStack(ItemRegistry.RECOGNITION_MEDAL), slotX, slotY);

            if (slotHover) {
                ItemStack stack = new ItemStack(ItemRegistry.RECOGNITION_MEDAL);
                RecognitionMedalItem.write(stack, medal);
                pendingMedalTooltip = stack;
                pendingTooltipX = mx;
                pendingTooltipY = my;
            }
        }

        // Claim button
        int btnX = slotX + 16 + PAD + PAD;
        int btnW = cw - PAD - (btnX - cx);
        int btnH = 14;
        int btnY = cy + (CLAIM_H - btnH) / 2;
        claimBtnBounds = new int[]{btnX, btnY, btnX + btnW, btnY + btnH};
        boolean btnHover = mx >= btnX && mx < btnX + btnW && my >= btnY && my < btnY + btnH;

        if (medalClaimed) {
            drawCenteredStr(g, "Medal Claimed", btnX, btnY, btnW, btnH, COL_BTN_DN_TX);
        } else if (medalReady) {
            if (btnHover && !ClientTownGates.isLocked(Feature.MEDAL)) {
                g.fill(btnX, btnY, btnX + btnW, btnY + btnH, DraggableWidget.HOVER_COLOR);
            }
            drawCenteredStr(g, "Claim Medal", btnX, btnY, btnW, btnH, COL_BTN_CL_TX);
        } else {
            drawCenteredStr(g, "No medal ready", btnX, btnY, btnW, btnH, COL_BTN_NO_TX);
        }
    }

    @Override
    protected boolean contentMouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0 || !isMouseOver(mouseX, mouseY)) return false;

        if (scrollbarClicked(mouseX, mouseY, button)) return true;

        if (ClientTownGates.isLocked(Feature.MEDAL)) return true;

        if (!medalClaimed && medalReady && claimBtnBounds != null) {
            if (mouseX >= claimBtnBounds[0] && mouseX < claimBtnBounds[2]
             && mouseY >= claimBtnBounds[1] && mouseY < claimBtnBounds[3]) {
                onClaimMedal.accept(anchorPos);
                return true;
            }
        }

        return true;
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static void drawCenteredStr(GuiGraphics g, String text, int bx, int by, int bw, int bh, int col) {
        int tw = Minecraft.getInstance().font.width(text);
        g.drawString(Minecraft.getInstance().font, text,
            bx + (bw - tw) / 2, by + (bh - FONT_H) / 2 + 2, col, true);
    }

    private static String buildingName(BuildingRow row) {
        return DisplayNames.building(row.defId()).getString();
    }

    private static String trim(String text, int maxWidth) {
        var font = Minecraft.getInstance().font;
        if (font.width(text) <= maxWidth) return text;
        String cut = font.plainSubstrByWidth(text, maxWidth - font.width("..."));
        return cut + "...";
    }
}

package org.dawnoftime.onceuponatown.client.gui.widgets;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import org.dawnoftime.onceuponatown.PlayerItems;
import org.dawnoftime.onceuponatown.client.renderer.PingRenderer;
import org.dawnoftime.onceuponatown.network.NetworkHelper;

import java.util.ArrayList;
import java.util.List;

// Task tab of the hub widget: the list of quest cards.
class QuestPanel extends HubPanel {

    private static final ResourceLocation BACKGROUND_TEX =
        new ResourceLocation("onceuponatown", "textures/gui/widget_hub.png");
    // Quest post-it in widget_hub.png: 3 columns x 3 rows (2px guides between pieces, never drawn).
    // The middle column and row are repeated and cropped to reach any size.
    private static final int NOTE_L_U = 179,   NOTE_L_W = 19;
    private static final int NOTE_M_U = 200,   NOTE_M_W = 25;
    private static final int NOTE_R_U = 227,   NOTE_R_W = 17;
    private static final int NOTE_TOP_V = 129, NOTE_TOP_H = 15;
    private static final int NOTE_MID_V = 146, NOTE_MID_H = 46;
    private static final int NOTE_BOT_V = 194, NOTE_BOT_H = 13;
    // Translucent tape holding the post-it, half on the page and half on the post-it.
    // widget_hub.png holds several segments (2px guides between them) that are joined to make tapes of various lengths.
    private static final int[] TAPE_SEG_U = { 20, 46, 86, 110 };
    private static final int[] TAPE_SEG_W = { 24, 38, 22, 14 };
    private static final int TAPE_V     = 239;
    private static final int TAPE_H     = 5;
    private static final int TAPE_RAISE = 2;   // part of the tape above the post-it

    // Variations applied by card position, so neighbouring post-its always look different.
    // The cycles have different lengths to delay repetitions.
    private static final int[][] TAPE_SEGMENTS = { { 1, 0 }, { 2, 3, 0 }, { 1, 3 }, { 0, 2 }, { 3, 1, 2 } };
    private static final float[] TAPE_ANGLES   = { 0.5f, -1f, -0.5f, 1f, 0.5f, -0.5f };   // degrees, between -1 and 1
    // RGB filters of the paper, alternately darker and lighter
    private static final float[][] NOTE_TINTS  = {
        { 0.94f, 0.93f, 0.91f },
        { 1.02f, 1.02f, 1.03f },
        { 0.96f, 0.93f, 0.89f },
        { 1.03f, 1.01f, 0.97f }
    };

    private static final int NOTE_W       = 135;
    private static final int NOTE_X       = (BOARD_W - NOTE_W) / 2;   // relative to the board
    private static final int NOTE_PAD_X   = 6;
    private static final int NOTE_PAD_TOP = 7;
    private static final int NOTE_PAD_BOT = 9;   // keeps the last button above the folded corners
    private static final int NOTE_TEXT_W  = NOTE_W - NOTE_PAD_X * 2;

    private static final int LINE_H   = 9;
    private static final int PAD      = 5;
    private static final int COND_H   = 11;
    private static final int BTN_H    = 12;
    private static final int CARD_GAP = 6;

    // 9x9 validation sprites in widget_hub.png
    private static final int CHECK_U = 180;
    private static final int CHECK_V_MET = 108;
    private static final int CHECK_V_UNMET = 118;
    private static final int CHECK_SIZE = 9;
    private static final int COL_WHITE = 0xFFFFFFFF;
    // Translucent shades on top of the post-it, only on the buttons
    private static final int COL_BTN          = 0x30000000;
    private static final int COL_BTN_DISABLED = 0x18000000;

    // Clearance quests: 12x12 icon buttons on the right of the Contribute button
    private static final int LOCATE_U = 205;
    private static final int VERIFY_U = 191;
    private static final int ICON_V   = 113;
    private static final int ICON_BTN = BTN_H;
    private static final int ICON_GAP = 3;

    private BlockPos anchorPos = BlockPos.ZERO;

    // Set while rendering the cards, drawn once the scissor is released
    private Component pendingTooltip = null;

    private record CondRow(String type, String itemId, int required, boolean verified, String blockId) {
        boolean isMet() {
            if ("CLEARANCE_BLOCK".equals(type)) return verified;
            if (!"DELIVERY".equals(type)) return true;
            return countInInventory() >= required;
        }

        int countInInventory() {
            if (!"DELIVERY".equals(type) || itemId == null || itemId.isEmpty()) return 0;
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) return 0;
            ResourceLocation rl = ResourceLocation.tryParse(itemId);
            if (rl == null) return 0;
            var item = BuiltInRegistries.ITEM.get(rl);
            if (item == Items.AIR) return 0;
            return PlayerItems.count(mc.player, item);
        }
    }

    private record QuestRow(
        String questId,
        String questType,
        String titleKey,
        String descKey,
        List<CondRow> conditions,
        long targetCenterPos
    ) {}

    private final List<QuestRow> taskRows = new ArrayList<>();

    // Rebuilt every frame during renderContent: {screenAbsCardY, cardH, rowIndex}
    private final List<int[]> cardBounds = new ArrayList<>();

    void setQuests(List<CompoundTag> tags, BlockPos anchor) {
        this.anchorPos = anchor;
        taskRows.clear();
        for (CompoundTag tag : tags) {
            String rawType   = tag.getString("QuestType");
            String questType = rawType.isEmpty() ? "TASK" : rawType;
            List<CondRow> conds = new ArrayList<>();
            tag.getList("Conditions", Tag.TAG_COMPOUND).forEach(t -> {
                CompoundTag ct = (CompoundTag) t;
                conds.add(new CondRow(
                    ct.getString("Type"),
                    ct.getString("Item"),
                    ct.getInt("Required"),
                    ct.contains("Verified") && ct.getBoolean("Verified"),
                    ct.contains("BlockId") ? ct.getString("BlockId") : null
                ));
            });
            QuestRow row = new QuestRow(
                tag.getString("QuestId"),
                questType,
                tag.getString("TitleKey"),
                tag.getString("DescKey"),
                conds,
                tag.contains("TargetCenterPos") ? tag.getLong("TargetCenterPos") : 0L
            );
            taskRows.add(row);
        }
        rebuildRows();
        clampScroll();
    }

    private void rebuildRows() {
        var font = Minecraft.getInstance().font;
        if (font == null) { totalH = 0; return; }
        List<QuestRow> active = taskRows;
        totalH = PAD;
        for (int i = 0; i < active.size(); i++) {
            totalH += cardHeight(active.get(i), font);
            if (i < active.size() - 1) totalH += CARD_GAP;
        }
        totalH += PAD;
    }

    // Offset of the first condition row from the top of the card: title, empty line, description
    private int condRowsOffset(QuestRow qr, net.minecraft.client.gui.Font font) {
        int titleLines = font.split(Component.translatable(qr.titleKey()), NOTE_TEXT_W).size();
        int descLines  = font.split(Component.translatable(qr.descKey()), NOTE_TEXT_W).size();
        return NOTE_PAD_TOP + (titleLines + 1 + descLines) * LINE_H + PAD;
    }

    private int cardHeight(QuestRow qr, net.minecraft.client.gui.Font font) {
        return condRowsOffset(qr, font) + qr.conditions().size() * COND_H + PAD + BTN_H + NOTE_PAD_BOT;
    }

    // The Contribute button leaves room for the two icon buttons on clearance quests
    private static int contributeW(boolean clearance) {
        return clearance ? NOTE_TEXT_W - (ICON_BTN + ICON_GAP) * 2 : NOTE_TEXT_W;
    }

    // -------------------------------------------------------------------------
    // Content rendering
    // -------------------------------------------------------------------------

    @Override
    protected void renderContent(GuiGraphics g, int cx, int cy, int cw, int ch,
                                 int mx, int my, float delta) {
        cardBounds.clear();
        pendingTooltip = null;

        int ix = cx + CONTENT_X;
        int iy = cy + CONTENT_Y;
        int contentW = CONTENT_W;

        // Horizontally as wide as the board, the post-its are centered on it
        g.enableScissor(cx, iy, cx + BOARD_W, iy + VIEW_H);

        var font = Minecraft.getInstance().font;
        List<QuestRow> active = taskRows;

        if (active.isEmpty()) {
            String msg = "No active tasks.";
            g.drawString(font, msg, ix + (contentW - font.width(msg)) / 2, iy + VIEW_H / 2 - 4, COL_WHITE, true);
        } else {
            int cardY = iy + PAD - scrollPx;
            for (int i = 0; i < active.size(); i++) {
                QuestRow qr = active.get(i);
                int cardH = cardHeight(qr, font);
                cardBounds.add(new int[]{ cardY, cardH, i });
                renderCard(g, qr, i, cx + NOTE_X, cardY, cardH, mx, my, font);
                cardY += cardH + CARD_GAP;
            }
        }

        g.disableScissor();

        renderScrollbar(g, mx, my);

        // Split so the line breaks of the translation are applied
        if (pendingTooltip != null) g.renderTooltip(font, font.split(pendingTooltip, BOARD_W), mx, my);
    }

    private void renderCard(GuiGraphics g, QuestRow qr, int index, int noteX, int cardY,
                            int cardH, int mx, int my, net.minecraft.client.gui.Font font) {
        int textX = noteX + NOTE_PAD_X;

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        float[] tint = NOTE_TINTS[index % NOTE_TINTS.length];
        RenderSystem.setShaderColor(tint[0], tint[1], tint[2], 1f);
        drawPostIt(g, noteX, cardY, NOTE_W, cardH);
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        drawTape(g, noteX + NOTE_W / 2, cardY - TAPE_RAISE,
            TAPE_SEGMENTS[index % TAPE_SEGMENTS.length], TAPE_ANGLES[index % TAPE_ANGLES.length]);

        // Title, empty line, then description
        int lineY = cardY + NOTE_PAD_TOP;
        for (var line : font.split(Component.translatable(qr.titleKey()), NOTE_TEXT_W)) {
            g.drawString(font, line, textX, lineY, COL_WHITE, true);
            lineY += LINE_H;
        }
        lineY += LINE_H;
        for (var line : font.split(Component.translatable(qr.descKey()), NOTE_TEXT_W)) {
            g.drawString(font, line, textX, lineY, COL_WHITE, true);
            lineY += LINE_H;
        }
        lineY += PAD;

        // Condition rows: dot + have/required name
        boolean allMet = true;
        for (CondRow cond : qr.conditions()) {
            boolean met = cond.isMet();
            if (!met) allMet = false;
            renderCondRow(g, font, textX, lineY, condText(cond), met);
            lineY += COND_H;
        }
        lineY += PAD;

        // Contribute button: fainter and without hover until all conditions are met
        boolean clearance = "SITE_CLEARANCE".equals(qr.questType());
        // Tooltips must not show up for a button scrolled out of the view
        boolean inView = my >= y + CONTENT_Y && my < y + CONTENT_Y + VIEW_H;
        int btnW = contributeW(clearance);
        boolean overBtn = mx >= textX && mx < textX + btnW
                       && my >= lineY && my < lineY + BTN_H;
        g.fill(textX, lineY, textX + btnW, lineY + BTN_H, allMet ? COL_BTN : COL_BTN_DISABLED);
        if (overBtn && allMet) g.fill(textX, lineY, textX + btnW, lineY + BTN_H, DraggableWidget.HOVER_COLOR);
        String btnText = Component.translatable("onceuponatown.quest.claim").getString();
        g.drawString(font, btnText, textX + (btnW - font.width(btnText)) / 2, lineY + 2, COL_WHITE, true);

        if (!clearance) return;
        if (overBtn && inView && !allMet) pendingTooltip = Component.translatable("onceuponatown.quest.clearance_tooltip");

        int locateX = textX + btnW + ICON_GAP;
        int verifyX = locateX + ICON_BTN + ICON_GAP;
        if (renderIconButton(g, locateX, lineY, LOCATE_U, mx, my) && inView) {
            pendingTooltip = Component.translatable("onceuponatown.quest.locate");
        }
        if (renderIconButton(g, verifyX, lineY, VERIFY_U, mx, my) && inView) {
            pendingTooltip = Component.translatable("onceuponatown.quest.verify");
        }
    }

    // Returns true when the mouse is over the button
    private static boolean renderIconButton(GuiGraphics g, int bx, int by, int u, int mx, int my) {
        boolean hover = mx >= bx && mx < bx + ICON_BTN && my >= by && my < by + ICON_BTN;
        g.fill(bx, by, bx + ICON_BTN, by + ICON_BTN, COL_BTN);
        if (hover) g.fill(bx, by, bx + ICON_BTN, by + ICON_BTN, DraggableWidget.HOVER_COLOR);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        piece(g, bx, by, u, ICON_V, ICON_BTN, ICON_BTN);
        return hover;
    }

    // Joins the segments into one strip centered on centerX, then tilts it around its middle
    private static void drawTape(GuiGraphics g, int centerX, int y, int[] segments, float angle) {
        int tapeW = 0;
        for (int s : segments) tapeW += TAPE_SEG_W[s];

        g.pose().pushPose();
        g.pose().translate(centerX, y + TAPE_H / 2f, 0f);
        g.pose().mulPose(Axis.ZP.rotationDegrees(angle));
        g.pose().translate(-tapeW / 2f, -TAPE_H / 2f, 0f);
        int dx = 0;
        for (int s : segments) {
            piece(g, dx, 0, TAPE_SEG_U[s], TAPE_V, TAPE_SEG_W[s], TAPE_H);
            dx += TAPE_SEG_W[s];
        }
        g.pose().popPose();
    }

    private static void drawPostIt(GuiGraphics g, int x, int y, int w, int h) {
        drawPostItRow(g, x, y, w, NOTE_TOP_V, NOTE_TOP_H);
        int midH = h - NOTE_TOP_H - NOTE_BOT_H;
        for (int dy = 0; dy < midH; dy += NOTE_MID_H) {
            drawPostItRow(g, x, y + NOTE_TOP_H + dy, w, NOTE_MID_V, Math.min(NOTE_MID_H, midH - dy));
        }
        drawPostItRow(g, x, y + h - NOTE_BOT_H, w, NOTE_BOT_V, NOTE_BOT_H);
    }

    private static void drawPostItRow(GuiGraphics g, int x, int y, int w, int v, int h) {
        piece(g, x, y, NOTE_L_U, v, NOTE_L_W, h);
        int midW = w - NOTE_L_W - NOTE_R_W;
        for (int dx = 0; dx < midW; dx += NOTE_M_W) {
            piece(g, x + NOTE_L_W + dx, y, NOTE_M_U, v, Math.min(NOTE_M_W, midW - dx), h);
        }
        piece(g, x + w - NOTE_R_W, y, NOTE_R_U, v, NOTE_R_W, h);
    }

    private static void piece(GuiGraphics g, int dx, int dy, int u, int v, int w, int h) {
        g.blit(BACKGROUND_TEX, dx, dy, (float) u, (float) v, w, h, 256, 256);
    }

    private static String condText(CondRow cond) {
        if ("CLEARANCE_BLOCK".equals(cond.type())) {
            String blockId = cond.blockId();
            String name = blockId != null && blockId.contains(":")
                ? formatId(blockId.substring(blockId.indexOf(':') + 1))
                : formatId(blockId != null ? blockId : "");
            return name;
        }
if ("DELIVERY".equals(cond.type())) {
            int have = Math.min(cond.countInInventory(), cond.required());
            String name = formatId(cond.itemId().contains(":")
                ? cond.itemId().substring(cond.itemId().indexOf(':') + 1) : cond.itemId());
            return have + "/" + cond.required() + " " + name;
        }
        return cond.type();
    }

    private static void renderCondRow(GuiGraphics g, net.minecraft.client.gui.Font font,
                                      int x, int y, String text, boolean met) {
        // 9x9 validation sprites in widget_hub.png: ticked at (180,108), empty box at (180,118)
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.blit(BACKGROUND_TEX, x, y, (float) CHECK_U, (float) (met ? CHECK_V_MET : CHECK_V_UNMET), CHECK_SIZE, CHECK_SIZE, 256, 256);
        g.drawString(font, text, x + CHECK_SIZE + 3, y, COL_WHITE, true);
    }

    // -------------------------------------------------------------------------
    // Mouse interaction
    // -------------------------------------------------------------------------

    @Override
    protected boolean contentMouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return isMouseOver(mouseX, mouseY);

        int cy = y + CONTENT_Y;

        if (scrollbarClicked(mouseX, mouseY, button)) return true;

        if (mouseY < cy || mouseY >= cy + VIEW_H) return isMouseOver(mouseX, mouseY);

        List<QuestRow> active = taskRows;
        var font = Minecraft.getInstance().font;

        for (int[] bounds : cardBounds) {
            int cardAbsY = bounds[0];
            int cardH    = bounds[1];
            int rowIdx   = bounds[2];
            if (rowIdx >= active.size()) continue;
            if (mouseY < cardAbsY || mouseY >= cardAbsY + cardH) continue;

            QuestRow qr = active.get(rowIdx);

            boolean clearance = "SITE_CLEARANCE".equals(qr.questType());
            int btnW = contributeW(clearance);
            int btnLeft = x + NOTE_X + NOTE_PAD_X;
            int btnY = cardAbsY + condRowsOffset(qr, font) + qr.conditions().size() * COND_H + PAD;
            if (mouseY < btnY || mouseY >= btnY + BTN_H) return isMouseOver(mouseX, mouseY);

            if (mouseX >= btnLeft && mouseX < btnLeft + btnW) {
                boolean allMet = qr.conditions().stream().allMatch(CondRow::isMet);
                if (allMet) NetworkHelper.sendContributeQuestPacket.accept(anchorPos, qr.questId());
                return true;
            }
            if (clearance) {
                int locateX = btnLeft + btnW + ICON_GAP;
                int verifyX = locateX + ICON_BTN + ICON_GAP;
                if (mouseX >= locateX && mouseX < locateX + ICON_BTN) {
                    if (qr.targetCenterPos() != 0L) {
                        PingRenderer.addPing(BlockPos.of(qr.targetCenterPos()));
                    }
                    return true;
                }
                if (mouseX >= verifyX && mouseX < verifyX + ICON_BTN) {
                    NetworkHelper.sendVerifyClearancePacket.accept(anchorPos, qr.questId());
                    return true;
                }
            }

            return isMouseOver(mouseX, mouseY);
        }

        return isMouseOver(mouseX, mouseY);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static String formatId(String id) {
        if (id == null || id.isEmpty()) return id;
        String[] parts = id.split("_");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (!sb.isEmpty()) sb.append(" ");
            if (!part.isEmpty()) sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return sb.toString();
    }
}

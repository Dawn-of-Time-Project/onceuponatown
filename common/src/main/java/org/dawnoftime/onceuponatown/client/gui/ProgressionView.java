package org.dawnoftime.onceuponatown.client.gui;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexMultiConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import org.dawnoftime.onceuponatown.DisplayNames;
import org.dawnoftime.onceuponatown.Ouat;
import org.dawnoftime.onceuponatown.client.ClientProgressionTree;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Overlay of the town hub: the progression tree of the village culture, with the look of the vanilla advancements.
// One box per step. Gold links show the path of the village, gold frames what it has built.
public class ProgressionView {

    private static final ResourceLocation WINDOW_TEX =
        new ResourceLocation("textures/gui/advancements/window.png");
    private static final ResourceLocation WIDGETS_TEX =
        new ResourceLocation("textures/gui/advancements/widgets.png");
    private static final ResourceLocation STONE_TEX =
        new ResourceLocation("textures/gui/advancements/backgrounds/stone.png");
    // Holds the signature filter button
    private static final ResourceLocation ICONS_TEX =
        new ResourceLocation(Ouat.MOD_ID, "textures/gui/icons.png");
    // Holds the gauge of the weight bar: empty at v=223, full at v=228
    private static final ResourceLocation GAUGE_TEX =
        new ResourceLocation(Ouat.MOD_ID, "textures/gui/town_construction.png");

    private static final int WINDOW_MAX_W = 480;
    private static final int WINDOW_MAX_H = 280;
    private static final int SCREEN_MARGIN = 30;
    private static final int WINDOW_RAISE = 6;   // leaves room for the close hint under the window
    // Inner area of window.png
    private static final int INSIDE_X = 9;
    private static final int INSIDE_Y = 18;
    private static final int HEADER_H = 14;
    // Filter button, in the top right corner of the window
    private static final int FILTER_SIZE = 12;
    private static final int FILTER_TOP = 4;
    private static final int FILTER_U = 82;
    private static final int FILTER_V = 66;
    // Total progression gauge, centered in the title bar
    private static final int GAUGE_MAX_W = 240;
    private static final int GAUGE_H = 5;
    private static final int GAUGE_TOP = 7;
    private static final int GAUGE_GAP = 6;      // minimum space between the title and the gauge
    private static final int GAUGE_CAP_W = 3;
    private static final int GAUGE_TEX_W = 162;

    private static final int FRAME = 26;
    private static final int PER_ROW = 3;
    private static final int PAD = 5;
    private static final int TITLE_H = 11;
    private static final int STEP_W = PER_ROW * FRAME + 2 * PAD;
    private static final int COL_GAP = 24;
    // Town Hall box of a starting step, in a column before the first era
    private static final int TOWN_W = FRAME + 2 * PAD;
    private static final int ERA_START_X = TOWN_W + COL_GAP;
    private static final int LANE_GAP = 8;
    private static final int ROOT_GAP = 14;
    private static final int MARGIN = 12;        // empty border around the tree when dragged to an edge

    private static final int FRAME_GOLD_V = 128;
    private static final int FRAME_WHITE_V = 154;

    private static final int COL_VEIL = 0xC0000000;
    private static final int COL_HEADER = 0xAA000000;
    private static final int COL_WHITE = 0xFFFFFFFF;
    private static final int COL_GOLD = 0xFFE9B228;
    private static final int COL_OUTLINE = 0xFF000000;
    private static final int COL_WINDOW_TITLE = 0x404040;
    private static final int COL_HINT = 0xFF666666;
    private static final int COL_TOGGLE_ON = 0x66FFFFFF;
    // Above the item icons of the tree
    private static final float Z_ABOVE_ITEMS = 250f;

    private static final class Node {
        private final ClientProgressionTree.Step step;
        private final List<Node> children = new ArrayList<>();
        private List<ClientProgressionTree.Building> shown;   // buildings displayed with the current filter
        private Node parent;
        private boolean titled;
        private int x, y, h, centerY;

        private Node(ClientProgressionTree.Step step) {
            this.step = step;
            this.shown = step.buildings();
        }
    }

    private final List<Node> nodes = new ArrayList<>();   // sorted by era, then orientation
    private final Set<Node> path = new HashSet<>();
    private final Set<String> pathIds = new HashSet<>();
    private final Set<String> builtIds = new HashSet<>();
    private final Set<String> discoveredIds = new HashSet<>();
    private final Set<String> masteredIds = new HashSet<>();
    private final Set<String> treeIds = new HashSet<>();   // every building of the tree, counted once
    // One point per discovered building of the tree and one per mastered building
    private int points = 0;
    private Node current = null;
    private int eraCount = 0;
    private int contentW = 0;
    private int contentH = 0;

    // Position of the tree inside the view, centered on the current step at the first render
    private double scrollX, scrollY;
    private boolean placed = false;
    private boolean dragging = false;
    private boolean signatureOnly = false;
    // Zoom in screen pixels per texture pixel (whole numbers keep the textures sharp)
    private int zoomStep = 1;
    private int winX, winY, winW, winH;
    private int gaugeX, gaugeW;
    private int viewLeft, viewTop;

    public ProgressionView(CompoundTag progression, CompoundTag playerProgress, int era) {
        layout(progression.getCompound("Medal").getString("CultureNamespace"));
        update(progression, playerProgress, era);
    }

    // -------------------------------------------------------------------------
    // Layout and village data
    // -------------------------------------------------------------------------

    private void layout(String culture) {
        Map<String, Node> byKey = new HashMap<>();
        ClientProgressionTree.of(culture).stream()
            .sorted(Comparator.comparingInt(ClientProgressionTree.Step::era)
                .thenComparing(ClientProgressionTree.Step::orientation))
            .forEach(step -> {
                Node node = new Node(step);
                node.parent = byKey.get((step.era() - 1) + "|" + step.parent());
                if (node.parent != null) node.parent.children.add(node);
                node.titled = node.parent == null || !step.parent().equals(step.orientation());
                node.h = height(node);
                node.x = ERA_START_X + step.era() * (STEP_W + COL_GAP);
                byKey.put(step.era() + "|" + step.orientation(), node);
                nodes.add(node);
                step.buildings().forEach(b -> treeIds.add(b.id()));
                if (step.townHall() != null) treeIds.add(step.townHall().id());
                eraCount = Math.max(eraCount, step.era() + 1);
            });
        // The starting steps are not counted: they spread over the lanes of their branches
        int laneH = nodes.stream().filter(n -> n.parent != null).mapToInt(n -> n.h).max().orElse(0);
        int y = 0;
        for (Node node : nodes) {
            if (node.parent != null) continue;
            if (y > 0) y += ROOT_GAP;
            y = place(node, y, laneH);
        }
        for (Node node : nodes) node.y = node.centerY - node.h / 2;
        contentW = Math.max(0, ERA_START_X + eraCount * (STEP_W + COL_GAP) - COL_GAP);
        contentH = Math.max(0, y - LANE_GAP);
    }

    private static int height(Node node) {
        int rows = Math.max(1, (node.shown.size() + PER_ROW - 1) / PER_ROW);
        return 2 * PAD + (node.titled ? TITLE_H : 0) + rows * FRAME;
    }

    // Each end of branch takes a lane, a step is centered on the steps following it. Returns the next free y.
    private int place(Node node, int y, int laneH) {
        if (node.children.isEmpty()) {
            int space = Math.max(laneH, node.h);
            node.centerY = y + space / 2;
            return y + space + LANE_GAP;
        }
        int start = y;
        int sum = 0;
        for (Node child : node.children) {
            y = place(child, y, laneH);
            sum += child.centerY;
        }
        node.centerY = sum / node.children.size();
        // A step taller than its branches pushes them apart so it does not overlap its neighbors
        int overflow = node.h - (y - LANE_GAP - start);
        if (overflow > 0) {
            shift(node, overflow / 2);
            y += overflow;
        }
        return y;
    }

    private static void shift(Node node, int dy) {
        node.centerY += dy;
        node.children.forEach(child -> shift(child, dy));
    }

    // Only the content of the boxes changes: their centers and the links stay in place
    private void toggleSignatureOnly() {
        signatureOnly = !signatureOnly;
        for (Node node : nodes) {
            node.shown = signatureOnly
                ? node.step.buildings().stream().filter(ClientProgressionTree.Building::signature).toList()
                : node.step.buildings();
            node.h = height(node);
            node.y = node.centerY - node.h / 2;
        }
    }

    // Path of a village founded with a banner: up to the last step of its orientation holding a banner building,
    // and at least the first step of that orientation. Otherwise: up to the current era.
    public void update(CompoundTag progression, CompoundTag playerProgress, int era) {
        String orientation = progression.getCompound("Medal").getString("CurrentOrientation");
        boolean banner = progression.contains("BannerIds");
        Set<String> bannerIds = readIds(progression, "BannerIds");
        replace(builtIds, readIds(progression, "BuiltIds"));
        replace(discoveredIds, readIds(playerProgress, "Discovered"));
        replace(masteredIds, readIds(playerProgress, "Mastered"));
        points = (int) (treeIds.stream().filter(discoveredIds::contains).count()
            + treeIds.stream().filter(masteredIds::contains).count());

        current = null;
        for (Node node : nodes) {
            if (!node.step.orientation().equals(orientation)) continue;
            boolean reached = banner
                ? current == null || node.step.buildings().stream().anyMatch(b -> bannerIds.contains(b.id()))
                : node.step.era() <= era;
            if (reached) current = node;
        }
        path.clear();
        pathIds.clear();
        for (Node node = current; node != null; node = node.parent) {
            path.add(node);
            node.step.buildings().forEach(b -> pathIds.add(b.id()));
        }
    }

    private static Set<String> readIds(CompoundTag tag, String key) {
        Set<String> ids = new HashSet<>();
        tag.getList(key, Tag.TAG_STRING).forEach(t -> ids.add(t.getAsString()));
        return ids;
    }

    private static void replace(Set<String> target, Set<String> ids) {
        target.clear();
        target.addAll(ids);
    }

    // A building of the path is not lit again elsewhere
    private boolean isGold(Node node, String id) {
        return builtIds.contains(id) && (path.contains(node) || !pathIds.contains(id));
    }

    private static int frameX(Node node, int index) {
        int inRow = Math.min(PER_ROW, node.shown.size() - index / PER_ROW * PER_ROW);
        return node.x + (STEP_W - inRow * FRAME) / 2 + index % PER_ROW * FRAME;
    }

    private static int frameY(Node node, int index) {
        return node.y + PAD + (node.titled ? TITLE_H : 0) + index / PER_ROW * FRAME;
    }

    private static int guiScale() {
        return Math.max(1, (int) Minecraft.getInstance().getWindow().getGuiScale());
    }

    // Zoom range: from 2 pixels per texture pixel to one step under the interface scale
    private static int maxZoomStep() { return Math.max(1, guiScale() - 1); }
    private static int minZoomStep() { return Math.min(2, maxZoomStep()); }

    // -------------------------------------------------------------------------
    // Rendering
    // -------------------------------------------------------------------------

    public void render(GuiGraphics g, int screenW, int screenH, int mouseX, int mouseY) {
        Font font = Minecraft.getInstance().font;
        winW = Math.min(WINDOW_MAX_W, screenW - 2 * SCREEN_MARGIN);
        winH = Math.min(WINDOW_MAX_H, screenH - 2 * SCREEN_MARGIN);
        winX = (screenW - winW) / 2;
        winY = (screenH - winH) / 2 - WINDOW_RAISE;
        int left = winX + INSIDE_X;
        int top = winY + INSIDE_Y;
        int right = winX + winW - INSIDE_X;
        int bottom = winY + winH - INSIDE_X;
        int treeTop = top + HEADER_H;
        int viewW = right - left;
        int viewH = bottom - treeTop;
        viewLeft = left;
        viewTop = treeTop;

        // Opens at the closest zoom step
        if (!placed) zoomStep = maxZoomStep();
        zoomStep = Mth.clamp(zoomStep, minZoomStep(), maxZoomStep());
        float zoom = (float) zoomStep / guiScale();
        if (!placed) {
            if (current != null) {
                scrollX = viewW / 2.0 - (current.x + STEP_W / 2.0) * zoom;
                scrollY = viewH / 2.0 - current.centerY * zoom;
            }
            placed = true;
        }
        scrollX = clamp(scrollX, viewW, contentW * zoom);
        scrollY = clamp(scrollY, viewH, contentH * zoom);
        int ox = left + (int) Math.floor(scrollX);
        int oy = treeTop + (int) Math.floor(scrollY);

        g.fill(0, 0, screenW, screenH, COL_VEIL);

        g.enableScissor(left, top, right, bottom);
        for (int tx = left + Math.floorMod(ox - left, 16) - 16; tx < right; tx += 16) {
            for (int ty = top + Math.floorMod(oy - top, 16) - 16; ty < bottom; ty += 16) {
                g.blit(STONE_TEX, tx, ty, 0f, 0f, 16, 16, 16, 16);
            }
        }
        g.pose().pushPose();
        g.pose().translate(ox, oy, 0);
        g.pose().scale(zoom, zoom, 1f);
        drawLinks(g);
        for (Node node : nodes) drawNode(g, font, node);
        g.pose().popPose();

        g.pose().pushPose();
        g.pose().translate(0, 0, Z_ABOVE_ITEMS);
        g.fill(left, top, right, treeTop, COL_HEADER);
        for (int era = 0; era < eraCount; era++) {
            // The first era spans the Town Hall column and its own
            float center = era == 0
                ? (ERA_START_X + STEP_W) / 2f
                : ERA_START_X + era * (STEP_W + COL_GAP) + STEP_W / 2f;
            g.drawCenteredString(font, Component.translatable("onceuponatown.progression.era", era),
                ox + Math.round(center * zoom), top + 3, COL_WHITE);
        }
        g.disableScissor();
        RenderSystem.enableBlend();
        g.blitNineSliced(WINDOW_TEX, winX, winY, winW, winH, 14, 23, 14, 14, 252, 140, 0, 0);
        g.drawString(font, Component.translatable("onceuponatown.progression.title"),
            winX + 8, winY + 6, COL_WINDOW_TITLE, false);
        int titleSpace = 8 + font.width(Component.translatable("onceuponatown.progression.title")) + GAUGE_GAP;
        gaugeW = Math.min(GAUGE_MAX_W, winW - 2 * titleSpace);
        gaugeX = winX + (winW - gaugeW) / 2;
        drawGauge(g);
        RenderSystem.enableBlend();
        g.blit(ICONS_TEX, filterX(), filterY(), FILTER_U, FILTER_V, FILTER_SIZE, FILTER_SIZE, 128, 128);
        if (signatureOnly) {
            g.fill(filterX(), filterY(), filterX() + FILTER_SIZE, filterY() + FILTER_SIZE, COL_TOGGLE_ON);
        }
        g.pose().popPose();

        g.drawCenteredString(font, Component.translatable("onceuponatown.progression.close"),
            screenW / 2, winY + winH + 8, COL_HINT);

        if (overFilter(mouseX, mouseY)) {
            g.renderTooltip(font, Component.translatable("onceuponatown.progression.signature_only"),
                mouseX, mouseY);
        } else if (overGauge(mouseX, mouseY)) {
            // Rounded down: 100% only once everything is done
            int percent = treeIds.isEmpty() ? 0 : points * 100 / (2 * treeIds.size());
            g.renderTooltip(font, Component.translatable("onceuponatown.progression.total", percent),
                mouseX, mouseY);
        } else if (mouseX >= left && mouseX < right && mouseY >= treeTop && mouseY < bottom) {
            renderTooltip(g, font, (mouseX - ox) / zoom, (mouseY - oy) / zoom, mouseX, mouseY);
        }
    }

    private void drawGauge(GuiGraphics g) {
        int y = winY + GAUGE_TOP;
        RenderSystem.enableBlend();
        blitGauge(g, y, gaugeW, 223f);
        int fillW = treeIds.isEmpty() ? 0 : gaugeW * points / (2 * treeIds.size());
        if (fillW <= 0) return;
        // A partial fill is the full gauge cut at its progress
        g.enableScissor(gaugeX, y, gaugeX + fillW, y + GAUGE_H);
        blitGauge(g, y, gaugeW, 228f);
        g.disableScissor();
    }

    // Both ends of the texture are copied, its uniform middle is stretched to the wanted width
    private void blitGauge(GuiGraphics g, int y, int width, float v) {
        g.blit(GAUGE_TEX, gaugeX, y, GAUGE_CAP_W, GAUGE_H, 1f, v, GAUGE_CAP_W, GAUGE_H, 256, 256);
        g.blit(GAUGE_TEX, gaugeX + GAUGE_CAP_W, y, width - 2 * GAUGE_CAP_W, GAUGE_H,
            1f + GAUGE_CAP_W, v, GAUGE_TEX_W - 2 * GAUGE_CAP_W, GAUGE_H, 256, 256);
        g.blit(GAUGE_TEX, gaugeX + width - GAUGE_CAP_W, y, GAUGE_CAP_W, GAUGE_H,
            1f + GAUGE_TEX_W - GAUGE_CAP_W, v, GAUGE_CAP_W, GAUGE_H, 256, 256);
    }

    private boolean overGauge(double mouseX, double mouseY) {
        return mouseX >= gaugeX && mouseX < gaugeX + gaugeW
            && mouseY >= winY + GAUGE_TOP && mouseY < winY + GAUGE_TOP + GAUGE_H;
    }

    // Centers a tree smaller than the view, otherwise keeps the view on the tree
    private static double clamp(double scroll, int view, double content) {
        if (content + 2 * MARGIN <= view) return (view - content) / 2.0;
        return Math.max(view - content - MARGIN, Math.min(MARGIN, scroll));
    }

    // Same links as the vanilla advancements: black outlines first, the gold path over the white links
    private void drawLinks(GuiGraphics g) {
        for (boolean taken : new boolean[]{ false, true }) {
            for (int grow = 1; grow >= 0; grow--) {
                int color = grow == 1 ? COL_OUTLINE : taken ? COL_GOLD : COL_WHITE;
                for (Node node : nodes) {
                    if (path.contains(node) != taken) continue;
                    if (node.parent == null) {
                        if (node.step.townHall() != null) {
                            segment(g, TOWN_W, node.centerY, node.x, node.centerY, color, grow);
                        }
                        continue;
                    }
                    int fromX = node.parent.x + STEP_W;
                    int fromY = node.parent.centerY;
                    int midX = fromX + COL_GAP / 2;
                    segment(g, fromX, fromY, midX, fromY, color, grow);
                    segment(g, midX, fromY, midX, node.centerY, color, grow);
                    segment(g, midX, node.centerY, node.x, node.centerY, color, grow);
                }
            }
        }
    }

    private static void segment(GuiGraphics g, int x1, int y1, int x2, int y2, int color, int grow) {
        g.fill(Math.min(x1, x2) - grow, Math.min(y1, y2) - grow,
            Math.max(x1, x2) + 1 + grow, Math.max(y1, y2) + 1 + grow, color);
    }

    private void drawNode(GuiGraphics g, Font font, Node node) {
        RenderSystem.enableBlend();
        g.blitNineSliced(WIDGETS_TEX, node.x, node.y, STEP_W, node.h, 5, 200, 26, 0, 52);
        if (node.titled) {
            Component name = DisplayNames.orientation(node.step.orientation(), node.step.label());
            g.drawCenteredString(font, name, node.x + STEP_W / 2, node.y + PAD + 1, COL_WHITE);
        }
        for (int i = 0; i < node.shown.size(); i++) {
            ClientProgressionTree.Building building = node.shown.get(i);
            drawBuilding(g, building, frameX(node, i), frameY(node, i), isGold(node, building.id()));
        }
        ClientProgressionTree.Building townHall = node.step.townHall();
        if (townHall != null) {
            RenderSystem.enableBlend();
            g.blitNineSliced(WIDGETS_TEX, 0, townHallY(node), TOWN_W, TOWN_W, 5, 200, 26, 0, 52);
            drawBuilding(g, townHall, PAD, townHallY(node) + PAD, isGold(node, townHall.id()));
        }
    }

    private static int townHallY(Node node) {
        return node.centerY - TOWN_W / 2;
    }

    // White or gold frame. The icon is black while never discovered and glints once mastered.
    private void drawBuilding(GuiGraphics g, ClientProgressionTree.Building building, int x, int y, boolean gold) {
        RenderSystem.enableBlend();
        g.blit(WIDGETS_TEX, x, y, 0, gold ? FRAME_GOLD_V : FRAME_WHITE_V, FRAME, FRAME);
        ItemStack icon = new ItemStack(BuiltInRegistries.ITEM.get(new ResourceLocation(building.iconItem())));
        if (!discoveredIds.contains(building.id())) {
            g.setColor(0f, 0f, 0f, 1f);
            g.renderFakeItem(icon, x + 5, y + 5);
            g.setColor(1f, 1f, 1f, 1f);
        } else if (masteredIds.contains(building.id())) {
            drawGlintingIcon(g, icon, x + 5, y + 5);
        } else {
            g.renderFakeItem(icon, x + 5, y + 5);
        }
    }

    // Entity rendered items (beds, chests, banners) ignore the enchantment: their glint is added to every layer
    // they draw, with the same steps as GuiGraphics.renderItem. Their stack must stay unenchanted.
    private static void drawGlintingIcon(GuiGraphics g, ItemStack icon, int x, int y) {
        ItemRenderer renderer = Minecraft.getInstance().getItemRenderer();
        BakedModel model = renderer.getModel(icon, null, null, 0);
        if (!model.isCustomRenderer()) {
            icon.enchant(Enchantments.UNBREAKING, 1);   // only makes the icon glint
            g.renderFakeItem(icon, x, y);
            return;
        }
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        MultiBufferSource glinting = type -> VertexMultiConsumer.create(
            buffers.getBuffer(RenderType.entityGlintDirect()), buffers.getBuffer(type));
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(x + 8, y + 8, 150);
        pose.mulPoseMatrix(new Matrix4f().scaling(1f, -1f, 1f));
        pose.scale(16f, 16f, 16f);
        if (!model.usesBlockLight()) Lighting.setupForFlatItems();
        renderer.render(icon, ItemDisplayContext.GUI, false, pose, glinting, LightTexture.FULL_BRIGHT,
            OverlayTexture.NO_OVERLAY, model);
        g.flush();
        if (!model.usesBlockLight()) Lighting.setupFor3DItems();
        pose.popPose();
    }

    // treeX, treeY: the mouse in the unzoomed coordinates of the tree
    private void renderTooltip(GuiGraphics g, Font font, float treeX, float treeY, int mouseX, int mouseY) {
        ClientProgressionTree.Building hovered = buildingAt(treeX, treeY);
        if (hovered != null && discoveredIds.contains(hovered.id())) {
            g.renderTooltip(font, DisplayNames.building(hovered.id()), mouseX, mouseY);
        }
    }

    private ClientProgressionTree.Building buildingAt(float treeX, float treeY) {
        for (Node node : nodes) {
            if (node.step.townHall() != null && overFrame(treeX, treeY, PAD, townHallY(node) + PAD)) {
                return node.step.townHall();
            }
            for (int i = 0; i < node.shown.size(); i++) {
                if (overFrame(treeX, treeY, frameX(node, i), frameY(node, i))) return node.shown.get(i);
            }
        }
        return null;
    }

    private static boolean overFrame(float treeX, float treeY, int x, int y) {
        return treeX >= x && treeX < x + FRAME && treeY >= y && treeY < y + FRAME;
    }

    // -------------------------------------------------------------------------
    // Input
    // -------------------------------------------------------------------------

    private int filterX() { return winX + winW - INSIDE_X - FILTER_SIZE; }
    private int filterY() { return winY + FILTER_TOP; }

    private boolean overFilter(double mouseX, double mouseY) {
        return mouseX >= filterX() && mouseX < filterX() + FILTER_SIZE
            && mouseY >= filterY() && mouseY < filterY() + FILTER_SIZE;
    }

    public void mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return;
        if (overFilter(mouseX, mouseY)) {
            toggleSignatureOnly();
            return;
        }
        dragging = mouseX >= winX && mouseX < winX + winW && mouseY >= winY && mouseY < winY + winH;
    }

    public void mouseDragged(double dragX, double dragY) {
        if (!dragging) return;
        scrollX += dragX;
        scrollY += dragY;
    }

    public void mouseReleased() {
        dragging = false;
    }

    // One zoom step per notch, keeping the point under the cursor in place
    public void mouseScrolled(double mouseX, double mouseY, double delta) {
        if (delta == 0) return;
        int next = Mth.clamp(zoomStep + (delta > 0 ? 1 : -1), minZoomStep(), maxZoomStep());
        double ratio = (double) next / zoomStep;
        double anchorX = mouseX - viewLeft;
        double anchorY = mouseY - viewTop;
        scrollX = anchorX - (anchorX - scrollX) * ratio;
        scrollY = anchorY - (anchorY - scrollY) * ratio;
        zoomStep = next;
    }
}

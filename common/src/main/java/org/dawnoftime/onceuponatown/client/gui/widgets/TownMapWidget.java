package org.dawnoftime.onceuponatown.client.gui.widgets;

import org.dawnoftime.onceuponatown.DisplayNames;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import org.dawnoftime.onceuponatown.client.renderer.PingRenderer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import org.dawnoftime.onceuponatown.town.MapCategory;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

public class TownMapWidget extends AbstractWidget {
    private static final int BUILDING_COLOR = 0xFFB78F5D;
    private static final int ROAD_COLOR     = 0xFF7A5F3D;

    private static final ResourceLocation ICONS_TEXTURE =
        new ResourceLocation("onceuponatown", "textures/gui/icons.png");
    // Largest size of a building icon on the map, in GUI pixels
    private static final int ICON_MAX_SIZE = 12;

    // Construction barrier sprite in widget_map.png: a post, a yellow band, a post, a black band, a post
    private static final int BARRIER_U = 189;
    private static final int BARRIER_V = 4;
    private static final int BARRIER_H = 5;
    // Width of a band between two posts in the sprite, and distance from a post to the next one
    private static final int BARRIER_BAND_W = 5;
    private static final int BARRIER_STEP = BARRIER_BAND_W + 1;
    private static final int TWO_BANDS_MIN_WIDTH = 13;
    private static final int THREE_BANDS_MIN_WIDTH = 30;
    // Above the building icons, below the repair button and the tooltips
    private static final int BARRIER_Z = 150;

    // Space between the widget bounds and the visible map: larger at the top, one pixel on the other sides
    private static final int MAP_TOP_MARGIN = 6;
    private static final int MAP_MARGIN = 1;
    private int xDrag;
    private int yDrag;
    private int mapZoom = 1;
    // Extra zoom-out step below zoom 1: one pixel covers one block.
    private boolean zoomedOut = false;

    private static final int PAN_THRESHOLD = 3;
    private boolean pressActive = false;
    private boolean panning = false;
    private int pressButton = 0;
    private double pressX, pressY;
    private double panRemX, panRemY;

    private int mapWindowLeftBound;
    private int mapWindowRightBound;
    private int mapWindowTopBound;
    private int mapWindowBottomBound;
    private BiConsumer<Long, String> onBuildingClicked = null;
    private Consumer<Long> onBuildingRightClicked = null;
    private boolean repairMode = false;
    private Consumer<Long> onBuildingRepairClicked = pos -> {};
    private boolean demolishMode = false;
    private Consumer<Long> onBuildingDemolishClicked = pos -> {};
    private final List<MapElement> mapElements = new ArrayList<>();
    private int mapInitialWidth;
    private int mapInitialHeight;

    public TownMapWidget(int x, int y, int width, int height, CompoundTag mapData) {
        super(x, y, width, height, Component.empty());
        setupMap(mapData);
    }

    public void updateMapData(CompoundTag mapData) {
        mapElements.clear();
        setupMap(mapData);
    }

    public void setOnBuildingClicked(BiConsumer<Long, String> callback) {
        this.onBuildingClicked = callback;
    }

    public void setOnBuildingRightClicked(Consumer<Long> callback) {
        this.onBuildingRightClicked = callback;
    }

    public void setOnBuildingRepairClicked(Consumer<Long> callback) {
        this.onBuildingRepairClicked = callback;
    }

    public void setOnBuildingDemolishClicked(Consumer<Long> callback) {
        this.onBuildingDemolishClicked = callback;
    }

    public void reposition(int newX, int newY, int newW, int newH) {
        setX(newX);
        setY(newY);
        this.width = newW;
        this.height = newH;
        mapWindowLeftBound   = newX + MAP_MARGIN;
        mapWindowTopBound    = newY + MAP_TOP_MARGIN;
        mapWindowRightBound  = newX + newW - MAP_MARGIN;
        mapWindowBottomBound = newY + newH - MAP_MARGIN;
    }

    private void setupMap(CompoundTag mapData) {
        mapElements.clear();
        BlockPos nwCorner = NbtUtils.readBlockPos(mapData.getCompound("NWCorner"));
        BlockPos seCorner = NbtUtils.readBlockPos(mapData.getCompound("SECorner"));
        Iterator<Tag> it = mapData.getList("Elements", 10).iterator();
        List<RoadThinner.Road> roads = new ArrayList<>();
        while (it.hasNext()) {
            Tag next = it.next();
            if (!(next instanceof CompoundTag tag)) continue;
            switch (tag.getByte("Category")) {
                case MapCategory.ROAD               -> mapElements.add(createRoadMapElement(tag, nwCorner, roads));
                case MapCategory.BUILDING           -> mapElements.add(createBuildingMapElement(tag, nwCorner));
                case MapCategory.UNDER_CONSTRUCTION -> mapElements.add(createUnderConstructionMapElement(tag, nwCorner));
            }
        }
        RoadThinner.thin(roads);
        mapInitialWidth = seCorner.getX() - nwCorner.getX();
        mapInitialHeight = seCorner.getZ() - nwCorner.getZ();
        mapWindowLeftBound   = getX() + MAP_MARGIN;
        mapWindowTopBound    = getY() + MAP_TOP_MARGIN;
        mapWindowRightBound  = getX() + width - MAP_MARGIN;
        mapWindowBottomBound = getY() + height - MAP_MARGIN;
        mapZoom = 1;
        zoomedOut = false;
        xDrag = 0;
        yDrag = 0;
    }

    private MapElement createRoadMapElement(CompoundTag tag, BlockPos nwCorner, List<RoadThinner.Road> roads) {
        String buildType = tag.getString("BuildType");
        Component name = DisplayNames.building(buildType);

        BlockPos originPos = NbtUtils.readBlockPos(tag.getCompound("OriginPos"));
        int sizeX = tag.getInt("SizeX");
        int sizeZ = tag.getInt("SizeZ");
        int minX = originPos.getX() - nwCorner.getX();
        int minZ = originPos.getZ() - nwCorner.getZ();

        List<int[]> roadRuns = null;
        if (tag.contains("Footprint")) {
            List<String> footprint = new ArrayList<>();
            for (Tag t : tag.getList("Footprint", Tag.TAG_STRING)) {
                footprint.add(t.getAsString());
            }
            roadRuns = new ArrayList<>();
            roads.add(new RoadThinner.Road(footprint, minX, minZ, roadRuns));
        }

        return new MapElement(MapCategory.ROAD, "", List.of(name), Optional.empty(),
            roadRuns, minX, minX + sizeX, minZ, minZ + sizeZ, 0L, 0L, false, ItemStack.EMPTY, false);
    }

    private MapElement createUnderConstructionMapElement(CompoundTag tag, BlockPos nwCorner) {
        String buildType = tag.getString("BuildType");
        BlockPos originPos = NbtUtils.readBlockPos(tag.getCompound("OriginPos"));
        int sizeX = tag.getInt("SizeX");
        int sizeZ = tag.getInt("SizeZ");
        int minX = originPos.getX() - nwCorner.getX();
        int minZ = originPos.getZ() - nwCorner.getZ();
        List<Component> desc = List.of(
            DisplayNames.building(buildType),
            Component.translatable("onceuponatown.tooltip.under_construction")
                .withStyle(net.minecraft.ChatFormatting.YELLOW)
        );
        return new MapElement(MapCategory.UNDER_CONSTRUCTION, "", desc, Optional.empty(),
            null, minX, minX + sizeX, minZ, minZ + sizeZ, tag.getLong("WorldPos"), 0L, false, readIcon(tag),
            tag.getBoolean("Demolishable"));
    }

    // Empty when the element has no icon
    private ItemStack readIcon(CompoundTag tag) {
        ResourceLocation id = ResourceLocation.tryParse(tag.getString("IconItem"));
        return id == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(id));
    }

    private MapElement createBuildingMapElement(CompoundTag tag, BlockPos nwCorner) {
        String buildType = tag.getString("BuildType");
        Component name = DisplayNames.building(buildType);

        BlockPos originPos = NbtUtils.readBlockPos(tag.getCompound("OriginPos"));
        int sizeX = tag.getInt("SizeX");
        int sizeZ = tag.getInt("SizeZ");

        long worldPosLong = tag.getLong("WorldPos");
        boolean isUpgrading = tag.getBoolean("IsUpgrading");
        int minX = originPos.getX() - nwCorner.getX();
        int minZ = originPos.getZ() - nwCorner.getZ();
        BlockPos centerPos = new BlockPos(originPos.getX() + sizeX / 2, originPos.getY(), originPos.getZ() + sizeZ / 2);
        List<Component> desc = new ArrayList<>(List.of(name));
        if (isUpgrading) {
            desc.add(Component.translatable("onceuponatown.tooltip.under_upgrade")
                .withStyle(ChatFormatting.YELLOW));
        }
        desc.add(Component.translatable("onceuponatown.tooltip.map.details").withStyle(ChatFormatting.DARK_GRAY));
        desc.add(Component.translatable("onceuponatown.tooltip.map.upgrade").withStyle(ChatFormatting.DARK_GRAY));
        desc.add(Component.translatable("onceuponatown.tooltip.summary.locate").withStyle(ChatFormatting.DARK_GRAY));
        return new MapElement(MapCategory.BUILDING, buildType, desc, Optional.empty(),
            null, minX, minX + sizeX, minZ, minZ + sizeZ, worldPosLong, centerPos.asLong(), isUpgrading, readIcon(tag),
            tag.getBoolean("Demolishable"));
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        MapElement hovered = null;
        // Pass 1: roads (drawn first so buildings always paint on top)
        for (MapElement mapElement : mapElements) {
            if (mapElement.category != MapCategory.ROAD) continue;
            int buildWidth  = mapElement.maxX - mapElement.minX;
            int buildHeight = mapElement.maxZ - mapElement.minZ;
            int originX = scaledMapX() + scale(mapElement.minX);
            int originZ = scaledMapY() + scale(mapElement.minZ);
            int buildMinX = originX;
            int buildMaxX = scaledMapX() + scale(mapElement.maxX);
            int buildMinZ = originZ;
            int buildMaxZ = scaledMapY() + scale(mapElement.maxZ);
            boolean outside = buildMinX > mapWindowRightBound || buildMaxX < mapWindowLeftBound
                || buildMinZ > mapWindowBottomBound || buildMaxZ < mapWindowTopBound;
            if (outside) continue;
            int clampedMinX = Math.max(mapWindowLeftBound,   buildMinX);
            int clampedMaxX = Math.min(mapWindowRightBound,  buildMaxX);
            int clampedMinZ = Math.max(mapWindowTopBound,    buildMinZ);
            int clampedMaxZ = Math.min(mapWindowBottomBound, buildMaxZ);
            boolean mouseOver = mouseX >= clampedMinX && mouseX < clampedMaxX
                && mouseY >= clampedMinZ && mouseY < clampedMaxZ;
            if (mapElement.roadRuns != null) {
                renderRoad(graphics, mapElement.roadRuns, mouseOver);
            } else {
                fillElement(graphics, clampedMinX, clampedMinZ, clampedMaxX, clampedMaxZ, ROAD_COLOR, mouseOver);
            }
            if (mouseOver) hovered = mapElement;
        }

        // Pass 2: buildings and under-construction (always on top of roads)
        for (MapElement mapElement : mapElements) {
            if (mapElement.category == MapCategory.ROAD) continue;
            int buildWidth  = mapElement.maxX - mapElement.minX;
            int buildHeight = mapElement.maxZ - mapElement.minZ;
            int originX = scaledMapX() + scale(mapElement.minX);
            int originZ = scaledMapY() + scale(mapElement.minZ);
            int buildMinX = originX;
            int buildMaxX = scaledMapX() + scale(mapElement.maxX);
            int buildMinZ = originZ;
            int buildMaxZ = scaledMapY() + scale(mapElement.maxZ);
            boolean outside = buildMinX > mapWindowRightBound || buildMaxX < mapWindowLeftBound
                || buildMinZ > mapWindowBottomBound || buildMaxZ < mapWindowTopBound;
            if (!outside) {
                int clampedMinX = Math.max(mapWindowLeftBound,   buildMinX);
                int clampedMaxX = Math.min(mapWindowRightBound,  buildMaxX);
                int clampedMinZ = Math.max(mapWindowTopBound,    buildMinZ);
                int clampedMaxZ = Math.min(mapWindowBottomBound, buildMaxZ);
                boolean mouseOver = mouseX >= clampedMinX && mouseX < clampedMaxX
                    && mouseY >= clampedMinZ && mouseY < clampedMaxZ;
                fillElement(graphics, clampedMinX, clampedMinZ, clampedMaxX, clampedMaxZ, BUILDING_COLOR, mouseOver);
                if (mouseOver) hovered = mapElement;
            }
        }

        // Pass 3: icons then barriers, over every rectangle
        renderIcons(graphics);
        renderBarriers(graphics);

        if (hovered != null) {
            graphics.renderTooltip(Minecraft.getInstance().font,
                hovered.description, hovered.productionTooltip, mouseX, mouseY);
        }
    }

    // Icons keep their 16x16 pixels: each of them covers a whole number of screen pixels, so the drawn size
    // depends on the GUI scale and stays at ICON_MAX_SIZE or below. An icon may overflow a small building.
    private void renderIcons(GuiGraphics graphics) {
        int guiScale = (int) Minecraft.getInstance().getWindow().getGuiScale();
        int screenPixels = Math.max(1, ICON_MAX_SIZE * guiScale / 16);
        float size = Math.min(ICON_MAX_SIZE, screenPixels * 16f / guiScale);
        graphics.enableScissor(mapWindowLeftBound, mapWindowTopBound, mapWindowRightBound, mapWindowBottomBound);
        for (MapElement mapElement : mapElements) {
            if (mapElement.icon.isEmpty()) continue;
            float centerX = scaledMapX() + (scale(mapElement.minX) + scale(mapElement.maxX)) / 2f;
            float centerZ = scaledMapY() + (scale(mapElement.minZ) + scale(mapElement.maxZ)) / 2f;
            // Aligned on the screen pixels, not on the GUI pixels
            float iconX = Math.round((centerX - size / 2) * guiScale) / (float) guiScale;
            float iconY = Math.round((centerZ - size / 2) * guiScale) / (float) guiScale;
            if (iconX + size <= mapWindowLeftBound || iconX >= mapWindowRightBound
                    || iconY + size <= mapWindowTopBound || iconY >= mapWindowBottomBound) continue;
            graphics.pose().pushPose();
            graphics.pose().translate(iconX, iconY, 0);
            graphics.pose().scale(size / 16, size / 16, size / 16);
            graphics.renderFakeItem(mapElement.icon, 0, 0);
            graphics.pose().popPose();
        }
        graphics.disableScissor();
    }

    // Construction barriers along the top and bottom edges of the buildings being built, upgraded or repaired
    private void renderBarriers(GuiGraphics graphics) {
        graphics.enableScissor(mapWindowLeftBound, mapWindowTopBound, mapWindowRightBound, mapWindowBottomBound);
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, BARRIER_Z);
        RenderSystem.enableBlend();
        for (MapElement mapElement : mapElements) {
            if (mapElement.category != MapCategory.UNDER_CONSTRUCTION && !mapElement.isUpgrading) continue;
            int minX = scaledMapX() + scale(mapElement.minX);
            int maxX = scaledMapX() + scale(mapElement.maxX);
            drawBarrier(graphics, minX, maxX, scaledMapY() + scale(mapElement.minZ));
            drawBarrier(graphics, minX, maxX, scaledMapY() + scale(mapElement.maxZ) - BARRIER_H);
        }
        graphics.pose().popPose();
        graphics.disableScissor();
    }

    // A post at both ends and between the bands, which are yellow and black in turn. To fill the width, only
    // the flat middle column of a band is repeated, so the posts and the curves keep their shape.
    private void drawBarrier(GuiGraphics graphics, int minX, int maxX, int y) {
        int width = maxX - minX;
        int bands = width >= THREE_BANDS_MIN_WIDTH ? 3 : width >= TWO_BANDS_MIN_WIDTH ? 2 : 1;
        int bandsWidth = width - (bands + 1);
        int x = minX;
        for (int i = 0; i <= bands; i++) {
            // The color knotted on a post alternates like the bands
            blitBarrier(graphics, x++, y, 1, (i % 2) * BARRIER_STEP, 1);
            if (i == bands) break;
            int bandWidth = bandsWidth * (i + 1) / bands - bandsWidth * i / bands;
            int bandU = 1 + (i % 2) * BARRIER_STEP;
            // Both ends are cut when the band is narrower than in the sprite
            int left = Math.min(2, bandWidth / 2);
            int right = Math.min(2, bandWidth - left);
            blitBarrier(graphics, x, y, left, bandU, left);
            blitBarrier(graphics, x + left, y, bandWidth - left - right, bandU + 2, 1);
            blitBarrier(graphics, x + bandWidth - right, y, right, bandU + BARRIER_BAND_W - right, right);
            x += bandWidth;
        }
    }

    // Draws columns of the barrier sprite, stretched to the given width
    private void blitBarrier(GuiGraphics graphics, int x, int y, int width, int spriteX, int spriteWidth) {
        if (width <= 0) return;
        graphics.blit(MapDraggableWidget.BACKGROUND_TEX, x, y, width, BARRIER_H, BARRIER_U + spriteX, BARRIER_V,
            spriteWidth, BARRIER_H, MapDraggableWidget.TEX_SIZE, MapDraggableWidget.TEX_SIZE);
    }

    private void fillElement(GuiGraphics graphics, int minX, int minZ, int maxX, int maxZ,
                             int color, boolean mouseOver) {
        graphics.fill(minX, minZ, maxX, maxZ, color);
        if (mouseOver) graphics.fill(minX, minZ, maxX, maxZ, DraggableWidget.HOVER_COLOR);
    }

    private void renderRoad(GuiGraphics graphics, List<int[]> runs, boolean mouseOver) {
        for (int[] run : runs) {
            int cx1 = scaledMapX() + scaleHalf(run[0]);
            int cx2 = Math.max(cx1 + 1, scaledMapX() + scaleHalf(run[0] + run[2]));
            int cz1 = scaledMapY() + scaleHalf(run[1]);
            int cz2 = Math.max(cz1 + 1, scaledMapY() + scaleHalf(run[1] + 1));
            boolean runOutside = cx1 > mapWindowRightBound || cx2 < mapWindowLeftBound
                || cz1 > mapWindowBottomBound || cz2 < mapWindowTopBound;
            if (runOutside) continue;
            cx1 = Math.max(mapWindowLeftBound,   cx1);
            cx2 = Math.min(mapWindowRightBound,  cx2);
            cz1 = Math.max(mapWindowTopBound,    cz1);
            cz2 = Math.min(mapWindowBottomBound, cz2);
            fillElement(graphics, cx1, cz1, cx2, cz2, ROAD_COLOR, mouseOver);
        }
    }

    // Converts a distance in blocks to pixels at the current zoom: two pixels per block at zoom 1.
    private int scale(int blocks) {
        return zoomedOut ? blocks : blocks * mapZoom * 2;
    }

    // Same conversion for a distance in half blocks, used by the thinned roads.
    private int scaleHalf(int halfBlocks) {
        return zoomedOut ? Math.floorDiv(halfBlocks, 2) : halfBlocks * mapZoom;
    }

    private int scaledMapX() {
        return mapWindowLeftBound
            + ((mapWindowRightBound - mapWindowLeftBound - scale(mapInitialWidth)) / 2)
            + xDrag;
    }

    private int scaledMapY() {
        return mapWindowTopBound
            + ((mapWindowBottomBound - mapWindowTopBound - scale(mapInitialHeight)) / 2)
            + yDrag;
    }

    private MapElement getBuildingAt(int mx, int my, boolean withSites) {
        for (MapElement el : mapElements) {
            boolean targeted = el.category() == MapCategory.BUILDING
                || (withSites && el.category() == MapCategory.UNDER_CONSTRUCTION);
            if (!targeted || el.worldPosLong() == 0L) continue;
            int originX = scaledMapX() + scale(el.minX());
            int originZ = scaledMapY() + scale(el.minZ());
            int minX = Math.max(mapWindowLeftBound,  originX);
            int maxX = Math.min(mapWindowRightBound, scaledMapX() + scale(el.maxX()));
            int minZ = Math.max(mapWindowTopBound,   originZ);
            int maxZ = Math.min(mapWindowBottomBound, scaledMapY() + scale(el.maxZ()));
            if (minX >= maxX || minZ >= maxZ) continue;
            if (mx >= minX && mx < maxX && my >= minZ && my < maxZ) return el;
        }
        return null;
    }

    public boolean isRepairMode() { return repairMode; }

    public void toggleRepairMode() { repairMode = !repairMode; demolishMode = false; }

    public boolean isDemolishMode() { return demolishMode; }

    public void toggleDemolishMode() { demolishMode = !demolishMode; repairMode = false; }

    // A press inside the map starts a possible drag. If the mouse barely moves, the release acts as a click.
    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!isHovered()) return false;
        pressActive = true;
        panning = false;
        pressX = mouseX;
        pressY = mouseY;
        pressButton = button;
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (!pressActive || button != 0) return false;
        if (!panning && Math.hypot(mouseX - pressX, mouseY - pressY) < PAN_THRESHOLD) return true;
        panning = true;
        panRemX += dragX;
        panRemY += dragY;
        int moveX = (int) panRemX;
        int moveY = (int) panRemY;
        panRemX -= moveX;
        panRemY -= moveY;
        xDrag += moveX;
        yDrag += moveY;
        // Keep at least part of the map reachable
        int maxX = (scale(mapInitialWidth) + (mapWindowRightBound - mapWindowLeftBound)) / 2;
        int maxY = (scale(mapInitialHeight) + (mapWindowBottomBound - mapWindowTopBound)) / 2;
        xDrag = Math.max(-maxX, Math.min(maxX, xDrag));
        yDrag = Math.max(-maxY, Math.min(maxY, yDrag));
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (!pressActive || button != pressButton) return false;
        pressActive = false;
        if (panning) {
            panning = false;
            panRemX = 0;
            panRemY = 0;
            return true;
        }
        return handleClick(mouseX, mouseY, button);
    }

    private boolean handleClick(double mouseX, double mouseY, int button) {
        // Demolition mode also targets construction sites, and ignores what cannot be demolished.
        if (button == 0 && demolishMode && !Screen.hasShiftDown()) {
            MapElement target = getBuildingAt((int) mouseX, (int) mouseY, true);
            if (target == null) return false;
            if (target.demolishable()) {
                onBuildingDemolishClicked.accept(target.worldPosLong());
                demolishMode = false;
            }
            return true;
        }
        MapElement hit = getBuildingAt((int) mouseX, (int) mouseY, false);
        if (hit != null) {
            if (button == 0 && Screen.hasShiftDown()) {
                PingRenderer.addPing(BlockPos.of(hit.centerPosLong()));
                return true;
            }
            if (button == 0 && repairMode && hit.worldPosLong() != 0L) {
                onBuildingRepairClicked.accept(hit.worldPosLong());
                repairMode = false;
                return true;
            }
            if (button == 0 && onBuildingClicked != null) {
                onBuildingClicked.accept(hit.worldPosLong(), hit.defId());
                return true;
            }
            if (button == 1 && onBuildingRightClicked != null) {
                onBuildingRightClicked.accept(hit.worldPosLong());
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (mouseX >= getX() && mouseX <= getX() + width
            && mouseY >= getY() && mouseY <= getY() + height) {
            int windowCenterX = (mapWindowRightBound - mapWindowLeftBound) / 2;
            int windowCenterY = (mapWindowBottomBound - mapWindowTopBound) / 2;
            int offX = (int) (mouseX - mapWindowLeftBound) - windowCenterX;
            int offY = (int) (mouseY - mapWindowTopBound) - windowCenterY;
            if (delta > 0) {
                if (zoomedOut) {
                    // Back to zoom 1, keeping the point under the cursor in place
                    zoomedOut = false;
                    xDrag = xDrag * 2 - offX;
                    yDrag = yDrag * 2 - offY;
                } else {
                    xDrag -= offX;
                    yDrag -= offY;
                    mapZoom++;
                }
            } else if (delta < 0) {
                if (zoomedOut) {
                    // Already at the minimum zoom
                } else if (mapZoom > 1) {
                    xDrag += offX;
                    yDrag += offY;
                    mapZoom--;
                } else {
                    zoomedOut = true;
                    xDrag = (xDrag + offX) / 2;
                    yDrag = (yDrag + offY) / 2;
                }
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public void playDownSound(SoundManager handler) {}

    @Override
    protected void updateWidgetNarration(NarrationElementOutput narrationElementOutput) {}

    private record MapElement(byte category, String defId,
                               List<Component> description, Optional<TooltipComponent> productionTooltip,
                               List<int[]> roadRuns,
                               int minX, int maxX, int minZ, int maxZ,
                               long worldPosLong, long centerPosLong, boolean isUpgrading, ItemStack icon,
                               boolean demolishable) {}
}

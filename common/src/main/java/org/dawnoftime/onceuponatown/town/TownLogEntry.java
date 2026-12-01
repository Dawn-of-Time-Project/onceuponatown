package org.dawnoftime.onceuponatown.town;

import org.dawnoftime.onceuponatown.DisplayNames;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

public record TownLogEntry(TownLogType type, String param, long gameTick) {

    public enum TownLogType {
        BUILD_START,
        BUILD_DONE,
        UPGRADE_START,
        UPGRADE_DONE,
        FOOD_CONSUMED,
        AUTONOMY_PLANNED,
        RESIDENT_PLANNED,
        ERA_ADVANCED,
        CONSTRUCTION_BLOCKED,
        DEMOLITION_DONE
    }

    // Plain white text, shared by the chat broadcast and the log widget.
    public MutableComponent toComponent() {
        return buildComponent().withStyle(s -> s.withColor(0xFFFFFF));
    }

    // Icon position (u, v) in icons.png for the log widget, or null when the entry has no icon.
    public int[] iconUV() {
        return switch (type) {
            case FOOD_CONSUMED                      -> new int[]{32, 64};
            case AUTONOMY_PLANNED, RESIDENT_PLANNED -> new int[]{32, 80};
            case BUILD_DONE, UPGRADE_DONE, DEMOLITION_DONE -> new int[]{48, 80};
            case BUILD_START, UPGRADE_START         -> new int[]{16, 80};
            case ERA_ADVANCED                       -> new int[]{48, 64};
            case CONSTRUCTION_BLOCKED               -> new int[]{64, 64};
        };
    }

    private MutableComponent buildComponent() {
        MutableComponent building = DisplayNames.building(param);
        return switch (type) {
            case BUILD_START      -> Component.translatable("onceuponatown.log.build_start", building);
            case BUILD_DONE       -> Component.translatable("onceuponatown.log.build_done", building);
            case UPGRADE_START    -> Component.translatable("onceuponatown.log.upgrade_start", building);
            case UPGRADE_DONE     -> Component.translatable("onceuponatown.log.upgrade_done", building);
            case FOOD_CONSUMED    -> Component.translatable("onceuponatown.log.food_consumed", param);
            case AUTONOMY_PLANNED -> Component.translatable("onceuponatown.log.autonomy_planned", building);
            case RESIDENT_PLANNED -> Component.translatable("onceuponatown.log.resident_planned", building);
            case ERA_ADVANCED     -> Component.translatable("onceuponatown.log.era_advanced", param);
            case CONSTRUCTION_BLOCKED -> Component.translatable("onceuponatown.log.construction_blocked", building);
            case DEMOLITION_DONE -> Component.translatable("onceuponatown.log.demolition_done", building);
        };
    }
}

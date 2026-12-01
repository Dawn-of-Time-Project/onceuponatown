package org.dawnoftime.onceuponatown.town;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.dawnoftime.onceuponatown.screen.TownHubMenu;

import java.util.EnumMap;
import java.util.Map;

// Features a culture can lock. A player controlled village has everything unlocked.
public class FeatureGates {

    public enum Feature {
        UPGRADE_PANEL("upgrade_panel"),
        MEDAL("medal"),
        MAP_REPAIR("map_repair"),
        AUTO_UPGRADE("auto_upgrade"),
        BUILD_PRIORITY("build_priority"),
        MAP_DEMOLITION("map_demolition");

        public final String key;
        Feature(String key) { this.key = key; }
    }

    public static final int PLAYER_CONTROLLED_ONLY = -1;
    public static final FeatureGates NONE = new FeatureGates(Map.of(), new int[0]);

    // Minimum era of each locked feature, or PLAYER_CONTROLLED_ONLY
    private final Map<Feature, Integer> minEras;
    // Open exchange slots per era, empty when all slots are always open
    private final int[] tradeSlots;

    public FeatureGates(Map<Feature, Integer> minEras, int[] tradeSlots) {
        this.minEras = minEras;
        this.tradeSlots = tradeSlots;
    }

    // Reason shown to the player, null when the feature is unlocked
    public Component lock(Feature feature, int era, boolean playerControlled) {
        Integer minEra = minEras.get(feature);
        if (playerControlled || minEra == null) return null;
        if (minEra == PLAYER_CONTROLLED_ONLY) return Component.translatable("onceuponatown.lock.player_controlled");
        return era >= minEra ? null : Component.translatable("onceuponatown.lock.era", minEra);
    }

    public int openTradeSlots(int era, boolean playerControlled) {
        if (playerControlled || tradeSlots.length == 0) return TownHubMenu.DEPOSIT_SLOTS;
        return tradeSlots[Math.min(era, tradeSlots.length - 1)];
    }

    // Reason shown on one slot (0 based), null when it is open
    public Component tradeSlotLock(int slot, int era, boolean playerControlled) {
        if (slot < openTradeSlots(era, playerControlled)) return null;
        for (int next = era + 1; next < tradeSlots.length; next++) {
            if (tradeSlots[next] > slot) return Component.translatable("onceuponatown.lock.era", next);
        }
        return Component.translatable("onceuponatown.lock.player_controlled");
    }

    public CompoundTag toNbt() {
        CompoundTag tag = new CompoundTag();
        minEras.forEach((feature, era) -> tag.putInt(feature.key, era));
        tag.putIntArray("trade_slots", tradeSlots);
        return tag;
    }

    public static FeatureGates fromNbt(CompoundTag tag) {
        Map<Feature, Integer> minEras = new EnumMap<>(Feature.class);
        for (Feature feature : Feature.values()) {
            if (tag.contains(feature.key)) minEras.put(feature, tag.getInt(feature.key));
        }
        return new FeatureGates(minEras, tag.getIntArray("trade_slots"));
    }
}

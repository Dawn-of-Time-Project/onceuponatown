package org.dawnoftime.onceuponatown.client;

import net.minecraft.network.chat.Component;
import org.dawnoftime.onceuponatown.town.FeatureGates;

// Locks of the village whose hub is open, filled by TownHubScreen from the server packets
public final class ClientTownGates {

    private static FeatureGates gates = FeatureGates.NONE;
    private static int era = 0;
    private static boolean playerControlled = false;

    public static void set(FeatureGates newGates, int newEra, boolean controlled) {
        gates = newGates;
        era = newEra;
        playerControlled = controlled;
    }

    public static void setEra(int newEra) { era = newEra; }

    public static boolean isPlayerControlled() { return playerControlled; }

    public static Component lock(FeatureGates.Feature feature) { return gates.lock(feature, era, playerControlled); }
    public static boolean isLocked(FeatureGates.Feature feature) { return lock(feature) != null; }
    public static int openTradeSlots() { return gates.openTradeSlots(era, playerControlled); }
    public static Component tradeSlotLock(int slot) { return gates.tradeSlotLock(slot, era, playerControlled); }
}

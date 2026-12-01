package org.dawnoftime.onceuponatown;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

// Names shown to the player. A culture with translation keys uses them, any other one shows its ids as names.
public final class DisplayNames {

    private DisplayNames() {}

    public static MutableComponent building(String id) {
        return Component.translatableWithFallback(Ids.culture(id) + ".building." + Ids.name(id), format(id));
    }

    public static String buildingDescriptionKey(String id) {
        return Ids.culture(id) + ".building." + Ids.name(id) + ".description";
    }

    public static MutableComponent orientation(String id, String fallback) {
        return Component.translatableWithFallback(Ids.culture(id) + ".orientation." + Ids.name(id), fallback);
    }

    public static MutableComponent job(String id) {
        return Component.translatableWithFallback(Ids.culture(id) + ".job." + Ids.name(id), format(id));
    }

    public static MutableComponent npc(String jobId) {
        return Component.translatableWithFallback("entity." + Ids.culture(jobId) + "." + Ids.name(jobId), format(jobId));
    }

    // "onceuponatown:wheat_farm" -> "Wheat Farm"
    public static String format(String id) {
        StringBuilder result = new StringBuilder();
        for (String part : Ids.name(id).split("_")) {
            if (part.isEmpty()) continue;
            if (!result.isEmpty()) result.append(' ');
            result.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return result.toString();
    }
}

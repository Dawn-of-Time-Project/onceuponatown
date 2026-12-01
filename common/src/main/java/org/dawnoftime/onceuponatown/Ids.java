package org.dawnoftime.onceuponatown;

// Ids of culture content (buildings, jobs, eras, orientations, quests) are "<culture>:<name>", the culture being
// the datapack namespace. Datapack files write short names, the code only handles full ids.
public final class Ids {

    private Ids() {}

    // A reference written in a datapack file: a short name belongs to the culture of that file.
    public static String of(String culture, String reference) {
        if (reference.isEmpty() || reference.indexOf(':') >= 0) return reference;
        return culture + ":" + reference;
    }

    // The id of a definition: it always belongs to the culture of its file.
    public static String own(String culture, String declared) {
        return culture + ":" + name(declared);
    }

    public static String culture(String id) {
        int separator = id.indexOf(':');
        return separator < 0 ? "" : id.substring(0, separator);
    }

    public static String name(String id) {
        return id.substring(id.indexOf(':') + 1);
    }
}

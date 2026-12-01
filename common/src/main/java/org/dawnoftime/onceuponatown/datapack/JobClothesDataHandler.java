package org.dawnoftime.onceuponatown.datapack;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import org.dawnoftime.onceuponatown.Ids;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;

// Job clothes come from the datapacks: data/<culture>/textures/clothes/<job>.png.
// The server reads them and sends them to the players, so no resource pack is needed.
public class JobClothesDataHandler {

    private static final String FOLDER = "textures/clothes";
    private static final String EXTENSION = ".png";
    private static final Map<String, byte[]> REGISTRY = new HashMap<>();

    public static void reload(MinecraftServer server) {
        REGISTRY.clear();
        server.getResourceManager().listResources(FOLDER, path -> path.getPath().endsWith(EXTENSION))
            .forEach((location, resource) -> {
                String path = location.getPath();
                String job = path.substring(FOLDER.length() + 1, path.length() - EXTENSION.length());
                try (InputStream stream = resource.open()) {
                    REGISTRY.put(Ids.own(location.getNamespace(), job), stream.readAllBytes());
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
    }

    // Job id -> PNG bytes.
    public static CompoundTag buildTag() {
        CompoundTag tag = new CompoundTag();
        REGISTRY.forEach(tag::putByteArray);
        return tag;
    }
}

package org.dawnoftime.onceuponatown.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.dawnoftime.onceuponatown.Ids;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

// Client-side textures of the job clothes sent by the server on login.
public class ClientJobClothes {

    private static final Map<String, ResourceLocation> TEXTURES = new HashMap<>();

    // Must run on the render thread.
    public static void setFromNbt(CompoundTag clothes) {
        TEXTURES.clear();
        for (String jobId : clothes.getAllKeys()) {
            ResourceLocation location = new ResourceLocation(Ids.culture(jobId), "job_clothes/" + Ids.name(jobId));
            try {
                NativeImage image = NativeImage.read(new ByteArrayInputStream(clothes.getByteArray(jobId)));
                Minecraft.getInstance().getTextureManager().register(location, new DynamicTexture(image));
            } catch (IOException e) {
                // A broken picture is ignored: the villagers of that job show no clothes.
                continue;
            }
            TEXTURES.put(jobId, location);
        }
    }

    public static @Nullable ResourceLocation get(String jobId) {
        return TEXTURES.get(jobId);
    }
}

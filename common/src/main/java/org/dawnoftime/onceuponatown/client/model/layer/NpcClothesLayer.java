package org.dawnoftime.onceuponatown.client.model.layer;

import org.dawnoftime.onceuponatown.client.ClientJobClothes;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.resources.ResourceLocation;
import org.dawnoftime.onceuponatown.client.model.NpcModel;
import org.dawnoftime.onceuponatown.client.renderer.NpcRenderer;
import org.dawnoftime.onceuponatown.entity.Npc;


public class NpcClothesLayer<T extends Npc, M extends NpcModel<T>> extends RenderLayer<T, M> {
    // Clothes come from the datapack of the job culture. A job without texture renders without clothes.

    @SuppressWarnings("unchecked")
    public NpcClothesLayer(NpcRenderer renderer) {
        super((RenderLayerParent<T, M>) renderer);
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffer, int packedLight, T npc,
                        float limbSwing, float limbSwingAmount, float partialTick,
                        float ageInTicks, float netHeadYaw, float headPitch) {
        if (npc.isInvisible()) return;
        ResourceLocation texture = ClientJobClothes.get(npc.getJobId());
        if (texture == null) return;
        renderColoredCutoutModel(getParentModel(), texture, poseStack, buffer, packedLight, npc, 1.0F, 1.0F, 1.0F);
    }
}

package com.gaodynasty.gdynworld.internal.client;

import com.gaodynasty.gdynworld.api.script.client.ClientPlayerModels;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.entity.LivingEntity;

/** 复用原版及其他模组的人形渲染器。模型可能在不同帧切换。 */
final class HumanoidAttachments<T extends LivingEntity, M extends EntityModel<T>> extends RenderLayer<T, M> {
    private HumanoidAttachments(LivingEntityRenderer<T, M> parent) { super(parent); }

    static <T extends LivingEntity, M extends EntityModel<T>> void install(LivingEntityRenderer<T,M> renderer) {
        if (renderer.getModel() instanceof HumanoidModel<?>) renderer.addLayer(new HumanoidAttachments<>(renderer));
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, T entity, float swing, float amount,
                       float partialTick, float age, float yaw, float pitch) {
        if (getParentModel() instanceof HumanoidModel<?> humanoid)
            ClientPlayerModels.drawParts(entity, humanoid, pose, buffers, light);
    }
}

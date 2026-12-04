package com.gaodynasty.gdynworld.internal.client;

import com.gaodynasty.gdynworld.internal.projectile.ScriptProjectile;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ThrownItemRenderer;

final class ScriptProjectileRenderer extends ThrownItemRenderer<ScriptProjectile> {
    ScriptProjectileRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(ScriptProjectile projectile, float yaw, float partialTick,
                       PoseStack pose, MultiBufferSource buffer, int light) {
        float scale = projectile.renderScale();
        pose.pushPose();
        pose.scale(scale, scale, scale);
        super.render(projectile, yaw, partialTick, pose, buffer, light);
        pose.popPose();
    }
}

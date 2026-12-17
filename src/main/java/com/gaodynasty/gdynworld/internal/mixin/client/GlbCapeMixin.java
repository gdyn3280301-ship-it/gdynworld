package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.api.script.client.GlbEquipment;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.CapeLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CapeLayer.class)
public abstract class GlbCapeMixin {
    // Replace only the attachment point. Vanilla still checks cape visibility and animates it.
    @Inject(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/player/AbstractClientPlayer;FFFFFF)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V", shift = At.Shift.AFTER))
    private void gdynworld$cape(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer actor,
                               float swing, float weight, float partial, float age, float yaw, float pitch,
                               CallbackInfo ci) {
        GlbEquipment.apply(actor, GlbEquipment.Slot.CAPE, pose);
    }
}

package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(ItemInHandRenderer.class)
public abstract class ItemInHandRendererMixin {
    // Called only after the NeoForge RenderHandEvent has allowed vanilla to draw.
    @WrapMethod(method = "renderArmWithItem", require = 0)
    private void gdynworld$hand(AbstractClientPlayer player, float partial, float pitch, InteractionHand side,
                                float swing, ItemStack stack, float equip, PoseStack pose,
                                MultiBufferSource buffers, int light, Operation<Void> original) {
        var transform = RenderHooks.Pose.IDENTITY;
        if ((RenderHooks.HAND.active() || RenderHooks.HAND_POSE.active()) && RenderHooks.enabled()) {
            var hand = new RenderHooks.Hand(side, stack.copy(), partial, swing, equip);
            if (!RenderHooks.HAND.apply(hand, true)) return;
            transform = RenderHooks.HAND_POSE.apply(hand, transform);
        }
        boolean changed = !transform.equals(RenderHooks.Pose.IDENTITY);
        if (changed) pose.pushPose();
        try {
            if (changed) {
                pose.translate(transform.offset().x, transform.offset().y, transform.offset().z);
                pose.mulPose(Axis.XP.rotationDegrees((float)transform.degrees().x));
                pose.mulPose(Axis.YP.rotationDegrees((float)transform.degrees().y));
                pose.mulPose(Axis.ZP.rotationDegrees((float)transform.degrees().z));
                pose.scale(transform.scale(), transform.scale(), transform.scale());
            }
            original.call(player, partial, pitch, side, swing, stack, equip, pose, buffers, light);
        } finally {
            if (changed) pose.popPose();
        }
    }
}

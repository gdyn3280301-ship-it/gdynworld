package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.internal.client.asset.FirstPersonArms;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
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
        RenderHooks.HandAppearance plan = null;
        RenderHooks.ArmFrame frame = null;
        if ((RenderHooks.HAND.active() || RenderHooks.HAND_POSE.active() || RenderHooks.HAND_APPEARANCE.active())
                && RenderHooks.enabled()) {
            var hand = new RenderHooks.Hand(side, stack.copy(), partial, swing, equip);
            if (!RenderHooks.HAND.apply(hand, true)) return;
            transform = RenderHooks.HAND_POSE.apply(hand, transform);
            if (RenderHooks.HAND_APPEARANCE.active() && FirstPersonArms.eligible(player, stack)) {
                frame = new RenderHooks.ArmFrame(player, FirstPersonArms.physical(side, player.getMainArm()), hand);
                plan = RenderHooks.HAND_APPEARANCE.apply(frame, java.util.Optional.empty()).orElse(null);
            }
        }
        boolean changed = !transform.equals(RenderHooks.Pose.IDENTITY);
        if (changed) pose.pushPose();
        try {
            if (changed) FirstPersonArms.transform(pose, transform);
            if (plan != null && FirstPersonArms.draw(plan, pose, buffers, light)) {
                if (!plan.keepItem()) return;
                var previous = FirstPersonArms.swap(frame);
                try {
                    original.call(player, partial, pitch, side, swing, stack, equip, pose, buffers, light);
                } finally {
                    FirstPersonArms.swap(previous);
                }
                return;
            }
            original.call(player, partial, pitch, side, swing, stack, equip, pose, buffers, light);
        } finally {
            if (changed) pose.popPose();
        }
    }
}

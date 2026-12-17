package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.api.script.client.GlbEquipment;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandLayer.class)
public abstract class GlbHeldItemMixin {
    // Keep vanilla handedness, stack, display context, light and popPose. Only change the final anchor.
    @Inject(method = "renderArmWithItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
    private void gdynworld$held(LivingEntity actor, ItemStack item, ItemDisplayContext context,
                                HumanoidArm arm, PoseStack pose, MultiBufferSource buffers,
                                int light, CallbackInfo ci) {
        GlbEquipment.apply(actor, arm == HumanoidArm.LEFT
                ? GlbEquipment.Slot.LEFT_HAND : GlbEquipment.Slot.RIGHT_HAND, pose);
    }

    @Inject(method="renderArmWithItem",at=@At("HEAD"),cancellable=true)
    private void gdynworld$replace(LivingEntity actor,ItemStack item,ItemDisplayContext context,
                                   HumanoidArm arm,PoseStack pose,MultiBufferSource buffers,int light,CallbackInfo ci) {
        if(GlbEquipment.hide(actor,arm==HumanoidArm.LEFT?GlbEquipment.Slot.LEFT_HAND:
                GlbEquipment.Slot.RIGHT_HAND,item)) ci.cancel();
    }
}

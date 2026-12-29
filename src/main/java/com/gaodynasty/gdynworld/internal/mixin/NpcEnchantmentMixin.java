package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.concurrent.EmptyEquipment;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EnchantmentHelper.class)
abstract class NpcEnchantmentMixin {
    @Inject(method = "runIterationOnItem(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/EquipmentSlot;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/enchantment/EnchantmentHelper$EnchantmentInSlotVisitor;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private static void gdynworld$skipEmptyEquipment(ItemStack stack, EquipmentSlot slot, LivingEntity owner,
            EnchantmentHelper.EnchantmentInSlotVisitor visitor, CallbackInfo ci) {
        if (owner instanceof GdynNpc && !owner.level().isClientSide && !stack.isEmpty()
                && GdynServerConfig.fastEmptyEquipment() && EmptyEquipment.canSkip(stack)) ci.cancel();
    }
}

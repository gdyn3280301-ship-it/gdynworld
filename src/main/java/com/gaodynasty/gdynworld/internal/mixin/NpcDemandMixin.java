package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.List;
import java.util.Map;

/** Only skip provably empty work. NPC hooks run in the override before reaching these base methods. */
@Mixin(LivingEntity.class)
abstract class NpcDemandMixin {
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "baseTick", require = 0,
            at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/common/CommonHooks;onLivingBreathe(Lnet/minecraft/world/entity/LivingEntity;II)V"))
    private void gdynworld$breathe(LivingEntity self, int spent, int refill,
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
        if (self.getClass() == GdynNpc.class && !self.level().isClientSide && GdynServerConfig.reactiveOptimization()
                && self.getEyeInFluidType().isAir()
                && !com.gaodynasty.gdynworld.internal.concurrent.FastEvents.BREATHE.hasListeners()) {
            int next = Math.min(self.getAirSupply() + refill, self.getMaxAirSupply());
            if (next > 0) {
                self.setAirSupply(next);
                return;
            }
        }
        original.call(self, spent, refill);
    }

    @Shadow @Final private Map<Holder<MobEffect>, MobEffectInstance> activeEffects;
    @Shadow private boolean effectsDirty;
    @Shadow @Final private static EntityDataAccessor<List<ParticleOptions>> DATA_EFFECT_PARTICLES;
    @Inject(method = "tickEffects", at = @At("HEAD"), cancellable = true)
    private void gdynworld$noEffects(CallbackInfo ci) {
        if ((Object)this instanceof GdynNpc npc && npc.getClass() == GdynNpc.class && !npc.level().isClientSide
                && !effectsDirty && GdynServerConfig.reactiveOptimization() && !npc.dirtyState().needsEffects()
                && npc.getEntityData().get(DATA_EFFECT_PARTICLES).isEmpty()) ci.cancel();
    }

    @Inject(method = "tickEffects", at = @At("RETURN"))
    private void gdynworld$effectsDone(CallbackInfo ci) {
        if ((Object)this instanceof GdynNpc npc && !npc.level().isClientSide)
            npc.dirtyState().effectsDone(activeEffects.isEmpty());
    }

    // The returned map permits puts without going through onEffectAdded.
    @Inject(method = "getActiveEffectsMap", at = @At("HEAD"))
    private void gdynworld$mapEscaped(CallbackInfoReturnable<Map<Holder<MobEffect>, MobEffectInstance>> cir) {
        if ((Object)this instanceof GdynNpc npc) npc.dirtyState().exposed();
    }

    @Inject(method = "addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z",
            at = @At("HEAD"))
    private void gdynworld$added(CallbackInfoReturnable<Boolean> cir) {
        if ((Object)this instanceof GdynNpc npc) npc.dirtyState().effectsChanged();
    }

    @Inject(method = "forceAddEffect", at = @At("HEAD"))
    private void gdynworld$forced(CallbackInfo ci) {
        if ((Object)this instanceof GdynNpc npc) npc.dirtyState().effectsChanged();
    }

    @Inject(method = "collectEquipmentChanges", at = @At("HEAD"), cancellable = true)
    private void gdynworld$unchanged(CallbackInfoReturnable<Map<EquipmentSlot, ItemStack>> cir) {
        if ((Object)this instanceof GdynNpc npc && npc.getClass() == GdynNpc.class && !npc.level().isClientSide
                && npc.dirtyState().skipEquipment(npc)) cir.setReturnValue(null);
    }
}

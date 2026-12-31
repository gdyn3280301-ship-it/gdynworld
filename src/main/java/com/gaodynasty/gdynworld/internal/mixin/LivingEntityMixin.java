package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.script.AttachmentList;
import com.gaodynasty.gdynworld.internal.script.Hooks;
import com.gaodynasty.gdynworld.internal.script.ScriptCarrier;
import com.gaodynasty.gdynworld.internal.script.VanillaHooks;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.injection.Slice;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 玩家、原版和模组生物的脚本：挂载列表跟着实体存档，回调入口包住原版方法。没挂脚本的实体回调表是 null，每个入口只判一次空直接走原版。
 * NPC 有自己的存储和回调派发，这里对 NPC 不生效。
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin implements ScriptCarrier {
    @Unique private static final String LIST_KEY = "LorderaScripts";
    @Unique private AttachmentList lordera$list;
    @Unique private Object lordera$host;
    @Unique private Object[] lordera$hooks;
    @Unique private boolean lordera$rapid;
    @Unique private double[] lordera$trail;
    @Unique private float lordera$lastHurt;
    @Shadow protected float lastHurt;

    @Override public AttachmentList lordera$list() { return lordera$list; }
    @Override public void lordera$setList(AttachmentList list) { lordera$list = list; }
    @Override public Object lordera$host() { return lordera$host; }
    @Override public void lordera$setHost(Object host) { lordera$host = host; }
    @Override public Object[] lordera$hooks() { return lordera$hooks; }
    @Override public void lordera$setHooks(Object[] hooks) { lordera$hooks = hooks; }

    @Override public void lordera$setRapid(boolean rapid) { lordera$rapid = rapid; }
    @Override public double[] lordera$trail() { return lordera$trail; }
    @Override public void lordera$setTrail(double[] trail) { lordera$trail = trail; }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void lordera$save(CompoundTag tag, CallbackInfo ci) {
        if (lordera$list != null && !lordera$list.isEmpty() && !((Object) this instanceof GdynNpc)) {
            tag.put(LIST_KEY, lordera$list.save());
        }
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void lordera$load(CompoundTag tag, CallbackInfo ci) {
        if (tag.contains(LIST_KEY) && !((Object) this instanceof GdynNpc)) {
            AttachmentList list = new AttachmentList();
            list.load(tag.getCompound(LIST_KEY));
            lordera$list = list;
        }
    }

    // ---- 效果空位：原版加上、刷新、移除处挂 / 摘脚本（所有移除方式都走 onEffectRemoved） ----

    @WrapOperation(method = {
            "addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z",
            "forceAddEffect"
    }, at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/common/CommonHooks;canMobEffectBeApplied(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean lordera$effectApplicable(LivingEntity entity, MobEffectInstance instance, Entity source,
                                            Operation<Boolean> original, @Local(argsOnly = true) LocalRef<MobEffectInstance> argument) {
        if (!original.call(entity, instance, source)) {
            return false;
        }
        var prepared = com.gaodynasty.gdynworld.internal.script.ScriptEffects.prepare(entity, instance, source);
        if (prepared == null) {
            return false;
        }
        if (prepared != instance) {
            argument.set(prepared);
        }
        return true;
    }

    @Inject(method = "onEffectAdded", at = @At("TAIL"))
    private void lordera$effectAdded(MobEffectInstance instance, Entity source, CallbackInfo ci) {
        if (instance.getEffect().value() instanceof com.gaodynasty.gdynworld.internal.slot.effect.SlotEffect slot && !lordera$self().level().isClientSide) {
            com.gaodynasty.gdynworld.internal.script.ScriptEffects.started(lordera$self(), slot, instance, true);
        }
    }

    @Inject(method = "onEffectUpdated", at = @At("TAIL"))
    private void lordera$effectUpdated(MobEffectInstance instance, boolean forced, Entity source, CallbackInfo ci) {
        if (forced && instance.getEffect().value() instanceof com.gaodynasty.gdynworld.internal.slot.effect.SlotEffect slot && !lordera$self().level().isClientSide) {
            com.gaodynasty.gdynworld.internal.script.ScriptEffects.started(lordera$self(), slot, instance, false);
        }
    }

    @Inject(method = "onEffectRemoved", at = @At("HEAD"))
    private void lordera$effectRemoved(MobEffectInstance instance, CallbackInfo ci) {
        if (instance.getEffect().value() instanceof com.gaodynasty.gdynworld.internal.slot.effect.SlotEffect slot && !lordera$self().level().isClientSide) {
            com.gaodynasty.gdynworld.internal.script.ScriptEffects.ended(lordera$self(), slot, instance);
        }
    }

    @Unique
    private LivingEntity lordera$self() {
        return (LivingEntity) (Object) this;
    }

    @WrapMethod(method = "tick")
    private void lordera$tick(Operation<Void> original) {
        Object[] h = lordera$hooks;
        if (h == null) { original.call(); return; }
        Hooks.callOn(lordera$self(), h, VanillaHooks.TICK, new Object[0], a -> original.call());
    }

    @WrapMethod(method = "aiStep")
    private void lordera$aiStep(Operation<Void> original) {
        Object[] h = lordera$hooks;
        if (h == null) { original.call(); return; }
        Hooks.callOn(lordera$self(), h, VanillaHooks.AI_STEP, new Object[0], a -> original.call());
    }

    @WrapMethod(method = "hurt")
    private boolean lordera$hurt(DamageSource source, float amount, Operation<Boolean> original) {
        Object[] h = lordera$hooks;
        if (h == null) return original.call(source, amount);
        return Hooks.<Boolean>callOn(lordera$self(), h, VanillaHooks.HURT, new Object[]{source, amount},
                a -> original.call((DamageSource) a[0], (Float) a[1]));
    }

    // ---- 连击：走原版「不在无敌时间里」那一支，再把无敌时间和上一下的伤害还成原样 ----

    // Only touch the cooldown check. Other damage tags stay entirely outside this hook.
    @ModifyExpressionValue(method = "hurt",
            slice = @Slice(from = @At(value = "FIELD", target = "Lnet/minecraft/tags/DamageTypeTags;BYPASSES_COOLDOWN:Lnet/minecraft/tags/TagKey;")),
            at = @At(value = "INVOKE", ordinal = 0, target = "Lnet/minecraft/world/damagesource/DamageSource;is(Lnet/minecraft/tags/TagKey;)Z"))
    private boolean lordera$rapidHit(boolean bypass) {
        return bypass || lordera$rapid;
    }

    @Inject(method = "hurt", at = @At(value = "FIELD", target = "Lnet/minecraft/world/entity/LivingEntity;lastHurt:F", opcode = org.objectweb.asm.Opcodes.PUTFIELD))
    private void lordera$keepLastHurt(DamageSource source, float amount, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        lordera$lastHurt = lastHurt;
    }

    @ModifyExpressionValue(method = "hurt", at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/common/damagesource/DamageContainer;getPostAttackInvulnerabilityTicks()I"))
    private int lordera$keepInvulnerable(int ticks) {
        if (!lordera$rapid) return ticks;
        lastHurt = lordera$lastHurt;
        return ((Entity) (Object) this).invulnerableTime;
    }

    @WrapMethod(method = "actuallyHurt")
    private void lordera$actuallyHurt(DamageSource source, float amount, Operation<Void> original) {
        Object[] h = lordera$hooks;
        if (h == null) { original.call(source, amount); return; }
        Hooks.callOn(lordera$self(), h, VanillaHooks.ACTUALLY_HURT, new Object[]{source, amount},
                a -> original.call((DamageSource) a[0], (Float) a[1]));
    }

    @WrapMethod(method = "die")
    private void lordera$die(DamageSource source, Operation<Void> original) {
        Object[] h = lordera$hooks;
        if (h == null) { original.call(source); return; }
        Hooks.callOn(lordera$self(), h, VanillaHooks.DIE, new Object[]{source}, a -> original.call((DamageSource) a[0]));
    }

    @WrapMethod(method = "heal")
    private void lordera$heal(float amount, Operation<Void> original) {
        Object[] h = lordera$hooks;
        if (h == null) { original.call(amount); return; }
        Hooks.callOn(lordera$self(), h, VanillaHooks.HEAL, new Object[]{amount}, a -> original.call((Float) a[0]));
    }

    @WrapMethod(method = "setHealth")
    private void lordera$setHealth(float health, Operation<Void> original) {
        Object[] h = lordera$hooks;
        if (h == null) { original.call(health); return; }
        Hooks.callOn(lordera$self(), h, VanillaHooks.SET_HEALTH, new Object[]{health}, a -> original.call((Float) a[0]));
    }

    @WrapMethod(method = "knockback")
    private void lordera$knockback(double strength, double x, double z, Operation<Void> original) {
        Object[] h = lordera$hooks;
        if (h == null) { original.call(strength, x, z); return; }
        Hooks.callOn(lordera$self(), h, VanillaHooks.KNOCKBACK, new Object[]{strength, x, z},
                a -> original.call((Double) a[0], (Double) a[1], (Double) a[2]));
    }

    @WrapMethod(method = "addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z")
    private boolean lordera$addEffect(MobEffectInstance effect, Entity source, Operation<Boolean> original) {
        Object[] h = lordera$hooks;
        if (h == null) return original.call(effect, source);
        return Hooks.<Boolean>callOn(lordera$self(), h, VanillaHooks.ADD_EFFECT, new Object[]{effect, source},
                a -> original.call((MobEffectInstance) a[0], (Entity) a[1]));
    }

    @WrapMethod(method = "canBeAffected")
    private boolean lordera$canBeAffected(MobEffectInstance effect, Operation<Boolean> original) {
        Object[] h = lordera$hooks;
        if (h == null) return original.call(effect);
        return Hooks.<Boolean>callOn(lordera$self(), h, VanillaHooks.CAN_BE_AFFECTED, new Object[]{effect},
                a -> original.call((MobEffectInstance) a[0]));
    }

    @WrapMethod(method = "isInvulnerableTo")
    private boolean lordera$invulnerableTo(DamageSource source, Operation<Boolean> original) {
        Object[] h = lordera$hooks;
        if (h == null) return original.call(source);
        return Hooks.<Boolean>callOn(lordera$self(), h, VanillaHooks.INVULNERABLE_TO, new Object[]{source},
                a -> original.call((DamageSource) a[0]));
    }

    @WrapMethod(method = "swing(Lnet/minecraft/world/InteractionHand;Z)V")
    private void lordera$swing(InteractionHand hand, boolean updateSelf, Operation<Void> original) {
        Object[] h = lordera$hooks;
        if (h == null) { original.call(hand, updateSelf); return; }
        Hooks.callOn(lordera$self(), h, VanillaHooks.SWING, new Object[]{hand, updateSelf},
                a -> original.call((InteractionHand) a[0], (Boolean) a[1]));
    }

    @WrapMethod(method = "jumpFromGround")
    private void lordera$jump(Operation<Void> original) {
        Object[] h = lordera$hooks;
        if (h == null) { original.call(); return; }
        Hooks.callOn(lordera$self(), h, VanillaHooks.JUMP, new Object[0], a -> original.call());
    }

    @WrapMethod(method = "travel")
    private void lordera$travel(Vec3 input, Operation<Void> original) {
        Object[] h = lordera$hooks;
        if (h == null) { original.call(input); return; }
        Hooks.callOn(lordera$self(), h, VanillaHooks.TRAVEL, new Object[]{input}, a -> original.call((Vec3) a[0]));
    }

    @WrapMethod(method = "canAttack(Lnet/minecraft/world/entity/LivingEntity;)Z")
    private boolean lordera$canAttack(LivingEntity target, Operation<Boolean> original) {
        Object[] h = lordera$hooks;
        if (h == null) return original.call(target);
        return Hooks.<Boolean>callOn(lordera$self(), h, VanillaHooks.CAN_ATTACK, new Object[]{target},
                a -> original.call((LivingEntity) a[0]));
    }
}

package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.script.Hooks;
import com.gaodynasty.gdynworld.internal.script.ScriptCarrier;
import com.gaodynasty.gdynworld.internal.script.VanillaHooks;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** {@code Mob} 才有的回调入口（{@code MobScript} 能用）。 */
@Mixin(Mob.class)
public abstract class MobMixin {
    /** 原版隔一刻挑一次新目标，远处又忙时隔得更久，见 {@link com.gaodynasty.gdynworld.internal.npc.FarMobs}。 */
    @WrapOperation(method = "serverAiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ai/goal/GoalSelector;tick()V"))
    private void gdynworld$choose(GoalSelector goals, Operation<Void> vanilla) {
        if (com.gaodynasty.gdynworld.internal.npc.FarMobs.skips((Mob) (Object) this, 2)) goals.tickRunningGoals(true);
        else vanilla.call(goals);
    }

    @WrapMethod(method = "doHurtTarget")
    private boolean lordera$doHurtTarget(Entity target, Operation<Boolean> original) {
        Object[] h = ((ScriptCarrier) this).lordera$hooks();
        if (h == null) return original.call(target);
        return Hooks.<Boolean>callOn((Mob) (Object) this, h, VanillaHooks.DO_HURT_TARGET, new Object[]{target},
                a -> original.call((Entity) a[0]));
    }

    @WrapMethod(method = "setTarget")
    private void lordera$setTarget(LivingEntity target, Operation<Void> original) {
        Object[] h = ((ScriptCarrier) this).lordera$hooks();
        if (h == null) { original.call(target); return; }
        Hooks.callOn((Mob) (Object) this, h, VanillaHooks.SET_TARGET, new Object[]{target}, a -> original.call((LivingEntity) a[0]));
    }
}

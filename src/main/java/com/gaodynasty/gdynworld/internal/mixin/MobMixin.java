package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.script.Hooks;
import com.gaodynasty.gdynworld.internal.script.ScriptCarrier;
import com.gaodynasty.gdynworld.internal.script.VanillaHooks;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;

/** {@code Mob} 才有的回调入口（{@code MobScript} 能用）。 */
@Mixin(Mob.class)
public abstract class MobMixin {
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

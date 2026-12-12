package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.script.Hooks;
import com.gaodynasty.gdynworld.internal.script.ScriptCarrier;
import com.gaodynasty.gdynworld.internal.script.VanillaHooks;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;

/** {@code killedEntity} 声明在 {@code Entity} 上：活体（玩家、原版和模组生物）挂了脚本时走钩子。 */
@Mixin(Entity.class)
public abstract class EntityKilledMixin {
    @WrapMethod(method = "killedEntity")
    private boolean lordera$killed(ServerLevel level, LivingEntity victim, Operation<Boolean> original) {
        if (!((Object) this instanceof LivingEntity self) || ((ScriptCarrier) self).lordera$hooks() == null) {
            return original.call(level, victim);
        }
        return Hooks.<Boolean>callOn(self, ((ScriptCarrier) self).lordera$hooks(), VanillaHooks.KILLED, new Object[]{level, victim},
                a -> original.call((ServerLevel) a[0], (LivingEntity) a[1]));
    }
}

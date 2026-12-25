package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.npc.FarMobs;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.Brain;
import org.spongepowered.asm.mixin.Mixin;

/** 村民、猪灵这类用 {@code Brain} 的：远处又忙时少感知、少挑新行为，见 {@link FarMobs}。 */
@Mixin(Brain.class)
public abstract class BrainMixin<E extends LivingEntity> {
    @WrapMethod(method = "tickSensors")
    private void gdynworld$sense(ServerLevel level, E self, Operation<Void> vanilla) {
        if (!FarMobs.skips(self, 1)) vanilla.call(level, self);
    }

    @WrapMethod(method = "startEachNonRunningBehavior")
    private void gdynworld$start(ServerLevel level, E self, Operation<Void> vanilla) {
        if (!FarMobs.skips(self, 1)) vanilla.call(level, self);
    }
}

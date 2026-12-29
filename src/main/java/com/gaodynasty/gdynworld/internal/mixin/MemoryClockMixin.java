package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.ExpirableValue;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.Map;
import java.util.Optional;

/** Permanent vanilla memories have no tick work. Copies and deserialised brains start unclassified.
 * If a caller requests the live debug map, external writes can bypass setMemoryInternal. */
@Mixin(Brain.class)
abstract class MemoryClockMixin {
    @Shadow @Final private Map<MemoryModuleType<?>, Optional<? extends ExpirableValue<?>>> memories;
    @Unique private int gdynworld$timers = -1;
    @Unique private boolean gdynworld$exposed;

    @Unique private static boolean gdynworld$timed(Optional<? extends ExpirableValue<?>> value) {
        if (value.isEmpty()) return false;
        var v = value.get();
        return v.getClass() != ExpirableValue.class || v.canExpire();
    }

    @SuppressWarnings("unchecked")
    @WrapOperation(method = "setMemoryInternal", at = @At(value = "INVOKE",
            target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
    private Object gdynworld$put(Map<?, ?> map, Object key, Object value, Operation<Object> vanilla) {
        Object old = vanilla.call(map, key, value);
        if (gdynworld$timers >= 0) {
            if (old == null || gdynworld$exposed) gdynworld$timers = -1;
            else {
                if (gdynworld$timed((Optional<? extends ExpirableValue<?>>)old)) gdynworld$timers--;
                if (gdynworld$timed((Optional<? extends ExpirableValue<?>>)value)) gdynworld$timers++;
            }
        }
        return old;
    }

    @Inject(method = "getMemories", at = @At("HEAD"))
    private void gdynworld$external(CallbackInfoReturnable<?> ci) {
        gdynworld$exposed = true;
        gdynworld$timers = -1;
    }

    @Inject(method = "clearMemories", at = @At("RETURN"))
    private void gdynworld$clear(CallbackInfo ci) { gdynworld$timers = -1; }

    @WrapOperation(method = "tick", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/ai/Brain;forgetOutdatedMemories()V"))
    private void gdynworld$clock(Brain<?> brain, Operation<Void> vanilla) {
        if (!GdynServerConfig.reactiveOptimization() || gdynworld$exposed || brain.getClass() != Brain.class) {
            gdynworld$timers = -1;
            vanilla.call(brain);
            return;
        }
        if (gdynworld$timers < 0) {
            int timers = 0;
            for (var memory : memories.values()) if (gdynworld$timed(memory)) timers++;
            gdynworld$timers = timers;
        }
        if (gdynworld$timers != 0) vanilla.call(brain);
    }
}

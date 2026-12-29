package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;

/** Empty passenger trees need no recursive stream. Keep vanilla range scaling and tracking checks. */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
abstract class QuietRangeMixin {
    @WrapOperation(method = "getEffectiveRange", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getIndirectPassengers()Ljava/lang/Iterable;"))
    private Iterable<Entity> gdynworld$single(Entity entity, Operation<Iterable<Entity>> vanilla) {
        if (entity.getPassengers().isEmpty() && GdynServerConfig.reactiveOptimization()
                && (entity.getClass() == com.gaodynasty.gdynworld.internal.npc.GdynNpc.class
                    || entity.getClass().getModule() == Entity.class.getModule())) return java.util.List.of();
        return vanilla.call(entity);
    }
}

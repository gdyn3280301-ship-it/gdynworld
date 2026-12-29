package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.entity.Sift;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.items.VanillaInventoryCodeHooks;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.function.Predicate;

/** NeoForge 的漏斗另找一遍，同 {@link HopperMixin}。 */
@Mixin(value = VanillaInventoryCodeHooks.class, remap = false)
abstract class HopperHooksMixin {
    // Resolve the live capability first. Never cache a modded handler or suppress loose item pickup.
    @WrapOperation(method = "extractHook", require = 0, at = @At(value = "INVOKE",
            target = "Ljava/util/Optional;map(Ljava/util/function/Function;)Ljava/util/Optional;"))
    private static java.util.Optional<?> gdynworld$emptySource(java.util.Optional<?> source,
            java.util.function.Function<?, ?> mapper, Operation<java.util.Optional<?>> vanilla) {
        if (source.orElse(null) instanceof org.apache.commons.lang3.tuple.Pair<?,?> pair
                && pair.getKey() instanceof net.neoforged.neoforge.items.wrapper.InvWrapper handler
                && (handler.getClass() == net.neoforged.neoforge.items.VanillaHopperItemHandler.class
                    || handler.getClass() == net.neoforged.neoforge.items.wrapper.InvWrapper.class)
                && handler.getInv() instanceof com.gaodynasty.gdynworld.internal.concurrent.ReactiveHopper tracked
                && tracked.gdynworld$knownEmpty()) return java.util.Optional.of(false);
        return vanilla.call(source, mapper);
    }

    @WrapOperation(method = "getItemHandlerAt", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private static List<Entity> gdynworld$carts(Level level, Entity not, AABB box, Predicate<? super Entity> want, Operation<List<Entity>> vanilla) {
        int was = Sift.begin(Sift.STORING);
        try {
            return vanilla.call(level, not, box, want);
        } finally {
            Sift.end(was);
        }
    }
}

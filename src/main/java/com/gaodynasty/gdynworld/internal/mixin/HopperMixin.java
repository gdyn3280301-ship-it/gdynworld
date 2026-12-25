package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.entity.Sift;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.function.Predicate;

/** 漏斗每刻找上面、前面有没有运输矿车：段里没有能拿的就不逐个问生物。 */
@Mixin(HopperBlockEntity.class)
abstract class HopperMixin {
    @WrapOperation(method = "getEntityContainer", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private static List<Entity> gdynworld$carts(Level level, Entity not, AABB box, Predicate<? super Entity> want, Operation<List<Entity>> vanilla) {
        int was = Sift.begin(Sift.STORING);
        try {
            return vanilla.call(level, not, box, want);
        } finally {
            Sift.end(was);
        }
    }
}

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

import com.gaodynasty.gdynworld.internal.concurrent.ReactiveHopper;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Shadow;
import java.util.List;
import java.util.function.Predicate;

/** 漏斗每刻找上面、前面有没有运输矿车：段里没有能拿的就不逐个问生物。 */
@Mixin(HopperBlockEntity.class)
abstract class HopperMixin implements ReactiveHopper {
    @Shadow private NonNullList<ItemStack> items;
    @org.spongepowered.asm.mixin.Unique private static final int[] gdynworld$none = new int[0];

    @WrapOperation(method = "suckInItems", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;getSlots(Lnet/minecraft/world/Container;Lnet/minecraft/core/Direction;)[I"))
    private static int[] gdynworld$source(net.minecraft.world.Container source, net.minecraft.core.Direction side,
            Operation<int[]> vanilla) {
        return source instanceof ReactiveHopper tracked && tracked.gdynworld$knownEmpty()
                ? gdynworld$none : vanilla.call(source, side);
    }

    @ModifyExpressionValue(method = {"<init>", "loadAdditional"}, require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/NonNullList;withSize(ILjava/lang/Object;)Lnet/minecraft/core/NonNullList;"))
    private NonNullList<ItemStack> gdynworld$observe(NonNullList<ItemStack> slots) {
        return slots.getClass() == NonNullList.class && GdynServerConfig.reactiveOptimization()
                ? ReactiveHopper.observe(slots) : slots;
    }

    @Override public boolean gdynworld$knownEmpty() {
        return items instanceof ReactiveHopper.Inventory s && s.gdynworld$vacant()
                && ((Object)this).getClass() == HopperBlockEntity.class
                && ((HopperBlockEntity)(Object)this).getLootTable() == null && GdynServerConfig.reactiveOptimization();
    }

    @WrapOperation(method = "tryMoveItems", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;isEmpty()Z"))
    private static boolean gdynworld$empty(HopperBlockEntity self, Operation<Boolean> vanilla) {
        return ((ReactiveHopper)self).gdynworld$knownEmpty() || vanilla.call(self);
    }

    @WrapOperation(method = "tryMoveItems", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;inventoryFull()Z"))
    private static boolean gdynworld$full(HopperBlockEntity self, Operation<Boolean> vanilla) {
        return !((ReactiveHopper)self).gdynworld$knownEmpty() && vanilla.call(self);
    }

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

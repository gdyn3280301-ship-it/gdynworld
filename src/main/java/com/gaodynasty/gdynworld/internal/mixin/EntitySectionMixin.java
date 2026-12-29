package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.entity.Hard;
import com.gaodynasty.gdynworld.internal.entity.Sift;
import com.gaodynasty.gdynworld.internal.entity.Stores;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 数着段里有几个可能挡路的、几个漏斗能拿的，见 {@link Sift}。 */
@Mixin(EntitySection.class)
public abstract class EntitySectionMixin<T extends EntityAccess> {
    @Unique private int gdynworld$hard, gdynworld$stores;
    @Unique private int gdynworld$items, gdynworld$players;

    // Vanilla creates and maintains a class-specific list even on the first negative
    // query. Keep empty sections out of that path for item vacuuming and player sensors.
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(
            method = "getEntities(Lnet/minecraft/world/level/entity/EntityTypeTest;Lnet/minecraft/world/phys/AABB;Lnet/minecraft/util/AbortableIterationConsumer;)Lnet/minecraft/util/AbortableIterationConsumer$Continuation;",
            require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/ClassInstanceMultiMap;find(Ljava/lang/Class;)Ljava/util/Collection;"))
    private java.util.Collection<?> gdynworld$typed(net.minecraft.util.ClassInstanceMultiMap<?> storage, Class<?> type,
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<java.util.Collection<?>> vanilla) {
        if ((type == net.minecraft.world.entity.item.ItemEntity.class && gdynworld$items == 0
                || (type == net.minecraft.world.entity.player.Player.class || type == net.minecraft.server.level.ServerPlayer.class)
                && gdynworld$players == 0) && com.gaodynasty.gdynworld.internal.config.GdynServerConfig.reactiveOptimization())
            return java.util.List.of();
        return vanilla.call(storage, type);
    }

    @Inject(method = "add", at = @At("HEAD"))
    private void gdynworld$in(T entity, CallbackInfo ci) {
        if (Hard.counts(entity)) gdynworld$hard++;
        if (Stores.counts(entity)) gdynworld$stores++;
        if (entity instanceof net.minecraft.world.entity.item.ItemEntity) gdynworld$items++;
        if (entity instanceof net.minecraft.world.entity.player.Player) gdynworld$players++;
    }

    @Inject(method = "remove", at = @At("RETURN"))
    private void gdynworld$out(T entity, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ()) return;
        if (Hard.counts(entity)) gdynworld$hard--;
        if (Stores.counts(entity)) gdynworld$stores--;
        if (entity instanceof net.minecraft.world.entity.item.ItemEntity) gdynworld$items--;
        if (entity instanceof net.minecraft.world.entity.player.Player) gdynworld$players--;
    }

    @Inject(method = "getEntities(Lnet/minecraft/world/phys/AABB;Lnet/minecraft/util/AbortableIterationConsumer;)Lnet/minecraft/util/AbortableIterationConsumer$Continuation;", at = @At("HEAD"), cancellable = true)
    private void gdynworld$skip(AABB box, AbortableIterationConsumer<T> out, CallbackInfoReturnable<AbortableIterationConsumer.Continuation> cir) {
        int only = Sift.only();
        if (only != 0 && (only == Sift.BLOCKING ? gdynworld$hard : gdynworld$stores) == 0) cir.setReturnValue(AbortableIterationConsumer.Continuation.CONTINUE);
    }
}

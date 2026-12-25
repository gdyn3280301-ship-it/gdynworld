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

    @Inject(method = "add", at = @At("HEAD"))
    private void gdynworld$in(T entity, CallbackInfo ci) {
        if (Hard.counts(entity)) gdynworld$hard++;
        if (Stores.counts(entity)) gdynworld$stores++;
    }

    @Inject(method = "remove", at = @At("RETURN"))
    private void gdynworld$out(T entity, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ()) return;
        if (Hard.counts(entity)) gdynworld$hard--;
        if (Stores.counts(entity)) gdynworld$stores--;
    }

    @Inject(method = "getEntities(Lnet/minecraft/world/phys/AABB;Lnet/minecraft/util/AbortableIterationConsumer;)Lnet/minecraft/util/AbortableIterationConsumer$Continuation;", at = @At("HEAD"), cancellable = true)
    private void gdynworld$skip(AABB box, AbortableIterationConsumer<T> out, CallbackInfoReturnable<AbortableIterationConsumer.Continuation> cir) {
        int only = Sift.only();
        if (only != 0 && (only == Sift.BLOCKING ? gdynworld$hard : gdynworld$stores) == 0) cir.setReturnValue(AbortableIterationConsumer.Continuation.CONTINUE);
    }
}

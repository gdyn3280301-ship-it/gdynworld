package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.portal.Holes;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 头探在传送门口，不算闷在墙里。 */
@Mixin(Entity.class)
public class EntityWallMixin {
    @Inject(method = "isInWall", at = @At("RETURN"), cancellable = true)
    private void gdynworld$doorway(CallbackInfoReturnable<Boolean> ci) {
        if (ci.getReturnValueZ() && Holes.clear((Entity) (Object) this)) ci.setReturnValue(false);
    }
}

package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.control.ControlHover;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Reuses vanilla's glowing outline for the NPC under the cursor in control mode (client only, no entity data touched). */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Inject(method = "shouldEntityAppearGlowing", at = @At("HEAD"), cancellable = true)
    private void gdynworld$outlineHovered(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (ControlHover.isHovered(entity)) {
            cir.setReturnValue(true);
        }
    }
}

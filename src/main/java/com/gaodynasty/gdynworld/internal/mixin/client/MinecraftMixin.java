package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.control.ControlHover;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 重新使用原版的发光轮廓 NPC 在控制模式下的光标下(仅客户，没有触碰实体数据)。 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Inject(method = "shouldEntityAppearGlowing", at = @At("HEAD"), cancellable = true)
    private void gdynworld$outlineHovered(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (ControlHover.isHovered(entity)) {
            cir.setReturnValue(true);
        }
    }
}

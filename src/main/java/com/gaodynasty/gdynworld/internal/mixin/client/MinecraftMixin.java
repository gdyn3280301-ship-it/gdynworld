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
    /** 镜片里的第二份画面往自己的图上画。 */
    @com.llamalad7.mixinextras.injector.ModifyReturnValue(method = "getMainRenderTarget", at = @At("RETURN"))
    private com.mojang.blaze3d.pipeline.RenderTarget gdynworld$zoomTarget(com.mojang.blaze3d.pipeline.RenderTarget original) {
        return com.gaodynasty.gdynworld.internal.client.fx.ZoomPass.target(com.gaodynasty.gdynworld.internal.client.fx.Resolution.target(original));
    }

    /** 窗口在后台时少画几帧。 */
    @com.llamalad7.mixinextras.injector.ModifyReturnValue(method = "getFramerateLimit", at = @At("RETURN"))
    private int gdynworld$idle(int original) {
        return Math.min(original, com.gaodynasty.gdynworld.internal.client.RenderMode.idleLimit());
    }

    @Inject(method = "shouldEntityAppearGlowing", at = @At("HEAD"), cancellable = true)
    private void gdynworld$outlineHovered(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (ControlHover.isHovered(entity)) {
            cir.setReturnValue(true);
        }
    }
}

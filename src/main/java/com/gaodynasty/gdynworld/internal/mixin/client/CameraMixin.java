package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.control.ControlCamera;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 将渲染摄像机放置在 RTS 摄像机上，而控制模式正在运行。 摄像机实体会保留播放器，因此服务器、 块跟踪和所有其它东西都会继续正常地处理此机体。 标记摄像机的脱落会像第三人称一样使播放器的身体变成原版。
 */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow
    private boolean detached;

    @Shadow
    protected abstract void setPosition(Vec3 pos);

    @Shadow
    protected abstract void setRotation(float yRot, float xRot, float roll);

    @Inject(method = "setup", at = @At("TAIL"))
    private void gdynworld$applyControlCamera(BlockGetter level, Entity entity, boolean detached,
                                              boolean thirdPersonReverse, float partialTick, CallbackInfo ci) {
        if (!ControlCamera.isActive()) {
            return;
        }
        ControlCamera.updateFrame();
        this.setRotation(ControlCamera.yaw(), ControlCamera.pitch(), 0.0F);
        this.setPosition(ControlCamera.position());
        // 只需摄像机清除身体 (在放大时避免看到头部内部)
        this.detached = ControlCamera.shouldRenderBody();
    }
}

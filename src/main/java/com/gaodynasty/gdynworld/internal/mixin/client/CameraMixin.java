package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.api.script.client.ClientCamera;
import com.gaodynasty.gdynworld.internal.client.control.ControlCamera;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 渲染摄像机挂点：支持 RTS 控制模式自由镜头，以及第三人称背视角下由脚本驱动的平滑局部偏移（如 PUBG 过肩瞄准视角，带防穿墙碰撞）。
 */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow
    private boolean detached;

    @Shadow
    private Vec3 position;

    @Shadow
    @Final
    private Vector3f forwards;

    @Shadow
    @Final
    private Vector3f up;

    @Shadow
    @Final
    private Vector3f left;

    @Shadow
    protected abstract void setPosition(Vec3 pos);

    @Shadow
    protected abstract void setRotation(float yRot, float xRot, float roll);

    /** 人已经过了门、镜头还在门这边：退回去画，过门那一下就看不出来。 */
    @org.spongepowered.asm.mixin.Unique
    private void gdynworld$portal(Entity entity, float partialTick) {
        if (entity == null || com.gaodynasty.gdynworld.internal.client.portal.ClientDoors.all().isEmpty()) return;
        var self = (Camera) (Object) this;
        var slide = com.gaodynasty.gdynworld.internal.client.portal.ClientDoors.slide();
        float lean = com.gaodynasty.gdynworld.internal.client.portal.ClientDoors.roll();
        var from = entity.getEyePosition().add(slide);
        if (slide != Vec3.ZERO) this.setPosition(this.position.add(slide));
        if (lean != 0) this.setRotation(self.getYRot(), self.getXRot(), self.getRoll() + lean);
        for (int i = 0; i < com.gaodynasty.gdynworld.internal.portal.Doors.CHAIN; i++) {
            var door = com.gaodynasty.gdynworld.internal.client.portal.ClientDoors.behind(from, this.position);
            var out = door == null ? null : com.gaodynasty.gdynworld.internal.client.portal.ClientDoors.exit(com.gaodynasty.gdynworld.internal.client.portal.ClientDoors.shown(), door);
            if (out == null) return;
            var way = new com.gaodynasty.gdynworld.internal.portal.Way(door, out);
            from = way.point(door.hit(door, from, this.position));
            float[] look = way.look(self.getYRot(), self.getXRot(), self.getRoll());
            this.setRotation(look[0], look[1], look[2]);
            this.setPosition(way.point(this.position));
        }
    }

    @Inject(method = "setup", at = @At("TAIL"))
    private void gdynworld$applyControlCamera(BlockGetter level, Entity entity, boolean detached,
                                              boolean thirdPersonReverse, float partialTick, CallbackInfo ci) {
        if (ControlCamera.isActive()) {
            ControlCamera.updateFrame();
            this.setRotation(ControlCamera.yaw(), ControlCamera.pitch(), 0.0F);
            this.setPosition(ControlCamera.position());
            // 只需摄像机清除身体 (在放大时避免看到头部内部)
            this.detached = ControlCamera.shouldRenderBody();
            return;
        }
        var vehicle = detached && entity != null ? com.gaodynasty.gdynworld.internal.client.physics.VehicleCamera.view(entity, ((Camera) (Object) this).getYRot(), entity.getViewXRot(partialTick), partialTick) : null;
        if (vehicle != null) {
            this.setRotation(vehicle.yaw(), vehicle.pitch(), 0.0F);
            this.setPosition(vehicle.at());
        }
        gdynworld$portal(entity, partialTick);
        if (vehicle != null) return;
        // 第三人称背视角局部相机偏移（PUBG 过肩瞄准等）
        if (!detached || thirdPersonReverse || entity == null || level == null) {
            return;
        }
        double[] off = ClientCamera.sampleOffset();
        if (off == null) {
            return;
        }
        // left 指向镜头左侧，因此向右偏移为 -left
        double right = off[0], upShift = off[1], forward = off[2];
        Vec3 desired = this.position
                .add(-this.left.x() * right, -this.left.y() * right, -this.left.z() * right)
                .add(this.up.x() * upShift, this.up.y() * upShift, this.up.z() * upShift)
                .add(this.forwards.x() * forward, this.forwards.y() * forward, this.forwards.z() * forward);

        // 从玩家眼位向目标过肩机位做防穿墙检测，贴墙时自动内收不穿模
        Vec3 pivot = entity.getEyePosition(partialTick);
        Vec3 delta = desired.subtract(pivot);
        double dist = delta.length();
        if (dist > 1e-4) {
            HitResult hit = level.clip(new ClipContext(pivot, desired,
                    ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, entity));
            if (hit.getType() != HitResult.Type.MISS) {
                double hitDist = hit.getLocation().distanceTo(pivot);
                double safeDist = Math.max(0.15, hitDist - 0.18);
                if (safeDist < dist) {
                    desired = pivot.add(delta.scale(safeDist / dist));
                }
            }
        }
        this.setPosition(desired);
    }
}

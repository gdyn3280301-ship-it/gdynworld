package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.control.ControlCamera;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.physics.seat.SeatEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * 可选：在船上、车里时镜头跟着歪。前后仰是真的转玩家的视线（准星照样指哪打哪），左右歪只歪画面。
 * 「上」慢慢跟过去，甲板的小抖动不会传到镜头上；下了船再慢慢回正。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ClientTilt {
    private static final Vec3 UP = new Vec3(0, 1, 0);
    /** 多少秒跟上大半；最多歪到多少度，翻过来的船不跟。 */
    private static final double LAG = 0.18, MOST = Math.toRadians(70);

    private static Vec3 up = UP;
    /** 坐在车里时车的「上」：只让画面跟着左右歪，视线不动，不然开飞机时机头一抬视线也抬，越抬越高。 */
    private static Vec3 seat = UP;
    private static long last;
    private static Entity who;

    private ClientTilt() {}

    /** 镜头现在当哪边是上。 */
    public static Vec3 up() {
        return up;
    }

    @SubscribeEvent
    static void frame(RenderFrameEvent.Pre event) {
        long now = System.nanoTime();
        double dt = Math.clamp((now - last) / 1e9, 0, 0.1);
        last = now;
        var mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p != who) {
            who = p;
            up = seat = UP;
        }
        if (p == null || mc.isPaused() || p.isSleeping()) return;
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        Vec3 sway = p.getVehicle() instanceof SeatEntity s ? leaning(s.net(), partial, VehicleCamera.lean()) : UP;
        if (sway != UP || seat != UP) {
            seat = seat.lerp(sway, 1 - Math.exp(-dt / 0.08)).normalize();
            if (sway == UP && seat.y > 0.99999) seat = UP;
        }
        Vec3 want = GdynClientConfig.shipView() == 0 ? UP : want(p, partial);
        if (want == UP && up == UP) return;
        Vec3 next = up.lerp(want, 1 - Math.exp(-dt / LAG)).normalize();
        if (want == UP && next.y > 0.99999) next = UP;
        Vec3 axis = up.cross(next);
        double sin = axis.length();
        if (sin > 1e-7) {
            // 「上」转了多少，视线跟着转多少
            Vec3 a = axis.scale(1 / sin), v = p.getViewVector(1), to = v.scale(up.dot(next)).add(a.cross(v).scale(sin)).add(a.scale(a.dot(v) * (1 - up.dot(next))));
            float pitch = (float) -Math.toDegrees(Math.asin(Math.clamp(to.y, -1, 1))) - p.getXRot(), yaw = 0;
            if (to.x * to.x + to.z * to.z > 1e-3) yaw = net.minecraft.util.Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-to.x, to.z)) - p.getYRot());
            p.setXRot(p.getXRot() + pitch);
            p.xRotO += pitch;
            p.setYRot(p.getYRot() + yaw);
            p.yRotO += yaw;
            // 原版手部用视线与摆动角的差值，换参考系时四个历史量要一起旋转。
            p.xBob += pitch;
            p.xBobO += pitch;
            p.yBob += yaw;
            p.yBobO += yaw;
        }
        up = next;
    }

    private static Vec3 want(LocalPlayer p, float partial) {
        return leaning(p.isPassenger() ? -1 : ClientRiders.underfoot(p), partial, GdynClientConfig.shipView() / 100.0);
    }

    private static Vec3 leaning(int body, float partial, double much) {
        if (much <= 0) return UP;
        var pose = body < 0 ? null : ClientBodies.shown(body, partial);
        if (pose == null) return UP;
        Vec3 u = pose.rotate(UP);
        double angle = Math.acos(Math.clamp(u.y, -1, 1)), flat = Math.sqrt(u.x * u.x + u.z * u.z);
        if (angle < 0.002 || flat < 1e-4) return UP;
        // 快翻过去的时候反而回正，不然来回甩
        double lean = Math.min(angle, MOST) * Math.clamp((Math.PI - angle) / 0.8, 0, 1) * much, k = Math.sin(lean) / flat;
        return new Vec3(u.x * k, Math.cos(lean), u.z * k);
    }

    private static boolean plain() {
        return up == UP && seat == UP || ControlCamera.isActive() || Minecraft.getInstance().getCameraEntity() != who;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void angles(ViewportEvent.ComputeCameraAngles event) {
        if (!plain()) event.setRoll(event.getRoll() + (float) Math.toDegrees(roll(event.getYaw(), event.getPitch())));
    }

    /** 这样看出去，画面要歪多少，「上」才在屏幕正上方。快和「上」平行时慢慢不歪。 */
    private static double roll(float yaw, float pitch) {
        Vec3 look = Vec3.directionFromRotation(pitch, yaw), top = Vec3.directionFromRotation(pitch - 90, yaw), right = look.cross(top);
        Vec3 u = seat == UP ? up : seat;
        double x = u.dot(right), y = u.dot(top);
        return Math.atan2(x, y) * Math.clamp(Math.sqrt(x * x + y * y) * 4, 0, 1);
    }

    /** 画面歪着时鼠标往屏幕哪边推，视线就往屏幕哪边走。返回换算后的（横，竖）。 */
    public static double[] mouse(LocalPlayer p, double x, double y) {
        if (plain()) return new double[]{x, y};
        double r = roll(p.getYRot(), p.getXRot()), c = Math.cos(r), s = Math.sin(r);
        return new double[]{x * c - y * s, x * s + y * c};
    }
}

package com.gaodynasty.gdynworld.internal.client.control;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * RTS 摄像机的客户端状态。
 * <p>
 * 摄像头在地面上的焦点点上轨道。输入只改变了<em>target</em>值。每一个图片中，当前的值轻松地朝着目标，从而在进入控制模式时提供了平稳的panning/zooming/rotating和放大动画。
 * <p>
 * 摄像机和焦点之间的建筑物和山丘是允许的 (不推进).唯一的限制是摄像机永远不会下地形：如果它愿意的话，它会在自己的位置上平稳地抬起表面。
 * <p>
 * 焦点高度跟随地形平滑的平均值，比水平运动慢，因此在不均匀的地面上泛射不会使景色波浪。
 * <p>
 * 玩家的身体保持在它所在的地方 (它仍然可以受伤).重点是紧缩到身体周围的有效视距离，所以摄像头从来没有离开服务器已经发送给这个客户端的 区块。
 */
public final class ControlCamera {
    private static final float DEFAULT_PITCH = 55.0F;
    private static final float MIN_PITCH = 15.0F;
    private static final float TOP_DOWN_PITCH = 90.0F;
    private static final double DEFAULT_DISTANCE = 42.0;
    private static final double MIN_DISTANCE = 8.0;
    private static final double MAX_DISTANCE = 150.0;
    /**
     * 视野狭窄，就像游戏的RTS. 在正常宽的FOV下，屏幕边缘附近的单元看起来像从上方看来倾向于外面。
     */
    static final double CONTROL_FOV = 38.0;
    /** 缓动速度，以每秒为单位。数值越高，过渡越快。 */
    private static final double SMOOTHING = 12.0;
    private static final double HEIGHT_SMOOTHING = 3.0;
    private static final double LIFT_UP = 20.0;
    private static final double LIFT_DOWN = 4.0;
    /** 摄像机必须保持在地面上的距离。 */
    private static final double GROUND_CLEARANCE = 1.0;
    /** 接下来的样本的地形 5x5格式，距离这么多块 (通过缩放扩展). */
    private static final double TERRAIN_SAMPLE_MIN_SPACING = 2.0;
    /** 在摄像机到焦点距离以下，身体没有被画出来，所以我们永远不会看到头部的内部。 */
    private static final double BODY_HIDE_DISTANCE = 2.5;
    private static final double ZOOM_STEP = 0.88;
    private static final double ROTATE_DEG_PER_PIXEL = 0.25;

    private static boolean active;

    private static double targetX, targetY, targetZ, targetDistance;
    private static float targetYaw, targetPitch;
    /** 在下面的视野上，可以回来。 */
    private static float pitchBeforeTopDown = DEFAULT_PITCH;

    private static double curX, curY, curZ, curDistance;
    private static float curYaw, curPitch;
    /** 增加了额外的高度，使得摄像机保持在地面上。 */
    private static double lift;
    /** 现行 FOV,在进入时从玩家的 FOV到 {@link #CONTROL_FOV}减轻。 */
    private static double curFov = 70.0;

    private static long lastFrameNanos;
    private static Vec3 position = Vec3.ZERO;

    private ControlCamera() {}

    public static boolean isActive() {
        return active;
    }

    static void enter(LocalPlayer player) {
        targetX = player.getX();
        targetY = player.getY();
        targetZ = player.getZ();
        targetYaw = player.getYRot();
        targetPitch = DEFAULT_PITCH;
        pitchBeforeTopDown = DEFAULT_PITCH;
        targetDistance = DEFAULT_DISTANCE;

        // 开始从玩家的眼睛，让过渡从第一人轻松。
        Vec3 eye = player.getEyePosition();
        curX = eye.x;
        curY = eye.y;
        curZ = eye.z;
        curYaw = player.getYRot();
        curPitch = player.getXRot();
        curDistance = 0.0;
        lift = 0.0;
        curFov = Minecraft.getInstance().options.fov().get();

        position = eye;
        lastFrameNanos = Util.getNanos();
        active = true;
    }

    static void exit() {
        active = false;
    }

    /** 摄像机 Mixin 在设置摄像机位置前每渲染帧调用一次。 */
    public static void updateFrame() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (!active || player == null || mc.level == null) {
            return;
        }

        long now = Util.getNanos();
        double dt = Math.min((now - lastFrameNanos) / 1.0E9, 0.1);
        lastFrameNanos = now;

        clampToViewDistance(mc, player);
        followTerrain(mc.level);

        double k = ease(SMOOTHING, dt);
        curX += (targetX - curX) * k;
        curZ += (targetZ - curZ) * k;
        curY += (targetY - curY) * ease(HEIGHT_SMOOTHING, dt);
        curDistance += (targetDistance - curDistance) * k;
        curYaw += Mth.wrapDegrees(targetYaw - curYaw) * (float) k;
        curPitch += (targetPitch - curPitch) * (float) k;
        curFov += (CONTROL_FOV - curFov) * k;

        Vec3 forward = Vec3.directionFromRotation(curPitch, curYaw);
        Vec3 desired = new Vec3(curX, curY, curZ).subtract(forward.scale(curDistance));

        // 永远不要在地形下：抬起 (不要推进),快速上升，慢慢下降。
        double needed = 0.0;
        double surface = surfaceHeight(mc.level, desired.x, desired.z);
        if (!Double.isNaN(surface)) {
            needed = Math.max(0.0, surface + GROUND_CLEARANCE - desired.y);
        }
        lift += (needed - lift) * ease(needed > lift ? LIFT_UP : LIFT_DOWN, dt);

        position = desired.add(0.0, lift, 0.0);
    }

    public static Vec3 position() {
        return position;
    }

    /** 摄像机看的地面点。 */
    public static Vec3 focus() {
        return new Vec3(curX, curY, curZ);
    }

    /** 在控制模式下听到声音的地方： */
    public static Vec3 listenerPosition() {
        return new Vec3(curX, curY + 2.0, curZ);
    }

    public static float yaw() {
        return curYaw;
    }

    public static float pitch() {
        return curPitch;
    }

    public static double fov() {
        return curFov;
    }

    public static boolean shouldRenderBody() {
        return curDistance > BODY_HIDE_DISTANCE;
    }

    static boolean isTopDown() {
        return targetPitch >= TOP_DOWN_PITCH - 0.01F;
    }

    /** 在直视线和之前的音调之间切换。缓解完成过渡。 */
    static void toggleTopDown() {
        if (isTopDown()) {
            targetPitch = pitchBeforeTopDown;
        } else {
            pitchBeforeTopDown = targetPitch;
            targetPitch = TOP_DOWN_PITCH;
        }
    }

    /** 滑动摄像头，以观察一个点 (e.g.点击单位肖像). */
    static void focusOn(Vec3 point) {
        targetX = point.x;
        targetZ = point.z;
    }

    /**
     * 拖到板：在线索下面的地面跟随鼠标。
     *
     * @param dx 横向拖动，与 {@code screenHeight}相同的单位
     * @param dy 垂直拖动
     * @param screenHeight 屏幕高度
     */
    static void pan(double dx, double dy, double screenHeight) {
        double fov = Math.toRadians(curFov);
        double distance = Math.max(curDistance, MIN_DISTANCE);
        double worldPerPixel = 2.0 * distance * Math.tan(fov / 2.0) / Math.max(screenHeight, 1.0);
        // 运动在地面上是因为球场的缩短。
        double forwardPerPixel = worldPerPixel / Math.max(Math.sin(Math.toRadians(curPitch)), 0.2);

        double yaw = Math.toRadians(curYaw);
        double forwardX = -Math.sin(yaw), forwardZ = Math.cos(yaw);
        double rightX = -Math.cos(yaw), rightZ = -Math.sin(yaw);

        targetX += -rightX * dx * worldPerPixel + forwardX * dy * forwardPerPixel;
        targetZ += -rightZ * dx * worldPerPixel + forwardZ * dy * forwardPerPixel;
    }

    /** 拖动鼠标绕焦点转动摄像机。往右拖向右转，往下拖则进一步向下看。 */
    static void rotate(double dx, double dy) {
        targetYaw += (float) (dx * ROTATE_DEG_PER_PIXEL);
        targetPitch = Mth.clamp(targetPitch + (float) (dy * ROTATE_DEG_PER_PIXEL), MIN_PITCH, TOP_DOWN_PITCH);
    }

    /** 通过滚动到放大，正面滚动放大。 */
    static void zoom(double scroll) {
        targetDistance = Mth.clamp(targetDistance * Math.pow(ZOOM_STEP, scroll), MIN_DISTANCE, MAX_DISTANCE);
    }

    private static double ease(double speed, double dt) {
        return 1.0 - Math.exp(-speed * dt);
    }

    private static void clampToViewDistance(Minecraft mc, LocalPlayer player) {
        double maxRadius = Math.max(16.0, (mc.options.getEffectiveRenderDistance() - 2) * 16.0);
        double dx = targetX - player.getX();
        double dz = targetZ - player.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        if (dist > maxRadius) {
            double scale = maxRadius / dist;
            targetX = player.getX() + dx * scale;
            targetZ = player.getZ() + dz * scale;
        }
    }

    /**
     * 保持在地形表面的重点，平均在5x5格式上，所以单个树木，墙壁或块阶段不会使摄像头滚动。
     */
    private static void followTerrain(ClientLevel level) {
        double spacing = Math.max(TERRAIN_SAMPLE_MIN_SPACING, targetDistance / 10.0);
        double sum = 0.0;
        int count = 0;
        for (int i = -2; i <= 2; i++) {
            for (int j = -2; j <= 2; j++) {
                double h = surfaceHeight(level, targetX + i * spacing, targetZ + j * spacing);
                if (!Double.isNaN(h)) {
                    sum += h;
                    count++;
                }
            }
        }
        if (count > 0) {
            targetY = sum / count;
        }
    }

    /** 返回该列地形的顶部高度。客户端尚未加载该区块时返回 NaN。 */
    private static double surfaceHeight(ClientLevel level, double x, double z) {
        int bx = Mth.floor(x);
        int bz = Mth.floor(z);
        if (!level.getChunkSource().hasChunk(bx >> 4, bz >> 4)) {
            return Double.NaN;
        }
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
    }
}

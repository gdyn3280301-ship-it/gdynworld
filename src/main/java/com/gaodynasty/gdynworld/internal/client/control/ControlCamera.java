package com.gaodynasty.gdynworld.internal.client.control;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Client-side state of the RTS camera.
 * <p>
 * The camera orbits a focus point on the ground. Input only changes the <em>target</em>
 * values; every frame the current values ease toward the targets, which gives smooth
 * panning/zooming/rotating and the zoom-out animation when entering control mode.
 * <p>
 * Buildings and hills between the camera and the focus are allowed (no pushing in). The only
 * constraint is that the camera never goes under the terrain: if it would, it is lifted above
 * the surface at its own position, smoothly.
 * <p>
 * The focus height follows a smoothed average of the terrain, slower than horizontal movement,
 * so panning over uneven ground doesn't make the view bob.
 * <p>
 * The player's body stays where it is (it can still be hurt). The focus is clamped to the
 * effective view distance around the body so the camera never leaves the chunks the server
 * already sends to this client. Fog-of-war based range comes later.
 */
public final class ControlCamera {
    private static final float DEFAULT_PITCH = 55.0F;
    private static final float MIN_PITCH = 15.0F;
    private static final float TOP_DOWN_PITCH = 90.0F;
    private static final double DEFAULT_DISTANCE = 42.0;
    private static final double MIN_DISTANCE = 8.0;
    private static final double MAX_DISTANCE = 150.0;
    /**
     * Narrow "telephoto" field of view, like RTS games. With the normal wide FOV, units near the
     * screen edges look like they lean outward when seen from above.
     */
    static final double CONTROL_FOV = 38.0;
    /** Easing speeds, 1/second. Higher = snappier. */
    private static final double SMOOTHING = 12.0;
    private static final double HEIGHT_SMOOTHING = 3.0;
    private static final double LIFT_UP = 20.0;
    private static final double LIFT_DOWN = 4.0;
    /** How far above the ground the camera must stay. */
    private static final double GROUND_CLEARANCE = 1.0;
    /** Terrain following samples a 5x5 grid this many blocks apart (scaled up with zoom). */
    private static final double TERRAIN_SAMPLE_MIN_SPACING = 2.0;
    /** Below this camera-to-focus distance the body is not drawn, so we never see the inside of the head. */
    private static final double BODY_HIDE_DISTANCE = 2.5;
    private static final double ZOOM_STEP = 0.88;
    private static final double ROTATE_DEG_PER_PIXEL = 0.25;

    private static boolean active;

    private static double targetX, targetY, targetZ, targetDistance;
    private static float targetYaw, targetPitch;
    /** Pitch to return to when leaving top-down view. */
    private static float pitchBeforeTopDown = DEFAULT_PITCH;

    private static double curX, curY, curZ, curDistance;
    private static float curYaw, curPitch;
    /** Extra height added so the camera stays above ground. */
    private static double lift;
    /** Current FOV, eased from the player's FOV to {@link #CONTROL_FOV} when entering. */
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

        // Start exactly at the player's eyes so the transition eases out of first person.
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

    /** Called once per rendered frame from the camera mixin, before the camera is placed. */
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

        // Never under the terrain: lift (not push in), fast up, slowly back down.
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

    /** The ground point the camera looks at. */
    public static Vec3 focus() {
        return new Vec3(curX, curY, curZ);
    }

    /** Where sounds are heard from in control mode: a little above the focus point. */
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

    /** Switches between straight-down view and the previous pitch; the easing does the transition. */
    static void toggleTopDown() {
        if (isTopDown()) {
            targetPitch = pitchBeforeTopDown;
        } else {
            pitchBeforeTopDown = targetPitch;
            targetPitch = TOP_DOWN_PITCH;
        }
    }

    /** Glides the camera to look at a point (e.g. when clicking a unit portrait). */
    static void focusOn(Vec3 point) {
        targetX = point.x;
        targetZ = point.z;
    }

    /**
     * Drag-to-pan: the ground under the cursor follows the mouse.
     *
     * @param dx           horizontal drag, in the same unit as {@code screenHeight}
     * @param dy           vertical drag
     * @param screenHeight screen height
     */
    static void pan(double dx, double dy, double screenHeight) {
        double fov = Math.toRadians(curFov);
        double distance = Math.max(curDistance, MIN_DISTANCE);
        double worldPerPixel = 2.0 * distance * Math.tan(fov / 2.0) / Math.max(screenHeight, 1.0);
        // Moving along the ground is foreshortened by the pitch.
        double forwardPerPixel = worldPerPixel / Math.max(Math.sin(Math.toRadians(curPitch)), 0.2);

        double yaw = Math.toRadians(curYaw);
        double forwardX = -Math.sin(yaw), forwardZ = Math.cos(yaw);
        double rightX = -Math.cos(yaw), rightZ = -Math.sin(yaw);

        targetX += -rightX * dx * worldPerPixel + forwardX * dy * forwardPerPixel;
        targetZ += -rightZ * dx * worldPerPixel + forwardZ * dy * forwardPerPixel;
    }

    /** Drag-to-rotate around the focus point. Drag right turns right, drag down looks further down. */
    static void rotate(double dx, double dy) {
        targetYaw += (float) (dx * ROTATE_DEG_PER_PIXEL);
        targetPitch = Mth.clamp(targetPitch + (float) (dy * ROTATE_DEG_PER_PIXEL), MIN_PITCH, TOP_DOWN_PITCH);
    }

    /** Scroll-to-zoom. Positive scroll zooms in. */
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
     * Keeps the focus on the terrain surface, averaged over a 5x5 grid so single trees, walls
     * or block steps don't make the camera bob. The grid widens when zoomed out.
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

    /** Top of the terrain at a column, or NaN if that chunk isn't loaded on this client. */
    private static double surfaceHeight(ClientLevel level, double x, double z) {
        int bx = Mth.floor(x);
        int bz = Mth.floor(z);
        if (!level.getChunkSource().hasChunk(bx >> 4, bz >> 4)) {
            return Double.NaN;
        }
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
    }
}

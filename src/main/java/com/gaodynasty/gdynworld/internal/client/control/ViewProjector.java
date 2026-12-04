package com.gaodynasty.gdynworld.internal.client.control;

import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * 在 GUI (屏幕) 坐标和世界空间之间转换，使用最后一个渲染框架的矩阵。 捕获自 {@code RenderLevelStageEvent}。
 */
public final class ViewProjector {
    private static final Matrix4f projection = new Matrix4f();
    private static final Matrix4f inverseProjection = new Matrix4f();
    private static final Quaternionf rotation = new Quaternionf();
    private static final Quaternionf inverseRotation = new Quaternionf();
    private static Vec3 cameraPos = Vec3.ZERO;
    private static boolean captured;

    private ViewProjector() {}

    static void capture(Matrix4f projectionMatrix, Camera camera) {
        projection.set(projectionMatrix);
        projection.invert(inverseProjection);
        rotation.set(camera.rotation());
        rotation.conjugate(inverseRotation);
        cameraPos = camera.getPosition();
        captured = true;
    }

    public static Vec3 cameraPosition() {
        return cameraPos;
    }

    /** 在给定的GUI点下，光线的世界空间单位方向。 */
    public static Vec3 rayDirection(double guiX, double guiY, int guiWidth, int guiHeight) {
        float ndcX = (float) (guiX / guiWidth * 2.0 - 1.0);
        float ndcY = (float) (1.0 - guiY / guiHeight * 2.0);
        Vector4f view = new Vector4f(ndcX, ndcY, 1.0F, 1.0F).mul(inverseProjection);
        Vector3f dir = new Vector3f(view.x / view.w, view.y / view.w, view.z / view.w).normalize();
        rotation.transform(dir);
        return new Vec3(dir.x, dir.y, dir.z);
    }

    /**
     * 将世界坐标投影为 GUI 坐标。
     *
     * @return {x,y},或null当点在摄像头后面，或没有被捕获到时
     */
    public static double[] toScreen(Vec3 world, int guiWidth, int guiHeight) {
        if (!captured) {
            return null;
        }
        Vector3f rel = new Vector3f(
                (float) (world.x - cameraPos.x),
                (float) (world.y - cameraPos.y),
                (float) (world.z - cameraPos.z));
        inverseRotation.transform(rel);
        Vector4f clip = new Vector4f(rel, 1.0F).mul(projection);
        if (clip.w <= 0.0F) {
            return null;
        }
        double ndcX = clip.x / clip.w;
        double ndcY = clip.y / clip.w;
        return new double[] {(ndcX + 1.0) / 2.0 * guiWidth, (1.0 - ndcY) / 2.0 * guiHeight};
    }
}

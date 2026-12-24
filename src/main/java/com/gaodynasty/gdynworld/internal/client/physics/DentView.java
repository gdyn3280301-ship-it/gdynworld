package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.gaodynasty.gdynworld.internal.physics.backend.Dents;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.Arrays;

/** 物体坐标里的坑换算成 GLB 文件自己的坐标，着色器直接拿去推顶点。 */
final class DentView {
    private static final int MOST = 8;

    private DentView() {}

    static float[] of(float[] all, ScriptModel m, Colliders.Pose at) {
        // 和 WorldDraw.glb、ClientModels.drawAttached 画的时候乘的一样：零件位置 · 翻转 · 偏移旋转缩放 · 根翻转
        var to = new Matrix4d();
        if (at != null) to.translate(at.position().x, at.position().y, at.position().z).rotate(new Quaterniond(at.rotation()));
        Vec3 p = m.offset(), r = m.rotation();
        to.rotateX(Math.PI).translate(p.x / 16, p.y / 16, p.z / 16)
                .rotate(new Quaterniond().rotationZYX(Math.toRadians(r.z), Math.toRadians(r.y), Math.toRadians(r.x))).scale(m.scale()).scale(1, -1, -1).invert();
        double k = 1 / m.scale();
        int n = all.length / Dents.SIZE;
        Integer[] order = new Integer[n];
        Arrays.setAll(order, i -> i);
        // 装得下就全要；太多时留最深的
        if (n > MOST) Arrays.sort(order, (a, b) -> Float.compare(all[b * Dents.SIZE + 7], all[a * Dents.SIZE + 7]));
        float[] out = new float[Math.min(n, MOST) * Dents.SIZE];
        var v = new Vector3d();
        for (int i = 0; i < out.length; i += Dents.SIZE) {
            int o = order[i / Dents.SIZE] * Dents.SIZE;
            to.transformPosition(v.set(all[o], all[o + 1], all[o + 2]));
            out[i] = (float) v.x; out[i + 1] = (float) v.y; out[i + 2] = (float) v.z;
            out[i + 3] = (float) (all[o + 3] * k);
            to.transformDirection(v.set(all[o + 4], all[o + 5], all[o + 6])).normalize();
            out[i + 4] = (float) v.x; out[i + 5] = (float) v.y; out[i + 6] = (float) v.z;
            out[i + 7] = (float) (all[o + 7] * k);
        }
        return out;
    }
}

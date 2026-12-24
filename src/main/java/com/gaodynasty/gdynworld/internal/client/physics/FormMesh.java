package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.internal.physics.solver.Form;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** 贴方块外观的球、胶囊、凸包：按碰撞形状画，不拉成方的。上下朝的面用方块的顶面贴图，其余用侧面的。 */
final class FormMesh {
    private static final Map<Form, FormMesh> ALL = new WeakHashMap<>();
    private static final int SLICES = 16, STACKS = 8;
    /** 每个顶点 8 个数：位置、法线、贴图里的位置；4 个一面。 */
    private float[] data;
    private boolean[] flat;

    static FormMesh of(Form f) {
        return ALL.computeIfAbsent(f, FormMesh::new);
    }

    private FormMesh(Form f) {
        List<float[]> out = new ArrayList<>();
        List<Boolean> caps = new ArrayList<>();
        if (f.faceCount() == 0) rounded(f, out, caps);
        else faces(f, out, caps);
        for (int i = 0; i < out.size(); i += 4) outward(out.subList(i, i + 4));
        data = new float[out.size() * 8];
        for (int i = 0; i < out.size(); i++) System.arraycopy(out.get(i), 0, data, i * 8, 8);
        flat = new boolean[caps.size()];
        for (int i = 0; i < flat.length; i++) flat[i] = caps.get(i);
    }

    /** 顶点按从外面看逆时针排，不然剔除背面时剩下的是里面。 */
    private static void outward(List<float[]> quad) {
        Vector3f n = new Vector3f(), sum = new Vector3f();
        for (int i = 0; i < 4; i++) {
            float[] a = quad.get(i), b = quad.get((i + 1) % 4);
            sum.add(new Vector3f(a[0], a[1], a[2]).cross(b[0], b[1], b[2]));
            n.add(a[3], a[4], a[5]);
        }
        if (sum.dot(n) < 0) java.util.Collections.reverse(quad);
    }

    private static void rounded(Form f, List<float[]> out, List<Boolean> caps) {
        int last = f.v.length - 3;
        Vector3f a = new Vector3f(f.v[0], f.v[1], f.v[2]), b = new Vector3f(f.v[last], f.v[last + 1], f.v[last + 2]);
        Vector3f up = last == 0 ? new Vector3f(0, 1, 0) : new Vector3f(b).sub(a).normalize();
        Vector3f side = Math.abs(up.y) > 0.9F ? new Vector3f(1, 0, 0) : new Vector3f(0, 1, 0);
        Vector3f u = side.cross(up, new Vector3f()).normalize(), w = up.cross(u, new Vector3f());
        // 从下往上一圈一圈，胶囊在中间多一圈直的
        int rows = last == 0 ? STACKS : STACKS + 1;
        for (int j = 0; j < rows; j++) for (int i = 0; i < SLICES; i++) {
            for (int k = 0; k < 4; k++) {
                int ii = i + (k == 1 || k == 2 ? 1 : 0), jj = j + (k >= 2 ? 1 : 0);
                boolean top = last != 0 && jj > STACKS / 2;
                double lat = Math.PI * ((top ? jj - 1 : jj) / (double) STACKS - 0.5), lon = -2 * Math.PI * ii / SLICES;
                Vector3f n = new Vector3f(up).mul((float) Math.sin(lat)).fma((float) (Math.cos(lat) * Math.cos(lon)), u).fma((float) (Math.cos(lat) * Math.sin(lon)), w);
                Vector3f p = new Vector3f(top ? b : a).fma(f.round, n);
                out.add(new float[]{p.x, p.y, p.z, n.x, n.y, n.z, (i % 4 + ii - i) / 4F, 1 - (j % 4 + jj - j) / 4F});
            }
            caps.add(false);
        }
    }

    private static void faces(Form f, List<float[]> out, List<Boolean> caps) {
        for (int i = 0; i < f.faceCount(); i++) {
            float[] n = f.face(i);
            int[] ring = f.loop(i);
            Vector3f normal = new Vector3f(n[0], n[1], n[2]);
            boolean cap = Math.abs(n[1]) > 0.7F;
            Vector3f u = (cap ? new Vector3f(1, 0, 0) : new Vector3f(0, 1, 0).cross(normal)).fma(cap ? -n[0] : 0, normal).normalize(), v = normal.cross(u, new Vector3f());
            float u0 = 1e9F, u1 = -1e9F, v0 = 1e9F, v1 = -1e9F;
            for (int p : ring) {
                float x = u.dot(f.v[p * 3], f.v[p * 3 + 1], f.v[p * 3 + 2]), y = v.dot(f.v[p * 3], f.v[p * 3 + 1], f.v[p * 3 + 2]);
                u0 = Math.min(u0, x); u1 = Math.max(u1, x); v0 = Math.min(v0, y); v1 = Math.max(v1, y);
            }
            float du = Math.max(1, u1 - u0), dv = Math.max(1, v1 - v0);   // 不到一格的不拉伸，按真实大小贴
            for (int k = 1; k + 1 < ring.length; k += 2) {
                int[] quad = {ring[0], ring[k], ring[k + 1], ring[Math.min(k + 2, ring.length - 1)]};
                for (int p : quad) {
                    float x = f.v[p * 3], y = f.v[p * 3 + 1], z = f.v[p * 3 + 2];
                    out.add(new float[]{x, y, z, n[0], n[1], n[2], (u.dot(x, y, z) - u0) / du, 1 - (v.dot(x, y, z) - v0) / dv});
                }
                caps.add(cap);
            }
        }
    }

    private static TextureAtlasSprite sprite(BlockState state, Direction side) {
        var model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        var quads = model.getQuads(state, side, RandomSource.create(42));
        return quads.isEmpty() ? model.getParticleIcon() : quads.getFirst().getSprite();
    }

    void draw(PoseStack stack, VertexConsumer to, BlockState state, int light) {
        var pose = stack.last();
        TextureAtlasSprite side = sprite(state, Direction.NORTH), top = sprite(state, Direction.UP);
        for (int i = 0; i < data.length; i += 8) {
            var s = flat[i / 32] ? top : side;
            to.addVertex(pose, data[i], data[i + 1], data[i + 2]).setColor(-1).setUv(s.getU(data[i + 6]), s.getV(data[i + 7]))
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, data[i + 3], data[i + 4], data[i + 5]);
        }
    }
}

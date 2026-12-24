package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.script.client.ClientDecor;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 把生物拆成一节一节：让原版渲染器照常画一遍，但画进自己的缓冲，记下每个面是哪个模型零件画的。
 * 转轴和朝向一样、又叠在一起的零件（皮肤外层、盔甲、毛）算同一节；不是模型零件画的（手里的东西）归最近的那一节。
 */
public final class LimbCapture {
    /** 正在抄。{@code ModelPart} 每画一节都要看它。 */
    public static boolean on;
    /** 一个顶点：位置 3、颜色、贴图 2、覆盖、亮度、法线 3。 */
    private static final int REC = 11, MOST = 16;

    private static final class Group {
        final @Nullable Object part;
        final Vector3f at = new Vector3f();
        final Quaternionf turn = new Quaternionf();
        final Map<RenderType, IntArrayList> faces = new LinkedHashMap<>();
        final Vector3f lo = new Vector3f(1e9F), hi = new Vector3f(-1e9F);

        Group(@Nullable Object part) {
            this.part = part;
        }

        /** 顶点还是相对生物脚下的，换到自己的坐标里算大小。 */
        void measure() {
            var back = new Quaternionf(turn).conjugate();
            var v = new Vector3f();
            for (var list : faces.values()) for (int o = 0; o < list.size(); o += REC) {
                read(list, o, v).sub(at).rotate(back);
                lo.min(v);
                hi.max(v);
            }
        }

        double volume() {
            return volume(lo, hi);
        }

        private static double volume(Vector3f lo, Vector3f hi) {
            return (double) Math.max(0, hi.x - lo.x) * Math.max(0, hi.y - lo.y) * Math.max(0, hi.z - lo.z);
        }

        boolean same(Group b) {
            if (at.distance(b.at) > 0.03 || Math.abs(turn.dot(b.turn)) < 0.9995) return false;
            double small = Math.min(volume(), b.volume()), big = Math.max(volume(), b.volume());
            return small < big * 0.2 || volume(new Vector3f(lo).max(b.lo), new Vector3f(hi).min(b.hi)) > small * 0.4;
        }

        /** 相对生物的一点离这一节有多远。 */
        double away(Vector3f p) {
            var v = new Vector3f(p).sub(at).rotate(new Quaternionf(turn).conjugate());
            double x = Math.max(0, Math.max(lo.x - v.x, v.x - hi.x)), y = Math.max(0, Math.max(lo.y - v.y, v.y - hi.y)), z = Math.max(0, Math.max(lo.z - v.z, v.z - hi.z));
            return Math.sqrt(x * x + y * y + z * z);
        }

        void take(Group b) {
            b.faces.forEach((type, list) -> faces.computeIfAbsent(type, k -> new IntArrayList()).addAll(list));
        }
    }

    private static final List<Group> GROUPS = new ArrayList<>();
    private static @Nullable Object inside;
    private static @Nullable Group now;

    private LimbCapture() {}

    /** {@code ModelPart} 开始画自己的盒子；已经在某一节里面的归那一节。 */
    public static void enter(Object part, PoseStack.Pose pose) {
        if (inside != null) return;
        inside = part;
        var g = new Group(part);
        var m = pose.pose();
        m.getTranslation(g.at);
        var x = new Vector3f(m.m00(), m.m01(), m.m02()).normalize();
        var y = new Vector3f(m.m10(), m.m11(), m.m12());
        y.sub(new Vector3f(x).mul(x.dot(y))).normalize();
        var z = new Vector3f(x).cross(y);   // 镜像过的也要一个真的旋转，顶点是按它反算的，画出来不变
        new Matrix3f(x, y, z).getNormalizedRotation(g.turn);
        for (Group old : GROUPS) if (old.part == part && old.at.distance(g.at) < 1e-3 && Math.abs(old.turn.dot(g.turn)) > 0.99999) {
            now = old;
            return;
        }
        GROUPS.add(now = g);
    }

    public static void leave(Object part) {
        if (inside != part) return;
        inside = null;
        now = null;
    }

    private static final class Recorder implements VertexConsumer {
        private final @Nullable RenderType type;
        private final Group loose;
        private IntArrayList to = new IntArrayList();
        private int count, last;

        Recorder(@Nullable RenderType type, Group loose) {
            this.type = type;
            this.loose = loose;
        }

        @Override public VertexConsumer addVertex(float x, float y, float z) {
            if (type == null) return this;
            if (count++ % 4 == 0) to = (now != null ? now : loose).faces.computeIfAbsent(type, k -> new IntArrayList());
            last = to.size();
            to.size(last + REC);
            put(0, x);
            put(1, y);
            put(2, z);
            to.set(last + 3, -1);
            return this;
        }

        private void put(int k, float v) {
            to.set(last + k, Float.floatToRawIntBits(v));
        }

        @Override public VertexConsumer setColor(int r, int g, int b, int a) {
            if (type != null) to.set(last + 3, a << 24 | r << 16 | g << 8 | b);
            return this;
        }

        @Override public VertexConsumer setUv(float u, float v) {
            if (type != null) {
                put(4, u);
                put(5, v);
            }
            return this;
        }

        @Override public VertexConsumer setUv1(int u, int v) {
            if (type != null) to.set(last + 6, u & 0xFFFF | v << 16);
            return this;
        }

        @Override public VertexConsumer setUv2(int u, int v) {
            if (type != null) to.set(last + 7, u & 0xFFFF | v << 16);
            return this;
        }

        @Override public VertexConsumer setNormal(float x, float y, float z) {
            if (type != null) {
                put(8, x);
                put(9, y);
                put(10, z);
            }
            return this;
        }
    }

    public static List<ClientDecor.Limb> take(LivingEntity entity) {
        var mc = Minecraft.getInstance();
        if (entity.isInvisible() || on || !mc.isSameThread()) return List.of();
        GROUPS.clear();
        List<Group> loose = new ArrayList<>();
        var renderer = mc.getEntityRenderDispatcher().getRenderer(entity);
        // 末影龙、展示实体有自己的画法和死法
        if (!(renderer instanceof net.minecraft.client.renderer.entity.LivingEntityRenderer<?, ?>)) return List.of();
        // 倒下去的角度、挨打的红色不要
        int death = entity.deathTime, hurt = entity.hurtTime;
        entity.deathTime = entity.hurtTime = 0;
        on = true;
        Vec3 feet = entity.position();
        try {
            feet = feet.add(renderer.getRenderOffset(entity, 1));
            // 亮度传 0：画出来还是亮的就是自己发光的（蜘蛛眼）
            renderer.render(entity, entity.getYRot(), 1, new PoseStack(), type -> {
                boolean faces = type.format() == DefaultVertexFormat.NEW_ENTITY && type.mode() == VertexFormat.Mode.QUADS;
                var g = new Group(null);
                if (faces) loose.add(g);
                return new Recorder(faces ? type : null, g);
            }, 0);
        } catch (RuntimeException e) {
            com.mojang.logging.LogUtils.getLogger().warn("Could not take {} apart", entity, e);
            GROUPS.clear();
        } finally {
            on = false;
            inside = null;
            now = null;
            entity.deathTime = death;
            entity.hurtTime = hurt;
        }
        List<Group> limbs = sort(loose);
        GROUPS.clear();
        List<ClientDecor.Limb> out = new ArrayList<>(limbs.size());
        for (Group g : limbs) out.add(limb(g, feet));
        return out;
    }

    private static List<Group> sort(List<Group> loose) {
        GROUPS.removeIf(g -> g.faces.isEmpty());
        List<Group> limbs = new ArrayList<>();
        each:
        for (Group g : GROUPS) {
            g.measure();
            for (Group l : limbs) if (l.same(g)) {
                // 先画的不一定大：帽子边、喙这些小件并进来不改大小，反过来就用大的
                if (g.volume() > l.volume() * 5) {
                    l.lo.set(g.lo);
                    l.hi.set(g.hi);
                }
                l.take(g);
                continue each;
            }
            limbs.add(g);
        }
        if (limbs.isEmpty()) return limbs;
        // 身子：别的几节的转轴都在它边上
        Group body = null;
        double best = 1e9;
        for (Group g : limbs) {
            double far = -1e-3 * g.volume();
            for (Group o : limbs) if (o != g) far += Math.max(0, g.away(o.at) - 0.03);
            if (far < best) {
                best = far;
                body = g;
            }
        }
        limbs.remove(body);
        limbs.sort((a, b) -> Double.compare(b.volume(), a.volume()));
        limbs.add(0, body);
        // 太碎、太小的不单独动
        for (int i = limbs.size() - 1; i > 0; i--) {
            Group g = limbs.get(i);
            var size = new Vector3f(g.hi).sub(g.lo);
            if (i < MOST && Math.max(size.x, Math.max(size.y, size.z)) > 0.15) continue;
            limbs.remove(i);
            nearest(limbs, g).take(g);
        }
        for (Group g : loose) if (!g.faces.isEmpty()) nearest(limbs, g).take(g);
        return limbs;
    }

    private static Group nearest(List<Group> limbs, Group g) {
        Group out = limbs.get(0);
        double best = 1e9;
        var v = new Vector3f();
        for (Group l : limbs) {
            double least = 1e9, sum = 0;
            int n = 0;
            for (var list : g.faces.values()) for (int o = 0; o < list.size(); o += REC, n++) {
                double d = l.away(read(list, o, v));
                least = Math.min(least, d);
                sum += d;
            }
            double score = least + 0.01 * sum / Math.max(1, n);
            if (score < best) {
                best = score;
                out = l;
            }
        }
        return out;
    }

    private static Vector3f read(IntArrayList list, int o, Vector3f v) {
        return v.set(Float.intBitsToFloat(list.getInt(o)), Float.intBitsToFloat(list.getInt(o + 1)), Float.intBitsToFloat(list.getInt(o + 2)));
    }

    private static ClientDecor.Limb limb(Group g, Vec3 feet) {
        var back = new Quaternionf(g.turn).conjugate();
        var v = new Vector3f();
        int n = g.faces.size(), k = 0;
        RenderType[] types = new RenderType[n];
        int[][] data = new int[n][];
        for (var e : g.faces.entrySet()) {
            int[] a = e.getValue().toIntArray();
            for (int o = 0; o < a.length; o += REC) {
                v.set(Float.intBitsToFloat(a[o]), Float.intBitsToFloat(a[o + 1]), Float.intBitsToFloat(a[o + 2])).sub(g.at).rotate(back);
                for (int d = 0; d < 3; d++) a[o + d] = Float.floatToRawIntBits(v.get(d));
                v.set(Float.intBitsToFloat(a[o + 8]), Float.intBitsToFloat(a[o + 9]), Float.intBitsToFloat(a[o + 10])).rotate(back);
                for (int d = 0; d < 3; d++) a[o + 8 + d] = Float.floatToRawIntBits(v.get(d));
            }
            types[k] = e.getKey();
            data[k++] = a;
        }
        var at = new Colliders.Pose(feet.add(g.at.x, g.at.y, g.at.z), g.turn.x, g.turn.y, g.turn.z, g.turn.w);
        return new ClientDecor.Limb(at, new AABB(g.lo.x, g.lo.y, g.lo.z, g.hi.x, g.hi.y, g.hi.z), (pose, buffers, light) -> {
            var last = pose.last();
            for (int i = 0; i < types.length; i++) {
                var to = buffers.getBuffer(types[i]);
                int[] a = data[i];
                for (int o = 0; o < a.length; o += REC) {
                    to.addVertex(last, Float.intBitsToFloat(a[o]), Float.intBitsToFloat(a[o + 1]), Float.intBitsToFloat(a[o + 2]))
                            .setColor(a[o + 3]).setUv(Float.intBitsToFloat(a[o + 4]), Float.intBitsToFloat(a[o + 5])).setOverlay(a[o + 6])
                            .setLight(a[o + 7] != 0 ? a[o + 7] : light)
                            .setNormal(last, Float.intBitsToFloat(a[o + 8]), Float.intBitsToFloat(a[o + 9]), Float.intBitsToFloat(a[o + 10]));
                }
            }
        });
    }
}

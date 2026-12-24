package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.api.render.SceneLights;
import com.gaodynasty.gdynworld.api.render.SceneLights.Light;
import com.gaodynasty.gdynworld.internal.client.script.ScriptOwner;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;

/** 光源表：每帧最多合并、裁剪、上传一次（第一次有着色器要绑定资源时）。 */
public final class SceneLightTable {
    private SceneLightTable() {}

    private static final Map<String, BatchImpl> BATCHES = new LinkedHashMap<>();
    private static final List<Light> MODELS = new ArrayList<>();
    private static final List<CullerEntry> CULLERS = new ArrayList<>();
    private static final FrustumIntersection FRUSTUM = new FrustumIntersection();
    private static final Matrix4f VIEW_PROJECTION = new Matrix4f();
    private static GpuRes.BufferRes buffer;
    private static int max = 256, count;
    private static long updatedFrame = -1;
    private static boolean includeModels = true;
    private static RenderHooks.Binding painter;
    private static Class<?> painterOwner;

    static boolean painted() { return painter != null; }

    public static RenderHooks.Binding paint() {
        RenderHooks.Binding[] me = new RenderHooks.Binding[1];
        me[0] = () -> { if (painter == me[0]) painter = null; };
        painterOwner = ScriptOwner.caller();
        return painter = me[0];
    }

    public static SceneLights.Batch batch(String id) {
        return BATCHES.computeIfAbsent(id, BatchImpl::new);
    }

    public static RenderHooks.Binding culler(SceneLights.Culler c) {
        var e = new CullerEntry(c, ScriptOwner.caller());
        CULLERS.add(e);
        return () -> CULLERS.remove(e);
    }

    public static void max(int m) { max = Math.clamp(m, 1, 4096); }
    public static int max() { return max; }
    public static int count() { return count; }
    public static void includeModels(boolean on) { includeModels = on; }

    /** ShaderFx 每帧收集完模型发光部件后交过来。 */
    static void models(int candidates) {
        MODELS.clear();
        if (!includeModels) return;
        for (int i = 0; i < candidates; i++) {
            var l = com.gaodynasty.gdynworld.internal.client.asset.GlbLights.get(i);
            float p = l.power();
            int c = l.color();
            MODELS.add(new Light(l.center(), Vec3.ZERO, ((c >> 16) & 255) / 255f * p, ((c >> 8) & 255) / 255f * p, (c & 255) / 255f * p,
                    l.radius(), 0, 0, 0, 0, 1));
        }
    }

    static boolean active() { return !BATCHES.isEmpty() || !MODELS.isEmpty() || count > 0; }

    /** 每帧一次。没有任何光源时不建缓冲。 */
    static void update() {
        long frame = RenderCapabilities.frame();
        if (frame == updatedFrame) return;
        updatedFrame = frame;
        if (!active()) return;
        List<Light> all = new ArrayList<>();
        for (var b : BATCHES.values()) all.addAll(b.lights);
        int scripted = all.size();
        all.addAll(MODELS);
        Vec3 camera = RenderFrame.camera();
        float distance = Minecraft.getInstance().options.getEffectiveRenderDistance() * 16f;
        VIEW_PROJECTION.set(RenderFrame.viewProjection);
        var view = new SceneLights.View(camera, new Matrix4f(VIEW_PROJECTION), distance);
        List<Light> chosen;
        CullerEntry custom = CULLERS.isEmpty() ? null : CULLERS.get(CULLERS.size() - 1);
        try {
            chosen = custom != null ? custom.culler.select(all, view, max) : cull(all, view);
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().error("Scene light culler failed; removed", t);
            CULLERS.remove(custom);
            chosen = cull(all, view);
        }
        int n = Math.min(chosen.size(), max);
        if (buffer == null || buffer.closed() || buffer.texels() < n * 4) {
            if (buffer != null) buffer.close();
            buffer = GpuRes.internalBuffer("LightBuffer", Math.max(64, Integer.highestOneBit(Math.max(1, n) * 4 - 1) << 1));
        }
        float[] data = new float[Math.max(1, n) * 16];
        for (int i = 0; i < n; i++) {
            Light l = chosen.get(i);
            int o = i * 16;
            data[o] = (float) (l.pos().x - camera.x);
            data[o + 1] = (float) (l.pos().y - camera.y);
            data[o + 2] = (float) (l.pos().z - camera.z);
            data[o + 3] = l.range();
            data[o + 4] = (float) l.dir().x;
            data[o + 5] = (float) l.dir().y;
            data[o + 6] = (float) l.dir().z;
            data[o + 7] = l.mask();
            data[o + 8] = l.r();
            data[o + 9] = l.g();
            data[o + 10] = l.b();
            data[o + 11] = indexOf(all, l) >= scripted ? 1 : 0;
            data[o + 12] = l.p0();
            data[o + 13] = l.p1();
            data[o + 14] = l.p2();
            data[o + 15] = l.p3();
        }
        if (n > 0) buffer.set(0, java.util.Arrays.copyOf(data, n * 16));
        count = n;
    }

    private static int indexOf(List<Light> all, Light l) {
        for (int i = all.size() - 1; i >= 0; i--) if (all.get(i) == l) return i;
        return -1;
    }

    private static List<Light> cull(List<Light> all, SceneLights.View view) {
        FRUSTUM.set(VIEW_PROJECTION, false);
        Vec3 c = view.camera();
        List<Light> out = new ArrayList<>();
        List<Double> dist = new ArrayList<>();
        for (Light l : all) {
            double d = l.pos().distanceTo(c);
            if (d - l.range() > view.renderDistance()) continue;
            if (d > l.range() && !FRUSTUM.testSphere((float) (l.pos().x - c.x), (float) (l.pos().y - c.y), (float) (l.pos().z - c.z), l.range())) continue;
            out.add(l);
            dist.add(d);
        }
        Integer[] order = new Integer[out.size()];
        for (int i = 0; i < order.length; i++) order[i] = i;
        java.util.Arrays.sort(order, (a, b) -> Double.compare(dist.get(a), dist.get(b)));
        List<Light> sorted = new ArrayList<>(Math.min(order.length, max));
        for (int i = 0; i < order.length && i < max; i++) sorted.add(out.get(order[i]));
        return sorted;
    }

    public static void purge(Predicate<Class<?>> stale) {
        BATCHES.values().removeIf(b -> ScriptOwner.stale(stale, b.owner));
        CULLERS.removeIf(e -> ScriptOwner.stale(stale, e.owner));
        if (painter != null && ScriptOwner.stale(stale, painterOwner)) painter = null;
    }

    public static void clear() {
        BATCHES.clear();
        CULLERS.clear();
        painter = null;
        count = 0;
    }

    private record CullerEntry(SceneLights.Culler culler, @Nullable Class<?> owner) {}

    private static final class BatchImpl implements SceneLights.Batch {
        final String id;
        final Class<?> owner = ScriptOwner.caller();
        List<Light> lights = List.of();

        BatchImpl(String id) { this.id = id; }

        @Override public String id() { return id; }
        @Override public void set(Collection<Light> l) { lights = List.copyOf(l); }
        @Override public void clear() { lights = List.of(); }
        @Override public void close() { BATCHES.remove(id, this); }
    }
}

package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.physics.air.WindPayload;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * 客户端看到的气流。空气往哪走是算的：风，加上附近的东西把空气推开、拖在身后。
 * 原版粒子（烟、火苗、花瓣）和这里画的丝都照它走，所以船尾的烟会被带着跑，风一吹就偏。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ClientFlow {
    /** 搅动空气的东西最多算这么多个；离镜头这么远以内的。 */
    private static final int MOST = 8, LONG = 26, SPECKS = 120;
    private static final double SIGHT = 80, SLOW = 4;
    /** 画面只给够大、够快、没在乱翻的东西：半径，和从多快开始淡入（格/秒）。 */
    private static final double BIG = 1.5, FAST = 12;

    private static final class Source {
        ClientBodies.Entry body;
        Colliders.Pose pose;
        /** 中心、半边长、速度，后两个是物体自己的方向。 */
        Vec3 middle, half, v;
        double reach;
        /** 平滑过的速度，世界方向；画出来有多浓，0～1；哪根轴的两头拖线。 */
        Vec3 go;
        double show;
        int axis = -1;
    }

    /**
     * 翅膀尖拖的一条。每一点记着上一刻和这一刻在哪、离开翼尖几刻了，画的时候全按 partial 取中间，
     * 所以这一刻末尾和下一刻开头画出来是同一条。
     */
    private static final class Trail {
        final ClientBodies.Entry body;
        final int tip;
        final double[] p = new double[LONG * 3], o = new double[LONG * 3];
        final float[] a = new float[LONG];
        int count;
        float want, now;
        boolean live = true;

        Trail(ClientBodies.Entry body, int tip) {
            this.body = body;
            this.tip = tip;
        }
    }

    /** 空气里的一点，画成一小段，方向是它相对这个东西怎么走。 */
    private static final class Speck {
        Source by;
        double x, y, z, ox, oy, oz;
        Vec3 way, was;
        float much;
        int age;
    }

    private static final List<Source> SOURCES = new ArrayList<>();
    private static final List<Trail> TRAILS = new ArrayList<>();
    private static final List<Speck> DOTS = new ArrayList<>();
    private static final double[] V = new double[3];
    private static ClientLevel level;
    private static float[] wind = {};
    private static BlockPos origin = BlockPos.ZERO;

    private ClientFlow() {}

    public static void wind(WindPayload p) {
        origin = p.origin();
        wind = p.wind();
    }

    /** 这里没有风，附近也没东西在动。 */
    public static boolean still() {
        return wind.length == 0 && SOURCES.isEmpty();
    }

    public static Vec3 at(Vec3 p) {
        flow(p.x, p.y, p.z);
        return new Vec3(V[0], V[1], V[2]);
    }

    /** 这一点的空气往哪走，格/秒，写进返回的数组（下次调用就被盖掉）。 */
    public static double[] flow(double x, double y, double z) {
        V[0] = V[1] = V[2] = 0;
        if (wind.length > 0) blow(x, y, z);
        for (int i = 0; i < SOURCES.size(); i++) {
            var s = SOURCES.get(i);
            var o = s.pose.position();
            double dx = x - o.x, dy = y - o.y, dz = z - o.z;
            if (dx * dx + dy * dy + dz * dz > s.reach * s.reach) continue;
            // 换成物体自己的方向，再压成一个单位球：球外面怎么绕有现成的式子
            Vec3 l = s.pose.local(new Vec3(x, y, z)).subtract(s.middle), h = s.half;
            double a = l.x / h.x, b = l.y / h.y, c = l.z / h.z, ux = s.v.x / h.x, uy = s.v.y / h.y, uz = s.v.z / h.z, r2 = a * a + b * b + c * c;
            double fx, fy, fz;
            if (r2 < 1) {   // 被裹着走
                fx = ux * 0.6;
                fy = uy * 0.6;
                fz = uz * 0.6;
            } else {
                double r = Math.sqrt(r2), k = 0.5 / (r2 * r), n = 3 * (ux * a + uy * b + uz * c) / r2;
                fx = k * (n * a - ux);
                fy = k * (n * b - uy);
                fz = k * (n * c - uz);
                // 身后的空气被拖着跑，越远越慢、越宽
                double u = Math.sqrt(ux * ux + uy * uy + uz * uz), back = -(ux * a + uy * b + uz * c) / u;
                if (back > 0) {
                    double wide = 1 + back * 0.15, side = (r2 - back * back) / (wide * wide), w = 0.6 * Math.exp(-back / 5 - side * 1.5);
                    fx += ux * w;
                    fy += uy * w;
                    fz += uz * w;
                }
            }
            Vec3 f = s.pose.rotate(new Vec3(fx * h.x, fy * h.y, fz * h.z));
            V[0] += f.x;
            V[1] += f.y;
            V[2] += f.z;
        }
        return V;
    }

    private static void blow(double x, double y, double z) {
        int w = WindPayload.WIDE, t = WindPayload.HIGH;
        double a = Math.clamp((x - origin.getX()) / WindPayload.STEP, 0, w - 1.001), b = Math.clamp((y - origin.getY()) / WindPayload.STEP, 0, t - 1.001), c = Math.clamp((z - origin.getZ()) / WindPayload.STEP, 0, w - 1.001);
        int i = (int) a, j = (int) b, k = (int) c;
        a -= i;
        b -= j;
        c -= k;
        for (int n = 0; n < 8; n++) {
            double m = ((n & 1) == 0 ? 1 - a : a) * ((n & 2) == 0 ? 1 - b : b) * ((n & 4) == 0 ? 1 - c : c);
            int o = ((j + (n >> 1 & 1)) * w * w + (k + (n >> 2)) * w + i + (n & 1)) * 3;
            for (int d = 0; d < 3; d++) V[d] += m * wind[o + d];
        }
    }

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level != level) {
            level = mc.level;
            wind = new float[0];
            SOURCES.clear();
            TRAILS.clear();
            DOTS.clear();
        }
        if (level == null || mc.isPaused()) return;
        sources(mc.gameRenderer.getMainCamera().getPosition());
        var status = mc.options.particles().get();
        var style = status == ParticleStatus.MINIMAL ? GdynClientConfig.Airflow.OFF : GdynClientConfig.airflow();
        trails(style.trails);
        specks(style.streaks ? status == ParticleStatus.ALL ? 1 : 0.4 : 0, level.random);
    }

    private static void sources(Vec3 cam) {
        var old = List.copyOf(SOURCES);
        SOURCES.clear();
        for (var e : ClientBodies.BODIES.values()) {
            if (e.last == e.now || !e.solid) continue;
            Vec3 p = e.now.position(), v = p.subtract(e.last.position()).scale(20);
            if (v.lengthSqr() < SLOW * SLOW || v.lengthSqr() > 200 * 200 || p.distanceToSqr(cam) > (SIGHT + e.radius) * (SIGHT + e.radius)) continue;
            var s = new Source();
            s.body = e;
            s.pose = e.now;
            s.middle = e.low.add(e.high).scale(0.5);
            Vec3 h = e.high.subtract(e.low).scale(0.5);
            s.half = new Vec3(Math.max(0.3, h.x), Math.max(0.3, h.y), Math.max(0.3, h.z));
            Vec3 air = v.subtract(windAt(p));
            s.go = air;
            for (Source o : old) if (o.body == e) {
                s.go = o.go.lerp(air, 0.25);
                s.show = o.show;
                s.axis = o.axis;
            }
            s.v = e.now.local(p.add(s.go));
            double turn = 40 * Math.acos(Math.min(1, Math.abs(e.last.rotation().dot(e.now.rotation()))));
            double want = e.radius < BIG ? 0 : Math.clamp((s.go.length() - FAST) / 25, 0, 1) * Math.clamp(2 - turn, 0, 1);
            s.show += (want - s.show) * 0.15;
            s.reach = e.radius * 4 + 4;
            SOURCES.add(s);
        }
        if (SOURCES.size() <= MOST) return;
        SOURCES.sort(java.util.Comparator.comparingDouble(s -> s.pose.position().distanceToSqr(cam)));
        SOURCES.subList(MOST, SOURCES.size()).clear();
    }

    private static Vec3 windAt(Vec3 p) {
        if (wind.length == 0) return Vec3.ZERO;
        V[0] = V[1] = V[2] = 0;
        blow(p.x, p.y, p.z);
        return new Vec3(V[0], V[1], V[2]);
    }

    private static void trails(boolean show) {
        for (Trail t : TRAILS) t.want = 0;
        if (show) for (Source s : SOURCES) {
            if (s.show < 0.02) continue;
            double fast = s.v.length();
            // 横着来流的那根轴最长的两头；差不多长的时候别来回换
            double[] far = {s.half.x * (1 - Math.abs(s.v.x) / fast), s.half.y * (1 - Math.abs(s.v.y) / fast), s.half.z * (1 - Math.abs(s.v.z) / fast)};
            int axis = far[0] >= far[1] && far[0] >= far[2] ? 0 : far[2] >= far[1] ? 2 : 1;
            if (s.axis < 0 || far[axis] > far[s.axis] * 1.5) s.axis = axis;
            for (int side = 0; side < 2; side++) {
                int tip = s.axis * 2 + side;
                Trail t = null;
                for (Trail o : TRAILS) if (o.live && o.body == s.body && o.tip == tip) t = o;
                if (t == null) TRAILS.add(t = new Trail(s.body, tip));
                boolean wet = !level.getFluidState(BlockPos.containing(s.pose.world(s.body.tips[tip]))).isEmpty();
                t.want = wet ? 0 : (float) s.show;
            }
        }
        for (Trail t : TRAILS) {
            t.now += (t.want - t.now) * 0.3F;
            if (t.want == 0 && t.now < 0.01F || ClientBodies.BODIES.get(t.body.id) != t.body) t.live = false;
            for (int i = 0; i < t.count; i++) {
                Vec3 v = windAt(new Vec3(t.p[i * 3], t.p[i * 3 + 1], t.p[i * 3 + 2]));
                System.arraycopy(t.p, i * 3, t.o, i * 3, 3);
                t.p[i * 3] += v.x * 0.05;
                t.p[i * 3 + 1] += v.y * 0.05;
                t.p[i * 3 + 2] += v.z * 0.05;
            }
            // 第几个就是离开了几刻，没有新的时旧的照样往后排
            System.arraycopy(t.p, 0, t.p, 3, (LONG - 1) * 3);
            System.arraycopy(t.o, 0, t.o, 3, (LONG - 1) * 3);
            System.arraycopy(t.a, 0, t.a, 1, LONG - 1);
            t.count = Math.min(LONG, t.count + 1);
            Vec3 p = t.live ? t.body.now.world(t.body.tips[t.tip]) : new Vec3(t.p[3], t.p[4], t.p[5]);
            t.p[0] = t.o[0] = p.x;
            t.p[1] = t.o[1] = p.y;
            t.p[2] = t.o[2] = p.z;
            t.a[0] = t.live ? t.now : 0;
        }
        TRAILS.removeIf(t -> {
            if (t.live) return false;
            for (int i = 0; i < t.count; i++) if (t.a[i] > 0) return false;
            return true;
        });
    }

    private static void specks(double much, RandomSource r) {
        if (much > 0) for (Source s : SOURCES) {
            if (s.show < 0.02) continue;
            double fast = s.v.length(), size = Math.cbrt(s.half.x * s.half.y * s.half.z) + 1, n = much * s.show * Math.min(3, size * 0.6);
            for (; n > 0 && DOTS.size() < SPECKS; n--) {
                if (n < 1 && r.nextDouble() > n) break;
                // 从前面一片里冒出来，绕过去，从后面走掉
                Vec3 h = s.half, d = s.v.scale(1 / fast);
                Vec3 l = s.middle.add((r.nextDouble() * 2 - 1) * (h.x + 1), (r.nextDouble() * 2 - 1) * (h.y + 1), (r.nextDouble() * 2 - 1) * (h.z + 1));
                l = l.add(d.scale(Math.abs(d.x) * h.x + Math.abs(d.y) * h.y + Math.abs(d.z) * h.z + 1 + r.nextDouble() * fast * 0.2));
                Vec3 p = s.pose.world(l);
                if (!level.getBlockState(BlockPos.containing(p)).isAir()) continue;
                var k = new Speck();
                k.by = s;
                k.much = (float) s.show;
                k.x = k.ox = p.x;
                k.y = k.oy = p.y;
                k.z = k.oz = p.z;
                DOTS.add(k);
            }
        }
        DOTS.removeIf(k -> {
            if (++k.age > 20) return true;
            k.ox = k.x;
            k.oy = k.y;
            k.oz = k.z;
            double[] v = flow(k.x, k.y, k.z);
            k.x += v[0] * 0.05;
            k.y += v[1] * 0.05;
            k.z += v[2] * 0.05;
            return false;
        });
        // 换成这一刻的那份，画的时候要它现在的速度
        for (Speck k : DOTS) {
            for (Source s : SOURCES) if (s.body == k.by.body) k.by = s;
            // 相对那东西走多快就拉多长：坐在上面看，就是一丝丝往后飞
            Vec3 way = new Vec3((k.x - k.ox) * 20, (k.y - k.oy) * 20, (k.z - k.oz) * 20).subtract(k.by.go).scale(0.05);
            k.was = k.way == null ? way : k.way;
            k.way = k.way == null ? way : k.way.lerp(way, 0.4);
        }
    }

    @SubscribeEvent
    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || TRAILS.isEmpty() && DOTS.isEmpty()) return;
        var mc = Minecraft.getInstance();
        if (mc.level != level || level == null) return;
        Vec3 cam = event.getCamera().getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        PoseStack stack = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        var type = RenderType.dragonRays();
        var out = buffers.getBuffer(type);
        Matrix4f m = stack.last().pose();
        float day = 0.35F + 0.65F * level.getSkyDarken(partial);
        for (Trail t : TRAILS) if (t.count > 1) line(out, m, cam, sample(t, partial), day);
        for (Speck k : DOTS) {
            Vec3 p = new Vec3(k.ox + (k.x - k.ox) * partial - cam.x, k.oy + (k.y - k.oy) * partial - cam.y, k.oz + (k.z - k.oz) * partial - cam.z);
            Vec3 way = k.was.lerp(k.way, partial).scale(0.5);
            float age = Math.max(0, k.age - 1 + partial) / 20, f = 4 * age * (1 - age);
            f = f * f * 0.22F * k.much * day;
            if (f <= 0.002F) continue;
            ribbon(out, m, p.subtract(way), p, 0.02, 0.025, 0, f);   // 两头都淡出去
            ribbon(out, m, p, p.add(way), 0.025, 0.02, f, 0);
        }
        buffers.endBatch(type);
    }

    /** 这一帧的线：世界坐标 3、离开翼尖几刻、浓淡，每点 5 个数。最新的一点画面里还没走到，从画面里的翼尖接到上一点。 */
    private static double[] sample(Trail t, float partial) {
        double[] out = new double[t.count * 5];
        Vec3 head = t.live ? t.body.shown(partial).world(t.body.tips[t.tip]) : null;
        for (int i = 0; i < t.count; i++) {
            int k = i * 3, o = i * 5;
            if (i == 0) {
                if (head == null) head = new Vec3(t.o[3] + (t.p[3] - t.o[3]) * partial, t.o[4] + (t.p[4] - t.o[4]) * partial, t.o[5] + (t.p[5] - t.o[5]) * partial);
                out[0] = head.x;
                out[1] = head.y;
                out[2] = head.z;
                out[4] = t.a[0] * partial + t.a[1] * (1 - partial);
                continue;
            }
            for (int d = 0; d < 3; d++) out[o + d] = t.o[k + d] + (t.p[k + d] - t.o[k + d]) * partial;
            out[o + 3] = i - 1 + partial;
            out[o + 4] = t.a[i];
        }
        return out;
    }

    /** 测试用：现在每条线这一帧画在哪，和 {@link #sample} 一样。 */
    public static List<double[]> lines(float partial) {
        List<double[]> out = new ArrayList<>();
        for (Trail t : TRAILS) if (t.count > 1) out.add(sample(t, partial));
        return out;
    }

    /** 一条软边的带子：点之间用曲线接，中间浓、两边淡到没有，越往后越宽越淡。 */
    private static void line(VertexConsumer out, Matrix4f m, Vec3 cam, double[] s, float day) {
        int n = s.length / 5, cuts = 3;
        Vec3 before = null, side = null;
        float faded = 0;
        double wide = 0;
        Vec3 last = null;
        for (int i = 0; i < n - 1; i++) {
            Vec3 a = spot(s, i, cam), b = spot(s, i + 1, cam), z = i > 0 ? spot(s, i - 1, cam) : a, c = i + 2 < n ? spot(s, i + 2, cam) : b;
            if (a.distanceToSqr(b) > 100) {   // 被瞬移了
                before = null;
                continue;
            }
            for (int k = i == 0 || before == null ? 0 : 1; k <= cuts; k++) {
                double u = (double) k / cuts, u2 = u * u, u3 = u2 * u;
                Vec3 at = a.scale(2 * u3 - 3 * u2 + 1).add(b.scale(3 * u2 - 2 * u3)).add(b.subtract(z).scale(0.5 * (u3 - 2 * u2 + u))).add(c.subtract(a).scale(0.5 * (u3 - u2)));
                Vec3 along = a.subtract(b).scale(6 * u - 6 * u2).scale(-1).add(b.subtract(z).scale(0.5 * (3 * u2 - 4 * u + 1))).add(c.subtract(a).scale(0.5 * (3 * u2 - 2 * u)));
                double age = s[i * 5 + 3] + (s[i * 5 + 8] - s[i * 5 + 3]) * u, left = Math.max(0, 1 - age / (LONG - 2));
                float f = (float) ((s[i * 5 + 4] + (s[i * 5 + 9] - s[i * 5 + 4]) * u) * left * left * Math.min(1, 0.2 + age * 0.3) * 0.42) * day;
                double w = Math.max(0.05 + age * 0.012, at.length() * 0.0015);
                Vec3 x = along.cross(at);
                double l = x.length();
                x = l < 1e-6 ? side == null ? new Vec3(0, 1, 0) : side : x.scale(1 / l);
                if (side != null && x.dot(side) < 0) x = x.scale(-1);
                if (before != null) {
                    band(out, m, last, side.scale(wide), faded, at, x.scale(w), f);
                    band(out, m, last, side.scale(-wide), faded, at, x.scale(-w), f);
                }
                before = last = at;
                side = x;
                wide = w;
                faded = f;
            }
        }
    }

    private static Vec3 spot(double[] s, int i, Vec3 cam) {
        return new Vec3(s[i * 5] - cam.x, s[i * 5 + 1] - cam.y, s[i * 5 + 2] - cam.z);
    }

    /** 半边带子：里边是线上，外边淡到没有。正反都画。 */
    private static void band(VertexConsumer out, Matrix4f m, Vec3 a, Vec3 wa, float fa, Vec3 b, Vec3 wb, float fb) {
        Vec3 a1 = a.add(wa), b1 = b.add(wb);
        tri(out, m, a, fa, a1, 0, b, fb);
        tri(out, m, b, fb, a1, 0, b1, 0);
        tri(out, m, a, fa, b, fb, a1, 0);
        tri(out, m, b, fb, b1, 0, a1, 0);
    }

    /** 总是正对镜头的一小段。 */
    private static void ribbon(VertexConsumer out, Matrix4f m, Vec3 a, Vec3 b, double wa, double wb, float fa, float fb) {
        Vec3 side = b.subtract(a).cross(a.add(b));
        double l = side.length();
        if (l < 1e-6) return;
        side = side.scale(1 / l);
        // 远了不能细过一个像素，不然闪
        wa = Math.max(wa, a.length() * 0.0008);
        wb = Math.max(wb, b.length() * 0.0008);
        Vec3 a1 = a.add(side.scale(wa)), a2 = a.subtract(side.scale(wa)), b1 = b.add(side.scale(wb)), b2 = b.subtract(side.scale(wb));
        tri(out, m, a1, fa, a2, fa, b1, fb);
        tri(out, m, b1, fb, a2, fa, b2, fb);
        tri(out, m, a1, fa, b1, fb, a2, fa);
        tri(out, m, b1, fb, b2, fb, a2, fa);
    }

    private static void tri(VertexConsumer out, Matrix4f m, Vec3 a, float fa, Vec3 b, float fb, Vec3 c, float fc) {
        out.addVertex(m, (float) a.x, (float) a.y, (float) a.z).setColor(1, 1, 1, fa);
        out.addVertex(m, (float) b.x, (float) b.y, (float) b.z).setColor(1, 1, 1, fb);
        out.addVertex(m, (float) c.x, (float) c.y, (float) c.z).setColor(1, 1, 1, fc);
    }
}

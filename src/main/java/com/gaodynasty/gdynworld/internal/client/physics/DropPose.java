package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.internal.physics.movement.Riding;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * 掉落物怎么摆：空中翻滚，落地平躺，几个叠着堆在一起；船歪着就跟着歪。TNT、下落的方块、船和矿车也贴着甲板歪。
 * 只改画面，原版的位置、碰撞、拾取都不动。姿态每刻算一次，没在画的不算。
 */
public final class DropPose {
    private static final class State {
        int tick;
        final Quaterniond last = new Quaterniond(), now = new Quaterniond();
        /** 躺平了几成。 */
        double settledLast, settled;
        /** 朝上的是哪个轴（物品自己的），带正负。 */
        final Vector3d up = new Vector3d(0, 1, 0);
        final Vector3d axis = new Vector3d();
        int body = -1;
    }

    private static final Map<Entity, State> STATES = new WeakHashMap<>();
    private static final Map<BakedModel, float[]> BOUNDS = new WeakHashMap<>();
    private static final RandomSource RANDOM = RandomSource.create();
    private static final Vector3d[] SIDES = {new Vector3d(0, 1, 0), new Vector3d(0, -1, 0), new Vector3d(1, 0, 0), new Vector3d(-1, 0, 0), new Vector3d(0, 0, 1), new Vector3d(0, 0, -1)};

    private DropPose() {}

    /** 甲板的朝向；没站在会动的东西上是 null。 */
    private static @Nullable Quaterniond deck(int body, float partial) {
        var p = body < 0 ? null : ClientBodies.shown(body, partial);
        return p == null ? null : p.rotation();
    }

    /** 甲板朝上的那个面的方向：船翻了九十度，朝上的就是它的侧面。 */
    private static Vector3d normal(@Nullable Quaterniond deck) {
        Vector3d best = new Vector3d(0, 1, 0);
        if (deck == null) return best;
        double most = -1;
        for (Vector3d s : SIDES) {
            Vector3d w = deck.transform(new Vector3d(s));
            if (w.y > most) {
                most = w.y;
                best = w;
            }
        }
        return best;
    }

    private static int under(Entity e) {
        int told = ClientRiders.riding(e);
        return told >= 0 ? told : e.onGround() ? Riding.under(e) : -1;
    }

    // ---- 掉落物 ----

    private static State item(ItemEntity e, boolean flat) {
        State s = STATES.get(e);
        if (s == null) {
            STATES.put(e, s = new State());
            RANDOM.setSeed(e.getId() * 31L);
            s.axis.set(RANDOM.nextGaussian(), RANDOM.nextGaussian() * 0.4, RANDOM.nextGaussian()).normalize();
            s.now.rotationY(RANDOM.nextDouble() * Math.PI * 2);
            s.up.set(flat ? SIDES[4] : SIDES[0]);
            if (e.onGround() || e.tickCount > 20) {   // 走近才看到的，早就躺好了
                rest(s, e, flat, 1);
                s.settled = 1;
            }
            s.last.set(s.now);
            s.settledLast = s.settled;
            s.tick = e.tickCount;
        }
        for (int n = Math.min(3, e.tickCount - s.tick); n > 0; n--) {
            s.last.set(s.now);
            s.settledLast = s.settled;
            if (e.onGround()) {
                rest(s, e, flat, 0.45);
                s.settled += (1 - s.settled) * 0.45;
            } else {
                s.body = -1;
                s.settled *= 0.6;
                if (e.isInWater() || e.isInLava()) {   // 漂着慢慢晃
                    double t = (e.tickCount + e.getId() * 7) * 0.07;
                    turn(s, new Vector3d(Math.sin(t) * 0.25, 1, Math.cos(t * 0.8) * 0.25).normalize(), flat, 0.12);
                } else {
                    double fast = Math.min(0.65, 0.04 + e.getDeltaMovement().length() * 1.1);
                    s.now.premul(new Quaterniond().rotationAxis(fast, s.axis.x, s.axis.y, s.axis.z)).normalize();
                }
            }
        }
        s.tick = e.tickCount;
        return s;
    }

    private static void rest(State s, Entity e, boolean flat, double much) {
        s.body = under(e);
        turn(s, normal(deck(s.body, 1)), flat, much);
    }

    /** 挑一个离得最近的面朝上，往那边转。 */
    private static void turn(State s, Vector3d n, boolean flat, double much) {
        double most = -2;
        Vector3d chosen = null, at = null;
        for (int i = flat ? 4 : 0; i < 6; i++) {
            Vector3d w = s.now.transform(new Vector3d(SIDES[i]));
            double d = w.dot(n);
            if (d > most) {
                most = d;
                chosen = SIDES[i];
                at = w;
            }
        }
        s.up.set(chosen);
        s.now.slerp(new Quaterniond().rotationTo(at, n).mul(s.now), much).normalize();
    }

    /** 模型（没缩放的，中间是原点）六个方向各伸出多少：东西南北上下按 {@link #SIDES} 的次序取。 */
    private static float[] bounds(BakedModel model) {
        return BOUNDS.computeIfAbsent(model, m -> {
            float[] b = {9, 9, 9, -9, -9, -9};
            if (!m.isCustomRenderer()) for (int f = 0; f <= 6; f++) {
                RANDOM.setSeed(42);
                for (var q : m.getQuads(null, f == 6 ? null : Direction.from3DDataValue(f), RANDOM)) {
                    int[] v = q.getVertices();
                    for (int i = 0; i < 4; i++) for (int k = 0; k < 3; k++) {
                        float c = Float.intBitsToFloat(v[i * (v.length / 4) + k]) - 0.5F;
                        b[k] = Math.min(b[k], c);
                        b[k + 3] = Math.max(b[k + 3], c);
                    }
                }
            }
            return b[0] > b[3] ? new float[]{-0.5F, -0.5F, -0.5F, 0.5F, 0.5F, 0.5F} : b;
        });
    }

    private static double reach(float[] b, Vector3d way) {
        return way.x != 0 ? way.x > 0 ? b[3] : -b[0] : way.y != 0 ? way.y > 0 ? b[4] : -b[1] : way.z > 0 ? b[5] : -b[2];
    }

    public static void render(ItemRenderer renderer, ItemEntity e, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        var stack = e.getItem();
        if (stack.isEmpty()) return;
        BakedModel model = renderer.getModel(stack, e.level(), null, e.getId());
        boolean flat = !model.isGui3d();
        State s = item(e, flat);
        var ground = model.getTransforms().ground;
        float[] b = bounds(model);
        double scale = Math.max(0.05, ground.scale.y());
        double lie = Mth.lerp(partial, s.settledLast, s.settled);
        var q = new Quaternionf(new Quaterniond(s.last).slerp(s.now, partial));
        Quaterniond deck = deck(s.body, partial);
        Vector3d n = normal(deck);
        // 碰撞盒是正着的，在斜面上只有一个角挨着：画的时候往下补上那点空
        double half = e.getBbWidth() / 2, gap = deck == null ? 0 : half * (Math.abs(n.x) + Math.abs(n.z)) / Math.max(0.3, n.y);
        double low = reach(b, new Vector3d(s.up).negate()) * scale, high = reach(b, s.up) * scale;
        double center = Mth.lerp(lie, 0.125, low + 0.002);   // 离地面多高
        int count = stack.getCount(), copies = count <= 1 ? 1 : count <= 16 ? 2 : count <= 32 ? 3 : count <= 48 ? 4 : 5;
        pose.pushPose();
        pose.translate(n.x * center, n.y * center - gap * lie, n.z * center);
        pose.mulPose(q);
        RANDOM.setSeed(e.getId() * 17L + 5);
        Vector3d u = Math.abs(s.up.y) > 0.5 ? new Vector3d(1, 0, 0) : new Vector3d(0, 1, 0), v = new Vector3d(s.up).cross(u);
        double thick = low + high;
        for (int i = 0; i < copies; i++) {
            pose.pushPose();
            if (i > 0) {
                double a = RANDOM.nextDouble() * Math.PI * 2, out, lift;
                if (flat) {   // 一张压一张
                    out = 0.03 + RANDOM.nextDouble() * 0.07;
                    lift = i * (thick + 0.001);
                } else {   // 三个在地上挨着，多的摞上去
                    a = i * 2.2 + RANDOM.nextDouble() * 0.5;
                    out = i < 3 ? 0.2 : 0.08;
                    lift = i < 3 ? 0 : (i - 2) * thick;
                }
                double x = Math.cos(a) * out, y = Math.sin(a) * out;
                pose.translate(s.up.x * lift + u.x * x + v.x * y, s.up.y * lift + u.y * x + v.y * y, s.up.z * lift + u.z * x + v.z * y);
                pose.mulPose(new Quaternionf().rotationAxis((float) ((RANDOM.nextDouble() - 0.5) * 1.4), (float) s.up.x, (float) s.up.y, (float) s.up.z));
            }
            pose.translate(-ground.translation.x(), -ground.translation.y(), -ground.translation.z());
            renderer.render(stack, ItemDisplayContext.GROUND, false, pose, buffers, light, OverlayTexture.NO_OVERLAY, model);
            pose.popPose();
        }
        pose.popPose();
    }

    // ---- 别的东西跟着甲板歪 ----

    /** 画之前调，{@code x y z} 是它脚下相对镜头的位置。返回 true 说明压了一层姿态，画完要弹掉。 */
    public static boolean tilt(Entity e, double x, double y, double z, float partial, PoseStack pose) {
        if (e instanceof net.minecraft.world.entity.LivingEntity || e instanceof ItemEntity || e.isPassenger() || !Riding.any(e.level())
                || !com.gaodynasty.gdynworld.internal.physics.movement.Movement.falls(e)) return false;
        State s = STATES.get(e);
        if (s == null) {
            if (under(e) < 0) return false;
            STATES.put(e, s = new State());
            s.tick = e.tickCount - 1;
        }
        boolean block = e instanceof PrimedTnt || e instanceof FallingBlockEntity;
        for (int k = Math.min(3, e.tickCount - s.tick); k > 0; k--) {
            s.last.set(s.now);
            s.settledLast = s.settled;
            int on = under(e);
            if (on >= 0) s.body = on;
            Quaterniond deck = deck(on, 1), want = new Quaterniond();
            if (deck != null) want = block ? snap(deck, s.now) : new Quaterniond().rotationTo(new Vector3d(0, 1, 0), normal(deck));
            s.now.slerp(want, 0.4).normalize();
            s.settled += ((deck == null ? 0 : 1) - s.settled) * 0.4;
        }
        s.tick = e.tickCount;
        if (s.settled < 0.001 && s.settledLast < 0.001) return false;
        Vector3d n = normal(deck(s.body, partial));
        double gap = e.getBbWidth() / 2 * (Math.abs(n.x) + Math.abs(n.z)) / Math.max(0.3, n.y) * Mth.lerp(partial, s.settledLast, s.settled);
        pose.pushPose();
        pose.translate(x, y - gap, z);
        pose.mulPose(new Quaternionf(new Quaterniond(s.last).slerp(s.now, partial)));
        pose.translate(-x, -y, -z);
        return true;
    }

    /** 方块四面一样：转到离现在最近、又和甲板对齐的那个朝向，上下不翻。 */
    private static Quaterniond snap(Quaterniond deck, Quaterniond now) {
        Vector3d n = normal(deck);
        var flat = new Quaterniond().rotationTo(new Vector3d(0, 1, 0), n);
        Vector3d side = null;
        double most = -2;
        Vector3d x = flat.transform(new Vector3d(1, 0, 0));
        for (Vector3d s : SIDES) {
            Vector3d w = deck.transform(new Vector3d(s));
            if (Math.abs(w.dot(n)) > 0.5) continue;
            double d = w.dot(now.transform(new Vector3d(1, 0, 0)));
            if (d > most) {
                most = d;
                side = w;
            }
        }
        return side == null ? flat : new Quaterniond().rotationTo(x, side).mul(flat);
    }

    /** 测试用：画的姿态里朝上的那个轴离竖直多少度。 */
    public static double lean(Entity e) {
        State s = STATES.get(e);
        return s == null ? -1 : Math.toDegrees(s.now.transform(new Vector3d(s.up)).angle(new Vector3d(0, 1, 0)));
    }
}

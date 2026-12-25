package com.gaodynasty.gdynworld.internal.physics;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.Box;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.internal.physics.solver.Form;
import com.gaodynasty.gdynworld.internal.physics.solver.Shape;
import com.gaodynasty.gdynworld.internal.physics.solver.Skin;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 盒子以外的形状：造、存、发，和求解器的形状互相换算。 */
public final class Forms {
    private Forms() {}

    /** 不是盒子的（球、胶囊、圆柱、凸包），或者各面的摩擦、弹性不一样的。 */
    private static final class Special extends Box {
        final @Nullable Form form;
        final @Nullable Skin skin;

        Special(Pose local, Vec3 size, @Nullable Form form, @Nullable Skin skin) {
            super(local, size);
            this.form = form;
            this.skin = skin;
        }

        @Override public double volume() { return form != null ? form.volume : super.volume(); }
        @Override public boolean equals(Object o) { return super.equals(o) && ((Special) o).form == form && java.util.Objects.equals(((Special) o).skin, skin); }
        @Override public int hashCode() { return super.hashCode() * 31 + System.identityHashCode(form); }
    }

    public static Box make(Pose at, Vec3 size, @Nullable Form form, @Nullable Skin skin) {
        return form == null && skin == null ? new Box(at, size) : new Special(at, size, form, skin);
    }

    /** 不是盒子的是什么样，盒子是 null。 */
    public static @Nullable Form form(Box b) { return b instanceof Special s ? s.form : null; }
    /** 各面的摩擦和弹性，null = 用整个物体的。 */
    public static @Nullable Skin skin(Box b) { return b instanceof Special s ? s.skin : null; }
    /** 同一块换个位置。 */
    public static Box move(Box b, Pose at) { return make(at, b.size(), form(b), skin(b)); }

    /** face 是 null 就是每个面。 */
    public static Box grip(Box b, @Nullable Direction face, double friction, double bounce) {
        Skin s = skin(b);
        if (face == null) s = Skin.all((float) friction, (float) bounce);
        else s = (s != null ? s : Skin.all(-1, -1)).face(side(face), (float) friction);
        return make(b.local(), b.size(), form(b), s);
    }

    public static float friction(Box b, Direction face) {
        Skin s = skin(b);
        return s == null ? -1 : s.friction(side(face));
    }

    private static int side(Direction d) {
        return d.getAxis().ordinal() * 2 + (d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0);
    }

    /** 原点挪到包围盒中心。 */
    public static Box of(double[] points, double round) {
        double[] lo = {1e300, 1e300, 1e300}, hi = {-1e300, -1e300, -1e300};
        for (int i = 0; i < points.length; i++) {
            lo[i % 3] = Math.min(lo[i % 3], points[i]);
            hi[i % 3] = Math.max(hi[i % 3], points[i]);
        }
        Vec3 c = new Vec3((lo[0] + hi[0]) / 2, (lo[1] + hi[1]) / 2, (lo[2] + hi[2]) / 2);
        double[] p = points.clone();
        for (int i = 0; i < p.length; i++) p[i] -= i % 3 == 0 ? c.x : i % 3 == 1 ? c.y : c.z;
        return box(new Pose(c), new Form(p, round));
    }

    private static Box box(Pose at, Form f) {
        return make(at, new Vec3(f.half[0] * 2, f.half[1] * 2, f.half[2] * 2), f, null);
    }

    /** 凸包换成刚体用的形状；空心的网格不行。 */
    public static Colliders.Shape solid(Colliders.Shape s) {
        if (s.meshes().isEmpty()) return s;
        List<Box> out = new ArrayList<>(s.boxes());
        for (var m : s.meshes()) {
            if (!m.convex()) throw new IllegalArgumentException("Rigid bodies need solid shapes: boxes, spheres, capsules, cylinders or convex hulls");
            double[] p = new double[m.points().size() * 3];
            int i = 0;
            for (Vec3 v : m.points()) {
                p[i++] = v.x; p[i++] = v.y; p[i++] = v.z;
            }
            out.add(of(p, 0));
        }
        return new Colliders.Shape(out);
    }

    public static void write(FriendlyByteBuf b, Box box) {
        Form f = form(box);
        b.writeVarInt((f == null ? 0 : f.v.length / 3) << 1 | (skin(box) == null ? 0 : 1));
        if (skin(box) != null) for (float x : skin(box).raw()) b.writeFloat(x);
        if (f == null) {
            b.writeVec3(box.size());
            return;
        }
        b.writeFloat(f.round);
        for (float x : f.v) b.writeFloat(x);
    }

    public static Box read(FriendlyByteBuf b, Pose at) {
        int n = b.readVarInt();
        Skin skin = (n & 1) == 0 ? null : skin(b);
        n >>= 1;
        if (n == 0) return make(at, b.readVec3(), null, skin);
        if (n < 0 || n > Form.MAX_POINTS) throw new IllegalArgumentException("Invalid solid");
        float round = b.readFloat();
        double[] p = new double[n * 3];
        for (int i = 0; i < p.length; i++) p[i] = b.readFloat();
        return with(box(at, new Form(p, round)), skin);
    }

    private static Skin skin(FriendlyByteBuf b) {
        float[] v = new float[7];
        for (int i = 0; i < 7; i++) v[i] = b.readFloat();
        return Skin.of(v);
    }

    private static Box with(Box b, @Nullable Skin s) {
        return s == null ? b : make(b.local(), b.size(), form(b), s);
    }

    public static void save(CompoundTag t, Box box) {
        if (skin(box) != null) {
            float[] s = skin(box).raw();
            int[] v = new int[s.length];
            for (int i = 0; i < v.length; i++) v[i] = Float.floatToRawIntBits(s[i]);
            t.putIntArray("skin", v);
        }
        Form f = form(box);
        if (f == null) return;
        int[] v = new int[f.v.length + 1];
        v[0] = Float.floatToRawIntBits(f.round);
        for (int i = 1; i < v.length; i++) v[i] = Float.floatToRawIntBits(f.v[i - 1]);
        t.putIntArray("form", v);
    }

    public static Box load(CompoundTag t, Pose at, Vec3 size) {
        int[] v = t.getIntArray("skin");
        float[] s = new float[v.length];
        for (int i = 0; i < v.length; i++) s[i] = Float.intBitsToFloat(v[i]);
        return with(solid(t, at, size), v.length == 0 ? null : Skin.of(s));
    }

    private static Box solid(CompoundTag t, Pose at, Vec3 size) {
        int[] v = t.getIntArray("form");
        if (v.length == 0) return new Box(at, size);
        double[] p = new double[v.length - 1];
        for (int i = 0; i < p.length; i++) p[i] = Float.intBitsToFloat(v[i + 1]);
        return box(at, new Form(p, Float.intBitsToFloat(v[0])));
    }

    /** 没转过的是 null。 */
    public static float @Nullable [] turn(Pose l) {
        if (Math.abs(l.w()) >= 1 - 1e-9) return null;
        Vec3 u = l.rotate(new Vec3(1, 0, 0)), v = l.rotate(new Vec3(0, 1, 0)), w = l.rotate(new Vec3(0, 0, 1));
        return new float[]{(float) u.x, (float) v.x, (float) w.x, (float) u.y, (float) v.y, (float) w.y, (float) u.z, (float) v.z, (float) w.z};
    }

    public static float[] matrix(Pose l) {
        float[] r = turn(l);
        return r != null ? r : new float[]{1, 0, 0, 0, 1, 0, 0, 0, 1};
    }

    public static void add(Shape s, Box b, double mass) {
        var p = b.local().position();
        if (form(b) != null) s.add(p.x, p.y, p.z, form(b), turn(b.local()), mass);
        else s.add(p.x, p.y, p.z, b.size().x / 2, b.size().y / 2, b.size().z / 2, turn(b.local()), mass);
        s.skin(skin(b));
    }

    /** 只拿来判断碰没碰着的。 */
    public static Shape shape(List<Box> boxes) {
        Shape s = Shape.compound();
        for (Box b : boxes) add(s, b, b.volume());
        return s.seal();
    }

    public static double[] split(List<Box> boxes, double mass) {
        double all = 0;
        for (Box b : boxes) all += b.volume();
        double k = mass / all;
        double[] out = new double[boxes.size()];
        Arrays.setAll(out, i -> boxes.get(i).volume() * k);
        return out;
    }
}

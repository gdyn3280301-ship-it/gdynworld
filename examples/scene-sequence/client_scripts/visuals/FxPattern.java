package visuals;

import net.minecraft.world.phys.Vec3;

/** Sample a local offset at spatial coordinate u and normalized animation time t. */
@FunctionalInterface
public interface FxPattern {
    Vec3 point(int index, double u, double t);

    static FxPattern ring(Vec3 normal, FxCurve radius, FxCurve turns) {
        if (!Double.isFinite(normal.lengthSqr()) || normal.lengthSqr() < 1e-6)
            throw new IllegalArgumentException("normal");
        Vec3 axis = normal.normalize();
        Vec3 x = axis.cross(Math.abs(axis.y) < .9 ? new Vec3(0,1,0) : new Vec3(1,0,0)).normalize();
        Vec3 y = axis.cross(x);
        return (i,u,t) -> {
            double angle = Math.TAU * (u + turns.at(t)), r = radius.at(t);
            return x.scale(r * Math.cos(angle)).add(y.scale(r * Math.sin(angle)));
        };
    }

    /** A low-discrepancy sequence. Reducing the count preserves the first samples. */
    static FxPattern sphere(FxCurve radius) {
        return (i,u,t) -> {

            double y = 1 - 2*u, r = Math.sqrt(Math.max(0, 1-y*y));
            double angle = i * 2.399963229728653;
            return new Vec3(r*Math.cos(angle), y, r*Math.sin(angle)).scale(radius.at(t));
        };
    }

    static FxPattern bezier(Vec3 a, Vec3 b, Vec3 c, Vec3 d) {
        return (i,u,t) -> {
            Vec3 mid = b.lerp(c,u);
            return a.lerp(b,u).lerp(mid,u).lerp(mid.lerp(c.lerp(d,u),u),u);
        };
    }

    /** Nested samples keep every surviving particle in place when switching quality. */
    static double sample(int index) {
        return Integer.toUnsignedLong(Integer.reverse(index)) * 0x1.0p-32;
    }
}

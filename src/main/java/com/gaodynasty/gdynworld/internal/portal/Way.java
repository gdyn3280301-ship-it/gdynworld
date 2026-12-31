package com.gaodynasty.gdynworld.internal.portal;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;

/**
 * 从 in 进、从 out 出，位置、方向怎么换。整个门面对整个门面：两扇大小不一样，换过去就跟着放大缩小。
 * {@link #turn} 是转多少，{@link #scale} 是放大多少倍。
 */
public final class Way {
    public final Door in, out;
    public final Quaterniondc turn;
    /** 宽、高、前后各放大多少倍。两扇门宽高的比例不一样时，前两个不同，看过去是压扁或者拉长的。 */
    private final double sx, sy, sz;

    public Way(Door in, Door out) {
        this.in = in;
        this.out = out;
        turn = new Quaterniond(out.turn()).rotateY(Math.PI).mul(new Quaterniond(in.turn()).conjugate());
        sx = out.width() / in.width();
        sy = out.height() / in.height();
        sz = Math.sqrt(sx * sy);
    }

    public double scale() { return sz; }

    /** 这个实体钻不钻得过去：太大的不送。身子歪一点、蹭一点边的放行。 */
    public boolean fits(net.minecraft.world.entity.Entity e) {
        // Bilateral scaling admits an eye crossing a freestanding opening. Solid wall
        // collision is still carved only inside the real aperture by Holes.carve.
        if (in.resize() && out.resize() && e instanceof net.minecraft.world.entity.player.Player) {
            double w = e.getBbWidth();
            return w <= Math.min(in.width(), in.height()) * 1.15 + .1
                    && w * sz <= Math.min(out.width(), out.height()) * 1.15 + .1;
        }
        return fits(e, in, 1) && fits(e, out, in.resize() && e instanceof net.minecraft.world.entity.LivingEntity ? sz : 1);
    }

    private static boolean fits(net.minecraft.world.entity.Entity e, Door d, double k) {
        double w = e.getBbWidth() * k, h = e.getBbHeight() * k, room = 1.15;
        return span(d.side(), w, h) <= d.width() * room + 0.1 && span(d.up(), w, h) <= d.height() * room + 0.1;
    }

    private static double span(Vec3 way, double w, double h) {
        return Math.max(Math.hypot(way.x, way.z) * w, Math.abs(way.y) * h);
    }

    /** in 跟前的一点，对应到 out 跟前是哪一点。 */
    public Vec3 point(Vec3 p) {
        Vec3 v = p.subtract(in.at());
        return out.at().add(out.side().scale(-v.dot(in.side()) * sx)).add(out.up().scale(v.dot(in.up()) * sy)).add(out.normal().scale(-v.dot(in.normal()) * sz));
    }

    /** 不放大缩小的换法，刚体用：两扇门大小不一样时，对着门中间的那一点最准。 */
    public Vec3 rigid(Vec3 p) {
        return out.at().add(rotate(p.subtract(in.at())));
    }

    public com.gaodynasty.gdynworld.api.physics.Colliders.Pose rigid(com.gaodynasty.gdynworld.api.physics.Colliders.Pose p) {
        var q = new Quaterniond(turn).mul(p.rotation()).normalize();
        return new com.gaodynasty.gdynworld.api.physics.Colliders.Pose(rigid(p.position()), q.x, q.y, q.z, q.w);
    }

    /** 只转方向，长短不变。 */
    public Vec3 rotate(Vec3 v) {
        Vector3d r = turn.transform(new Vector3d(v.x, v.y, v.z));
        return new Vec3(r.x, r.y, r.z);
    }

    /** 从 out 那边的方向换回 in 这边，带缩放：接在主画面的视图矩阵后面，就是从门里看过去的视图。 */
    public Matrix4f back() {
        return new Matrix4f().rotation(quat(in.turn())).scale((float) (-1 / sx), (float) (1 / sy), (float) (-1 / sz)).rotate(quat(out.turn()).conjugate());
    }

    private static org.joml.Quaternionf quat(Quaterniondc q) {
        return new org.joml.Quaternionf(q.x(), q.y(), q.z(), q.w());
    }

    /** 朝向过门以后是多少：{水平, 俯仰, 歪头}，角度。实体没有歪头，只有镜头用得上。 */
    public float[] look(float yaw, float pitch, float roll) {
        if (Math.abs(turn.x()) < 1e-7 && Math.abs(turn.z()) < 1e-7)   // 只是水平转，照加，不丢精度
            return new float[]{yaw + Mth.wrapDegrees((float) Math.toDegrees(2 * Math.atan2(turn.y(), turn.w())) * -1), pitch, roll};
        return angles(new Quaterniond(turn).mul(camera(yaw, pitch, roll)), yaw);
    }

    /** 和原版镜头同一个算法。 */
    public static Quaterniond camera(double yaw, double pitch, double roll) {
        return new Quaterniond().rotationYXZ(Math.PI - Math.toRadians(yaw), -Math.toRadians(pitch), -Math.toRadians(roll));
    }

    /** {@link #camera} 反过来；水平角取离 {@code near} 最近的那一圈。 */
    public static float[] angles(Quaterniond q, float near) {
        Vector3d f = q.transform(new Vector3d(0, 0, -1)), u = q.transform(new Vector3d(0, 1, 0));
        double pitch = -Math.toDegrees(Math.asin(Mth.clamp(f.y, -1, 1)));
        // 笔直朝上、朝下看时前方没有水平分量，用头顶的方向
        double yaw = Math.abs(f.y) < 0.9999 ? Math.toDegrees(Math.atan2(-f.x, f.z)) : f.y < 0 ? Math.toDegrees(Math.atan2(-u.x, u.z)) : Math.toDegrees(Math.atan2(u.x, -u.z));
        Quaterniond rest = camera(yaw, pitch, 0).conjugate().mul(q);
        return new float[]{near + Mth.wrapDegrees((float) yaw - near), (float) pitch, Mth.wrapDegrees((float) -Math.toDegrees(2 * Math.atan2(rest.z, rest.w)))};
    }
}

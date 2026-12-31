package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import net.minecraft.world.phys.Vec3;

/** 射线和刚体的盒子求交。 */
public final class BodyRay {
    private BodyRay() {}

    public static Bodies.RayHit nearest(Iterable<? extends BodyBase> bodies, Vec3 from, Vec3 to) {
        Bodies.RayHit best = null;
        double length = from.distanceTo(to);
        if (!(length > 1e-9)) return null;
        length += 1e-3;   // 常见写法是射线打到哪就查到哪，正好在面上也要算
        Vec3 dir = to.subtract(from).normalize();
        for (BodyBase b : bodies) {
            var f = b.fold();
            if (f != null) {   // 骑在传送门上：两边露着的各看一次
                for (int half = 0; half < 2; half++) {
                    Vec3 a = half == 0 ? from : f.back().rigid(from), d = half == 0 ? dir : f.back().rotate(dir);
                    double[] span = f.span(a, d, best == null ? length : best.distance(), half == 0);
                    var h = span == null ? null : one(b, a.add(d.scale(span[0])), d, span[1] - span[0]);
                    if (h == null) continue;
                    double far = span[0] + h.distance();
                    best = new Bodies.RayHit(b, from.add(dir.scale(far)), half == 0 ? h.normal() : f.way().rotate(h.normal()), far, h.part(), h.piece(), h.cell());
                }
                continue;
            }
            // 先用包围球挡掉大多数
            Vec3 center = b.position();
            double x = center.x-from.x, y = center.y-from.y, z = center.z-from.z;
            double along = Math.clamp(x*dir.x+y*dir.y+z*dir.z, 0, length);
            x -= along*dir.x;
            y -= along*dir.y;
            z -= along*dir.z;
            if (x*x+y*y+z*z > b.radius*b.radius) continue;
            var hit = hit(b, from, dir, best == null ? length : best.distance());
            if (hit != null) best = new Bodies.RayHit(b, hit.point(), hit.normal(), hit.distance(), b.partName(hit.box()), null, null);
            for (var p : b.pieces()) {
                var h = p.clip(from, from.add(dir.scale(best == null ? length : best.distance())));
                if (h != null) best = new Bodies.RayHit(b, h.point(), h.normal(), h.point().distanceTo(from), "", p, h.cell());
            }
        }
        return best;
    }

    private static Bodies.RayHit one(BodyBase b, Vec3 from, Vec3 dir, double length) {
        Bodies.RayHit best = null;
        var hit = hit(b, from, dir, length);
        if (hit != null) best = new Bodies.RayHit(b, hit.point(), hit.normal(), hit.distance(), b.partName(hit.box()), null, null);
        for (var p : b.pieces()) {
            var h = p.clip(from, from.add(dir.scale(best == null ? length : best.distance())));
            if (h != null) best = new Bodies.RayHit(b, h.point(), h.normal(), h.point().distanceTo(from), "", p, h.cell());
        }
        return best;
    }

    /** @param box 第几个盒子 */
    public record Hit(Vec3 point, Vec3 normal, double distance, int box) {}

    /** dir 是单位向量。没碰到是 null。 */
    public static Hit hit(java.util.List<Colliders.Box> boxes, Colliders.Pose pose, Vec3 from, Vec3 dir, double max) {
        return hit(boxes, pose, from, dir, max, null);
    }

    private static Hit hit(BodyBase body, Vec3 from, Vec3 dir, double max) {
        var boxes = body.shape().boxes();
        if (boxes.isEmpty()) return null;
        return hit(boxes, body.pose(), from, dir, max, boxes.size() >= 32 ? body.rayGroups() : null);
    }

    private static Hit hit(java.util.List<Colliders.Box> boxes, Colliders.Pose pose, Vec3 from, Vec3 dir,
                           double max, ImpactIndex groups) {
        if (boxes.isEmpty()) return null;
        if (!(boxes instanceof java.util.RandomAccess)) boxes = new java.util.ArrayList<>(boxes);
        Vec3 o = pose.local(from), d = pose.local(pose.position().add(dir));
        Vec3 normal = null;
        int found = -1;
        double[] outNormal = null;
        for (int index = 0; index < boxes.size(); index++) {
            if (groups != null && index % ImpactIndex.GROUP == 0 && !groups.overlapsRay(index,o,d,max)) {
                index += ImpactIndex.GROUP - 1;
                continue;
            }
            var box = boxes.get(index);
            var l = box.local();
            Vec3 p = l.local(o), v = l.local(l.position().add(d)), h = box.size().scale(0.5);
            var form = com.gaodynasty.gdynworld.internal.physics.Forms.form(box);
            if (form != null) {
                if (outNormal == null) outNormal = new double[3];
                else java.util.Arrays.fill(outNormal, 0);
                double t = form.ray(p.x, p.y, p.z, v.x, v.y, v.z, max, outNormal);
                if (t < 0) continue;
                max = t;
                found = index;
                normal = pose.rotate(l.rotate(new Vec3(outNormal[0], outNormal[1], outNormal[2])));
                continue;
            }
            double t0 = 0, t1 = max;
            Vec3 n = null;
            for (int a = 0; a < 3 && t0 <= t1; a++) {
                double x = a == 0 ? p.x : a == 1 ? p.y : p.z, s = a == 0 ? v.x : a == 1 ? v.y : v.z, e = a == 0 ? h.x : a == 1 ? h.y : h.z;
                if (Math.abs(s) < 1e-12) {
                    if (Math.abs(x) > e) t0 = Double.POSITIVE_INFINITY;
                    continue;
                }
                double in = (-Math.copySign(e, s) - x) / s, out = (Math.copySign(e, s) - x) / s;
                if (in > t0) {
                    t0 = in;
                    double k = -Math.signum(s);
                    n = new Vec3(a == 0 ? k : 0, a == 1 ? k : 0, a == 2 ? k : 0);
                }
                t1 = Math.min(t1, out);
            }
            if (t0 > t1) continue;
            max = t0;
            found = index;
            normal = n == null ? dir.scale(-1) : pose.rotate(l.rotate(n));
        }
        return normal == null ? null : new Hit(from.add(dir.scale(max)), normal, max, found);
    }
}

package com.gaodynasty.gdynworld.internal.physics.builtin;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.internal.physics.backend.Hold;
import com.gaodynasty.gdynworld.internal.physics.solver.Loads;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 零件靠连接传力。整个物体这一刻怎么加速是知道的，每个零件要跟着一起加速，差的那份力只能从它的连接上过；
 * 装在零件上的零件，力先传到它，再一起传下去。一处连接扛不住就断，剩下的接着扛，一处都不剩就掉了。
 * 和方块之间断不断是同一笔账（{@link Strain}），只是这里的连接是脚本说好的几个点。
 */
final class Rig {
    /** 一处连接自己有多粗，扭得动它的力臂。 */
    private static final double PAD = 0.2;
    /** 直接撞在零件上的力，有这么多变成把它从连接上撕下来：板子自己会瘪，连接跟着受罪。 */
    private static final double CRUSH = 0.45;
    /** 撞一下，震动传过去越远越弱：隔两格剩一半。 */
    private static final double FADE = 0.5;

    private static final class Link {
        String part;
        int on = -1;
        double mass;
        Vec3 center = Vec3.ZERO;
        final List<Hold> holds = new ArrayList<>(4);
        double spent;
        // 从上面传下来的：力和绕原点的力矩
        double fx, fy, fz, tx, ty, tz;
        double hit;
    }

    private record Solid(int link, Colliders.Box box) {}

    private final List<Link> links = new ArrayList<>();
    private final List<Solid> solids = new ArrayList<>();
    private int version = -1;
    private int[] order = {};
    private double[] near = {};
    private final double[] sample = new double[9], faceA = new double[9], faceB = new double[9];
    private final double[][] stiffness = new double[6][7];
    private final double[] solution = new double[6];

    // Compute child-before-parent order only when the assembly changes.
    private void orderLinks() {
        int n = links.size(), count=0;
        int[] children = new int[n], sorted = new int[n];
        for (Link l : links) if (l.on>=0) children[l.on]++;
        for (int i=0;i<n;i++) if (children[i]==0) sorted[count++]=i;
        for (int i=0;i<count;i++) {
            int parent=links.get(sorted[i]).on;
            if (parent>=0 && --children[parent]==0) sorted[count++]=parent;
        }
        order = count==n ? sorted : java.util.Arrays.copyOf(sorted,count);
        near = new double[n];
    }
    private Object shape;
    /** 断了的，主线程取走。 */
    final List<Hold> snapped = new ArrayList<>(0);
    double use;

    /** 主线程：形状或连接变了就重新理一遍。 */
    void take(BuiltinBody b) {
        int v = b.holdVersion;
        for (var p : b.pieces()) v = v * 31 + p.shape.version;
        if (v == version && shape == b.shape()) return;
        version = v;
        shape = b.shape();
        var old = new java.util.HashMap<String, Double>();
        for (Link l : links) old.put(l.part, l.spent);
        links.clear();
        solids.clear();
        var index = new java.util.HashMap<String, Integer>();
        for (Hold h : b.holds) {
            index.computeIfAbsent(h.part, k -> {
                var l = new Link();
                l.part = k;
                l.spent = old.getOrDefault(k, 0.0);
                links.add(l);
                return links.size() - 1;
            });
            links.get(index.get(h.part)).holds.add(h);
        }
        // 装在谁上面；谁在上面谁先算
        for (Link l : links) l.on = index.getOrDefault(l.holds.getFirst().on, -1);
        orderLinks();
        var all = b.shape().boxes();
        double[] masses = b.eachMass();
        for (int i = 0; i < all.size(); i++) {
            var x = all.get(i);
            int k = index.getOrDefault(b.partName(i), -1);
            solids.add(new Solid(k, x));
            if (k >= 0) weigh(links.get(k), x.local().position(), masses[i]);
        }
        for (var p : b.pieces()) {
            int k = index.getOrDefault(p.on, -1);
            AABB[] box = {null};
            double[] sum = new double[4];
            p.shape.boxes(a -> box[0] = box[0] == null ? a : box[0].minmax(a));
            if (box[0] == null) continue;
            Vec3 c = p.local().world(box[0].getCenter());
            double r = 0.5 * Math.sqrt(box[0].getXsize() * box[0].getXsize() + box[0].getYsize() * box[0].getYsize() + box[0].getZsize() * box[0].getZsize());
            var local = new Colliders.Box(new Colliders.Pose(c, p.local().x(), p.local().y(), p.local().z(), p.local().w()),
                    new Vec3(box[0].getXsize(), box[0].getYsize(), box[0].getZsize()));
            solids.add(new Solid(k, local));
            if (k >= 0) {
                p.each((cell, s) -> {
                    double m = p.shape.mass(cell);
                    sum[0] += m * (cell.getX() + 0.5);
                    sum[1] += m * (cell.getY() + 0.5);
                    sum[2] += m * (cell.getZ() + 0.5);
                    sum[3] += m;
                });
                if (sum[3] > 0) weigh(links.get(k), p.local().world(new Vec3(sum[0] / sum[3], sum[1] / sum[3], sum[2] / sum[3])), sum[3]);
            }
        }
        b.tacks.forEach((k, t) -> {
            Integer at = index.get(k);
            if (at != null) weigh(links.get(at), t.center(), t.mass());
        });
    }

    private static void weigh(Link l, Vec3 at, double m) {
        double all = l.mass + m;
        l.center = l.center.scale(l.mass / all).add(at.scale(m / all));
        l.mass = all;
    }

    /** 力落在哪个零件上：最近的那个盒子。 */
    private int find(double x, double y, double z) {
        double best = Double.MAX_VALUE;
        int out = -1;
        for (int i = 0; i < solids.size(); i++) {
            var s = solids.get(i);
            Vec3 q = s.box.local().local(new Vec3(x, y, z));
            double a = Math.max(0, Math.abs(q.x) - s.box.size().x / 2), b = Math.max(0, Math.abs(q.y) - s.box.size().y / 2), c = Math.max(0, Math.abs(q.z) - s.box.size().z / 2), d = a * a + b * b + c * c;
            if (d >= best) continue;
            best = d;
            out = s.link;
        }
        return out;
    }

    /** 后台：acc 是质心的加速度（不含重力），turn 角加速度，spin 角速度，都是物体自己的方向；center 是质心。 */
    void solve(Loads loads, double[] acc, double[] turn, double[] spin, Vec3 center, double mass, double strength, boolean sudden) {
        use = 0;
        if (links.isEmpty()) return;
        double[] l = sample;
        int n = links.size();
        java.util.Arrays.fill(near,0);
        double total = 0;
        double all = 0, gentle = 1;
        for (int i = 0; i < loads.count(); i++) {
            loads.get(i, l);
            all += Math.sqrt(l[3] * l[3] + l[4] * l[4] + l[5] * l[5]);
        }
        if (all < 60 * mass) {   // 放下来磕一下不算撞，按平均到一刻的力算
            sudden = false;
            gentle = 1.0 / loads.times;
        }
        for (Link k : links) k.fx = k.fy = k.fz = k.tx = k.ty = k.tz = k.hit = 0;
        for (int i = 0; i < loads.count(); i++) {
            loads.get(i, l);
            double x = center.x + l[0], y = center.y + l[1], z = center.z + l[2], f = Math.sqrt(l[3] * l[3] + l[4] * l[4] + l[5] * l[5]);
            total += f;
            if (sudden) for (int k = 0; k < n; k++) {
                Vec3 c = links.get(k).center;
                near[k] += f / (1 + FADE * Math.sqrt((c.x - x) * (c.x - x) + (c.y - y) * (c.y - y) + (c.z - z) * (c.z - z)));
            }
            int k = find(x, y, z);
            if (k < 0) continue;
            if (sudden) links.get(k).hit += spread(loads, i);
            add(links.get(k), x, y, z, -l[3], -l[4], -l[5], -l[6], -l[7], -l[8]);
        }
        for (int i = 0; i < n; i++) {
            Link k = links.get(i);
            double x = k.center.x - center.x, y = k.center.y - center.y, z = k.center.z - center.z;
            double sx = spin[1] * z - spin[2] * y, sy = spin[2] * x - spin[0] * z, sz = spin[0] * y - spin[1] * x;
            double m = k.mass * (sudden && total > 0 ? near[i] / total : 1);
            add(k, k.center.x, k.center.y, k.center.z,
                    m * (acc[0] + turn[1] * z - turn[2] * y + spin[1] * sz - spin[2] * sy),
                    m * (acc[1] + turn[2] * x - turn[0] * z + spin[2] * sx - spin[0] * sz),
                    m * (acc[2] + turn[0] * y - turn[1] * x + spin[0] * sy - spin[1] * sx), 0, 0, 0);
        }
        // 从最外面的往里传
        for (int at : order) {
            Link k = links.get(at);
            if (k.on >= 0) {
                Link o = links.get(k.on);
                o.fx += k.fx; o.fy += k.fy; o.fz += k.fz;
                o.tx += k.tx; o.ty += k.ty; o.tz += k.tz;
            }
            hold(k, strength / gentle, sudden);
        }
    }

    /** 一整面撞上去，求解器可能把力全记在一个角上（合起来是对的）；这里摊回同一面上的每个接触点。 */
    private double spread(Loads loads, int at) {
        double[] a = faceA, b = faceB;
        loads.get(at, a);
        double sum = 0, l = Math.sqrt(a[3] * a[3] + a[4] * a[4] + a[5] * a[5]);
        int n = 0;
        if (l == 0) return 0;
        for (int i = 0; i < loads.count(); i++) {
            loads.get(i, b);
            double m = Math.sqrt(b[3] * b[3] + b[4] * b[4] + b[5] * b[5]);
            if (m == 0 || (a[3] * b[3] + a[4] * b[4] + a[5] * b[5]) / (l * m) < 0.95) continue;
            if (Math.abs((b[0] - a[0]) * a[3] + (b[1] - a[1]) * a[4] + (b[2] - a[2]) * a[5]) > 0.15 * l) continue;
            sum += m;
            n++;
        }
        return sum / n;
    }

    private static void add(Link k, double x, double y, double z, double fx, double fy, double fz, double tx, double ty, double tz) {
        k.fx += fx;
        k.fy += fy;
        k.fz += fz;
        k.tx += y * fz - z * fy + tx;
        k.ty += z * fx - x * fz + ty;
        k.tz += x * fy - y * fx + tz;
    }

    private void hold(Link k, double strength, boolean sudden) {
        boolean first = true;
        while (!k.holds.isEmpty()) {
            double[] u = share(k);
            Hold worst = null;
            double most = 0, all = 0;
            for (Hold h : k.holds) all += Math.max(h.left, h.strength * 0.01);
            double crush = CRUSH * k.hit / all / strength;
            for (Hold h : k.holds) {
                double x = u[0] + u[4] * h.at.z - u[5] * h.at.y, y = u[1] + u[5] * h.at.x - u[3] * h.at.z, z = u[2] + u[3] * h.at.y - u[4] * h.at.x;
                double s = Math.sqrt(x * x + y * y + z * z + PAD * PAD * (u[3] * u[3] + u[4] * u[4] + u[5] * u[5])) / strength + crush;
                if (first && h.cycles>0) h.cycle(s);
                if (h.left<=0) s = Math.max(s,2);
                if (s > most) {
                    most = s;
                    worst = h;
                }
                // 撞得狠但没断的，也松了一点，多来几下就掉
                if (first && sudden && s > 0.5) h.left = Math.max(0,h.left-h.strength * 0.4 * Math.min(1, s - 0.5));
            }
            if (worst == null) return;
            if (first) {
                use = Math.max(use, most);
                k.spent = most > 1 ? k.spent + most - 1 : k.spent < 0.05 ? 0 : k.spent * 0.8;
                if (k.spent < 1 && worst.left > 0) return;
            } else if (most < 2) return;
            first = false;
            k.spent = 0;
            k.holds.remove(worst);
            snapped.add(worst);
        }
        k.spent = 0;
    }

    /** 几处连接怎么分：零件当成硬的，连接当成弹簧，越结实越硬。返回零件挪了多少、转了多少，一处的位移就是它用掉了几成。 */
    private double[] share(Link k) {
        double[][] a = stiffness;
        for (double[] row : a) java.util.Arrays.fill(row,0);
        for (Hold h : k.holds) {
            double s = Math.max(h.left, h.strength * 0.01), x = h.at.x, y = h.at.y, z = h.at.z, p = PAD * PAD;
            for (int i = 0; i < 3; i++) a[i][i] += s;
            a[0][4] += s * z; a[0][5] -= s * y;
            a[1][3] -= s * z; a[1][5] += s * x;
            a[2][3] += s * y; a[2][4] -= s * x;
            a[3][3] += s * (y * y + z * z + p); a[4][4] += s * (x * x + z * z + p); a[5][5] += s * (x * x + y * y + p);
            a[3][4] -= s * x * y; a[3][5] -= s * x * z; a[4][5] -= s * y * z;
        }
        for (int i = 0; i < 6; i++) for (int j = 0; j < i; j++) a[i][j] = a[j][i];
        a[0][6]=k.fx; a[1][6]=k.fy; a[2][6]=k.fz;
        a[3][6]=k.tx; a[4][6]=k.ty; a[5][6]=k.tz;
        for (int i = 0; i < 6; i++) {   // 对称正定，不用选主元
            for (int j = i + 1; j < 6; j++) {
                double f = a[j][i] / a[i][i];
                for (int c = i; c < 7; c++) a[j][c] -= f * a[i][c];
            }
        }
        double[] u = solution;
        for (int i = 5; i >= 0; i--) {
            double v = a[i][6];
            for (int j = i + 1; j < 6; j++) v -= a[i][j] * u[j];
            u[i] = v / a[i][i];
        }
        return u;
    }
}

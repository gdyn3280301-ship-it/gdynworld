import com.gaodynasty.gdynworld.internal.physics.solver.*;

import java.util.Random;

/** 自研求解器的离线检查：研究文档第 5 节的五条过关标准。用法见同目录 README。 */
public final class SolverCheck {
    static final float DT = 1 / 60F;
    static final Crew NONE = new Crew();
    static int failed;

    public static void main(String[] a) throws Exception {
        String only = a.length > 0 ? a[0] : "";
        long t0 = System.nanoTime();
        double x = 1;
        for (int i = 0; i < 100_000_000; i++) x = x * 1.0000001 + 1e-9;
        // 笔记本用电池或降频时这里会变大，下面的耗时要按它换算
        System.out.printf("机器快慢：一亿次串行浮点 %.0f 毫秒 %s%n", (System.nanoTime() - t0) / 1e6, x > 0 ? "" : " ");
        System.out.println("SIMD: " + ModuleLayer.boot().findModule("jdk.incubator.vector").isPresent() + "  cores: " + Runtime.getRuntime().availableProcessors());
        if (only.isEmpty() || only.equals("1")) { drop(); stack(); energy(); spin(); }
        if (only.isEmpty() || only.equals("2")) { chain(); door(); }
        if (only.isEmpty() || only.equals("3")) { tunnel(); slide(); }
        if (only.isEmpty() || only.equals("4")) { threads(); }
        if (only.isEmpty() || only.equals("5")) { ship(); }
        if (only.isEmpty() || only.equals("6")) { soak(); }
        if (only.isEmpty() || only.equals("7")) { friction(); axes(); ropes(); }
        if (only.isEmpty() || only.equals("8")) { car(); }
        if (only.isEmpty() || only.equals("9")) { mixed(); }
        if (only.isEmpty() || only.equals("10")) { solids(); solidPile(); groups(); curves(); }
        if (only.isEmpty() || only.equals("11")) stress();
        if (only.isEmpty() || only.equals("12")) soft();
        if (only.equals("bench")) bench();
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }

    /** 一条梁和已知的公式比，再看大船要多久。 */
    static void stress() {
        double[] zero = new double[3];
        for (int axis = 0; axis < 3; axis++) {
            int n = 20;
            int[] at = new int[n * 3];
            float[] m = new float[n], s = new float[n];
            boolean[] held = new boolean[n];
            for (int i = 0; i < n; i++) {
                at[i * 3 + axis] = i + 5;
                m[i] = 2;
                s[i] = 1000;
            }
            held[0] = true;
            double[] a = new double[3];
            a[(axis + 1) % 3] = 10;
            var beam = new Stress(at, m, s, held);
            beam.begin();
            beam.solve(new double[]{3, 1, 2}, a, zero, zero);
            // 悬臂梁：M = w L² / 2，一格见方的截面 W = 1/6
            double want = 2 * 10 * 19 * 19 / 2.0 * 6 / 1000;
            check("cantilever " + axis, Math.abs(beam.worst - want) < 1e-6 * want && beam.broken().length == 19 && beam.where()[axis] == 6, beam.worst + " want " + want);
            // 头上再挂一个重物
            beam.begin();
            double[] f = new double[3], tip = {0.5, 0.5, 0.5};
            f[(axis + 1) % 3] = -50;
            tip[axis] = n + 4.5;
            beam.load(beam.near(tip[0], tip[1], tip[2]), tip[0], tip[1], tip[2], f[0], f[1], f[2], 0, 0, 0);
            beam.solve(zero, a, zero, zero);
            want += 50 * 18.5 * 6 / 1000;
            check("cantilever with a weight " + axis, Math.abs(beam.worst - want) < 1e-6 * want, beam.worst + " want " + want);
            // 没人扶着，绕中间转：中间的拉力 = m w² Σr
            var free = new Stress(at, m, s, new boolean[n]);
            free.begin();
            double[] w = new double[3], c = {0.5, 0.5, 0.5};
            w[(axis + 1) % 3] = 3;
            c[axis] = 15;
            free.solve(c, zero, zero, w);
            want = 2 * 9 * (10 * 10 / 2.0) / 1000;
            check("spinning bar " + axis, Math.abs(free.worst - want) < 1e-6 * want && free.where()[axis] == 15, free.worst + " want " + want);
            // 角加速度：两头各推一下，自己平衡，弯矩在截面上最大
            free.begin();
            double[] p = {0.5, 0.5, 0.5};
            for (int k = -1; k <= 1; k += 2) {
                p[axis] = 15 + k * 9.5;
                double[] g = new double[3];
                g[(axis + 1) % 3] = k * 30;
                free.load(free.near(p[0], p[1], p[2]), p[0], p[1], p[2], g[0], g[1], g[2], 0, 0, 0);
            }
            double inertia = 0;
            for (int i = 0; i < n; i++) inertia += 2 * ((i - 9.5) * (i - 9.5) + 1 / 12.0 + 1 / 12.0);
            double[] e = new double[3];
            e[(axis + 2) % 3] = 2 * 30 * 9.5 / inertia;
            free.solve(c, zero, e, zero);
            check("twirled bar balances " + axis, free.worst > 0.05 && free.worst < 1.8, free.worst + "");
        }
        // 环：到处都有两条路，不算
        int[] ring = {0, 0, 0, 1, 0, 0, 2, 0, 0, 2, 0, 1, 2, 0, 2, 1, 0, 2, 0, 0, 2, 0, 0, 1};
        float[] one = new float[8];
        java.util.Arrays.fill(one, 1);
        var loop = new Stress(ring, one, one, new boolean[]{true, false, false, false, false, false, false, false});
        loop.begin();
        loop.solve(zero, new double[]{0, 10, 0}, zero, zero);
        check("ring has no single cut", loop.worst == 0, loop.worst + "");
        for (int len : new int[]{50, 400}) {
            var cells = new java.util.ArrayList<int[]>();
            for (int x = 0; x < len; x++) for (int y = 0; y < 16; y++) for (int z = 0; z < 24; z++) if (x == 0 || y == 0 || z == 0 || x == len - 1 || y == 15 || z == 23 || x % 10 == 0) cells.add(new int[]{x, y, z});
            int n = cells.size();
            int[] at = new int[n * 3];
            for (int i = 0; i < n; i++) System.arraycopy(cells.get(i), 0, at, i * 3, 3);
            float[] m = new float[n];
            java.util.Arrays.fill(m, 1);
            Stress s = null;
            for (int i = 0; i < 20; i++) s = new Stress(at, m, m, new boolean[n]);
            long t = System.nanoTime();
            for (int i = 0; i < 10; i++) s = new Stress(at, m, m, new boolean[n]);
            long u = System.nanoTime();
            for (int i = 0; i < 1000; i++) {
                s.begin();
                for (int k = 0; k < 30; k++) s.load(k, 0, 0, 0, 1, 2, 3, 0, 0, 0);
                s.solve(zero, new double[]{1, 2, 3}, new double[]{1, 0, 0}, zero);
            }
            long v = System.nanoTime();
            for (int i = 0; i < 300; i++) s.bend(1);
            long e = System.nanoTime();
            System.out.printf("%d 格：建骨架 %.2f 毫秒，每刻 %.4f 毫秒；弯曲每刻摊到 %.5f 毫秒%n", n, (u - t) / 1e7, (v - u) / 1e9, (e - v) / 300e6 / 3);
        }
    }

    static void check(String what, boolean ok, String detail) {
        if (!ok) failed++;
        System.out.printf("%s  %s  %s%n", ok ? "PASS" : "FAIL", what, detail);
    }

    static World floor(int r) {
        World w = new World();
        for (int x = -r; x < r; x++) for (int z = -r; z < r; z++) w.terrain.set(x, -1, z, true);
        return w;
    }

    static double[] p(World w, int i) {
        double[] o = new double[3];
        w.position(i, o);
        return o;
    }

    static float[] v(World w, int i) {
        float[] o = new float[6];
        w.velocity(i, o);
        return o;
    }

    static float[] q(World w, int i) {
        float[] o = new float[4];
        w.rotation(i, o);
        return o;
    }

    static void run(World w, double seconds) {
        Crew c = new Crew();
        for (int i = 0; i < Math.round(seconds * 60); i++) w.step(DT, c);
    }

    static void drop() {
        World w = floor(16);
        int b = w.add(Shape.box(0.5, 0.5, 0.5, 1), 0.3, 5, 0.3), t = w.add(Shape.box(0.5, 0.5, 0.5, 1), 5.3, 6, 0.3);
        w.setPose(t, 5.3, 6, 0.3, 0.3F, 0.5F, 0.2F, 0.7F);
        run(w, 6);
        check("落地", Math.abs(p(w, b)[1] - 0.5) < 0.01 && Math.abs(p(w, t)[1] - 0.5) < 0.02 && w.asleep(b) && w.asleep(t), "y=" + p(w, b)[1] + " / " + p(w, t)[1] + " 休眠 " + w.asleep(b) + w.asleep(t));
        w.setTerrain(0, -1, 0, false);
        w.setTerrain(0, -1, -1, false); w.setTerrain(-1, -1, 0, false); w.setTerrain(-1, -1, -1, false);
        for (int x = -1; x < 2; x++) for (int z = -1; z < 2; z++) w.setTerrain(x, -1, z, false);
        run(w, 1);
        check("挖掉脚下会醒", p(w, b)[1] < -2, "y=" + p(w, b)[1]);
        World far = new World();
        for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) far.terrain.set(10_000_000 + x, -1, -10_000_000 + z, true);
        int f = far.add(Shape.box(0.5, 0.5, 0.5, 1), 10_000_004.3, 3, -9_999_996.3);
        run(far, 3);
        check("离原点一千万格", Math.abs(p(far, f)[1] - 0.5) < 0.01 && far.asleep(f), "y=" + p(far, f)[1]);
    }

    /** 1：十层箱子放一分钟（关掉休眠）不倒、不漂、不自己动。 */
    static void stack() {
        for (boolean wall : new boolean[]{false, true}) {
            World w = floor(16);
            w.sleeping = false;
            int[] id = new int[wall ? 100 : 10];
            for (int i = 0; i < id.length; i++) id[i] = w.add(Shape.box(0.5, 0.5, 0.5, 1), wall ? i / 10 * 1.02 - 5 : 0.5, 0.5 + i % 10, 0.5);
            run(w, 10);
            double[][] at = new double[id.length][];
            for (int i = 0; i < id.length; i++) at[i] = p(w, id[i]);
            run(w, 50);
            double drift = 0, speed = 0, low = 0;
            for (int i = 0; i < id.length; i++) {
                double[] n = p(w, id[i]);
                drift = Math.max(drift, Math.hypot(Math.hypot(n[0] - at[i][0], n[1] - at[i][1]), n[2] - at[i][2]));
                low = Math.max(low, Math.abs(n[1] - 0.5 - i % 10));
                for (float s : v(w, id[i])) speed = Math.max(speed, Math.abs(s));
            }
            check(wall ? "十列十层" : "十层箱子 60 秒", drift < 0.01 && speed < 0.02 && low < 0.1, String.format("漂移 %.5f 最大速度 %.5f 下沉 %.4f", drift, speed, low));
        }
    }

    /** 乱堆一堆，总能量只减不增。 */
    static void energy() {
        World w = floor(24);
        Random r = new Random(5);
        int[] id = new int[120];
        double[] m = new double[id.length];
        for (int i = 0; i < id.length; i++) {
            double h = 0.25 + r.nextDouble() * 0.5;
            id[i] = w.add(Shape.box(h, h, h, m[i] = 8 * h * h * h), i % 4 * 2.8 - 4, 2 + i / 16 * 2.8, i / 4 % 4 * 2.8 - 4);
            w.setPose(id[i], p(w, id[i])[0], p(w, id[i])[1], p(w, id[i])[2], r.nextFloat() - 0.5F, r.nextFloat() - 0.5F, r.nextFloat() - 0.5F, r.nextFloat());
        }
        Crew c = new Crew();
        double last = Double.MAX_VALUE, gain = 0, first = 0;
        for (int s = 0; s < 60 * 20; s++) {
            w.step(DT, c);
            double e = 0;
            for (int i = 0; i < id.length; i++) {
                float[] v = v(w, id[i]);
                double h2 = Math.pow(m[i], 2 / 3.0) / 6;
                e += 0.5 * m[i] * (v[0] * v[0] + v[1] * v[1] + v[2] * v[2]) + 0.5 * m[i] * h2 * (v[3] * v[3] + v[4] * v[4] + v[5] * v[5]) - m[i] * w.gravity * p(w, id[i])[1];
            }
            if (s == 0) first = e;
            gain = Math.max(gain, e - last);   // 应当只减
            last = e;
        }
        double low = 9;
        for (int i : id) {
            low = Math.min(low, p(w, i)[1]);
            if (p(w, i)[1] < 0) System.out.println("  掉下去的在 " + java.util.Arrays.toString(p(w, i)));
        }
        check("乱堆不增能", gain < first * 0.002 && low > 0.2, String.format("单步最大增加 %.4f%% 最低 %.3f 还醒着 %d", gain / first * 100, low, w.awakeCount()));
    }

    /** 长条在空中绕中间轴翻，角动量和能量基本守恒。 */
    static void spin() {
        World w = new World();
        w.gravity = 0;
        int b = w.add(Shape.box(0.2, 0.6, 1.2, 2), 0, 0, 0);
        w.setVelocity(b, 0, 0, 0, 0.05, 6, 0.05);
        double[] a = momentum(w, b);
        run(w, 10);
        double[] n = momentum(w, b);
        double la = Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]), d = Math.sqrt(Math.pow(n[0] - a[0], 2) + Math.pow(n[1] - a[1], 2) + Math.pow(n[2] - a[2], 2));
        check("空翻", d / la < 0.1 && n[3] <= a[3] * 1.01 && n[3] > a[3] * 0.7, String.format("角动量偏 %.2f%% 能量剩 %.1f%%", d / la * 100, n[3] / a[3] * 100));
    }

    static double[] momentum(World w, int b) {
        double ix = 2 / 3.0 * (0.36 + 1.44), iy = 2 / 3.0 * (0.04 + 1.44), iz = 2 / 3.0 * (0.04 + 0.36);
        float[] q = q(w, b), v = v(w, b);
        double[] l = rot(q, new double[]{v[3], v[4], v[5]}, -1);
        double e = 0.5 * (ix * l[0] * l[0] + iy * l[1] * l[1] + iz * l[2] * l[2]);
        double[] o = rot(q, new double[]{ix * l[0], iy * l[1], iz * l[2]}, 1);
        return new double[]{o[0], o[1], o[2], e};
    }

    static double[] rot(float[] q, double[] v, int s) {
        double x = q[0] * s, y = q[1] * s, z = q[2] * s, w = q[3];
        double tx = 2 * (y * v[2] - z * v[1]), ty = 2 * (z * v[0] - x * v[2]), tz = 2 * (x * v[1] - y * v[0]);
        return new double[]{v[0] + w * tx + y * tz - z * ty, v[1] + w * ty + z * tx - x * tz, v[2] + w * tz + x * ty - y * tx};
    }

    /** 2：20 节链条，末端再挂重物；末端到挂点的距离误差。 */
    static void chain() {
        for (double load : new double[]{1, 10}) {
            World w = new World();
            w.jointPasses = Integer.getInteger("passes", w.jointPasses);
            w.substeps = Integer.getInteger("sub", 4);
            int last = 0;
            for (int i = 0; i < 20; i++) {
                int b = w.add(Shape.box(0.5, 0.1, 0.1, i == 19 ? load : 1), i + 0.5, 50, 0);
                w.hinge(last, b, i, 50, 0, 0, 0, 1);
                last = b;
            }
            Crew c = new Crew();
            double worst = 0;
            for (int s = 0; s < 60 * 20; s++) {
                w.step(DT, c);
                double[] at = p(w, last), e = rot(q(w, last), new double[]{0.5, 0, 0}, 1);
                worst = Math.max(worst, Math.hypot(at[0] + e[0], at[1] + e[1] - 50) - 20);
            }
            double[] at = p(w, last), e = rot(q(w, last), new double[]{0.5, 0, 0}, 1);
            double len = Math.hypot(at[0] + e[0], at[1] + e[1] - 50);
            check("20 节链条，末端重 " + load, worst < 0.2 && Math.abs(at[2]) < 0.01, String.format("最多拉长 %.4f（%.2f%%） 末了长 %.4f 侧偏 %.5f", worst, worst / 20 * 100, len, at[2]));
        }
    }

    /** 车身急刹，没锁的门自己甩开，到限位停住。 */
    static void door() {
        World w = floor(64);
        w.terrainFriction = 0;
        int car = w.add(Shape.box(2, 0.5, 1, 20), -30, 0.52, 0), door = w.add(Shape.box(0.5, 0.4, 0.05, 1), -29.5, 0.6, 1.1);
        // 铰链在门的前沿：刹车时后沿往外、往前甩
        Hinge h = w.hinge(car, door, -29, 0.6, 1.1, 0, 1, 0);
        h.turn.limited = true;
        h.turn.lower = -0.02F;
        h.turn.upper = 1.2F;
        w.setVelocity(car, 15, 0, 0, 0, 0, 0);
        w.setVelocity(door, 15, 0, 0, 0, 0, 0);
        // 门稍微开条缝
        w.impulse(door, 0, 0, 0.1, -30, 0.6, 1.1);
        Crew c = new Crew();
        for (int i = 0; i < 20; i++) w.step(DT, c);
        float before = h.angle(w), top = 0, low = 9;
        for (int i = 0; i < 60; i++) {
            float vx = v(w, car)[0];
            w.force(car, -20 * Math.min(40, vx / DT), 0, 0, 0, 0, 0);
            w.step(DT, c);
            top = Math.max(top, h.angle(w));
            low = Math.min(low, h.angle(w));
        }
        check("急刹甩门", before < 0.5 && top > 1.0 && top < 1.3 && low > -0.1, String.format("刹车前 %.3f 最大 %.3f 弧度（限位 1.2）", before, top));
        h.breakForce = 5;
        w.impulse(door, 0, 0, 200, p(w, door)[0], p(w, door)[1], p(w, door)[2]);
        w.step(DT, c);
        check("撞断铰链", h.broken, "断了 " + h.broken);
        World m = new World();
        int wheel = m.add(Shape.box(0.5, 0.5, 0.1, 1), 0, 10, 0);
        Hinge k = m.hinge(0, wheel, 0, 10, 0, 0, 0, 1);
        k.turn.motor = true;
        k.turn.speed = 5;
        k.turn.most = 10;
        run(m, 2);
        float sp = v(m, wheel)[5];
        k.turn.motor = false;
        k.turn.spring = true;
        k.turn.target = 0.5F;
        k.turn.most = 100;
        run(m, 3);
        check("马达和伺服", Math.abs(sp - 5) < 0.05 && Math.abs(k.angle(m) - 0.5) < 0.02, "转速 " + sp + " 角度 " + k.angle(m));
    }

    /** 3：每秒 100 格撞一格厚的墙。 */
    static void tunnel() {
        Random r = new Random(1);
        int through = 0, bodyThrough = 0;
        Crew c = new Crew();
        for (int n = 0; n < 1000; n++) {
            World w = new World();
            w.gravity = 0;
            for (int y = -8; y < 8; y++) for (int z = -8; z < 8; z++) w.terrain.set(10, y, z, true);
            double h = 0.05 + r.nextDouble() * 0.45;
            int b = w.add(Shape.box(h, h * (0.5 + r.nextDouble() * 0.5), h, 1), r.nextDouble() * 2, r.nextDouble() * 4 - 2, r.nextDouble() * 4 - 2);
            double[] at = p(w, b);
            w.setPose(b, at[0], at[1], at[2], r.nextFloat() - 0.5F, r.nextFloat() - 0.5F, r.nextFloat() - 0.5F, r.nextFloat() - 0.5F);
            w.setVelocity(b, 100, r.nextDouble() * 20 - 10, r.nextDouble() * 20 - 10, r.nextDouble() * 20 - 10, r.nextDouble() * 20 - 10, r.nextDouble() * 20 - 10);
            for (int i = 0; i < 30; i++) w.step(DT, c);
            if (p(w, b)[0] > 10) through++;
            World u = new World();
            u.gravity = 0;
            int wall = u.add(Shape.box(0.05, 3, 3, 1000), 10, 0, 0), d = u.add(Shape.box(h, h, h, 0.1), at[0], at[1] * 0.5, at[2] * 0.5);
            u.setVelocity(d, 100, 0, 0, 5, 5, 5);
            for (int i = 0; i < 30; i++) u.step(DT, c);
            if (p(u, d)[0] > p(u, wall)[0]) bodyThrough++;
        }
        check("高速撞墙 1000 次", through == 0, "穿过 " + through);
        check("高速撞薄板 1000 次", bodyThrough == 0, "穿过 " + bodyThrough);
    }

    /** 沿地面高速滑：方块接缝不绊。 */
    static void slide() {
        World w = floor(200);
        w.terrainFriction = 0;
        int b = w.add(Shape.box(0.5, 0.5, 0.5, 1), -190.3, 0.5, 0.3);
        w.setVelocity(b, 40, 0, 1.3, 0, 0, 0);
        run(w, 8);
        float[] v = v(w, b);
        check("滑过接缝", Math.abs(v[0] - 40) < 0.2 && Math.abs(p(w, b)[1] - 0.5) < 0.02, "速度 " + v[0] + " y " + p(w, b)[1]);
        World u = floor(64);
        for (int x = -60; x < 60; x++) for (int y = 0; y < 4; y++) u.terrain.set(x, y, 2, true);
        u.terrainFriction = 0;
        int c = u.add(Shape.box(0.5, 0.5, 0.5, 1), -50.3, 0.5, 1.48);
        u.setVelocity(c, 20, 0, 3, 0, 0, 0);
        run(u, 4);
        check("贴墙滑", Math.abs(v(u, c)[0] - 20) < 0.3, "速度 " + v(u, c)[0]);
    }

    static World pile(int n) {
        World w = floor(32);
        w.sleeping = false;
        Random r = new Random(3);
        for (int i = 0; i < n; i++) {
            int b = w.add(Shape.box(0.3 + r.nextDouble() * 0.3, 0.3 + r.nextDouble() * 0.3, 0.5, 1), i % 6 * 1.3 - 4, 1 + i / 36 * 1.3, i / 6 % 6 * 1.3 - 4);
            double[] at = p(w, b);
            w.setPose(b, at[0], at[1], at[2], r.nextFloat() * 0.2F, r.nextFloat(), 0, 1);
        }
        return w;
    }

    interface Stepper extends AutoCloseable {
        void step(World w);

        @Override
        default void close() {
        }
    }

    static Stepper team(int threads) {
        java.util.concurrent.ExecutorService pool = threads < 2 ? null : java.util.concurrent.Executors.newFixedThreadPool(threads - 1, x -> {
            Thread t = new Thread(x);
            t.setDaemon(true);
            return t;
        });
        return new Stepper() {
            public void step(World w) {
                Crew c = new Crew();
                for (int i = 1; i < threads; i++) pool.execute(c::help);
                for (int k = 0; k < 3; k++) w.step(DT, c);   // 一刻三步
                c.close();
            }

            public void close() {
                if (pool != null) pool.shutdown();
            }
        };
    }

    static long hash(World w, int n) {
        long h = 1;
        for (int i = 1; i <= n; i++) {
            for (double d : p(w, i)) h = h * 31 + Double.doubleToLongBits(d);
            for (float f : q(w, i)) h = h * 31 + Float.floatToIntBits(f);
            for (float f : v(w, i)) h = h * 31 + Float.floatToIntBits(f);
        }
        return h;
    }

    /** 4：线程数不同结果逐位一样；200 个活动物体每刻不超过 4 毫秒。 */
    static void threads() {
        long[] hash = new long[3];
        int[] t = {1, 2, 4};
        double[] best = new double[3], p95 = new double[3];
        for (int round = 0; round < 2; round++) for (int k = 0; k < 3; k++) {
            World w = pile(200);
            try (Stepper s = team(t[k])) {
                double[] ms = new double[200];
                for (int i = 0; i < 300; i++) {
                    long a = System.nanoTime();
                    s.step(w);
                    if (i >= 100) ms[i - 100] = (System.nanoTime() - a) / 1e6;
                }
                java.util.Arrays.sort(ms);
                best[k] = ms[100];
                p95[k] = ms[190];
            }
            hash[k] = hash(w, 200);
        }
        check("线程数不影响结果", hash[0] == hash[1] && hash[1] == hash[2], Long.toHexString(hash[0]) + " " + Long.toHexString(hash[1]) + " " + Long.toHexString(hash[2]));
        check("200 个活动物体", best[2] <= 4, String.format("每刻中位 1/2/4 线程 %.2f / %.2f / %.2f 毫秒，P95 %.2f / %.2f / %.2f", best[0], best[1], best[2], p95[0], p95[1], p95[2]));
    }

    static Grid hull(int lx, int ly, int lz) {
        Grid g = new Grid(true);
        for (int x = 0; x < lx; x++) for (int y = 0; y < ly; y++) for (int z = 0; z < lz; z++) {
            boolean shell = y == 0 || x == 0 || z == 0 || x == lx - 1 || z == lz - 1 || y % 4 == 0 || (x % 7 == 0 && z % 3 != 1);
            if (shell && !(y > 4 && (x + z) % 5 == 0)) g.set(x, y, z, 1);
        }
        return g;
    }

    /** 5：4000 格的船砸地、撞另一艘；改一格不超过 0.1 毫秒。 */
    static void ship() {
        for (int round = 0; round < 2; round++) {
            World w = floor(80);
            Grid g = hull(48, 13, 19), k = hull(48, 13, 19);
            int a = w.add(Shape.grid(g), 0, 9, 0), b = w.add(Shape.grid(k), 5, 30, 3);
            w.setVelocity(b, 0, -10, 0, 0, 0.4, 0.1);
            Crew c = new Crew();
            double worst = 0, sum = 0;
            int steps = 60 * 15;
            for (int i = 0; i < steps; i++) {
                long t = System.nanoTime();
                w.step(DT, c);
                double ms = (System.nanoTime() - t) / 1e6;
                worst = Math.max(worst, ms);
                sum += ms;
            }
            if (round == 0) continue;
            double[] pa = p(w, a), pb = p(w, b);
            check("船砸地、两船相撞", pa[1] > 3 && pb[1] > pa[1] && v(w, a)[1] < 0.1, String.format("%d 格 下船 y %.2f 上船 y %.2f 休眠 %b %b 单线程每步平均 %.3f 最慢 %.3f 毫秒", g.cells(), pa[1], pb[1], w.asleep(a), w.asleep(b), sum / steps, worst));
            Random r = new Random(9);
            long[] ns = new long[2000];
            for (int i = 0; i < ns.length; i++) {
                int x = r.nextInt(48), y = r.nextInt(13), z = r.nextInt(19);
                boolean on = g.solid(x, y, z);
                run(w, 1 / 60.0);
                long t = System.nanoTime();
                w.setBlock(a, x, y, z, on ? 0 : 1);
                w.refresh(a);
                ns[i] = System.nanoTime() - t;
            }
            java.util.Arrays.sort(ns);
            check("改一格", ns[1000] < 100_000, String.format("中位 %.1f 微秒 P95 %.1f 微秒", ns[1000] / 1e3, ns[1900] / 1e3));
        }
    }

    /** 9：盒子和斜着的方块片混在一个物体上，和全用盒子拼的一样；加方块以后已有的东西在世界里不动。 */
    static void mixed() {
        double t = Math.toRadians(30), c = Math.cos(t), s = Math.sin(t);
        float[] r = {(float) c, 0, (float) s, 0, 1, 0, (float) -s, 0, (float) c};
        double[][] end = new double[2][];
        float[][] vel = new float[2][];
        for (int k = 0; k < 2; k++) {
            World w = floor(20);
            for (int x = 3; x < 6; x++) w.terrain.set(x, 0, 0, true);
            Shape sh = Shape.compound().add(0, 0, 0, 1.5, 0.25, 0.6, null, 2);
            if (k == 0) {
                Grid g = new Grid(true);
                for (int x = 0; x < 3; x++) for (int z = 0; z < 2; z++) g.set(x, 0, z, 1);
                sh.grid(g, -1, 0.25, -1, r);
            } else for (int x = 0; x < 3; x++) for (int z = 0; z < 2; z++) {
                double a = x + 0.5, b = z + 0.5;
                sh.add(-1 + c * a + s * b, 0.75, -1 - s * a + c * b, 0.5, 0.5, 0.5, r, 1);
            }
            sh.seal();
            int b = w.add(sh, 2, 4, 0.5), hit = w.add(Shape.box(0.4, 0.4, 0.4, 1), 2.6, 7, 0.5);
            w.setVelocity(b, 1, 0, 0, 0.3, 0.5, 0.2);
            run(w, 0.6);
            vel[k] = v(w, b);
            run(w, 5);
            end[k] = p(w, b);
            check(k == 0 ? "方块片：站得住" : "全是盒子：站得住", Math.abs(sh.mass() - 8) < 1e-6 && end[k][1] > 0.2 && p(w, hit)[1] > 0.3, String.format("y %.3f 压着的 %.3f 质心 %.3f %.3f %.3f", end[k][1], p(w, hit)[1], sh.centerOfMass()[0], sh.centerOfMass()[1], sh.centerOfMass()[2]));
        }
        double d = 0;
        for (int i = 0; i < 6; i++) d = Math.max(d, Math.abs(vel[0][i] - vel[1][i]));
        check("落下来碰第一下前后一致", d < 0.15, String.format("速度最多差 %.4f", d));

        World w = new World();
        w.gravity = 0;
        Grid g = new Grid(true);
        g.set(0, 0, 0, 1);
        int b = w.add(Shape.compound().add(0, 0, 0, 0.5, 0.5, 0.5, null, 1).grid(g, 0.5, -0.5, -0.5, null).seal(), 0.5, 0, 0);
        w.setVelocity(b, 0, 0, 0, 0, 1, 0);
        run(w, 0.5);
        double[] at = p(w, b);
        float[] q = q(w, b), v = v(w, b);
        w.reshape(b, Shape.compound().add(0, 0, 0, 0.5, 0.5, 0.5, null, 1).seal());
        double yaw = 2 * Math.atan2(q[1], q[3]);
        double[] to = p(w, b);
        float[] u = v(w, b);
        // 剩下的那块在质心 -X 0.5 处
        check("掰掉一块", Math.abs(to[0] - (at[0] - 0.5 * Math.cos(yaw))) < 1e-4 && Math.abs(to[2] - (at[2] + 0.5 * Math.sin(yaw))) < 1e-4 && Math.abs(Math.hypot(u[0], u[2]) - 0.5) < 0.01,
                String.format("位置 %.3f %.3f 速度 %.3f（应为 0.5）", to[0], to[2], Math.hypot(u[0] - v[0], u[2] - v[2])));
    }

    /** 乱来：边跑边加删物体、挖地、改船、装拆铰链。不能出现非数、不能崩，1 线程和 4 线程逐位一样。 */
    static void soak() {
        long[] h = new long[2];
        boolean ok = true;
        for (int k = 0; k < 2; k++) {
            World w = floor(24);
            for (int x = -24; x < 24; x++) for (int z = -24; z < 24; z++) for (int y = -4; y < -1; y++) w.terrain.set(x, y, z, true);
            Random r = new Random(77);
            java.util.List<Integer> all = new java.util.ArrayList<>(), ships = new java.util.ArrayList<>();
            java.util.List<Hinge> joints = new java.util.ArrayList<>();
            try (Stepper s = team(k == 0 ? 1 : 4)) {
                for (int t = 0; t < 900; t++) {
                    int what = r.nextInt(6);
                    for (int b : java.util.List.copyOf(all)) if (p(w, b)[1] < -20) {
                        all.remove((Integer) b);
                        ships.remove((Integer) b);
                        w.remove(b);
                    }
                    if (all.size() < 150 && what < 3) {
                        double hx = 0.1 + r.nextDouble() * 0.6;
                        Shape sh = r.nextInt(4) == 0 ? Shape.compound().add(0, 0, 0, 0.8, 0.1, 0.4, null, 1).add(0, 0.5, 0, 0.1, 0.5, 0.1, new float[]{0.8F, -0.6F, 0, 0.6F, 0.8F, 0, 0, 0, 1}, 0.5).seal() : Shape.box(hx, 0.3, 0.4, 1);
                        int b = w.add(sh, r.nextDouble() * 16 - 8, 6 + r.nextDouble() * 6, r.nextDouble() * 16 - 8);
                        w.setVelocity(b, r.nextDouble() * 60 - 30, 0, r.nextDouble() * 60 - 30, r.nextDouble() * 10, r.nextDouble() * 10, r.nextDouble() * 10);
                        w.material(b, r.nextFloat(), r.nextInt(3) == 0 ? 0.6F : 0);
                        all.add(b);
                    }
                    if (what == 3 && all.size() > 60) {
                        int b = all.remove(r.nextInt(all.size()));
                        w.remove(b);
                        ships.remove((Integer) b);
                    }
                    if (t % 90 == 10) {
                        int b = w.add(Shape.grid(hull(6, 4, 5)), r.nextDouble() * 10 - 5, 14, r.nextDouble() * 10 - 5);
                        all.add(b);
                        ships.add(b);
                    }
                    if (what == 4) w.setTerrain(r.nextInt(30) - 15, -1 - r.nextInt(2), r.nextInt(30) - 15, r.nextBoolean());
                    if (what == 5 && !ships.isEmpty()) w.setBlock(ships.get(r.nextInt(ships.size())), r.nextInt(6), r.nextInt(4), r.nextInt(5), r.nextInt(3) == 0 ? 0 : 1);
                    if (t % 20 == 0 && all.size() > 4) {
                        int a = all.get(r.nextInt(all.size())), b = all.get(r.nextInt(all.size()));
                        if (a != b) {
                            double[] at = p(w, a);
                            Hinge j = w.hinge(a, r.nextInt(5) == 0 ? 0 : b, at[0], at[1], at[2], r.nextDouble() - 0.5, 1, 0);
                            j.breakForce = 400;
                            joints.add(j);
                        }
                    }
                    if (t % 100 == 99) for (Hinge j : java.util.List.copyOf(joints)) w.remove(j);
                    s.step(w);
                    for (int b : all) {
                        double[] at = p(w, b);
                        float[] v = v(w, b);
                        double sp = Math.sqrt(v[0] * v[0] + v[2] * v[2] + v[1] * v[1]), sw = Math.sqrt(v[3] * v[3] + v[4] * v[4] + v[5] * v[5]);
                        // 掉出场地的一直在加速，不算
                        boolean bad = !Double.isFinite(at[0] + at[1] + at[2] + sp + sw) || at[1] > -5 && (sp > 150 || sw > 150);
                        if (bad && ok) System.out.printf("  第 %d 刻物体 %d 在 %.1f %.1f %.1f 速度 %.1f 转速 %.1f 船 %b%n", t, b, at[0], at[1], at[2], sp, sw, ships.contains(b));
                        ok &= !bad;
                    }
                }
            }
            for (int b : all) {
                for (double d : p(w, b)) h[k] = h[k] * 31 + Double.doubleToLongBits(d);
            }
            int deep = 0;
            for (int b : all) if (p(w, b)[1] < -4 && Math.abs(p(w, b)[0]) < 23 && Math.abs(p(w, b)[2]) < 23 && p(w, b)[1] > -6) deep++;
            System.out.println("  物体 " + all.size() + " 船 " + ships.size() + " 扫掠拦下 " + w.swept + " 醒着 " + w.awakeCount() + " 陷进地底 " + deep);
        }
        check("乱来", ok && h[0] == h[1], Long.toHexString(h[0]) + " " + Long.toHexString(h[1]));
    }

    /** -Dn=物体数 -Dt=线程数 只跑一种。 */
    static void bench() {
        int ticks = Integer.getInteger("ticks", 100);
        Integer one = Integer.getInteger("n"), team = Integer.getInteger("t");
        for (int n : one != null ? new int[]{one} : new int[]{200, 1000, 3000}) for (int t : team != null ? new int[]{team} : new int[]{1, 4}) {
            World w = pile(n);
            try (Stepper s = team(t)) {
                double[][] ms = new double[6][ticks];
                for (int i = 0; i < 60; i++) s.step(w);
                for (int i = 0; i < ticks; i++) {
                    long a = System.nanoTime();
                    s.step(w);
                    ms[5][i] = (System.nanoTime() - a) / 1e6;
                    for (int k = 0; k < 5; k++) ms[k][i] = w.nanos[k] / 1e3;
                }
                for (double[] m : ms) java.util.Arrays.sort(m);
                int h = ticks / 2;
                System.out.printf("%d 个 %d 线程 每刻中位 %.2f P95 %.2f 毫秒  接触组 %d  每步微秒 粗筛 %.0f 窄相 %.0f 准备 %.0f 求解 %.0f 收尾 %.0f%n", n, t, ms[5][h], ms[5][ticks * 95 / 100], w.contacts(),
                        ms[0][h], ms[1][h], ms[2][h], ms[3][h], ms[4][h]);
            }
        }
    }

    // ---- 7：摩擦和各种连接 ----

    static double slideFar(World w, double angle, float mu) {
        int b = w.add(Shape.box(0.5, 0.25, 0.5, 1), 0, 0.25, 0);
        w.material(b, mu, 0);
        run(w, 0.2);
        double[] from = p(w, b);
        w.setVelocity(b, 10 * Math.cos(angle), 0, 10 * Math.sin(angle), 0, 0, 0);
        run(w, 15);
        double[] to = p(w, b);
        return Math.hypot(to[0] - from[0], to[2] - from[2]);
    }

    static Soft cloth(double x, double y, double z, int nx, int nz, double gap, float give) {
        double[] p = new double[nx * nz * 3];
        float[] m = new float[nx * nz];
        java.util.Arrays.fill(m, 0.02F);
        var links = new java.util.ArrayList<int[]>();
        int[] quads = new int[(nx - 1) * (nz - 1) * 4];
        int q = 0;
        for (int j = 0; j < nz; j++) for (int i = 0; i < nx; i++) {
            int a = j * nx + i;
            p[a * 3] = x + i * gap;
            p[a * 3 + 1] = y;
            p[a * 3 + 2] = z + j * gap;
            if (i > 0) links.add(new int[]{a - 1, a});
            if (j > 0) links.add(new int[]{a - nx, a});
            if (i > 0 && j > 0) {
                links.add(new int[]{a - nx - 1, a});
                links.add(new int[]{a - nx, a - 1});
                for (int k : new int[]{a - nx - 1, a - nx, a, a - 1}) quads[q++] = k;
            }
        }
        float[] g = new float[links.size()];
        java.util.Arrays.fill(g, give);
        Soft s = new Soft(p, m, 0.06F, links.stream().flatMapToInt(java.util.Arrays::stream).toArray(), g, quads);
        s.slack = 100;
        return s;
    }

    /** 布：落地铺平、盖住箱子、四角吊着兜住箱子、把钉着它的东西往下坠、扯断；睡得着。 */
    static void soft() {
        double[] p = new double[4096 * 3];
        World w = floor(12);
        Soft s = cloth(-2, 3, -2, 17, 17, 0.25, 1e-5F);
        int box = w.add(Shape.box(0.5, 0.5, 0.5, 5), 0, 0.5, 0);
        w.add(s);
        double low = 9;
        for (int i = 0; i < 600; i++) {
            w.step(DT, NONE);
            s.positions(p);
            for (int k = 0; k < s.n; k++) low = Math.min(low, p[k * 3 + 1]);
        }
        double mid = p[(8 * 17 + 8) * 3 + 1];
        check("布盖在箱子上", Math.abs(mid - 1.06) < 0.03 && low > 0.03 && p[1] < 0.3, String.format("中间 %.3f 角 %.3f 最低 %.3f 拉长 %.3f", mid, p[1], low, s.stretch));
        check("布睡得着", s.still() && w.asleep(box), s.still() + " " + w.asleep(box));

        w = floor(12);
        s = cloth(-2, 4, -2, 17, 17, 0.25, 1e-5F);
        w.add(s);
        for (int c : new int[]{0, 16, 16 * 17, 17 * 17 - 1}) s.pin(w, c, 0);
        box = w.add(Shape.box(0.4, 0.4, 0.4, 3), 0, 5, 0);
        double[] at = new double[3];
        for (int i = 0; i < 600; i++) w.step(DT, NONE);
        w.position(box, at);
        check("四角吊着兜住箱子", at[1] > 1.5 && at[1] < 4.4 && s.stretch < 1.4, String.format("箱子高 %.2f 拉长 %.3f", at[1], s.stretch));

        // 盖子落上去：动量守得住。空中、无重力，布撞箱子，合起来的动量不变
        w = new World();
        w.gravity = 0;
        s = cloth(-1, 1, -1, 9, 9, 0.25, 1e-5F);
        s.damping = 0;
        s.air = 0;
        s.friction = 0;
        w.add(s);
        box = w.add(Shape.box(0.5, 0.5, 0.5, 2), 0, 0, 0);
        for (int k = 0; k < s.n; k++) s.kick(k, 0, -4, 0);
        for (int i = 0; i < 30; i++) w.step(DT, NONE);
        float[] v = new float[6];
        w.velocity(box, v);
        double sum = 2 * v[1];
        for (int k = 0; k < s.n; k++) {
            s.velocity(k, v);
            sum += 0.02 * v[1];
        }
        check("撞上去动量不变", Math.abs(sum + 81 * 0.02 * 4) < 0.25, String.format("%.3f 应为 %.3f", sum, -81 * 0.02 * 4));

        w = floor(12);
        s = cloth(-1, 6, -1, 9, 9, 0.25, 1e-5F);
        s.tear = 40;
        w.add(s);
        for (int k = 0; k < 9; k++) s.pin(w, k, 0);
        for (int i = 0; i < 60; i++) w.step(DT, NONE);
        int whole = s.rips;
        for (int i = 0; i < 60; i++) {
            for (int k = 72; k < 81; k++) s.push(k, 0, -60, 0);
            w.step(DT, NONE);
            s.unload();
        }
        check("自己挂着不破，使劲扯会破", whole == 0 && s.rips > 0, whole + " -> " + s.rips);

        // 四面体的梯度对不对：一格果冻压扁一点，体积约束自己把它撑回去，动量不变
        double[] q = new double[24];
        for (int k = 0; k < 8; k++) {
            q[k * 3] = k & 1;
            q[k * 3 + 1] = k >> 2;
            q[k * 3 + 2] = k >> 1 & 1;
        }
        float[] one = new float[8];
        java.util.Arrays.fill(one, 1);
        for (double squash : new double[]{0.7, -0.3}) {
        w = new World();
        w.gravity = 0;
        int[] every = new int[56];
        float[] soft = new float[28];
        java.util.Arrays.fill(soft, 0.02F);
        for (int k = 0, o = 0; k < 8; k++) for (int j = k + 1; j < 8; j++) {
            every[o++] = k;
            every[o++] = j;
        }
        s = new Soft(q, one, 1, every, soft, new int[0]);
        s.damping = 3;
        s.solid(new int[]{0, 1, 2, 3, 4, 5, 6, 7});
        for (int k = 4; k < 8; k++) s.place(k, q[k * 3], squash, q[k * 3 + 2]);
        w.add(s);
        double[] was = new double[3], is = new double[3];
        s.positions(p);
        for (int k = 0; k < 24; k++) was[k % 3] += p[k];
        double top = -1;
        for (int i = 0; i < 200; i++) {
            w.step(DT, NONE);
            s.positions(p);
            top = ((p[13] + p[16] + p[19] + p[22] - p[1] - p[4] - p[7] - p[10]) / 4);
            if (i == 199) {
                is = new double[3];
                for (int k = 0; k < 24; k++) is[k % 3] += p[k];
            }
        }
        double drift = Math.abs(is[0] - was[0]) + Math.abs(is[1] - was[1]) + Math.abs(is[2] - was[2]);
        if (squash > 0) check("压扁的果冻弹得回来，重心不动", Math.abs(top - 1) < 0.02 && drift < 0.01, String.format("%.3f 高，挪了 %.5f", top, drift));
        else check("翻过去的果冻翻得回来", Math.abs(top - 1) < 0.1, String.format("%.3f 高", top));
        }

        w = floor(20);
        Soft[] many = new Soft[8];
        for (int i = 0; i < many.length; i++) w.add(many[i] = cloth(-16 + i * 4, 3, 0, 13, 13, 0.25, 1e-5F));
        for (int i = 0; i < 30; i++) w.step(DT, NONE);
        long t = System.nanoTime();
        for (int i = 0; i < 60; i++) w.step(DT, NONE);
        System.out.println(java.util.Arrays.toString(w.nanos));
        System.out.printf("8 块 13x13 的布在动：每刻（3 步）%.2f 毫秒%n", (System.nanoTime() - t) / 60 * 3 / 1e6);
    }

    /** 一头焊死的横梁自己压弯：越往外越低，翻过来重力就往另一边弯；没焊的整片平均下来不动。 */
    static void bend() {
        int n = 12;
        int[] at = new int[n * 3];
        float[] mass = new float[n], strong = new float[n];
        boolean[] held = new boolean[n];
        for (int i = 0; i < n; i++) {
            at[i * 3] = i;
            mass[i] = 1;
            strong[i] = 6000;
        }
        held[0] = true;
        double end = 0, before = 0;
        boolean smooth = true;
        for (int pass = 0; pass < 2; pass++) {
            Stress s = new Stress(at, mass, strong, held);
            Stress.Bend b = Stress.Bend.NONE;
            for (int k = 0; k < 60; k++) {
                s.begin();
                s.solve(new double[]{6, 0.5, 0.5}, new double[]{0, pass == 0 ? 19.62 : -19.62, 0}, new double[3], new double[3]);
                b = s.bend(1);
            }
            double[] f = s.field(b);
            double last = 0;
            for (int i = 0; i < n; i++) {
                double y = f[i * 6 + 2] * (i + 0.5) - f[i * 6] * 0.5 + f[i * 6 + 4];
                if (pass == 0) smooth &= y <= last + 1e-9 && last - y < 0.3;
                last = y;
            }
            if (pass == 0) before = last;
            else end = last;
        }
        check("横梁往下弯", before < -0.02 && smooth && Math.abs(before + end) < 1e-6, String.format("外端 %.3f，反过来 %.3f", before, end));
    }

    static void friction() {
        bend();
        double worst = 0;
        StringBuilder all = new StringBuilder();
        for (int deg : new int[]{0, 20, 45, 70}) {
            World w = floor(64);
            w.terrainFriction = 0.2F;
            double d = slideFar(w, Math.toRadians(deg), 0.2F), want = 100 / (2 * 0.2 * 19.62);
            worst = Math.max(worst, Math.abs(d / want - 1));
            all.append(String.format(" %d°:%.2f", deg, d));
        }
        check("往哪个方向滑都一样远", worst < 0.02, String.format("应滑 %.2f，实际%s", 100 / (2 * 0.2 * 19.62), all));
        World w = floor(64);
        for (int x = -64; x < 64; x++) for (int z = -64; z < 64; z++) w.terrain.surface(x, -1, z, 0.03F, 0);
        double ice = slideFar(w, 0.3, 0.6F), want = 100 / (2 * Math.sqrt(0.6 * 0.03) * 19.62);
        check("冰面", Math.abs(ice / want - 1) < 0.02, String.format("滑 %.2f 应 %.2f", ice, want));
        // 每个面各算各的：底朝下是冰，翻过来是木头；船底一半冰一半木头，按压着的方块平均
        double[] far = new double[2];
        for (int i = 0; i < 2; i++) {
            World o = floor(64);
            Shape s = Shape.compound().add(0, 0, 0, 0.5, 0.25, 0.5, null, 1).skin(Skin.all(-1, -1).face(2, 0.03F)).seal();
            int b = o.add(s, 0, 0.25, 0);
            if (i == 1) o.setPose(b, 0, 0.25, 0, 0, 0, 1, 0);
            o.material(b, 0.6F, 0);
            o.setVelocity(b, 5, 0, 0, 0, 0, 0);
            Crew c = new Crew();
            for (int k = 0; k < 400; k++) o.step(DT, c);
            far[i] = p(o, b)[0];
        }
        double low = 25 / (2 * Math.sqrt(0.6 * 0.03) * 19.62), high = 25 / (2 * 0.6 * 19.62);
        check("两面不一样滑", Math.abs(far[0] / low - 1) < 0.05 && Math.abs(far[1] / high - 1) < 0.1, String.format("冰面朝下 %.2f 应 %.2f，木面朝下 %.2f 应 %.2f", far[0], low, far[1], high));
        World hull = floor(64);
        Grid g = new Grid(true);
        for (int x = 0; x < 4; x++) for (int z = 0; z < 4; z++) {
            g.set(x, 0, z, 1.0);
            g.surface(x, 0, z, 0.03F, 0);
        }
        int ship = hull.add(Shape.grid(g), 0, 0.5, 0);
        hull.setVelocity(ship, 5, 0, 0, 0, 0, 0);
        Crew crew = new Crew();
        for (int k = 0; k < 400; k++) hull.step(DT, crew);
        check("船底的冰", Math.abs(p(hull, ship)[0] / low - 1) < 0.05, String.format("滑 %.2f 应 %.2f", p(hull, ship)[0], low));
        World u = floor(8);
        for (int x = -8; x < 8; x++) for (int z = -8; z < 8; z++) u.terrain.surface(x, -1, z, 0.3F, 0.8F);
        int b = u.add(Shape.box(0.5, 0.5, 0.5, 1), 0.5, 5.5, 0.5);
        double top = 0;
        Crew c = new Crew();
        for (int i = 0; i < 100; i++) {
            u.step(DT, c);
            if (i > 45) top = Math.max(top, p(u, b)[1] - 0.5);
        }
        check("黏液块会弹", top > 2.4 && top < 3.7, String.format("从 5 格掉下弹到 %.2f（应 3.2）", top));
    }

    static void axes() {
        // 滑轨：竖直，限位 0～3，弹簧和马达
        World w = new World();
        int b = w.add(Shape.box(0.5, 0.5, 0.5, 2), 0, 0, 0);
        w.setPose(b, 0, 0, 0, 0, 0, 0, 1);
        SixAxis s = w.six(0, b, 0, 0, 0, World.along(0, 1, 0));
        Joint.Drive d = s.free(0);
        double[] v = new double[6];
        d.limited = true;
        d.lower = -3;
        d.upper = 3;
        w.impulse(b, 5, 0, 3, 0.5, 0.5, 0);
        run(w, 3);
        s.values(w, v);
        float[] r = q(w, b);
        check("滑轨到底停住", Math.abs(v[0] + 3) < 0.05 && Math.abs(p(w, b)[0]) < 0.02 && Math.abs(p(w, b)[2]) < 0.02 && Math.abs(r[3]) > 0.9999, String.format("滑到 %.3f 偏 %.4f %.4f w=%.5f", v[0], p(w, b)[0], p(w, b)[2], r[3]));
        d.motor = true;
        d.speed = 1.5F;
        d.most = 200;
        w.wake(b);
        run(w, 2);
        float up = v(w, b)[1];
        run(w, 4);
        s.values(w, v);
        check("推杆", Math.abs(up - 1.5) < 0.02 && Math.abs(v[0] - 3) < 0.05, String.format("速度 %.3f 顶到 %.3f", up, v[0]));
        d.motor = d.limited = false;
        d.spring = d.direct = true;
        d.stiffness = 40;
        d.drag = 8;
        d.target = 0;
        d.most = 1e4F;
        w.wake(b);
        run(w, 8);
        s.values(w, v);
        check("弹簧下垂 = 重量 / 刚度", Math.abs(v[0] + 2 * 19.62 / 40) < 0.02, String.format("%.3f 应 %.3f", v[0], -2 * 19.62 / 40));

        // 球头带锥形限位：摆动不超过 40°，扭转自由
        World u = new World();
        int ball = u.add(Shape.box(0.2, 1, 0.2, 1), 0, -1, 0);
        SixAxis g = u.six(0, ball, 0, 0, 0, World.along(0, -1, 0));
        g.free(3);
        for (int k = 4; k < 6; k++) {
            Joint.Drive t = g.free(k);
            t.limited = true;
            t.lower = -0.7F;
            t.upper = 0.7F;
        }
        u.impulse(ball, 6, 0, 1, 0, -1.8, 0.2);
        Crew c = new Crew();
        double wide = 0, gap = 0;
        for (int i = 0; i < 600; i++) {
            u.step(DT, c);
            g.values(u, v);
            wide = Math.max(wide, Math.max(Math.abs(v[4]), Math.abs(v[5])));
            if (Boolean.getBoolean("trace") && i < 40) System.out.printf("%d tw %.3f v %.3f w %.3f%n", i, v[3], v[4], v[5]);
            gap = Math.max(gap, Math.abs(v[0]) + Math.abs(v[1]) + Math.abs(v[2]));
        }
        check("球头带限位", wide > 0.6 && wide < 0.8 && gap < 0.05, String.format("最大摆 %.3f（限位 0.7） 脱开 %.4f", wide, gap));

        // 六个全锁 = 焊死
        World e = floor(16);
        int a1 = e.add(Shape.box(0.5, 0.5, 0.5, 1), 0, 3, 0), a2 = e.add(Shape.box(0.5, 0.5, 0.5, 1), 1, 3, 0);
        SixAxis weld = e.six(a1, a2, 0.5, 3, 0, new float[]{0, 0, 0, 1});
        e.setVelocity(a1, 3, 0, 1, 2, 5, 1);
        run(e, 6);
        weld.values(e, v);
        double off = 0;
        for (double x : v) off = Math.max(off, Math.abs(x));
        check("全锁 = 焊死", off < 0.02 && e.asleep(a1), String.format("错开 %.4f 睡着 %b", off, e.asleep(a1)));
    }

    static void ropes() {
        World w = new World();
        int b = w.add(Shape.box(0.3, 0.3, 0.3, 5), 4, 0, 0);
        Rope r = w.rope(0, b, 0, 0, 0, 4, 0, 0);
        r.length.limited = true;
        r.length.lower = 0;
        r.length.upper = 4;
        Crew c = new Crew();
        double most = 0;
        for (int i = 0; i < 600; i++) {
            w.step(DT, c);
            most = Math.max(most, r.length(w));
        }
        check("绳子拉不长", most < 4.05 && most > 3.95, String.format("最长 %.3f", most));
        r.length.limited = false;
        r.length.motor = true;
        r.length.speed = -1;
        r.length.most = 1000;
        float before = r.length(w);
        run(w, 2);
        check("绞盘收绳", Math.abs(before - 2 - r.length(w)) < 0.1, String.format("%.3f → %.3f", before, r.length(w)));

        // 齿轮 2:1，主动轮有马达；再带一根齿条
        World g = new World();
        int a = g.add(Shape.box(0.5, 0.5, 0.1, 1), 0, 0, 0), d = g.add(Shape.box(1, 1, 0.1, 4), 1.6, 0, 0), k = g.add(Shape.box(2, 0.1, 0.1, 1), 0, -3, 0);
        Hinge ha = g.hinge(0, a, 0, 0, 0, 0, 0, 1), hd = g.hinge(0, d, 1.6, 0, 0, 0, 0, 1);
        g.six(0, k, 0, -3, 0, World.along(1, 0, 0)).free(0);
        g.gear(a, d, false, 0, 0, 1, 1, false, 0, 0, 1, 2);
        g.gear(a, k, false, 0, 0, 1, 0.5, true, 1, 0, 0, -1);
        ha.turn.motor = true;
        ha.turn.speed = 4;
        ha.turn.most = 50;
        g.wake(a);
        run(g, 3);
        check("齿轮和齿条", Math.abs(v(g, a)[5] - 4) < 0.05 && Math.abs(v(g, d)[5] + 2) < 0.05 && Math.abs(v(g, k)[0] - 2) < 0.05,
                String.format("主动 %.3f 从动 %.3f 齿条 %.3f", v(g, a)[5], v(g, d)[5], v(g, k)[0]));
    }

    // ---- 8：车 ----

    static final class Car {
        final World w;
        final int body;
        final Wheel[] wheels = new Wheel[4];

        Car(World w, double x, double y, double z) {
            this.w = w;
            body = w.add(Shape.compound().add(0, 0, 0, 0.9, 0.25, 2, null, 5).add(0, 0.6, -0.2, 0.75, 0.35, 1, null, 1).seal(), x, y, z);
            for (int i = 0; i < 4; i++) {
                Wheel k = wheels[i] = w.wheel(body, x + (i % 2 == 0 ? 0.8 : -0.8), y - 0.6, z + (i < 2 ? 1.35 : -1.35), 0, 1, 0, 1, 0, 0);
                k.radius = 0.4F;
                k.travel = 0.3F;
                k.stiffness = 220;
                k.damping = 24;
                k.inertia = 0.03F;
                k.grip = 1;
                k.curve = new float[]{1, 1, 0.9F, 0.8F, 0.75F, 0.7F, 0.7F, 0.7F, 0.7F};
                w.resize(k);
            }
        }

        void drive(float torque, float brake, float hand, float steer) {
            for (int i = 0; i < 4; i++) {
                wheels[i].speed = 100;
                wheels[i].torque = i < 2 ? 0 : torque;
                wheels[i].brake = Math.max(brake, i < 2 ? 0 : hand);
                wheels[i].steer = i < 2 ? steer : 0;
            }
            w.wake(body);
        }

        double heading() {
            float[] r = q(w, body);
            return Math.atan2(2 * (r[0] * r[2] + r[3] * r[1]), 1 - 2 * (r[0] * r[0] + r[1] * r[1]));
        }

        double speed() {
            return Math.hypot(v(w, body)[0], v(w, body)[2]);
        }
    }

    static World road(int r) {
        World w = floor(r);
        return w;
    }

    static void car() {
        World w = road(200);
        Car c = new Car(w, 0, 1.5, -100);
        run(w, 4);
        double y = p(w, c.body)[1], load = 0;
        for (Wheel k : c.wheels) load += k.load();
        check("四个轮子撑住、会睡", w.asleep(c.body) && Math.abs(p(w, c.body)[0]) < 0.01 && Math.abs(load - 6 * 19.62) < 2, String.format("高 %.3f 睡着 %b 合计 %.1f 应 %.1f 压缩 %.3f", y, w.asleep(c.body), load, 6 * 19.62, c.wheels[0].compression()));
        double x0 = p(w, c.body)[2];
        c.drive(12, 0, 0, 0);
        run(w, 2);
        double fast = c.speed(), want = 2 * 2 * 12 / 0.4 / 6.75;
        check("起步", Math.abs(fast / want - 1) < 0.1 && Math.abs(p(w, c.body)[0]) < 0.05 && c.wheels[2].slip() < 0.1, String.format("2 秒到 %.2f 应约 %.2f 跑偏 %.4f 打滑 %.3f", fast, want, p(w, c.body)[0], c.wheels[2].slip()));
        double from = p(w, c.body)[2];
        c.drive(0, 200, 0, 0);
        run(w, 4);
        double stop = p(w, c.body)[2] - from, best = fast * fast / (2 * 19.62), slide = best / 0.7;
        check("刹车", c.speed() < 0.02 && stop > best * 0.9 && stop < slide * 1.1, String.format("%.2f 格/秒刹停走 %.2f（抓地满 %.2f，全滑 %.2f）", fast, stop, best, slide));

        // 稳定转弯半径 = 轴距 / tan(转角)
        Car t = new Car(road(200), 0, 1.2, 0);
        run(t.w, 1);
        for (int i = 0; i < 600; i++) {
            t.drive((float) Math.max(0, 6 - t.speed()) * 5, 0, 0, 0.2F);
            t.w.step(DT, new Crew());
        }
        double turn = v(t.w, t.body)[4], radius = t.speed() / Math.abs(turn), ideal = 2.7 / Math.tan(0.2);
        check("转弯", turn > 0 && radius > ideal * 0.9 && radius < ideal * 1.35, String.format("半径 %.2f，低速理论 %.2f", radius, ideal));

        // 高速打方向拉手刹：车头转过去，人还往前滑
        Car d = new Car(road(200), 0, 1.2, -150);
        run(d.w, 1);
        d.w.setVelocity(d.body, 0, 0, 22, 0, 0, 0);
        for (Wheel k : d.wheels) k.speed = 55;
        run(d.w, 0.3);
        double side = 0, tilt = 1;
        for (int i = 0; i < 90; i++) {
            d.drive(0, 0, i < 50 ? 100 : 0, 0.35F);
            d.w.step(DT, new Crew());
            float[] v = v(d.w, d.body);
            double drift = d.heading() - Math.atan2(v[0], v[2]);
            side = Math.max(side, Math.toDegrees(drift));
            float[] r = q(d.w, d.body);
            tilt = Math.min(tilt, 1 - 2 * (r[0] * r[0] + r[2] * r[2]));
        }
        check("手刹甩尾", side > 25 && tilt > 0.9, String.format("最大漂移角 %.0f° 车身最斜 %.2f", side, tilt));

        // 冰上同样的油门打滑
        World ice = road(200);
        for (int x = -4; x < 4; x++) for (int z = -120; z < 60; z++) ice.terrain.surface(x, -1, z, 0.03F, 0);
        Car s = new Car(ice, 0, 1.2, -100);
        run(ice, 1);
        s.drive(12, 0, 0, 0);
        run(ice, 1);
        check("冰上打滑", s.speed() < 1.5 && s.wheels[2].slip() > 0.8, String.format("1 秒到 %.2f 打滑 %.2f", s.speed(), s.wheels[2].slip()));

        // 翻过来、从高处掉、开上半砖、压过箱子，不炸
        World m = road(64);
        Car f = new Car(m, 0, 12, 0);
        m.setPose(f.body, 0, 12, 0, 0.3F, 0.2F, 0.4F, 0.8F);
        Shape slab = Shape.box(0.5, 0.25, 0.5, 1);
        for (int x = -3; x < 3; x++) for (int z = 10; z < 13; z++) m.addStatic(slab, x + 0.5, 0.25, z + 0.5);
        run(m, 5);
        double after = p(m, f.body)[1];
        Car o = new Car(m, 0, 1.2, -20);
        for (int i = 0; i < 4; i++) m.add(Shape.box(0.3, 0.15, 0.3, 0.3), -0.9 + i * 0.6, 0.15, -10);
        run(m, 0.5);
        double high = 0, topSpeed = 0;
        for (int i = 0; i < 360; i++) {
            o.drive(o.speed() < 8 ? 10 : 0, 0, 0, 0);
            m.step(DT, new Crew());
            if (p(m, o.body)[2] > 10.5 && p(m, o.body)[2] < 12) high = Math.max(high, p(m, o.body)[1]);
            topSpeed = Math.max(topSpeed, c(m, o.body));
        }
        check("摔下来、上半砖、压箱子", after > 0.2 && after < 1.5 && high > y + 0.3 && topSpeed < 14 && p(m, o.body)[2] > 14, String.format("摔完高 %.2f 半砖上 %.2f（平地 %.2f） 最快 %.2f 到了 %.1f", after, high, y, topSpeed, p(m, o.body)[2]));

        World crowd = road(200);
        for (int i = 0; i < 100; i++) {
            Car k = new Car(crowd, i % 10 * 6 - 30, 1.2, i / 10 * 8 - 100);
            k.drive(8, 0, 0, 0.05F);
        }
        Crew crew = new Crew();
        run(crowd, 1);
        long t0 = System.nanoTime();
        for (int i = 0; i < 180; i++) crowd.step(DT, crew);
        System.out.printf("一百辆车同时开，单线程每刻 %.2f 毫秒%n", (System.nanoTime() - t0) / 60e6);
    }

    static double c(World w, int i) {
        float[] v = v(w, i);
        return Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
    }

    // ---- 10 球、胶囊、凸包 ----

    static Form ball(double r) { return new Form(new double[3], r); }
    static Form capsule(double r, double h) { return new Form(new double[]{0, -h, 0, 0, h, 0}, r); }
    static Form cylinder(double r, double h) {
        double[] p = new double[16 * 6];
        for (int i = 0; i < 16; i++) for (int s = 0; s < 2; s++) {
            int o = (i * 2 + s) * 3;
            p[o] = Math.cos(i * Math.PI / 8) * r; p[o + 1] = s == 0 ? -h : h; p[o + 2] = Math.sin(i * Math.PI / 8) * r;
        }
        return new Form(p, 0);
    }
    static Form cube(double h) {
        double[] p = new double[24];
        for (int i = 0; i < 8; i++) for (int k = 0; k < 3; k++) p[i * 3 + k] = (i >> k & 1) != 0 ? h : -h;
        return new Form(p, 0);
    }
    static Form gem(double r) {
        return new Form(new double[]{r, 0, 0, -r, 0, 0, 0, r, 0, 0, -r, 0, 0, 0, r, 0, 0, -r}, 0);
    }
    static Shape solid(Form f, double m) { return Shape.compound().add(0, 0, 0, f, null, m).seal(); }

    static boolean step(World w, Crew c, double seconds) {
        for (int i = 0; i < seconds * 60; i++) w.step(DT, c);
        return w.awakeCount() == 0;
    }

    static void solids() {
        Crew one = new Crew();
        Form q = cube(0.5), cyl = cylinder(0.5, 1);
        Shape a = solid(q, 3), b = Shape.box(0.5, 0.5, 0.5, 3), d = solid(cyl, 1);
        double off = 0;
        for (int i = 0; i < 6; i++) off = Math.max(off, Math.abs(a.inertia[i] - b.inertia[i]));
        check("hull inertia = box", off < 1e-9 && q.faceCount() == 6 && q.directions().length == 9 && Math.abs(q.volume - 1) < 1e-9, "" + off);
        check("cylinder", cyl.faceCount() == 18 && Math.abs(d.inertia[1] - 0.125) < 0.005, cyl.faceCount() + " faces, " + d.inertia[1]);

        World w = floor(40);
        int s = w.add(solid(ball(0.5), 1), 0.3, 3, 0.2), c = w.add(solid(capsule(0.3, 0.5), 1), 5, 3, 0), y = w.add(d, -5, 3, 0), h = w.add(a, 0, 3, 5), g = w.add(solid(gem(0.5), 1), 0, 3, -5);
        w.setPose(c, 5, 3, 0, 0, 0, (float) Math.sin(0.6), (float) Math.cos(0.6));
        w.setPose(g, 0, 3, -5, 0.2F, 0.1F, 0.05F, 0.97F);
        boolean asleep = step(w, one, 12);
        check("all come to rest", asleep, w.awakeCount() + " awake");
        check("ball", Math.abs(p(w, s)[1] - 0.5) < 0.02, "" + p(w, s)[1]);
        check("capsule lies down", Math.abs(p(w, c)[1] - 0.3) < 0.02, "" + p(w, c)[1]);
        check("cylinder stands", Math.abs(p(w, y)[1] - 1) < 0.02, "" + p(w, y)[1]);
        check("hull cube", Math.abs(p(w, h)[1] - 0.5) < 0.02, "" + p(w, h)[1]);
        check("gem lies on a face", Math.abs(p(w, g)[1] - 0.5 / Math.sqrt(3)) < 0.02, "" + p(w, g)[1]);

        // 地板缺几格，合并出来的大盒子有很多缝：滚过去不能颠
        w = new World();
        for (int x = -10; x < 60; x++) for (int z = -6; z < 6; z++) if (Math.abs(z) < 3 || (x * 7 + z * 3) % 5 != 0) w.terrain.set(x, -1, z, true);
        int[] roll = {w.add(solid(ball(0.5), 1), 0, 0.5, 0.1), w.add(solid(ball(0.2), 1), 0, 0.2, 1.7), w.add(solid(capsule(0.3, 0.5), 1), 0, 0.3, -1.4)};
        w.setPose(roll[2], 0, 0.3, -1.4, (float) Math.sin(Math.PI / 4), 0, 0, (float) Math.cos(Math.PI / 4));
        for (int i : roll) w.setVelocity(i, 8, 0, 0, 0, 0, 0);
        double high = 0, start = p(w, roll[0])[0];
        for (int i = 0; i < 240; i++) {
            w.step(DT, one);
            high = Math.max(high, Math.max(p(w, roll[0])[1] - 0.5, Math.max(p(w, roll[1])[1] - 0.2, p(w, roll[2])[1] - 0.3)));
        }
        float[] v = v(w, roll[0]);
        check("rolls over seams", high < 0.01 && Math.abs(v[0] + v[5] * 0.5) < 0.1 && p(w, roll[0])[0] > 12, String.format("bump %.4f, v %.2f, w %.2f, x %.1f", high, v[0], v[5], p(w, roll[0])[0]));
        check("rolling dies out", step(w, one, 40), w.awakeCount() + " awake");

        // 快球、快凸包打薄墙
        w = floor(4);
        for (int k = 0; k < 12; k++) for (int z = -6; z < 6; z++) w.terrain.set(20, k, z, true);
        int f1 = w.add(solid(ball(0.15), 1), 0, 5.5, 0), f2 = w.add(solid(gem(0.2), 1), 0, 7.5, 2), f3 = w.add(solid(capsule(0.1, 0.3), 1), 0, 3.5, -2);
        for (int i : new int[]{f1, f2, f3}) w.setVelocity(i, 300, 0, 0, 3, 5, 7);
        step(w, one, 0.5);
        check("no tunnelling", p(w, f1)[0] < 20 && p(w, f2)[0] < 20 && p(w, f3)[0] < 20, p(w, f1)[0] + " " + p(w, f2)[0] + " " + p(w, f3)[0]);

        // 摞起来
        w = floor(6);
        int top = 0;
        for (int i = 0; i < 6; i++) top = w.add(solid(cylinder(0.5, 0.5), 1), 0, 0.5 + i, 0);
        int boxTop = 0;
        for (int i = 0; i < 6; i++) boxTop = w.add(i % 2 == 0 ? solid(cube(0.5), 1) : Shape.box(0.5, 0.5, 0.5, 1), 3, 0.5 + i, 0);
        asleep = step(w, one, 8);
        check("stacks stand", asleep && Math.abs(p(w, top)[1] - 5.5) < 0.05 && Math.abs(p(w, boxTop)[1] - 5.5) < 0.05 && Math.hypot(p(w, top)[0], p(w, top)[2]) < 0.05, p(w, top)[1] + " " + p(w, boxTop)[1]);

        // 射线
        double[] n = new double[3];
        check("rays", Math.abs(ball(1).ray(-3, 0, 0, 1, 0, 0, 9, n) - 2) < 1e-9 && Math.abs(capsule(0.5, 1).ray(-3, 0.7, 0, 1, 0, 0, 9, n) - 2.5) < 1e-9
                && Math.abs(cube(1).ray(0.3, 5, 0, 0, -1, 0, 9, n) - 4) < 1e-6 && n[1] == 1 && cube(1).ray(3, 5, 0, 0, -1, 0, 9, n) < 0, "");
    }

    static World jumble(int n) {
        World w = new World();
        for (int x = -7; x < 7; x++) for (int z = -7; z < 7; z++) for (int y = -1; y < 30; y++) if (y < 0 || x == -7 || x == 6 || z == -7 || z == 6) w.terrain.set(x, y, z, true);
        Shape[] s = {solid(ball(0.45), 1), solid(capsule(0.25, 0.4), 1), solid(cylinder(0.4, 0.4), 1), solid(gem(0.6), 1), Shape.box(0.4, 0.4, 0.4, 1)};
        for (int i = 0; i < n; i++) {
            int b = w.add(s[i % s.length], i % 9 * 1.2 - 5.2, 1 + i / 81 * 1.2, i / 9 % 9 * 1.2 - 5.2);
            float a = i * 0.7F;
            w.setPose(b, p(w, b)[0], p(w, b)[1], p(w, b)[2], (float) Math.sin(a) * 0.6F, 0, (float) Math.sin(a) * 0.8F, (float) Math.cos(a));
        }
        return w;
    }

    static void solidPile() {
        World a = jumble(400), b = jumble(400);
        Crew one = new Crew();
        long t = System.nanoTime();
        for (int i = 0; i < 600; i++) a.step(DT, one);
        double ms = (System.nanoTime() - t) / 6e8;
        try (Stepper many = team(4)) {
            for (int i = 0; i < 600; i++) many.step(b);
        }
        boolean same = true, in = true;
        long hash = 0;
        for (int i = 1; i <= 400; i++) {
            double[] x = p(a, i), y = p(b, i);
            same &= java.util.Arrays.equals(x, y);
            in &= x[1] > 0.2 && Math.abs(x[0]) < 6 && Math.abs(x[2]) < 6.2;
            hash = hash * 31 + java.util.Arrays.hashCode(x);
        }
        check("jumble stays in the box", in, "");
        check("threads agree", same, String.format("hash %x, %.2f ms/step on one thread", hash, ms));
        step(a, one, 20);
        check("jumble sleeps", a.awakeCount() < 20, a.awakeCount() + " awake");
    }

    static void groups() {
        World w = floor(5);
        Crew one = new Crew();
        Shape s = Shape.box(0.5, 0.5, 0.5, 1);
        int low = w.add(s, 0, 0.5, 0), high = w.add(s, 0, 3, 0), gone = w.add(s, 3, 3, 0);
        w.filter(high, 4, 8);
        w.filter(low, 8, 0);
        w.filter(gone, 0, World.TERRAIN);
        step(w, one, 2);
        check("ignored pair overlaps", Math.abs(p(w, high)[1] - 0.5) < 0.02, "" + p(w, high)[1]);
        check("ignores the world", p(w, gone)[1] < -10, "" + p(w, gone)[1]);
        w.filter(high, 4, 0);
        step(w, one, 2);
        check("pushed apart once they collide again", p(w, high)[1] - p(w, low)[1] > 0.9 || Math.hypot(p(w, high)[0] - p(w, low)[0], p(w, high)[2] - p(w, low)[2]) > 0.9, "");
    }

    /** 弹簧曲线：和直的一样、越压越硬、翻过死点、非常硬也不炸。 */
    static void curves() {
        Crew one = new Crew();
        double[][] want = new double[2][];
        for (int k = 0; k < 2; k++) {
            World w = new World();
            int b = w.add(Shape.box(0.5, 0.5, 0.5, 2), 0, 0, 0);
            var j = w.six(0, b, 0, 0, 0, new float[]{0, 0, 0, 1});
            var d = j.free(1);
            d.spring = true;
            d.most = 1e9F;
            d.drag = 1;
            if (k == 0) {
                d.direct = true;
                d.stiffness = 100;
            } else {
                d.from = -2;
                d.to = 2;
                d.curve = new float[65];
                for (int i = 0; i <= 64; i++) d.curve[i] = -100 * (-2 + i / 16F);
            }
            want[k] = new double[60];
            for (int i = 0; i < 60; i++) {
                w.step(DT, one);
                want[k][i] = p(w, b)[1];
            }
        }
        double off = 0;
        for (int i = 0; i < 60; i++) off = Math.max(off, Math.abs(want[0][i] - want[1][i]));
        check("straight curve = spring", off < 1e-3, "" + off);

        World w = new World();
        int b = w.add(Shape.box(0.5, 0.5, 0.5, 1), 0, 0, 0);
        var j = w.six(0, b, 0, 0, 0, new float[]{0, 0, 0, 1});
        var d = j.free(1);
        d.spring = true;
        d.most = 1e9F;
        d.drag = 2;
        d.from = -1;
        d.to = 1;
        d.curve = new float[65];
        for (int i = 0; i <= 64; i++) {
            double x = -1 + i / 32.0;
            d.curve[i] = (float) (-1e5 * x * x * x);
        }
        double before = 0;
        for (int i = 0; i < 600; i++) {
            before = p(w, b)[1];
            w.step(DT, one);
        }
        check("hardening spring settles", Math.abs(p(w, b)[1] + Math.cbrt(w.gravity / -1e5)) < 0.004 && Math.abs(before - p(w, b)[1]) < 1e-4, p(w, b)[1] + "");

        // 双稳态：推一下过了死点就停在另一边
        w = new World();
        b = w.add(Shape.box(0.05, 0.3, 0.05, 0.2), 0, 0.3, 0);
        var h = w.hinge(0, b, 0, 0, 0, 1, 0, 0);
        h.turn.limited = h.turn.spring = true;
        h.turn.lower = -0.6F;
        h.turn.upper = 0.6F;
        h.turn.most = 1e9F;
        h.turn.drag = 0.05F;
        h.turn.from = -0.6F;
        h.turn.to = 0.6F;
        h.turn.curve = new float[65];
        for (int i = 0; i <= 64; i++) h.turn.curve[i] = (float) (2 * Math.tanh((i - 32) / 4.0));
        w.setVelocity(b, 0, 0, 0, 1, 0, 0);
        step(w, one, 2);
        float first = h.angle(w);
        w.impulse(b, 0, 0, -0.05, 0, 0.6, 0.3);
        step(w, one, 1);
        float small = h.angle(w);
        w.impulse(b, 0, 0, -1, 0, 0.6, 0.3);
        step(w, one, 2);
        check("bistable lever flips", first > 0.55 && small > 0.55 && h.angle(w) < -0.55, first + " " + small + " " + h.angle(w));
    }
}

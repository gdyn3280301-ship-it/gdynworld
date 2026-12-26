package com.gaodynasty.gdynworld.internal.physics.solver;

import jdk.incubator.vector.FloatVector;
import jdk.incubator.vector.VectorOperators;
import jdk.incubator.vector.VectorSpecies;

/**
 * {@link Kernel} 的 SIMD 版，一次算 8 组。要 {@code --add-modules jdk.incubator.vector}，没有就不加载这个类。
 * 每一步运算的顺序和普通版一致，不用乘加合并，所以两版结果逐位相同（改一边必须同时改另一边）。
 */
final class WideKernel extends Kernel {
    private static final VectorSpecies<Float> S = FloatVector.SPECIES_256;
    private static final FloatVector ZERO = FloatVector.zero(S), ONE = FloatVector.broadcast(S, 1F), MOST = FloatVector.broadcast(S, -PUSH);
    private static final int LIM = 24 * W, DN = 25 * W, BI = 26 * W, DT = 29 * W;
    /** 依次是 RATE、MS、IS 的松弛值。 */
    private static final float[] RELAX = new float[3 * W];

    static {
        java.util.Arrays.fill(RELAX, W, 2 * W, 1F);
    }

    private final ThreadLocal<float[]> scratch = ThreadLocal.withInitial(() -> new float[W * 31]);

    private volatile boolean ready;

    /** 在后台拿假数据跑几万块（约 0.4 秒），让 JIT 编译好。接触少的时候光靠真数据老是热不起来。 */
    WideKernel() {
        Thread t = new Thread(() -> {
            float[] from = new float[SIZE], c = new float[SIZE], vel = new float[17 * 8], dlt = new float[17 * 8];
            int[] body = new int[16];
            for (int i = 0; i < 16; i++) body[i] = i;
            for (int i = 0; i < SIZE; i++) from[i] = (i * 7 % 11 - 5) * 0.01F;
            for (int i = 0; i < 60000; i++) {
                System.arraycopy(from, 0, c, 0, SIZE);
                java.util.Arrays.fill(vel, 0.01F);
                solve(c, body, 0, vel, dlt, 240, (i & 1) == 0);
            }
            ready = true;
        }, "Lordera physics warm-up");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    @Override
    boolean wide() {
        return true;
    }

    @Override
    boolean ready() {
        return ready;
    }

    private static FloatVector g(float[] a, int i) {
        return FloatVector.fromArray(S, a, i);
    }

    private static void gather(float[] src, int[] body, int at, float[] t, int o) {
        for (int l = 0; l < W; l++) {
            int b = body[at + l] * 8;
            t[o + l] = src[b];
            t[o + W + l] = src[b + 1];
            t[o + 2 * W + l] = src[b + 2];
            t[o + 3 * W + l] = src[b + 3];
            t[o + 4 * W + l] = src[b + 4];
            t[o + 5 * W + l] = src[b + 5];
        }
    }

    private static void scatter(float[] dst, int[] body, int at, float[] t, int o) {
        for (int l = 0; l < W; l++) {
            int b = body[at + l] * 8;
            if (b == 0) continue;
            dst[b] = t[o + l];
            dst[b + 1] = t[o + W + l];
            dst[b + 2] = t[o + 2 * W + l];
            dst[b + 3] = t[o + 3 * W + l];
            dst[b + 4] = t[o + 4 * W + l];
            dst[b + 5] = t[o + 5 * W + l];
        }
    }

    @Override
    void solve(float[] c, int[] body, int block, float[] vel, float[] dlt, float invH, boolean bias) {
        int o = block * SIZE;
        float[] t = scratch.get();
        gather(vel, body, block * 16, t, 0);
        gather(vel, body, block * 16 + 8, t, 6 * W);
        gather(dlt, body, block * 16, t, 12 * W);
        gather(dlt, body, block * 16 + 8, t, 18 * W);
        begin(c, o, t);
        twist(c, o, t);
        want(c, o, t);
        circle(c, o, t);
        push(c, o, t, F, T1, DT);
        push(c, o, t, F + FS, T2, DT + W);
        for (int k = 0; k < 4; k++) {
            gap(c, o, t, invH, bias, k);
            normal(c, o, t, k);
            push(c, o, t, P + k * PS, N, DT);
        }
        scatter(vel, body, block * 16, t, 0);
        scatter(vel, body, block * 16 + 8, t, 6 * W);
    }

    // 拆成几个方法、中间量放进 t：一个方法里向量运算太多（约五十次加读写），JIT 会放弃内联剩下的，每次运算都分配对象。
    // 也不能拆得太碎：字节码不到 325 的会被并进 solve，合起来又超。改完跑 test/physics-bench/native 看「分配」是不是接近 0

    /** 从这一步起点到现在两个质心沿法线多分开了多少（DN），扭转摩擦的上限（DT）。 */
    private static void begin(float[] c, int o, float[] t) {
        FloatVector nx = g(c, o), ny = g(c, o + W), nz = g(c, o + 2 * W), mu = g(c, o + MU * W);
        g(t, 18 * W).sub(g(t, 12 * W)).mul(nx).add(g(t, 19 * W).sub(g(t, 13 * W)).mul(ny)).add(g(t, 20 * W).sub(g(t, 14 * W)).mul(nz)).intoArray(t, DN);
        FloatVector j0 = g(c, o + (P + JN) * W), j1 = g(c, o + (P + PS + JN) * W), j2 = g(c, o + (P + 2 * PS + JN) * W), j3 = g(c, o + (P + 3 * PS + JN) * W);
        FloatVector arm = ZERO.add(j0.mul(g(c, o + ARM * W))).add(j1.mul(g(c, o + (ARM + 1) * W))).add(j2.mul(g(c, o + (ARM + 2) * W))).add(j3.mul(g(c, o + (ARM + 3) * W)));
        mu.mul(arm).intoArray(t, DT);
    }

    /** 扭转摩擦。 */
    private static void twist(float[] c, int o, float[] t) {
        FloatVector wax = g(t, 3 * W), way = g(t, 4 * W), waz = g(t, 5 * W), wbx = g(t, 9 * W), wby = g(t, 10 * W), wbz = g(t, 11 * W);
        FloatVector twist = g(t, DT), nx = g(c, o), ny = g(c, o + W), nz = g(c, o + 2 * W);
        FloatVector cd = wbx.sub(wax).mul(nx).add(wby.sub(way).mul(ny)).add(wbz.sub(waz).mul(nz));
        FloatVector old = g(c, o + JW * W), j = old.sub(g(c, o + EMW * W).mul(cd)).min(twist).max(twist.neg()), d = j.sub(old);
        j.intoArray(c, o + JW * W);
        wax = wax.sub(d.mul(g(c, o + TW * W)));
        way = way.sub(d.mul(g(c, o + (TW + 1) * W)));
        waz = waz.sub(d.mul(g(c, o + (TW + 2) * W)));
        wbx = wbx.add(d.mul(g(c, o + (TW + 3) * W)));
        wby = wby.add(d.mul(g(c, o + (TW + 4) * W)));
        wbz = wbz.add(d.mul(g(c, o + (TW + 5) * W)));
        wax.intoArray(t, 3 * W);
        way.intoArray(t, 4 * W);
        waz.intoArray(t, 5 * W);
        wbx.intoArray(t, 9 * W);
        wby.intoArray(t, 10 * W);
        wbz.intoArray(t, 11 * W);
    }

    /** 两个切向合起来的上限（LIM），第一个切向不设上限时的冲量（DT）。 */
    private static void want(float[] c, int o, float[] t) {
        FloatVector total = ZERO.add(g(c, o + (P + JN) * W)).add(g(c, o + (P + PS + JN) * W)).add(g(c, o + (P + 2 * PS + JN) * W)).add(g(c, o + (P + 3 * PS + JN) * W));
        g(c, o + MU * W).mul(total).intoArray(t, LIM);
        int q = o + F * W, r = o + T1 * W;
        FloatVector cd = g(t, 6 * W).sub(g(t, 0)).mul(g(c, r)).add(g(t, 7 * W).sub(g(t, W)).mul(g(c, r + W))).add(g(t, 8 * W).sub(g(t, 2 * W)).mul(g(c, r + 2 * W)))
                .add(g(t, 9 * W).mul(g(c, q + 3 * W)).add(g(t, 10 * W).mul(g(c, q + 4 * W))).add(g(t, 11 * W).mul(g(c, q + 5 * W))))
                .sub(g(t, 3 * W).mul(g(c, q)).add(g(t, 4 * W).mul(g(c, q + W))).add(g(t, 5 * W).mul(g(c, q + 2 * W))));
        g(c, q + JT * W).sub(g(c, q + EMT * W).mul(cd)).intoArray(t, DT);
    }

    /** 第二个切向的，再把两个合起来压到上限以内，DT 换成各自要补的冲量。 */
    private static void circle(float[] c, int o, float[] t) {
        int p = o + (F + JT) * W, q = o + (F + FS) * W, r = o + T2 * W;
        FloatVector cd = g(t, 6 * W).sub(g(t, 0)).mul(g(c, r)).add(g(t, 7 * W).sub(g(t, W)).mul(g(c, r + W))).add(g(t, 8 * W).sub(g(t, 2 * W)).mul(g(c, r + 2 * W)))
                .add(g(t, 9 * W).mul(g(c, q + 3 * W)).add(g(t, 10 * W).mul(g(c, q + 4 * W))).add(g(t, 11 * W).mul(g(c, q + 5 * W))))
                .sub(g(t, 3 * W).mul(g(c, q)).add(g(t, 4 * W).mul(g(c, q + W))).add(g(t, 5 * W).mul(g(c, q + 2 * W))));
        FloatVector o1 = g(c, p), o2 = g(c, q + JT * W), lim = g(t, LIM), j1 = g(t, DT), j2 = o2.sub(g(c, q + EMT * W).mul(cd)), len = j1.mul(j1).add(j2.mul(j2));
        FloatVector cut = ONE.blend(lim.div(len.sqrt()), len.compare(VectorOperators.GT, lim.mul(lim)));
        j1 = j1.mul(cut);
        j2 = j2.mul(cut);
        j1.sub(o1).intoArray(t, DT);
        j2.sub(o2).intoArray(t, DT + W);
        j1.intoArray(c, p);
        j2.intoArray(c, q + JT * W);
    }

    /** 沿方向 n（第几个字段）给两个物体一份冲量，力臂在 q 后面，多大在 t 的 at。 */
    private static void push(float[] c, int o, float[] t, int q, int n, int at) {
        FloatVector vax = g(t, 0), vay = g(t, W), vaz = g(t, 2 * W), wax = g(t, 3 * W), way = g(t, 4 * W), waz = g(t, 5 * W);
        FloatVector vbx = g(t, 6 * W), vby = g(t, 7 * W), vbz = g(t, 8 * W), wbx = g(t, 9 * W), wby = g(t, 10 * W), wbz = g(t, 11 * W);
        FloatVector ma = g(c, o + MA * W), mb = g(c, o + MB * W), d = g(t, at);
        int r = o + n * W;
        q = o + q * W;
        FloatVector x = g(c, r), y = g(c, r + W), z = g(c, r + 2 * W);
        FloatVector da = d.mul(ma), db = d.mul(mb);
        vax = vax.sub(da.mul(x));
        vay = vay.sub(da.mul(y));
        vaz = vaz.sub(da.mul(z));
        vbx = vbx.add(db.mul(x));
        vby = vby.add(db.mul(y));
        vbz = vbz.add(db.mul(z));
        wax = wax.sub(d.mul(g(c, q + 6 * W)));
        way = way.sub(d.mul(g(c, q + 7 * W)));
        waz = waz.sub(d.mul(g(c, q + 8 * W)));
        wbx = wbx.add(d.mul(g(c, q + 9 * W)));
        wby = wby.add(d.mul(g(c, q + 10 * W)));
        wbz = wbz.add(d.mul(g(c, q + 11 * W)));
        vax.intoArray(t, 0);
        vay.intoArray(t, W);
        vaz.intoArray(t, 2 * W);
        wax.intoArray(t, 3 * W);
        way.intoArray(t, 4 * W);
        waz.intoArray(t, 5 * W);
        vbx.intoArray(t, 6 * W);
        vby.intoArray(t, 7 * W);
        vbz.intoArray(t, 8 * W);
        wbx.intoArray(t, 9 * W);
        wby.intoArray(t, 10 * W);
        wbz.intoArray(t, 11 * W);
    }

    /** 第 k 个点现在的间距，换成要修正的速度和软化系数（放在 BI）。 */
    private static void gap(float[] c, int o, float[] t, float invH, boolean bias, int k) {
        FloatVector dn = g(t, DN);
        FloatVector qax = g(t, 15 * W), qay = g(t, 16 * W), qaz = g(t, 17 * W), qbx = g(t, 21 * W), qby = g(t, 22 * W), qbz = g(t, 23 * W);
        // 松弛那一遍换成「不修正、不软化」的常数。不能用分支选向量：JIT 会把向量装进对象，慢好几倍
        float[] soft = bias ? c : RELAX;
        int so = bias ? o + RATE * W : 0;
        FloatVector rate = g(soft, so), ms = g(soft, so + W), is = g(soft, so + 2 * W), ih = FloatVector.broadcast(S, invH);
        int q = o + (P + k * PS) * W;
        FloatVector x1 = g(c, q), y1 = g(c, q + W), z1 = g(c, q + 2 * W), x2 = g(c, q + 3 * W), y2 = g(c, q + 4 * W), z2 = g(c, q + 5 * W);
        FloatVector s = g(c, q + S0 * W).add(dn).add(qbx.mul(x2).add(qby.mul(y2)).add(qbz.mul(z2))).sub(qax.mul(x1).add(qay.mul(y1)).add(qaz.mul(z1)));
        var open = s.compare(VectorOperators.GT, 0F);
        rate.mul(s).max(MOST).blend(s.mul(ih), open).intoArray(t, BI);
        ms.blend(ONE, open).intoArray(t, BI + W);
        is.blend(ZERO, open).intoArray(t, BI + 2 * W);
    }

    /** 第 k 个点这一遍要补多少冲量，放在 DT。 */
    private static void normal(float[] c, int o, float[] t, int k) {
        FloatVector vax = g(t, 0), vay = g(t, W), vaz = g(t, 2 * W), wax = g(t, 3 * W), way = g(t, 4 * W), waz = g(t, 5 * W);
        FloatVector vbx = g(t, 6 * W), vby = g(t, 7 * W), vbz = g(t, 8 * W), wbx = g(t, 9 * W), wby = g(t, 10 * W), wbz = g(t, 11 * W);
        FloatVector nx = g(c, o), ny = g(c, o + W), nz = g(c, o + 2 * W);
        int q = o + (P + k * PS) * W;
        FloatVector x1 = g(c, q), y1 = g(c, q + W), z1 = g(c, q + 2 * W), x2 = g(c, q + 3 * W), y2 = g(c, q + 4 * W), z2 = g(c, q + 5 * W);
        FloatVector bi = g(t, BI), m = g(t, BI + W), i = g(t, BI + 2 * W);
        FloatVector vn = vbx.sub(vax).mul(nx).add(vby.sub(vay).mul(ny)).add(vbz.sub(vaz).mul(nz))
                .add(wbx.mul(x2).add(wby.mul(y2)).add(wbz.mul(z2))).sub(wax.mul(x1).add(way.mul(y1)).add(waz.mul(z1)));
        FloatVector old = g(c, q + JN * W), j = old.sub(g(c, q + EM * W).mul(m).mul(vn.add(bi))).sub(i.mul(old)).max(ZERO).min(g(c, q + LIMIT * W));
        j.sub(old).intoArray(t, DT);
        j.intoArray(c, q + JN * W);
    }
}

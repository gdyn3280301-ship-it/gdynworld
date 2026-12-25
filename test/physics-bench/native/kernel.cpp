// Kernel.java 的 C++ 版：一次调用做一整段同色的块。运算顺序和 Java 一样，不开 -ffast-math 时结果逐位相同。
#include <immintrin.h>
#include <jni.h>

typedef __m256 V;
enum { W = 8, T1 = 3, T2 = 6, MA = 9, MB = 10, MU = 11, RATE = 12, MS = 13, IS = 14, P = 15, PS = 15, S0 = 12, EM = 13, JN = 14,
       F = P + 4 * PS, FS = 14, EMT = 12, JT = 13, TW = F + 2 * FS, EMW = TW + 6, JW = TW + 7, ARM = TW + 8, SIZE = (ARM + 4) * W };

#define L(i) _mm256_loadu_ps(o + (i) * W)
#define ST(i, v) _mm256_storeu_ps(o + (i) * W, v)
static inline V all(float x) { return _mm256_set1_ps(x); }
static inline V lo(V a, V b) { return _mm256_min_ps(a, b); }
static inline V hi(V a, V b) { return _mm256_max_ps(a, b); }

// 每个物体正好 8 个 float，八个物体转置一下就是八列
static inline void turn(V *r) {
    V a = _mm256_unpacklo_ps(r[0], r[1]), b = _mm256_unpackhi_ps(r[0], r[1]), c = _mm256_unpacklo_ps(r[2], r[3]), d = _mm256_unpackhi_ps(r[2], r[3]);
    V e = _mm256_unpacklo_ps(r[4], r[5]), f = _mm256_unpackhi_ps(r[4], r[5]), g = _mm256_unpacklo_ps(r[6], r[7]), h = _mm256_unpackhi_ps(r[6], r[7]);
    V i = _mm256_shuffle_ps(a, c, 0x44), j = _mm256_shuffle_ps(a, c, 0xEE), k = _mm256_shuffle_ps(b, d, 0x44), l = _mm256_shuffle_ps(b, d, 0xEE);
    V m = _mm256_shuffle_ps(e, g, 0x44), n = _mm256_shuffle_ps(e, g, 0xEE), p = _mm256_shuffle_ps(f, h, 0x44), q = _mm256_shuffle_ps(f, h, 0xEE);
    r[0] = _mm256_permute2f128_ps(i, m, 0x20); r[1] = _mm256_permute2f128_ps(j, n, 0x20); r[2] = _mm256_permute2f128_ps(k, p, 0x20); r[3] = _mm256_permute2f128_ps(l, q, 0x20);
    r[4] = _mm256_permute2f128_ps(i, m, 0x31); r[5] = _mm256_permute2f128_ps(j, n, 0x31); r[6] = _mm256_permute2f128_ps(k, p, 0x31); r[7] = _mm256_permute2f128_ps(l, q, 0x31);
}
static inline void gather(const float *v, const int *b, V *r) {
    for (int l = 0; l < W; l++) r[l] = _mm256_loadu_ps(v + b[l] * 8);
    turn(r);
}
static inline void scatter(float *v, const int *b, V *r) {
    turn(r);
    for (int l = 0; l < W; l++) if (b[l]) _mm256_storeu_ps(v + b[l] * 8, r[l]);
}

static void warm(const float *c, const int *body, int from, int n, float *vel) {
    for (int k = from; k < from + n; k++) {
        const float *o = c + (long long) k * SIZE;
        const int *ba = body + k * 16, *bb = ba + 8;
        V sum = all(0), ax = sum, ay = sum, az = sum, bx = sum, by = sum, bz = sum;
        for (int p = 0; p < 4; p++) {
            int q = P + p * PS;
            V j = L(q + JN);
            sum = sum + j;
            ax = ax + j * L(q + 6); ay = ay + j * L(q + 7); az = az + j * L(q + 8);
            bx = bx + j * L(q + 9); by = by + j * L(q + 10); bz = bz + j * L(q + 11);
        }
        V x = sum * L(0), y = sum * L(1), z = sum * L(2);
        for (int d = 0; d < 2; d++) {
            int q = F + d * FS, t = T1 + d * 3;
            V j = L(q + JT);
            x = x + j * L(t); y = y + j * L(t + 1); z = z + j * L(t + 2);
            ax = ax + j * L(q + 6); ay = ay + j * L(q + 7); az = az + j * L(q + 8);
            bx = bx + j * L(q + 9); by = by + j * L(q + 10); bz = bz + j * L(q + 11);
        }
        V w = L(JW), ma = L(MA), mb = L(MB);
        ax = ax + w * L(TW); ay = ay + w * L(TW + 1); az = az + w * L(TW + 2);
        bx = bx + w * L(TW + 3); by = by + w * L(TW + 4); bz = bz + w * L(TW + 5);
        V a[8], b[8];
        gather(vel, ba, a);
        gather(vel, bb, b);
        a[0] = a[0] - ma * x; a[1] = a[1] - ma * y; a[2] = a[2] - ma * z; a[3] = a[3] - ax; a[4] = a[4] - ay; a[5] = a[5] - az;
        b[0] = b[0] + mb * x; b[1] = b[1] + mb * y; b[2] = b[2] + mb * z; b[3] = b[3] + bx; b[4] = b[4] + by; b[5] = b[5] + bz;
        scatter(vel, ba, a);
        scatter(vel, bb, b);
    }
}

template<bool BIAS> static void solve(float *c, const int *body, int from, int n, float *vel, const float *dlt, float invH) {
    const V zero = all(0), one = all(1), ih = all(invH), most = all(-3);
    for (int k = from; k < from + n; k++) {
        float *o = c + (long long) k * SIZE;
        const int *ba = body + k * 16, *bb = ba + 8;
        V a[8], b[8], da[8], db[8];
        gather(vel, ba, a);
        gather(vel, bb, b);
        gather(dlt, ba, da);
        gather(dlt, bb, db);
        V vax = a[0], vay = a[1], vaz = a[2], wax = a[3], way = a[4], waz = a[5], vbx = b[0], vby = b[1], vbz = b[2], wbx = b[3], wby = b[4], wbz = b[5];
        V ma = L(MA), mb = L(MB), nx = L(0), ny = L(1), nz = L(2), total = zero, arm = zero;
        for (int p = 0; p < 4; p++) {
            V j = L(P + p * PS + JN);
            total = total + j;
            arm = arm + j * L(ARM + p);
        }
        V mu = L(MU), lim = mu * total, twist = mu * arm;
        {
            V cd = (wbx - wax) * nx + (wby - way) * ny + (wbz - waz) * nz;
            V old = L(JW), j = hi(lo(old - L(EMW) * cd, twist), -twist), d = j - old;
            ST(JW, j);
            wax = wax - d * L(TW); way = way - d * L(TW + 1); waz = waz - d * L(TW + 2);
            wbx = wbx + d * L(TW + 3); wby = wby + d * L(TW + 4); wbz = wbz + d * L(TW + 5);
        }
        V want[2], old[2];
        for (int d = 0; d < 2; d++) {
            int q = F + d * FS, t = T1 + d * 3;
            V cd = (vbx - vax) * L(t) + (vby - vay) * L(t + 1) + (vbz - vaz) * L(t + 2) + (wbx * L(q + 3) + wby * L(q + 4) + wbz * L(q + 5)) - (wax * L(q) + way * L(q + 1) + waz * L(q + 2));
            old[d] = L(q + JT);
            want[d] = old[d] - L(q + EMT) * cd;
        }
        V len = want[0] * want[0] + want[1] * want[1];
        V cut = _mm256_blendv_ps(one, lim / _mm256_sqrt_ps(len), _mm256_cmp_ps(len, lim * lim, _CMP_GT_OQ));
        for (int d = 0; d < 2; d++) {
            int q = F + d * FS, t = T1 + d * 3;
            V j = want[d] * cut, e = j - old[d], x = L(t), y = L(t + 1), z = L(t + 2), ea = e * ma, eb = e * mb;
            ST(q + JT, j);
            vax = vax - ea * x; vay = vay - ea * y; vaz = vaz - ea * z;
            vbx = vbx + eb * x; vby = vby + eb * y; vbz = vbz + eb * z;
            wax = wax - e * L(q + 6); way = way - e * L(q + 7); waz = waz - e * L(q + 8);
            wbx = wbx + e * L(q + 9); wby = wby + e * L(q + 10); wbz = wbz + e * L(q + 11);
        }
        V dn = (db[0] - da[0]) * nx + (db[1] - da[1]) * ny + (db[2] - da[2]) * nz;
        V rate = L(RATE), ms = L(MS), is = L(IS);
        for (int p = 0; p < 4; p++) {
            int q = P + p * PS;
            V x1 = L(q), y1 = L(q + 1), z1 = L(q + 2), x2 = L(q + 3), y2 = L(q + 4), z2 = L(q + 5);
            V s = L(q + S0) + dn + (db[3] * x2 + db[4] * y2 + db[5] * z2) - (da[3] * x1 + da[4] * y1 + da[5] * z1);
            V open = _mm256_cmp_ps(s, zero, _CMP_GT_OQ), bi, m, i;
            if (BIAS) {
                bi = _mm256_blendv_ps(hi(rate * s, most), s * ih, open);
                m = _mm256_blendv_ps(ms, one, open);
                i = _mm256_andnot_ps(open, is);
            } else {
                bi = _mm256_and_ps(s * ih, open);
                m = one;
                i = zero;
            }
            V vn = (vbx - vax) * nx + (vby - vay) * ny + (vbz - vaz) * nz + (wbx * x2 + wby * y2 + wbz * z2) - (wax * x1 + way * y1 + waz * z1);
            V was = L(q + JN), j = hi(was - L(q + EM) * m * (vn + bi) - i * was, zero), d = j - was, ea = d * ma, eb = d * mb;
            ST(q + JN, j);
            vax = vax - ea * nx; vay = vay - ea * ny; vaz = vaz - ea * nz;
            vbx = vbx + eb * nx; vby = vby + eb * ny; vbz = vbz + eb * nz;
            wax = wax - d * L(q + 6); way = way - d * L(q + 7); waz = waz - d * L(q + 8);
            wbx = wbx + d * L(q + 9); wby = wby + d * L(q + 10); wbz = wbz + d * L(q + 11);
        }
        a[0] = vax; a[1] = vay; a[2] = vaz; a[3] = wax; a[4] = way; a[5] = waz;
        b[0] = vbx; b[1] = vby; b[2] = vbz; b[3] = wbx; b[4] = wby; b[5] = wbz;
        scatter(vel, ba, a);
        scatter(vel, bb, b);
    }
}

// mode：0 只加上一步的冲量，1 带修正，2 不带
extern "C" __declspec(dllexport) void solve_batch(float *c, const int *body, int from, int n, float *vel, const float *dlt, float invH, int mode) {
    if (mode == 0) warm(c, body, from, n, vel);
    else if (mode == 1) solve<true>(c, body, from, n, vel, dlt, invH);
    else solve<false>(c, body, from, n, vel, dlt, invH);
}

// 直接借 Java 数组用，不拷贝。借着的时候 G1 不能回收内存
extern "C" JNIEXPORT void JNICALL Java_com_gaodynasty_gdynworld_internal_physics_solver_Native_batch(JNIEnv *e, jclass, jfloatArray c, jintArray body, jint from, jint n, jfloatArray vel, jfloatArray dlt, jfloat invH, jint mode) {
    auto pc = (float *) e->GetPrimitiveArrayCritical(c, nullptr);
    auto pb = (int *) e->GetPrimitiveArrayCritical(body, nullptr);
    auto pv = (float *) e->GetPrimitiveArrayCritical(vel, nullptr);
    auto pd = (float *) e->GetPrimitiveArrayCritical(dlt, nullptr);
    solve_batch(pc, pb, from, n, pv, pd, invH, mode);
    e->ReleasePrimitiveArrayCritical(dlt, pd, JNI_ABORT);
    e->ReleasePrimitiveArrayCritical(vel, pv, 0);
    e->ReleasePrimitiveArrayCritical(body, pb, JNI_ABORT);
    e->ReleasePrimitiveArrayCritical(c, pc, 0);
}

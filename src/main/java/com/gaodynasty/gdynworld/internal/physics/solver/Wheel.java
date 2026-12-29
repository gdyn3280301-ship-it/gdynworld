package com.gaodynasty.gdynworld.internal.physics.solver;

/**
 * 车轮：装在一个物体上，自己不是物体。每步沿悬挂方向找地面，弹簧撑着车身，轮胎在接触点上抓地。
 * 抓地是一个圆：前后用掉多少，左右就少多少，所以锁死后轮会甩尾。抓地随打滑怎么变由曲线说了算。
 *
 * <p>ponytail: 轮子之间不分线程；一两千个轮子以上再按车分组。
 */
public final class Wheel {
    /** 沿滚动方向取这么多条射线，两侧各一排。 */
    private static final int RAYS = 9;
    /** 普通地面的摩擦，轮胎抓地按和它的比例换算。 */
    private static final float ROAD = 0.6F;

    final int a;
    final float[] at = new float[3], up = new float[3], axle = new float[3];
    public float radius = 0.4F, width = 0.25F, travel = 0.3F, stiffness = 20, damping = 4, inertia = 0.01F, grip = 1;
    /** 打滑 0～1（均匀取样）时抓地剩几成。 */
    public float[] curve = {1};
    /** 转向（弧度，绕悬挂方向，正的往左）。 */
    public float steer;
    /** 发动机想转到的角速度（弧度/秒，正的往前滚）和最大力矩；刹车的最大力矩。 */
    public float speed, torque, brake;

    // 状态
    float spin, angle, press;
    int ground = -1;
    double slipWork;
    private double motorImpulse, motorTime;

    void tallyMotor() {
        if (brake <= 0 && torque > 0) motorImpulse += jm;
        motorTime += h;
    }

    public double takeMotorTorque() {
        double value = motorTime > 0 ? motorImpulse / motorTime : 0;
        motorImpulse = motorTime = 0;
        return value;
    }
    float limit = Float.POSITIVE_INFINITY, excess;

    float sinkDepth() { return Math.max(0,x0-travel); }
    float normalLoad() { return js+jb; }

    void resist(World world,float pull,float drag) {
        for (int axis=0;axis<3;axis++) {
            float[] d = axis==0 ? n : axis==1 ? f : t;
            float v = rate(world,axis*6,d);
            if (axis==0 && v<=0) continue;
            float k = s[18+axis];
            if (k>0) push(world,axis*6,d,-Math.copySign(Math.min(Math.abs(v)/k,
                    (axis==0 ? pull : 0)+drag*Math.abs(v)),v));
        }
    }

    float approach(World w) { return Math.max(0, -rate(w, 0, n)); }

    void cap(float value) {
        limit = value;
        js = Math.min(js, limit);
        jb = Math.min(jb, limit - js);
        jf = jt = 0;
    }
    boolean removed;
    public final int[] cell = new int[3];
    private float x0, cos, h, js, jb, jf, jt, jm, mu, slip, sr, sm, si, br, bm, bi;
    private final float[] n = new float[3], ra = new float[3], rb = new float[3], f = new float[3], t = new float[3], u = new float[3], s = new float[24];
    private final float[] hit = new float[3];

    Wheel(int a) {
        this.a = a;
    }

    /** 转了多快（弧度/秒）、转到哪了（弧度）、弹簧压进去多少（格）。 */
    public void restoreRotation(float speed, float phase) {
        spin=speed;
        angle=phase;
    }

    public float spin() { return spin; }
    public float angle() { return angle; }
    public float compression() { return press; }
    /** 着地没有；踩着的物体编号，0 = 地形，-1 = 悬空。 */
    public int ground() { return ground; }
    /** 地面撑着它的力。 */
    public float load() { return h == 0 || ground < 0 ? 0 : (js + jb) / h; }
    /** 打滑程度，0 = 纯滚动，1 = 完全在滑。 */
    public float slip() { return ground < 0 ? 0 : slip; }

    /** 车身包围盒要放宽多少，轮子才在里面。 */
    float reach(Shape s) {
        float r = 0;
        for (int d = 0; d < 3; d++) r = Math.max(r, Math.max(at[d] - s.hi[d], s.lo[d] - at[d]));
        return Math.max(0, r) + radius + travel;
    }

    /** 找地面。要在这一步的窄相以后调：踩着睡着的东西会叫醒它。 */
    void cast(World w, float dt) {
        int old = ground;
        ground = -1;
        float[] q = w.q;
        float[] mount = hit;
        World.rotate(q, a * 4, at, mount);
        float mx = mount[0], my = mount[1], mz = mount[2];
        World.rotate(q, a * 4, up, u);
        World.rotate(q, a * 4, axle, t);
        // 转向：轴绕悬挂方向转
        float c = (float) Math.cos(steer), i = (float) Math.sin(steer);
        float kx = u[1] * t[2] - u[2] * t[1], ky = u[2] * t[0] - u[0] * t[2], kz = u[0] * t[1] - u[1] * t[0];
        t[0] = t[0] * c + kx * i; t[1] = t[1] * c + ky * i; t[2] = t[2] * c + kz * i;
        f[0] = t[1] * u[2] - t[2] * u[1]; f[1] = t[2] * u[0] - t[0] * u[2]; f[2] = t[0] * u[1] - t[1] * u[0];
        // 轮心压到顶的位置，相对车身质心
        float ox = mx + u[0] * travel, oy = my + u[1] * travel, oz = mz + u[2] * travel;
        double px = w.pos[a * 3], py = w.pos[a * 3 + 1], pz = w.pos[a * 3 + 2];
        int v = a * 8;
        float drop = Math.abs(w.vel[v] * u[0] + w.vel[v + 1] * u[1] + w.vel[v + 2] * u[2]) * dt + 0.05F, side = width * 0.4F;
        int count = w.around(px + ox, py + oy, pz + oz, radius + travel + drop, a);
        float[] best = {Float.MAX_VALUE, Float.MAX_VALUE};
        float dist = 0, along = 0, nx = 0, ny = 0, nz = 0;
        int body = -1;
        for (int e = 0; e < 2; e++) for (int k = 0; k < RAYS; k++) {
            float th = (k - RAYS / 2) * 0.3F, fo = radius * (float) Math.sin(th), low = radius * (float) Math.cos(th), si = e == 0 ? -side : side;
            float d = w.ray(a, px + ox + f[0] * fo + t[0] * si, py + oy + f[1] * fo + t[1] * si, pz + oz + f[2] * fo + t[2] * si,
                    -u[0], -u[1], -u[2], travel + low + drop, count, hit);
            if (d < 0 || d - low >= best[e]) continue;
            boolean first = d - low < Math.min(best[0], best[1]);
            best[e] = d - low;
            if (!first) continue;
            dist = d;
            along = fo;
            nx = hit[0]; ny = hit[1]; nz = hit[2];
            body = w.rayBody;
            // Preserve the exact voxel hit by the winning ray. Suspension lean moves
            // the effective contact arm and must not redirect the load to a neighbour.
            if (body == 0) System.arraycopy(w.rayCell,0,cell,0,3);
        }
        cos = nx * u[0] + ny * u[1] + nz * u[2];
        if (body < 0 || cos < 0.25F) {
            js = jb = jf = jt = 0;
            return;
        }
        ground = body;
        if (old != body) js = jb = jf = jt = 0;
        x0 = travel - Math.min(best[0], best[1]);
        float gap = best[1] - best[0], lean = best[0] == Float.MAX_VALUE ? 1 : best[1] == Float.MAX_VALUE ? -1 : -gap / (Math.abs(gap) + 0.02F);
        ra[0] = ox + f[0] * along + t[0] * side * lean - u[0] * dist;
        ra[1] = oy + f[1] * along + t[1] * side * lean - u[1] * dist;
        ra[2] = oz + f[2] * along + t[2] * side * lean - u[2] * dist;
        n[0] = nx; n[1] = ny; n[2] = nz;
        for (int d = 0; d < 3; d++) {
            rb[d] = (float) (ra[d] + w.pos[a * 3 + d] - w.pos[body * 3 + d]);
        }
        float road = body != 0 ? w.friction(body, rb[0], rb[1], rb[2], nx, ny, nz) : w.terrain.surfaced ? w.terrain.friction(cell[0], cell[1], cell[2]) : -1;
        mu = grip * Math.min(1.5F, (road < 0 ? w.terrainFriction : road) / ROAD);
        if (body != 0) w.wake(body);
        // 前进和侧向贴着地面
        float fx = t[1] * nz - t[2] * ny, fy = t[2] * nx - t[0] * nz, fz = t[0] * ny - t[1] * nx, l = 1 / Math.max(1e-6F, (float) Math.sqrt(fx * fx + fy * fy + fz * fz));
        f[0] = fx * l; f[1] = fy * l; f[2] = fz * l;
        t[0] = ny * f[2] - nz * f[1]; t[1] = nz * f[0] - nx * f[2]; t[2] = nx * f[1] - ny * f[0];
    }

    void prepare(World w, float h) {
        if (this.h > 0 && this.h != h) {
            float ratio = h / this.h;
            js *= ratio; jb *= ratio; jf *= ratio; jt *= ratio; jm *= ratio;
        }
        this.h = h;
        slipWork = 0;
        limit = Float.POSITIVE_INFINITY;
        excess = 0;
        if (ground < 0) return;
        row(w, 0, n);
        row(w, 6, f);
        row(w, 12, t);
        s[18] = weight(w, 0);
        s[19] = weight(w, 6);
        s[20] = weight(w, 12);
        // 弹簧按沿地面法线的压缩量算
        float k = stiffness * cos * cos, d = damping * cos * cos, g = h * (d + h * k) * s[18];
        sr = k / Math.max(1e-6F, d + h * k);
        si = 1 / (1 + g);
        sm = g * si;
        double om = 2 * Math.PI * Math.min(30, 0.25 / h), a1 = 20 + h * om, a2 = h * om * a1, a3 = 1 / (1 + a2);
        br = (float) (om / a1);
        bm = (float) (a2 * a3);
        bi = (float) a3;
        // 上一步末的打滑程度决定这一步的抓地
        float vf = rate(w, 6, f), vt = rate(w, 12, t), roll = spin * radius, most = Math.max(1, Math.max(Math.abs(vf), Math.abs(roll)));
        slip = Math.min(1, (float) Math.sqrt((vf - roll) * (vf - roll) + vt * vt) / most);
        float p = slip * (curve.length - 1);
        int i = Math.min(curve.length - 1, (int) p), j = Math.min(curve.length - 1, i + 1);
        mu *= curve[i] + (curve[j] - curve[i]) * (p - i);
    }

    private void row(World w, int o, float[] d) {
        s[o] = ra[1] * d[2] - ra[2] * d[1]; s[o + 1] = ra[2] * d[0] - ra[0] * d[2]; s[o + 2] = ra[0] * d[1] - ra[1] * d[0];
        s[o + 3] = rb[1] * d[2] - rb[2] * d[1]; s[o + 4] = rb[2] * d[0] - rb[0] * d[2]; s[o + 5] = rb[0] * d[1] - rb[1] * d[0];
    }

    private float weight(World w, int o) {
        return w.invM[a] + w.invM[ground] + SixAxis.one(w.invI, a * 6, s, o, o) + SixAxis.one(w.invI, ground * 6, s, o + 3, o + 3);
    }

    /** 车身上的接触点相对地面，沿 d 的速度。 */
    private float rate(World w, int o, float[] d) {
        float[] v = w.vel;
        int p = a * 8, q = ground * 8;
        return (v[p] - v[q]) * d[0] + (v[p + 1] - v[q + 1]) * d[1] + (v[p + 2] - v[q + 2]) * d[2]
                + s[o] * v[p + 3] + s[o + 1] * v[p + 4] + s[o + 2] * v[p + 5] - s[o + 3] * v[q + 3] - s[o + 4] * v[q + 4] - s[o + 5] * v[q + 5];
    }

    private void push(World w, int o, float[] d, float j) {
        side(w, a, o, d, j);
        if (ground != 0) side(w, ground, o + 3, d, -j);
    }

    private void side(World w, int b, int o, float[] d, float j) {
        float m = w.invM[b] * j;
        if (m == 0) return;
        float[] v = w.vel, i = w.invI;
        int p = b * 8, k = b * 6;
        float x = s[o] * j, y = s[o + 1] * j, z = s[o + 2] * j;
        v[p] += m * d[0]; v[p + 1] += m * d[1]; v[p + 2] += m * d[2];
        v[p + 3] += i[k] * x + i[k + 3] * y + i[k + 4] * z;
        v[p + 4] += i[k + 3] * x + i[k + 1] * y + i[k + 5] * z;
        v[p + 5] += i[k + 4] * x + i[k + 5] * y + i[k + 2] * z;
    }

    void warm(World w) {
        float most = h * (brake > 0 ? brake : torque);
        jm = Math.max(-most, Math.min(most, jm));
        spin += jm / inertia;
        if (ground < 0) return;
        spin -= jf * radius / inertia;
        push(w, 0, n, js + jb);
        push(w, 6, f, jf);
        push(w, 12, t, jt);
    }

    void solve(World w, float invH, boolean bias) {
        float want = brake > 0 ? 0 : speed, most = h * (brake > 0 ? brake : torque);
        if (ground < 0) {
            float old = jm;
            jm = Math.max(-most, Math.min(most, old + inertia * (want - spin)));
            spin += (jm - old) / inertia;
            return;
        }
        // 弹簧：压缩量跟着这一步里的移动走
        float[] d = w.dlt;
        int p = a * 8, q = ground * 8;
        float moved = (d[p] - d[q]) * n[0] + (d[p + 1] - d[q + 1]) * n[1] + (d[p + 2] - d[q + 2]) * n[2]
                + s[0] * d[p + 3] + s[1] * d[p + 4] + s[2] * d[p + 5] - s[3] * d[q + 3] - s[4] * d[q + 4] - s[5] * d[q + 5];
        float x = x0 - moved / cos, k = 1 / s[18], old = js;
        press = x;
        js = x <= 0 ? 0 : Math.max(0, old - sm * k * (rate(w, 0, n) - sr * x / cos) - si * old);
        if (js >= limit && x > 0) {
            float wantSpring = h * Math.max(0, stiffness * x - damping * rate(w, 0, n) / cos) * cos;
            excess = Math.max(excess, Math.max(js, wantSpring) - limit);
        } else {
            excess = Math.max(excess, js - limit);
        }
        js = Math.min(js, limit);
        push(w, 0, n, js - old);
        // 压到底：硬顶住
        float over = (travel - x) * cos;
        old = jb;
        if (over > 0) jb = Math.max(0, old - k * (rate(w, 0, n) + over * invH));
        else if (bias) jb = Math.max(0, old - bm * k * (rate(w, 0, n) + Math.max(br * over, -Kernel.PUSH)) - bi * old);
        else jb = Math.max(0, old - k * rate(w, 0, n));
        excess = Math.max(excess, jb + js - limit);
        jb = Math.min(jb, limit - js);
        push(w, 0, n, jb - old);

        // 前后：先当发动机（刹车）撑得住，轮子就是想要的转速；撑不住再按能给的力矩算
        float lim = mu * (js + jb), vf = rate(w, 6, f), free = spin - jm / inertia;
        float f1 = jf - (vf - want * radius) / s[19];
        float side = jt - rate(w, 12, t) / s[20], len = f1 * f1 + side * side, cut = len > lim * lim ? lim / (float) Math.sqrt(len) : 1;
        float need = inertia * (want - free) + (f1 * cut - jf) * radius;
        if (Math.abs(need) > most) {
            need = need > 0 ? most : -most;
            float now = free + need / inertia;
            f1 = jf - (vf - now * radius) / (s[19] + radius * radius / inertia);
            len = f1 * f1 + side * side;
            cut = len > lim * lim ? lim / (float) Math.sqrt(len) : 1;
        }
        f1 *= cut;
        side *= cut;
        spin = free + need / inertia - (f1 - jf) * radius / inertia;
        jm = need;
        push(w, 6, f, f1 - jf);
        push(w, 12, t, side - jt);
        jf = f1;
        jt = side;
    }

    void wear(World w, boolean last) {
        if (ground != 0) return;
        float along = rate(w, 6, f) - spin * radius, across = rate(w, 12, t);
        double slip = Math.sqrt(along * along + across * across);
        if (slip > World.MIN_SLIP) slipWork += (js + jb) * slip;
        if (last && slipWork > 0) w.wear.contact(a, 0, 0, 0, 0, cell[0], cell[1], cell[2], slipWork, mu, true);
    }

    void move(float h) {
        angle += spin * h;
        if (angle > Math.PI) angle -= (float) (2 * Math.PI);
        else if (angle < -Math.PI) angle += (float) (2 * Math.PI);
    }

    void finish() {
        press = ground < 0 ? 0 : Math.max(0, Math.min(travel, press));
        spin = Math.max(-400, Math.min(400, spin));
    }
}

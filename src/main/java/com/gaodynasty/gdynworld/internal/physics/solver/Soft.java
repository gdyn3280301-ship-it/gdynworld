package com.gaodynasty.gdynworld.internal.physics.solver;

import java.util.Arrays;

/**
 * 软的东西：一堆小球，用拉不断或拉得断的弹性连线串起来，布和果冻都是它。每步切成几小段，每段先按速度走，再把连线、碰撞一个个拉回去，
 * 所以怎么拽都不会炸开。碰刚体、钉在刚体上都是相互的：布拽得动船，箱子压得弯蹦床。
 * 自己和自己不碰，两块软的之间也不碰。
 */
public final class Soft {
    private static final int PIECES = 6;
    private static final float CALM = 0.4F;

    public final int n;
    /** 每个小球的半径，也是布的半厚。 */
    public final float radius;
    final double[] pos;
    private final double[] was, rested;
    private final float[] vel, inv, mass, load;
    /** 连线：两头、原长、多软（0 = 硬）。断了的 a = -1。 */
    private final int[] link;
    private final float[] rest, give;
    private final int links;
    /** 这一步里平均的拉力。 */
    private final float[] tension;
    private final boolean[] cut;
    private float clock;
    /** 面：四个角，每面占四个。风按它算。 */
    private final int[] quads;
    private final boolean[] torn, close;
    /** 钉在哪个物体上，-1 = 没钉，0 = 钉在世界上；钉的位置（物体坐标，相对质心；世界坐标）。 */
    private final int[] pin;
    private final double[] hook;
    private final float[] pull;

    public float friction = 0.6F, damping = 0.4F, gravityScale = 1;
    /** 压的时候比拉的时候软多少倍：布会起皱，果冻压不扁。 */
    public float slack = 1;
    /** 一条线上的拉力超过这么多就断，0 = 不会断。 */
    public float tear;
    /** 空气挡着多少，风也按它算。 */
    public float air = 0.02F;
    public double windX, windY, windZ;
    /** 先别动（区块没加载）。 */
    public boolean held;
    /** 有面破了就加一。 */
    public int rips;
    /** 现在最长的连线是原长的几倍。 */
    public float stretch = 1;
    private float quiet;
    private boolean still;
    /** 占多大地方。 */
    public final double[] bounds = new double[6];

    // 这一步可能碰到的盒子：物体编号，中心和半长，朝向，形状
    private int near;
    private int[] body = new int[16];
    private double[] at = new double[16 * 3];
    private float[] half = new float[16 * 3], rot = new float[16 * 9];
    private Form[] form = new Form[16];

    /** @param links 每条两个编号；{@code give} 每条多软：受一单位力拉长多少格 */
    public Soft(double[] points, float[] mass, float radius, int[] links, float[] give, int[] quads) {
        n = mass.length;
        this.radius = radius;
        this.mass = mass;
        pos = points.clone();
        was = points.clone();
        rested = points.clone();
        vel = new float[n * 3];
        load = new float[n * 3];
        inv = new float[n];
        for (int i = 0; i < n; i++) inv[i] = 1 / mass[i];
        link = links.clone();
        this.links = links.length / 2;
        this.give = give;
        rest = new float[this.links];
        tension = new float[this.links];
        cut = new boolean[this.links];
        for (int i = 0; i < this.links; i++) rest[i] = (float) Math.sqrt(far(link[i * 2], link[i * 2 + 1]));
        this.quads = quads;
        torn = new boolean[quads.length / 4];
        close = new boolean[n];
        pin = new int[n];
        Arrays.fill(pin, -1);
        hook = new double[n * 3];
        pull = new float[n * 3];
        bounds();
    }

    private double far(int a, int b) {
        double x = pos[a * 3] - pos[b * 3], y = pos[a * 3 + 1] - pos[b * 3 + 1], z = pos[a * 3 + 2] - pos[b * 3 + 2];
        return x * x + y * y + z * z;
    }

    // ---- 两步之间调 ----

    public void positions(double[] out) {
        System.arraycopy(pos, 0, out, 0, n * 3);
    }

    public void velocity(int i, float[] out) {
        System.arraycopy(vel, i * 3, out, 0, 3);
    }

    public boolean torn(int quad) {
        return torn[quad];
    }

    public boolean still() {
        return still;
    }

    public void wake() {
        still = false;
        quiet = 0;
    }

    /** 只管这一刻的力。 */
    public void push(int i, double fx, double fy, double fz) {
        load[i * 3] += (float) fx;
        load[i * 3 + 1] += (float) fy;
        load[i * 3 + 2] += (float) fz;
        wake();
    }

    public void unload() {
        Arrays.fill(load, 0);
    }

    public void kick(int i, double vx, double vy, double vz) {
        vel[i * 3] += (float) vx;
        vel[i * 3 + 1] += (float) vy;
        vel[i * 3 + 2] += (float) vz;
        wake();
    }

    /** 直接挪到这里，不带速度。 */
    public void place(int i, double x, double y, double z) {
        pos[i * 3] = was[i * 3] = x;
        pos[i * 3 + 1] = was[i * 3 + 1] = y;
        pos[i * 3 + 2] = was[i * 3 + 2] = z;
        Arrays.fill(vel, i * 3, i * 3 + 3, 0);
        bounds();
    }

    /** 断了的连线，存档用。 */
    public int[] cuts() {
        return java.util.stream.IntStream.range(0, links).filter(k -> cut[k]).toArray();
    }

    public void cut(int k) {
        if (k >= 0 && k < links && !cut[k]) rip(k);
    }

    /** 钉住这个点：{@code body} 是 0 就钉在世界上。 */
    public void pin(World w, int i, int body) {
        pin[i] = body;
        inv[i] = 0;
        double x = pos[i * 3], y = pos[i * 3 + 1], z = pos[i * 3 + 2];
        if (body > 0) {
            float[] r = matrix(w, body);
            double a = x - w.pos[body * 3], b = y - w.pos[body * 3 + 1], c = z - w.pos[body * 3 + 2];
            x = r[0] * a + r[3] * b + r[6] * c;
            y = r[1] * a + r[4] * b + r[7] * c;
            z = r[2] * a + r[5] * b + r[8] * c;
        }
        hook[i * 3] = x;
        hook[i * 3 + 1] = y;
        hook[i * 3 + 2] = z;
        wake();
    }

    public void unpin(int i) {
        if (pin[i] < 0) return;
        pin[i] = -1;
        inv[i] = 1 / mass[i];
        wake();
    }

    public int pinned(int i) {
        return pin[i];
    }

    /** 物体换了质心（方块增减），钉子跟着挪。 */
    void shifted(int body, float x, float y, float z) {
        for (int i = 0; i < n; i++) if (pin[i] == body) {
            hook[i * 3] -= x;
            hook[i * 3 + 1] -= y;
            hook[i * 3 + 2] -= z;
        }
    }

    /** 实心的东西每格分成五个四面体，体积变了就撑回去，压得再狠也不会翻过去。{@code cells}：每格八个角，x 先走、再 z、再 y。 */
    public void solid(int[] cells) {
        int[][] five = {{0, 1, 2, 4}, {3, 2, 1, 7}, {5, 4, 7, 1}, {6, 7, 4, 2}, {1, 2, 4, 7}};
        tets = new int[cells.length / 8 * 20];
        for (int c = 0, k = 0; c < cells.length; c += 8) for (int[] t : five) for (int v : t) tets[k++] = cells[c + v];
        full = new float[tets.length / 4];
        for (int t = 0; t < full.length; t++) full[t] = (float) six(t);
    }

    private int[] tets = new int[0];
    /** 每个四面体原来体积的六倍。 */
    private float[] full = new float[0];

    private double six(int t) {
        int a = tets[t * 4] * 3, b = tets[t * 4 + 1] * 3, c = tets[t * 4 + 2] * 3, d = tets[t * 4 + 3] * 3;
        double ux = pos[b] - pos[a], uy = pos[b + 1] - pos[a + 1], uz = pos[b + 2] - pos[a + 2], vx = pos[c] - pos[a], vy = pos[c + 1] - pos[a + 1], vz = pos[c + 2] - pos[a + 2];
        return (uy * vz - uz * vy) * (pos[d] - pos[a]) + (uz * vx - ux * vz) * (pos[d + 1] - pos[a + 1]) + (ux * vy - uy * vx) * (pos[d + 2] - pos[a + 2]);
    }

    private final double[] grad = new double[12];

    private void volumes() {
        for (int t = 0; t < full.length; t++) {
            double sum = 0;
            for (int k = 0; k < 4; k++) {   // 对每个角的梯度 = 对面那个三角形的法线
                int b = tets[t * 4 + (k + 1) % 4] * 3, c = tets[t * 4 + (k + 2) % 4] * 3, d = tets[t * 4 + (k + 3) % 4] * 3, s = k % 2 == 0 ? -1 : 1;
                double ux = pos[c] - pos[b], uy = pos[c + 1] - pos[b + 1], uz = pos[c + 2] - pos[b + 2], vx = pos[d] - pos[b], vy = pos[d + 1] - pos[b + 1], vz = pos[d + 2] - pos[b + 2];
                double x = grad[k * 3] = s * (uy * vz - uz * vy), y = grad[k * 3 + 1] = s * (uz * vx - ux * vz), z = grad[k * 3 + 2] = s * (ux * vy - uy * vx);
                sum += inv[tets[t * 4 + k]] * (x * x + y * y + z * z);
            }
            if (sum < 1e-9) continue;
            double l = (full[t] - six(t)) / sum * 0.5;
            for (int k = 0; k < 4; k++) {
                int i = tets[t * 4 + k];
                double m = l * inv[i];
                pos[i * 3] += grad[k * 3] * m;
                pos[i * 3 + 1] += grad[k * 3 + 1] * m;
                pos[i * 3 + 2] += grad[k * 3 + 2] * m;
            }
        }
    }

    boolean overlaps(double x0, double y0, double z0, double x1, double y1, double z1) {
        return bounds[0] < x1 && bounds[3] > x0 && bounds[1] < y1 && bounds[4] > y0 && bounds[2] < z1 && bounds[5] > z0;
    }

    private void bounds() {
        for (int d = 0; d < 3; d++) {
            bounds[d] = Double.MAX_VALUE;
            bounds[3 + d] = -Double.MAX_VALUE;
        }
        for (int i = 0; i < n * 3; i++) {
            bounds[i % 3] = Math.min(bounds[i % 3], pos[i] - radius);
            bounds[3 + i % 3] = Math.max(bounds[3 + i % 3], pos[i] + radius);
        }
    }

    private static float[] matrix(World w, int i) {
        float x = w.q[i * 4], y = w.q[i * 4 + 1], z = w.q[i * 4 + 2], s = w.q[i * 4 + 3];
        return new float[]{1 - 2 * (y * y + z * z), 2 * (x * y - s * z), 2 * (x * z + s * y), 2 * (x * y + s * z), 1 - 2 * (x * x + z * z), 2 * (y * z - s * x),
                2 * (x * z - s * y), 2 * (y * z + s * x), 1 - 2 * (x * x + y * y)};
    }

    // ---- 一步 ----

    void step(World w, float dt, int[][] found) {
        if (held) return;
        gather(w, dt, found);
        if (still) return;
        float h = dt / PIECES, fall = (float) w.gravity * gravityScale, slow = Math.max(0, 1 - damping * h), top = 0.9F * Math.max(radius, 0.05F) / h;
        wind(dt);
        last = null;
        for (int i = 0; i < n; i++) if (inv[i] > 0) {   // 这一步里够得着地的才查地形
            int o = i * 3;
            double r = radius + 0.1 + (Math.abs(vel[o]) + Math.abs(vel[o + 1]) + Math.abs(vel[o + 2]) + Math.abs(fall) * dt) * dt;
            close[i] = false;
            int x1 = (int) Math.floor(pos[o] + r), y1 = (int) Math.floor(pos[o + 1] + r), z1 = (int) Math.floor(pos[o + 2] + r);
            look:
            for (int y = (int) Math.floor(pos[o + 1] - r); y <= y1; y++) for (int z = (int) Math.floor(pos[o + 2] - r); z <= z1; z++) for (int x = (int) Math.floor(pos[o] - r); x <= x1; x++)
                if (solid(w.terrain, x, y, z)) {
                    close[i] = true;
                    break look;
                }
        }
        Arrays.fill(pull, 0);
        if (tear > 0) for (int k = 0; k < links; k++) {
            if (link[k * 2] >= 0 && tension[k] > tear) rip(k);
            tension[k] *= 0.7F;   // 看一小会儿的，猛地抖一下不算
        }
        for (int s = 1; s <= PIECES; s++) {
            for (int i = 0; i < n; i++) {
                int o = i * 3;
                System.arraycopy(pos, o, was, o, 3);
                if (inv[i] == 0) {
                    anchor(w, i, (s - PIECES) * h);
                    continue;
                }
                vel[o] = (vel[o] + load[o] * inv[i] * h) * slow;
                vel[o + 1] = (vel[o + 1] + (fall + load[o + 1] * inv[i]) * h) * slow;
                vel[o + 2] = (vel[o + 2] + load[o + 2] * inv[i] * h) * slow;
                for (int d = 0; d < 3; d++) pos[o + d] += vel[o + d] * h;
            }
            links(h);
            if (full.length > 0) volumes();
            for (int i = 0; i < n; i++) if (inv[i] > 0) {
                if (close[i]) ground(w, i);
                for (int k = 0; k < near; k++) touch(w, i, k, h, (s - PIECES) * h);
            }
            for (int o = 0; o < n * 3; o += 3) {   // 太快会穿过东西，限的是结果，不限拉力
                double x = (pos[o] - was[o]) / h, y = (pos[o + 1] - was[o + 1]) / h, z = (pos[o + 2] - was[o + 2]) / h, v = x * x + y * y + z * z, k = v > top * top ? top / Math.sqrt(v) : 1;
                vel[o] = (float) (x * k);
                vel[o + 1] = (float) (y * k);
                vel[o + 2] = (float) (z * k);
            }
        }
        for (int i = 0; i < n; i++) if (pin[i] > 0) w.shove(pin[i], pull[i * 3], pull[i * 3 + 1], pull[i * 3 + 2], pos[i * 3], pos[i * 3 + 1], pos[i * 3 + 2], dt);
        float most = 0;
        for (int i = 0; i < n; i++) most = Math.max(most, vel[i * 3] * vel[i * 3] + vel[i * 3 + 1] * vel[i * 3 + 1] + vel[i * 3 + 2] * vel[i * 3 + 2]);
        // 搭在棱上的会一直轻轻抖：抖得慢，一秒下来又没挪地方，就算停了
        quiet = most < CALM * CALM ? quiet + dt : 0;
        if (quiet == dt || quiet == 0) System.arraycopy(pos, 0, rested, 0, n * 3);
        boolean same = quiet > 1;
        if (same) for (int i = 0; i < n * 3 && same; i++) same = Math.abs(pos[i] - rested[i]) < 0.02;
        if (quiet > 1 && !same) quiet = 0;
        if (same) {
            still = true;
            Arrays.fill(vel, 0);
        }
        bounds();
    }

    /** 钉子现在在哪，{@code back} 是离这一步结束还有多久（负的）。 */
    private void anchor(World w, int i, float back) {
        int o = i * 3, b = pin[i];
        if (b == 0) {
            System.arraycopy(hook, o, pos, o, 3);
            return;
        }
        float[] r = matrix(w, b);
        double x = r[0] * hook[o] + r[1] * hook[o + 1] + r[2] * hook[o + 2], y = r[3] * hook[o] + r[4] * hook[o + 1] + r[5] * hook[o + 2], z = r[6] * hook[o] + r[7] * hook[o + 1] + r[8] * hook[o + 2];
        int v = b * 8;
        pos[o] = w.pos[b * 3] + x + (w.vel[v] + w.vel[v + 4] * z - w.vel[v + 5] * y) * back;
        pos[o + 1] = w.pos[b * 3 + 1] + y + (w.vel[v + 1] + w.vel[v + 5] * x - w.vel[v + 3] * z) * back;
        pos[o + 2] = w.pos[b * 3 + 2] + z + (w.vel[v + 2] + w.vel[v + 3] * y - w.vel[v + 4] * x) * back;
    }

    private void links(float h) {
        float most = 1;
        for (int k = 0; k < links; k++) {
            int a = link[k * 2], b = link[k * 2 + 1];
            if (a < 0) continue;
            float u = inv[a], v = inv[b], sum = u + v;
            if (sum == 0) continue;
            double x = pos[b * 3] - pos[a * 3], y = pos[b * 3 + 1] - pos[a * 3 + 1], z = pos[b * 3 + 2] - pos[a * 3 + 2], l = Math.sqrt(x * x + y * y + z * z);
            if (l < 1e-6) continue;
            most = Math.max(most, (float) (l / rest[k]));
            double c = (l - rest[k]) / (sum + (l < rest[k] ? give[k] * slack : give[k]) / (h * h)) / l;
            tension[k] += (float) (c * l / (h * h * PIECES) * 0.3);
            x *= c; y *= c; z *= c;
            if (u > 0) { pos[a * 3] += x * u; pos[a * 3 + 1] += y * u; pos[a * 3 + 2] += z * u; }
            else react(a, x / h, y / h, z / h);
            if (v > 0) { pos[b * 3] -= x * v; pos[b * 3 + 1] -= y * v; pos[b * 3 + 2] -= z * v; }
            else react(b, -x / h, -y / h, -z / h);
        }
        stretch = most;
    }

    private void react(int i, double x, double y, double z) {
        pull[i * 3] += (float) x;
        pull[i * 3 + 1] += (float) y;
        pull[i * 3 + 2] += (float) z;
    }

    /** 这条断了，挨着它的面也破了。 */
    private void rip(int k) {
        int a = link[k * 2], b = link[k * 2 + 1];
        link[k * 2] = -1;
        cut[k] = true;
        for (int q = 0; q < torn.length; q++) {
            if (torn[q]) continue;
            boolean p = false, r = false;
            for (int c = 0; c < 4; c++) {
                p |= quads[q * 4 + c] == a;
                r |= quads[q * 4 + c] == b;
            }
            if (!p || !r) continue;
            torn[q] = true;
            rips++;
        }
    }

    private void wind(float dt) {
        boolean blowing = windX != 0 || windY != 0 || windZ != 0;   // 没风也有空气挡着
        clock += dt;
        for (int q = 0; q < torn.length; q++) {
            if (torn[q]) continue;
            int a = quads[q * 4] * 3, b = quads[q * 4 + 1] * 3, c = quads[q * 4 + 2] * 3, d = quads[q * 4 + 3] * 3;
            double ux = pos[c] - pos[a], uy = pos[c + 1] - pos[a + 1], uz = pos[c + 2] - pos[a + 2], vx = pos[d] - pos[b], vy = pos[d + 1] - pos[b + 1], vz = pos[d + 2] - pos[b + 2];
            double x = (uy * vz - uz * vy) / 2, y = (uz * vx - ux * vz) / 2, z = (ux * vy - uy * vx) / 2, area = Math.sqrt(x * x + y * y + z * z);
            if (area < 1e-6) continue;
            double rx = windX - (vel[a] + vel[b] + vel[c] + vel[d]) / 4, ry = windY - (vel[a + 1] + vel[b + 1] + vel[c + 1] + vel[d + 1]) / 4, rz = windZ - (vel[a + 2] + vel[b + 2] + vel[c + 2] + vel[d + 2]) / 4;
            double gust = !blowing ? 1 : 1 + 0.35 * Math.sin(clock * 5 + pos[a] * 1.7 + pos[a + 2] * 1.3) * Math.sin(clock * 2.3 + pos[a + 1]);   // 风不会一直一样大，不然旗子绷直就不动了
            rx *= gust; ry *= gust; rz *= gust;
            double in = (rx * x + ry * y + rz * z) / area, f = air * in * (Math.abs(in) + 1) / 4;   // 已经乘了面积
            for (int k : new int[]{a, b, c, d}) {
                float m = inv[k / 3];
                if (m == 0) {   // 钉着的点吃的风直接给物体
                    react(k / 3, f * x * dt, f * y * dt, f * z * dt);
                    continue;
                }
                double g = Math.min(1, 10 / Math.max(1e-6, Math.abs(f) * area * m * dt));   // 轻的东西一步最多快这么多
                vel[k] += (float) (f * x * m * dt * g);
                vel[k + 1] += (float) (f * y * m * dt * g);
                vel[k + 2] += (float) (f * z * m * dt * g);
            }
        }
    }

    // ---- 碰撞 ----

    /** 附近的刚体拆成盒子。有醒着的来了，自己也醒。 */
    private void gather(World w, float dt, int[][] found) {
        near = 0;
        double more = 0.5;
        int count = w.query(bounds[0] - more, bounds[1] - more, bounds[2] - more, bounds[3] + more, bounds[4] + more, bounds[5] + more, found);
        for (int p : pin) if (p > 0 && !w.asleep(p) && still) wake();
        for (int f = 0; f < count; f++) {
            int b = found[0][f];
            if (b == 0) continue;
            if (still) {
                if (w.asleep(b) || w.invM[b] == 0) continue;
                int v = b * 8;
                if (Math.abs(w.vel[v]) + Math.abs(w.vel[v + 1]) + Math.abs(w.vel[v + 2]) + Math.abs(w.vel[v + 3]) + Math.abs(w.vel[v + 4]) + Math.abs(w.vel[v + 5]) < 0.05F) continue;
                wake();
                f = -1;
                near = 0;
                continue;
            }
            Shape s = w.shape[b];
            float[] r = matrix(w, b);
            // 软的那一整团在物体坐标里的包围球
            double cx = (bounds[0] + bounds[3]) / 2 - w.pos[b * 3], cy = (bounds[1] + bounds[4]) / 2 - w.pos[b * 3 + 1], cz = (bounds[2] + bounds[5]) / 2 - w.pos[b * 3 + 2];
            double hx = (bounds[3] - bounds[0]) / 2 + more, hy = (bounds[4] - bounds[1]) / 2 + more, hz = (bounds[5] - bounds[2]) / 2 + more;
            double lx = r[0] * cx + r[3] * cy + r[6] * cz, ly = r[1] * cx + r[4] * cy + r[7] * cz, lz = r[2] * cx + r[5] * cy + r[8] * cz;
            double ex = Math.abs(r[0]) * hx + Math.abs(r[3]) * hy + Math.abs(r[6]) * hz, ey = Math.abs(r[1]) * hx + Math.abs(r[4]) * hy + Math.abs(r[7]) * hz, ez = Math.abs(r[2]) * hx + Math.abs(r[5]) * hy + Math.abs(r[8]) * hz;
            for (int i = 0; i < s.n; i++) {
                double reach = s.rot == null ? 0 : Math.sqrt(s.half[i * 3] * s.half[i * 3] + s.half[i * 3 + 1] * s.half[i * 3 + 1] + s.half[i * 3 + 2] * s.half[i * 3 + 2]);
                if (Math.abs(s.center[i * 3] - lx) > ex + Math.max(reach, s.half[i * 3]) || Math.abs(s.center[i * 3 + 1] - ly) > ey + Math.max(reach, s.half[i * 3 + 1])
                        || Math.abs(s.center[i * 3 + 2] - lz) > ez + Math.max(reach, s.half[i * 3 + 2])) continue;
                if (near == body.length) {
                    body = Arrays.copyOf(body, near * 2);
                    at = Arrays.copyOf(at, near * 6);
                    half = Arrays.copyOf(half, near * 6);
                    rot = Arrays.copyOf(rot, near * 18);
                    form = Arrays.copyOf(form, near * 2);
                }
                body[near] = b;
                form[near] = s.form(i);
                System.arraycopy(s.half, i * 3, half, near * 3, 3);
                for (int d = 0; d < 3; d++) {
                    at[near * 3 + d] = w.pos[b * 3 + d] + r[d * 3] * s.center[i * 3] + r[d * 3 + 1] * s.center[i * 3 + 1] + r[d * 3 + 2] * s.center[i * 3 + 2];
                    for (int c = 0; c < 3; c++)
                        rot[near * 9 + d * 3 + c] = s.rot == null ? r[d * 3 + c] : r[d * 3] * s.rot[i * 9 + c] + r[d * 3 + 1] * s.rot[i * 9 + 3 + c] + r[d * 3 + 2] * s.rot[i * 9 + 6 + c];
                }
                near++;
            }
        }
    }

    private Grid.Section last;
    private long lastKey;

    /** 一块布的点都挤在一两段里，记住上次那段。 */
    private boolean solid(Grid g, int x, int y, int z) {
        long k = (long) (x >> 4) << 42 ^ (long) (y >> 4 & 0x1FFFFF) << 21 ^ z >> 4 & 0x1FFFFF;
        if (last == null || k != lastKey) {
            last = g.section(x >> 4, y >> 4, z >> 4);
            lastKey = k;
        }
        return last != null && (last.rows[(y & 15) << 4 | z & 15] >>> (x & 15) & 1) != 0;
    }

    private final float[] n3 = new float[3];

    /** 小球和一个盒子（或凸体）：推出来，按两边的轻重分，摩擦最多抵掉横着滑的那一点。 */
    private void touch(World w, int i, int k, float h, float back) {
        int o = i * 3, m = k * 9, b = body[k], v = b * 8;
        if (pin[i] == b) return;
        // 物体在这一小段里的位置，不然快的东西一步就穿过去了
        double mx = w.vel[v] * back, my = w.vel[v + 1] * back, mz = w.vel[v + 2] * back;
        double x = pos[o] - at[k * 3] - mx, y = pos[o + 1] - at[k * 3 + 1] - my, z = pos[o + 2] - at[k * 3 + 2] - mz;
        float a = (float) (rot[m] * x + rot[m + 3] * y + rot[m + 6] * z), c = (float) (rot[m + 1] * x + rot[m + 4] * y + rot[m + 7] * z), e = (float) (rot[m + 2] * x + rot[m + 5] * y + rot[m + 8] * z);
        float hx = half[k * 3], hy = half[k * 3 + 1], hz = half[k * 3 + 2];
        if (Math.abs(a) > hx + radius || Math.abs(c) > hy + radius || Math.abs(e) > hz + radius) return;
        float d = form[k] != null ? solid(form[k], a, c, e) : box(a, c, e, hx, hy, hz);
        boolean entered = false;
        if (d < 0 && form[k] == null) {   // 整个球心都进去了：从进来的那一面出去，不找最近的，不然绷紧的布会从旁边挤过去
            double u = was[o] - at[k * 3] - mx + w.vel[v] * h, q = was[o + 1] - at[k * 3 + 1] - my + w.vel[v + 1] * h, r = was[o + 2] - at[k * 3 + 2] - mz + w.vel[v + 2] * h;
            float pa = (float) (rot[m] * u + rot[m + 3] * q + rot[m + 6] * r), pc = (float) (rot[m + 1] * u + rot[m + 4] * q + rot[m + 7] * r), pe = (float) (rot[m + 2] * u + rot[m + 5] * q + rot[m + 8] * r);
            float ox = Math.abs(pa) - hx, oy = Math.abs(pc) - hy, oz = Math.abs(pe) - hz, most = Math.max(ox, Math.max(oy, oz));
            if (most > 0) {
                n3[0] = n3[1] = n3[2] = 0;
                if (most == ox) d = Math.abs(a * (n3[0] = Math.signum(pa)) - hx) * -1;
                else if (most == oy) d = Math.abs(c * (n3[1] = Math.signum(pc)) - hy) * -1;
                else d = Math.abs(e * (n3[2] = Math.signum(pe)) - hz) * -1;
                entered = true;
            }
        }
        if (d >= radius) return;
        float nx = rot[m] * n3[0] + rot[m + 1] * n3[1] + rot[m + 2] * n3[2], ny = rot[m + 3] * n3[0] + rot[m + 4] * n3[1] + rot[m + 5] * n3[2], nz = rot[m + 6] * n3[0] + rot[m + 7] * n3[1] + rot[m + 8] * n3[2];
        float deep = entered ? radius - d : Math.min(radius - d, 0.1F + (Math.abs(w.vel[v]) + Math.abs(w.vel[v + 1]) + Math.abs(w.vel[v + 2])) * h);   // 一段最多推这么多，掉进去的慢慢出来
        double rx = pos[o] - w.pos[b * 3] - mx, ry = pos[o + 1] - w.pos[b * 3 + 1] - my, rz = pos[o + 2] - w.pos[b * 3 + 2] - mz;
        float share = inv[i] / (inv[i] + w.ease(b, rx, ry, rz, nx, ny, nz));
        // 相对物体表面横着滑了多少
        double sx = pos[o] - was[o] - (w.vel[v] + w.vel[v + 4] * rz - w.vel[v + 5] * ry) * h, sy = pos[o + 1] - was[o + 1] - (w.vel[v + 1] + w.vel[v + 5] * rx - w.vel[v + 3] * rz) * h,
                sz = pos[o + 2] - was[o + 2] - (w.vel[v + 2] + w.vel[v + 3] * ry - w.vel[v + 4] * rx) * h;
        double in = sx * nx + sy * ny + sz * nz;
        sx -= in * nx; sy -= in * ny; sz -= in * nz;
        double slid = Math.sqrt(sx * sx + sy * sy + sz * sz), stop = slid < 1e-9 ? 0 : Math.min(1, friction * deep / slid);
        double px = (nx * deep - sx * stop) * share, py = (ny * deep - sy * stop) * share, pz = (nz * deep - sz * stop) * share;
        pos[o] += px;
        pos[o + 1] += py;
        pos[o + 2] += pz;
        double j = mass[i] / h;
        w.shove(b, -px * j, -py * j, -pz * j, pos[o], pos[o + 1], pos[o + 2], h * PIECES);
    }

    /** 离盒子表面多远，在里面是负的；n3 是最近那一面朝外的方向。 */
    private float box(float x, float y, float z, float hx, float hy, float hz) {
        float a = Math.max(0, Math.abs(x) - hx), b = Math.max(0, Math.abs(y) - hy), c = Math.max(0, Math.abs(z) - hz), l = a * a + b * b + c * c;
        n3[0] = n3[1] = n3[2] = 0;
        if (l > 1e-12F) {
            l = (float) Math.sqrt(l);
            n3[0] = Math.copySign(a / l, x);
            n3[1] = Math.copySign(b / l, y);
            n3[2] = Math.copySign(c / l, z);
            return l;
        }
        float u = hx - Math.abs(x), v = hy - Math.abs(y), w = hz - Math.abs(z);
        if (u <= v && u <= w) n3[0] = Math.copySign(1, x);
        else if (v <= w) n3[1] = Math.copySign(1, y);
        else n3[2] = Math.copySign(1, z);
        return -Math.min(u, Math.min(v, w));
    }

    /** 同上，球、胶囊、凸包。 */
    private float solid(Form f, float x, float y, float z) {
        if (f.v.length > 6) {
            float best = -Float.MAX_VALUE;
            for (int i = 0; i < f.planes.length; i += 4) {
                float d = f.planes[i] * x + f.planes[i + 1] * y + f.planes[i + 2] * z - f.planes[i + 3];
                if (d <= best) continue;
                best = d;
                n3[0] = f.planes[i];
                n3[1] = f.planes[i + 1];
                n3[2] = f.planes[i + 2];
            }
            return best - f.round;
        }
        float ax = f.v[0], ay = f.v[1], az = f.v[2];
        if (f.v.length == 6) {
            float ux = f.v[3] - ax, uy = f.v[4] - ay, uz = f.v[5] - az, t = Math.clamp(((x - ax) * ux + (y - ay) * uy + (z - az) * uz) / (ux * ux + uy * uy + uz * uz), 0, 1);
            ax += ux * t; ay += uy * t; az += uz * t;
        }
        x -= ax; y -= ay; z -= az;
        float l = (float) Math.sqrt(x * x + y * y + z * z);
        n3[0] = l < 1e-6F ? 0 : x / l;
        n3[1] = l < 1e-6F ? 1 : y / l;
        n3[2] = l < 1e-6F ? 0 : z / l;
        return l - f.round;
    }

    /** 整格的地形。半砖、楼梯在求解器里是不动的物体，走 {@link #touch}。 */
    private void ground(World w, int i) {
        int o = i * 3;
        Grid g = w.terrain;
        for (int pass = 0; pass < 3; pass++) {
            double x = pos[o], y = pos[o + 1], z = pos[o + 2];
            int x0 = (int) Math.floor(x - radius), x1 = (int) Math.floor(x + radius), y0 = (int) Math.floor(y - radius), y1 = (int) Math.floor(y + radius), z0 = (int) Math.floor(z - radius), z1 = (int) Math.floor(z + radius);
            float best = 0, nx = 0, ny = 0, nz = 0;
            int hx = 0, hy = 0, hz = 0;
            for (int cy = y0; cy <= y1; cy++) for (int cz = z0; cz <= z1; cz++) for (int cx = x0; cx <= x1; cx++) {
                if (!solid(g, cx, cy, cz)) continue;
                float d = box((float) (x - cx - 0.5), (float) (y - cy - 0.5), (float) (z - cz - 0.5), 0.5F, 0.5F, 0.5F);
                if (d < 0) d = out(g, cx, cy, cz, was[o], was[o + 1], was[o + 2], x, y, z);   // 整个球心都进去了：从来的那边、露在外面的面出去
                if (radius - d <= best) continue;
                best = radius - d;
                nx = n3[0]; ny = n3[1]; nz = n3[2];
                hx = cx; hy = cy; hz = cz;
            }
            if (best <= 0) return;
            float grip = g.friction(hx, hy, hz), mu = (float) Math.sqrt(friction * (grip < 0 ? w.terrainFriction : grip));
            double sx = x - was[o], sy = y - was[o + 1], sz = z - was[o + 2], in = sx * nx + sy * ny + sz * nz;
            sx -= in * nx; sy -= in * ny; sz -= in * nz;
            double slid = Math.sqrt(sx * sx + sy * sy + sz * sz), stop = slid < 1e-9 ? 0 : Math.min(1, mu * best / slid);
            pos[o] += nx * best - sx * stop;
            pos[o + 1] += ny * best - sy * stop;
            pos[o + 2] += nz * best - sz * stop;
        }
    }

    private float out(Grid g, int cx, int cy, int cz, double fx, double fy, double fz, double x, double y, double z) {
        double best = Double.MAX_VALUE;
        float deep = 0;
        n3[0] = n3[2] = 0;
        n3[1] = 1;
        for (int f = 0; f < 6; f++) {
            int d = f / 2, s = f % 2 == 0 ? 1 : -1;
            if (g.solid(cx + (d == 0 ? s : 0), cy + (d == 1 ? s : 0), cz + (d == 2 ? s : 0))) continue;
            double from = d == 0 ? fx - cx : d == 1 ? fy - cy : fz - cz, now = d == 0 ? x - cx : d == 1 ? y - cy : z - cz;
            double go = s > 0 ? 1 - now : now, was = s > 0 ? 1 - from : from, cost = go + Math.max(0, was) * 4;   // 原来就在那一面外边的优先
            if (cost >= best) continue;
            best = cost;
            deep = (float) go;
            n3[0] = n3[1] = n3[2] = 0;
            n3[d] = s;
        }
        return -deep;
    }
}

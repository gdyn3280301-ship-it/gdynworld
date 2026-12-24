package com.gaodynasty.gdynworld.internal.client.fx.emitter;

import com.gaodynasty.gdynworld.internal.fx.EmitterSpec;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 一个发射器的粒子。每个粒子只有一条出生记录，之后在哪由公式按时间直接算（{@link #at}），
 * 着色器 {@code shaders/pass/emitter.vsh} 里是同一条公式，所以显卡版和处理器版画出来一样。
 * 只有撞上方块时才改记录。随机数全由种子和第几个粒子决定，几台电脑算出来的相同。不碰 Minecraft，能离线测。
 */
public final class EmitterSim {
    /** 每条记录：位置3、这一段从何时开始 | 速度3、随机数 | 出生时间、寿命、光照、停住没有。 */
    static final int STRIDE = 12;
    private static final double STEP = 0.05;

    /** 某个位置挡不挡粒子，相对发射器的原点。 */
    public interface Blocks { boolean solid(float x, float y, float z); }

    final EmitterSpec spec;
    private final long seed;
    /** 喷多久，小于 0 是一直喷。 */
    private final double seconds;
    final int capacity;
    final float[] data;
    private double now = -1, stepped;
    /** 记录里的时间都减去了这么多，放很久也不丢精度。 */
    private double base;
    private long born;
    private int bursts, cursor, live;
    /** 满的时候，最早什么时候空出一格。 */
    private double roomAt;
    /** 从哪条到哪条改过，要重新传给显卡。 */
    int dirtyFrom = Integer.MAX_VALUE, dirtyTo;

    private final Vector3f from = new Vector3f(), to = new Vector3f(), end = new Vector3f(), p = new Vector3f(), v = new Vector3f(), next = new Vector3f();
    private final Quaternionf turn = new Quaternionf();
    private float halfWidth = 0.3f, height = 1.8f;
    /** 出生时的光照：方块光 + 天光 × 16，各 0..15。 */
    public float light = 240;
    /** 只生这么多（0..1），画质降档用。 */
    public float keep = 1;

    public EmitterSim(EmitterSpec spec, long seed, double seconds) {
        this.spec = spec;
        this.seed = seed;
        this.seconds = seconds;
        double most = spec.burst() * (seconds < 0 ? Math.ceil(spec.lifeMax()) + 1 : 1) + spec.rate() * (seconds < 0 ? spec.lifeMax() : Math.min(seconds, spec.lifeMax())) + 2;
        capacity = (int) Math.clamp(Math.ceil(most), 1, spec.max());
        data = new float[capacity * STRIDE];
        for (int i = 0; i < capacity; i++) data[i * STRIDE + 8] = -1e6f;
    }

    /** 发射口现在在哪、朝哪；线的另一头；贴着的实体有多大。 */
    public void place(Vector3f position, Vector3f direction, Vector3f lineEnd, float halfWidth, float height) {
        to.set(position);
        end.set(lineEnd);
        this.halfWidth = halfWidth;
        this.height = height;
        if (direction.lengthSquared() > 1e-6f) turn.rotationTo(new Vector3f(0, 1, 0), new Vector3f(direction).normalize());
        if (now < 0) from.set(to);
    }

    /** 0..1 的随机数，只看种子、第几个粒子、第几次用。 */
    private float random(long n, int use) {
        long z = seed + n * 0x9E3779B97F4A7C15L + use * 0xD1B54A32D192ED03L;
        z = (z ^ z >>> 30) * 0xBF58476D1CE4E5B9L;
        z = (z ^ z >>> 27) * 0x94D049BB133111EBL;
        return ((z ^ z >>> 31) >>> 40) / (float) (1 << 24);
    }

    public double time() { return Math.max(0, now); }

    /** 和记录里的时间一个起点。 */
    float clock() { return (float) (time() - base); }

    /** 走到 {@code time} 秒。中间漏掉的粒子补上，早就死了的不补。 */
    public void advance(double time, Blocks blocks) {
        if (time < now) return;
        double before = Math.max(0, now);
        boolean first = now < 0;
        now = time;
        if (time - base > 1024) {
            float back = (float) (Math.floor(time) - 512 - base);
            base += back;
            for (int i = 0; i < capacity; i++) {
                data[i * STRIDE + 3] -= back;
                data[i * STRIDE + 8] -= back;
            }
            dirtyFrom = 0;
            dirtyTo = capacity;
        }
        double stop = seconds < 0 ? time : Math.min(time, seconds), period = Math.max(1, seconds);
        if (spec.burst() > 0) {
            if (first && seconds < 0) bursts = (int) Math.max(0, (time - spec.lifeMax()) / period);
            for (; bursts == 0 || seconds < 0 && bursts * period <= stop; bursts++) {
                double at = bursts * period;
                if (at + spec.lifeMax() >= time) for (int i = 0; i < spec.burst(); i++) birth(-1 - (long) bursts * EmitterSpec.MAX - i, at, before, time);
            }
        }
        if (spec.rate() > 0) {
            born = Math.max(born, (long) ((time - spec.lifeMax()) * spec.rate()));
            for (; born / (double) spec.rate() <= stop; born++) birth(born, born / (double) spec.rate(), before, time);
        }
        if (spec.collide() != EmitterSpec.Collide.NONE && blocks != null) {
            stepped = Math.max(stepped, time - 0.5);   // 卡了很久就不逐步补了
            while (stepped + STEP <= time) {
                collide((float) (stepped - base), (float) (stepped + STEP - base), blocks);
                stepped += STEP;
            }
        }
        from.set(to);
        live = 0;
        for (int i = 0; i < capacity; i++) if (alive(i, (float) (time - base))) live++;
    }

    boolean alive(int i, float t) {
        float age = t - data[i * STRIDE + 8];
        return age >= 0 && age < data[i * STRIDE + 9];
    }

    public int live() { return live; }

    /** 不再喷，且最后一个也没了。 */
    public boolean done() { return seconds >= 0 && now > seconds && live == 0; }

    private void birth(long n, double at, double before, double time) {
        if (random(n, 9) >= keep) return;
        float life = mix(spec.lifeMin(), spec.lifeMax(), random(n, 0));
        if (at + life < time || at < roomAt) return;
        int slot = -1;
        double room = Double.MAX_VALUE;
        for (int i = 0; i < capacity && slot < 0; i++) {
            int s = (cursor + i) % capacity;
            // 这一格的粒子到新的出生时已经没了才能用
            double end = base + data[s * STRIDE + 8] + data[s * STRIDE + 9];
            if (end <= at) slot = s;
            else room = Math.min(room, end);
        }
        if (slot < 0) {   // 满了就不生，不去挤掉还活着的
            roomAt = room;
            return;
        }
        cursor = (slot + 1) % capacity;
        shape(n);
        turn.transform(p);
        turn.transform(v);
        if (spec.shape() == EmitterSpec.Shape.LINE) p.set(end).sub(to).mul(random(n, 7));
        else if (spec.shape() == EmitterSpec.Shape.SURFACE) surface(n);
        float k = time > before ? (float) Math.clamp((at - before) / (time - before), 0, 1) : 1;
        if (!spec.local()) p.add(mix(from.x, to.x, k), mix(from.y, to.y, k), mix(from.z, to.z, k));
        v.mul(mix(spec.speedMin(), spec.speedMax(), random(n, 4)));
        int o = slot * STRIDE;
        data[o] = p.x;
        data[o + 1] = p.y;
        data[o + 2] = p.z;
        data[o + 3] = data[o + 8] = (float) (at - base);
        data[o + 4] = v.x;
        data[o + 5] = v.y;
        data[o + 6] = v.z;
        data[o + 7] = random(n, 5);
        data[o + 9] = life;
        data[o + 10] = light;
        data[o + 11] = 0;
        touch(slot);
    }

    private void touch(int slot) {
        dirtyFrom = Math.min(dirtyFrom, slot);
        dirtyTo = Math.max(dirtyTo, slot + 1);
    }

    static float mix(float a, float b, float t) { return a + (b - a) * t; }

    /** 单位球面上一点，存进 v。 */
    private void sphere(float a, float b) {
        float y = a * 2 - 1, r = (float) Math.sqrt(Math.max(0, 1 - y * y)), w = b * 6.2831855f;
        v.set(r * (float) Math.cos(w), y, r * (float) Math.sin(w));
    }

    /** 在朝上的发射口里取一点 p 和一个方向 v。 */
    private void shape(long n) {
        float a = random(n, 1), b = random(n, 2), c = random(n, 3), w = b * 6.2831855f;
        p.zero();
        switch (spec.shape()) {
            case POINT, LINE, SURFACE -> sphere(a, b);
            case SPHERE, HEMISPHERE -> {
                sphere(a, b);
                if (spec.shape() == EmitterSpec.Shape.HEMISPHERE) v.y = Math.abs(v.y);
                p.set(v).mul(spec.radius() * (spec.shell() ? 1 : (float) Math.cbrt(c)));
            }
            case CONE -> {
                float r = spec.radius() * (spec.shell() ? 1 : (float) Math.sqrt(a));
                p.set(r * (float) Math.cos(w), 0, r * (float) Math.sin(w));
                // 在圆锥里按立体角均匀取方向
                float cos = 1 - random(n, 6) * (1 - (float) Math.cos(spec.angle())), sin = (float) Math.sqrt(Math.max(0, 1 - cos * cos)), h = c * 6.2831855f;
                v.set(sin * (float) Math.cos(h), cos, sin * (float) Math.sin(h));
            }
            case RING -> {
                v.set((float) Math.cos(w), 0, (float) Math.sin(w));
                p.set(v).mul(spec.radius());
            }
            case BOX -> {
                p.set((a - 0.5f) * spec.sizeX(), (b - 0.5f) * spec.sizeY(), (c - 0.5f) * spec.sizeZ());
                if (spec.shell()) switch ((int) (random(n, 6) * 6)) {
                    case 0 -> p.x = spec.sizeX() / 2;
                    case 1 -> p.x = -spec.sizeX() / 2;
                    case 2 -> p.y = spec.sizeY() / 2;
                    case 3 -> p.y = -spec.sizeY() / 2;
                    case 4 -> p.z = spec.sizeZ() / 2;
                    default -> p.z = -spec.sizeZ() / 2;
                }
                v.set(0, 1, 0);
            }
        }
    }

    /** 实体碰撞箱的表面，往外飞。发射口在脚下。 */
    private void surface(long n) {
        float a = random(n, 1), b = random(n, 2), side = 8 * halfWidth * height, top = 4 * halfWidth * halfWidth, pick = random(n, 6) * (side + top);
        if (pick < top) {
            p.set((a * 2 - 1) * halfWidth, height, (b * 2 - 1) * halfWidth);
            v.set(0, 1, 0);
            return;
        }
        float s = (a * 2 - 1) * halfWidth, y = b * height;
        switch ((int) ((pick - top) / Math.max(1e-6f, side) * 4)) {
            case 0 -> { p.set(halfWidth, y, s); v.set(1, 0, 0); }
            case 1 -> { p.set(-halfWidth, y, s); v.set(-1, 0, 0); }
            case 2 -> { p.set(s, y, halfWidth); v.set(0, 0, 1); }
            default -> { p.set(s, y, -halfWidth); v.set(0, 0, -1); }
        }
    }

    /** 第 i 个粒子在 t 秒的位置。改这里要同时改 emitter.vsh。 */
    void at(int i, float t, Vector3f out) {
        int o = i * STRIDE;
        out.set(data[o], data[o + 1], data[o + 2]);
        if (data[o + 11] != 0) return;
        float s = Math.max(0, t - data[o + 3]), k = spec.drag(), g = spec.gravity(), glide, fall;
        if (k > 0.01f) {
            glide = (1 - (float) Math.exp(-k * s)) / k;
            fall = g * (s - glide) / k;
        } else {
            glide = s;
            fall = 0.5f * g * s * s;
        }
        out.add(data[o + 4] * glide, data[o + 5] * glide + fall, data[o + 6] * glide);
        if (spec.turbulence() > 0) {
            float r = data[o + 7], b = data[o + 3] - data[o + 8], a = b + s;
            out.add(sway(a, r, 0) - sway(b, r, 0), sway(a, r, 1) - sway(b, r, 1), sway(a, r, 2) - sway(b, r, 2));
        }
    }

    /** 第 i 个粒子在 t 秒的速度，不算湍流。 */
    void velocity(int i, float t, Vector3f out) {
        int o = i * STRIDE;
        out.zero();
        if (data[o + 11] != 0) return;
        float s = Math.max(0, t - data[o + 3]), k = spec.drag(), slow = (float) Math.exp(-k * s);
        out.set(data[o + 4] * slow, data[o + 5] * slow + spec.gravity() * (k > 0.01f ? (1 - slow) / k : s), data[o + 6] * slow);
    }

    private float sway(float t, float r, int axis) {
        float q = r * 6.2831855f * (1 + axis * 7);
        return spec.turbulence() * 0.5f * ((float) Math.sin(t * (1.7f + axis * 0.6f) + q) + 0.5f * (float) Math.sin(t * (4.1f - axis * 0.7f) + q * 3));
    }

    private void collide(float a, float b, Blocks world) {
        Blocks blocks = spec.local() ? (x, y, z) -> world.solid(x + to.x, y + to.y, z + to.z) : world;
        for (int i = 0; i < capacity; i++) {
            int o = i * STRIDE;
            if (data[o + 11] != 0 || !alive(i, b)) continue;
            float t0 = Math.max(a, data[o + 3]);
            if (b - t0 < 1e-4f) continue;
            at(i, t0, p);
            at(i, b, next);
            if (!blocks.solid(next.x, next.y, next.z)) continue;
            if (blocks.solid(p.x, p.y, p.z)) continue;   // 本来就在方块里面生的，随它去
            touch(i);
            if (spec.collide() == EmitterSpec.Collide.DIE) {
                data[o + 9] = b - data[o + 8];
                continue;
            }
            float vx = (next.x - p.x) / (b - t0), vy = (next.y - p.y) / (b - t0), vz = (next.z - p.z) / (b - t0);
            boolean hx = blocks.solid(next.x, p.y, p.z), hy = blocks.solid(p.x, next.y, p.z), hz = blocks.solid(p.x, p.y, next.z);
            if (!hx && !hy && !hz) hx = hy = hz = true;   // 正好撞角
            float back = -spec.bounce(), rub = 0.8f;
            vx *= hx ? back : rub;
            vy *= hy ? back : rub;
            vz *= hz ? back : rub;
            data[o] = p.x;
            data[o + 1] = p.y;
            data[o + 2] = p.z;
            data[o + 3] = b;
            data[o + 4] = vx;
            data[o + 5] = vy;
            data[o + 6] = vz;
            if (spec.collide() == EmitterSpec.Collide.STOP || hy && vx * vx + vy * vy + vz * vz < 0.15f) data[o + 11] = 1;
        }
    }
}

package com.gaodynasty.gdynworld.internal.physics.solver;

import java.util.Arrays;

/**
 * 方块占用位图。地形和方块船共用：每 16×16×16 一段，一格一位（沿 X 一行 16 位，按 y、z 排）。
 * 改一格只动一位；船（{@code massive}）另外记每格质量，并把实心格合并成大盒子，只重算改动的那一段。
 * 求解期间只读。
 */
public final class Grid {
    /** Opaque identity. Dereferenced exclusively by the main thread. */
    public Object owner;
    static final int BIAS = 1 << 20;

    static final class Section {
        final int x, y, z;
        final short[] rows = new short[256];
        float[] mass;
        Bearing[] bearings;
        short[] permeable;
        int mediaCount;
        it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<Pressure.Packing> packing;
        Pressure.Cell[] loads;
        int count;
        boolean dirty = true;
        /** 合并后的盒子：每个 6 个数，格子坐标的最小角和最大角。 */
        float[] boxes = new float[0];
        /** 每个盒子哪几面被整面盖住（位 0～5：-x +x -y +y -z +z）。 */
        int[] covered = new int[0];
        /** 每格的摩擦（百分之一）和弹性（百分之一），0 = 用默认的。整段都是默认就不建。 */
        byte[] grip, bounce;

        Section(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    /** 段坐标到段的开放寻址表。 */
    private long[] keys = new long[64];
    private Section[] table = new Section[64];
    private final boolean massive;
    int version;
    private int cells;
    // 质量矩（格子坐标，double 累加，改一格是常数时间）
    private double m, mx, my, mz, mxx, myy, mzz, mxy, mxz, myz;
    /** 有没有哪格的材质不是默认。 */
    boolean surfaced;
    int minX, minY, minZ, maxX = -1, maxY = -1, maxZ = -1;
    private Section[] list = new Section[0];
    private int used;

    public Grid(boolean massive) {
        this.massive = massive;
    }

    private static long key(int sx, int sy, int sz) {
        return (sx + (long) BIAS * 2 & 0x3FFFFFL) << 42 | (sz + (long) BIAS * 2 & 0x3FFFFFL) << 20 | sy + 0x80000 & 0xFFFFF;
    }

    Section section(int sx, int sy, int sz) {
        return table[slot(key(sx, sy, sz))];
    }

    private int slot(long k) {
        int m = table.length - 1, h = (int) (k * 0x9E3779B97F4A7C15L >>> 40) & m;
        while (table[h] != null && keys[h] != k) h = h + 1 & m;
        return h;
    }

    private void store(Section s) {
        if ((used + 1) * 2 > table.length) {
            keys = new long[table.length * 2];
            table = new Section[table.length * 2];
            for (int i = 0; i < used; i++) put(list[i]);
        }
        put(s);
        if (used == list.length) list = Arrays.copyOf(list, massive ? used+1 : Math.max(16, used*2));
        list[used++] = s;
    }

    /** Drop expired terrain snapshots between jobs, including pressure and surface data.
     * Rebuild the open-addressed index once for the entire sweep, preserving section order. */
    public void retainTerrain(SectionFilter filter) {
        if (massive) throw new IllegalStateException();
        int n = 0;
        for (int i = 0; i < used; i++) {
            Section s = list[i];
            if (filter.keep(s.x, s.y, s.z)) list[n++] = s;
            else {
                cells -= s.count;
                mediaCount -= s.mediaCount;
                hasMedia = mediaCount>0;
            }
        }
        if (n == used) return;
        Arrays.fill(list, n, used, null);
        used = n;
        if (list.length > Math.max(64, n*4)) list = Arrays.copyOf(list, n*2);
        int capacity = 64;
        while (capacity < n * 2) capacity <<= 1;
        if (capacity < table.length / 2) {
            keys = new long[capacity];
            table = new Section[capacity];
        } else Arrays.fill(table, null);
        surfaced = false;
        for (int i = 0; i < used; i++) {
            Section s = list[i];
            put(s);
            surfaced |= s.grip != null || s.bounce != null;
        }
        if (cells == 0) { minX = minY = minZ = 0; maxX = maxY = maxZ = -1; }
        version++;
    }

    @FunctionalInterface
    public interface SectionFilter { boolean keep(int x, int y, int z); }

    private void put(Section s) {
        long k = key(s.x, s.y, s.z);
        int h = slot(k);
        keys[h] = k;
        table[h] = s;
    }

    public boolean solid(int x, int y, int z) {
        Section s = section(x >> 4, y >> 4, z >> 4);
        return s != null && (s.rows[(y & 15) << 4 | z & 15] >>> (x & 15) & 1) != 0;
    }

    /** 这一格的摩擦和弹性。{@code friction < 0} = 改回默认。 */
    public void surface(int x, int y, int z, float friction, float bounce) {
        Section s = section(x >> 4, y >> 4, z >> 4);
        if (s == null || s.grip == null && friction < 0) return;
        if (s.grip == null) {
            s.grip = new byte[4096];
            s.bounce = new byte[4096];
            surfaced = true;
        }
        int i = (y & 15) << 8 | (z & 15) << 4 | x & 15;
        s.grip[i] = (byte) (friction < 0 ? 0 : 1 + Math.min(254, Math.round(friction * 100)));
        s.bounce[i] = (byte) (friction < 0 ? 0 : Math.round(bounce * 100));
    }

    /** 没有特别写过的是 -1。 */
    float friction(int x, int y, int z) {
        Section s = section(x >> 4, y >> 4, z >> 4);
        if (s == null || s.grip == null) return -1;
        return ((s.grip[(y & 15) << 8 | (z & 15) << 4 | x & 15] & 0xFF) - 1) / 100F;
    }

    float bounce(int x, int y, int z) {
        Section s = section(x >> 4, y >> 4, z >> 4);
        return s == null || s.bounce == null ? 0 : s.bounce[(y & 15) << 8 | (z & 15) << 4 | x & 15] / 100F;
    }

    /** The token identifies the source state and is never dereferenced on solver threads. */
    private int mediaCount;
    boolean hasMedia;
    public boolean hasMedia() { return hasMedia; }
    public boolean hasBearing(int x,int y,int z) {
        Section section = loaded(x,y,z);
        return section!=null && section.bearings[(y&15)<<8 | (z&15)<<4 | x&15]!=null;
    }
    public record Bearing(float force, float drag, Object token, float unsupported, boolean brittle,
                          com.gaodynasty.gdynworld.api.physics.Penetration medium) {
        public Bearing(float force, float drag, Object token, float unsupported, boolean brittle) {
            this(force,drag,token,unsupported,brittle,null);
        }
        public Bearing(float force, float drag, Object token, float unsupported) {
            this(force,drag,token,unsupported,false);
        }
    }

    public void bearing(int x, int y, int z, Bearing value) {
        Section s = section(x >> 4, y >> 4, z >> 4);
        if (s == null) {
            if (value == null) return;
            store(s = new Section(x >> 4, y >> 4, z >> 4));
        }
        if (value == null && s.bearings == null) return;
        if (s.bearings == null) {
            s.bearings = new Bearing[4096];

        }
        int i = (y & 15) << 8 | (z & 15) << 4 | x & 15;
        if (value != null && value.medium() != null) {
            if (s.bearings[i] == null || s.bearings[i].medium() == null) {
                mediaCount++;
                s.mediaCount++;
                hasMedia = true;
            }
            if (s.permeable == null) s.permeable = new short[256];
            s.permeable[i>>4] |= (short)(1 << (i&15));
        } else if (s.bearings[i] != null && s.bearings[i].medium()!=null) {
            s.permeable[i>>4] &= ~(1 << (i&15));
            if (--s.mediaCount==0) { s.permeable=null; s.packing=null; }
            hasMedia = --mediaCount>0;
        }
        if (s.packing != null && !java.util.Objects.equals(value,s.bearings[i])) s.packing.remove(i);
        s.bearings[i] = value;
    }

    Section loaded(int x, int y, int z) {
        Section s = section(x >> 4, y >> 4, z >> 4);
        return s == null || s.bearings == null ? null : s;
    }

    public int cells() {
        return cells;
    }

    public void set(int x, int y, int z, boolean solid) {
        set(x, y, z, solid ? 1 : 0);
    }

    /** {@code mass <= 0} 是挖掉。地形的质量没有意义，只看实不实心。 */
    public void set(int x, int y, int z, double mass) {
        Section s = section(x >> 4, y >> 4, z >> 4);
        if (s == null) {
            if (mass <= 0) return;
            s = new Section(x >> 4, y >> 4, z >> 4);
            store(s);
        }
        int row = (y & 15) << 4 | z & 15, bit = 1 << (x & 15);
        boolean was = (s.rows[row] & bit) != 0, now = mass > 0;
        if (massive) {
            if (s.mass == null) s.mass = new float[4096];
            int i = row << 4 | x & 15;
            moment(x, y, z, (float) Math.max(0, mass) - s.mass[i]);
            s.mass[i] = (float) Math.max(0, mass);
        }
        if (was == now) {
            if (massive && now) version++;
            return;
        }
        if (!now && s.bearings != null) bearing(x,y,z,null);
        s.rows[row] ^= (short) bit;
        s.count += now ? 1 : -1;
        cells += now ? 1 : -1;
        version++;
        s.dirty = true;
        // 贴着段边界时，邻段的「哪面被盖住」也变了
        if (massive) {
            touch(x - 1, y, z); touch(x + 1, y, z); touch(x, y - 1, z);
            touch(x, y + 1, z); touch(x, y, z - 1); touch(x, y, z + 1);
        }
        if (now) {
            if (cells == 1) {
                minX = maxX = x; minY = maxY = y; minZ = maxZ = z;
            } else {
                minX = Math.min(minX, x); maxX = Math.max(maxX, x);
                minY = Math.min(minY, y); maxY = Math.max(maxY, y);
                minZ = Math.min(minZ, z); maxZ = Math.max(maxZ, z);
            }
        }
    }

    private void touch(int x, int y, int z) {
        Section s = section(x >> 4, y >> 4, z >> 4);
        if (s != null) s.dirty = true;
    }

    private void moment(int ix, int iy, int iz, double d) {
        double x = ix + 0.5, y = iy + 0.5, z = iz + 0.5;
        m += d; mx += d * x; my += d * y; mz += d * z;
        mxx += d * x * x; myy += d * y * y; mzz += d * z * z;
        mxy += d * x * y; mxz += d * x * z; myz += d * y * z;
    }

    /** 这一格的质量，空的是 0。 */
    public double mass(int x, int y, int z) {
        Section s = section(x >> 4, y >> 4, z >> 4);
        return s == null || s.mass == null ? 0 : s.mass[(y & 15) << 8 | (z & 15) << 4 | x & 15];
    }

    double mass() {
        return m;
    }

    /** 质心（格子坐标）和绕质心的惯性张量 xx yy zz xy xz yz。 */
    void massData(double[] com, double[] inertia) {
        double x = mx / m, y = my / m, z = mz / m;
        com[0] = x; com[1] = y; com[2] = z;
        double xx = mxx - m * x * x, yy = myy - m * y * y, zz = mzz - m * z * z, own = m / 6;
        inertia[0] = yy + zz + own;
        inertia[1] = xx + zz + own;
        inertia[2] = xx + yy + own;
        inertia[3] = -(mxy - m * x * y);
        inertia[4] = -(mxz - m * x * z);
        inertia[5] = -(myz - m * y * z);
    }

    /** 从 x0 起最多 64 格的一行（位 i 是 x0+i）。 */
    long mediumRow(int x0, int n, int y, int z) {
        long out = 0;
        int row = (y & 15) << 4 | z & 15;
        for (int x = x0; x < x0+n;) {
            int in = x & 15, take = Math.min(16-in,x0+n-x);
            Section s = section(x>>4,y>>4,z>>4);
            if (s != null && s.permeable != null)
                out |= (long)((s.rows[row]&s.permeable[row]&65535) >>> in & (1<<take)-1) << (x-x0);
            x += take;
        }
        return out;
    }

    long row(int x0, int n, int y, int z) {
        long out = 0;
        int r = (y & 15) << 4 | z & 15;
        for (int x = x0; x < x0 + n; ) {
            int in = x & 15, take = Math.min(16 - in, x0 + n - x);
            Section s = section(x >> 4, y >> 4, z >> 4);
            if (s != null && s.count > 0) out |= (long) ((s.rows[r] & 0xFFFF) >>> in & (1 << take) - 1) << x - x0;
            x += take;
        }
        return out;
    }

    /** Same as {@link #row}, masking out yielding cells whose static bearing force is below {@code maxForce}. */
    long rowRigid(int x0, int n, int y, int z, float maxForce) {
        long out = 0;
        int r = (y & 15) << 4 | z & 15;
        int base = r << 4;
        for (int x = x0; x < x0 + n; ) {
            int in = x & 15, take = Math.min(16 - in, x0 + n - x);
            Section s = section(x >> 4, y >> 4, z >> 4);
            if (s != null && s.count > 0) {
                int bits = (s.rows[r] & 0xFFFF) >>> in & (1 << take) - 1;
                if (bits != 0 && s.bearings != null) {
                    int m = bits;
                    while (m != 0) {
                        int b = Integer.numberOfTrailingZeros(m);
                        Bearing mat = s.bearings[base | (in + b)];
                        if (mat != null && mat.force() < maxForce) bits &= ~(1 << b);
                        m &= m - 1;
                    }
                }
                out |= (long) bits << x - x0;
            }
            x += take;
        }
        return out;
    }

    Section[] parts() {
        return list.length == used ? list : Arrays.copyOf(list, used);
    }

    public interface Sink {
        void box(double x0, double y0, double z0, double x1, double y1, double z1);
    }

    /** 合并后的盒子（格子坐标）。求解器闲着的时候才能调。 */
    public void boxes(Sink out) {
        merge();
        for (Section s : parts()) for (int i = 0; i < s.boxes.length; i += 6)
            if (s.covered[i / 6] != 63) out.box(s.boxes[i], s.boxes[i + 1], s.boxes[i + 2], s.boxes[i + 3], s.boxes[i + 4], s.boxes[i + 5]);
    }

    /** 重算改过的段的合并盒子（求解前在单线程调）。 */
    void merge() {
        for (int kSection = 0; kSection < used; kSection++) {
            Section s = list[kSection];
            if (!s.dirty) continue;
            s.dirty = false;
            int x0 = s.x << 4, y0 = s.y << 4, z0 = s.z << 4;
            long[] rows = new long[256];
            for (int i = 0; i < 256; i++) rows[i] = s.rows[i] & 0xFFFFL;
            float[] b = new float[24];
            int n = 0;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
                long r;
                while ((r = rows[y << 4 | z]) != 0) {
                    int x = Long.numberOfTrailingZeros(r), w = Long.numberOfTrailingZeros(~(r >>> x));
                    long mask = (1L << w) - 1 << x;
                    int d = 1, h = 1;
                    while (z + d < 16 && (rows[y << 4 | z + d] & mask) == mask) d++;
                    grow:
                    while (y + h < 16) {
                        for (int k = 0; k < d; k++) if ((rows[y + h << 4 | z + k] & mask) != mask) break grow;
                        h++;
                    }
                    for (int j = 0; j < h; j++) for (int k = 0; k < d; k++) rows[y + j << 4 | z + k] &= ~mask;
                    if (n * 6 == b.length) b = Arrays.copyOf(b, b.length * 2);
                    int o = n++ * 6;
                    b[o] = x0 + x; b[o + 1] = y0 + y; b[o + 2] = z0 + z;
                    b[o + 3] = x0 + x + w; b[o + 4] = y0 + y + h; b[o + 5] = z0 + z + d;
                }
            }
            s.boxes = Arrays.copyOf(b, n * 6);
            s.covered = new int[n];
            for (int i = 0; i < n; i++) {
                int o = i * 6;
                s.covered[i] = covered((int) b[o], (int) b[o + 1], (int) b[o + 2], (int) b[o + 3], (int) b[o + 4], (int) b[o + 5]);
            }
        }
    }

    /** 哪几面外侧那一层全是实心的。 */
    private int covered(int x0, int y0, int z0, int x1, int y1, int z1) {
        int c = 0;
        if (full(x0 - 1, y0, z0, x0, y1, z1)) c |= 1;
        if (full(x1, y0, z0, x1 + 1, y1, z1)) c |= 2;
        if (full(x0, y0 - 1, z0, x1, y0, z1)) c |= 4;
        if (full(x0, y1, z0, x1, y1 + 1, z1)) c |= 8;
        if (full(x0, y0, z0 - 1, x1, y1, z0)) c |= 16;
        if (full(x0, y0, z1, x1, y1, z1 + 1)) c |= 32;
        return c;
    }

    private boolean full(int x0, int y0, int z0, int x1, int y1, int z1) {
        // 合并的盒子不跨段，外侧那一层也只在一个段里
        Section s = section(x0 >> 4, y0 >> 4, z0 >> 4);
        if (s == null || s.count == 0) return false;
        int mask = (1 << x1 - x0) - 1 << (x0 & 15);
        for (int y = y0; y < y1; y++) for (int z = z0; z < z1; z++) if ((s.rows[(y & 15) << 4 | z & 15] & mask) != mask) return false;
        return true;
    }
}

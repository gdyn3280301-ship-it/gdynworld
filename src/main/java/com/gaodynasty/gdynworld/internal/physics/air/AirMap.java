package com.gaodynasty.gdynworld.internal.physics.air;

import com.gaodynasty.gdynworld.internal.physics.space.PieceShape;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 一片方块里哪些空格围成了房间，造好就不变，后台造。坐标都是这一片自己的。
 * <p>一格沿某个轴看过去是满的，气和水就过不去那个轴：半砖挡上下，关着的门挡前后，栅栏什么都不挡。
 * 从外面往里灌两遍：水从低往高灌，要翻过沿才进得来的是「碗」；气从高往低灌，要往下绕才出得去的是「罩」。两样都不是的就是外面。
 */
public final class AirMap {
    /** 外框超过这么多格的不找房间。 */
    private static final int LIMIT = 3_000_000;

    /** 一小堆排水的东西：中心、体积、半高；受力算在哪一格方块上。 */
    record Lump(double x, double y, double z, double volume, double half, Vec3 anchor) {}

    /** 房间的一个口，几格合成一个。 */
    record Mouth(double x, double y, double z, double area) {}

    /** 朝外的一小片表面：中心、朝向、面积（斜面从几个方向都看得到，已经分摊过）。 */
    record Face(double x, double y, double z, double nx, double ny, double nz, double area, Vec3 anchor) {}

    /** 一格厚、两边都是外面空气的一整片，当机翼。{@code axis} 是法线。 */
    record Plate(int axis, List<Strip> strips) {}

    /** 其中一小块：面积，和它所在的那一行一列各有多长——长条的机身和伸出去的机翼差别就在这。 */
    record Strip(double x, double y, double z, double area, double lu, double lv, Vec3 anchor) {}

    static final class Room {
        /** 每一格 x y z 接着排。 */
        int[] cells;
        double volume, capacity;
        Vec3 center = Vec3.ZERO;
        List<Mouth> mouths = List.of();
        List<Lump> lumps = List.of();
        /** 存得住气的格子按高低分层，从最高一层往下：几格，中心。 */
        double[] layers = {};
        Vec3[] layerCenters = {};
        /** 水压在哪一格上。 */
        /** 后来破的洞一共多大。 */
        double torn;
        Vec3 floor = Vec3.ZERO, roof = Vec3.ZERO;
    }

    /** 造一张图要的东西，主线程抄出来的。 */
    public record Source(List<AABB> full, List<PieceShape.Loose> loose, long[] looseAt, LongOpenHashSet light, int up, @org.jetbrains.annotations.Nullable AirMap old) {
        public static Source of(PieceShape shape, int up, @org.jetbrains.annotations.Nullable AirMap old) {
            List<AABB> full = new ArrayList<>();
            shape.grid.boxes((a, b, c, d, e, f) -> full.add(new AABB(a, b, c, d, e, f)));
            return new Source(full, new ArrayList<>(shape.loose.values()), shape.loose.keySet().toLongArray(), shape.light.clone(), up, old);
        }
    }

    /** 哪一头朝上：0～5 对应 +x -x +y -y +z -z。 */
    final int up;
    final List<Room> rooms = new ArrayList<>();
    final List<Lump> hull = new ArrayList<>();
    final List<Face> faces = new ArrayList<>();
    private List<Face> cruise;

    // Parallel faces in uniform translational flow have identical pressure per unit area.
    // Their area-weighted centroid preserves both force and moment.
    List<Face> cruiseFaces() {
        if (cruise != null) return cruise;
        if (faces.size() < 32) return faces;
        double[][] sums = new double[6][4];
        var other = new ArrayList<Face>();
        for (Face f : faces) {
            int axis = Math.abs(f.nx) == 1 ? 0 : Math.abs(f.ny) == 1 ? 1 : Math.abs(f.nz) == 1 ? 2 : -1;
            if (axis < 0 || Math.abs(f.nx)+Math.abs(f.ny)+Math.abs(f.nz) != 1) {
                other.add(f);
                continue;
            }
            double[] s = sums[2*axis + (f.nx+f.ny+f.nz > 0 ? 1 : 0)];
            s[0] += f.x*f.area;
            s[1] += f.y*f.area;
            s[2] += f.z*f.area;
            s[3] += f.area;
        }
        for (int i=0; i<6; ++i) {
            double[] s = sums[i];
            double a = s[3], sign = (i&1)==0 ? -1 : 1;
            if (a > 0) other.add(new Face(s[0]/a,s[1]/a,s[2]/a,
                    i/2==0 ? sign : 0,i/2==1 ? sign : 0,i/2==2 ? sign : 0,a,null));
        }
        return cruise = other.size() < faces.size() ? List.copyOf(other) : faces;
    }
    final List<Plate> plates = new ArrayList<>();
    private int x0, y0, z0, sx, sy, sz;
    /** 每格是哪间，0 是没有，从 1 数。 */
    private short[] room = {};

    private AirMap(int up) {
        this.up = up;
    }

    public int rooms() {
        return rooms.size();
    }

    /** 这一间灌了这么多水，水面在世界里多高。 */
    public double level(int r, Pose pose, double water) {
        int[] c = rooms.get(r).cells;
        Vec3 o = pose.position(), n = normal(pose);
        int count = c.length / 3, skip = Math.max(1, count / 1500);
        double[] y = new double[(count + skip - 1) / skip];
        for (int i = 0; i < y.length; i++) y[i] = o.y + n.x * (c[i * skip * 3] + 0.5) + n.y * (c[i * skip * 3 + 1] + 0.5) + n.z * (c[i * skip * 3 + 2] + 0.5);
        double low = Double.MAX_VALUE, high = -Double.MAX_VALUE, share = Math.min(1, water / rooms.get(r).volume) * y.length;
        for (double v : y) {
            low = Math.min(low, v - 0.5);
            high = Math.max(high, v + 0.5);
        }
        for (int k = 0; k < 12; k++) {
            double mid = (low + high) / 2, in = 0;
            for (double v : y) in += Math.clamp(mid - v + 0.5, 0, 1);
            if (in < share) low = mid;
            else high = mid;
        }
        return (low + high) / 2;
    }

    /** 世界的上方在自己坐标里朝哪。 */
    private static Vec3 normal(Pose p) {
        return new Vec3(p.rotate(new Vec3(1, 0, 0)).y, p.rotate(new Vec3(0, 1, 0)).y, p.rotate(new Vec3(0, 0, 1)).y);
    }

    public interface Height {
        /** NaN 就不切。 */
        double at(double x, double z);
    }

    public interface Polygon {
        /** 世界的 x z 接着排，n 个角，从上往下看逆时针；最后多一个数是高度。 */
        void at(double[] points, int n);
    }

    /** 这一间在水平面上的截面，一格一片。 */
    public void slice(int r, Pose pose, Height height, Polygon out) {
        int[] c = rooms.get(r).cells;
        Vec3 o = pose.position(), ex = pose.rotate(new Vec3(1, 0, 0)), ey = pose.rotate(new Vec3(0, 1, 0)), ez = pose.rotate(new Vec3(0, 0, 1));
        double reach = (Math.abs(ex.y) + Math.abs(ey.y) + Math.abs(ez.y)) / 2;
        double[] p = new double[13], angle = new double[6];
        double[] cx = new double[8], cy = new double[8], cz = new double[8];
        for (int i = 0; i < c.length; i += 3) {
            double a = c[i] + 0.5, b = c[i + 1] + 0.5, e = c[i + 2] + 0.5;
            double x = o.x + ex.x * a + ey.x * b + ez.x * e, y = o.y + ex.y * a + ey.y * b + ez.y * e, z = o.z + ex.z * a + ey.z * b + ez.z * e, h = height.at(x, z);
            if (!(Math.abs(h - y) < reach)) continue;
            for (int k = 0; k < 8; k++) {
                double u = (k & 1) - 0.5, v = (k >> 1 & 1) - 0.5, w = (k >> 2) - 0.5;
                cx[k] = x + ex.x * u + ey.x * v + ez.x * w;
                cy[k] = y + ex.y * u + ey.y * v + ez.y * w - h;
                cz[k] = z + ex.z * u + ey.z * v + ez.z * w;
            }
            int n = 0;
            double mx = 0, mz = 0;
            for (int k = 0; k < 8; k++) for (int d = 1; d < 8; d <<= 1) {
                int to = k | d;
                if (to == k || cy[k] < 0 == cy[to] < 0 || n == 6) continue;
                double t = cy[k] / (cy[k] - cy[to]);
                mx += p[n * 2] = cx[k] + (cx[to] - cx[k]) * t;
                mz += p[n * 2 + 1] = cz[k] + (cz[to] - cz[k]) * t;
                n++;
            }
            if (n < 3) continue;
            mx /= n;
            mz /= n;
            for (int k = 0; k < n; k++) angle[k] = -Math.atan2(p[k * 2 + 1] - mz, p[k * 2] - mx);
            for (int k = 1; k < n; k++) for (int j = k; j > 0 && angle[j] < angle[j - 1]; j--) {
                double t = angle[j]; angle[j] = angle[j - 1]; angle[j - 1] = t;
                t = p[j * 2]; p[j * 2] = p[j * 2 - 2]; p[j * 2 - 2] = t;
                t = p[j * 2 + 1]; p[j * 2 + 1] = p[j * 2 - 1]; p[j * 2 - 1] = t;
            }
            p[n * 2] = h;
            out.at(p, n);
        }
    }

    /** 这一格属于第几间，不在房间里是 -1。 */
    public int at(double x, double y, double z) {
        return at((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
    }

    public int at(int x, int y, int z) {
        x -= x0;
        y -= y0;
        z -= z0;
        return room.length == 0 || x < 0 || y < 0 || z < 0 || x >= sx || y >= sy || z >= sz ? -1 : room[(y * sz + z) * sx + x] - 1;
    }

    public static AirMap build(Source s) {
        var m = new AirMap(s.up);
        m.make(s);
        return m;
    }

    private void make(Source s) {
        int[] lo = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE}, hi = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (AABB b : s.full) {
            lo[0] = Math.min(lo[0], (int) b.minX); lo[1] = Math.min(lo[1], (int) b.minY); lo[2] = Math.min(lo[2], (int) b.minZ);
            hi[0] = Math.max(hi[0], (int) b.maxX); hi[1] = Math.max(hi[1], (int) b.maxY); hi[2] = Math.max(hi[2], (int) b.maxZ);
        }
        for (long c : s.looseAt) {
            int x = BlockPos.getX(c), y = BlockPos.getY(c), z = BlockPos.getZ(c);
            lo[0] = Math.min(lo[0], x); lo[1] = Math.min(lo[1], y); lo[2] = Math.min(lo[2], z);
            hi[0] = Math.max(hi[0], x + 1); hi[1] = Math.max(hi[1], y + 1); hi[2] = Math.max(hi[2], z + 1);
        }
        if (lo[0] > hi[0]) return;
        x0 = lo[0] - 1; y0 = lo[1] - 1; z0 = lo[2] - 1;
        sx = hi[0] - lo[0] + 2; sy = hi[1] - lo[1] + 2; sz = hi[2] - lo[2] + 2;
        long total = (long) sx * sy * sz;
        if (total > LIMIT) {
            room = new short[0];
            for (AABB b : s.full) hull.add(new Lump((b.minX + b.maxX) / 2, (b.minY + b.maxY) / 2, (b.minZ + b.maxZ) / 2, b.getXsize() * b.getYsize() * b.getZsize(), size(b) / 2, b.getCenter()));
            return;
        }
        int n = (int) total;
        // 低三位：沿 x y z 过不过得去；8：整格
        byte[] wall = new byte[n];
        float[] fill = new float[n];
        for (AABB b : s.full) for (int y = (int) b.minY; y < b.maxY; y++) for (int z = (int) b.minZ; z < b.maxZ; z++) {
            int o = index((int) b.minX, y, z);
            Arrays.fill(wall, o, o + (int) b.getXsize(), (byte) 15);
            Arrays.fill(fill, o, o + (int) b.getXsize(), 1);
        }
        int[] rows = new int[16];
        for (int i = 0; i < s.looseAt.length; i++) {
            long c = s.looseAt[i];
            int x = BlockPos.getX(c), y = BlockPos.getY(c), z = BlockPos.getZ(c), o = index(x, y, z);
            byte w = 0;
            double v = 0;
            for (AABB b : s.loose.get(i).boxes()) v += b.getXsize() * b.getYsize() * b.getZsize();
            for (int a = 0; a < 3; a++) if (covers(s.loose.get(i).boxes(), a, x, y, z, rows)) w |= (byte) (1 << a);
            wall[o] = w;
            fill[o] = (float) Math.min(1, v);
        }
        int[] step = {1, sx * sz, sx};
        // 往上的那个轴，和朝哪头
        int axis = up / 2, sign = (up & 1) == 0 ? 1 : -1, levels = axis == 0 ? sx : axis == 1 ? sy : sz;
        short[] spill = flood(wall, step, axis, sign, levels, true), rise = flood(wall, step, axis, sign, levels, false);
        double[] torn = s.old == null ? null : keep(s.old, wall, step, spill, rise, axis, sign, levels);
        room = new short[n];
        // 相连的归一间
        IntArrayList cells = new IntArrayList();
        for (int from = 0; from < n; from++) {
            if (room[from] != 0 || !inner(from, wall, spill, rise, axis, sign, levels) || rooms.size() >= Short.MAX_VALUE - 1) continue;
            cells.clear();
            cells.add(from);
            short id = (short) (rooms.size() + 1);
            room[from] = id;
            for (int k = 0; k < cells.size(); k++) {
                int c = cells.getInt(k);
                for (int d = 0; d < 6; d++) {
                    int to = c + ((d & 1) == 0 ? step[d / 2] : -step[d / 2]);
                    if (room[to] != 0 || !open(wall, c, to, d / 2) || !inner(to, wall, spill, rise, axis, sign, levels)) continue;
                    room[to] = id;
                    cells.add(to);
                }
            }
            if (cells.size() < 2) {   // 一格的小坑不算
                for (int c : cells) room[c] = -1;
                continue;
            }
            Room made = room(cells, wall, fill, step, rise, axis, sign, levels);
            if (torn != null) for (int c : cells) made.torn = Math.max(made.torn, torn[c]);
            rooms.add(made);
        }
        for (int i = 0; i < n; i++) if (room[i] < 0) room[i] = 0;
        // 船壳排开的水
        int solid = 0;
        for (float f : fill) if (f > 0) solid++;
        int size = solid < 200 ? 1 : solid < 1500 ? 2 : solid < 8000 ? 4 : 8;
        lumps(size, fill, null, s.light, hull);
        surfaces(wall, step, size);
        for (int r = 0; r < rooms.size(); r++) {
            Room m = rooms.get(r);
            List<Lump> out = new ArrayList<>();
            int count = m.cells.length / 3;
            lumps(count < 200 ? 1 : count < 1500 ? 2 : count < 8000 ? 4 : 8, fill, m.cells, null, out);
            // 压力其实在船壳上：往下找第一格方块，算在它身上
            for (int i = 0; i < out.size(); i++) {
                Lump l = out.get(i);
                out.set(i, new Lump(l.x, l.y, l.z, l.volume, l.half, below(fill, new Vec3(l.x, l.y, l.z), step, axis, sign)));
            }
            m.lumps = List.copyOf(out);
            m.floor = below(fill, m.center, step, axis, sign);
            m.roof = below(fill, m.center, step, axis, -sign);
        }
    }

    private boolean blocks(byte w, int a) {
        return (w >> a & 1) != 0;
    }

    /** 机翼和船壳外表面。 */
    private void surfaces(byte[] wall, int[] step, int size) {
        int n = wall.length;
        int[] dim = {sx, sy, sz};
        byte[] flat = new byte[n];
        var todo = new IntArrayList();
        for (int a = 0; a < 3; a++) {
            int u = step[(a + 1) % 3], v = step[(a + 2) % 3];
            byte bit = (byte) (1 << a);
            int[] offsets = {u, -u, v, -v};
            for (int i = 0; i < n; i++) {
                if (!thin(wall, i, step[a], a) || (flat[i] & bit) != 0) continue;
                todo.clear();
                todo.add(i);
                flat[i] |= bit;
                for (int k = 0; k < todo.size(); k++) {
                    int c = todo.getInt(k);
                    for (int d : offsets) if ((flat[c + d] & bit) == 0 && thin(wall, c + d, step[a], a)) {
                        flat[c + d] |= bit;
                        todo.add(c + d);
                    }
                }
                plate(a, todo, size, u, v, flat, bit);
            }
        }
        // 六个方向各看一遍，每一柱第一个挡住的
        for (int a = 0; a < 3; a++) {
            int u = (a + 1) % 3, v = (a + 2) % 3, nu = dim[u], nv = dim[v];
            int[] depth = new int[nu * nv];
            for (int s = 0; s < 2; s++) {
                for (int j = 0; j < nv; j++) for (int i = 0; i < nu; i++) {
                    int c = i * step[u] + j * step[v], d = -1;
                    for (int k = 0; k < dim[a]; k++) {
                        int at = s == 0 ? k : dim[a] - 1 - k;
                        if (!blocks(wall[c + at * step[a]], a)) continue;
                        d = at;
                        break;
                    }
                    depth[j * nu + i] = d;
                }
                var sums = new it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<double[]>();
                for (int j = 0; j < nv; j++) for (int i = 0; i < nu; i++) {
                    int d = depth[j * nu + i];
                    if (d < 0) continue;
                    int c = i * step[u] + j * step[v] + d * step[a];
                    if ((flat[c] & 1 << a) != 0) continue;   // 当机翼算过了
                    double du = slope(depth, nu, nv, i, j, 1, 0), dv = slope(depth, nu, nv, i, j, 0, 1), l = 1 / Math.sqrt(1 + du * du + dv * dv), sign = s == 0 ? -1 : 1;
                    double area = (flat[c] != 0 ? 0.1 : 1) * l;   // 机翼的前缘当成削圆了的
                    double[] m = sums.computeIfAbsent(BlockPos.asLong(i / size, d / Math.max(2, size), j / size), k -> new double[]{0, 0, 0, 0, 0, 0, 0, x(c) + 0.5, y(c) + 0.5, z(c) + 0.5});
                    m[0] += area * (x(c) + 0.5 + (a == 0 ? sign / 2 : 0));
                    m[1] += area * (y(c) + 0.5 + (a == 1 ? sign / 2 : 0));
                    m[2] += area * (z(c) + 0.5 + (a == 2 ? sign / 2 : 0));
                    m[3 + a] += area * sign * l;
                    m[3 + u] -= area * sign * du * l;
                    m[3 + v] -= area * sign * dv * l;
                    m[6] += area;
                }
                for (double[] m : sums.values()) {
                    double l = Math.sqrt(m[3] * m[3] + m[4] * m[4] + m[5] * m[5]);
                    if (l > 1e-9) faces.add(new Face(m[0] / m[6], m[1] / m[6], m[2] / m[6], m[3] / l, m[4] / l, m[5] / l, m[6], new Vec3(m[7], m[8], m[9])));
                }
            }
        }
    }

    /** 往旁边看两格，表面往里缩多少。台阶越长看着越平，差太多的是另一块东西。 */
    private static double slope(int[] depth, int nu, int nv, int i, int j, int di, int dj) {
        int d = depth[j * nu + i], lo = d, hi = d, span = 0;
        for (int s = -1; s <= 1; s += 2) for (int k = 1, last = d; k <= 2; k++) {
            int x = i + di * k * s, y = j + dj * k * s;
            if (x < 0 || y < 0 || x >= nu || y >= nv) break;
            int e = depth[y * nu + x];
            if (e < 0 || Math.abs(e - last) > 2) break;
            last = e;
            span++;
            if (s < 0) lo = e;
            else hi = e;
        }
        return span == 0 ? 0 : (hi - lo) / (double) span;
    }

    /** 这一格挡住这个轴，两边都空着，而且空的是外面。 */
    private boolean thin(byte[] wall, int c, int s, int a) {
        return blocks(wall[c], a) && !blocks(wall[c + s], a) && !blocks(wall[c - s], a) && room[c + s] <= 0 && room[c - s] <= 0;
    }

    // Adjacent marked cells on this axis are necessarily in the same flood component.
    // As in surfaces(), the outer one-cell padding stays unmarked.
    private void plate(int a, IntArrayList cells, int size, int u, int v, byte[] flat, byte bit) {
        var sums = new it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<double[]>();
        var runs = new it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap[]{new it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap(), new it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap()};
        for (int d = 0; d < 2; d++) {
            int s = d == 0 ? u : v;
            for (int c : cells) {
                if ((flat[c - s] & bit) != 0) continue;
                int n = 1;
                while ((flat[c + n * s] & bit) != 0) n++;
                for (int k = 0; k < n; k++) runs[d].put(c + k * s, n);
            }
        }
        int part = Math.max(2, size);
        for (int c : cells) {
            int x = x(c), y = y(c), z = z(c);
            double[] m = sums.computeIfAbsent(BlockPos.asLong(Math.floorDiv(x, part), Math.floorDiv(y, part), Math.floorDiv(z, part)), k -> new double[]{0, 0, 0, 0, 0, 0, x + 0.5, y + 0.5, z + 0.5});
            m[0] += x + 0.5;
            m[1] += y + 0.5;
            m[2] += z + 0.5;
            m[3]++;
            m[4] += runs[0].get(c);
            m[5] += runs[1].get(c);
        }
        List<Strip> strips = new ArrayList<>(sums.size());
        for (double[] m : sums.values()) strips.add(new Strip(m[0] / m[3], m[1] / m[3], m[2] / m[3], m[3], m[4] / m[3], m[5] / m[3], new Vec3(m[6], m[7], m[8])));
        plates.add(new Plate(a, List.copyOf(strips)));
    }

    private static double size(AABB b) {
        return Math.min(b.getXsize(), Math.min(b.getYsize(), b.getZsize()));
    }

    private int index(int x, int y, int z) {
        return ((y - y0) * sz + z - z0) * sx + x - x0;
    }

    private int x(int i) {
        return i % sx + x0;
    }

    private int z(int i) {
        return i / sx % sz + z0;
    }

    private int y(int i) {
        return i / sx / sz + y0;
    }

    /** 往上数第几层。 */
    private int level(int i, int axis, int sign, int levels) {
        int v = axis == 0 ? i % sx : axis == 1 ? i / sx / sz : i / sx % sz;
        return sign > 0 ? v : levels - 1 - v;
    }

    /** 沿 a 轴看过去是不是满的，按 16×16 的像素。 */
    static boolean covers(List<AABB> boxes, int a, int x, int y, int z, int[] rows) {
        Arrays.fill(rows, 0);
        for (AABB b : boxes) {
            double u0 = a == 0 ? b.minZ - z : b.minX - x, u1 = a == 0 ? b.maxZ - z : b.maxX - x, v0 = a == 1 ? b.minZ - z : b.minY - y, v1 = a == 1 ? b.maxZ - z : b.maxY - y;
            int c0 = Math.clamp((int) Math.ceil(u0 * 16 - 0.1), 0, 16), c1 = Math.clamp((int) Math.floor(u1 * 16 + 0.1), 0, 16);
            int r0 = Math.clamp((int) Math.ceil(v0 * 16 - 0.1), 0, 16), r1 = Math.clamp((int) Math.floor(v1 * 16 + 0.1), 0, 16);
            if (c1 <= c0) continue;
            int bits = (1 << c1) - (1 << c0);
            for (int r = r0; r < r1; r++) rows[r] |= bits;
        }
        for (int r : rows) if (r != 0xFFFF) return false;
        return true;
    }

    private static boolean open(byte[] wall, int a, int b, int axis) {
        return ((wall[a] | wall[b]) >> axis & 1) == 0;
    }

    private static boolean solid(byte w) {
        return (w & 8) != 0;
    }

    /** 从外面走到每一格，一路上最高的那格有多高（{@code rising}），或者最低的有多低。走不到是 -1。 */
    private short[] flood(byte[] wall, int[] step, int axis, int sign, int levels, boolean rising) {
        short[] out = new short[wall.length];
        Arrays.fill(out, (short) -1);
        IntArrayList[] todo = new IntArrayList[levels];
        for (int i = 0; i < levels; i++) todo[i] = new IntArrayList();
        for (int y = 0; y < sy; y++) for (int z = 0; z < sz; z++) {
            boolean side = y == 0 || y == sy - 1 || z == 0 || z == sz - 1;
            int o = (y * sz + z) * sx;
            for (int x = 0; x < sx; x += side ? 1 : sx - 1) todo[level(o + x, axis, sign, levels)].add(o + x);
        }
        for (int k = 0; k < levels; k++) {
            int l = rising ? k : levels - 1 - k;
            var list = todo[l];
            for (int q = 0; q < list.size(); q++) {
                int c = list.getInt(q);
                if (out[c] >= 0) continue;
                out[c] = (short) l;
                int cx = c % sx, cz = c / sx % sz, cy = c / sx / sz;
                for (int d = 0; d < 6; d++) {
                    int a = d / 2, v = a == 0 ? cx : a == 1 ? cy : cz;
                    if ((d & 1) == 0 ? v == (a == 0 ? sx : a == 1 ? sy : sz) - 1 : v == 0) continue;
                    int to = c + ((d & 1) == 0 ? step[a] : -step[a]);
                    if (out[to] >= 0 || !open(wall, c, to, a)) continue;
                    int h = level(to, axis, sign, levels);
                    todo[rising ? Math.max(l, h) : Math.min(l, h)].add(to);
                }
            }
            todo[l] = null;
        }
        return out;
    }

    /**
     * 原来的房间破了个小洞还算一间，水从洞里慢慢进来；洞太大就算敞开了。
     * 没有「原来」就分不出小洞和本来就开着的口，所以要带着上一张图。
     */
    private double[] keep(AirMap old, byte[] wall, int[] step, short[] spill, short[] rise, int axis, int sign, int levels) {
        double[] torn = null;
        java.util.BitSet mine = null;
        for (Room r : old.rooms) {
            IntArrayList cells = new IntArrayList();
            int lost = 0;
            for (int i = 0; i < r.cells.length; i += 3) {
                int x = r.cells[i], y = r.cells[i + 1], z = r.cells[i + 2];
                if (x <= x0 || y <= y0 || z <= z0 || x >= x0 + sx - 1 || y >= y0 + sy - 1 || z >= z0 + sz - 1) continue;
                int c = index(x, y, z);
                if (solid(wall[c])) continue;
                cells.add(c);
                if (!inner(c, wall, spill, rise, axis, sign, levels)) lost++;
            }
            if (lost == 0 && r.torn == 0 || cells.isEmpty()) continue;
            if (mine == null) mine = new java.util.BitSet(wall.length);
            for (int c : cells) mine.set(c);
            double area = 0, was = 0;
            for (Mouth m : r.mouths) was += m.area;
            for (int c : cells) for (int d = 0; d < 6; d++) {
                int to = c + ((d & 1) == 0 ? step[d / 2] : -step[d / 2]);
                if (!mine.get(to) && open(wall, c, to, d / 2)) area++;
            }
            for (int c : cells) mine.clear(c);
            double hole = Math.max(0, r.torn + area - was);
            if (lost == 0 || hole > Math.max(4, 0.5 * Math.pow(cells.size(), 2 / 3.0))) continue;
            if (torn == null) torn = new double[wall.length];
            for (int c : cells) {
                torn[c] = hole;
                // 当成进不来也出不去的，口子照样会找出来
                spill[c] = -1;
            }
        }
        return torn;
    }

    private boolean inner(int c, byte[] wall, short[] spill, short[] rise, int axis, int sign, int levels) {
        if (solid(wall[c])) return false;
        int h = level(c, axis, sign, levels);
        return spill[c] < 0 || spill[c] > h || rise[c] < h;
    }

    private Room room(IntArrayList cells, byte[] wall, float[] fill, int[] step, short[] rise, int axis, int sign, int levels) {
        var r = new Room();
        r.cells = new int[cells.size() * 3];
        double x = 0, y = 0, z = 0;
        double[] layer = new double[levels];
        double[][] sums = new double[levels][3];
        var mouths = new java.util.LinkedHashMap<Long, double[]>();
        for (int i = 0; i < cells.size(); i++) {
            int c = cells.getInt(i), a = x(c), b = y(c), e = z(c), h = level(c, axis, sign, levels);
            r.cells[i * 3] = a;
            r.cells[i * 3 + 1] = b;
            r.cells[i * 3 + 2] = e;
            double v = 1 - fill[c];
            r.volume += v;
            x += v * (a + 0.5);
            y += v * (b + 0.5);
            z += v * (e + 0.5);
            if (rise[c] < h) {
                layer[h] += v;
                sums[h][0] += v * (a + 0.5);
                sums[h][1] += v * (b + 0.5);
                sums[h][2] += v * (e + 0.5);
            }
            for (int d = 0; d < 6; d++) {
                int to = c + ((d & 1) == 0 ? step[d / 2] : -step[d / 2]);
                if (room[to] > 0 || !open(wall, c, to, d / 2)) continue;
                double half = (d & 1) == 0 ? 0.5 : -0.5;
                // 同一面上挨着的 2×2 合成一个
                int ka = d / 2 == 0 ? a : a >> 1, kb = d / 2 == 1 ? b : b >> 1, ke = d / 2 == 2 ? e : e >> 1;
                double[] m = mouths.computeIfAbsent(BlockPos.asLong(ka, kb, ke) * 7 + d, k -> new double[4]);
                m[0] += a + 0.5 + (d / 2 == 0 ? half : 0);
                m[1] += b + 0.5 + (d / 2 == 1 ? half : 0);
                m[2] += e + 0.5 + (d / 2 == 2 ? half : 0);
                m[3]++;
            }
        }
        r.center = r.volume > 0 ? new Vec3(x / r.volume, y / r.volume, z / r.volume) : new Vec3(r.cells[0] + 0.5, r.cells[1] + 0.5, r.cells[2] + 0.5);
        List<Mouth> out = new ArrayList<>(mouths.size());
        for (double[] m : mouths.values()) out.add(new Mouth(m[0] / m[3], m[1] / m[3], m[2] / m[3], m[3]));
        r.mouths = List.copyOf(out);
        int used = 0;
        for (double l : layer) if (l > 0) used++;
        r.layers = new double[used];
        r.layerCenters = new Vec3[used];
        for (int h = levels - 1, k = 0; h >= 0; h--) if (layer[h] > 0) {
            r.capacity += r.layers[k] = layer[h];
            r.layerCenters[k++] = new Vec3(sums[h][0] / layer[h], sums[h][1] / layer[h], sums[h][2] / layer[h]);
        }
        return r;
    }

    /** 按 size 见方归成堆。cells 是 null 就是船壳。 */
    private void lumps(int size, float[] fill, int[] cells, LongOpenHashSet light, List<Lump> out) {
        var sums = new it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<double[]>();
        java.util.BitSet lightCells = null;
        if (cells == null && !light.isEmpty()) {
            lightCells = new java.util.BitSet(fill.length);
            for (var it = light.iterator(); it.hasNext();) {
                long pos = it.nextLong();
                int x = BlockPos.getX(pos), y = BlockPos.getY(pos), z = BlockPos.getZ(pos);
                if (x >= x0 && x < x0 + sx && y >= y0 && y < y0 + sy && z >= z0 && z < z0 + sz)
                    lightCells.set(index(x, y, z));
            }
        }
        int n = cells == null ? fill.length : cells.length / 3;
        for (int i = 0; i < n; i++) {
            if (cells == null && fill[i] <= 0) continue;
            int x = cells == null ? x(i) : cells[i * 3], y = cells == null ? y(i) : cells[i * 3 + 1], z = cells == null ? z(i) : cells[i * 3 + 2];
            double v = cells == null ? fill[i] * (lightCells != null && lightCells.get(i) ? LIGHT : 1) : 1 - fill[index(x, y, z)];
            if (v <= 0) continue;
            double[] s = sums.computeIfAbsent(BlockPos.asLong(Math.floorDiv(x, size), Math.floorDiv(y, size), Math.floorDiv(z, size)), k -> new double[]{0, 0, 0, 0, x + 0.5, y + 0.5, z + 0.5});
            s[0] += v * (x + 0.5);
            s[1] += v * (y + 0.5);
            s[2] += v * (z + 0.5);
            s[3] += v;
        }
        for (double[] s : sums.values()) out.add(new Lump(s[0] / s[3], s[1] / s[3], s[2] / s[3], s[3], size / 2.0, new Vec3(s[4], s[5], s[6])));
    }

    /** 木头的重量按硬度算比石头还重，排水多算一些它才浮得起来。 */
    private static final double LIGHT = 1.5;

    private Vec3 below(float[] fill, Vec3 from, int[] step, int axis, int sign) {
        int c = index((int) Math.floor(from.x), (int) Math.floor(from.y), (int) Math.floor(from.z)), s = -sign * step[axis];
        int v = axis == 0 ? c % sx : axis == 1 ? c / sx / sz : c / sx % sz, left = sign > 0 ? v : (axis == 0 ? sx : axis == 1 ? sy : sz) - 1 - v;
        for (int i = 0; i <= left; i++, c += s) if (fill[c] > 0) return new Vec3(x(c) + 0.5, y(c) + 0.5, z(c) + 0.5);
        return from;
    }
}

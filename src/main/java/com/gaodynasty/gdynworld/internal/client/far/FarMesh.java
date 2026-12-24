package com.gaodynasty.gdynworld.internal.client.far;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

/**
 * 一块数据变成的网格。面按朝向分六组（下上北南西东，和原版 {@code Direction} 顺序一样），画的时候整组跳过背面。
 * 一个角 3 个整数：{@code x低16位 | z低16位<<16}、{@code y | 朝向<<16 | 角<<19 | 水<<21 | 光<<24}、{@code RGBA}。
 */
record FarMesh(long key, int[] vertices, int[] quads, int low, int high, int quarters, int full) {
    static final int DOWN = 0, UP = 1, NORTH = 2, SOUTH = 3, WEST = 4, EAST = 5;

    boolean empty() {
        return vertices.length == 0;
    }

    /** {@code near}：北南西东四个同级邻居，没有是 null。 */
    static FarMesh build(FarTile t, @Nullable FarTile[] near, int minY) {
        return new Builder(t, near, minY).build();
    }

    private static final class Builder {
        final FarTile t;
        final @Nullable FarTile[] near;
        final int minY, cell;
        final IntArrayList[] out = new IntArrayList[6];
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        // 正在往前接的墙：[顶, 底, 颜色, 光, 起点]
        private final int[][] open = new int[64][5];
        private int opened;

        Builder(FarTile t, @Nullable FarTile[] near, int minY) {
            this.t = t;
            this.near = near;
            this.minY = minY;
            cell = 1 << t.level;
            for (int i = 0; i < 6; i++) out[i] = new IntArrayList();
        }

        FarMesh build() {
            for (int k = 0; k < FarTile.MAX_RUNS; k++) {
                flat(k, true);
                flat(k, false);
            }
            for (int line = 0; line < FarTile.SIZE; line++) for (int dir = NORTH; dir <= EAST; dir++) walls(dir, line);
            int n = 0;
            for (var o : out) n += o.size();
            int[] all = new int[n], quads = new int[6];
            n = 0;
            for (int i = 0; i < 6; i++) {
                out[i].getElements(0, all, n, out[i].size());
                n += out[i].size();
                quads[i] = out[i].size() / 12;
            }
            return new FarMesh(t.key(), all, quads, low, high, t.quarters(), t.full());
        }

        private static long flatKey(int[] c, int k, boolean up) {
            if (c == null || c.length <= k * 4) return -1;
            if (up) {
                if ((c[k * 4 + 2] & FarTile.WATER) == 0 && k > 0 && FarTile.bottom(c, k - 1) == FarTile.top(c, k)) return -1;   // 上面压着水
                return (long) (FarTile.top(c, k) & 0xFFFF) << 33 | (c[k * 4 + 1] & 0xFFFFFFFFL) << 1 | c[k * 4 + 2] & FarTile.WATER;
            }
            short b = FarTile.bottom(c, k);
            if (b == FarTile.GROUND || c.length > k * 4 + 4 && FarTile.top(c, k + 1) == b) return -1;
            return (long) (b & 0xFFFF) << 33 | (c[k * 4 + 3] & 0xFFFFFF00L | c[k * 4 + 1] & 0xFF) << 1;
        }

        /** 每格第 k 段的顶（底），一样的拼成大块。 */
        private void flat(int k, boolean up) {
            final int n = FarTile.SIZE;
            long[] keys = new long[FarTile.CELLS];
            boolean any = false;
            for (int i = 0; i < keys.length; i++) any |= (keys[i] = flatKey(t.cells[i], k, up)) != -1;
            if (!any) return;
            for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
                long key = keys[z * n + x];
                if (key == -1) continue;
                int w = 1, d = 1;
                while (x + w < n && keys[z * n + x + w] == key) w++;
                grow:
                for (; z + d < n; d++) for (int i = 0; i < w; i++) if (keys[(z + d) * n + x + i] != key) break grow;
                for (int j = 0; j < d; j++) Arrays.fill(keys, (z + j) * n + x, (z + j) * n + x + w, -1);
                int y = (short) (key >> 33), packed = (int) (key >> 1);
                quad(up ? UP : DOWN, x * cell, y, z * cell, (x + w) * cell, y, (z + d) * cell, packed, (int) key & 1);
                x += w - 1;
            }
        }

        private int @Nullable [] cell(int x, int z) {
            final int n = FarTile.SIZE;
            FarTile from = t;
            if (z < 0) { from = near[0]; z += n; }
            else if (z >= n) { from = near[1]; z -= n; }
            else if (x < 0) { from = near[2]; x += n; }
            else if (x >= n) { from = near[3]; x -= n; }
            return from == null ? null : from.cells[z * n + x];
        }

        /** 一排格子朝一个方向的墙，左右一样的接成一条。 */
        private void walls(int dir, int line) {
            final int n = FarTile.SIZE;
            boolean alongX = dir <= SOUTH;
            int step = dir == NORTH || dir == WEST ? -1 : 1;
            // 块的边、以及每 16 格（原版区块可能在那里接上来）往下多垂一截，级和级之间高低不齐也不露缝
            int edge = (step < 0 ? line : line + 1) * cell;
            boolean skirt = edge % (FarTile.SIZE * cell) == 0 || t.level <= 3 && edge % 16 == 0;
            opened = 0;
            for (int i = 0; i <= n; i++) {
                int before = opened;
                if (i < n) {
                    int[] c = alongX ? t.cells[line * n + i] : t.cells[i * n + line];
                    if (c != null && c.length > 0) {
                        int[] next = alongX ? cell(i, line + step) : cell(line + step, i);
                        for (int r = 0; r < c.length / 4; r++) exposed(dir, line, i, c, r, next, skirt);
                    }
                }
                // 没接上的收掉：exposed 把接上的挪到了前面 before 个之外
                int kept = 0;
                for (int j = 0; j < opened; j++) {
                    if (j < before && !touched[j]) emit(dir, line, open[j], i);
                    else {
                        int[] swap = open[kept];
                        open[kept] = open[j];
                        open[j] = swap;
                        touched[kept] = false;
                        kept++;
                    }
                }
                opened = kept;
            }
        }

        private final boolean[] touched = new boolean[64];

        private void exposed(int dir, int line, int i, int[] c, int r, int @Nullable [] next, boolean skirt) {
            int top = FarTile.top(c, r), bottom = FarTile.bottom(c, r);
            boolean ground = bottom == FarTile.GROUND, water = (c[r * 4 + 2] & FarTile.WATER) != 0;
            int deep = Math.max(8, 4 * cell);
            if (next == null) {   // 那边没去过
                span(dir, line, i, c, r, top, Math.max(ground ? minY : bottom, top - deep));
                return;
            }
            int at = top;
            for (int k = 0; k < next.length / 4 && at > bottom; k++) {
                int t2 = FarTile.top(next, k), b2 = FarTile.bottom(next, k);
                if (t2 < at) {
                    int lo = Math.max(t2, bottom);
                    span(dir, line, i, c, r, at, skirt && ground && !water && b2 == FarTile.GROUND ? Math.min(lo, top - deep) : lo);
                    if (lo == bottom) return;
                }
                at = Math.min(at, b2);
            }
            if (at > bottom && at != FarTile.GROUND) span(dir, line, i, c, r, at, ground ? minY : bottom);
            else if (skirt && ground && top <= FarTile.top(next, 0)) span(dir, line, i, c, r, top, top - deep);
        }

        private void span(int dir, int line, int i, int[] c, int r, int top, int bottom) {
            if (top <= bottom) return;
            int split = FarTile.top(c, r) - 4, light = c[r * 4 + 1] & 255 | (c[r * 4 + 2] & FarTile.WATER) << 8;
            if (top > split) piece(dir, line, i, top, Math.max(bottom, split), c[r * 4 + 2] >>> 8, light);
            if (bottom < split) piece(dir, line, i, Math.min(top, split), bottom, c[r * 4 + 3] >>> 8, light);
        }

        private void piece(int dir, int line, int i, int top, int bottom, int rgb, int light) {
            for (int j = 0; j < opened; j++) {
                int[] o = open[j];
                if (o[4] < i && !touched[j] && o[0] == top && o[1] == bottom && o[2] == rgb && o[3] == light) {
                    touched[j] = true;
                    return;
                }
            }
            if (opened == open.length) {   // 太碎了，这一格单独出
                emit(dir, line, new int[]{top, bottom, rgb, light, i}, i + 1);
                return;
            }
            int[] o = open[opened];
            o[0] = top;
            o[1] = bottom;
            o[2] = rgb;
            o[3] = light;
            o[4] = i;
            touched[opened++] = false;
        }

        private void emit(int dir, int line, int[] w, int end) {
            int a = w[4] * cell, b = end * cell, at = (dir == NORTH || dir == WEST ? line : line + 1) * cell, packed = w[2] << 8 | w[3] & 255;
            if (dir <= SOUTH) quad(dir, a, w[1], at, b, w[0], at, packed, w[3] >> 8);
            else quad(dir, at, w[1], a, at, w[0], b, packed, w[3] >> 8);
        }

        private void quad(int dir, int x0, int y0, int z0, int x1, int y1, int z1, int packed, int water) {
            low = Math.min(low, y0);
            high = Math.max(high, y1);
            int bx = t.x * FarTile.SIZE * cell, bz = t.z * FarTile.SIZE * cell;
            int rgba = Integer.reverseBytes(packed | 255);   // 内存里依次是 R G B A
            for (int corner = 0; corner < 4; corner++) {
                boolean u = (corner & 1) != 0, v = (corner & 2) != 0;
                int x, y, z;
                if (dir <= UP) {
                    x = u ? x1 : x0;
                    y = y0;
                    z = v ? z1 : z0;
                } else if (dir <= SOUTH) {
                    x = u ? x1 : x0;
                    y = v ? y1 : y0;
                    z = z0;
                } else {
                    x = x0;
                    y = v ? y1 : y0;
                    z = u ? z1 : z0;
                }
                out[dir].add(bx + x & 0xFFFF | bz + z << 16);
                out[dir].add(y & 0xFFFF | dir << 16 | corner << 19 | water << 21 | packed << 24);
                out[dir].add(rgba);
            }
        }
    }
}

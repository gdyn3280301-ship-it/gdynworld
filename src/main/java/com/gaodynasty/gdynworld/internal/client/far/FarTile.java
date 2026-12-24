package com.gaodynasty.gdynworld.internal.client.far;

import org.jetbrains.annotations.Nullable;

import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * 远景的一块数据：64×64 格，第 {@code level} 级一格边长 {@code 1 << level} 方块。每格从上到下是几段实心的东西，
 * 每段 4 个整数：{@code 顶<<16 | 底}、{@code 顶面颜色<<8 | 光}、{@code 侧面颜色<<8 | 标记}、{@code 深处颜色<<8}。
 * {@code null} = 没去过，长度 0 = 去过但是空的（末地虚空）。只在远景线程里用。
 */
final class FarTile {
    static final int SIZE = 64, CELLS = SIZE * SIZE;
    static final int TOP_LEVEL = 5;
    /** 段的底是这个 = 一直到世界底。 */
    static final short GROUND = -32000;
    static final int WATER = 1;
    static final int MAX_RUNS = 6;
    static final int[] EMPTY = {};

    final int level, x, z;
    final int[][] cells = new int[CELLS][];
    boolean dirty;

    FarTile(int level, int x, int z) {
        this.level = level;
        this.x = x;
        this.z = z;
    }

    static long key(int level, int x, int z) {
        return (long) level << 60 | (x & 0x3FFFFFFFL) << 30 | z & 0x3FFFFFFFL;
    }

    static int level(long key) {
        return (int) (key >>> 60);
    }

    static int x(long key) {
        return (int) (key << 4 >> 34);
    }

    static int z(long key) {
        return (int) (key << 34 >> 34);
    }

    long key() {
        return key(level, x, z);
    }

    static int top(int[] cell, int run) {
        return cell[run * 4] >> 16;
    }

    static short bottom(int[] cell, int run) {
        return (short) cell[run * 4];
    }

    /** 改一格，真变了返回 true。 */
    boolean set(int cx, int cz, int[] runs) {
        int i = cz * SIZE + cx;
        if (Arrays.equals(cells[i], runs)) return false;
        cells[i] = runs;
        return dirty = true;
    }

    /** 用下一级的一块重算自己的四分之一。 */
    boolean reduce(FarTile child) {
        int ox = (child.x & 1) * SIZE / 2, oz = (child.z & 1) * SIZE / 2;
        boolean changed = false;
        int[][] four = new int[4][];
        for (int z = 0; z < SIZE / 2; z++) for (int x = 0; x < SIZE / 2; x++) {
            int i = z * 2 * SIZE + x * 2;
            four[0] = child.cells[i];
            four[1] = child.cells[i + 1];
            four[2] = child.cells[i + SIZE];
            four[3] = child.cells[i + SIZE + 1];
            int[] merged = merge(four);
            if (merged != null) changed |= set(ox + x, oz + z, merged);
        }
        return changed;
    }

    /** 四格并一格：一半以上的格子里有东西的高度才算有，山坡取中间高度，孤零零的一格会消失。 */
    static int @Nullable [] merge(int[][] four) {
        int known = 0, n = 0;
        for (int[] c : four) if (c != null) {
            known++;
            n += c.length / 2;
        }
        if (known == 0) return null;
        if (n == 0) return EMPTY;
        int need = (known + 1) / 2;
        int[] ys = new int[n];
        n = 0;
        for (int[] c : four) if (c != null) for (int r = 0; r < c.length / 4; r++) {
            ys[n++] = top(c, r);
            ys[n++] = bottom(c, r);
        }
        Arrays.sort(ys);
        int[] out = new int[ys.length * 4];
        int runs = 0, open = -1;   // open：正在往下延的一段是什么，-1 没有
        for (int i = n - 1; i > 0; i--) {
            int hi = ys[i], lo = ys[i - 1];
            if (hi == lo) continue;
            int solid = 0, water = 0;
            for (int[] c : four) if (c != null) for (int r = 0; r < c.length / 4; r++)
                if (top(c, r) >= hi && bottom(c, r) <= lo) {
                    if ((c[r * 4 + 2] & WATER) != 0) water++;
                    else solid++;
                    break;
                }
            int kind = solid + water < need ? -1 : solid >= water ? 0 : WATER;
            if (kind >= 0) {
                if (kind != open) {
                    long[] sum = new long[10];
                    int from = 0, sky = 0;
                    for (int[] c : four) if (c != null) for (int r = 0; r < c.length / 4; r++)
                        if (top(c, r) >= hi && bottom(c, r) <= lo && (c[r * 4 + 2] & WATER) == kind) {
                            from++;
                            for (int k = 0; k < 3; k++) for (int b = 0; b < 3; b++) sum[k * 3 + b] += c[r * 4 + 1 + k] >>> 24 - b * 8 & 255;
                            sum[9] += c[r * 4 + 1] & 15;
                            sky = Math.max(sky, c[r * 4 + 1] >> 4 & 15);
                        }
                    int o = runs++ * 4;
                    out[o] = hi << 16;
                    for (int k = 0; k < 3; k++) {
                        int v = 0;
                        for (int b = 0; b < 3; b++) v = v << 8 | (int) (sum[k * 3 + b] / from);
                        out[o + 1 + k] = v << 8;
                    }
                    out[o + 1] |= sky << 4 | (int) (sum[9] / from);
                    out[o + 2] |= kind;
                }
                out[runs * 4 - 4] = out[runs * 4 - 4] & 0xFFFF0000 | lo & 0xFFFF;
            }
            open = kind;
        }
        return trim(out, runs);
    }

    /** 段太多时去掉最薄的悬空段。 */
    static int[] trim(int[] runs, int n) {
        while (n > MAX_RUNS) {
            int thin = 1;
            for (int r = 2; r < n - 1; r++) if (top(runs, r) - bottom(runs, r) < top(runs, thin) - bottom(runs, thin)) thin = r;
            System.arraycopy(runs, thin * 4 + 4, runs, thin * 4, (n - thin - 1) * 4);
            n--;
        }
        return n == 0 ? EMPTY : Arrays.copyOf(runs, n * 4);
    }

    /** 四个角（下一级的四块）里哪几个有数据。 */
    int quarters() {
        int mask = 0;
        for (int i = 0; i < CELLS; i++) if (cells[i] != null && cells[i].length > 0) mask |= 1 << (i % SIZE * 2 / SIZE + i / SIZE * 2 / SIZE * 2);
        return mask;
    }

    /** 四个角里哪几个每一格都知道是什么（包括知道是空的）。 */
    int full() {
        int mask = 15;
        for (int i = 0; i < CELLS; i++) if (cells[i] == null) mask &= ~(1 << (i % SIZE * 2 / SIZE + i / SIZE * 2 / SIZE * 2));
        return mask;
    }

    /** 第 0 级的一块里，4×4 个区块缺哪几个。 */
    int missing() {
        int mask = 0;
        for (int i = 0; i < 16; i++) if (cells[(i >> 2) * 16 * SIZE + (i & 3) * 16] == null) mask |= 1 << i;
        return mask;
    }

    // 同一种数放在一起，压得更小
    byte[] write() {
        int n = 0;
        for (int[] c : cells) if (c != null) n += c.length;
        ByteBuffer out = ByteBuffer.allocate(CELLS + n * 4);
        for (int[] c : cells) out.put((byte) (c == null ? 255 : c.length / 4));
        for (int k = 0; k < 4; k++) for (int shift = 24; shift >= 0; shift -= 8)
            for (int[] c : cells) if (c != null) for (int i = k; i < c.length; i += 4) out.put((byte) (c[i] >>> shift));
        return out.array();
    }

    static FarTile read(int level, int x, int z, byte[] data) {
        FarTile t = new FarTile(level, x, z);
        int n = 0;
        for (int i = 0; i < CELLS; i++) {
            int c = data[i] & 255;
            if (c == 255) continue;
            if (c > MAX_RUNS) throw new IllegalArgumentException("Bad far tile");
            t.cells[i] = c == 0 ? EMPTY : new int[c * 4];
            n += c * 16;
        }
        if (data.length != CELLS + n) throw new IllegalArgumentException("Bad far tile");
        int at = CELLS;
        for (int k = 0; k < 4; k++) for (int shift = 24; shift >= 0; shift -= 8)
            for (int[] c : t.cells) if (c != null) for (int i = k; i < c.length; i += 4) c[i] |= (data[at++] & 255) << shift;
        return t;
    }
}

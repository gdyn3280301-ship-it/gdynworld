package com.gaodynasty.gdynworld.internal.physics.soft;

import net.minecraft.core.Direction;

import java.util.ArrayList;
import java.util.List;

/**
 * 软的东西没受力时的样子：排成格子的点，两端各算一份，网络上只发点的位置。{@code ny == 1} 是一张布（躺平，x、z 两个方向）。
 *
 * @param sx 整个多宽（格），布的 {@code sy} 是 0
 */
public record Lattice(int nx, int ny, int nz, float sx, float sy, float sz) {
    public static final int MOST = 1024;

    public Lattice {
        if (nx < 2 || ny < 1 || nz < 2 || nx * ny * nz > MOST) throw new IllegalArgumentException("A soft body needs 4 to " + MOST + " points, got " + nx + " x " + ny + " x " + nz);
    }

    public int size() {
        return nx * ny * nz;
    }

    public boolean cloth() {
        return ny == 1;
    }

    public int at(int x, int y, int z) {
        return (y * nz + z) * nx + x;
    }

    /** 中心在原点。 */
    public double[] points() {
        double[] out = new double[size() * 3];
        for (int y = 0; y < ny; y++) for (int z = 0; z < nz; z++) for (int x = 0; x < nx; x++) {
            int o = at(x, y, z) * 3;
            out[o] = sx * ((double) x / (nx - 1) - 0.5);
            out[o + 1] = ny == 1 ? 0 : sy * ((double) y / (ny - 1) - 0.5);
            out[o + 2] = sz * ((double) z / (nz - 1) - 0.5);
        }
        return out;
    }

    /** 每个点连着周围一圈的点，斜的也连，不然会歪成平行四边形。 */
    public int[] links() {
        var out = new it.unimi.dsi.fastutil.ints.IntArrayList();
        for (int y = 0; y < ny; y++) for (int z = 0; z < nz; z++) for (int x = 0; x < nx; x++)
            for (int a = 0; a <= 1; a++) for (int b = -1; b <= 1; b++) for (int c = -1; c <= 1; c++) {
                if (a == 0 && (b < 0 || b == 0 && c <= 0)) continue;   // 每条只算一次
                int X = x + c, Y = y + a, Z = z + b;
                if (X < 0 || X >= nx || Y >= ny || Z < 0 || Z >= nz) continue;
                out.add(at(x, y, z));
                out.add(at(X, Y, Z));
            }
        return out.toIntArray();
    }

    /** 实心的一格一格，每格八个角：x 先走、再 z、再 y。 */
    public int[] cells() {
        var out = new it.unimi.dsi.fastutil.ints.IntArrayList();
        for (int y = 0; y + 1 < ny; y++) for (int z = 0; z + 1 < nz; z++) for (int x = 0; x + 1 < nx; x++)
            for (int k = 0; k < 8; k++) out.add(at(x + (k & 1), y + (k >> 2), z + (k >> 1 & 1)));
        return out.toIntArray();
    }

    /** 外面一层的面：四个点编号，从外面看逆时针。 */
    public int[] quads() {
        List<int[]> out = new ArrayList<>();
        if (cloth()) side(out, Direction.UP);
        else for (Direction d : Direction.values()) side(out, d);
        return out.stream().flatMapToInt(java.util.Arrays::stream).toArray();
    }

    private void side(List<int[]> out, Direction d) {
        for (int[] q : grid(d)) out.add(new int[]{node(d, q[0], q[1]), node(d, q[0], q[1] + 1), node(d, q[0] + 1, q[1] + 1), node(d, q[0] + 1, q[1])});
    }

    private int[] span(Direction d) {
        return switch (d.getAxis()) {
            case X -> new int[]{nz - 1, ny - 1};
            case Y -> new int[]{nx - 1, nz - 1};
            case Z -> new int[]{nx - 1, ny - 1};
        };
    }

    private List<int[]> grid(Direction d) {
        List<int[]> out = new ArrayList<>();
        int[] s = span(d);
        for (int v = 0; v < s[1]; v++) for (int u = 0; u < s[0]; u++) out.add(new int[]{u, v});
        return out;
    }

    private int node(Direction d, int u, int v) {
        int[] s = span(d);
        return switch (d) {
            case UP -> at(u, ny - 1, v);
            case DOWN -> at(s[0] - u, 0, v);
            case SOUTH -> at(u, s[1] - v, nz - 1);
            case NORTH -> at(s[0] - u, s[1] - v, 0);
            case EAST -> at(nx - 1, s[1] - v, s[0] - u);
            case WEST -> at(0, s[1] - v, u);
        };
    }

    /** 和 {@link #quads} 一一对应，每个角两个数。{@code whole}：一张图铺满一面，不然一格一张。 */
    public float[] uv(boolean whole) {
        var out = new it.unimi.dsi.fastutil.floats.FloatArrayList();
        for (Direction d : cloth() ? new Direction[]{Direction.UP} : Direction.values()) {
            int[] s = span(d);
            float w = d.getAxis() == Direction.Axis.X ? sz : sx, h = d.getAxis() == Direction.Axis.Y ? sz : sy;
            for (int[] q : grid(d)) {
                float u0 = (float) q[0] / s[0], u1 = (q[0] + 1F) / s[0], v0 = (float) q[1] / s[1], v1 = (q[1] + 1F) / s[1];
                if (!whole) {
                    float a = (float) Math.floor((u0 + u1) / 2 * w), b = (float) Math.floor((v0 + v1) / 2 * h);
                    u0 = Math.clamp(u0 * w - a, 0, 1); u1 = Math.clamp(u1 * w - a, 0, 1);
                    v0 = Math.clamp(v0 * h - b, 0, 1); v1 = Math.clamp(v1 * h - b, 0, 1);
                }
                for (float x : new float[]{u0, v0, u0, v1, u1, v1, u1, v0}) out.add(x);
            }
        }
        return out.toFloatArray();
    }

    /** 这一边上的点。布只有 x、z 四条边。 */
    public int[] edge(Direction side) {
        var out = new it.unimi.dsi.fastutil.ints.IntArrayList();
        for (int y = 0; y < ny; y++) for (int z = 0; z < nz; z++) for (int x = 0; x < nx; x++)
            if (switch (side) {
                case WEST -> x == 0;
                case EAST -> x == nx - 1;
                case NORTH -> z == 0;
                case SOUTH -> z == nz - 1;
                case DOWN -> y == 0;
                case UP -> y == ny - 1;
            }) out.add(at(x, y, z));
        return out.toIntArray();
    }
}

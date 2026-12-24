package com.gaodynasty.gdynworld.internal.physics.space;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Arrays;

/** 一片方块自己的光：天空被船舱挡住多少，船上的灯照到哪。按船正着放算，只在有方块的范围里算一遍，方块变了再算。 */
public final class PieceLight {
    /** 超过这么多格就不算遮挡了。 */
    private static final int LIMIT = 1 << 18;
    public static final PieceLight OPEN = new PieceLight();

    private int x0, y0, z0, nx, ny, nz;
    private byte[] sky, block;

    private PieceLight() {}

    /** 范围是格子坐标，含两头。 */
    public static PieceLight of(BlockGetter level, BlockPos base, BlockPos low, BlockPos high) {
        var out = new PieceLight();
        // 外面留一圈，天空从这一圈照进来
        int x0 = out.x0 = low.getX() - 1, y0 = out.y0 = low.getY() - 1, z0 = out.z0 = low.getZ() - 1;
        int nx = high.getX() - x0 + 2, ny = high.getY() - y0 + 2, nz = high.getZ() - z0 + 2;
        if ((long) nx * ny * nz > LIMIT) return OPEN;
        out.nx = nx; out.ny = ny; out.nz = nz;
        int size = nx * ny * nz;
        byte[] dim = new byte[size], sky = new byte[size], block = new byte[size];
        int[] queue = new int[size * 2];
        int n = 0;
        var at = new BlockPos.MutableBlockPos();
        for (int y = 0, i = 0; y < ny; y++) for (int z = 0; z < nz; z++) for (int x = 0; x < nx; x++, i++) {
            BlockState s = level.getBlockState(at.setWithOffset(base, x0 + x, y0 + y, z0 + z));
            dim[i] = (byte) (s.isAir() || HullBlock.is(s) ? 0 : s.getLightBlock(level, at));
            int glow = s.isAir() ? 0 : s.getLightEmission(level, at);
            if (glow > 0) {
                block[i] = (byte) glow;
                queue[n++] = i;
            }
        }
        out.spread(block, dim, queue, n, false);
        n = 0;
        for (int y = 0, i = 0; y < ny; y++) for (int z = 0; z < nz; z++) for (int x = 0; x < nx; x++, i++)
            if (x == 0 || y == 0 || z == 0 || x == nx - 1 || y == ny - 1 || z == nz - 1) {
                sky[i] = 15;
                queue[n++] = i;
            }
        out.spread(sky, dim, queue, n, true);
        out.sky = sky;
        out.block = block;
        return out;
    }

    private void spread(byte[] light, byte[] dim, int[] queue, int n, boolean sun) {
        for (int head = 0; head < n; head++) {
            int i = queue[head], x = i % nx, z = i / nx % nz, y = i / (nx * nz), l = light[i];
            for (Direction d : Direction.values()) {
                int a = x + d.getStepX(), b = y + d.getStepY(), c = z + d.getStepZ();
                if (a < 0 || b < 0 || c < 0 || a >= nx || b >= ny || c >= nz) continue;
                int j = (b * nz + c) * nx + a, next = sun && d == Direction.DOWN && l == 15 && dim[j] == 0 ? 15 : l - Math.max(1, dim[j]);
                if (next <= light[j]) continue;
                light[j] = (byte) next;
                if (n == queue.length) queue = Arrays.copyOf(queue, n * 2);
                queue[n++] = j;
            }
        }
    }

    /** 和 {@code old} 不一样的格子。 */
    public void differs(PieceLight old, java.util.function.Consumer<BlockPos> out) {
        var at = new BlockPos.MutableBlockPos();
        for (int y = 0; y < ny; y++) for (int z = 0; z < nz; z++) for (int x = 0; x < nx; x++) {
            at.set(x0 + x, y0 + y, z0 + z);
            if (sky(at) != old.sky(at) || block(at) != old.block(at)) out.accept(at);
        }
    }

    private int index(BlockPos cell) {
        int x = cell.getX() - x0, y = cell.getY() - y0, z = cell.getZ() - z0;
        return sky == null || x < 0 || y < 0 || z < 0 || x >= nx || y >= ny || z >= nz ? -1 : (y * nz + z) * nx + x;
    }

    /** 15 = 完全露天。 */
    public int sky(BlockPos cell) {
        int i = index(cell);
        return i < 0 ? 15 : sky[i];
    }

    public int block(BlockPos cell) {
        int i = index(cell);
        return i < 0 ? 0 : block[i];
    }
}

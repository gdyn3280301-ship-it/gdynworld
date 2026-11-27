package com.gaodynasty.gdynworld.internal.npc.task;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Cell layouts for quick building with plain blocks (shared by server and client preview):
 * <ul>
 *   <li>SINGLE: one cell.</li>
 *   <li>WALL: a straight line on the ground from A to B, {@code height} blocks tall, standing on
 *       the start block's level (cells start one above it).</li>
 *   <li>FLOOR: a flat rectangle at the start block's level (fills holes; spans gaps as a bridge).</li>
 * </ul>
 */
public final class QuickBuild {
    public enum Shape { SINGLE, WALL, FLOOR }

    public static final int MAX_CELLS = 2048;
    public static final int MAX_HEIGHT = 16;

    private QuickBuild() {}

    public static List<BlockPos> cells(Shape shape, BlockPos from, BlockPos to, int height) {
        int h = Mth.clamp(height, 1, MAX_HEIGHT);
        Set<BlockPos> out = new LinkedHashSet<>();
        switch (shape) {
            case SINGLE -> out.add(from);
            case WALL -> {
                for (BlockPos column : line(from.getX(), from.getZ(), to.getX(), to.getZ())) {
                    for (int dy = 1; dy <= h; dy++) {
                        out.add(new BlockPos(column.getX(), from.getY() + dy, column.getZ()));
                        if (out.size() >= MAX_CELLS) {
                            return new ArrayList<>(out);
                        }
                    }
                }
            }
            case FLOOR -> {
                int x0 = Math.min(from.getX(), to.getX()), x1 = Math.max(from.getX(), to.getX());
                int z0 = Math.min(from.getZ(), to.getZ()), z1 = Math.max(from.getZ(), to.getZ());
                for (int x = x0; x <= x1; x++) {
                    for (int z = z0; z <= z1; z++) {
                        out.add(new BlockPos(x, from.getY(), z));
                        if (out.size() >= MAX_CELLS) {
                            return new ArrayList<>(out);
                        }
                    }
                }
            }
        }
        return new ArrayList<>(out);
    }

    /** Bresenham line over (x, z); y of the returned positions is 0. */
    private static List<BlockPos> line(int x0, int z0, int x1, int z1) {
        List<BlockPos> points = new ArrayList<>();
        int dx = Math.abs(x1 - x0), dz = Math.abs(z1 - z0);
        int sx = x0 < x1 ? 1 : -1, sz = z0 < z1 ? 1 : -1;
        int err = dx - dz;
        int x = x0, z = z0;
        while (true) {
            points.add(new BlockPos(x, 0, z));
            if (x == x1 && z == z1) {
                break;
            }
            int e2 = 2 * err;
            if (e2 > -dz) {
                err -= dz;
                x += sx;
            }
            if (e2 < dx) {
                err += dx;
                z += sz;
            }
        }
        return points;
    }
}

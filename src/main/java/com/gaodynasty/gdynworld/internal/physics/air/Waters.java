package com.gaodynasty.gdynworld.internal.physics.air;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/** 一个物体周围的水面：隔几格取一柱，最多 5×5 柱。 */
public final class Waters {
    /** 水面最多往物体上面找这么高，再深水压也不加了。 */
    private static final int ABOVE = 32;

    private final int nx, nz;
    private final double x0, z0, dx, dz;
    private final double[] top;
    /** 比水重几倍，岩浆是 3。 */
    private int waterMask;
    public final double density;

    private Waters(int nx, int nz, double x0, double z0, double dx, double dz, double[] top, double density) {
        this.nx = nx;
        this.nz = nz;
        this.x0 = x0;
        this.z0 = z0;
        this.dx = dx;
        this.dz = dz;
        this.top = top;
        this.density = density;
    }

    /** 附近没有碰得到的水是 null，只查了高度图。 */
    public static @Nullable Waters of(Level level, AABB box) {
        int nx = Math.clamp((int) (box.getXsize() / 6) + 1, 1, 5), nz = Math.clamp((int) (box.getZsize() / 6) + 1, 1, 5);
        double dx = box.getXsize() / nx, dz = box.getZsize() / nz, density = 1;
        int mask = 0;
        double[] top = null;
        int low = Math.max(level.getMinBuildHeight(), Mth.floor(box.minY) - 1), high = Mth.floor(box.maxY) + 1;
        var at = new BlockPos.MutableBlockPos();
        for (int i = 0; i < nz; i++) for (int k = 0; k < nx; k++) {
            int x = Mth.floor(box.minX + (k + 0.5) * dx), z = Mth.floor(box.minZ + (i + 0.5) * dz);
            if (!level.hasChunk(x >> 4, z >> 4)) continue;
            int roof = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
            if (roof < low) continue;
            for (int y = Math.min(high, roof); y >= low; y--) {
                FluidState f = level.getFluidState(at.set(x, y, z));
                if (f.isEmpty()) continue;
                if (y == high) for (FluidState up; y < high + ABOVE && !(up = level.getFluidState(at.set(x, y + 1, z))).isEmpty(); f = up) y++;
                if (top == null) java.util.Arrays.fill(top = new double[nx * nz], Double.NaN);
                if (f.is(net.minecraft.tags.FluidTags.WATER)) mask |= 1 << (i * nx + k);
                top[i * nx + k] = y + f.getHeight(level, at.set(x, y, z));
                density = Math.max(0.1, f.getFluidType().getDensity() / 1000.0);
                break;
            }
        }
        if (top == null) return null;
        Waters out = new Waters(nx, nz, box.minX, box.minZ, dx, dz, top, density);
        out.waterMask = mask;
        return out;
    }

    /** 这里的水面多高，没有水是 NaN。 */
    public double at(double x, double z) {
        return top[Math.clamp((int) ((z - z0) / dz), 0, nz - 1) * nx + Math.clamp((int) ((x - x0) / dx), 0, nx - 1)];
    }

    boolean water(double x, double z) {
        int i = Math.clamp((int)((z-z0)/dz),0,nz-1)*nx + Math.clamp((int)((x-x0)/dx),0,nx-1);
        return (waterMask & (1 << i)) != 0;
    }

    public boolean differs(@Nullable Waters o) {
        if (o == null || o.top.length != top.length) return true;
        for (int i = 0; i < top.length; i++) if (Double.isNaN(top[i]) != Double.isNaN(o.top[i]) || Math.abs(top[i] - o.top[i]) > 0.02) return true;
        return false;
    }
}

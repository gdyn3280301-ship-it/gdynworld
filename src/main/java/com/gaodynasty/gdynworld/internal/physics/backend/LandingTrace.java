package com.gaodynasty.gdynworld.internal.physics.backend;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;

/** Per-descent server state. No level or entity references survive a teleport. */
public final class LandingTrace {
    private final BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
    private long last;
    private double x, y, z, speed, water, vx, vz;
    private Object dimension;

    public double speed() { return speed; }
    public double vx() { return vx; }
    public double vz() { return vz; }
    public double water() { return water; }

    public boolean step(ServerLevel level, LivingEntity e, double dy, boolean ground) {
        long now = level.getGameTime();
        double bottom = e.getY(), top = bottom - dy;
        if (dimension != level.dimension() || now - last > 2 || now < last || Math.abs(top - y) > 0.05
                || Math.abs(e.getX() - x) > 4 || Math.abs(e.getZ() - z) > 4) {
            water = speed = vx = vz = 0;
        }
        if (dy == 0) return ground || now - last <= 1;
        if (dy < -16 || !Double.isFinite(dy)) {
            speed = 0;
            return false;
        }
        boolean prior = speed > 0;
        // Sample the swept foot path, including water crossed in a single move.
        double wet = 0;
        for (int row = Mth.floor(bottom); row < top; row++) {
            double low = Math.max(row, bottom), high = Math.min(row + 1.0, top);
            double t = prior ? ((low + high) * 0.5 - bottom) / -dy : 0;
            cell.set(Mth.floor(Mth.lerp(t, e.getX(), x)), row, Mth.floor(Mth.lerp(t, e.getZ(), z)));
            if (!level.hasChunkAt(cell)) {
                speed = 0;
                return false;
            }
            var fluid = level.getFluidState(cell);
            if (fluid.is(FluidTags.WATER)) {
                wet += Math.max(0, Math.min(high, row + fluid.getHeight(level, cell)) - low);
            }
        }
        if (wet == 0) water = 0;
        // Ground movement is clipped. Do not replace pre-impact velocity
        // with the last few millimetres of travel or a reset fallDistance.
        if (!prior || (water == 0 && !ground)) speed = -dy * 20;
        if (prior && now > last) {
            double scale = 20.0 / (now - last);
            vx = (e.getX() - x) * scale;
            vz = (e.getZ() - z) * scale;
        }
        water += wet;
        last = now;
        dimension = level.dimension();
        x = e.getX();
        y = bottom;
        z = e.getZ();
        return true;
    }
}

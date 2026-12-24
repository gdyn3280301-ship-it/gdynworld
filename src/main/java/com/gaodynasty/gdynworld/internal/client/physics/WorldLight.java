package com.gaodynasty.gdynworld.internal.client.physics;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** 真世界里某一点有多亮。实心方块里面是全黑的，物体压着地、贴着墙时取的点正好落进去就会整个变黑，所以改看它旁边空着的格子。 */
public final class WorldLight {
    public static final int FULL = 0xF000F0;

    private WorldLight() {}

    /** 周围全是实心的返回 -1。 */
    static int sample(Level level, Vec3 p) {
        BlockPos at = BlockPos.containing(p);
        if (!level.getBlockState(at).isSolidRender(level, at)) return LevelRenderer.getLightColor(level, at);
        int out = -1;
        for (Direction d : Direction.values()) {
            BlockPos n = at.relative(d);
            if (!level.getBlockState(n).isSolidRender(level, n)) out = max(out, LevelRenderer.getLightColor(level, n));
        }
        BlockPos up = at.above(2);
        if (out == -1 && !level.getBlockState(up).isSolidRender(level, up)) out = LevelRenderer.getLightColor(level, up);
        return out;
    }

    /** 一整个物体只取一个亮度时用：中间陷在地里就看上面，都陷着当全亮。 */
    public static int at(Level level, Vec3 middle, double radius) {
        int out = max(sample(level, middle), sample(level, middle.add(0, 1, 0)));
        return out != -1 ? out : (out = sample(level, middle.add(0, radius, 0))) == -1 ? FULL : out;
    }

    static int max(int a, int b) {
        if (a == -1) return b;
        return b == -1 ? a : Math.max(a & 0xFFFF, b & 0xFFFF) | Math.max(a >>> 16, b >>> 16) << 16;
    }
}

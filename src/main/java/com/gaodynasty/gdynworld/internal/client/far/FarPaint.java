package com.gaodynasty.gdynworld.internal.client.far;

import com.gaodynasty.gdynworld.internal.far.FarScan;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import org.jetbrains.annotations.Nullable;

import java.util.function.IntFunction;

/** 把方块编号的一列（{@link FarScan}）换成颜色的一列（{@link FarTile}）。给方块颜色函数看的世界只有这一格和它的群系。 */
final class FarPaint implements BlockAndTintGetter {
    private final BlockColors colors = Minecraft.getInstance().getBlockColors();
    private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
    private final FarBlocks blocks;
    private final int minY, height;
    private BlockState asking = Blocks.AIR.defaultBlockState();
    private @Nullable IntFunction<Biome> biome;

    FarPaint(FarBlocks blocks, int minY, int height) {
        this.blocks = blocks;
        this.minY = minY;
        this.height = height;
    }

    /** 有没见过的方块返回 null（已经排队，下一刻主线程算好）。{@code biome}：高度 → 那里的群系。 */
    int @Nullable [] column(int[] scan, int x, int z, IntFunction<Biome> biome) {
        this.biome = biome;
        int n = scan.length / FarScan.INTS;
        int[] runs = new int[n * 4];
        boolean unknown = false;
        for (int r = 0; r < n; r++) {
            int o = r * FarScan.INTS, top = scan[o + FarScan.TOP], flags = scan[o + FarScan.FLAGS], kind = flags & 15;
            var s = Block.stateById(scan[o + FarScan.UPPER]);
            var over = scan[o + FarScan.COVER] == 0 ? null : Block.stateById(scan[o + FarScan.COVER]);
            var side = Block.stateById(scan[o + FarScan.SIDE]);
            var deep = Block.stateById(scan[o + FarScan.DEEP]);
            var look = blocks.of(s);
            var coverLook = over == null ? null : blocks.of(over);
            var sideLook = blocks.of(side);
            var deepLook = blocks.of(deep);
            if (look == null || over != null && coverLook == null || sideLook == null || deepLook == null) {
                unknown = true;
                continue;
            }
            int color = over != null ? tinted(over, coverLook.top(), coverLook.topTint(), x, top, z) : tinted(s, look.top(), look.topTint(), x, top - 1, z);
            runs[r * 4] = top << 16 | scan[o + FarScan.BOTTOM] & 0xFFFF;
            runs[r * 4 + 1] = color << 8 | (flags >> 4 & 15) << 4 | flags >> 8 & 15;
            runs[r * 4 + 2] = tinted(side, sideLook.side(), sideLook.sideTint(), x, top - 1, z) << 8 | (kind == FarScan.WATER ? FarTile.WATER : 0);
            runs[r * 4 + 3] = tinted(deep, deepLook.side(), deepLook.sideTint(), x, top - 1, z) << 8;
            if (r > 0 && (runs[r * 4 - 2] & FarTile.WATER) != 0 && kind == FarScan.SOLID && FarTile.bottom(runs, r - 1) == top) shallow(runs, r - 1, runs[r * 4 + 1] >>> 8);
        }
        return unknown ? null : FarTile.trim(runs, n);
    }

    /** 浅水透出一点水底，深了只剩水色。 */
    private static void shallow(int[] runs, int water, int floor) {
        int o = water * 4, depth = FarTile.top(runs, water) - FarTile.bottom(runs, water);
        if (depth > 12) return;
        double keep = 0.4 * Math.exp(-depth / 4.0);
        int c = runs[o + 1] >>> 8, mixed = 0;
        for (int s = 16; s >= 0; s -= 8) mixed |= (int) ((c >> s & 255) * (1 - keep) + (floor >> s & 255) * keep) << s;
        runs[o + 1] = mixed << 8 | runs[o + 1] & 255;
    }

    private int tinted(BlockState s, int rgb, int index, int x, int y, int z) {
        if (index < 0) return rgb;
        asking = s;
        int tint;
        try {
            tint = colors.getColor(s, this, at.set(x, y, z), index);
        } catch (RuntimeException e) {
            tint = -1;
        }
        int out = 0;
        for (int shift = 16; shift >= 0; shift -= 8) out |= (rgb >> shift & 255) * (tint >> shift & 255) / 255 << shift;
        return out;
    }

    @Override public int getBlockTint(BlockPos pos, ColorResolver resolver) { return resolver.getColor(biome.apply(pos.getY()), pos.getX(), pos.getZ()); }
    @Override public float getShade(Direction direction, boolean shade) { return 1; }
    @Override public LevelLightEngine getLightEngine() { return Minecraft.getInstance().level.getLightEngine(); }
    @Override public @Nullable BlockEntity getBlockEntity(BlockPos pos) { return null; }
    @Override public BlockState getBlockState(BlockPos pos) { return asking; }
    @Override public FluidState getFluidState(BlockPos pos) { return asking.getFluidState(); }
    @Override public int getHeight() { return height; }
    @Override public int getMinBuildHeight() { return minY; }
}

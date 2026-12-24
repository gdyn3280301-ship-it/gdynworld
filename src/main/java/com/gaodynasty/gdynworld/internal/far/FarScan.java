package com.gaodynasty.gdynworld.internal.far;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicIntegerArray;

/**
 * 从上往下看一列方块，记成几段。两端共用：客户端看自己收到的区块，服务端看存档里的和后台生成的。
 * 每段 {@link #INTS} 个整数：顶、底、种类和光、顶面方块、盖在上面的薄东西（0 没有）、侧面方块、深处方块（都是方块状态编号）。
 */
public abstract class FarScan {
    public static final int INTS = 7, TOP = 0, BOTTOM = 1, FLAGS = 2, UPPER = 3, COVER = 4, SIDE = 5, DEEP = 6;
    /** 段的底是这个 = 一直到世界底。 */
    public static final short GROUND = -32000;
    public static final int NONE = 0, SOLID = 1, WATER = 2, THIN = 3;
    private static final int MOST = 32;

    /** 状态编号 → 种类 + 1，0 = 还没算。 */
    private static final AtomicIntegerArray KINDS = new AtomicIntegerArray(Math.max(1, Block.BLOCK_STATE_REGISTRY.size()));

    protected abstract @Nullable BlockState state(int x, int y, int z);
    /** 这一段是不是全空。 */
    protected abstract boolean empty(int y);
    /** 0～15；没有天空的维度一律 0。 */
    protected abstract int sky(int x, int y, int z);
    protected abstract int light(int x, int y, int z);

    public static int kind(BlockState s) {
        int id = Block.BLOCK_STATE_REGISTRY.getId(s);
        if (id < 0 || id >= KINDS.length()) return NONE;
        int k = KINDS.get(id);
        if (k == 0) KINDS.set(id, k = look(s) + 1);
        return k - 1;
    }

    private static int look(BlockState s) {
        try {
            if (s.getBlock() instanceof LiquidBlock && !s.getFluidState().isEmpty()) return s.getFluidState().is(FluidTags.WATER) ? WATER : SOLID;
            if (s.isAir() || s.getRenderShape() == RenderShape.INVISIBLE) return NONE;
            if (s.is(BlockTags.LEAVES)) return SOLID;
            var shape = s.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
            if (shape.isEmpty()) return NONE;
            var b = shape.bounds();
            boolean wide = b.getXsize() * b.getZsize() > 0.7;
            if (wide && b.maxY <= 0.5 && b.minY == 0 && !s.is(BlockTags.SLABS)) return THIN;
            return wide && b.getYsize() > 0.4 && !s.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty() ? SOLID : NONE;
        } catch (RuntimeException e) {
            return NONE;   // 别的模组的方块离开世界就报错：远处不画它
        }
    }

    /** 从 {@code from} 看到 {@code floor}（再往下都照不到天）。 */
    public int[] column(int x, int z, int from, int floor, boolean hasSky) {
        int[] runs = new int[MOST * INTS];
        int n = 0, open = NONE, cover = 0, real = from;
        for (int y = from; y >= floor; y--) {
            if (open == NONE && empty(y)) {
                y = y >> 4 << 4;
                cover = 0;
                continue;
            }
            BlockState s = state(x, y, z);
            int seen = s == null ? NONE : kind(s), kind = seen == THIN ? NONE : seen;
            if (kind != NONE) real = y;
            if (kind != SOLID && open != NONE && kind != open && hasSky && sky(x, y, z) == 0) continue;   // 山洞：当实心
            if (kind != open) {
                if (open != NONE) runs[(n - 1) * INTS + BOTTOM] = y + 1;
                if (kind != NONE) {
                    if (n == MOST) return Arrays.copyOf(runs, n * INTS);
                    int o = n++ * INTS, id = Block.BLOCK_STATE_REGISTRY.getId(s);
                    runs[o + TOP] = y + 1;
                    runs[o + FLAGS] = kind | (hasSky ? sky(x, y + 1, z) : 0) << 4 | light(x, y + 1, z) << 8;
                    runs[o + UPPER] = runs[o + SIDE] = runs[o + DEEP] = id;
                    runs[o + COVER] = kind == SOLID ? cover : 0;
                }
                open = kind;
            } else if (kind == SOLID && y == runs[(n - 1) * INTS + TOP] - 5) runs[(n - 1) * INTS + DEEP] = Block.BLOCK_STATE_REGISTRY.getId(s);
            cover = seen == THIN ? Block.BLOCK_STATE_REGISTRY.getId(s) : 0;
        }
        if (open != NONE) runs[(n - 1) * INTS + BOTTOM] = real <= floor + 8 ? GROUND : real;
        return Arrays.copyOf(runs, n * INTS);
    }
}

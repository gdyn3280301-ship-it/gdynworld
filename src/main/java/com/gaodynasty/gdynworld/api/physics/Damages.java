package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.api.script.Signal;
import com.gaodynasty.gdynworld.internal.physics.damage.DamageStore;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 每格方块坏了几成，0 是完好，到 1 就碎。地图和船身上的方块是同一张表，画面是原版的裂纹，跟着存档。
 * 挖、撞、炸、压都往里加；坏了的方块挖得更快、撑不住那么重。只有坏了的格子占内存。
 *
 * <p>船上的方块用 {@code piece.level()} 和 {@code piece.at(cell)}。
 */
public final class Damages {
    private Damages() {}

    /** @param before 原来坏了几成 @param after 现在几成，1 是碎了（这时方块已经没了） */
    public record Worn(ServerLevel level, BlockPos pos, BlockState state, double before, double after) {}

    /** 有方块坏得更厉害了，或者碎了。修好不发。 */
    public static final Signal<Worn> WORN = new Signal<>("lordera:block_worn");

    public static double get(ServerLevel level, BlockPos pos) {
        return DamageStore.get(level, pos);
    }

    /** 再坏这么多，满 1 就碎（掉落物按 {@code drop}）。空气、液体、挖不动的不管。返回现在坏了几成。 */
    public static double add(ServerLevel level, BlockPos pos, double amount, boolean drop) {
        if (!(amount >= 0)) throw new IllegalArgumentException("Damage must be positive, use repair");
        return DamageStore.add(level, pos, amount, 1, drop);
    }

    /** 修好这么多，返回还坏几成。 */
    public static double repair(ServerLevel level, BlockPos pos, double amount) {
        if (!(amount >= 0)) throw new IllegalArgumentException("Repair must be positive");
        double left = Math.max(0, get(level, pos) - amount);
        DamageStore.set(level, pos, left);
        return left;
    }

    /** 地图上的裂纹全抹掉（船身上的不动），返回抹了几格。 */
    public static int clear(ServerLevel level) {
        return DamageStore.clear(level);
    }

    /** 撞击能不能动地图上这一格：开了「撞坏地图」，又不在谁的建筑里。船上的一直能。 */
    public static boolean fair(ServerLevel level, BlockPos pos) {
        return DamageStore.fair(level, pos);
    }

    /** 打碎这一格要多少能量（质量 × 速度² ÷ 2，一格石头质量 1，速度格/秒）。挖不动的是无穷大。 */
    public static double cost(BlockState state) {
        return DamageStore.cost(state);
    }
}

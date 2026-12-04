package com.gaodynasty.gdynworld.api.script;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.function.Predicate;

/**
 * 统一的距离分档、范围判断和候选排序（默认索敌也走这里）。
 * <ul>
 *   <li>粗筛、远处估算、逻辑 LOD：曼哈顿距离（{@link #manhattan}、{@link #chunkManhattan}），便宜、不开方；</li>
 *   <li>需要精确半径、射程、排序：欧氏距离平方（{@link #within}、{@link #nearest}），阈值也平方，不开方；</li>
 *   <li>同一次排序只用一种比较；{@link #nearest} 先用保守的曼哈顿粗筛（曼哈顿 ≥ 欧氏，超过 √3·r 的一定在圈外），再按平方比。</li>
 * </ul>
 */
public final class Distance {
    private Distance() {}

    /** 三维曼哈顿距离。 */
    public static double manhattan(Vec3 a, Vec3 b) {
        return Math.abs(a.x - b.x) + Math.abs(a.y - b.y) + Math.abs(a.z - b.z);
    }

    /** 区块 X/Z 曼哈顿距离（逻辑 LOD 用）。 */
    public static int chunkManhattan(Vec3 a, Vec3 b) {
        return Math.abs((net.minecraft.util.Mth.floor(a.x) >> 4) - (net.minecraft.util.Mth.floor(b.x) >> 4))
                + Math.abs((net.minecraft.util.Mth.floor(a.z) >> 4) - (net.minecraft.util.Mth.floor(b.z) >> 4));
    }

    /** 在 {@code range} 格之内（欧氏，平方比较）。 */
    public static boolean within(Vec3 a, Vec3 b, double range) {
        return a.distanceToSqr(b) <= range * range;
    }

    /**
     * 分档：{@code bands} 是从小到大的半径（格），返回第一个装得下的档的序号；都装不下返回 {@code bands.length}。
     * 例：{@code band(a, b, 8, 16, 32)} → 0（8 格内）、1、2、3（32 格外）。
     */
    public static int band(Vec3 a, Vec3 b, double... bands) {
        double d2 = a.distanceToSqr(b);
        for (int i = 0; i < bands.length; i++) {
            if (d2 <= bands[i] * bands[i]) {
                return i;
            }
        }
        return bands.length;
    }

    /** 半径 {@code range} 内、满足条件的最近的一个（先曼哈顿粗筛，再按欧氏平方比）。没有就是 null。 */
    @Nullable
    public static <T extends Entity> T nearest(Vec3 from, Collection<T> candidates, double range, Predicate<? super T> filter) {
        double coarse = range * 1.7321;   // √3·r：曼哈顿超过它的一定在球外
        double r2 = range * range;
        T best = null;
        double bestD2 = Double.MAX_VALUE;
        for (T e : candidates) {
            Vec3 p = e.position();
            if (manhattan(from, p) > coarse) {
                continue;
            }
            double d2 = from.distanceToSqr(p);
            if (d2 <= r2 && d2 < bestD2 && filter.test(e)) {
                best = e;
                bestD2 = d2;
            }
        }
        return best;
    }
}

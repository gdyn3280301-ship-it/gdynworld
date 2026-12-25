package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.api.script.Signal;
import com.gaodynasty.gdynworld.internal.physics.heat.HeatStore;
import com.gaodynasty.gdynworld.internal.physics.heat.Thermal;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * 方块多热，摄氏度。要开 {@link PhysicsRule#HEAT}；只记比周围热（冷）的格子，凉下来就不占地方了，也不存档。
 * 热顺着方块传：铜最快，铁其次，石头慢，木头和羊毛几乎不传。岩浆、火、营火会烤热挨着的方块，摩擦也会。
 * 铁烧到五六百度开始发软；烧红的石头、玻璃碰到水会炸裂。开了 {@link PhysicsRule#FIRE}，能烧的到二百八十度自己着。
 *
 * <p>船上的方块用 {@code piece.level()} 和 {@code piece.at(cell)}。
 */
public final class Heat {
    /** 这一格烧完了，方块已经没了。 */
    public record Burnt(ServerLevel level, BlockPos pos, BlockState state) {}

    /** 烧热的方块碰到水。{@code from} 是刚才多热，{@code cracked} 是裂了几成。 */
    public record Quenched(ServerLevel level, BlockPos pos, BlockState state, double from, double cracked) {}

    public static final Signal<Burnt> BURNT = new Signal<>("lordera:block_burnt");
    public static final Signal<Quenched> QUENCHED = new Signal<>("lordera:block_quenched");

    /** 着火点。 */
    public static final double IGNITE = 280;

    private Heat() {}

    public static double get(ServerLevel level, BlockPos pos) {
        return HeatStore.get(level, pos);
    }

    /** 给这一格多少能量，负数是带走。一格石头升一度要 25，越重的越多。没开规则返回 false。 */
    public static boolean add(ServerLevel level, BlockPos pos, double energy) {
        return HeatStore.add(level, pos, energy);
    }

    /** 直接改成多少度。 */
    public static boolean set(ServerLevel level, BlockPos pos, double celsius) {
        return HeatStore.set(level, pos, celsius);
    }

    /** 地图上的一下全凉下来，烧到一半的也不再烧，烧黑的样子也没了。返回有几格。 */
    public static int clear(ServerLevel level) {
        return HeatStore.clear(level);
    }

    /** 烧掉几成了，0～1。 */
    public static double charred(ServerLevel level, BlockPos pos) {
        return HeatStore.charred(level, pos);
    }

    /** 地图上九十度以上的格子都在这个框里，没有是 null。 */
    public static @org.jetbrains.annotations.Nullable AABB hot(ServerLevel level) {
        return HeatStore.hot(level);
    }

    /**
     * 改一种方块的热性质，负数是不改。脚本没了自动撤掉。
     *
     * @param conduct 传热多快：铜 0.12，铁 0.05，石头 0.012，木头 0.003
     * @param expand  烧热了胀多少倍，石头是 1，铁 2，铜 3
     */
    public static Handle material(ScriptBase owner, Block block, double conduct, double expand) {
        return Thermal.set(owner, block, conduct, expand);
    }
}

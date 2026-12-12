package com.gaodynasty.gdynworld.api.script;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.function.Predicate;

/**
 * 一块区域的方块快照（{@link Async#snapshot} 在主线程拍）：只读，拍完不会再变，可以放心交给后台线程读。
 * 实现了原版 {@code BlockGetter}，原版的 {@code clip}（射线）、碰撞形状这些照样能用。范围外和没加载的区块当空气。
 * 没有方块实体（箱子里的东西、告示牌字这些要在主线程读）。
 */
public interface BlockSnapshot extends BlockGetter {
    BoundingBox box();

    /** 这个位置在范围内、拍的时候区块是加载着的。 */
    boolean loaded(BlockPos pos);

    /**
     * 找出满足条件的方块（后台线程上用）。先看每一段的调色板：一段里根本没有这种方块就整段跳过，所以「周围几个区块里的火」这种
     * 稀少的方块扫起来很快。结果按段的顺序。{@code limit} 是最多要几个（≤ 0 不限）。
     */
    List<BlockPos> find(Predicate<BlockState> what, int limit);

    /** 两点之间有没有方块挡着（按碰撞形状，不看液体；和原版视线一样）。 */
    boolean clear(Vec3 from, Vec3 to);
}

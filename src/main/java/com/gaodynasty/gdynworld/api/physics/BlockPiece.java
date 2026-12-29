package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.function.BiConsumer;

/**
 * 物体身上的一片方块：自己的一套格子，跟着物体动。一个物体可以有好几片，各自朝向不同（斜车顶、车门上各一片）。
 * 方块真的在一个看不见的世界（{@link #level}）里跑，箱子、红石、漏斗都是原版的；世界里看到和碰到的是换算过来的。
 *
 * <p>三种坐标：
 * <ul>
 *   <li>格子（cell）：这一片自己的，从 (0,0,0) 数起，可以是负的；</li>
 *   <li>{@link #at}：同一格在 {@link #level} 里的方块位置，原版接口、方块脚本里拿到的就是它；</li>
 *   <li>真实坐标：玩家看到的位置，用 {@link #world} 换算。</li>
 * </ul>
 * 方块脚本不知道自己在不在船上时，用 {@link #real(Level, Vec3)} 和 {@link #realLevel}，在普通世界里原样返回。
 */
public interface BlockPiece {
    /** Stable across save and transfer. Newly fractured pieces get a fresh ID. */
    java.util.UUID pieceId();
    RigidBody body();

    /** 格子坐标的原点（第 (0,0,0) 格的角）在物体上的位置和朝向。 */
    Colliders.Pose local();

    // ---- 方块 ----

    BlockState get(BlockPos cell);

    /** 和原版 {@code setBlockAndUpdate} 一样，会更新邻居。 */
    void set(BlockPos cell, BlockState state);

    /** 像被挖掉那样拆一格，{@code drop} 掉不掉东西。 */
    void destroy(BlockPos cell, boolean drop);

    /** 每个不是空气的格子。边遍历边改没关系。 */
    void each(BiConsumer<BlockPos, BlockState> action);

    int size();

    /** 方块所在的世界。在这里用原版接口，位置用 {@link #at}。 */
    ServerLevel level();

    BlockPos at(BlockPos cell);

    BlockPos cell(BlockPos at);

    // ---- 真实坐标 ----

    /** 格子坐标到真实坐标：{@code pose().world(格子坐标)}、{@code pose().local(真实坐标)}、{@code pose().rotate(方向)}。 */
    default Colliders.Pose pose() {
        var b = body().pose();
        return new Colliders.Pose(b.world(local().position()), b.rotation().mul(local().rotation()));
    }

    /** 这一格的中心现在在世界哪里。 */
    default Vec3 world(BlockPos cell) {
        return pose().world(Vec3.atCenterOf(cell));
    }

    /** 世界里这一点落在哪一格。 */
    default BlockPos cellAt(Vec3 world) {
        return BlockPos.containing(pose().local(world));
    }

    /** 这一片的某个方向现在在世界里朝哪。 */
    default Vec3 direction(Direction d) {
        return pose().rotate(Vec3.atLowerCornerOf(d.getNormal()));
    }

    /** 这一格现在的速度（格/秒）。 */
    default Vec3 velocity(BlockPos cell) {
        return body().velocityAt(world(cell));
    }

    // ---- 只有原版的世界和位置时 ----

    /** 这个方块位置属于哪一片，普通世界里的是 null。 */
    static @Nullable BlockPiece of(Level level, BlockPos at) {
        return level instanceof SpaceLevel s ? s.piece(at) : null;
    }

    /** 玩家真正待的那个世界。普通世界就是它自己。 */
    static Level realLevel(Level level) {
        return level instanceof SpaceLevel s ? s.owner() : level;
    }

    /** 这一点真正在世界的哪里。普通世界里原样返回。 */
    static Vec3 real(Level level, Vec3 at) {
        return level instanceof SpaceLevel s ? s.real(at) : at;
    }

    static Vec3 real(Level level, BlockPos at) {
        return real(level, Vec3.atCenterOf(at));
    }

    /** 真实世界里这一点的方块属于哪一片（只看有方块的格子），没有是 null。 */
    static @Nullable BlockPiece find(ServerLevel level, Vec3 world) {
        for (RigidBody b : Bodies.near(level, world, 256)) for (BlockPiece p : b.pieces()) if (!p.get(p.cellAt(world)).isAir()) return p;
        return null;
    }

    /**
     * 玩家对着船上的方块用物品、点方块时，代码拿到的世界和玩家位置都是隐藏世界的。要按真实位置做事（射线、摆东西、放技能）就包在这里面：
     * 玩家临时回到真世界，做完再换回去。平时调也没关系，直接执行。
     */
    static <T> T outside(net.minecraft.server.level.ServerPlayer player, java.util.function.Supplier<T> action) {
        return com.gaodynasty.gdynworld.internal.physics.space.Aboard.outside(player, action);
    }
}

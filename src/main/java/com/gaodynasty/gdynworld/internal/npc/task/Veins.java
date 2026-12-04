package com.gaodynasty.gdynworld.internal.npc.task;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 链 ("矿脉") 选择：每个同类的块连接到起点方块，包括对角邻居 (或矿脉和树干通常只连接于对角). 服务器用于挖掘顺序和客户端用于预览，所以双方都同意。
 */
public final class Veins {
    public static final int MAX_BLOCKS = 256;

    private Veins() {}

    public static List<BlockPos> collect(Level level, BlockPos start, int max) {
        BlockState startState = level.getBlockState(start);
        if (startState.isAir() || startState.getBlock() instanceof LiquidBlock || startState.getDestroySpeed(level, start) < 0.0F) {
            return List.of();
        }
        Block block = startState.getBlock();
        List<BlockPos> result = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        Deque<BlockPos> queue = new ArrayDeque<>();
        queue.add(start.immutable());
        seen.add(start.immutable());
        while (!queue.isEmpty() && result.size() < max) {
            BlockPos pos = queue.poll();
            result.add(pos);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) {
                            continue;
                        }
                        BlockPos next = pos.offset(dx, dy, dz);
                        if (!seen.contains(next) && level.isLoaded(next) && level.getBlockState(next).is(block)) {
                            seen.add(next);
                            queue.add(next);
                        }
                    }
                }
            }
        }
        return result;
    }
}

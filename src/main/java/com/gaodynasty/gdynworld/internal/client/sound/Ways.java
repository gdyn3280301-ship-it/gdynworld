package com.gaodynasty.gdynworld.internal.client.sound;

import com.gaodynasty.gdynworld.internal.client.physics.ClientPieces;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;

/**
 * 声音绕着走的路：从耳朵沿着空的地方找到声源，开着的门窗能过，关着的不能。船上的方块也算。
 * 找到了，听起来就是从看得见的最后那个拐角传来的，走了多远就按多远算。
 */
final class Ways {
    private static final int LIMIT = 900;

    /** @param corner 听起来在哪个方向，{@code length} 一共走了几格，{@code turns} 拐了几次 */
    record Way(Vec3 corner, float length, int turns) {}

    private record Node(long cell, float score) {}

    private Ways() {}

    static @Nullable Way find(ClientLevel level, Vec3 ear, Vec3 source, double most) {
        BlockPos from = BlockPos.containing(ear), to = BlockPos.containing(source);
        if (from.equals(to)) return null;
        Long2LongOpenHashMap came = new Long2LongOpenHashMap();
        Long2IntOpenHashMap cost = new Long2IntOpenHashMap();
        cost.defaultReturnValue(Integer.MAX_VALUE);
        PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> Float.compare(a.score, b.score));
        long end = to.asLong();
        cost.put(from.asLong(), 0);
        open.add(new Node(from.asLong(), 0));
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int n = 0; n < LIMIT && !open.isEmpty(); n++) {
            long at = open.poll().cell;
            if (at == end) return trace(level, ear, source, came, at);
            int c = cost.get(at) + 1;
            if (c > most) continue;
            for (Direction d : Direction.values()) {
                long next = BlockPos.offset(at, d);
                if (c >= cost.get(next)) continue;
                p.set(next);
                if (next != end && blocked(level, p)) continue;
                cost.put(next, c);
                came.put(next, at);
                int dx = Math.abs(p.getX() - to.getX()), dy = Math.abs(p.getY() - to.getY()), dz = Math.abs(p.getZ() - to.getZ());
                open.add(new Node(next, c + (dx + dy + dz) * 1.05F));
            }
        }
        return null;
    }

    private static Way trace(ClientLevel level, Vec3 ear, Vec3 source, Long2LongOpenHashMap came, long at) {
        List<Vec3> path = new ArrayList<>();
        path.add(source);
        for (at = came.get(at); came.containsKey(at); at = came.get(at)) path.add(Vec3.atCenterOf(BlockPos.of(at)));
        // 从耳朵开始拉直：能看见多远就拉到多远
        Vec3 here = ear, corner = null;
        float length = 0;
        int turns = 0;
        for (int i = path.size() - 1; i >= 0; ) {
            int far = i;
            for (int k = 0; k < i; k++) if (clear(level, here, path.get(k))) {
                far = k;
                break;
            }
            Vec3 next = path.get(far);
            length += (float) next.distanceTo(here);
            if (corner == null) corner = next;
            if (far > 0) turns++;
            here = next;
            i = far == i ? i - 1 : far;
            if (far == 0) break;
        }
        return new Way(corner == null ? source : corner, length, turns);
    }

    private static boolean clear(ClientLevel level, Vec3 a, Vec3 b) {
        double length = a.distanceTo(b);
        int n = (int) Math.ceil(length * 3);
        BlockPos end = BlockPos.containing(b);
        for (int i = 1; i < n; i++) {
            BlockPos p = BlockPos.containing(a.lerp(b, (double) i / n));
            if (!p.equals(end) && blocked(level, p)) return false;
        }
        return true;
    }

    /** 这一格挡不挡声音。 */
    static boolean blocked(ClientLevel level, BlockPos p) {
        if (blocks(level.getBlockState(p), level, p)) return true;
        BlockState ship = ClientPieces.at(Vec3.atCenterOf(p));
        return ship != null && blocks(ship, level, p);
    }

    private static boolean blocks(BlockState b, ClientLevel level, BlockPos p) {
        if (b.isAir()) return false;
        if (b.is(BlockTags.DOORS) || b.is(BlockTags.TRAPDOORS)) return !b.getValue(BlockStateProperties.OPEN);
        if (b.getBlock() instanceof IronBarsBlock) return !b.is(Blocks.IRON_BARS);   // 玻璃板挡，铁栏杆不挡
        return Block.isShapeFullBlock(b.getCollisionShape(level, p));
    }
}

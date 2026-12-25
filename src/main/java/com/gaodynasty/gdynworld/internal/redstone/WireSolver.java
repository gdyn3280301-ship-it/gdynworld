package com.gaodynasty.gdynworld.internal.redstone;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.redstone.NeighborUpdater;
import net.neoforged.neoforge.event.EventHooks;

import java.util.EnumSet;
import java.util.function.ToIntFunction;

/**
 * 一片连着的红石线一次算完：先把靠旧信号撑着的都熄掉，再从还有电的地方由强到弱铺回去，每根线只改一次方块，
 * 最后把周围要知道的方块各通知一遍。原版是一根一根互相通知，熄一条长线每根都要从 15 一级级降下来。
 *
 * <p>最后的强度和原版一样，每根线读谁也照原版的规则。不一样的是中间那些过渡强度不出现，通知别的方块的先后也不同。
 * 只有线自己归这里管，红石火把、中继器、活塞收到通知后还是原版那套。
 */
public final class WireSolver {
    private static final Direction[] SIDES = {Direction.WEST, Direction.EAST, Direction.NORTH, Direction.SOUTH};
    private static final int WIRE = 1, SOLID = 2;
    private static WireSolver spare = new WireSolver();

    private ServerLevel level;
    private Block wire;
    /** 一根线从别的方块（不算线）收到多强。 */
    private ToIntFunction<BlockPos> outside;

    private final Long2IntOpenHashMap index = new Long2IntOpenHashMap();
    private final Long2IntOpenHashMap kinds = new Long2IntOpenHashMap();
    private int count;
    private long[] at = new long[64];
    private int[] was = new int[64], now = new int[64];
    /** 它读哪些线、哪些线读它，用到才查。 */
    private int[][] reads = new int[64][], readers = new int[64][];
    private final IntArrayList queue = new IntArrayList(), drop = new IntArrayList(), one = new IntArrayList(), two = new IntArrayList();
    private final IntArrayList[] byPower = new IntArrayList[16];
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

    private WireSolver() {
        index.defaultReturnValue(-1);
        kinds.defaultReturnValue(-1);
        for (int i = 0; i < 16; i++) byPower[i] = new IntArrayList();
    }

    /** {@code pos} 这根线可能该变了。只在服务端主线程调。 */
    public static void update(ServerLevel level, BlockPos pos, BlockState state, ToIntFunction<BlockPos> outside) {
        // 改方块时别的模组可能又绕回来，那时借不到就新建
        WireSolver s = spare == null ? new WireSolver() : spare;
        spare = null;
        try {
            s.level = level;
            s.wire = state.getBlock();
            s.outside = outside;
            if (s.solve(pos, state)) s.apply();
        } finally {
            s.clear();
            spare = s;
        }
    }

    private boolean solve(BlockPos pos, BlockState state) {
        int origin = node(pos.asLong(), state.getValue(RedStoneWireBlock.POWER));
        int target = strength(origin);
        if (target == now[origin]) return false;
        if (target > now[origin]) raise(origin, target);
        else {
            queue.add(origin);
            drop.add(now[origin]);
            now[origin] = 0;
            for (int i = 0; i < queue.size(); i++) {
                int n = queue.getInt(i), power = drop.getInt(i);
                for (int r : readers(n)) {
                    if (now[r] == 0 || now[r] != power - 1) continue;
                    queue.add(r);
                    drop.add(now[r]);
                    now[r] = 0;
                }
            }
            for (int i = 0; i < queue.size(); i++) {
                int n = queue.getInt(i), s = strength(n);
                if (s > now[n]) raise(n, s);
            }
        }
        for (int power = 15; power > 1; power--) {
            var list = byPower[power];
            for (int i = 0; i < list.size(); i++) {
                int n = list.getInt(i);
                if (now[n] != power) continue;
                for (int r : readers(n)) if (now[r] < power - 1) raise(r, power - 1);
            }
        }
        return true;
    }

    private void raise(int n, int power) {
        now[n] = power;
        byPower[power].add(n);
    }

    private int strength(int n) {
        int s = outside.applyAsInt(BlockPos.of(at[n]));
        if (s >= 15) return 15;
        for (int r : reads(n)) s = Math.max(s, now[r] - 1);
        return s;
    }

    private void apply() {
        var changed = new IntArrayList();
        for (int n = 0; n < count; n++) {
            if (now[n] == was[n]) continue;
            BlockPos pos = BlockPos.of(at[n]);
            BlockState state = level.getBlockState(pos);
            if (!state.is(wire)) continue;
            level.setBlock(pos, state.setValue(RedStoneWireBlock.POWER, now[n]), Block.UPDATE_CLIENTS);
            changed.add(n);
        }
        var centers = new LongOpenHashSet(changed.size() * 5);
        var told = new LongOpenHashSet(changed.size() * 8);
        for (int i = 0; i < changed.size(); i++) {
            long center = at[changed.getInt(i)];
            tell(center, centers, told);
            for (Direction d : NeighborUpdater.UPDATE_ORDER) tell(BlockPos.offset(center, d), centers, told);
        }
    }

    /** 以 {@code center} 为准通知六面，和原版 {@code updateNeighborsAt} 一样，只是每个方块总共只通知一次，线已经算好了不用通知。 */
    private void tell(long center, LongOpenHashSet centers, LongOpenHashSet told) {
        if (!centers.add(center)) return;
        BlockPos from = BlockPos.of(center);
        EventHooks.onNeighborNotify(level, from, level.getBlockState(from), EnumSet.allOf(Direction.class), false);
        for (Direction d : NeighborUpdater.UPDATE_ORDER) {
            if (!told.add(BlockPos.offset(center, d))) continue;
            BlockPos to = from.relative(d);
            BlockState state = level.getBlockState(to);
            if (!state.isAir() && !state.is(wire)) level.neighborChanged(to, wire, from);
        }
    }

    private int[] reads(int n) {
        if (reads[n] == null) link(n);
        return reads[n];
    }

    private int[] readers(int n) {
        if (readers[n] == null) link(n);
        return readers[n];
    }

    /** 照原版 {@code calculateTargetStrength}：看四边；旁边是实心块、头上不是，看它上面；旁边不是实心块，看它下面。 */
    private void link(int n) {
        one.clear();
        two.clear();
        long here = at[n];
        boolean roof = is(BlockPos.offset(here, Direction.UP), SOLID), floor = is(BlockPos.offset(here, Direction.DOWN), SOLID);
        for (Direction d : SIDES) {
            long side = BlockPos.offset(here, d), up = BlockPos.offset(side, Direction.UP), down = BlockPos.offset(side, Direction.DOWN);
            boolean solid = is(side, SOLID);
            if (is(side, WIRE)) both(side, true, true);
            if (!roof && is(up, WIRE)) both(up, solid, true);
            if (!solid && is(down, WIRE)) both(down, true, floor);
        }
        reads[n] = one.toIntArray();
        readers[n] = two.toIntArray();
    }

    private void both(long pos, boolean read, boolean reader) {
        if (!read && !reader) return;
        int i = index.get(pos);
        if (i < 0) i = node(pos, level.getBlockState(cursor.set(pos)).getValue(RedStoneWireBlock.POWER));
        if (read) one.add(i);
        if (reader) two.add(i);
    }

    private boolean is(long pos, int what) {
        int k = kinds.get(pos);
        if (k < 0) {
            BlockState state = level.getBlockState(cursor.set(pos));
            k = (state.is(wire) ? WIRE : 0) | (state.isRedstoneConductor(level, cursor) ? SOLID : 0);
            kinds.put(pos, k);
        }
        return (k & what) != 0;
    }

    private int node(long pos, int power) {
        if (count == at.length) {
            int more = count * 2;
            at = java.util.Arrays.copyOf(at, more);
            was = java.util.Arrays.copyOf(was, more);
            now = java.util.Arrays.copyOf(now, more);
            reads = java.util.Arrays.copyOf(reads, more);
            readers = java.util.Arrays.copyOf(readers, more);
        }
        at[count] = pos;
        was[count] = now[count] = power;
        index.put(pos, count);
        return count++;
    }

    private void clear() {
        java.util.Arrays.fill(reads, 0, count, null);
        java.util.Arrays.fill(readers, 0, count, null);
        count = 0;
        index.clear();
        kinds.clear();
        queue.clear();
        drop.clear();
        for (var list : byPower) list.clear();
        level = null;
        outside = null;
    }
}

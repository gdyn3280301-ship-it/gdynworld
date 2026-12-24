package com.gaodynasty.gdynworld.internal.physics.space;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.ArrayList;
import java.util.List;

/**
 * 挖掉几格以后，剩下的还连不连着。挖断的地方往几边同时找，碰上了就是连着的；有一边先找完，它就是掉下来的那块。
 * 所以平常挖一格只看周围，真断了也只走完小的那块，不会每挖一下就把整艘船走一遍。
 */
final class Cuts {
    private static final Direction[] SIDES = Direction.values();

    private static final class Group {
        final LongArrayList cells = new LongArrayList();
        final LongArrayFIFOQueue todo = new LongArrayFIFOQueue();
        boolean done;
    }

    private final LongSet solid;
    private final Pose local;
    /** 模型零件，靠着它的都算连着。 */
    private final List<Colliders.Box> model;
    private final Long2IntOpenHashMap of = new Long2IntOpenHashMap();
    private final List<Group> groups = new ArrayList<>();
    private int[] up;

    private Cuts(LongSet solid, Pose local, List<Colliders.Box> model) {
        this.solid = solid;
        this.local = local;
        this.model = model;
        of.defaultReturnValue(-1);
    }

    /** @param hull 模型表面补出来的格子。返回该掉下来的几块，没有是空的。 */
    static List<LongList> find(LongSet solid, LongList removed, Pose local, List<Colliders.Box> model, LongSet hull) {
        return new Cuts(solid, local, model).run(removed, hull);
    }

    private int root(int g) {
        while (up[g] != g) g = up[g] = up[up[g]];
        return g;
    }

    private List<LongList> run(LongList removed, LongSet hull) {
        boolean held = false;   // 挖掉的格子里有贴着模型的，剩下的可能就没东西扶着了
        var seeds = new LongArrayList();
        for (int i = 0; i < removed.size(); i++) {
            BlockPos c = BlockPos.of(removed.getLong(i));
            for (Direction d : SIDES) {
                long n = c.relative(d).asLong();
                if (solid.contains(n)) {
                    if (of.putIfAbsent(n, seeds.size()) < 0) seeds.add(n);
                } else if (!held && !model.isEmpty()) held = Building.backed(local, model, c, d);
            }
        }
        if (seeds.isEmpty() || !held && (seeds.size() == 1 || removed.size() == 1 && around(BlockPos.of(removed.getLong(0)), seeds))) return List.of();
        up = new int[seeds.size()];
        for (int i = 0; i < up.length; i++) {
            up[i] = i;
            var g = new Group();
            g.cells.add(seeds.getLong(i));
            g.todo.enqueue(seeds.getLong(i));
            groups.add(g);
        }
        int open = up.length;
        while (open > 1) for (int i = 0; i < up.length && open > 1; i++) {
            if (up[i] != i || groups.get(i).done) continue;
            open -= grow(i);
        }
        List<Group> loose = new ArrayList<>(0);
        Group rest = null;
        for (int i = 0; i < up.length; i++) {
            if (up[i] != i) continue;
            Group g = groups.get(i);
            if (!g.done) rest = g;
            else if (!anchored(g.cells)) loose.add(g);
        }
        if (model.isEmpty()) {
            if (rest == null) {   // 每一块都走完了：最大的留下
                Group most = loose.get(0);
                for (Group g : loose) if (g.cells.size() > most.cells.size()) most = g;
                loose.remove(most);
            }
        } else if (rest != null && !holds(rest, hull)) {
            int i = 0;
            while (up[i] != i || groups.get(i) != rest) i++;
            while (!rest.todo.isEmpty()) grow(i);
            loose.add(rest);
        }
        List<LongList> out = new ArrayList<>(loose.size());
        for (Group g : loose) out.add(g.cells);
        return out;
    }

    /** 走一格，返回少了几个还没走完的。 */
    private int grow(int i) {
        Group g = groups.get(i);
        int fewer = 0;
        BlockPos c = BlockPos.of(g.todo.dequeueLong());
        for (Direction d : SIDES) {
            long n = c.relative(d).asLong();
            if (!solid.contains(n)) continue;
            int o = of.get(n);
            if (o < 0) {
                of.put(n, i);
                g.cells.add(n);
                g.todo.enqueue(n);
                continue;
            }
            o = root(o);
            if (o == i) continue;
            // 碰上了：并成一块，编号归大的那边的格子表
            Group h = groups.get(o);
            if (!h.done) fewer++;
            up[o] = i;
            if (h.cells.size() > g.cells.size()) {
                h.cells.addAll(g.cells);
                while (!g.todo.isEmpty()) h.todo.enqueue(g.todo.dequeueLong());
                groups.set(i, h);
                g = h;
                g.done = false;
            } else {
                g.cells.addAll(h.cells);
                while (!h.todo.isEmpty()) g.todo.enqueue(h.todo.dequeueLong());
            }
        }
        if (g.todo.isEmpty()) {
            g.done = true;
            fewer++;
        }
        return fewer;
    }

    /** 只挖了一格：它旁边的几格在周围 3×3×3 里就连得上，那肯定没断。 */
    private boolean around(BlockPos c, LongList seeds) {
        var seen = new LongArrayList(26);
        seen.add(seeds.getLong(0));
        for (int i = 0; i < seen.size(); i++) {
            BlockPos p = BlockPos.of(seen.getLong(i));
            for (Direction d : SIDES) {
                BlockPos n = p.relative(d);
                if (Math.abs(n.getX() - c.getX()) > 1 || Math.abs(n.getY() - c.getY()) > 1 || Math.abs(n.getZ() - c.getZ()) > 1) continue;
                long k = n.asLong();
                if (solid.contains(k) && !seen.contains(k)) seen.add(k);
            }
        }
        return seen.containsAll(seeds);
    }

    private boolean anchored(LongList cells) {
        if (model.isEmpty()) return false;
        for (int i = 0; i < cells.size(); i++) {
            BlockPos c = BlockPos.of(cells.getLong(i));
            for (Direction d : SIDES) if (!solid.contains(c.relative(d).asLong()) && Building.backed(local, model, c, d)) return true;
        }
        return false;
    }

    /** 没走完的那一块贴不贴着模型：只看模型表面那些格子。 */
    private boolean holds(Group rest, LongSet hull) {
        for (long h : hull) {
            BlockPos c = BlockPos.of(h);
            for (Direction d : SIDES) {
                long n = c.relative(d).asLong();
                if (!solid.contains(n)) continue;
                int o = of.get(n);
                if (o >= 0 && groups.get(root(o)) != rest) continue;
                if (Building.backed(local, model, BlockPos.of(n), d.getOpposite())) return true;
            }
        }
        return false;
    }
}

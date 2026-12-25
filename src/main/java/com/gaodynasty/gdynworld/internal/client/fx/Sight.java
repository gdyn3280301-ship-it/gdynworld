package com.gaodynasty.gdynworld.internal.client.fx;

import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.Predicate;

/** 从一个地方往外一段一段地走，挑出视锥里看得到的区段，近的在前。和原版的做法一样，只是当场算完，不等后台。 */
final class Sight {
    private static final Direction[] WAYS = Direction.values();

    private static final class Node {
        final RenderSection section;
        /** 从哪几个方向进来的；一路上走过哪几个方向，不往回走。 */
        int from, gone;

        Node(RenderSection section) {
            this.section = section;
        }
    }

    private Sight() {}

    /** @param out 清空了再往里放 */
    static void collect(ViewArea area, AABB start, Frustum frustum, Predicate<AABB> keep, List<RenderSection> out) {
        out.clear();
        var known = new IdentityHashMap<RenderSection, Node>();
        var queue = new ArrayDeque<Node>();
        for (int x = floor(start.minX); x <= floor(start.maxX); x++) for (int y = floor(start.minY); y <= floor(start.maxY); y++) for (int z = floor(start.minZ); z <= floor(start.maxZ); z++) {
            RenderSection s = at(area, x << 4, y << 4, z << 4);
            if (s == null || known.containsKey(s)) continue;
            var n = new Node(s);
            known.put(s, n);
            queue.add(n);
        }
        while (!queue.isEmpty()) {
            Node n = queue.poll();
            out.add(n.section);
            BlockPos o = n.section.getOrigin();
            var compiled = n.section.getCompiled();
            for (Direction way : WAYS) {
                if ((n.gone & 1 << way.getOpposite().ordinal()) != 0) continue;
                if (n.from != 0) {
                    boolean open = false;
                    for (Direction in : WAYS) if ((n.from & 1 << in.ordinal()) != 0 && compiled.facesCanSeeEachother(in.getOpposite(), way)) {
                        open = true;
                        break;
                    }
                    if (!open) continue;
                }
                RenderSection next = at(area, o.getX() + way.getStepX() * 16, o.getY() + way.getStepY() * 16, o.getZ() + way.getStepZ() * 16);
                if (next == null) continue;
                Node m = known.get(next);
                if (m != null) {
                    m.from |= 1 << way.ordinal();
                    continue;
                }
                var box = AABB.encapsulatingFullBlocks(next.getOrigin(), next.getOrigin().offset(15, 15, 15));
                if (!frustum.isVisible(box) || !keep.test(box) || !next.hasAllNeighbors()) continue;
                m = new Node(next);
                m.from = 1 << way.ordinal();
                m.gone = n.gone | 1 << way.ordinal();
                known.put(next, m);
                queue.add(m);
            }
        }
    }

    private static int floor(double v) {
        return net.minecraft.util.Mth.floor(v) >> 4;
    }

    /** 视距外的格子会绕回来指着别处的区段，那种不算。 */
    private static RenderSection at(ViewArea area, int x, int y, int z) {
        RenderSection s = area.getRenderSectionAt(new BlockPos(x, y, z));
        return s != null && s.getOrigin().getX() == x && s.getOrigin().getY() == y && s.getOrigin().getZ() == z ? s : null;
    }
}

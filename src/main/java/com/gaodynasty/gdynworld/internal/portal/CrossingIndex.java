package com.gaodynasty.gdynworld.internal.portal;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import java.util.BitSet;
import java.util.Map;
import java.util.Set;

/** Level-thread only. Ordinals preserve link order on tied intersections. The caller
 * finishes iterating before dispatching transfers; callbacks cannot reenter the scratch set. */
final class CrossingIndex {
    final int[] ids;
    boolean moving;
    private final Long2ObjectOpenHashMap<it.unimi.dsi.fastutil.ints.IntArrayList> cells=
            new Long2ObjectOpenHashMap<>();
    private final BitSet always=new BitSet(), hits=new BitSet();
    private static int cell(double x) { return (int)Math.floor(x/32); }
    private static boolean wide(double a,double b) {
        return !(Math.abs(a)<1e9 && Math.abs(b)<1e9 && Math.abs(a-b)<=512);
    }

    CrossingIndex(Set<Integer> links,Map<Integer,Door> doors,Set<Integer> changed) {
        ids=new int[links.size()];
        int slot=0;
        for (int id:links) {
            int i=slot++;
            ids[i]=id;
            Door door=doors.get(id);
            if (door==null) continue;
            // Door.hit maps the start into the moving door's new frame, so its latest
            // bounds alone cannot reject a sweep.
            if (changed.contains(id)) { moving=true; always.set(i); continue; }
            var a=door.bounds().inflate(.001);
            if (wide(a.minX,a.maxX) || wide(a.minZ,a.maxZ)) { always.set(i); continue; }
            for (int x=cell(a.minX);x<=cell(a.maxX);x++)
                for (int z=cell(a.minZ);z<=cell(a.maxZ);z++) {
                    long key=ChunkPos.asLong(x,z);
                    var list=cells.get(key);
                    if (list==null) cells.put(key,list=new it.unimi.dsi.fastutil.ints.IntArrayList(2));
                    list.add(i);
                }
        }
    }

    BitSet query(Vec3 a,Vec3 b) {
        return query(Math.min(a.x,b.x), Math.min(a.z,b.z), Math.max(a.x,b.x), Math.max(a.z,b.z));
    }

    BitSet query(double minX, double minZ, double maxX, double maxZ) {
        hits.clear();
        if (wide(minX,maxX) || wide(minZ,maxZ)) { hits.set(0,ids.length); return hits; }
        hits.or(always);
        for (int x=cell(minX);x<=cell(maxX);x++)
            for (int z=cell(minZ);z<=cell(maxZ);z++) {
                var list=cells.get(ChunkPos.asLong(x,z));
                if (list!=null) for (int i=0;i<list.size();i++) hits.set(list.getInt(i));
            }
        return hits;
    }
}

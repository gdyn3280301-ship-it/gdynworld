package com.gaodynasty.gdynworld.internal.physics.builtin;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Server-thread broad phase for published poses (not the solver's working positions).
 * 32-block XZ buckets. A query returns a stable snapshot in world insertion order.
 * Folded, oversize and non-finite bounds always reach the original narrow phase. */
final class BodyGrid {
    static final class Entry {
        int x0,x1,z0,z1;
        boolean indexed,wide;
        long order,surface;
    }

    private final Long2ObjectOpenHashMap<ArrayList<BuiltinBody>> cells=new Long2ObjectOpenHashMap<>();
    private final ArrayList<BuiltinBody> wide=new ArrayList<>();
    private final Long2ObjectOpenHashMap<BuiltinBody> surfaces=new Long2ObjectOpenHashMap<>();
    private static final Comparator<BuiltinBody> ORDER=Comparator.comparingLong(b->b.spatial.order);
    private long serial;
    private static int cell(double x) { return (int)Math.floor(x/32); }

    void add(BuiltinBody b) {
        b.spatial=new Entry();
        b.spatial.order=++serial;
        b.spatialChanged();
    }

    void remove(BuiltinBody b) {
        Entry e=b.spatial;
        if (e==null) return;
        unlink(b,e);
        if (e.surface!=0) surfaces.remove(e.surface,b);
        b.spatial=null;
    }

    BuiltinBody surface(long id) { return surfaces.get(id); }

    private void unlink(BuiltinBody b,Entry e) {
        if (!e.indexed) return;
        if (e.wide) { wide.remove(b); return; }
        for (int x=e.x0;x<=e.x1;x++) for (int z=e.z0;z<=e.z1;z++) {
            long key=ChunkPos.asLong(x,z);
            var bucket=cells.get(key);
            bucket.remove(b);
            if (bucket.isEmpty()) cells.remove(key);
        }
    }

    void update(BuiltinBody b,double x,double z,double r) {
        Entry e=b.spatial;
        long id=b.surface()==null?0:b.surface().id();
        if (id!=e.surface) {
            if (e.surface!=0) surfaces.remove(e.surface,b);
            if (id!=0) surfaces.put(id,b);
            e.surface=id;
        }
        boolean global=b.half!=null || !(r>=0 && r<=96 && Math.abs(x)<1e9 && Math.abs(z)<1e9);
        int x0=cell(x-r),x1=cell(x+r),z0=cell(z-r),z1=cell(z+r);
        if (e.indexed && e.wide==global && (global ||
                e.x0==x0 && e.x1==x1 && e.z0==z0 && e.z1==z1)) return;
        unlink(b,e);
        e.indexed=true;
        e.wide=global;
        if (global) { wide.add(b); return; }
        e.x0=x0; e.x1=x1; e.z0=z0; e.z1=z1;
        for (int i=x0;i<=x1;i++) for (int j=z0;j<=z1;j++) {
            long key=ChunkPos.asLong(i,j);
            var bucket=cells.get(key);
            if (bucket==null) cells.put(key,bucket=new ArrayList<>(4));
            bucket.add(b);
        }
    }

    List<BuiltinBody> query(BuiltinWorld world,AABB box) {
        if (world.bodies.size()<16 || !(box.getXsize()<=512 && box.getZsize()<=512
                && Math.abs(box.minX)<1e9 && Math.abs(box.minZ)<1e9)) return world.all();
        int x0=cell(box.minX),x1=cell(box.maxX),z0=cell(box.minZ),z1=cell(box.maxZ);
        ArrayList<BuiltinBody> result=null;
        long lastOrder=0;
        boolean ordered=true;
        for (int x=x0;x<=x1;x++) for (int z=z0;z<=z1;z++) {
            var bucket=cells.get(ChunkPos.asLong(x,z));
            if (bucket==null) continue;
            for (int i=0;i<bucket.size();i++) {
                BuiltinBody b=bucket.get(i);
                Entry e=b.spatial;
                // Emit only in the first bucket shared with this query.
                if (x!=Math.max(x0,e.x0) || z!=Math.max(z0,e.z0)) continue;
                if (result==null) result=new ArrayList<>(4);
                if (e.order<lastOrder) ordered=false;
                lastOrder=e.order;
                result.add(b);
            }
        }
        if (!wide.isEmpty()) {
            if (result==null) result=new ArrayList<>(wide.size());
            for (int i=0;i<wide.size();i++) {
                BuiltinBody b=wide.get(i);
                if (b.spatial.order<lastOrder) ordered=false;
                lastOrder=b.spatial.order;
                result.add(b);
            }
        }
        if (result==null) return List.of();
        if (!ordered) result.sort(ORDER);
        return result;
    }
}

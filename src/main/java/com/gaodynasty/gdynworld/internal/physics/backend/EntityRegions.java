package com.gaodynasty.gdynworld.internal.physics.backend;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import java.util.*;
import java.util.function.Predicate;

/** One server phase only. Split sparse coverage before asking vanilla for entities.
 * Cache a bucket until invalidated by motion. Huge regions stay independent. */
public final class EntityRegions<T extends Entity> {
    private static final int SIZE=32;
    private static int cell(double v) { return (int)Math.floor(v/SIZE); }
    private final ServerLevel level;
    private final Class<T> type;
    private final Predicate<T> accept;
    private final Long2ObjectLinkedOpenHashMap<Bucket<T>> cells=new Long2ObjectLinkedOpenHashMap<>();
    private final List<AABB> large=new ArrayList<>(0);

    private static final class Bucket<T> {
        double x0, y0, z0, x1, y1, z1;
        AABB area;
        List<T> entities;

        Bucket(int x, int z, AABB a) {
            x0 = Math.max(a.minX,x*SIZE);
            y0 = a.minY;
            z0 = Math.max(a.minZ,z*SIZE);
            x1 = Math.min(a.maxX,(x+1)*SIZE);
            y1 = a.maxY;
            z1 = Math.min(a.maxZ,(z+1)*SIZE);
        }

        void include(int x, int z, AABB a) {
            x0 = Math.min(x0,Math.max(a.minX,x*SIZE));
            y0 = Math.min(y0,a.minY);
            z0 = Math.min(z0,Math.max(a.minZ,z*SIZE));
            x1 = Math.max(x1,Math.min(a.maxX,(x+1)*SIZE));
            y1 = Math.max(y1,a.maxY);
            z1 = Math.max(z1,Math.min(a.maxZ,(z+1)*SIZE));
            area = null;
            entities = null;
        }
    }

    public EntityRegions(ServerLevel level,Class<T> type,Predicate<T> accept) {
        this.level=level;
        this.type=type;
        this.accept=accept;
    }

    private static boolean huge(AABB a) {
        return !(a.getXsize()<=512 && a.getZsize()<=512 && Math.abs(a.minX)<1e9 && Math.abs(a.minZ)<1e9);
    }

    /** Add all regions before the first query. */
    public void add(AABB a) {
        if (huge(a)) { large.add(a); return; }
        for (int x=cell(a.minX);x<=cell(a.maxX);x++) for (int z=cell(a.minZ);z<=cell(a.maxZ);z++) {
            long key=ChunkPos.asLong(x,z);
            var b=cells.get(key);
            if (b==null) cells.put(key,new Bucket<>(x,z,a));
            else b.include(x,z,a);
        }
    }

    private List<T> sample(Bucket<T> b) {
        if (b.entities==null) {
            if (b.area==null) b.area=new AABB(b.x0,b.y0,b.z0,b.x1,b.y1,b.z1);
            b.entities=level.getEntitiesOfClass(type,b.area,accept);
        }
        return b.entities;
    }

    public void visit(java.util.function.Consumer<T> action) {
        if (large.isEmpty() && cells.size()<=1) {
            if (!cells.isEmpty()) for (T e:sample(cells.values().iterator().next())) action.accept(e);
            return;
        }
        Set<T> seen=Collections.newSetFromMap(new IdentityHashMap<>());
        for (var b:cells.values()) for (T e:sample(b)) if (seen.add(e)) action.accept(e);
        for (var a:large) for (T e:level.getEntitiesOfClass(type,a,accept)) if (seen.add(e)) action.accept(e);
    }

    boolean any(AABB a) {
        if (huge(a)) return !level.getEntitiesOfClass(type,a,accept).isEmpty();
        for (int x=cell(a.minX);x<=cell(a.maxX);x++) for (int z=cell(a.minZ);z<=cell(a.maxZ);z++) {
            var b=cells.get(ChunkPos.asLong(x,z));
            if (b==null) continue;
            for (T e:sample(b)) if (e.getBoundingBox().intersects(a)) return true;
        }
        return false;
    }

    /** A carry can move entities into a previously sampled neighbour. */
    void invalidate(AABB a) {
        if (huge(a)) { for (var b:cells.values()) b.entities=null; return; }
        for (int x=cell(a.minX);x<=cell(a.maxX);x++) for (int z=cell(a.minZ);z<=cell(a.maxZ);z++) {
            var b=cells.get(ChunkPos.asLong(x,z));
            if (b!=null) b.entities=null;
        }
    }

    private Set<T> merged;

    /** Borrowed until the next query. Most small vehicles touch just one bucket. */
    Iterable<T> collect(AABB a) {
        if (huge(a)) return level.getEntitiesOfClass(type,a,accept);
        if (cell(a.minX)==cell(a.maxX) && cell(a.minZ)==cell(a.maxZ)) {
            var bucket=cells.get(ChunkPos.asLong(cell(a.minX),cell(a.minZ)));
            return bucket==null ? List.of() : sample(bucket);
        }
        if (merged==null) merged=new it.unimi.dsi.fastutil.objects.ReferenceLinkedOpenHashSet<>();
        else merged.clear();
        for (int x=cell(a.minX);x<=cell(a.maxX);x++) for (int z=cell(a.minZ);z<=cell(a.maxZ);z++) {
            var b=cells.get(ChunkPos.asLong(x,z));
            if (b!=null) merged.addAll(sample(b));
        }
        return merged;
    }
}

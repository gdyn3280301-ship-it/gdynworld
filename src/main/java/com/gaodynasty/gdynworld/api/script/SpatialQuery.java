package com.gaodynasty.gdynworld.api.script;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Owner-thread index of block centres. Use one per coordinate system, e.g. own(new SpatialQuery<>()).
 * Scripts manage membership, including unloading machines. No world references or forced loads.
 * Distances in blocks. Visitor positions use BlockPos.asLong(). Do not mutate while visiting.
 */
public final class SpatialQuery<T> implements AutoCloseable {
    @FunctionalInterface public interface Visitor<T> {
        void accept(long position,T value,double distanceSquared);
    }

    private static final class Bucket {
        long[] keys=new long[4];
        Object[] values=new Object[4];
        final Long2IntOpenHashMap slots=new Long2IntOpenHashMap();
        Bucket() { slots.defaultReturnValue(-1); }
    }

    private final Long2ObjectOpenHashMap<Bucket> buckets=new Long2ObjectOpenHashMap<>();
    private int size,reading;
    public int size() { return size; }

    private void writable() {
        if (reading!=0) throw new IllegalStateException("Mutation during spatial query");
    }

    private static void checkPosition(BlockPos pos) {
        if (pos.getY() < -2048 || pos.getY() >= 2048 || Math.abs((long)pos.getX())>30000000
                || Math.abs((long)pos.getZ())>30000000) throw new IllegalArgumentException("Invalid block position");
    }

    public void put(BlockPos pos,T value) {
        checkPosition(pos);
        writable();
        Objects.requireNonNull(value);
        long section=SectionPos.asLong(pos), key=pos.asLong();
        Bucket b=buckets.get(section);
        if (b==null) buckets.put(section,b=new Bucket());
        int i=b.slots.get(key);
        if (i<0) {
            i=b.slots.size();
            if (i==b.keys.length) {
                b.keys=Arrays.copyOf(b.keys,2*i);
                b.values=Arrays.copyOf(b.values,2*i);
            }
            b.slots.put(key,i);
            b.keys[i]=key;
            size++;
        }
        b.values[i]=value;
    }

    @SuppressWarnings("unchecked")
    public T get(long key) {
        Bucket b=buckets.get(SectionPos.asLong(BlockPos.getX(key)>>4,BlockPos.getY(key)>>4,BlockPos.getZ(key)>>4));
        int i=b==null ? -1 : b.slots.get(key);
        return i<0 ? null : (T)b.values[i];
    }

    public boolean remove(BlockPos pos) {
        checkPosition(pos);
        writable();
        long section=SectionPos.asLong(pos);
        Bucket b=buckets.get(section);
        if (b==null) return false;
        int i=b.slots.remove(pos.asLong());
        if (i<0) return false;
        int last=b.slots.size();
        if (i!=last) {
            b.keys[i]=b.keys[last];
            b.values[i]=b.values[last];
            b.slots.put(b.keys[i],i);
        }
        b.values[last]=null;
        if (last==0) buckets.remove(section);
        size--;
        return true;
    }

    public int around(double x,double y,double z,double radius,Visitor<? super T> visitor) {
        return scan(x,y,z,radius,Objects.requireNonNull(visitor),null,null,null);
    }

    /** Writes the closest min(array length, matches) in ascending distance. Only the returned prefix is valid. */
    public int nearest(double x,double y,double z,double radius,Predicate<? super T> filter,
                       long[] positions,double[] distancesSquared) {
        if (positions.length!=distancesSquared.length) throw new IllegalArgumentException("Buffer lengths differ");
        if (positions.length==0) return 0;
        return scan(x,y,z,radius,null,Objects.requireNonNull(filter),positions,distancesSquared);
    }

    @SuppressWarnings("unchecked")
    private int scan(double x,double y,double z,double r,Visitor<? super T> visit,
                     Predicate<? super T> filter,long[] out,double[] dist) {
        if (!(r>=0 && r<=512 && Math.abs(x)<=30000000 && Math.abs(z)<=30000000 && y>=-2048 && y<2048))
            throw new IllegalArgumentException("Expected world coordinates and radius in 0..512");
        if (size==0) return 0;
        int count=0;
        double limit=r*r;
        int x1=(int)Math.floor((x+r)/16),y1=(int)Math.floor((y+r)/16),z1=(int)Math.floor((z+r)/16);
        reading++;
        try {
            for (int sx=(int)Math.floor((x-r)/16);sx<=x1;sx++)
                for (int sz=(int)Math.floor((z-r)/16);sz<=z1;sz++)
                    for (int sy=(int)Math.floor((y-r)/16);sy<=y1;sy++) {
                        Bucket b=buckets.get(SectionPos.asLong(sx,sy,sz));
                        if (b==null) continue;
                        for (int i=0;i<b.slots.size();i++) {
                            long p=b.keys[i];
                            double dx=BlockPos.getX(p)+.5-x,dy=BlockPos.getY(p)+.5-y,dz=BlockPos.getZ(p)+.5-z;
                            double d=dx*dx+dy*dy+dz*dz;
                            if (d>limit) continue;
                            T value=(T)b.values[i];
                            if (visit!=null) { visit.accept(p,value,d); count++; continue; }
                            if (!filter.test(value)) continue;
                            int j=Math.min(count,out.length-1);
                            if (count==out.length && d>=dist[j]) continue;
                            while (j>0 && d<dist[j-1]) {
                                out[j]=out[j-1];
                                dist[j]=dist[j-1];
                                j--;
                            }
                            out[j]=p;
                            dist[j]=d;
                            if (count<out.length) count++;
                            if (count==out.length) limit=dist[count-1];
                        }
                    }
            return count;
        } finally { reading--; }
    }

    /** Reuses the caller's list and the level's own entity index, including space-level transforms. */
    public static <E extends Entity> int entities(Level level,Class<E> type,AABB region,
                                                  Predicate<? super E> filter,List<E> out,int max) {
        if (max<0) throw new IllegalArgumentException("Negative limit");
        out.clear();
        if (max>0) level.getEntities(EntityTypeTest.forClass(type),region,filter,out,max);
        return out.size();
    }

    @Override public void close() { writable(); buckets.clear(); size=0; }
}

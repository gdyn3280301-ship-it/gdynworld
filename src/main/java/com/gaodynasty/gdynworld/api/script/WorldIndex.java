package com.gaodynasty.gdynworld.api.script;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;
import java.util.function.LongConsumer;
import java.util.function.Predicate;

/** Loaded sections only, owner thread. Use block/tag keys or share one custom key constant.
 * Predicates depend solely on block state and tags. Results are packed BlockPos snapshots.
 * Call prepare with several keys before visit to fill missing buckets in one scan. */
public final class WorldIndex {
    private WorldIndex() {}
    public static final class Key {
        private final Object token;
        private final Predicate<BlockState> test;
        private Key(Object token,Predicate<BlockState> test) { this.token=token; this.test=test; }
    }
    public static Key block(Block block) { return new Key(block,s -> s.is(block)); }
    public static Key tag(TagKey<Block> tag) { return new Key(tag,s -> s.is(tag)); }
    public static Key match(Predicate<BlockState> test) { return new Key(new Object(),Objects.requireNonNull(test)); }

    private static final long[] EMPTY=new long[0];
    private static final class Page {
        final WorldCache.Stamp stamp;
        final Map<Object,long[]> buckets=new HashMap<>();
        int positions;
        Page(WorldCache.Stamp stamp) { this.stamp=stamp; }
    }
    static final class Pages {
        final it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<Page> pages=
                new it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<>();
        int positions;
        void trim() {
            // At most 8 MiB of packed coordinates. Do not retain a single oversize page.
            while (pages.size()>2048 || positions>1_048_576)
                positions-=pages.removeFirst().positions;
        }
    }
    public static void prepare(Level level,SectionPos section,Key... keys) {
        if (keys.length>64) throw new IllegalArgumentException("At most 64 keys per scan");
        if (keys.length>0) load(level,section,null,keys);
    }

    /** Half-open box of block centers. Same inclusion convention as WorldWatch.
     * Visit is read-only. Chunk and section identity are checked on every reuse. */
    public static int inBox(Level level,net.minecraft.world.phys.AABB box,Key key,LongConsumer visitor) {
        if (!(box.getXsize()<=2064 && box.getZsize()<=2064)
                || Math.abs(box.minX)>30000000 || Math.abs(box.minZ)>30000000)
            throw new IllegalArgumentException("Invalid scan bounds");
        int x0=(int)Math.ceil(box.minX-.5), x1=(int)Math.ceil(box.maxX-.5);
        int y0=Math.max(level.getMinBuildHeight(),(int)Math.ceil(box.minY-.5));
        int y1=Math.min(level.getMaxBuildHeight(),(int)Math.ceil(box.maxY-.5));
        int z0=(int)Math.ceil(box.minZ-.5), z1=(int)Math.ceil(box.maxZ-.5);
        if (x1<=x0 || y1<=y0 || z1<=z0) return 0;
        int count=0;
        for (int x=x0>>4;x<=((x1-1)>>4);x++)
            for (int z=z0>>4;z<=((z1-1)>>4);z++)
                for (int y=y0>>4;y<=((y1-1)>>4);y++)
                    for (long p:snapshotRows(level,SectionPos.of(x,y,z),key)) {
                        int bx=BlockPos.getX(p), by=BlockPos.getY(p), bz=BlockPos.getZ(p);
                        if (bx<x0 || bx>=x1 || by<y0 || by>=y1 || bz<z0 || bz>=z1) continue;
                        visitor.accept(p);
                        count++;
                    }
        return count;
    }

    /** Exact sphere around a world position, testing block centers. No chunk loading.
     * Overlapping requests reuse their common sections regardless of center or radius. */
    public static int around(Level level,net.minecraft.world.phys.Vec3 center,double radius,Key key,LongConsumer visitor) {
        if (!(radius>=0 && radius<=256) || !Double.isFinite(center.lengthSqr()) || Math.abs(center.x)>30000000 || Math.abs(center.z)>30000000)
            throw new IllegalArgumentException("Expected finite center and radius in 0..256");
        int minY=Math.max(level.getMinSection(),(int)Math.floor((center.y-radius)/16));
        int maxY=Math.min(level.getMaxSection()-1,(int)Math.floor((center.y+radius)/16));
        int count=0;
        for (int x=(int)Math.floor((center.x-radius)/16);x<=(int)Math.floor((center.x+radius)/16);x++)
            for (int z=(int)Math.floor((center.z-radius)/16);z<=(int)Math.floor((center.z+radius)/16);z++)
                for (int y=minY;y<=maxY;y++) {
                    Page page=load(level,SectionPos.of(x,y,z),key,null);
                    if (page==null) continue;
                    for (long p:page.buckets.get(key.token)) {
                        if (center.distanceToSqr(BlockPos.getX(p)+.5,BlockPos.getY(p)+.5,BlockPos.getZ(p)+.5)>radius*radius) continue;
                        visitor.accept(p);
                        count++;
                    }
                }
        return count;
    }

    public static int visit(Level level,SectionPos section,Key key,LongConsumer visitor) {
        Page page=load(level,section,Objects.requireNonNull(key),null);
        if (page==null) return 0;
        long[] rows=page.buckets.get(key.token);
        for (long pos:rows) visitor.accept(pos);
        return rows.length;
    }

    // Engine only. Never pass this shared array to a script.
    static long[] snapshotRows(Level level,SectionPos pos,Key key) {
        Page page=load(level,pos,key,null);
        return page==null ? EMPTY : page.buckets.get(key.token);
    }

    // A prepared batch already counted this lookup. No intervening script callbacks.
    static long[] preparedRows(Level level,SectionPos pos,Key key) {
        Page page=SharedCache.store(level).sections.pages.get(pos.asLong());
        if (page==null) return EMPTY;
        return page.buckets.getOrDefault(key.token,EMPTY);
    }

    private static Page load(Level level,SectionPos pos,Key single,Key[] keys) {
        if (pos.y()<level.getMinSection() || pos.y()>=level.getMaxSection()) return null;
        Pages cache=SharedCache.store(level).sections;
        long id=pos.asLong();
        Page page=cache.pages.getAndMoveToLast(id);
        if (page!=null) {
            boolean valid=page.stamp.valid();
            if (valid && single!=null && page.buckets.containsKey(single.token)) {
                ScriptProfile.event(ScriptProfile.Metric.SECTION,true);
                return page;
            }
            int missing=0;
            if (valid && single==null) {
                for (Key key:keys) if (!page.buckets.containsKey(key.token)) missing++;
                if (missing==0) {
                    for (Key key:keys) ScriptProfile.event(ScriptProfile.Metric.SECTION,true);
                    return page;
                }
            } else missing=1;
            if (!valid || page.buckets.size()+missing>64) {
                cache.pages.remove(id);
                cache.positions-=page.positions;
                page=null;
            }
        }
        if (single!=null) ScriptProfile.event(ScriptProfile.Metric.SECTION,false);
        else for (Key key:keys) ScriptProfile.event(ScriptProfile.Metric.SECTION,
                page!=null && page.buckets.containsKey(key.token));
        var chunk=level.getChunkSource().getChunkNow(pos.x(),pos.z());
        if (chunk==null) return null;
        var section=chunk.getSections()[pos.y()-level.getMinSection()];
        if (page==null) page=new Page(WorldCache.section(level,pos));
        if (single!=null) {
            if (!section.maybeHas(single.test)) {
                page.buckets.put(single.token,EMPTY);
                cache.pages.put(id,page);
                cache.trim();
                return page;
            }
            keys=new Key[]{single};
        }
        int n=0;
        Key[] active=new Key[keys.length];
        LongArrayList[] hits=new LongArrayList[keys.length];
        // Compute all predicates before publishing a new bucket.
        for (Key key:keys) {
            if (page.buckets.containsKey(key.token)) continue;
            boolean duplicate=false;
            for (int j=0;j<n;j++) if (active[j].token.equals(key.token)) { duplicate=true; break; }
            if (duplicate) continue;
            active[n]=key;
            if (single!=null || section.maybeHas(key.test)) hits[n]=new LongArrayList();
            n++;
        }
        if (n==0) return page;
        int scan=0;
        for (int j=0;j<n;j++) if (hits[j]!=null) {
            Key swap=active[scan];
            active[scan]=active[j]; active[j]=swap;
            LongArrayList list=hits[j];
            hits[j]=hits[scan]; hits[scan++]=list;
        }
        if (scan>0) {
            int x0=pos.minBlockX(), y0=pos.minBlockY(), z0=pos.minBlockZ();
            for (int y=0;y<16;y++) for (int z=0;z<16;z++) for (int x=0;x<16;x++) {
                BlockState state=section.getBlockState(x,y,z);
                for (int j=0;j<scan;j++) if (active[j].test.test(state))
                    hits[j].add(BlockPos.asLong(x0+x,y0+y,z0+z));
            }
        }
        for (int j=0;j<n;j++) {
            long[] rows=hits[j]==null ? EMPTY : hits[j].toLongArray();
            page.buckets.put(active[j].token,rows);
            page.positions+=rows.length;
            cache.positions+=rows.length;
        }
        cache.pages.put(id,page);
        cache.trim();
        return page;
    }
}

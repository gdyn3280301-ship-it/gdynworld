package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.physics.movement.GroundRows;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.function.Supplier;

/**
 * Owner thread, one level. Derived block-state data only. Use own(WorldCache.watch(...)).
 * The supplier must be read-only and avoid loading chunks. No background polling.
 * Changes to inventories, light, time or external inputs require invalidate().
 * A missing column is a valid absence until it loads. The bounds are half-open.
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class WorldCache<T> implements Supplier<T>, AutoCloseable {
    private static final class Lifetime { volatile boolean ended; }
    private static final WeakHashMap<Level,Lifetime> LIVES = new WeakHashMap<>();
    private static volatile Object tags = new Object();
    static Object tagToken() { return tags; }

    private static synchronized Lifetime lifetime(Level level) {
        return LIVES.computeIfAbsent(level, ignored -> new Lifetime());
    }

    @SubscribeEvent static synchronized void unload(LevelEvent.Unload event) {
        Lifetime life = LIVES.get(event.getLevel());
        if (life != null) life.ended = true;
        if (event.getLevel() instanceof Level level) SharedCache.unload(level);
    }

    @SubscribeEvent static void tagsChanged(TagsUpdatedEvent event) { tags = new Object(); }

    public static Stamp section(Level level, SectionPos pos) {
        return snapshot(level, new AABB(pos.minBlockX(), pos.minBlockY(), pos.minBlockZ(),
                pos.minBlockX()+16, pos.minBlockY()+16, pos.minBlockZ()+16));
    }

    public static Stamp snapshot(Level level, AABB box) { return new Stamp(level,box); }

    /** O(columns + sections), no block scans. Slot replacement invalidates even at equal revisions. */
    public static final class Stamp {
        private final WeakReference<Level> world;
        private final Lifetime life;
        private final int x0,z0,nx,nz,first,height;
        private final WeakReference<?>[] columns, sections;
        private final int[] versions;
        private Object tagVersion;

        private Stamp(Level level,AABB box) {
            if (!(box.getXsize()>0 && box.getYsize()>0 && box.getZsize()>0)
                    || box.minX < -30000000 || box.maxX > 30000000
                    || box.minZ < -30000000 || box.maxZ > 30000000)
                throw new IllegalArgumentException("Invalid region");
            world = new WeakReference<>(level);
            life = lifetime(level);
            x0 = (int)Math.floor(box.minX/16);
            z0 = (int)Math.floor(box.minZ/16);
            nx = (int)Math.ceil(box.maxX/16)-x0;
            nz = (int)Math.ceil(box.maxZ/16)-z0;
            int bottom = Math.max(level.getMinSection(), (int)Math.floor(box.minY/16));
            first = bottom-level.getMinSection();
            height = Math.min(level.getMaxSection(), (int)Math.ceil(box.maxY/16))-bottom;
            if (height<=0 || (long)nx*nz*height>65536)
                throw new IllegalArgumentException("Region outside world height or over 65536 sections");
            columns = new WeakReference<?>[nx*nz];
            sections = new WeakReference<?>[nx*nz*height];
            versions = new int[sections.length];
            capture(level);
        }

        private void capture(Level level) {
            tagVersion = tags;
            int i=0;
            for (int x=x0;x<x0+nx;x++) for (int z=z0;z<z0+nz;z++,i++) {
                LevelChunk chunk=level.getChunkSource().getChunkNow(x,z);
                columns[i]=chunk==null ? null : new WeakReference<>(chunk);
                for (int j=0;j<height;j++) {
                    int k=i*height+j;
                    LevelChunkSection section=chunk==null ? null : chunk.getSections()[first+j];
                    sections[k]=section==null ? null : new WeakReference<>(section);
                    if (section!=null) versions[k]=((GroundRows)(Object)section).gdynworld$revision();
                }
            }
        }

        public boolean valid() {
            Level level=world.get();
            if (level==null || life.ended || tagVersion!=tags) return false;
            int i=0;
            for (int x=x0;x<x0+nx;x++) for (int z=z0;z<z0+nz;z++,i++) {
                LevelChunk chunk=level.getChunkSource().getChunkNow(x,z);
                if (chunk==null) {
                    if (columns[i]!=null) return false;
                    continue;
                }
                if (columns[i]==null || columns[i].get()!=chunk) return false;
                for (int j=0;j<height;j++) {
                    int k=i*height+j;
                    var section=chunk.getSections()[first+j];
                    if (section==null ? sections[k]!=null : sections[k]==null || sections[k].get()!=section
                            || ((GroundRows)(Object)section).gdynworld$revision()!=versions[k]) return false;
                }
            }
            return true;
        }
    }

    private Stamp stamp;
    private Supplier<? extends T> source;
    private T value;
    private boolean ready, computing, invalidated;
    private long revision;

    public static <T> WorldCache<T> watch(Level level,AABB bounds,Supplier<? extends T> source) {
        return new WorldCache<>(snapshot(level,bounds),source);
    }

    private WorldCache(Stamp stamp,Supplier<? extends T> source) {
        this.stamp=stamp;
        this.source=Objects.requireNonNull(source);
    }

    public boolean valid() { return ready && stamp.valid(); }
    public long version() { return revision; }
    public void invalidate() { invalidated=true; ready=false; value=null; }

    @Override public T get() {
        if (valid()) return value;
        if (computing || source==null || stamp.life.ended) throw new IllegalStateException("Inactive or recursive cache");
        Level level=stamp.world.get();
        if (level==null) throw new IllegalStateException("Level released");
        computing=true;
        try {
            if (ready || !stamp.valid()) stamp.capture(level);
            ready=false;
            invalidated=false;
            T result=source.get();
            if (source==null) throw new IllegalStateException("Closed during computation");
            value=result;
            revision++;
            ready=!invalidated;
            return result;
        } finally { computing=false; }
    }

    @Override public void close() { invalidate(); source=null; stamp=null; }
}

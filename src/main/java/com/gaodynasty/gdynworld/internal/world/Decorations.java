package com.gaodynasty.gdynworld.internal.world;

import com.gaodynasty.gdynworld.api.script.Subscription;
import com.gaodynasty.gdynworld.api.script.WorldGeneration.*;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import java.util.Arrays;
import java.util.function.Consumer;

/** Immutable dispatch snapshot. No registry reads or script allocations with an empty registry. */
public final class Decorations {
    private static volatile Entry[] active=new Entry[0];
    private static final class Entry implements Subscription {
        final ResourceLocation id;
        final ResourceKey<Level> level;
        final Stage stage;
        final Consumer<Region> callback;
        volatile boolean closed;
        Entry(ResourceLocation id,ResourceKey<Level> level,Stage stage,Consumer<Region> callback) {
            this.id=id;this.level=level;this.stage=stage;this.callback=callback;
        }
        @Override public void close() {
            synchronized(Decorations.class) {
                if(closed) return;
                closed=true;
                active=Arrays.stream(active).filter(e->e!=this).toArray(Entry[]::new);
            }
        }
    }
    public static synchronized Subscription add(ResourceLocation id,ResourceKey<Level> level,Stage stage,Consumer<Region> callback) {
        for(var entry:active) if(entry.id.equals(id) && entry.level==level && entry.stage==stage)
            throw new IllegalArgumentException("Duplicate generation rule "+id);
        var next=Arrays.copyOf(active,active.length+1);
        var entry=new Entry(id,level,stage,callback);
        next[next.length-1]=entry;
        Arrays.sort(next,java.util.Comparator.comparing(e->e.id));
        active=next;
        return entry;
    }
    public static synchronized void clear() {
        for(var e:active) e.closed=true;
        active=new Entry[0];
    }
    public static void run(Stage stage,WorldGenLevel level,ChunkAccess chunk,ChunkGenerator generator) {
        var rules=active;
        if(rules.length==0 || !GdynServerConfig.scriptDecoration()) return;
        for(var e:rules) {
            if(e.closed || e.stage!=stage || e.level!=null && e.level!=level.getLevel().dimension()) continue;
            var region=new Region(level,chunk,generator,e.id);
            try { e.callback.accept(region); }
            catch(RuntimeException ex) {
                e.close();
                com.mojang.logging.LogUtils.getLogger().error("Disabled generation rule {} at {}",e.id,chunk.getPos(),ex);
            } finally { region.release(); }
        }
    }
}

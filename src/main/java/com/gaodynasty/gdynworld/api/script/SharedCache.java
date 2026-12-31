package com.gaodynasty.gdynworld.api.script;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import java.util.*;
import java.util.function.Supplier;

/**
 * Owner-thread snapshots, isolated by level and logical side. The producer owns a namespaced
 * key and publishes immutable data only. No network transport. Reload invalidates all entries.
 * Readers must handle eviction. Reuse a key constant rather than rebuilding it each tick.
 */
public final class SharedCache {
    private SharedCache() {}
    public record Key<T>(ResourceLocation name, Class<T> type) {
        public Key { Objects.requireNonNull(name); Objects.requireNonNull(type); }
        public Key(String name, Class<T> type) { this(ResourceLocation.parse(name),type); }
    }

    private record Entry(Class<?> type, long version, WorldCache.Stamp stamp, Object value) {}
    static final class Store {
        final LinkedHashMap<ResourceLocation,Entry> values = new LinkedHashMap<>(16,.75f,true);
        final WorldIndex.Pages sections = new WorldIndex.Pages();
        final SharedFrame.Frame frame = new SharedFrame.Frame();
        final Set<ResourceLocation> computing = new HashSet<>();
        final Object tags = WorldCache.tagToken();
    }

    private static final Map<Level,Store> SERVER = new WeakHashMap<>(), CLIENT = new WeakHashMap<>();
    static Store store(Level level) {
        var table = level.isClientSide() ? CLIENT : SERVER;
        var result = table.get(level);
        if (result==null || result.tags!=WorldCache.tagToken()) table.put(level,result=new Store());
        return result;
    }
    static void unload(Level level) { (level.isClientSide()?CLIENT:SERVER).remove(level); }
    /** Engine lifecycle hook. Called only on the corresponding owner thread. */
    public static void clearSide(boolean client) {
        (client?CLIENT:SERVER).clear();
        if (!client) QueryBatch.reset();
    }

    private static Entry lookup(Store store,Key<?> key) {
        Entry e=store.values.get(key.name());
        if (e==null) return null;
        if (e.stamp()!=null && !e.stamp().valid()) {
            store.values.remove(key.name());
            return null;
        }
        if (e.type()!=key.type()) throw new IllegalArgumentException("Conflicting shared type: "+key.name());
        return e;
    }

    /** Returns null if absent, invalidated or evicted. */
    public static <T> T get(Level level,Key<T> key) {
        Entry e=lookup(store(level),key);
        ScriptProfile.event(ScriptProfile.Metric.SHARED,e!=null);
        return e==null ? null : key.type().cast(e.value());
    }

    /** Replace an already-computed immutable snapshot. Readers can use get without a supplier. */
    public static <T> void publish(Level level,Key<T> key,long version,T value) {
        Store s=store(level);
        if (s.computing.contains(key.name())) throw new IllegalStateException("Recursive cache: "+key.name());
        lookup(s,key);
        put(s,key,version,null,value);
    }

    private static <T> void put(Store s,Key<T> key,long version,WorldCache.Stamp stamp,T value) {
        s.values.put(key.name(),new Entry(key.type(),version,stamp,key.type().cast(Objects.requireNonNull(value))));
        if (s.values.size()>1024) s.values.pollFirstEntry();
    }

    public static void invalidate(Level level,Key<?> key) { store(level).values.remove(key.name()); }

    public static <T> T of(Level level,Key<T> key,long version,Supplier<? extends T> source) {
        return of(level,key,version,null,source);
    }

    /** Reuse while both producer version and optional block dependencies remain valid.
     * The stamp for a key must always describe the same region. Suppliers must be pure. */
    public static <T> T of(Level level,Key<T> key,long version,WorldCache.Stamp stamp,Supplier<? extends T> source) {
        Store s=store(level);
        if (s.computing.contains(key.name())) throw new IllegalStateException("Recursive cache: "+key.name());
        Entry old=lookup(s,key);
        boolean hit=old!=null && old.version()==version && (old.stamp()==null)==(stamp==null);
        ScriptProfile.event(ScriptProfile.Metric.SHARED,hit);
        if (hit)
            return key.type().cast(old.value());
        s.values.remove(key.name());
        s.computing.add(key.name());
        try {
            T value=key.type().cast(Objects.requireNonNull(source.get()));
            if (stamp==null || stamp.valid()) {
                put(s,key,version,stamp,value);
            }
            return value;
        } finally { s.computing.remove(key.name()); }
    }
}

package com.gaodynasty.gdynworld.api.script;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import java.util.UUID;

/** Owner-thread, first observation per game tick. Call invalidate after same-tick environment edits
 * if a fresh sample is required. For exact immediate block invalidation use WorldCache. */
public final class SharedFrame {
    private SharedFrame() {}
    public record EntityEnv(UUID id,BlockPos feet,BlockState below,boolean sky,boolean raining,
                            Holder<Biome> biome,int packedLight) {}
    static final class Frame {
        long time=Long.MIN_VALUE;
        final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap samples=new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();
        final Int2ObjectOpenHashMap<EntityEnv> entities=new Int2ObjectOpenHashMap<>();
        final Long2IntOpenHashMap lights=new Long2IntOpenHashMap();
    }
    private static Frame frame(Level level) {
        Frame f=SharedCache.store(level).frame;
        long time=level.getGameTime();
        if (time!=f.time) {
            f.time=time;
            f.entities.clear();
            f.lights.clear();
        }
        return f;
    }
    public static void invalidate(Level level) {
        Frame f=frame(level);
        f.entities.clear();
        f.lights.clear();
        f.samples.clear();
    }
    /** Vanilla block and sky light packed into UV2. Does not include renderer-specific overrides. */
    public static int light(Level level,BlockPos pos) {
        Frame f=frame(level);
        long key=pos.asLong();
        int packed=f.lights.getOrDefault(key,-1);
        ScriptProfile.event(ScriptProfile.Metric.LIGHT,packed>=0);
        if (packed>=0) return packed;
        if (!level.isLoaded(pos)) return 0;
        packed=(level.getBrightness(LightLayer.SKY,pos)<<20) | (level.getBrightness(LightLayer.BLOCK,pos)<<4);
        if (f.lights.size()<32768) f.lights.put(key,packed);
        return packed;
    }
    /** Optional relaxed light sampling for distant visuals. maxAge is in ticks, not frames. */
    public static int light(Level level,BlockPos pos,int maxAge) {
        if (maxAge<0 || maxAge>200) throw new IllegalArgumentException("Expected age in 0..200 ticks");
        if (maxAge==0) return light(level,pos);
        Frame f=frame(level);
        long key=pos.asLong();
        if (!level.isLoaded(pos)) { f.samples.remove(key); return 0; }
        int current=f.lights.getOrDefault(key,-1);
        long sample=f.samples.getOrDefault(key,-1L);
        int age=(int)f.time-(int)(sample>>>32);
        if (current<0 && sample!=-1L && age>=0 && age<=maxAge) {
            ScriptProfile.event(ScriptProfile.Metric.LIGHT,true);
            return (int)sample;
        }
        if (current>=0) ScriptProfile.event(ScriptProfile.Metric.LIGHT,true);
        if (f.samples.size()>=32768) f.samples.clear();
        int packed=current>=0 ? current : light(level,pos);
        f.samples.put(key,(f.time<<32) | packed);
        return packed;
    }
    /** Null outside loaded columns. Feet means the occupied cell, not a collision contact point. */
    public static EntityEnv environment(Entity entity) {
        Level level=entity.level();
        Frame f=frame(level);
        BlockPos p=entity.blockPosition();
        EntityEnv cached=f.entities.get(entity.getId());
        boolean hit=cached!=null && cached.id().equals(entity.getUUID()) && cached.feet().equals(p);
        ScriptProfile.event(ScriptProfile.Metric.ENVIRONMENT,hit);
        if (hit) return cached;
        if (!level.isLoaded(p)) return null;
        EntityEnv env=new EntityEnv(entity.getUUID(),p.immutable(),level.getBlockState(p.below()),
                level.canSeeSky(p),level.isRainingAt(p),level.getBiome(p),light(level,p));
        if (f.entities.size()<16384) f.entities.put(entity.getId(),env);
        return env;
    }
}

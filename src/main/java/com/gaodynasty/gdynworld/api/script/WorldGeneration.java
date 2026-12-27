package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.world.Decorations;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Objects;
import java.util.function.Consumer;

/** Register in RuleScript.onAttach. Callbacks run concurrently on worldgen workers, never touch live entities. */
public final class WorldGeneration {
    private WorldGeneration() {}
    public enum Stage { BEFORE_FEATURES, AFTER_FEATURES }

    /** Each ID gets an independent deterministic random stream. Null dimension applies to all dimensions. */
    public static Subscription decorate(RuleScript owner,String id,ResourceKey<Level> dimension,Stage stage,Consumer<Region> callback) {
        return owner.own(Decorations.add(ResourceLocation.parse(id),dimension,Objects.requireNonNull(stage),Objects.requireNonNull(callback)));
    }

    /** Main-thread natural spawn candidates. No registry mutation and no forced spawns. */
    public static Subscription spawns(RuleScript owner,ResourceKey<Level> dimension,String biomeTag,
            net.minecraft.world.entity.EntityType<?> type,int weight,int min,int max) {
        if(weight<1 || min<1 || max<min) throw new IllegalArgumentException("Invalid spawn weight or group");
        var tag=TagKey.create(Registries.BIOME,ResourceLocation.parse(biomeTag));
        var data=new net.minecraft.world.level.biome.MobSpawnSettings.SpawnerData(type,weight,min,max);
        return owner.own(VanillaEvents.on(net.neoforged.neoforge.event.level.LevelEvent.PotentialSpawns.class,e->{
            if(e.getMobCategory()==type.getCategory() && e.getLevel() instanceof net.minecraft.server.level.ServerLevel level
                    && (dimension==null || level.dimension().equals(dimension)) && level.getBiome(e.getPos()).is(tag))
                e.addSpawnerData(data);
        }));
    }

    /** Borrowed for one callback. X/Z are 0..15 local to the chunk, Y is the absolute block height. */
    public static final class Region {
        private WorldGenLevel world;
        private ChunkAccess chunk;
        private ChunkGenerator generator;
        private final RandomSource random;
        private final Thread thread=Thread.currentThread();
        public Region(WorldGenLevel world,ChunkAccess chunk,ChunkGenerator generator,ResourceLocation id) {
            this.world=world; this.chunk=chunk; this.generator=generator;
            long seed=world.getSeed() ^ (chunk.getPos().x*341873128712L) ^ (chunk.getPos().z*132897987541L);
            for(char c:id.toString().toCharArray()) seed=(seed^c)*1099511628211L;
            random=RandomSource.create(seed);
        }
        public void release() { world=null; chunk=null; generator=null; }
        private void check() {
            if(thread!=Thread.currentThread() || world==null) throw new IllegalStateException("Expired generation region");
        }
        private BlockPos pos(int x,int y,int z) {
            check();
            if ((x|z)<0 || (x|z)>15 || chunk.isOutsideBuildHeight(y)) throw new IndexOutOfBoundsException("Outside generation region");
            return chunk.getPos().getBlockAt(x,y,z);
        }
        public int minY() { check(); return chunk.getMinBuildHeight(); }
        public int maxYExclusive() { check(); return chunk.getMaxBuildHeight(); }
        public int seaLevel() { check(); return generator.getSeaLevel(); }
        public int originX() { check(); return chunk.getPos().getMinBlockX(); }
        public int originZ() { check(); return chunk.getPos().getMinBlockZ(); }
        public RandomSource random() { check(); return random; }
        public BlockState get(int x,int y,int z) { var at=pos(x,y,z); return chunk.getBlockState(at); }
        public boolean set(int x,int y,int z,BlockState state) {
            var at=pos(x,y,z);
            return world.setBlock(at,Objects.requireNonNull(state),2);
        }
        public int top(int x,int z) {
            var at=pos(x,minY(),z);
            return chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG,at.getX(),at.getZ());
        }
        public Holder<Biome> biome(int x,int y,int z) {
            var at=pos(x,y,z);
            return world.getBiome(at);
        }
        public boolean inBiomeTag(int x,int y,int z,String tag) {
            return biome(x,y,z).is(TagKey.create(Registries.BIOME,ResourceLocation.parse(tag)));
        }
        /** Place a configured feature directly, without the placed feature biome whitelist. */
        public boolean configured(String featureId,int x,int y,int z) {
            var at=pos(x,y,z);
            var feature=world.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).get(ResourceLocation.parse(featureId));
            return feature!=null && feature.place(world,generator,random,at);
        }
        /** Vanilla placement modifiers may extend into neighboring chunks within the decoration region. */
        public boolean place(String placedFeature,int x,int y,int z) {
            var at=pos(x,y,z);
            var feature=world.registryAccess().registryOrThrow(Registries.PLACED_FEATURE).get(ResourceLocation.parse(placedFeature));
            return feature!=null && feature.placeWithBiomeCheck(world,generator,random,at);
        }
    }
}

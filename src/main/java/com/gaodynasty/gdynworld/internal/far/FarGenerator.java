package com.gaodynasty.gdynworld.internal.far;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMap;
import net.minecraft.core.Registry;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.Mth;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.status.ChunkPyramid;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;

/**
 * 没去过的地方长什么样：用这个世界自己的地形生成器算，算完只留表面，不进世界、不存区块。种子一样，树也在真的位置上。
 * 不做洞穴、矿和建筑（村庄要走近了才有）。在远景的后台线程里用。
 */
final class FarGenerator {
    /** 只做看得见的几步：湖、地表装饰、植被、雪和冰。 */
    private static final int[] STEPS = {GenerationStep.Decoration.LAKES.ordinal(), GenerationStep.Decoration.LOCAL_MODIFICATIONS.ordinal(),
            GenerationStep.Decoration.SURFACE_STRUCTURES.ordinal(), GenerationStep.Decoration.VEGETAL_DECORATION.ordinal(), GenerationStep.Decoration.TOP_LAYER_MODIFICATION.ordinal()};

    private final ServerLevel level;
    private final ChunkGenerator generator;
    private final RandomState random;
    private final Registry<Biome> biomes;
    /** 一直报错的装饰不再试。 */
    private final Set<PlacedFeature> broken = java.util.Collections.synchronizedSet(new HashSet<>());

    FarGenerator(ServerLevel level) {
        this.level = level;
        generator = level.getChunkSource().getGenerator();
        random = level.getChunkSource().randomState();
        biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
    }

    // ---- 细的：真的生成 ----

    private static final class Slot extends GenerationChunkHolder {
        final ChunkAccess chunk;

        Slot(ChunkAccess chunk) {
            super(chunk.getPos());
            this.chunk = chunk;
        }

        @Override public ChunkAccess getChunkIfPresentUnchecked(ChunkStatus status) { return chunk; }
        @Override public ChunkStatus getPersistedStatus() { return ChunkStatus.CARVERS; }
        @Override public int getTicketLevel() { return 0; }
        @Override public int getQueueLevel() { return 0; }
    }

    /** 边上陪着的区块：只接住伸过去的树叶，群系现算。 */
    private final class Edge extends ProtoChunk {
        Edge(ChunkPos pos) {
            super(pos, UpgradeData.EMPTY, level, biomes, null);
        }

        @Override
        public Holder<Biome> getNoiseBiome(int x, int y, int z) {
            return generator.getBiomeSource().getNoiseBiome(x, y, z, random.sampler());
        }
    }

    /** 只算地表上下这一段：地下几百格的矿洞看不见，算它要占掉大半时间。 */
    private final class Slab extends ProtoChunk {
        final LevelHeightAccessor range;

        Slab(ChunkPos pos, LevelHeightAccessor range) {
            super(pos, UpgradeData.EMPTY, level, biomes, null);
            this.range = range;
        }

        @Override
        public LevelHeightAccessor getHeightAccessorForGeneration() {
            return range;
        }

        /** 有一列到底都没碰到地：猜的范围不够。 */
        boolean short_() {
            if (range.getHeight() == level.getHeight()) return false;
            for (int i = 0; i < 256; i++) {
                int y = getHeight(Heightmap.Types.OCEAN_FLOOR_WG, i & 15, i >> 4);
                if (y <= range.getMinBuildHeight() + 1 || y >= range.getMaxBuildHeight() - 1) return true;
            }
            return false;
        }
    }

    private Slab chunk(ChunkPos pos, boolean whole) {
        if (whole || !canRough()) return new Slab(pos, level);
        int low = generator.getSeaLevel() - 8, high = generator.getSeaLevel() + 8;
        for (int i = 0; i < 5; i++) {
            int y = height(pos.getMinBlockX() + (i & 1) * 15 + i / 4 * 8, pos.getMinBlockZ() + (i >> 1 & 1) * 15 + i / 4 * 8);
            low = Math.min(low, y);
            high = Math.max(high, y);
        }
        int from = Math.max(level.getMinBuildHeight(), Math.floorDiv(low - 32, 16) * 16), to = Math.min(level.getMaxBuildHeight(), Math.ceilDiv(high + 56, 16) * 16);
        return new Slab(pos, LevelHeightAccessor.create(from, to - from));
    }

    /** 地面大概多高，解一次就有。 */
    private int height(int x, int z) {
        return Mth.clamp((int) Math.round(128 * random.router().depth().compute(new DensityFunction.SinglePointContext(x, 0, z))), level.getMinBuildHeight() + 8, level.getMaxBuildHeight() - 16);
    }

    /** 各步花的时间，毫微秒：地形、装饰、扫描。 */
    final java.util.concurrent.atomic.AtomicLongArray spent = new java.util.concurrent.atomic.AtomicLongArray(4);

    /** 一块（4×4 个区块）里 {@code mask} 标着的那些。 */
    void fine(int tileX, int tileZ, int mask, FarData out) {
        if (!fine(tileX, tileZ, mask, out, false)) fine(tileX, tileZ, mask, out, true);
    }

    private boolean fine(int tileX, int tileZ, int mask, FarData out, boolean whole) {
        long t0 = System.nanoTime();
        int cx = tileX << 2, cz = tileZ << 2, middle = 2;
        var step = ChunkPyramid.GENERATION_PYRAMID.getStepTo(ChunkStatus.FEATURES);
        var noise = ChunkPyramid.GENERATION_PYRAMID.getStepTo(ChunkStatus.NOISE);
        var far = new Slot(new Edge(new ChunkPos(cx + middle, cz + middle)));   // 再远的只会被问「有没有建筑」，都答没有
        Slab[] chunks = new Slab[16];
        StaticCache2D<GenerationChunkHolder> cache = StaticCache2D.create(cx + middle, cz + middle, 12, (x, z) -> {
            int i = x - cx, j = z - cz;
            if (i < -1 || j < -1 || i > 4 || j > 4) return far;
            var pos = new ChunkPos(x, z);
            if (i < 0 || j < 0 || i > 3 || j > 3 || (mask >> (j * 4 + i) & 1) == 0) return new Slot(new Edge(pos));
            return new Slot(chunks[j * 4 + i] = chunk(pos, whole));
        });
        for (var c : chunks) if (c != null) biomes(c, new WorldGenRegion(level, cache, noise, c));   // 铺地表时会问到隔壁的群系
        long t1 = System.nanoTime();
        for (var c : chunks) if (c != null) {
            terrain(c, new WorldGenRegion(level, cache, noise, c));
            if (c.short_()) return false;
        }
        long t2 = System.nanoTime();
        for (var c : chunks) if (c != null) decorate(c, cache, step);
        long t3 = System.nanoTime();
        for (var c : chunks) if (c != null) FarChunk.of(level, c).into(out);
        spent.addAndGet(0, t1 - t0);
        spent.addAndGet(1, t2 - t1);
        spent.addAndGet(2, t3 - t2);
        spent.addAndGet(3, System.nanoTime() - t3);
        return true;
    }

    private void biomes(ProtoChunk c, WorldGenRegion region) {
        var structures = level.structureManager().forWorldGenRegion(region);
        if (generator.getClass() == NoiseBasedChunkGenerator.class) ((NoiseBasedChunkGenerator) generator).doCreateBiomes(Blender.empty(), random, structures, c);
        else generator.createBiomes(random, Blender.empty(), structures, c).join();
        c.setPersistedStatus(ChunkStatus.BIOMES);
    }

    private void terrain(ProtoChunk c, WorldGenRegion region) {
        var structures = level.structureManager().forWorldGenRegion(region);
        if (generator.getClass() == NoiseBasedChunkGenerator.class) {   // 直接在自己的线程上算，不去挤原版生成区块的线程
            var g = (NoiseBasedChunkGenerator) generator;
            var s = g.generatorSettings().value().noiseSettings().clampToHeightAccessor(c.getHeightAccessorForGeneration());
            int cells = Mth.floorDiv(s.height(), s.getCellHeight());
            if (cells > 0) g.doFill(Blender.empty(), structures, random, c, Mth.floorDiv(s.minY(), s.getCellHeight()), cells);
        } else generator.fillFromNoise(Blender.empty(), random, structures, c).join();
        c.setPersistedStatus(ChunkStatus.NOISE);
        generator.buildSurface(region, structures, random, c);
        c.setPersistedStatus(ChunkStatus.CARVERS);
        Heightmap.primeHeightmaps(c, EnumSet.of(Heightmap.Types.MOTION_BLOCKING, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Heightmap.Types.OCEAN_FLOOR, Heightmap.Types.WORLD_SURFACE));
    }

    /** 照 {@link ChunkGenerator#applyBiomeDecoration} 的次序和随机数，跳过地下的步骤。 */
    private void decorate(ProtoChunk c, StaticCache2D<GenerationChunkHolder> cache, ChunkStep step) {
        var region = new WorldGenRegion(level, cache, step, c);
        BlockPos origin = SectionPos.of(c.getPos(), level.getMinSection()).origin();
        var steps = generator.featuresPerStep.get();
        var r = new WorldgenRandom(new XoroshiroRandomSource(0));
        long seed = r.setDecorationSeed(level.getSeed(), origin.getX(), origin.getZ());
        Set<Holder<Biome>> near = new HashSet<>();
        for (LevelChunkSection s : c.getSections()) s.getBiomes().getAll(near::add);
        near.retainAll(generator.getBiomeSource().possibleBiomes());
        for (int k : STEPS) {
            if (k >= steps.size()) continue;
            var data = steps.get(k);
            int[] order = near.stream().map(b -> generator.getBiomeGenerationSettings(b).features()).filter(l -> l.size() > k)
                    .flatMap(l -> l.get(k).stream()).map(Holder::value).mapToInt(data.indexMapping()).distinct().sorted().toArray();
            for (int i : order) {
                PlacedFeature f = data.features().get(i);
                if (broken.contains(f)) continue;
                r.setFeatureSeed(seed, i, k);
                try {
                    f.placeWithBiomeCheck(region, generator, r, origin);
                } catch (RuntimeException e) {
                    broken.add(f);
                }
            }
        }
    }

    // ---- 粗的：只问高度和群系 ----

    private boolean measured, rough;

    /** 像主世界那样「深度随高度均匀变化」的地形，一次就能解出地面高度；别的维度没有粗的。 */
    synchronized boolean canRough() {
        if (measured) return rough;
        measured = true;
        if (!(generator instanceof NoiseBasedChunkGenerator)) return rough = false;
        var depth = random.router().depth();
        rough = true;
        for (int i = 0; i < 4; i++) {
            double a = depth.compute(new DensityFunction.SinglePointContext(i * 700, 0, i * -900)), b = depth.compute(new DensityFunction.SinglePointContext(i * 700, 128, i * -900));
            rough &= Math.abs(a - b - 1) < 0.01;
        }
        return rough;
    }

    private record Ground(BlockState top, BlockState side, BlockState deep, @Nullable BlockState leaves) {}

    /** 一格 {@code 1 << lod} 方块宽。 */
    @SuppressWarnings("unchecked")
    void rough(int tileX, int tileZ, int lod, FarData out) {
        int cell = 1 << lod, sea = generator.getSeaLevel();
        // 隔一格问一次，中间的插出来
        int n = FarData.SIZE / 2 + 1;
        int[] heights = new int[n * n];
        for (int i = 0; i < heights.length; i++) heights[i] = height((tileX * FarData.SIZE + i % n * 2) * cell, (tileZ * FarData.SIZE + i / n * 2) * cell);
        Holder<Biome> biome = null;
        Holder<?>[] row = new Holder<?>[FarData.SIZE / 2];
        IdMap<Holder<Biome>> ids = biomes.asHolderIdMap();
        var sampler = random.sampler();
        int water = id(Blocks.WATER.defaultBlockState());
        for (int cz = 0; cz < FarData.SIZE; cz++) for (int cx = 0; cx < FarData.SIZE; cx++) {
            int x = (tileX * FarData.SIZE + cx) * cell + cell / 2, z = (tileZ * FarData.SIZE + cz) * cell + cell / 2;
            int k = (cz >> 1) * n + (cx >> 1), y = switch ((cx & 1) + (cz & 1) * 2) {
                case 0 -> heights[k];
                case 1 -> heights[k] + heights[k + 1] >> 1;
                case 2 -> heights[k] + heights[k + n] >> 1;
                default -> heights[k] + heights[k + 1] + heights[k + n] + heights[k + n + 1] >> 2;
            };
            if ((cx & 1) == 0 && (cz & 1) == 0) row[cx >> 1] = generator.getBiomeSource().getNoiseBiome(x >> 2, Math.max(y, sea) >> 2, z >> 2, sampler);
            biome = (Holder<Biome>) row[cx >> 1];
            Ground g = ground(biome, y, sea, x, z);
            boolean wet = y + 1 < sea;
            // 树林：隔一格高一格，远看才是一片树冠，不是一块平板
            boolean tree = !wet && g.leaves != null && (Mth.murmurHash3Mixer(x * 31 + z) & 3) != 0;
            int top = y + 1 + (tree ? 5 + (Mth.murmurHash3Mixer(z * 17 + x) & 3) : 0);
            int[] runs = new int[(wet ? 2 : 1) * FarScan.INTS];
            int o = 0;
            if (wet) {
                runs[FarScan.TOP] = sea;
                runs[FarScan.BOTTOM] = y + 1;
                runs[FarScan.FLAGS] = FarScan.WATER | 15 << 4;
                runs[FarScan.UPPER] = runs[FarScan.SIDE] = runs[FarScan.DEEP] = water;
                o = FarScan.INTS;
            }
            runs[o + FarScan.TOP] = top;
            runs[o + FarScan.BOTTOM] = FarScan.GROUND;
            runs[o + FarScan.FLAGS] = FarScan.SOLID | (wet ? 0 : 15 << 4);
            runs[o + FarScan.UPPER] = id(tree ? g.leaves : g.top);
            runs[o + FarScan.SIDE] = id(tree ? g.leaves : g.side);
            runs[o + FarScan.DEEP] = id(tree ? g.leaves : g.deep);
            int i = cz * FarData.SIZE + cx;
            out.cells[i] = runs;
            out.biomes[i] = ids.getId(biome);
        }
    }

    private static int id(BlockState s) {
        return Block.BLOCK_STATE_REGISTRY.getId(s);
    }

    private static Ground ground(Block top, Block side, Block deep, @Nullable Block leaves) {
        return new Ground(top.defaultBlockState(), side.defaultBlockState(), deep.defaultBlockState(), leaves == null ? null : leaves.defaultBlockState());
    }

    private static Ground ground(Holder<Biome> b, int y, int sea, int x, int z) {
        if (y < sea) return b.is(BiomeTags.IS_OCEAN) ? ground(Blocks.GRAVEL, Blocks.GRAVEL, Blocks.STONE, null) : ground(Blocks.SAND, Blocks.SAND, Blocks.STONE, null);
        if (b.is(Biomes.DESERT) || b.is(BiomeTags.IS_BEACH)) return ground(Blocks.SAND, Blocks.SAND, Blocks.SANDSTONE, null);
        if (b.is(BiomeTags.IS_BADLANDS)) return ground(Blocks.RED_SAND, Blocks.ORANGE_TERRACOTTA, Blocks.TERRACOTTA, null);
        boolean snow = b.value().coldEnoughToSnow(new BlockPos(x, y, z));
        if (b.is(Biomes.STONY_PEAKS) || b.is(Biomes.STONY_SHORE) || b.is(Biomes.WINDSWEPT_GRAVELLY_HILLS)) return ground(Blocks.STONE, Blocks.STONE, Blocks.STONE, null);
        if (b.is(Biomes.FROZEN_PEAKS) || b.is(Biomes.JAGGED_PEAKS) || b.is(Biomes.SNOWY_SLOPES)) return ground(Blocks.SNOW_BLOCK, Blocks.SNOW_BLOCK, Blocks.STONE, null);
        if (b.is(Biomes.MUSHROOM_FIELDS)) return ground(Blocks.MYCELIUM, Blocks.DIRT, Blocks.STONE, null);
        Block leaves = b.is(BiomeTags.IS_TAIGA) || b.is(Biomes.GROVE) ? Blocks.SPRUCE_LEAVES : b.is(BiomeTags.IS_JUNGLE) ? Blocks.JUNGLE_LEAVES
                : b.is(Biomes.BIRCH_FOREST) || b.is(Biomes.OLD_GROWTH_BIRCH_FOREST) ? Blocks.BIRCH_LEAVES : b.is(Biomes.DARK_FOREST) ? Blocks.DARK_OAK_LEAVES
                : b.is(Biomes.MANGROVE_SWAMP) ? Blocks.MANGROVE_LEAVES : b.is(BiomeTags.IS_FOREST) ? Blocks.OAK_LEAVES : null;
        return ground(snow ? Blocks.SNOW_BLOCK : Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.STONE, leaves);
    }
}

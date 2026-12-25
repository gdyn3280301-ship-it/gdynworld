package com.gaodynasty.gdynworld.internal.physics.space;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.LightChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.SavedTick;
import net.minecraft.world.ticks.ScheduledTick;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * 隐藏世界的区块来源：不加载、不生成、不存盘，只有挂上来的船。每艘船一块地，边长 {@link #SIZE} 个区块，
 * 地里问到哪个区块就当场有哪个（活塞可以把方块推出原来的范围），地外面全是空的。
 */
final class SpaceChunks extends ServerChunkCache {
    static final int SIZE = 128;
    private static final int ROW = 1024;
    /** 从一千六百万格开外排起：万一哪个原版包漏到客户端，也碰不到玩家身边的真方块。 */
    static final int FAR = 7812 * SIZE;

    private static int chunkX(int land) {
        return FAR + land % ROW * SIZE + SIZE / 2;
    }

    private static int chunkZ(int land) {
        return FAR + land / ROW * SIZE + SIZE / 2;
    }

    /** 这块地的第 (0,0,0) 格，客户端用同一套坐标。 */
    static BlockPos base(net.minecraft.world.level.LevelHeightAccessor level, int land) {
        return new BlockPos(chunkX(land) << 4, level.getMinSection() + level.getSectionsCount() / 2 << 4, chunkZ(land) << 4);
    }

    /** 这个位置在第几块地。 */
    static int land(BlockPos at) {
        return Math.floorDiv((at.getX() >> 4) - FAR, SIZE) + Math.floorDiv((at.getZ() >> 4) - FAR, SIZE) * ROW;
    }

    /** 一艘挂着的船。 */
    final class Slot {
        final SpaceBlocks blocks;
        final Long2ObjectLinkedOpenHashMap<LevelChunk> chunks = new Long2ObjectLinkedOpenHashMap<>();
        final int chunkX, chunkZ;   // 船内 (0, 0) 那一列对应的区块
        /** 上次有人来问是什么时候。 */
        int touched = clock;

        Slot(SpaceBlocks blocks) {
            this.blocks = blocks;
            chunkX = chunkX(blocks.land);
            chunkZ = chunkZ(blocks.land);
        }

        /** 里面有东西要推进：方块实体、定时刻、随机刻。 */
        boolean busy() {
            for (LevelChunk c : chunks.values()) {
                if (!c.getBlockEntities().isEmpty() || c.getBlockTicks().count() > 0 || c.getFluidTicks().count() > 0) return true;
                for (LevelChunkSection s : c.getSections()) if (s.isRandomlyTicking()) return true;
            }
            return false;
        }

        LevelChunk chunk(int x, int z) {
            LevelChunk c = chunks.get(ChunkPos.asLong(x, z));
            return c != null ? c : open(this, x, z, List.of(), List.of());
        }

        /** 把现在的方块实体和定时刻抄一份出来，坐标换成船内的。 */
        void write(SpaceBlocks out) {
            BlockPos base = base(this), back = BlockPos.ZERO.subtract(base);
            long now = level.getGameTime();
            for (BlockPos pos : ((SpaceLevel) level).tickOrder(this)) {
                CompoundTag tag = chunk(pos.getX() >> 4, pos.getZ() >> 4).getBlockEntityNbtForSaving(pos, level.registryAccess());
                if (tag != null) {
                    shift(tag, back);
                    out.entities.add(tag);
                }
            }
            for (LevelChunk c : chunks.values()) {
                saved(((LevelChunkTicks<Block>) c.getBlockTicks()), now, back, out.blockTicks);
                saved(((LevelChunkTicks<Fluid>) c.getFluidTicks()), now, back, out.fluidTicks);
            }
        }
    }

    private final SpaceLight light;
    private final Long2ObjectOpenHashMap<Slot> slots = new Long2ObjectOpenHashMap<>();
    /** 十秒没人问、里面也没有东西要推进的：只留方块数据，区块扔掉，问到再挂。 */
    private final Long2ObjectOpenHashMap<SpaceBlocks> dozing = new Long2ObjectOpenHashMap<>();
    private static final int IDLE = 200;
    private int clock;
    private final Thread thread = Thread.currentThread();
    /** 船内第 0 段是隐藏世界的第几段：放在正中，上下留一样多。 */
    final int sectionY;
    private int nextLand;
    @Nullable
    private Slot last;

    SpaceChunks(SpaceLevel level, MinecraftServer server, ChunkGenerator generator, ChunkProgressListener progress) {
        super(level, server.storageSource, server.getFixerUpper(), server.getStructureManager(), server.executor, generator,
                2, 2, false, progress, (pos, status) -> {}, () -> server.overworld().getDataStorage());
        light = new SpaceLight(this, chunkMap);
        sectionY = level.getMinSection() + level.getSectionsCount() / 2;
    }

    // ---- 挂上和收回 ----

    BlockPos base(Slot slot) {
        return new BlockPos(slot.chunkX << 4, sectionY << 4, slot.chunkZ << 4);
    }

    void attach(SpaceBlocks blocks) {
        if (blocks.slot != null) throw new IllegalStateException("Already running");
        if (blocks.land < 0) blocks.land = nextLand;
        if (blocks.land != PartCell.LAND) nextLand = Math.max(nextLand, blocks.land + 1);
        if (nextLand == PartCell.DRAFT) nextLand = PartCell.LAND + 1;
        rouse(blocks);
        Slot slot = new Slot(blocks);
        slots.put(key(slot.chunkX, slot.chunkZ), slot);
        blocks.slot = slot;
        BlockPos base = base(slot);
        List<SavedTick<Block>> blockTicks = moved(blocks.blockTicks, base);
        List<SavedTick<Fluid>> fluidTicks = moved(blocks.fluidTicks, base);
        for (long s : blocks.sections.keySet().toLongArray()) {
            int x = slot.chunkX + SectionPos.x(s), z = slot.chunkZ + SectionPos.z(s);
            if (!slot.chunks.containsKey(ChunkPos.asLong(x, z))) open(slot, x, z, blockTicks, fluidTicks);
        }
        for (CompoundTag tag : blocks.entities) {
            CompoundTag t = tag.copy();
            BlockPos pos = shift(t, base);
            LevelChunk c = slot.chunk(pos.getX() >> 4, pos.getZ() >> 4);
            c.setBlockEntityNbt(t);
            c.getBlockEntity(pos);   // 马上变成真的，按存下的顺序登记推进
        }
        blocks.entities.clear();
        blocks.blockTicks.clear();
        blocks.fluidTicks.clear();
    }

    void detach(SpaceBlocks blocks) {
        rouse(blocks);
        Slot slot = blocks.slot;
        if (slot == null) return;
        slot.write(blocks);
        for (LevelChunk c : slot.chunks.values()) {
            level.unload(c);
            c.setLoaded(false);
            for (int i = 0; i < c.getSectionsCount(); i++) {
                long key = SectionPos.asLong(c.getPos().x - slot.chunkX, c.getSectionYFromSectionIndex(i) - sectionY, c.getPos().z - slot.chunkZ);
                if (c.getSection(i).hasOnlyAir()) blocks.sections.remove(key);
                else blocks.sections.put(key, c.getSection(i));
            }
        }
        slots.remove(key(slot.chunkX, slot.chunkZ));
        last = null;
        blocks.slot = null;
    }

    private void rouse(SpaceBlocks blocks) {
        if (!blocks.dozing) return;
        blocks.dozing = false;
        dozing.remove(key(chunkX(blocks.land), chunkZ(blocks.land)));
    }

    private LevelChunk open(Slot slot, int x, int z, List<SavedTick<Block>> blockTicks, List<SavedTick<Fluid>> fluidTicks) {
        ChunkPos pos = new ChunkPos(x, z);
        LevelChunkSection[] sections = new LevelChunkSection[level.getSectionsCount()];
        var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        for (int i = 0; i < sections.length; i++) {
            long key = SectionPos.asLong(x - slot.chunkX, level.getSectionYFromSectionIndex(i) - sectionY, z - slot.chunkZ);
            LevelChunkSection own = slot.blocks.sections.get(key);
            if (own == null) slot.blocks.sections.put(key, own = new LevelChunkSection(biomes));   // 空段也交给船：之后往里放方块，船立刻看得到
            sections[i] = own;
        }
        LevelChunk c = new LevelChunk(level, pos, UpgradeData.EMPTY, new LevelChunkTicks<>(in(blockTicks, pos)), new LevelChunkTicks<>(in(fluidTicks, pos)),
                0, sections, null, null);
        // 全空的高度图本来就是对的，从头扫一遍很贵
        boolean bare = true;
        for (LevelChunkSection s : sections) bare &= s.hasOnlyAir();
        if (!bare) Heightmap.primeHeightmaps(c, ChunkStatus.FULL.heightmapsAfter());
        c.setFullStatus(() -> FullChunkStatus.BLOCK_TICKING);
        slot.chunks.put(pos.toLong(), c);
        c.unpackTicks(level.getGameTime());
        c.registerTickContainerInLevel(level);
        c.setLoaded(true);
        return c;
    }

    private static <T> List<SavedTick<T>> in(List<SavedTick<T>> ticks, ChunkPos pos) {
        return ticks.stream().filter(t -> t.pos().getX() >> 4 == pos.x && t.pos().getZ() >> 4 == pos.z).toList();
    }

    private static <T> List<SavedTick<T>> moved(List<SavedTick<T>> ticks, BlockPos by) {
        return ticks.stream().map(t -> new SavedTick<>(t.type(), t.pos().offset(by), t.delay(), t.priority())).toList();
    }

    private static <T> void saved(LevelChunkTicks<T> ticks, long now, BlockPos by, List<SavedTick<T>> out) {
        ticks.getAll().sorted(ScheduledTick.DRAIN_ORDER)
                .forEach(t -> out.add(new SavedTick<>(t.type(), t.pos().offset(by), (int) (t.triggerTick() - now), t.priority())));
    }

    private static BlockPos shift(CompoundTag tag, BlockPos by) {
        BlockPos p = new BlockPos(tag.getInt("x") + by.getX(), tag.getInt("y") + by.getY(), tag.getInt("z") + by.getZ());
        tag.putInt("x", p.getX());
        tag.putInt("y", p.getY());
        tag.putInt("z", p.getZ());
        return p;
    }

    // ---- 查地 ----

    private static long key(int x, int z) {
        return ChunkPos.asLong(Math.floorDiv(x, SIZE), Math.floorDiv(z, SIZE));
    }

    @Nullable
    Slot slot(int x, int z) {
        Slot s = last;
        if (s != null && Math.floorDiv(x, SIZE) == Math.floorDiv(s.chunkX, SIZE) && Math.floorDiv(z, SIZE) == Math.floorDiv(s.chunkZ, SIZE)) {
            s.touched = clock;
            return s;
        }
        long k = key(x, z);
        s = slots.get(k);
        if (s == null && !dozing.isEmpty() && Thread.currentThread() == thread) {
            SpaceBlocks b = dozing.get(k);
            if (b != null) {
                attach(b);
                s = b.slot;
            }
        }
        if (s != null) {
            last = s;
            s.touched = clock;
        }
        return s;
    }

    int count() {
        return slots.size();
    }

    // ---- 原版来问 ----

    @Override
    public ChunkAccess getChunk(int x, int z, ChunkStatus status, boolean require) {
        if (Thread.currentThread() != thread) return level.getServer().submit(() -> getChunk(x, z, status, require)).join();
        Slot s = slot(x, z);
        if (s != null) return s.chunk(x, z);
        return require ? new EmptyLevelChunk(level, new ChunkPos(x, z), level.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.PLAINS)) : null;
    }

    @Override
    public LevelChunk getChunkNow(int x, int z) {
        if (Thread.currentThread() != thread) return null;
        Slot s = slot(x, z);
        return s == null ? null : s.chunk(x, z);
    }

    @Override
    public boolean hasChunk(int x, int z) {
        return slot(x, z) != null;
    }

    @Override
    public LightChunk getChunkForLighting(int x, int z) {
        return null;
    }

    @Override
    public boolean isPositionTicking(long pos) {
        return slot(ChunkPos.getX(pos), ChunkPos.getZ(pos)) != null;
    }

    @Override
    public ThreadedLevelLightEngine getLightEngine() {
        return light == null ? super.getLightEngine() : light;
    }

    @Override
    public void onLightUpdate(LightLayer type, SectionPos pos) {}

    @Override
    public void blockChanged(BlockPos pos) {
        Slot s = slot(pos.getX() >> 4, pos.getZ() >> 4);
        if (s != null && s.blocks.piece != null) s.blocks.piece.updated(pos);
    }

    /** 原版在这里加载卸载区块、刷怪、推进随机刻、发方块。这里只剩随机刻。 */
    @Override
    public void tick(BooleanSupplier hasTimeLeft, boolean tickChunks) {
        if (!tickChunks || !level.tickRateManager().runsNormally()) return;
        int speed = level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING);
        clock++;
        for (Slot s : new ArrayList<>(slots.values())) {
            if (clock - s.touched > IDLE && s.blocks.piece != null) {
                if (s.busy()) s.touched = clock - IDLE + 20;   // 一秒后再看
                else {
                    detach(s.blocks);
                    s.blocks.dozing = true;
                    dozing.put(key(s.chunkX, s.chunkZ), s.blocks);
                    continue;
                }
            }
            for (LevelChunk c : new ArrayList<>(s.chunks.values())) {
                for (LevelChunkSection section : c.getSections()) {
                    if (section.isRandomlyTicking()) {
                        level.tickChunk(c, speed);
                        break;
                    }
                }
            }
        }
    }

    @Override
    public void save(boolean flush) {}

    @Override
    public int getLoadedChunksCount() {
        int n = 0;
        for (Slot s : slots.values()) n += s.chunks.size();
        return n;
    }
}

package com.gaodynasty.gdynworld.internal.far;

import com.mojang.serialization.Codec;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMap;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import org.jetbrains.annotations.Nullable;

/** 服务端的一个区块：正加载着的（拷贝）、存档里的，或者刚在后台生成的。天光没有现成的就按「头顶有没有挡住」估。 */
final class FarChunk extends FarScan {
    private static final Codec<PalettedContainer<BlockState>> STATES = PalettedContainer.codecRW(Block.BLOCK_STATE_REGISTRY, BlockState.CODEC,
            PalettedContainer.Strategy.SECTION_STATES, Blocks.AIR.defaultBlockState());

    final int x, z;
    private final int minY;
    private final boolean hasSky;
    private final IdMap<Holder<Biome>> ids;
    private final @Nullable PalettedContainerRO<BlockState>[] states;
    private final @Nullable PalettedContainerRO<Holder<Biome>>[] biomes;
    private final @Nullable DataLayer[] block;
    /** 每列从上往下第一块挡光的方块的高度。 */
    private final int[] roof = new int[256];

    @SuppressWarnings("unchecked")
    private FarChunk(ServerLevel level, int x, int z) {
        this.x = x;
        this.z = z;
        minY = level.getMinBuildHeight();
        hasSky = level.dimensionType().hasSkyLight();
        ids = level.registryAccess().registryOrThrow(Registries.BIOME).asHolderIdMap();
        int n = level.getSectionsCount();
        states = new PalettedContainerRO[n];
        biomes = new PalettedContainerRO[n];
        block = new DataLayer[n];
    }

    /** 服务端主线程：把加载着的区块拷出来。 */
    static FarChunk copy(ServerLevel level, LevelChunk c) {
        var out = new FarChunk(level, c.getPos().x, c.getPos().z);
        var light = level.getLightEngine().getLayerListener(LightLayer.BLOCK);
        for (int i = 0; i < out.states.length; i++) {
            var s = c.getSection(i);
            if (!s.hasOnlyAir()) out.states[i] = s.getStates().copy();
            out.biomes[i] = s.getBiomes();
            out.block[i] = light.getDataLayerData(net.minecraft.core.SectionPos.of(c.getPos(), c.getSectionYFromSectionIndex(i)));
        }
        return out;
    }

    static FarChunk of(ServerLevel level, ChunkAccess c) {
        var out = new FarChunk(level, c.getPos().x, c.getPos().z);
        for (int i = 0; i < out.states.length; i++) {
            var s = c.getSection(i);
            if (!s.hasOnlyAir()) out.states[i] = s.getStates();
            out.biomes[i] = s.getBiomes();
        }
        return out;
    }

    /** 存档里的；没生成完的返回 null。 */
    static @Nullable FarChunk read(ServerLevel level, int x, int z, CompoundTag tag) {
        String status = tag.getString("Status");
        if (!status.equals("minecraft:full") && !status.equals("full")) return null;
        var registry = level.registryAccess().registryOrThrow(Registries.BIOME);
        var codec = PalettedContainer.codecRO(registry.asHolderIdMap(), registry.holderByNameCodec(), PalettedContainer.Strategy.SECTION_BIOMES,
                registry.getHolderOrThrow(Biomes.PLAINS));
        var out = new FarChunk(level, x, z);
        var sections = tag.getList("sections", Tag.TAG_COMPOUND);
        for (int k = 0; k < sections.size(); k++) {
            var s = sections.getCompound(k);
            int i = level.getSectionIndexFromSectionY(s.getByte("Y"));
            if (i < 0 || i >= out.states.length) continue;
            if (s.contains("block_states", Tag.TAG_COMPOUND)) {
                var states = STATES.parse(NbtOps.INSTANCE, s.getCompound("block_states")).result();
                if (states.isEmpty()) return null;
                if (states.get().maybeHas(b -> !b.isAir())) out.states[i] = states.get();
            }
            if (s.contains("biomes", Tag.TAG_COMPOUND)) out.biomes[i] = codec.parse(NbtOps.INSTANCE, s.getCompound("biomes")).result().orElse(null);
            if (s.contains("BlockLight", Tag.TAG_BYTE_ARRAY) && s.getByteArray("BlockLight").length == DataLayer.SIZE) out.block[i] = new DataLayer(s.getByteArray("BlockLight"));
        }
        return out;
    }

    /** 写进所在的那一块。 */
    void into(FarData d) {
        int high = states.length - 1;
        while (high >= 0 && states[high] == null) high--;
        int top = minY + high * 16 + 15, floor = Integer.MAX_VALUE;
        if (hasSky) for (int i = 0; i < 256; i++) {
            int y = top;
            for (; y >= minY; y--) {
                if (empty(y)) {
                    y = y >> 4 << 4;
                    continue;
                }
                BlockState s = state(i & 15, y, i >> 4);
                if (s != null && s.canOcclude() && kind(s) == SOLID) break;
            }
            roof[i] = y;
            floor = Math.min(floor, y);
        }
        floor = hasSky ? Math.max(minY, (floor >> 4 << 4) - 16) : minY;
        int ox = (x & 3) << 4, oz = (z & 3) << 4;
        for (int cz = 0; cz < 16; cz++) for (int cx = 0; cx < 16; cx++) {
            int[] runs = high < 0 ? new int[0] : column(cx, cz, top, floor, hasSky);
            int i = (oz + cz) * FarData.SIZE + ox + cx;
            d.cells[i] = runs;
            d.biomes[i] = biome(cx, runs.length == 0 ? 64 : runs[TOP], cz);
        }
    }

    private int biome(int x, int y, int z) {
        var b = biomes[Math.clamp(y - minY >> 4, 0, biomes.length - 1)];
        return b == null ? 0 : ids.getId(b.get(x >> 2, y - minY >> 2 & 3, z >> 2));
    }

    @Override
    protected @Nullable BlockState state(int x, int y, int z) {
        int i = y - minY >> 4;
        return i < 0 || i >= states.length || states[i] == null ? null : states[i].get(x, y - minY & 15, z);
    }

    @Override
    protected boolean empty(int y) {
        int i = y - minY >> 4;
        return i < 0 || i >= states.length || states[i] == null;
    }

    @Override
    protected int sky(int x, int y, int z) {
        return !hasSky ? 0 : y > roof[z << 4 | x] ? 15 : 0;
    }

    @Override
    protected int light(int x, int y, int z) {
        int i = y - minY >> 4;
        return i < 0 || i >= block.length || block[i] == null ? 0 : block[i].get(x, y - minY & 15, z);
    }
}

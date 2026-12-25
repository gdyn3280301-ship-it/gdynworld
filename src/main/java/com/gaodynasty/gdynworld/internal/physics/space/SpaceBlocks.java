package com.gaodynasty.gdynworld.internal.physics.space;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.SavedTick;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 一艘船自己的方块，坐标从船的原点算起。没挂到隐藏世界时只有这些数据，什么都不推进。
 * 挂上以后方块段是同一个对象，两边看到的一样；方块实体和定时刻在隐藏世界里，收回时才写回这里。
 */
public final class SpaceBlocks {
    /** 键是船内的段坐标（{@link SectionPos#asLong}）。 */
    final Long2ObjectLinkedOpenHashMap<LevelChunkSection> sections = new Long2ObjectLinkedOpenHashMap<>();
    /** 方块实体的存档，x、y、z 是船内坐标，按推进顺序排（漏斗一串时先后有影响）。 */
    final List<CompoundTag> entities = new ArrayList<>();
    final List<SavedTick<Block>> blockTicks = new ArrayList<>();
    final List<SavedTick<Fluid>> fluidTicks = new ArrayList<>();
    @Nullable
    SpaceChunks.Slot slot;
    /** 属于哪个物体身上的哪一片，单独测试时是 null。 */
    @Nullable
    Piece piece;
    /** 这艘船在隐藏世界里的地，第一次挂上时分到，以后不换：有的机器会把自己的绝对坐标存下来。 */
    int land = -1;

    public BlockState get(BlockPos cell) {
        LevelChunkSection s = sections.get(SectionPos.asLong(cell));
        return s == null ? Blocks.AIR.defaultBlockState() : s.getBlockState(cell.getX() & 15, cell.getY() & 15, cell.getZ() & 15);
    }

    public boolean running() {
        return slot != null;
    }

    /** 闲着收起来了，有人来问这块地就自己挂回去。 */
    boolean dozing;

    /** 问得到：正挂着，或者一问就挂上。 */
    boolean here() {
        return slot != null || dozing;
    }

    public int sectionCount() {
        return sections.size();
    }

    public int entityCount() {
        return entities.size();
    }

    // ---- 存档 ----

    private static final Codec<PalettedContainer<BlockState>> STATES = PalettedContainer.codecRW(Block.BLOCK_STATE_REGISTRY, BlockState.CODEC,
            PalettedContainer.Strategy.SECTION_STATES, Blocks.AIR.defaultBlockState());

    /** 正挂着也能存，不用先收回。 */
    CompoundTag save() {
        var t = new CompoundTag();
        t.putInt("land", land);
        var list = new ListTag();
        for (var e : sections.long2ObjectEntrySet()) {
            if (e.getValue().hasOnlyAir()) continue;
            var s = new CompoundTag();
            s.putLong("at", e.getLongKey());
            s.put("states", STATES.encodeStart(NbtOps.INSTANCE, e.getValue().getStates()).getOrThrow());
            list.add(s);
        }
        t.put("sections", list);
        SpaceBlocks now = this;
        if (slot != null) {
            now = new SpaceBlocks();
            slot.write(now);
        }
        var bes = new ListTag();
        bes.addAll(now.entities);
        t.put("entities", bes);
        var blocks = new ListTag();
        for (var k : now.blockTicks) blocks.add(k.save(b -> BuiltInRegistries.BLOCK.getKey(b).toString()));
        t.put("blockTicks", blocks);
        var fluids = new ListTag();
        for (var k : now.fluidTicks) fluids.add(k.save(f -> BuiltInRegistries.FLUID.getKey(f).toString()));
        t.put("fluidTicks", fluids);
        return t;
    }

    static SpaceBlocks load(CompoundTag t, Registry<Biome> biomes) {
        var out = new SpaceBlocks();
        out.land = t.getInt("land");
        for (Tag raw : t.getList("sections", Tag.TAG_COMPOUND)) {
            var s = (CompoundTag) raw;
            var states = STATES.parse(NbtOps.INSTANCE, s.getCompound("states")).promotePartial(e -> LogUtils.getLogger().error("Lost blocks on a body: {}", e)).getOrThrow();
            out.sections.put(s.getLong("at"), new LevelChunkSection(states, new LevelChunkSection(biomes).getBiomes()));
        }
        for (Tag raw : t.getList("entities", Tag.TAG_COMPOUND)) out.entities.add((CompoundTag) raw);
        for (Tag raw : t.getList("blockTicks", Tag.TAG_COMPOUND))
            SavedTick.loadTick((CompoundTag) raw, id -> BuiltInRegistries.BLOCK.getOptional(ResourceLocation.tryParse(id))).ifPresent(out.blockTicks::add);
        for (Tag raw : t.getList("fluidTicks", Tag.TAG_COMPOUND))
            SavedTick.loadTick((CompoundTag) raw, id -> BuiltInRegistries.FLUID.getOptional(ResourceLocation.tryParse(id))).ifPresent(out.fluidTicks::add);
        return out;
    }
}

package com.gaodynasty.gdynworld.internal.chunk;

import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import com.google.common.collect.MapMaker;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.FutureTask;

/**
 * 存区块时主线程最费时的是把每段方块打包成存档格式。这里主线程只拷一份，先放一个空的占位标签，后台打包好再填进去；
 * 存盘线程写之前会等它填完，中途有人要读这个区块也一样等。读的时候反过来，后台先拆好，主线程直接拿。
 */
public final class SectionPack {
    private static final Map<CompoundTag, FutureTask<Void>> PACKING = new MapMaker().weakKeys().makeMap();
    private static final Map<CompoundTag, DataResult<?>> PARSED = new MapMaker().weakKeys().makeMap();
    /** 正在主线程上存的这个区块攒下的活，没在存就是空。 */
    private static final ThreadLocal<List<Runnable>> LATER = new ThreadLocal<>();

    private SectionPack() {}

    // ---- 存 ----

    public static void begin() {
        if (ChunkConfig.storage) LATER.set(new ArrayList<>());
    }

    /** 不在存、或者关着，返回 null。 */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static @Nullable DataResult<Tag> later(Codec<?> codec, Object container) {
        var later = LATER.get();
        if (later == null || !(container instanceof PalettedContainer<?> live)) return null;
        var copy = live.copy();
        var tag = new CompoundTag();
        later.add(() -> {
            var full = (CompoundTag) ((Codec<Object>) (Codec) codec).encodeStart(NbtOps.INSTANCE, copy).getOrThrow();
            for (String key : full.getAllKeys()) tag.put(key, full.get(key));
        });
        return DataResult.success(tag);
    }

    /** 主线程的部分做完了，开始在后台打包。 */
    public static void send(CompoundTag chunk) {
        var later = LATER.get();
        LATER.remove();
        if (later == null || later.isEmpty()) return;
        var task = new FutureTask<Void>(() -> later.forEach(Runnable::run), null);
        PACKING.put(chunk, task);
        Workers.compute().execute(task);
    }

    public static void end() {
        LATER.remove();
    }

    /** 等它填完；还没轮到就自己做。没有这回事就什么也不做。 */
    public static void finish(@Nullable CompoundTag chunk) {
        var task = chunk == null ? null : PACKING.remove(chunk);
        if (task == null) return;
        task.run();
        try {
            task.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException e) {
            LogUtils.getLogger().error("Chunk {}, {} could not be packed for saving", chunk.getInt("xPos"), chunk.getInt("zPos"), e.getCause());
        }
    }

    public static boolean packing(@Nullable CompoundTag chunk) {
        return chunk != null && PACKING.containsKey(chunk);
    }

    // ---- 读 ----

    /** 后台线程上先拆好。出错的不留，主线程照原版再拆一遍、报原版的错。 */
    public static void parse(CompoundTag chunk, Codec<? extends PalettedContainerRO<?>> blocks, Codec<? extends PalettedContainerRO<?>> biomes) {
        ListTag sections = chunk.getList("sections", Tag.TAG_COMPOUND);
        for (int i = 0; i < sections.size(); i++) {
            CompoundTag s = sections.getCompound(i);
            one(s, "block_states", blocks);
            one(s, "biomes", biomes);
        }
    }

    private static void one(CompoundTag section, String key, Codec<?> codec) {
        if (!section.contains(key, Tag.TAG_COMPOUND)) return;
        CompoundTag tag = section.getCompound(key);
        var result = codec.parse(NbtOps.INSTANCE, tag);
        if (result.isSuccess()) PARSED.put(tag, result);
    }

    public static @Nullable DataResult<?> parsed(Object tag) {
        return tag instanceof CompoundTag t ? PARSED.remove(t) : null;
    }
}

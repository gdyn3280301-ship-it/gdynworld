package com.gaodynasty.gdynworld.internal.slot;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * 世界存档里「哪个 ID 占了哪个空位」（按池子分组，存在主世界）。一个 ID 占了就一直是它的，脚本删了也不让出来，
 * 免得旧存档里的效果读出来变成别的。
 */
public final class SlotAssignments extends SavedData {
    private static final String NAME = "lordera_slots";

    private final Map<String, Map<String, Integer>> byId = new HashMap<>();
    private final Map<String, Map<Integer, String>> byIndex = new HashMap<>();

    private static final SavedData.Factory<SlotAssignments> FACTORY =
            new SavedData.Factory<>(SlotAssignments::new, SlotAssignments::load, null);
    private static final java.util.Map<net.minecraft.server.level.ServerLevel, SlotAssignments> LIVE =
            com.gaodynasty.gdynworld.api.script.PerLevel.map();

    public static SlotAssignments get(MinecraftServer server) {
        var world = server.overworld();
        if (!server.isSameThread()) return world.getDataStorage().computeIfAbsent(FACTORY, NAME);
        return LIVE.computeIfAbsent(world, level -> level.getDataStorage().computeIfAbsent(FACTORY, NAME));
    }

    /** 这个 ID 在这个池子里的位，没占过返回 -1。 */
    public int index(SlotPool<?> pool, String id) {
        Integer i = byId.getOrDefault(pool.key, Map.of()).get(id);
        return i == null || i >= pool.size() ? -1 : i;
    }

    /** 这个位上的 ID。 */
    @Nullable
    public String idAt(SlotPool<?> pool, int index) {
        return byIndex.getOrDefault(pool.key, Map.of()).get(index);
    }

    public Map<Integer, String> used(SlotPool<?> pool) {
        return byIndex.getOrDefault(pool.key, Map.of());
    }

    /**
     * 占一个位（已经占过的直接返回）。已用加上留的空位（服务端设置 {@code slots.spare}）超过现在的数量时，
     * 下次启动按 已用 + 空位 注册；用完返回 -1（这一个也算进下次的数量）。
     */
    public int assign(SlotPool<?> pool, String id) {
        int have = index(pool, id);
        if (have >= 0) {
            return have;
        }
        Map<Integer, String> taken = byIndex.computeIfAbsent(pool.key, k -> new HashMap<>());
        int free = -1;
        for (int i = 0; i < pool.size(); i++) {
            if (!taken.containsKey(i)) {
                free = i;
                break;
            }
        }
        int spare = com.gaodynasty.gdynworld.internal.config.GdynServerConfig.slotSpare();
        if (free < 0) {
            SlotPool.wantAtLeast(pool.key, taken.size() + 1 + spare);
            return -1;
        }
        taken.put(free, id);
        byId.computeIfAbsent(pool.key, k -> new HashMap<>()).put(id, free);
        if (taken.size() + spare > pool.size()) {
            SlotPool.wantAtLeast(pool.key, taken.size() + spare);
        }
        setDirty();
        return free;
    }

    /** 显式释放一个历史槽位 ID（仅限已卸载/未绑定条目调用）。返回被释放的索引，不存在返回 -1。 */
    public int release(SlotPool<?> pool, String id) {
        Map<String, Integer> ids = byId.get(pool.key);
        if (ids == null) {
            return -1;
        }
        Integer idx = ids.remove(id);
        if (idx == null) {
            return -1;
        }
        Map<Integer, String> indices = byIndex.get(pool.key);
        if (indices != null) {
            indices.remove(idx);
        }
        setDirty();
        return idx;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        byId.forEach((pool, ids) -> {
            CompoundTag t = new CompoundTag();
            ids.forEach(t::putInt);
            tag.put(pool, t);
        });
        return tag;
    }

    private static SlotAssignments load(CompoundTag tag, HolderLookup.Provider registries) {
        SlotAssignments a = new SlotAssignments();
        for (String pool : tag.getAllKeys()) {
            CompoundTag t = tag.getCompound(pool);
            for (String id : t.getAllKeys()) {
                int i = t.getInt(id);
                a.byId.computeIfAbsent(pool, k -> new HashMap<>()).put(id, i);
                a.byIndex.computeIfAbsent(pool, k -> new HashMap<>()).put(i, id);
            }
        }
        return a;
    }
}

package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;

/**
 * 全服的脚本状态（存在主世界）：挂载 ID 计数器、规则脚本的挂载、每个维度的维度脚本挂载。
 */
public final class ScriptState extends SavedData {
    private static final String NAME = GdynWorld.MOD_ID + "_scripts";

    private long nextId = 1;
    final AttachmentList rule = new AttachmentList();
    /** 全服参数（{@code Param.global()}），按 {@code 类名.id}。 */
    final CompoundTag globalParams = new CompoundTag();
    private final Map<String, AttachmentList> dims = new HashMap<>();
    /** 单独编辑过的区块的挂载（维度 → 区块 → 列表）；没编辑过的区块用默认启用的区块脚本，不存。 */
    private final Map<String, Map<Long, AttachmentList>> chunks = new HashMap<>();

    private static final SavedData.Factory<ScriptState> FACTORY =
            new SavedData.Factory<>(ScriptState::new, ScriptState::load, null);
    private static final java.util.Map<net.minecraft.server.level.ServerLevel, ScriptState> LIVE =
            com.gaodynasty.gdynworld.api.script.PerLevel.map();

    public static ScriptState get(MinecraftServer server) {
        var world = server.overworld();
        if (!server.isSameThread()) return world.getDataStorage().computeIfAbsent(FACTORY, NAME);
        return LIVE.computeIfAbsent(world, level -> level.getDataStorage().computeIfAbsent(FACTORY, NAME));
    }

    long nextId() {
        setDirty();
        return nextId++;
    }

    @org.jetbrains.annotations.Nullable
    AttachmentList chunk(String dim, long chunk) {
        Map<Long, AttachmentList> m = chunks.get(dim);
        return m != null ? m.get(chunk) : null;
    }

    void putChunk(String dim, long chunk, AttachmentList list) {
        chunks.computeIfAbsent(dim, k -> new HashMap<>()).put(chunk, list);
    }

    AttachmentList dimension(String key) {
        return dims.computeIfAbsent(key, k -> new AttachmentList());
    }

    private static ScriptState load(CompoundTag tag, HolderLookup.Provider registries) {
        ScriptState s = new ScriptState();
        s.nextId = Math.max(1, tag.getLong("NextId"));
        s.rule.load(tag.getCompound("Rule"));
        s.globalParams.merge(tag.getCompound("GlobalParams"));
        CompoundTag d = tag.getCompound("Dims");
        for (String k : d.getAllKeys()) {
            s.dimension(k).load(d.getCompound(k));
        }
        CompoundTag c = tag.getCompound("Chunks");
        for (String dim : c.getAllKeys()) {
            CompoundTag per = c.getCompound(dim);
            for (String key : per.getAllKeys()) {
                AttachmentList list = new AttachmentList();
                list.load(per.getCompound(key));
                s.putChunk(dim, Long.parseLong(key), list);
            }
        }
        return s;
    }

    @Override
    public boolean isDirty() {
        return true; // 很小，挂载里的参数随时会改：每次都存
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putLong("NextId", nextId);
        tag.put("Rule", rule.save());
        tag.put("GlobalParams", globalParams.copy());
        CompoundTag d = new CompoundTag();
        dims.forEach((k, v) -> d.put(k, v.save()));
        tag.put("Dims", d);
        CompoundTag c = new CompoundTag();
        chunks.forEach((dim, m) -> {
            CompoundTag per = new CompoundTag();
            m.forEach((k, v) -> per.put(Long.toString(k), v.save()));
            c.put(dim, per);
        });
        tag.put("Chunks", c);
        return tag;
    }
}

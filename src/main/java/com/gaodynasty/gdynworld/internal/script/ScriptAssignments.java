package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 保存挂到建筑类型上的脚本。同类型的每座建筑都会运行这些脚本，配置随世界存档。 */
public final class ScriptAssignments extends SavedData {
    private static final String NAME = GdynWorld.MOD_ID + "_script_assignments";

    private final Map<ResourceLocation, List<String>> byType = new HashMap<>();

    private static final SavedData.Factory<ScriptAssignments> FACTORY =
            new SavedData.Factory<>(ScriptAssignments::new, ScriptAssignments::load, null);
    private static final java.util.Map<net.minecraft.server.level.ServerLevel, ScriptAssignments> LIVE =
            com.gaodynasty.gdynworld.api.script.PerLevel.map();

    public static ScriptAssignments get(MinecraftServer server) {
        var world = server.overworld();
        if (!server.isSameThread()) return world.getDataStorage().computeIfAbsent(FACTORY, NAME);
        return LIVE.computeIfAbsent(world, level -> level.getDataStorage().computeIfAbsent(FACTORY, NAME));
    }

    private static ScriptAssignments load(CompoundTag tag, HolderLookup.Provider registries) {
        ScriptAssignments data = new ScriptAssignments();
        for (String key : tag.getAllKeys()) {
            ResourceLocation id = ResourceLocation.tryParse(key);
            if (id != null) {
                data.byType.put(id, tag.getList(key, Tag.TAG_STRING).stream().map(Tag::getAsString).toList());
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        byType.forEach((id, names) -> {
            ListTag list = new ListTag();
            names.forEach(n -> list.add(StringTag.valueOf(n)));
            tag.put(id.toString(), list);
        });
        return tag;
    }

    public List<String> scripts(ResourceLocation typeId) {
        return byType.getOrDefault(typeId, List.of());
    }

    /** 首次注册建筑类型时设默认脚本，保留存档中已有的挂载选择。 */
    public void setDefault(ResourceLocation typeId, String name) {
        if (!byType.containsKey(typeId)) {
            set(typeId, List.of(name));
        }
    }

    public void set(ResourceLocation typeId, List<String> names) {
        byType.put(typeId, List.copyOf(names));
        setDirty();
    }
}

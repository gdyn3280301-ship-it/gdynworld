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

/** Scripts attached to building types (saved with the world; every building of a type runs them). */
public final class ScriptAssignments extends SavedData {
    private static final String NAME = GdynWorld.MOD_ID + "_script_assignments";

    private final Map<ResourceLocation, List<String>> byType = new HashMap<>();

    public static ScriptAssignments get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(ScriptAssignments::new, ScriptAssignments::load, null), NAME);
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

    public void set(ResourceLocation typeId, List<String> names) {
        if (names.isEmpty()) {
            byType.remove(typeId);
        } else {
            byType.put(typeId, List.copyOf(names));
        }
        setDirty();
    }
}

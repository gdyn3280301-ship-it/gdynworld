package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 保存当前世界中由管理员用建筑法杖创建的所有建筑类型。数据存于主世界，各维度共用。后续可加入数据包提供的类型。
 */
public final class BuildingTypes extends SavedData {
    private static final String NAME = GdynWorld.MOD_ID + "_building_types";

    private final Map<ResourceLocation, BuildingType> types = new LinkedHashMap<>();

    private static final SavedData.Factory<BuildingTypes> FACTORY =
            new SavedData.Factory<>(BuildingTypes::new, BuildingTypes::load, null);
    private static final java.util.Map<net.minecraft.server.level.ServerLevel, BuildingTypes> LIVE =
            com.gaodynasty.gdynworld.api.script.PerLevel.map();

    public static BuildingTypes get(MinecraftServer server) {
        var world = server.overworld();
        if (!server.isSameThread()) return world.getDataStorage().computeIfAbsent(FACTORY, NAME);
        return LIVE.computeIfAbsent(world, level -> level.getDataStorage().computeIfAbsent(FACTORY, NAME));
    }

    private static BuildingTypes load(CompoundTag tag, HolderLookup.Provider registries) {
        BuildingTypes data = new BuildingTypes();
        ListTag list = tag.getList("Types", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            BuildingType type = BuildingType.load(list.getCompound(i));
            data.types.put(type.id(), type);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        types.values().forEach(t -> list.add(t.save()));
        tag.put("Types", list);
        return tag;
    }

    @Nullable
    public BuildingType get(ResourceLocation id) {
        return types.get(id);
    }

    public Collection<BuildingType> all() {
        return new ArrayList<>(types.values());
    }

    public boolean contains(ResourceLocation id) {
        return types.containsKey(id);
    }

    public void remove(ResourceLocation id) {
        if (types.remove(id) != null) {
            setDirty();
        }
    }

    public void put(BuildingType type) {
        types.put(type.id(), type);
        setDirty();
    }
}

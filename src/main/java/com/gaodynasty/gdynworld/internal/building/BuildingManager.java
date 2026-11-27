package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * All buildings of one dimension (saved with that dimension). Buildings have their own slow tick
 * here, independent of NPCs: completeness is recomputed a few buildings per second, round-robin.
 */
public final class BuildingManager extends SavedData {
    private static final String NAME = GdynWorld.MOD_ID + "_buildings";
    private static final int CHECK_INTERVAL = 20;
    private static final int CHECKS_PER_INTERVAL = 4;

    private final Map<UUID, BuildingInstance> buildings = new LinkedHashMap<>();
    private int cursor;
    private boolean syncDirty = true;

    public static BuildingManager get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(BuildingManager::new, BuildingManager::load, null), NAME);
    }

    private static BuildingManager load(CompoundTag tag, HolderLookup.Provider registries) {
        BuildingManager manager = new BuildingManager();
        ListTag list = tag.getList("Buildings", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            BuildingInstance b = BuildingInstance.load(list.getCompound(i));
            manager.buildings.put(b.id(), b);
        }
        return manager;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        buildings.values().forEach(b -> list.add(b.save()));
        tag.put("Buildings", list);
        return tag;
    }

    public Collection<BuildingInstance> all() {
        return buildings.values();
    }

    public void add(BuildingInstance building) {
        buildings.put(building.id(), building);
        setDirty();
        syncDirty = true;
    }

    @org.jetbrains.annotations.Nullable
    public BuildingInstance get(UUID id) {
        return buildings.get(id);
    }

    /** The building whose bounds contain this position (smallest if several), or null. */
    @org.jetbrains.annotations.Nullable
    public BuildingInstance at(net.minecraft.core.BlockPos pos) {
        BuildingInstance best = null;
        long bestVolume = Long.MAX_VALUE;
        for (BuildingInstance b : buildings.values()) {
            if (b.bounds().isInside(pos)) {
                long volume = (long) b.bounds().getXSpan() * b.bounds().getYSpan() * b.bounds().getZSpan();
                if (volume < bestVolume) {
                    best = b;
                    bestVolume = volume;
                }
            }
        }
        return best;
    }

    /** Removes every building of a type (when the type is deleted). */
    public void removeType(net.minecraft.resources.ResourceLocation typeId) {
        if (buildings.values().removeIf(b -> b.typeId().equals(typeId))) {
            setDirty();
            syncDirty = true;
        }
    }

    public void remove(UUID id) {
        if (buildings.remove(id) != null) {
            setDirty();
            syncDirty = true;
        }
    }

    void tick(ServerLevel level) {
        if (level.getGameTime() % CHECK_INTERVAL != 0) {
            return;
        }
        List<BuildingInstance> list = new ArrayList<>(buildings.values());
        if (!list.isEmpty()) {
            BuildingTypes types = BuildingTypes.get(level.getServer());
            for (int n = 0; n < Math.min(CHECKS_PER_INTERVAL, list.size()); n++) {
                cursor = (cursor + 1) % list.size();
                BuildingInstance b = list.get(cursor);
                BuildingType type = types.get(b.typeId());
                StructureTemplate template = type != null ? Blueprints.get(level, type.structure()) : null;
                if (template == null) {
                    continue;
                }
                float value = Blueprints.completeness(level, template, b.origin(), b.rotation());
                if (value >= 0.0F && b.setCompleteness(value)) {
                    setDirty();
                    syncDirty = true;
                }
            }
        }
        if (syncDirty) {
            syncDirty = false;
            BuildingSync.sendBuildings(level);
        }
    }
}

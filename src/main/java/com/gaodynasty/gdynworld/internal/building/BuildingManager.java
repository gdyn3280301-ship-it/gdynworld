package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * All buildings of one dimension (saved with that dimension). Buildings have their own slow tick
 * here, independent of NPCs: completeness is recomputed a few buildings per second, round-robin;
 * storage follows the type's size; a building that stops working sends its residents out.
 */
public final class BuildingManager extends SavedData {
    private static final String NAME = GdynWorld.MOD_ID + "_buildings";
    private static final int CHECK_INTERVAL = 20;
    private static final int CHECKS_PER_INTERVAL = 4;

    private final Map<UUID, BuildingInstance> buildings = new LinkedHashMap<>();
    @Nullable
    private ServerLevel level;
    private int cursor;
    private boolean syncDirty = true;

    public static BuildingManager get(ServerLevel level) {
        BuildingManager manager = level.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(BuildingManager::new, BuildingManager::load, null), NAME);
        manager.level = level;
        return manager;
    }

    private static BuildingManager load(CompoundTag tag, HolderLookup.Provider registries) {
        BuildingManager manager = new BuildingManager();
        ListTag list = tag.getList("Buildings", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            BuildingInstance b = BuildingInstance.load(list.getCompound(i), registries);
            manager.hook(b);
            manager.buildings.put(b.id(), b);
        }
        return manager;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        buildings.values().forEach(b -> list.add(b.save(registries)));
        tag.put("Buildings", list);
        return tag;
    }

    private void hook(BuildingInstance b) {
        b.onChange = this::changed;
    }

    /** Building data changed (storage, residents): save, and resync. */
    void changed() {
        setDirty();
        syncDirty = true;
        if (level != null) {
            com.gaodynasty.gdynworld.internal.territory.Territory.invalidate(level);
        }
    }

    public Collection<BuildingInstance> all() {
        return buildings.values();
    }

    public void add(BuildingInstance building) {
        hook(building);
        buildings.put(building.id(), building);
        changed();
    }

    @Nullable
    public BuildingInstance get(UUID id) {
        return buildings.get(id);
    }

    /** The building whose bounds contain this position (smallest if several), or null. */
    @Nullable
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
        new ArrayList<>(buildings.values()).stream().filter(b -> b.typeId().equals(typeId)).forEach(b -> remove(b.id()));
    }

    /** Removes a building: residents come out, stored items drop where it stood. */
    public void remove(UUID id) {
        BuildingInstance b = buildings.remove(id);
        if (b == null) {
            return;
        }
        if (level != null) {
            com.gaodynasty.gdynworld.internal.script.ScriptRuntime.buildingRemoved(level, b.id());
            Housing.evictAll(level, b);
            List<ItemStack> items = new ArrayList<>();
            for (int i = 0; i < b.storage().getSlots(); i++) {
                items.add(b.storage().getStackInSlot(i));
            }
            dropAll(level, b, items);
        }
        changed();
    }

    private static void dropAll(ServerLevel level, BuildingInstance b, List<ItemStack> items) {
        Vec3 at = Vec3.atBottomCenterOf(Housing.exitSpot(level, b));
        for (ItemStack stack : items) {
            if (!stack.isEmpty()) {
                Containers.dropItemStack(level, at.x, at.y, at.z, stack.copy());
            }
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
                if (type == null) {
                    continue;
                }
                dropAll(level, b, b.resizeStorage(type.storage()));
                StructureTemplate template = Blueprints.get(level, type.structure());
                if (template != null) {
                    float before = b.completeness();
                    float value = Blueprints.completeness(level, template, b.origin(), b.rotation());
                    if (value >= 0.0F && (b.lastProgress < 0 || value > before + 0.001F)) {
                        b.lastProgress = level.getGameTime();
                        setDirty();
                    }
                    if (value >= 0.0F && b.setCompleteness(value)) {
                        changed();
                    }
                }
                if (b.activated() && !b.functional()) {
                    if (b.brokenSince < 0) {
                        b.brokenSince = level.getGameTime();
                    }
                } else {
                    b.brokenSince = -1;
                }
                if (Expiry.expired(level, b)) {
                    Expiry.notifyOwner(level, b, type);
                    remove(b.id());
                    continue;
                }
                // Being demolished: gone once nothing is left; if the dig site was cancelled, it stays.
                if (b.demolishing()) {
                    boolean digging = com.gaodynasty.gdynworld.internal.npc.task.WorkSites.get(level).all().stream().anyMatch(s ->
                            s instanceof com.gaodynasty.gdynworld.internal.npc.task.DigOrder d && b.id().equals(d.building()) && !s.isFinished());
                    if (b.completeness() <= 0.0001F) {
                        remove(b.id());
                        continue;
                    }
                    if (!digging) {
                        b.setDemolishing(false);
                    }
                }
                // Not working (damaged / unfinished) or over capacity: residents come out.
                while (!b.residents().isEmpty() && (!b.functional() || b.residents().size() > type.housing())) {
                    Housing.evict(level, b, b.residents().size() - 1);
                }
            }
        }
        if (syncDirty) {
            syncDirty = false;
            BuildingSync.sendBuildings(level);
        }
    }
}

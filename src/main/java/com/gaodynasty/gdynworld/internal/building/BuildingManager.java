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
 * 所有具有一个维度的建筑物(带有这个维度的保存 )。 建筑物在这里有它们自己的慢tick,独立于国家规划中心：完整性每秒重算几栋建筑，圆形robin; 存储符合类型大小。停止工作的建筑会让居民离开。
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
        if (manager.level != level) {
            manager.level = level;
            manager.buildings.values().forEach(b -> {
                b.level = level;
                var c = b.bounds().getCenter();
                // 住户在数据表里也有一行（没有实体），室内也能按列算
                b.residents().forEach(t -> com.gaodynasty.gdynworld.internal.npc.data.NpcTable.ensureResident(t, b.id(), level.dimension(),
                        c.getX() + 0.5, c.getY(), c.getZ() + 0.5));
            });
        }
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
        // 住户的数据以数据表为准：存之前写回住户数据
        buildings.values().forEach(b -> b.residents().forEach(com.gaodynasty.gdynworld.internal.npc.data.NpcTable::writeResident));
        buildings.values().forEach(b -> list.add(b.save(registries)));
        tag.put("Buildings", list);
        return tag;
    }

    private void hook(BuildingInstance b) {
        b.onChange = this::changed;
    }

    /** 建筑数据变化 (存储，居民):保存和重新同步。 */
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
        building.level = level;
        buildings.put(building.id(), building);
        changed();
    }

    @Nullable
    public BuildingInstance get(UUID id) {
        return buildings.get(id);
    }

    /** 建筑的边界包含这个位置 (最小的如果多个),或 null. */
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

    /** 删除一类型的每一个建筑物 (当该类型被删除时). */
    public void removeType(net.minecraft.resources.ResourceLocation typeId) {
        new ArrayList<>(buildings.values()).stream().filter(b -> b.typeId().equals(typeId)).forEach(b -> remove(b.id()));
    }

    /** 拆除建筑物：居民走出，存储的物品落在它站的地方。 */
    public void remove(UUID id) {
        BuildingInstance b = buildings.remove(id);
        if (b == null) {
            return;
        }
        if (level != null) {
            com.gaodynasty.gdynworld.internal.script.ScriptRuntime.buildingRemoved(level, b.id());
            Housing.evictAll(level, b);
            dropAll(level, b, b.resizeStorage(0)); // 只有旧保存物品：真正的容器保存它们的物品
            BuildingStorage.forget(id);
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

    /** 要尽快复核完整度的建筑（蓝图重载、施工需要最新状态）。 */
    private final java.util.Set<UUID> urgent = new java.util.LinkedHashSet<>();

    /** 标记这座建筑尽快复核（下一轮先查它）。 */
    public void recheckSoon(UUID id) {
        urgent.add(id);
    }

    void tick(ServerLevel level) {
        if (level.getGameTime() % CHECK_INTERVAL != 0) {
            return;
        }
        List<BuildingInstance> list = new ArrayList<>(buildings.values());
        if (!list.isEmpty()) {
            BuildingTypes types = BuildingTypes.get(level.getServer());
            for (int n = 0; n < Math.min(CHECKS_PER_INTERVAL, list.size()); n++) {
                BuildingInstance pick = null;
                while (pick == null && !urgent.isEmpty()) {   // 蓝图重载、施工要最新状态的先查
                    UUID u = urgent.iterator().next();
                    urgent.remove(u);
                    pick = buildings.get(u);
                }
                if (pick == null) {
                    cursor = (cursor + 1) % list.size();
                    pick = list.get(cursor);
                }
                final BuildingInstance b = pick;
                BuildingUpgrades.check(level, b);   // 施工中的结构升级：建完了算完成
                BuildingType type = types.get(b.typeId());
                if (type == null) {
                    continue;
                }
                dropAll(level, b, b.resizeStorage(0)); // 旧存储器：在建筑物内存储的物品出来
                StructureTemplate template = Blueprints.get(level, type.structure());
                if (template != null) {
                    float before = b.completeness();
                    float value = Blueprints.completeness(level, template, b.origin(), b.rotation(),
                            com.gaodynasty.gdynworld.internal.script.ScriptRuntime.cellScore(level, b));   // 脚本的格位得分（没有就默认）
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
                // 被拆除：一旦没有什么留下，就消失了。如果挖掘地点被取消，它就会留下来。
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
                // 它所提供的内容 (容器破碎，脚本的状态...) 改变了：客户需要新的菜单。
                if (!Interactions.available(level, b).equals(b.sentInteractions)) {
                    syncDirty = true;
                }
                // 不能运作（损坏 / 没建完）：住户出来。容量缩小不赶人（已有住户和职位保留，只是不再收新的）。
                while (!b.residents().isEmpty() && !b.functional()) {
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

package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.api.script.PerLevel;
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
 * 一个维度的所有建筑（跟着这个维度存档）。完整度<b>按通知</b>复核：建筑范围里的方块变了（{@code LevelChunkMixin}）、
 * 区块加载、新建、蓝图重载时才算；按区块建索引，方块变化只查那个区块的建筑。其余慢维护（到期、拆除、损坏让住户出来）
 * 每秒轮流看几座。脚本自定义了格位得分（{@code matches}，可能读方块以外的东西）的建筑照旧轮流复核。
 */
public final class BuildingManager extends SavedData {
    private static final String NAME = GdynWorld.MOD_ID + "_buildings";
    private static final int CHECK_INTERVAL = 20;
    private static final int CHECKS_PER_INTERVAL = 4;

    private final Map<UUID, BuildingInstance> buildings = new LinkedHashMap<>();
    /** 区块 → 范围碰到这个区块的建筑（范围建好后不变）。 */
    private final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<List<BuildingInstance>> byChunk = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
    private static final Map<ServerLevel, BuildingManager> LIVE = PerLevel.map();

    /** NPC → 它拥有的建筑 / 它寄放了东西的建筑（反向索引；正向记在建筑上、跟着存档）。 */
    private final Map<UUID, java.util.Set<UUID>> ownedBy = new java.util.HashMap<>();
    private final Map<UUID, java.util.Set<UUID>> depositsBy = new java.util.HashMap<>();

    private static void link(Map<UUID, java.util.Set<UUID>> map, UUID npc, UUID building, boolean add) {
        if (add) {
            map.computeIfAbsent(npc, k -> new java.util.LinkedHashSet<>()).add(building);
        } else {
            java.util.Set<UUID> s = map.get(npc);
            if (s != null && s.remove(building) && s.isEmpty()) {
                map.remove(npc);
            }
        }
    }

    /** 这个 NPC 在这个维度拥有的建筑。 */
    public java.util.Set<UUID> ownedBy(UUID npc) {
        return java.util.Collections.unmodifiableSet(ownedBy.getOrDefault(npc, java.util.Set.of()));
    }

    /** 这个 NPC 在这个维度寄放了东西的建筑。 */
    public java.util.Set<UUID> depositsBy(UUID npc) {
        return java.util.Collections.unmodifiableSet(depositsBy.getOrDefault(npc, java.util.Set.of()));
    }

    /** 改 NPC 所有者（两边一起改）。 */
    public void setPropertyOwner(BuildingInstance b, @Nullable UUID npc, boolean estate) {
        if (b.propertyOwner != null) {
            link(ownedBy, b.propertyOwner, b.id(), false);
        }
        b.propertyOwner = npc;
        b.estate = npc != null && estate;
        if (npc != null && buildings.get(b.id()) == b) {
            link(ownedBy, npc, b.id(), true);
        }
        changed(b);
        com.gaodynasty.gdynworld.internal.economy.Logistics.touch(b);
    }

    /** 记寄放量（{@code delta} 可负；到 0 撤掉）。 */
    public void addDeposit(BuildingInstance b, UUID npc, String res, long delta) {
        java.util.Map<String, Long> m = b.deposits.computeIfAbsent(npc, k -> new java.util.HashMap<>());
        long v = m.getOrDefault(res, 0L) + delta;
        if (v <= 0) {
            m.remove(res);
        } else {
            m.put(res, v);
        }
        if (m.isEmpty()) {
            b.deposits.remove(npc);
            link(depositsBy, npc, b.id(), false);
        } else if (buildings.get(b.id()) == b) {
            link(depositsBy, npc, b.id(), true);
        }
        changed(b);
    }

    private void index(BuildingInstance b, boolean add) {
        if (b.propertyOwner != null) {
            link(ownedBy, b.propertyOwner, b.id(), add);
        }
        for (UUID who : b.deposits.keySet()) {
            link(depositsBy, who, b.id(), add);
        }
        var box = b.bounds();
        for (int cx = box.minX() >> 4; cx <= box.maxX() >> 4; cx++) {
            for (int cz = box.minZ() >> 4; cz <= box.maxZ() >> 4; cz++) {
                long k = net.minecraft.world.level.ChunkPos.asLong(cx, cz);
                if (add) {
                    byChunk.computeIfAbsent(k, x -> new ArrayList<>(1)).add(b);
                } else {
                    List<BuildingInstance> l = byChunk.get(k);
                    if (l != null && l.remove(b) && l.isEmpty()) {
                        byChunk.remove(k);
                    }
                }
            }
        }
    }

    /** 范围碰到 {@code center} 周围 {@code radius} 格（水平，按区块取）的建筑，每座一次。 */
    public List<BuildingInstance> near(net.minecraft.world.phys.Vec3 center, double radius) {
        List<BuildingInstance> out = new ArrayList<>();
        java.util.Set<BuildingInstance> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        int x0 = (int) Math.floor((center.x - radius) / 16), x1 = (int) Math.floor((center.x + radius) / 16);
        int z0 = (int) Math.floor((center.z - radius) / 16), z1 = (int) Math.floor((center.z + radius) / 16);
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                List<BuildingInstance> l = byChunk.get(net.minecraft.world.level.ChunkPos.asLong(x, z));
                if (l != null) {
                    for (BuildingInstance b : l) {
                        if (seen.add(b)) {
                            out.add(b);
                        }
                    }
                }
            }
        }
        return out;
    }

    /** 方块变了（主线程，{@code LevelChunkMixin}）：范围包含它的建筑尽快复核完整度。 */
    public static void blockChanged(ServerLevel level, net.minecraft.core.BlockPos pos) {
        BuildingManager m = LIVE.get(level);
        if (m == null) {
            return;
        }
        List<BuildingInstance> l = m.byChunk.get(net.minecraft.world.level.ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
        if (l != null) {
            for (int i = 0; i < l.size(); i++) {
                if (l.get(i).bounds().isInside(pos)) {
                    m.urgent.add(l.get(i).id());
                }
            }
        }
    }

    /** 区块加载：里面的建筑复核一次（关服期间外部改过存档也能对上）。 */
    public static void chunkLoaded(ServerLevel level, long chunk) {
        BuildingManager m = LIVE.get(level);
        List<BuildingInstance> l = m == null ? null : m.byChunk.get(chunk);
        if (l != null) {
            l.forEach(b -> m.urgent.add(b.id()));
        }
    }
    @Nullable
    private ServerLevel level;
    private int cursor;
    /** 要整维度重发（刚建管理器）；否则只发 {@link #syncDirty} 里变了的和 {@link #syncRemoved} 里没了的。 */
    private boolean syncAll = true;
    private final java.util.Set<UUID> syncDirty = new java.util.LinkedHashSet<>();
    private final java.util.Set<UUID> syncRemoved = new java.util.LinkedHashSet<>();

    public static BuildingManager get(ServerLevel level) {
        BuildingManager manager = level.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(BuildingManager::new, BuildingManager::load, null), NAME);
        if (manager.level != level) {
            manager.level = level;
            LIVE.put(level, manager);
            manager.buildings.values().forEach(b -> manager.urgent.add(b.id()));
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
            manager.index(b, true);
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
        b.onChange = () -> {
            changed(b);
            com.gaodynasty.gdynworld.internal.economy.Logistics.touch(b);   // 住户、归属、拆除：供需可能变了
        };
    }

    /** 建筑数据变化 (存储，居民):保存，下一次同步只重发这一座。 */
    void changed(BuildingInstance b) {
        syncRemoved.remove(b.id());
        syncDirty.add(b.id());
        touched();
    }

    private void touched() {
        setDirty();
        if (level != null) {
            com.gaodynasty.gdynworld.internal.territory.Territory.invalidate(level);
        }
    }

    private List<BuildingInstance> checkOrder;
    private List<BuildingInstance> snapshot() {
        if (checkOrder == null) checkOrder = List.copyOf(buildings.values());
        return checkOrder;
    }

    private final Collection<BuildingInstance> view = java.util.Collections.unmodifiableCollection(buildings.values());
    public Collection<BuildingInstance> all() {
        return view;
    }

    public void add(BuildingInstance building) {
        hook(building);
        building.level = level;
        BuildingInstance old = buildings.put(building.id(), building);
        checkOrder = null;
        if (old != null) {
            index(old, false);
        }
        index(building, true);
        urgent.add(building.id());
        changed(building);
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
        List<BuildingInstance> here = byChunk.get(net.minecraft.world.level.ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
        if (here == null) {
            return null;
        }
        for (BuildingInstance b : here) {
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
        for (var b : snapshot()) if (b.typeId().equals(typeId) && buildings.get(b.id()) == b) remove(b.id());
    }

    /** 拆除建筑物：居民走出，存储的物品落在它站的地方。 */
    public void remove(UUID id) {
        if (level != null) {
            BuildingInstance gone = buildings.get(id);
            if (gone != null) {
                com.gaodynasty.gdynworld.internal.economy.Logistics.touch(gone);
            }
        }
        BuildingInstance b = buildings.remove(id);
        if (b != null) checkOrder = null;
        if (b == null) {
            return;
        }
        index(b, false);
        urgent.remove(id);
        running.remove(b);
        if (b.execIfAny() != null) {
            b.execIfAny().clear();   // 建筑没了：它的树全部撤掉，放资源和等待
        }
        if (level != null) {
            com.gaodynasty.gdynworld.internal.script.ScriptRuntime.buildingRemoved(level, b.id());
            Housing.evictAll(level, b);
            dropAll(level, b, b.resizeStorage(0)); // 只有旧保存物品：真正的容器保存它们的物品
            b.storageLayout = null;
        }
        syncDirty.remove(id);
        syncRemoved.add(id);
        touched();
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

    /** 正在后台复核的建筑（同一座不重复下单）。 */
    private final java.util.Set<UUID> checking = new java.util.HashSet<>();
    private final java.util.Set<UUID> again = new java.util.HashSet<>();

    private void checkInBackground(ServerLevel level, BuildingInstance b, StructureTemplate template) {
        if (!checking.add(b.id())) {
            again.add(b.id());   // 正在算（用的是变之前的方块）：算完再来一次
            return;
        }
        var snap = new com.gaodynasty.gdynworld.internal.npc.ai.path.SnapshotRegion(level, b.bounds());
        net.minecraft.core.BlockPos origin = b.origin();
        var rotation = b.rotation();
        com.gaodynasty.gdynworld.internal.concurrent.Workers.async(() -> Blueprints.completeness(snap, snap::loaded, template, origin, rotation, null))
                .whenComplete((value, err) -> com.gaodynasty.gdynworld.internal.concurrent.Workers.onServer(() -> {
                    checking.remove(b.id());
                    if (again.remove(b.id())) {
                        urgent.add(b.id());
                    }
                    if (err == null && buildings.get(b.id()) == b && b.origin().equals(origin) && b.rotation() == rotation) {
                        applyCompleteness(level, b, value);
                    }
                }));
    }

    /** 记下复核出来的完整度（-1 = 有格位没加载，这次不算）。 */
    private void applyCompleteness(ServerLevel level, BuildingInstance b, float value) {
        float before = b.completeness();
        if (value >= 0.0F && (b.lastProgress < 0 || value > before + 0.001F)) {
            b.lastProgress = level.getGameTime();
            setDirty();
        }
        if (value >= 0.0F && b.setCompleteness(value)) {
            changed(b);
            com.gaodynasty.gdynworld.internal.economy.Logistics.touch(b);
        }
    }

    /** 有执行器、可能有活的建筑（下了树才进来；没活了退出，下次下树再进来）。 */
    private final java.util.Set<BuildingInstance> running = new java.util.LinkedHashSet<>();

    void running(BuildingInstance b) {
        running.add(b);
    }

    private void tickExecutors() {
        if (running.isEmpty() || com.gaodynasty.gdynworld.internal.npc.NpcClock.paused()) {
            return;
        }
        for (BuildingInstance b : List.copyOf(running)) {
            var e = b.execIfAny();
            if (e == null || buildings.get(b.id()) != b) {
                running.remove(b);
                continue;
            }
            e.tick();
            if (!e.hasWork()) {
                running.remove(b);   // 没活了：不再每刻看，下次下树时 exec() 再放进来
            }
        }
    }

    void tick(ServerLevel level) {
        tickExecutors();
        if (level.getGameTime() % CHECK_INTERVAL != 0) {
            return;
        }
        List<BuildingInstance> list = snapshot();
        if (!list.isEmpty()) {
            BuildingTypes types = BuildingTypes.get(level.getServer());
            for (int n = 0; n < Math.min(CHECKS_PER_INTERVAL, list.size()); n++) {
                BuildingInstance pick = null;
                boolean changedBlocks = false;
                while (pick == null && !urgent.isEmpty()) {   // 方块变了、蓝图重载、施工要最新状态的先查
                    UUID u = urgent.iterator().next();
                    urgent.remove(u);
                    pick = buildings.get(u);
                    changedBlocks = pick != null;
                }
                if (pick == null) {
                    cursor = (cursor + 1) % list.size();
                    pick = list.get(cursor);
                    if (buildings.get(pick.id()) != pick) continue;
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
                    var scorer = com.gaodynasty.gdynworld.internal.script.ScriptRuntime.cellScore(level, b);   // 脚本的格位得分（没有就默认）
                    if (scorer == null) {
                        if (changedBlocks) {
                            checkInBackground(level, b, template);   // 默认匹配只看方块：方块没变就不用算
                        }   // 默认匹配是纯计算：后台读区块快照算，下一刻交回
                    } else {
                        applyCompleteness(level, b, Blueprints.completeness(level, template, b.origin(), b.rotation(), scorer));   // 脚本回调只在主线程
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
                    boolean digging = com.gaodynasty.gdynworld.internal.npc.task.WorkSites.get(level).hasActive(b.id(), com.gaodynasty.gdynworld.internal.npc.task.DigOrder.class);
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
                    syncDirty.add(b.id());
                }
                // 不能运作（损坏 / 没建完）：住户出来。容量缩小不赶人（已有住户和职位保留，只是不再收新的）。
                while (!b.residents().isEmpty() && !b.functional()) {
                    Housing.evict(level, b, b.residents().size() - 1);
                }
            }
        }
        flushSync(level);
    }

    /** 把攒下的变化发出去：第一次整维度，之后只发变了的和没了的（每 {@link #CHECK_INTERVAL} 刻最多一次）。 */
    private void flushSync(ServerLevel level) {
        if (syncAll) {
            syncAll = false;
            syncDirty.clear();
            syncRemoved.clear();
            BuildingSync.sendBuildings(level);
            return;
        }
        if (syncDirty.isEmpty() && syncRemoved.isEmpty()) {
            return;
        }
        List<BuildingInstance> changed = new ArrayList<>(syncDirty.size());
        for (UUID id : syncDirty) {
            BuildingInstance b = buildings.get(id);
            if (b != null) {
                changed.add(b);
            }
        }
        List<UUID> gone = List.copyOf(syncRemoved);
        syncDirty.clear();
        syncRemoved.clear();
        BuildingSync.sendChanges(level, changed, gone);
    }
}

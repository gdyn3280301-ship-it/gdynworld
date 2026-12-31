package com.gaodynasty.gdynworld.internal.building;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * 世界上一个建筑物。它自被宣布 (放置) 的时刻起存在。它实际上在站立的数量是其{@link #completeness()} (0..1),从实际块中重新计算。建筑物是单纯的数据，
 * 属于{@link BuildingManager},独立于任何NPC.
 */
public final class BuildingInstance implements com.gaodynasty.gdynworld.internal.api.InventoryHolder {
    BuildingStorage.Layout storageLayout;

    private final UUID id;
    private final ResourceLocation typeId;
    private final BlockPos origin;
    private final Rotation rotation;
    @Nullable
    private UUID owner;
    private BoundingBox bounds;
    private float completeness;
    /** 最后的建筑工程进展时间 (或声明); -1 =尚未知晓。 */
    long lastProgress = -1;
    /** 建筑曾运作后停止运作时的世界时间。当前在运作或从未激活时为 −1。 */
    long brokenSince = -1;
    /** 设置第一次建筑物100%完工。 */
    private boolean activated;

    /** 建筑物自己的物品栏 (与 NPC背包相同的接口);按其类型进行尺寸。 */
    private final Storage storage = new Storage();
    /** 在内部生活的NPC,作为保存的实体数据 (在内部没有实体). */
    private final java.util.List<CompoundTag> residents = new java.util.ArrayList<>();
    /** 自定义资源的库存（Res.custom，比如研究点），存档。 */
    private final java.util.Map<String, Long> custom = new java.util.HashMap<>();

    /** NPC 所有者（私宅这类；和阵营归属 {@link #owner} 分开）。改用 {@code api.script.Properties}，它维护反向索引。 */
    @Nullable
    UUID propertyOwner;
    /** 所有者死了：东西原样留着，等附属处理（继承、充公、变无主）。 */
    boolean estate;
    /** 别的 NPC 寄放在这里、仍算他们自己的东西：NPC UUID → 资源 → 数量（{@code Holdings.store}）。 */
    final java.util.Map<UUID, java.util.Map<String, Long>> deposits = new java.util.HashMap<>();

    @Nullable
    public UUID propertyOwner() {
        return propertyOwner;
    }

    public boolean estate() {
        return estate;
    }

    /** 只读：谁寄放了什么。 */
    public java.util.Map<UUID, java.util.Map<String, Long>> deposits() {
        return java.util.Collections.unmodifiableMap(deposits);
    }

    /** 挂在这座建筑上的脚本（带持久 ID、参数、状态）。 */
    private final com.gaodynasty.gdynworld.internal.script.AttachmentList attachments = new com.gaodynasty.gdynworld.internal.script.AttachmentList();

    public com.gaodynasty.gdynworld.internal.script.AttachmentList attachments() {
        return attachments;
    }

    public long customStock(String id) {
        return custom.getOrDefault(id, 0L);
    }

    public void setCustomStock(String id, long amount) {
        if (amount <= 0) {
            custom.remove(id);
        } else {
            custom.put(id, amount);
        }
    }
    /** 在存储数据变化时调用 (由管理者设置，因此保存). */
    Runnable onChange = () -> {};

    private final class Storage extends net.neoforged.neoforge.items.ItemStackHandler {
        Storage() {
            super(0);
        }

        @Override
        protected void onContentsChanged(int slot) {
            onChange.run();
        }

        /** Grows/shrinks至 {@code size};返回不再合适的东西。 */
        java.util.List<net.minecraft.world.item.ItemStack> resize(int size) {
            java.util.List<net.minecraft.world.item.ItemStack> overflow = new java.util.ArrayList<>();
            if (size == stacks.size()) {
                return overflow;
            }
            net.minecraft.core.NonNullList<net.minecraft.world.item.ItemStack> next =
                    net.minecraft.core.NonNullList.withSize(size, net.minecraft.world.item.ItemStack.EMPTY);
            for (int i = 0; i < stacks.size(); i++) {
                if (i < size) {
                    next.set(i, stacks.get(i));
                } else if (!stacks.get(i).isEmpty()) {
                    overflow.add(stacks.get(i));
                }
            }
            stacks = next;
            onChange.run();
            return overflow;
        }
    }

    /** 它所在的维度( 由其管理器设置); null 在此之前。 */
    @org.jetbrains.annotations.Nullable
    transient net.minecraft.server.level.ServerLevel level;

    /** 建筑自己的执行器：只有脚本给它下了树才建（{@link #exec()}），普通建筑没有、不花时间。 */
    @org.jetbrains.annotations.Nullable
    private transient com.gaodynasty.gdynworld.internal.exec.Executor<BuildingInstance> exec;

    /** 建筑的执行器（第一次要时建，由 {@code BuildingManager} 每刻推进，有活才推进）。 */
    public com.gaodynasty.gdynworld.internal.exec.Executor<BuildingInstance> exec() {
        if (exec == null) {
            BuildingInstance self = this;
            exec = new com.gaodynasty.gdynworld.internal.exec.Executor<>(new com.gaodynasty.gdynworld.internal.exec.Executor.Host<>() {
                @Override
                public BuildingInstance actor() {
                    return self;
                }

                @Override
                public long whole() {
                    return -1L;   // 建筑的「部位」是脚本自己定的工位位：全部
                }

                @Override
                public com.gaodynasty.gdynworld.internal.exec.SharedResources shared() {
                    return self.level != null ? com.gaodynasty.gdynworld.internal.exec.SharedResources.get(self.level) : null;
                }
            });
        }
        if (level != null) {
            BuildingManager.get(level).running(this);
        }
        return exec;
    }

    /** 有执行器（建过）就是它，没有是 null（不会新建）。 */
    @org.jetbrains.annotations.Nullable
    public com.gaodynasty.gdynworld.internal.exec.Executor<BuildingInstance> execIfAny() {
        return exec;
    }

    /** 它所在的维度（还没加入管理器时是 null）。 */
    @org.jetbrains.annotations.Nullable
    public net.minecraft.server.level.ServerLevel level() {
        return level;
    }

    /** 最后向客户发送的互动ID (当它们改变时重新发送). */
    transient java.util.List<InteractionInfo> sentInteractions = java.util.List.of();

    /** 其存储：其蓝图的容器，实时读取(见 {@link BuildingStorage})。 */
    @Override
    public net.neoforged.neoforge.items.IItemHandlerModifiable inventory() {
        return level != null ? BuildingStorage.of(level, this) : new net.neoforged.neoforge.items.ItemStackHandler(0);
    }

    /** 与{@link #inventory()}相同。 */
    public net.neoforged.neoforge.items.IItemHandlerModifiable storage() {
        return inventory();
    }

    /** 旧存储器在建筑物本身里保存了物品：它们出来 (返回它们，然后清除它). */
    java.util.List<net.minecraft.world.item.ItemStack> resizeStorage(int size) {
        return storage.resize(size);
    }

    public java.util.List<CompoundTag> residents() {
        return residents;
    }

    /** 建筑激活后即使受损，也会运作到完成度降至该阈值。TODO：将阈值移入配置。 */
    public static final float FUNCTIONAL_THRESHOLD = 0.75F;

    public BuildingInstance(UUID id, ResourceLocation typeId, BlockPos origin, Rotation rotation, @Nullable UUID owner,
                            BoundingBox bounds, float completeness) {
        this.id = id;
        this.typeId = typeId;
        this.origin = origin;
        this.rotation = rotation;
        this.owner = owner;
        this.bounds = bounds;
        this.completeness = completeness;
    }

    public UUID id() {
        return id;
    }

    public ResourceLocation typeId() {
        return typeId;
    }

    public BlockPos origin() {
        return origin;
    }

    public Rotation rotation() {
        return rotation;
    }

    @Nullable
    public UUID owner() {
        return owner;
    }

    /** 已完成的升级（稳定 ID，存档）。 */
    private final java.util.Set<String> upgrades = new java.util.LinkedHashSet<>();
    /** 正在施工的结构升级（施工完成算完成）。 */
    @org.jetbrains.annotations.Nullable
    String pendingUpgrade;

    public boolean hasUpgrade(String id) {
        return upgrades.contains(id);
    }

    public java.util.Set<String> upgrades() {
        return java.util.Collections.unmodifiableSet(upgrades);
    }

    @org.jetbrains.annotations.Nullable
    public String pendingUpgrade() {
        return pendingUpgrade;
    }

    void completeUpgrade(String id) {
        upgrades.add(id);
        if (id.equals(pendingUpgrade)) {
            pendingUpgrade = null;
        }
    }

    /** 换主人（占领）。阵营另外用 {@link #setFactionOverride} 设。 */
    public void setOwner(@Nullable UUID owner) {
        this.owner = owner;
    }

    public BoundingBox bounds() {
        return bounds;
    }

    public float completeness() {
        return completeness;
    }

    public boolean activated() {
        return activated;
    }

    /** 被取消：一旦没有任何东西留下，记录就会消失 (取消会保留它). */
    private boolean demolishing;

    public boolean demolishing() {
        return demolishing;
    }

    void setDemolishing(boolean value) {
        if (demolishing != value) {
            demolishing = value;
            onChange.run();
        }
    }

    /** 建筑是否现在工作：它曾经完成一次，并没有太多损坏。 */
    public boolean functional() {
        return activated && completeness >= FUNCTIONAL_THRESHOLD;
    }

    /** 数值变化足够显著、需要同步时返回 true。 */
    boolean setCompleteness(float value) {
        boolean changed = Math.abs(value - completeness) >= 0.005F;
        completeness = value;
        if (!activated && value >= 0.9999F) {
            activated = true;
            changed = true;
        }
        return changed;
    }

    void setBounds(BoundingBox bounds) {
        this.bounds = bounds;
    }

    /** 单独指定的阵营（OP 改阵营），factionOverrideSet=false 表示跟随主人；true 且 null 表示显式无阵营。 */
    private boolean factionOverrideSet;
    @org.jetbrains.annotations.Nullable
    private net.minecraft.world.item.DyeColor factionOverride;

    public boolean hasFactionOverride() {
        return factionOverrideSet;
    }

    public void setFactionOverride(@org.jetbrains.annotations.Nullable net.minecraft.world.item.DyeColor color) {
        setFactionOverride(color != null, color);
    }

    public void setFactionOverride(boolean set, @org.jetbrains.annotations.Nullable net.minecraft.world.item.DyeColor color) {
        this.factionOverrideSet = set;
        this.factionOverride = set ? color : null;
    }

    @org.jetbrains.annotations.Nullable
    public net.minecraft.world.item.DyeColor factionOverride() {
        return factionOverride;
    }

    /** 所属阵营：单独指定的，否则主人的；都没有就是 null。 */
    @org.jetbrains.annotations.Nullable
    public net.minecraft.world.item.DyeColor faction(com.gaodynasty.gdynworld.internal.faction.Factions factions) {
        return factionOverrideSet ? factionOverride : factions.of(owner);
    }

    /** 归属键（领地、仓库归属用）："f:颜色"，没阵营是 "p:主人"；无主且没指定阵营是 null。 */
    @org.jetbrains.annotations.Nullable
    public String ownerKey(com.gaodynasty.gdynworld.internal.faction.Factions factions) {
        if (factionOverrideSet) {
            return factionOverride != null ? "f:" + factionOverride.getName() : (owner != null ? "p:" + owner : null);
        }
        return owner != null ? factions.ownerKey(owner) : null;
    }

    CompoundTag save(net.minecraft.core.HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        if (factionOverrideSet) {
            tag.putString("Faction", factionOverride != null ? factionOverride.getName() : "none");
        }
        tag.putUUID("Id", id);
        tag.putString("Type", typeId.toString());
        tag.put("Origin", NbtUtils.writeBlockPos(origin));
        tag.putInt("Rotation", rotation.ordinal());
        if (owner != null) {
            tag.putUUID("Owner", owner);
        }
        tag.putIntArray("Bounds", new int[] {bounds.minX(), bounds.minY(), bounds.minZ(), bounds.maxX(), bounds.maxY(), bounds.maxZ()});
        tag.putFloat("Completeness", completeness);
        tag.putBoolean("Activated", activated);
        tag.putBoolean("Demolishing", demolishing);
        tag.putLong("LastProgress", lastProgress);
        tag.putLong("BrokenSince", brokenSince);
        tag.put("Storage", storage.serializeNBT(registries));
        net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
        list.addAll(residents);
        tag.put("Residents", list);
        CompoundTag customTag = new CompoundTag();
        custom.forEach(customTag::putLong);
        tag.put("Custom", customTag);
        net.minecraft.nbt.ListTag ups = new net.minecraft.nbt.ListTag();
        upgrades.forEach(u -> ups.add(net.minecraft.nbt.StringTag.valueOf(u)));
        tag.put("Upgrades", ups);
        if (pendingUpgrade != null) {
            tag.putString("PendingUpgrade", pendingUpgrade);
        }
        tag.put("Scripts", attachments.save());
        if (propertyOwner != null) {
            tag.putUUID("PropertyOwner", propertyOwner);
            tag.putBoolean("Estate", estate);
        }
        if (!deposits.isEmpty()) {
            CompoundTag dep = new CompoundTag();
            deposits.forEach((who, m) -> {
                CompoundTag t = new CompoundTag();
                m.forEach(t::putLong);
                dep.put(who.toString(), t);
            });
            tag.put("Deposits", dep);
        }
        return tag;
    }

    static BuildingInstance load(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        BlockPos origin = NbtUtils.readBlockPos(tag, "Origin").orElse(BlockPos.ZERO);
        int[] b = tag.getIntArray("Bounds");
        BoundingBox bounds = b.length == 6 ? new BoundingBox(b[0], b[1], b[2], b[3], b[4], b[5]) : new BoundingBox(origin);
        BuildingInstance building = new BuildingInstance(tag.getUUID("Id"), ResourceLocation.parse(tag.getString("Type")), origin,
                Rotation.values()[Math.floorMod(tag.getInt("Rotation"), 4)], tag.hasUUID("Owner") ? tag.getUUID("Owner") : null,
                bounds, tag.getFloat("Completeness"));
        building.activated = tag.getBoolean("Activated");
        net.minecraft.nbt.ListTag ups = tag.getList("Upgrades", net.minecraft.nbt.Tag.TAG_STRING);
        for (int i = 0; i < ups.size(); i++) {
            building.upgrades.add(ups.getString(i));
        }
        building.pendingUpgrade = tag.contains("PendingUpgrade") ? tag.getString("PendingUpgrade") : null;
        building.demolishing = tag.getBoolean("Demolishing");
        building.lastProgress = tag.contains("LastProgress") ? tag.getLong("LastProgress") : -1;
        building.brokenSince = tag.contains("BrokenSince") ? tag.getLong("BrokenSince") : -1;
        if (tag.contains("Storage")) {
            building.storage.deserializeNBT(registries, tag.getCompound("Storage"));
        }
        net.minecraft.nbt.ListTag list = tag.getList("Residents", net.minecraft.nbt.Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            building.residents.add(list.getCompound(i));
        }
        if (tag.contains("Faction")) {
            String fn = tag.getString("Faction");
            building.factionOverrideSet = true;
            building.factionOverride = "none".equals(fn) ? null : net.minecraft.world.item.DyeColor.byName(fn, null);
        }
        CompoundTag customTag = tag.getCompound("Custom");
        for (String k : customTag.getAllKeys()) {
            building.custom.put(k, customTag.getLong(k));
        }
        building.attachments.load(tag.getCompound("Scripts"));
        if (tag.hasUUID("PropertyOwner")) {
            building.propertyOwner = tag.getUUID("PropertyOwner");
            building.estate = tag.getBoolean("Estate");
        }
        CompoundTag dep = tag.getCompound("Deposits");
        for (String k : dep.getAllKeys()) {
            CompoundTag t = dep.getCompound(k);
            java.util.Map<String, Long> m = new java.util.HashMap<>();
            for (String r : t.getAllKeys()) {
                m.put(r, t.getLong(r));
            }
            building.deposits.put(UUID.fromString(k), m);
        }
        return building;
    }
}

package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.Housing;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.data.NpcTable;
import com.gaodynasty.gdynworld.internal.registry.GdynEntities;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * 生成 NPC 的统一入口（链式）：
 * <pre>{@code
 * NpcSpawn.at(level, pos).reason(SpawnReason.SUMMON).summoner(boss).lifetime(600).name(Component.literal("血仆"))
 *         .tag("mymod:blood").configure(npc -> ...).spawn();
 * }</pre>
 * <ul>
 *   <li>{@link #spawn()} 放进世界；{@link #virtual()} 只建数据（不实例化，跟着存档，要时 {@link NpcData#materialize}）；
 *       {@link #into} 直接作为住户住进建筑。</li>
 *   <li>全局修改点 {@code tree:lordera:npc/spawn}：规则脚本和维度脚本 {@code @Around("tree:lordera:npc/spawn")}
 *       拿到这个对象，可以改任何一项或 {@link #cancel}。原版途径（刷怪蛋、{@code /summon}、NPC 法杖）也过这个修改点，
 *       原因是 {@link SpawnReason#vanilla}；那时 {@link #pos} 等只读，改名字、标签、主人、阵营、召唤者、寿命仍生效。</li>
 *   <li>{@link #summoner} 记召唤关系（反查 {@link #minionsOf}）并自动加 {@link NpcTags#MINION}；
 *       {@link #lifetime} 到期消失；{@link #boundToSummoner} 召唤者死了跟着消失（默认开）。</li>
 * </ul>
 * 只在服务端。
 */
public final class NpcSpawn {
    public static final String HOOK = "lordera:npc/spawn";

    static {
        HookPoints.declare(HOOK, "hook.gdynworld.npc_spawn");
    }

    private ServerLevel level;
    private Vec3 pos;
    private float yaw;
    private SpawnReason reason = SpawnReason.SCRIPT;
    @Nullable private UUID owner;
    private boolean factionSet;
    @Nullable private DyeColor faction;
    @Nullable private Component name;
    private final List<String> tags = new ArrayList<>();
    @Nullable private CompoundTag record;
    @Nullable private UUID summoner;
    private int lifetime;
    private boolean bound = true;
    private boolean fullHealth = true;
    @Nullable private Consumer<GdynNpc> configure;
    private boolean cancelled;
    private final boolean vanilla;

    private NpcSpawn(ServerLevel level, Vec3 pos, boolean vanilla) {
        this.level = level;
        this.pos = pos;
        this.vanilla = vanilla;
    }

    public static NpcSpawn at(ServerLevel level, Vec3 pos) {
        return new NpcSpawn(level, pos, false);
    }

    // ---- 设置 ----

    public NpcSpawn reason(SpawnReason r) { this.reason = r; return this; }
    public NpcSpawn pos(Vec3 p) { if (!vanilla) this.pos = p; return this; }
    public NpcSpawn level(ServerLevel l) { if (!vanilla) this.level = l; return this; }
    public NpcSpawn yaw(float y) { this.yaw = y; return this; }
    /** 主人（玩家 UUID）。召唤时默认跟召唤者同一个主人。 */
    public NpcSpawn owner(@Nullable UUID o) { this.owner = o; return this; }
    /** 单独指定阵营（不跟主人）；传 {@code null} 时显式设为无阵营。 */
    public NpcSpawn faction(@Nullable DyeColor c) { this.faction = c; this.factionSet = true; return this; }
    public NpcSpawn name(@Nullable Component n) { this.name = n; return this; }
    public NpcSpawn tag(String t) { if (!tags.contains(t)) tags.add(t); return this; }
    public NpcSpawn tags(String... ts) { for (String t : ts) tag(t); return this; }
    /** 从一份实体数据（复制库、墓档、粘贴板）起步：背包、装备、脚本、属性、名字都照它。UUID 一律换新，复活除外（{@link #keepUuid}）。 */
    public NpcSpawn record(@Nullable CompoundTag data) { this.record = data == null ? null : data.copy(); return this; }
    /**
     * 从包里的 NPC 模板起步（{@code 包:路径}，文件 {@code packs/<包>/npcs/<路径>.nbt}，见 {@link NpcTemplates}）。
     * 没有这个模板时抛 {@link IllegalArgumentException}。
     */
    public NpcSpawn template(String id) {
        CompoundTag t = NpcTemplates.record(id);
        if (t == null) throw new IllegalArgumentException("No NPC template " + id);
        this.record = t;
        return this;
    }
    /** 召唤者：记关系、加 {@link NpcTags#MINION}；没设主人时用召唤者的主人（召唤者是玩家就是他）。 */
    public NpcSpawn summoner(@Nullable Entity by) {
        this.summoner = by == null ? null : by.getUUID();
        if (by != null && owner == null) {
            owner = by instanceof GdynNpc n ? n.owner() : by instanceof net.minecraft.world.entity.player.Player ? by.getUUID() : null;
        }
        if (by instanceof GdynNpc n && !factionSet) {
            if (n.hasFactionOverride()) {
                factionSet = true;
                faction = n.factionOverrideValue();
            } else if (n.faction() == null && owner != null) {
                factionSet = true;
                faction = null;
            } else {
                faction = n.factionOverrideValue();
            }
        }
        return this;
    }
    /** 活多少刻后消失（0 = 不限）。 */
    public NpcSpawn lifetime(int ticks) { this.lifetime = Math.max(0, ticks); return this; }
    /** 召唤者死了是否跟着消失（默认是）。 */
    public NpcSpawn boundToSummoner(boolean b) { this.bound = b; return this; }
    /** 生成时满血（默认是；按记录原样的血量就关掉）。 */
    public NpcSpawn fullHealth(boolean b) { this.fullHealth = b; return this; }
    /** 放进世界前最后再改一下实体（装备、属性、外观、脚本……）。多次调用按顺序都执行。 */
    public NpcSpawn configure(Consumer<GdynNpc> f) {
        this.configure = configure == null ? f : configure.andThen(f);
        return this;
    }
    private boolean keepUuid;
    /** 沿用记录里的 UUID（复活用；同 UUID 已存在时生成失败）。 */
    public NpcSpawn keepUuid() { this.keepUuid = true; return this; }
    /** 不生成了（修改点里用）。 */
    public void cancel() { this.cancelled = true; }

    // ---- 读 ----

    public ServerLevel level() { return level; }
    public Vec3 pos() { return pos; }
    public SpawnReason reason() { return reason; }
    @Nullable public UUID owner() { return owner; }
    @Nullable public DyeColor faction() { return faction; }
    @Nullable public Component name() { return name; }
    public List<String> tags() { return tags; }
    @Nullable public CompoundTag record() { return record; }
    @Nullable public UUID summoner() { return summoner; }
    public int lifetime() { return lifetime; }
    public boolean cancelled() { return cancelled; }
    /** 原版途径生成的（刷怪蛋、命令……）：位置这些已经定了。 */
    public boolean isVanilla() { return vanilla; }

    // ---- 生成 ----

    /** 放进世界。被修改点取消、UUID 冲突或加不进世界时返回 null。 */
    @Nullable
    public GdynNpc spawn() {
        if (!arbitrate()) {
            return null;
        }
        GdynNpc npc = build();
        if (npc == null) {
            return null;
        }
        if (record == null) {   // 新生成的走原版初始化回调（别的模组的 FinalizeSpawnEvent 也能看到）
            npc.spawningViaApi = true;
            net.neoforged.neoforge.event.EventHooks.finalizeMobSpawn(npc, level, level.getCurrentDifficultyAt(npc.blockPosition()),
                    reason.isVanilla() ? MobSpawnType.valueOf(reason.id().substring(10).toUpperCase(java.util.Locale.ROOT)) : MobSpawnType.MOB_SUMMONED, null);
            npc.spawningViaApi = false;
        }
        if (!level.addFreshEntity(npc)) {
            return null;
        }
        applyRow(NpcTable.row(npc), npc);
        return npc;
    }

    /** 只建数据，不放进世界：跟着存档，按 UUID 能读写数据列、名字、标签；要时 {@link NpcData#materialize}。被取消返回 null。 */
    @Nullable
    public NpcData virtual() {
        if (!arbitrate()) {
            return null;
        }
        GdynNpc npc = build();
        CompoundTag tag = npc == null ? null : saveDetached(npc);
        if (tag == null) {
            return null;
        }
        tag.put(NpcTable.SAVE_KEY, withExtras(tag.getCompound(NpcTable.SAVE_KEY), true));
        Store store = Store.get(level.getServer());
        store.put(npc.getUUID(), level.dimension(), pos, tag);
        NpcTable.ensureResident(tag, null, level.dimension(), pos.x, pos.y, pos.z);
        return NpcData.of(npc.getUUID());
    }

    /** 直接作为住户住进建筑（职位 null = 第一个有空位的）。没空位、被取消返回 null。 */
    @Nullable
    public NpcData into(BuildingInstance building, @Nullable String role) {
        String r = role != null ? role : Housing.freeRole(level, building);
        if (r == null || !Housing.hasRoom(level, building, r) || !arbitrate()) {
            return null;
        }
        GdynNpc npc = build();
        CompoundTag tag = npc == null ? null : saveDetached(npc);
        if (tag == null) {
            return null;
        }
        tag.put(NpcTable.SAVE_KEY, withExtras(tag.getCompound(NpcTable.SAVE_KEY), false));
        Housing.addResident(level, building, tag, r);
        return NpcData.of(npc.getUUID());
    }

    private boolean arbitrate() {
        NpcSpawn out = HookPoints.wrap(level, HOOK, this);
        if (out != this) {
            copyFrom(out);
        }
        return !cancelled;
    }

    private void copyFrom(NpcSpawn o) {
        level = o.level; pos = o.pos; yaw = o.yaw; reason = o.reason; owner = o.owner; factionSet = o.factionSet; faction = o.faction; name = o.name;
        tags.clear(); tags.addAll(o.tags); record = o.record; summoner = o.summoner; lifetime = o.lifetime; bound = o.bound;
        fullHealth = o.fullHealth; configure = o.configure; cancelled = o.cancelled; keepUuid = o.keepUuid;
    }

    @Nullable
    private GdynNpc build() {
        GdynNpc npc = GdynEntities.NPC.get().create(level);
        if (npc == null) {
            return null;
        }
        if (record != null) {
            npc.load(record.copy());
        }
        if (!keepUuid || record == null || !record.hasUUID("UUID")) {
            npc.setUUID(UUID.randomUUID());
        } else if (NpcTable.exists(npc.getUUID())) {
            return null;
        }
        npc.moveTo(pos.x, pos.y, pos.z, yaw, 0.0F);
        npc.setYHeadRot(yaw);
        if (owner != null) {
            npc.setOwner(owner);
        }
        if (factionSet) {
            npc.setFactionOverride(true, faction);
        } else if (faction != null) {
            npc.setFactionOverride(faction);
        }
        if (name != null) {
            npc.setCustomName(name);
        }
        if (fullHealth) {
            npc.setHealth(npc.getMaxHealth());
        }
        npc.deathTime = 0;
        if (configure != null) {
            configure.accept(npc);
        }
        return npc;
    }

    /** 实体加进世界之后：标签、召唤关系写进数据表。 */
    private void applyRow(int row, GdynNpc npc) {
        for (String t : tags) {
            NpcTable.addTag(row, t);
        }
        if (summoner != null) {
            NpcTable.addTag(row, NpcTags.MINION);
        }
        if (summoner != null || lifetime > 0) {
            NpcTable.setSummon(row, summoner, lifetime > 0 ? level.getGameTime() + lifetime : 0, bound);
        }
    }

    /** 原版途径：实体已经建好、马上加进世界；GdynNpc 的 finalizeSpawn 调这个。返回 false = 取消。 */
    public static boolean vanillaSpawn(GdynNpc npc, ServerLevel level, MobSpawnType type) {
        NpcSpawn s = new NpcSpawn(level, npc.position(), true);
        s.reason = SpawnReason.vanilla(type);
        s.yaw = npc.getYRot();
        s.owner = npc.owner();
        s.name = npc.getCustomName();
        if (!s.arbitrate()) {
            return false;
        }
        if (s.owner != null) npc.setOwner(s.owner);
        if (s.factionSet) npc.setFactionOverride(true, s.faction);
        else if (s.faction != null) npc.setFactionOverride(s.faction);
        if (s.name != null) npc.setCustomName(s.name);
        if (s.configure != null) s.configure.accept(npc);
        if (!s.tags.isEmpty() || s.summoner != null || s.lifetime > 0) {
            npc.pendingSpawn = row -> s.applyRow(row, npc);   // 进世界有了数据行再写
        }
        return true;
    }

    @Nullable
    private CompoundTag saveDetached(GdynNpc npc) {
        CompoundTag tag = new CompoundTag();
        if (!npc.save(tag)) {
            return null;
        }
        if (record != null && record.contains(NpcTable.SAVE_KEY)) {   // 记录里的数据列（实体没进世界，存档时不会写）
            tag.put(NpcTable.SAVE_KEY, record.getCompound(NpcTable.SAVE_KEY).copy());
        }
        return tag;
    }

    private CompoundTag withExtras(CompoundTag data, boolean isVirtual) {
        ListTag list = data.getList(NpcTable.TAGS_KEY, Tag.TAG_STRING);
        List<String> all = new ArrayList<>();
        list.forEach(t -> all.add(t.getAsString()));
        for (String t : tags) if (!all.contains(t)) all.add(t);
        if (summoner != null && !all.contains(NpcTags.MINION)) all.add(NpcTags.MINION);
        if (isVirtual && !all.contains(NpcTags.VIRTUAL)) all.add(NpcTags.VIRTUAL);
        ListTag out = new ListTag();
        all.forEach(t -> out.add(StringTag.valueOf(t)));
        data.put(NpcTable.TAGS_KEY, out);
        if (summoner != null || lifetime > 0) {
            CompoundTag s = new CompoundTag();
            if (summoner != null) s.putUUID("By", summoner);
            s.putLong("Until", lifetime > 0 ? level.getGameTime() + lifetime : 0);
            s.putBoolean("Bound", bound);
            data.put(NpcTable.SUMMON_KEY, s);
        }
        return data;
    }

    // ---- 召唤关系 ----

    /** 这个实体召唤的小弟（UUID，只读；在场、室内、只有数据的都在）。 */
    public static java.util.Set<UUID> minionsOf(UUID summoner) {
        return NpcTable.minions(summoner);
    }

    @Nullable
    public static UUID summonerOf(UUID npc) {
        int r = NpcTable.rowOf(npc);
        return r >= 0 ? NpcTable.summoner(r) : null;
    }

    /** 让 NPC 消失（不算死亡：不掉落、不进墓档、不触发死亡回调）。 */
    public static void dismiss(UUID npc) {
        int r = NpcTable.rowOf(npc);
        if (r >= 0) {
            NpcTable.dismiss(r);
        }
    }

    // ---- 只有数据的 NPC ----

    public static boolean isVirtual(UUID id) {
        var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        return server != null && Store.get(server).npcs.containsKey(id);
    }

    /** 放进世界（{@code at} 是 null 就放在记下的位置、那个维度）。不是只有数据的 NPC 返回 null。 */
    @Nullable
    static GdynNpc materialize(MinecraftServer server, UUID id, @Nullable ServerLevel into, @Nullable Vec3 at) {
        Store store = Store.get(server);
        Store.Rec rec = store.npcs.get(id);
        if (rec == null) {
            return null;
        }
        ServerLevel level = into != null ? into : server.getLevel(rec.dim);
        if (level == null) {
            return null;
        }
        int row = NpcTable.rowOf(id);
        if (row >= 0) {
            NpcTable.writeResident(rec.tag);   // 数据表是权威
        }
        CompoundTag tag = rec.tag.copy();
        tag.putString("id", EntityType.getKey(GdynEntities.NPC.get()).toString());
        if (!(EntityType.create(tag, level).orElse(null) instanceof GdynNpc npc)) {
            return null;
        }
        Vec3 p = at != null ? at : rec.pos;
        npc.moveTo(p.x, p.y, p.z, npc.getYRot(), 0);
        NpcSpawn s = at(level, p).reason(SpawnReason.MATERIALIZE);
        if (!s.arbitrate()) {
            return null;
        }
        if (!level.addFreshEntity(npc)) {
            return null;
        }
        store.npcs.remove(id);
        store.setDirty();
        NpcTable.removeTag(NpcTable.row(npc), NpcTags.VIRTUAL);
        return npc;
    }

    /** 删掉一个只有数据的 NPC（{@link #dismiss} 用）。 */
    public static void dropVirtual(UUID id) {
        var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server != null && Store.get(server).npcs.remove(id) != null) {
            Store.get(server).setDirty();
            NpcTable.remove(id);
        }
    }

    /** 只有数据的 NPC 的存档（主世界的存档数据里）。 */
    static final class Store extends SavedData {
        record Rec(ResourceKey<Level> dim, Vec3 pos, CompoundTag tag) {}

        final Map<UUID, Rec> npcs = new LinkedHashMap<>();

        static Store get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(new Factory<>(Store::new, Store::load, null), "lordera_virtual_npcs");
        }

        void put(UUID id, ResourceKey<Level> dim, Vec3 pos, CompoundTag tag) {
            npcs.put(id, new Rec(dim, pos, tag));
            setDirty();
        }

        static Store load(CompoundTag tag, HolderLookup.Provider registries) {
            Store s = new Store();
            ListTag list = tag.getList("Npcs", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag t = list.getCompound(i);
                CompoundTag data = t.getCompound("Data");
                if (!data.hasUUID("UUID")) {
                    continue;
                }
                s.npcs.put(data.getUUID("UUID"), new Rec(ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                        ResourceLocation.parse(t.getString("Dim"))), new Vec3(t.getDouble("X"), t.getDouble("Y"), t.getDouble("Z")), data));
            }
            return s;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag list = new ListTag();
            npcs.values().forEach(r -> {
                NpcTable.writeResident(r.tag);   // 数据表是权威
                CompoundTag t = new CompoundTag();
                t.putString("Dim", r.dim.location().toString());
                t.putDouble("X", r.pos.x);
                t.putDouble("Y", r.pos.y);
                t.putDouble("Z", r.pos.z);
                t.put("Data", r.tag);
                list.add(t);
            });
            tag.put("Npcs", list);
            return tag;
        }

        @Override
        public boolean isDirty() {
            return super.isDirty() || !npcs.isEmpty();   // 数据列随时在变
        }
    }

    @EventBusSubscriber(modid = com.gaodynasty.gdynworld.GdynWorld.MOD_ID)
    static final class Events {
        @SubscribeEvent
        static void onStarted(ServerStartedEvent event) {
            Store s = Store.get(event.getServer());
            s.npcs.values().forEach(r -> NpcTable.ensureResident(r.tag, null, r.dim, r.pos.x, r.pos.y, r.pos.z));
        }
    }
}

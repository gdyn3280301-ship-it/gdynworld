package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.NpcCommands;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

import com.gaodynasty.gdynworld.api.script.Bar;
import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Ring;
import com.gaodynasty.gdynworld.api.script.Relation;
import com.gaodynasty.gdynworld.api.script.Selecting;
import com.gaodynasty.gdynworld.api.script.SelectionSpec;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.TargetType;
import com.gaodynasty.gdynworld.api.script.Usable;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * 处理脚本系统的网络消息，包括向玩家同步翻译、提供所选单位的技能按钮状态、提交施放指令和打开脚本法杖编辑器。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class ScriptNet {
    private static final int STATE_INTERVAL = 4;
    private static final int MAX_GROUPS = 1024;
    public static final int MAX_WATCH = 64;
    /** 技能预览、选择、提交带的参与者上限（和普通命令一样；界面订阅另算 {@link #MAX_WATCH}）。 */
    public static final int MAX_PARTICIPANTS = com.gaodynasty.gdynworld.internal.network.NpcCommandPayload.MAX_NPCS;

    /** 参与者最多 {@link #MAX_PARTICIPANTS} 个（按框选顺序取前面的）：发包前就截好，服务端解码永远不会超限掉线。 */
    static <T> List<T> capped(List<T> list) {
        return list.size() <= MAX_PARTICIPANTS ? list : List.copyOf(list.subList(0, MAX_PARTICIPANTS));
    }

    private ScriptNet() {}

    // ---- 翻译同步 ----

    public record LangPayload(Map<String, Map<String, String>> lang) implements CustomPacketPayload {
        public static final Type<LangPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "script_lang"));
        public static final StreamCodec<RegistryFriendlyByteBuf, LangPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.map(HashMap::new, ByteBufCodecs.STRING_UTF8,
                        ByteBufCodecs.map(HashMap::new, ByteBufCodecs.STRING_UTF8, ByteBufCodecs.stringUtf8(8192))),
                LangPayload::lang, LangPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void onLang(LangPayload payload, IPayloadContext context) {
        ScriptLang.receive(payload.lang());
    }

    static void broadcast(MinecraftServer server) {
        PacketDistributor.sendToAllPlayers(new LangPayload(ScriptLang.loaded()));
    }

    @SubscribeEvent
    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, new LangPayload(ScriptLang.loaded()));
        }
    }

    // ---- 所选单位的技能状态 ----

    /**
     * 客户端看到的一项技能状态。{@code reason} 为语言键或空字符串；{@code target} 是 {@link TargetType} 的序号，
     * {@code color} 是 ARGB（0 = 默认）。被动技能的 {@code cooldownLeft} 是离下次触发还有多久。
     */
    public record SkillState(String key, boolean passive, int cooldownLeft, int cooldownTotal, boolean usable, String reason, String costs,
                             boolean manual, byte target, float range, int color, List<String> modes, String reticle,
                             net.minecraft.nbt.CompoundTag selection, boolean timedCooldown, List<String> tags) {
        static final StreamCodec<RegistryFriendlyByteBuf, SkillState> CODEC = StreamCodec.of(
                (buf, s) -> {
                    buf.writeUtf(s.key, 256);
                    buf.writeBoolean(s.passive);
                    buf.writeVarInt(s.cooldownLeft);
                    buf.writeVarInt(s.cooldownTotal);
                    buf.writeBoolean(s.usable);
                    buf.writeUtf(s.reason, 256);
                    buf.writeUtf(s.costs, 512);
                    buf.writeBoolean(s.manual);
                    buf.writeByte(s.target);
                    buf.writeFloat(s.range);
                    buf.writeInt(s.color);
                    buf.writeVarInt(s.modes.size());
                    s.modes.forEach(m -> buf.writeUtf(m, 64));
                    buf.writeUtf(s.reticle, 128);
                    buf.writeNbt(s.selection);
                    buf.writeBoolean(s.timedCooldown);
                    buf.writeVarInt(s.tags.size());
                    s.tags.forEach(t -> buf.writeUtf(t, 64));
                },
                buf -> new SkillState(buf.readUtf(256), buf.readBoolean(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean(),
                        buf.readUtf(256), buf.readUtf(512), buf.readBoolean(), buf.readByte(), buf.readFloat(), buf.readInt(),
                        readModes(buf), buf.readUtf(128), java.util.Objects.requireNonNullElseGet(buf.readNbt(), net.minecraft.nbt.CompoundTag::new),
                        buf.readBoolean(), readModes(buf)));

        private static List<String> readModes(RegistryFriendlyByteBuf buf) {
            int n = Math.min(buf.readVarInt(), 16);
            List<String> out = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                out.add(buf.readUtf(64));
            }
            return out;
        }

        public TargetType targetType() {
            return TargetType.values()[Math.floorMod(target, TargetType.values().length)];
        }
    }

    public record NpcSkills(int npcId, List<ScriptParams.State> params) {
        static final StreamCodec<RegistryFriendlyByteBuf, NpcSkills> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, NpcSkills::npcId,
                ScriptParams.State.CODEC.apply(ByteBufCodecs.list(64)), NpcSkills::params,
                NpcSkills::new);
    }

    /** 建筑自定义条的状态。 */
    public record BarState(String label, float progress, int color, int color2, String text) {
        static final StreamCodec<RegistryFriendlyByteBuf, BarState> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(256), BarState::label,
                ByteBufCodecs.FLOAT, BarState::progress,
                ByteBufCodecs.INT, BarState::color,
                ByteBufCodecs.INT, BarState::color2,
                ByteBufCodecs.stringUtf8(64), BarState::text,
                BarState::new);
    }

    /** 第 {@code index} 个住户的进度环。 */
    public record RingState(int index, float progress, int color) {
        static final StreamCodec<RegistryFriendlyByteBuf, RingState> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, RingState::index,
                ByteBufCodecs.FLOAT, RingState::progress,
                ByteBufCodecs.INT, RingState::color,
                RingState::new);
    }

    /** 一座被看着的建筑：技能、自定义条、住户光圈。 */
    public record BuildingSkills(UUID building, List<BarState> bars, List<RingState> rings,
                                 List<ScriptParams.State> params) {
        static final StreamCodec<RegistryFriendlyByteBuf, BuildingSkills> CODEC = StreamCodec.composite(
                net.minecraft.core.UUIDUtil.STREAM_CODEC, BuildingSkills::building,
                BarState.CODEC.apply(ByteBufCodecs.list(32)), BuildingSkills::bars,
                RingState.CODEC.apply(ByteBufCodecs.list(256)), BuildingSkills::rings,
                ScriptParams.State.CODEC.apply(ByteBufCodecs.list(64)), BuildingSkills::params,
                BuildingSkills::new);
    }

    public record SkillGroupState(SkillState skill, int readyCount, int totalCount, boolean building) {
        static final StreamCodec<RegistryFriendlyByteBuf, SkillGroupState> CODEC = StreamCodec.composite(
                SkillState.CODEC, SkillGroupState::skill,
                ByteBufCodecs.VAR_INT, SkillGroupState::readyCount,
                ByteBufCodecs.VAR_INT, SkillGroupState::totalCount,
                ByteBufCodecs.BOOL, SkillGroupState::building,
                SkillGroupState::new);
    }

    public record StatesPayload(int revision, List<NpcSkills> npcs, List<BuildingSkills> buildings,
                                List<SkillGroupState> groups) implements CustomPacketPayload {
        public static final Type<StatesPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "skill_states"));
        public static final StreamCodec<RegistryFriendlyByteBuf, StatesPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, StatesPayload::revision,
                NpcSkills.CODEC.apply(ByteBufCodecs.list(MAX_WATCH)), StatesPayload::npcs,
                BuildingSkills.CODEC.apply(ByteBufCodecs.list(MAX_WATCH)), StatesPayload::buildings,
                SkillGroupState.CODEC.apply(ByteBufCodecs.list(MAX_GROUPS)), StatesPayload::groups,
                StatesPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static volatile List<SkillGroupState> clientGroups = List.of();
    private static volatile int clientWatchRevision;
    /** 客户端按建筑保存最新的技能、条、光圈。 */
    private static volatile Map<UUID, BuildingSkills> clientBuildings = Map.of();

    /** 客户端按 NPC ID 保存最新的脚本参数。 */
    private static volatile Map<Integer, List<ScriptParams.State>> clientNpcParams = Map.of();

    public static List<SkillGroupState> clientGroups() {
        return clientGroups;
    }

    public static void beginClientWatch(int revision) {
        clientWatchRevision = revision;
        clientGroups = List.of();
    }

    public static List<ScriptParams.State> clientNpcParams(int npcId) {
        return clientNpcParams.getOrDefault(npcId, List.of());
    }

    public static Map<UUID, BuildingSkills> clientBuildings() {
        return clientBuildings;
    }

    public static void onStates(StatesPayload payload, IPayloadContext context) {
        if (payload.revision() != clientWatchRevision) {
            return;
        }
        clientGroups = payload.groups();
        Map<Integer, List<ScriptParams.State>> params = new HashMap<>();
        payload.npcs().forEach(n -> {
            if (!n.params().isEmpty()) {
                params.put(n.npcId(), n.params());
            }
        });
        clientNpcParams = params;
        Map<UUID, BuildingSkills> b = new HashMap<>();
        payload.buildings().forEach(s -> b.put(s.building(), s));
        clientBuildings = b;
    }

    /** 客户端发给服务端：请求查看这些单位、这些建筑（选中的、窗口开着的）的技能状态。 */
    public record WatchPayload(int revision, List<Integer> npcIds, List<UUID> buildings,
                               List<UUID> selectedBuildings) implements CustomPacketPayload {
        public static final Type<WatchPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "skill_watch"));
        public static final StreamCodec<io.netty.buffer.ByteBuf, WatchPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, WatchPayload::revision,
                ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(MAX_PARTICIPANTS)), WatchPayload::npcIds,
                net.minecraft.core.UUIDUtil.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_WATCH)), WatchPayload::buildings,
                net.minecraft.core.UUIDUtil.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_WATCH)), WatchPayload::selectedBuildings,
                WatchPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static final Map<UUID, WatchPayload> WATCHING = new HashMap<>();
    private static final Map<UUID, StatesPayload> LAST_SENT = new HashMap<>();

    public static void onWatch(WatchPayload payload, IPayloadContext context) {
        if (context.player() instanceof ServerPlayer player) {
            if (payload.npcIds().isEmpty() && payload.buildings().isEmpty() && payload.selectedBuildings().isEmpty()) {
                WATCHING.remove(player.getUUID());
            } else {
                WATCHING.put(player.getUUID(), payload);
            }
            LAST_SENT.remove(player.getUUID());
        }
    }

    static void tick(MinecraftServer server) {
        if (server.getTickCount() % STATE_INTERVAL != 0 || WATCHING.isEmpty()) {
            return;
        }
        for (var it = WATCHING.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            if (player == null) {
                it.remove();
                LAST_SENT.remove(e.getKey());
                continue;
            }
            List<NpcSkills> list = new ArrayList<>();
            for (int id : e.getValue().npcIds()) {
                if (list.size() >= MAX_WATCH) {
                    break;   // 逐个单位的细节（参数）只发前面的；技能汇总下面按整个选区算
                }
                if (player.serverLevel().getEntity(id) instanceof GdynNpc npc) {
                    ScriptHost host = ScriptRuntime.hostOf(npc);
                    if (host != null && (!host.skills.isEmpty() || host.hasParams())) {
                        // 别的方的单位：只发允许这个玩家用的技能；参数只给自己这一方调。
                        Relation rel = viewerRelation(player, npc.ownerKey());
                        list.add(new NpcSkills(id, rel == Relation.SELF || rel == Relation.NONE
                                ? ScriptParams.states(host, player) : List.of()));
                    }
                }
            }
            List<BuildingSkills> buildings = new ArrayList<>();
            var manager = BuildingManager.get(player.serverLevel());
            for (UUID id : e.getValue().buildings()) {
                BuildingInstance b = manager.get(id);
                ScriptHost host = b != null ? ScriptRuntime.buildingHost(player.serverLevel(), id) : null;
                if (host != null) {
                    Relation rel = viewerRelation(player, b.ownerKey(com.gaodynasty.gdynworld.internal.faction.Factions.get(server)));
                    buildings.add(new BuildingSkills(id, bars(host, b), rings(host, b),
                            rel == Relation.SELF || rel == Relation.NONE ? ScriptParams.states(host, player) : List.of()));
                }
            }
            List<BuildingInstance> selectedBuildings = e.getValue().selectedBuildings().stream()
                    .distinct().map(manager::get).filter(java.util.Objects::nonNull).toList();
            List<SkillGroupState> groups = selectedBuildings.isEmpty()
                    ? groupStates(player, NpcCommands.inRange(player, e.getValue().npcIds()).stream().distinct().toList(),
                            ScriptRuntime::hostOf, GdynNpc::ownerKey, GdynNpc::position,
                            npc -> NpcCommands.canCommand(player, npc), false)
                    : groupStates(player, selectedBuildings, b -> ScriptRuntime.buildingHost(player.serverLevel(), b.id()),
                            b -> b.ownerKey(com.gaodynasty.gdynworld.internal.faction.Factions.get(server)),
                            b -> net.minecraft.world.phys.Vec3.atCenterOf(b.bounds().getCenter()), b -> false, true);
            StatesPayload payload = new StatesPayload(e.getValue().revision(), list, buildings, groups);
            if (!payload.equals(LAST_SENT.get(e.getKey()))) {
                LAST_SENT.put(e.getKey(), payload);
                PacketDistributor.sendToPlayer(player, payload);
            }
        }
    }

    /** 玩家和一方的关系（OP 当自己人）。 */
    static Relation viewerRelation(ServerPlayer player, @Nullable String side) {
        if (player.hasPermissions(2)) {
            return Relation.SELF;
        }
        var f = com.gaodynasty.gdynworld.internal.faction.Factions.get(player.server);
        return f.relation(f.ownerKey(player.getUUID()), side);
    }

    private static final class GroupPreview<O> {
        final Map<O, Usable> admission = new HashMap<>();
        ScriptHost.SkillEntry lead;
        O leadActor;
        int leadPriority = -1;
        int cooldownLeft = Integer.MAX_VALUE;
        int cooldownTotal;
    }

    private static <O> List<SkillGroupState> groupStates(ServerPlayer player, List<O> selected,
            Function<O, ScriptHost> hostOf, Function<O, String> ownerSide,
            Function<O, net.minecraft.world.phys.Vec3> position, Predicate<O> canCommand, boolean building) {
        Map<String, GroupPreview<O>> groups = new LinkedHashMap<>();
        String playerSide = com.gaodynasty.gdynworld.internal.faction.Factions.get(player.server).ownerKey(player.getUUID());
        long now = player.serverLevel().getGameTime();
        for (O actor : selected) {
            ScriptHost host = hostOf.apply(actor);
            if (host == null) {
                continue;
            }
            String side = ownerSide.apply(actor);
            Relation viewer = viewerRelation(player, side);
            for (ScriptHost.SkillEntry entry : host.skills) {
                if (entry.broken || !entry.button) {   // 谁能用由选择树的根节点定（下面按它预览），这里不另外筛
                    continue;
                }
                boolean passive = entry.skill.spec().passive();
                int left = passive ? (int) Math.max(0, entry.nextFire - now) : entry.skill.cooldownLeft();
                Usable admission = ScriptRuntime.admission(host, entry, passive);
                if (admission.isHidden()) {
                    continue;
                }
                GroupPreview<O> group = groups.computeIfAbsent(entry.key, key -> new GroupPreview<>());
                group.admission.merge(actor, admission, (first, next) -> next.isReady() ? next : first);
                int priority = SkillBatch.rootLeadPriority(playerSide.equals(side), admission.isReady());
                if (priority > group.leadPriority) {
                    group.lead = entry;
                    group.leadActor = actor;
                    group.leadPriority = priority;
                }
                if (left > 0 && left < group.cooldownLeft) {
                    group.cooldownLeft = left;
                    group.cooldownTotal = Math.max(1, passive ? entry.skill.spec().interval() : entry.skill.cooldownTotal());
                }
            }
        }
        List<SkillGroupState> out = new ArrayList<>();
        for (GroupPreview<O> group : groups.values()) {
            if (out.size() == MAX_GROUPS) {
                break;
            }
            var entry = group.lead;
            SelectionSpec spec = selectionSpec(entry);
            Selecting<O> preview = new Selecting<>(player, selected, SkillTarget.none(position.apply(group.leadActor)),
                    actor -> group.admission.getOrDefault(actor, Usable.hidden()),
                    actor -> ScriptRuntime.hasSkill(ScriptRuntime.ownerId(actor), entry.key),
                    actor -> entry.spec.allowsViewer(viewerRelation(player, ownerSide.apply(actor))), canCommand, position, true);   // 根节点的 viewers
            Usable usable = previewCheck(spec, preview);
            if (usable.isHidden()) {
                continue;
            }
            var skill = entry.skill;
            SkillState state = new SkillState(entry.key, skill.spec().passive(),
                    group.cooldownLeft == Integer.MAX_VALUE ? 0 : group.cooldownLeft, group.cooldownTotal,
                    usable.isReady(), usable.reason(), costText(skill), entry.manual,
                    (byte) skill.spec().target().ordinal(), (float) skill.spec().range(), skill.spec().color(), List.of(skill.spec().modes()),
                    skill.spec().reticle(), spec == null || spec.isEmpty() ? new net.minecraft.nbt.CompoundTag() : spec.save(),
                    skill.spec().passive() || skill.timedCooldown(),   // 自定义冷却（击杀之类）按钮写进度，不写秒数
                    List.of(skill.spec().tags()));
            int ready = usable.readyCount() >= 0 ? usable.readyCount() : usable.isReady() ? preview.admittedCount() : 0;
            int total = usable.totalCount() >= 0 ? usable.totalCount() : preview.skillOwnerCount();
            out.add(new SkillGroupState(state, ready, total, building));
        }
        return out;
    }

    private static @Nullable SelectionSpec selectionSpec(ScriptHost.SkillEntry entry) {
        try {
            return entry.spec;
        } catch (RuntimeException e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static <O> Usable previewCheck(@Nullable SelectionSpec spec, Selecting<O> preview) {
        try {
            SelectionSpec tree = spec == null ? SelectionSpec.root() : spec;
            Usable result = tree.evaluateRoot((Selecting<Object>) (Selecting<?>) preview);
            return result != null ? result : Usable.disabled("gui.gdynworld.skill.unavailable");
        } catch (RuntimeException e) {
            // 预览没有被选目标。依赖目标的判断留给正式提交。
            preview.casters().clear();
            preview.casters().addAll(preview.selected());
            return SelectionSpec.root().evaluateRoot((Selecting<Object>) (Selecting<?>) preview);
        }
    }

    /** 消耗写成 "列ID=数量;列ID=数量"，客户端按列的显示名翻译。 */
    private static String costText(com.gaodynasty.gdynworld.api.script.Skill<?> s) {
        StringBuilder sb = new StringBuilder();
        s.spec().costs().forEach((k, v) -> sb.append(sb.isEmpty() ? "" : ";").append(k).append('=').append(v));
        return sb.toString();
    }

    private static List<BarState> bars(ScriptHost host, BuildingInstance b) {
        List<BarState> out = new ArrayList<>();
        for (ScriptHost.Attached a : host.attached) {
            try {
                for (Bar bar : ((BuildingScript) a.script()).bars(b)) {
                    if (out.size() < 32) {
                        out.add(new BarState(bar.label(), Math.max(0, Math.min(1, bar.progress())),
                                bar.color() != 0 ? bar.color() : Bar.DEFAULT_COLOR, bar.color2(), bar.text() != null ? bar.text() : ""));
                    }
                }
            } catch (Throwable t) {
                // 脚本自己的问题：这一份不显示条
            }
        }
        return out;
    }

    private static List<RingState> rings(ScriptHost host, BuildingInstance b) {
        List<RingState> out = new ArrayList<>();
        List<net.minecraft.nbt.CompoundTag> residents = b.residents();
        for (int i = 0; i < residents.size(); i++) {
            for (ScriptHost.Attached a : host.attached) {
                try {
                    Ring ring = ((BuildingScript) a.script()).residentRing(b, residents.get(i));
                    if (ring != null) {
                        out.add(new RingState(i, Math.max(0, Math.min(1, ring.progress())),
                                ring.color() != 0 ? ring.color() : Ring.DEFAULT_COLOR));
                        break;
                    }
                } catch (Throwable t) {
                    // 同上
                }
            }
        }
        return out;
    }

    // ---- 施放技能 ----

    /**
     * 客户端发给服务端：用技能 {@code key}。{@code npcIds} 是选中的单位，{@code buildings} 是选中的建筑（建筑技能）。
     * 目标：{@code target} 是 {@link TargetType} 序号，{@code pos} 是点的位置，{@code entity} 是点的单位（-1 没有），
     * {@code building} 是点的建筑（没有就是 nil UUID）。排不排队看之前的 OrderModePayload。
     */
    public record CastPayload(String key, List<Integer> npcIds, List<UUID> buildings, byte target, net.minecraft.world.phys.Vec3 pos,
                              int entity, UUID building, String mode) implements CustomPacketPayload {
        public CastPayload {
            npcIds = capped(npcIds);
            buildings = capped(buildings);
        }

        public static final UUID NONE = new UUID(0, 0);
        public static final Type<CastPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "skill_cast"));
        public static final StreamCodec<RegistryFriendlyByteBuf, CastPayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeUtf(p.key, 256);
                    buf.writeVarInt(p.npcIds.size());
                    p.npcIds.forEach(buf::writeVarInt);
                    buf.writeVarInt(p.buildings.size());
                    p.buildings.forEach(buf::writeUUID);
                    buf.writeByte(p.target);
                    buf.writeDouble(p.pos.x);
                    buf.writeDouble(p.pos.y);
                    buf.writeDouble(p.pos.z);
                    buf.writeVarInt(p.entity);
                    buf.writeUUID(p.building);
                    buf.writeUtf(p.mode, 64);
                },
                buf -> {
                    String key = buf.readUtf(256);
                    int n = Math.min(buf.readVarInt(), MAX_PARTICIPANTS);
                    List<Integer> ids = new ArrayList<>();
                    for (int i = 0; i < n; i++) {
                        ids.add(buf.readVarInt());
                    }
                    int m = Math.min(buf.readVarInt(), MAX_PARTICIPANTS);
                    List<UUID> bs = new ArrayList<>();
                    for (int i = 0; i < m; i++) {
                        bs.add(buf.readUUID());
                    }
                    return new CastPayload(key, ids, bs, buf.readByte(),
                            new net.minecraft.world.phys.Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()), buf.readVarInt(), buf.readUUID(),
                            buf.readUtf(64));
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 客户端发给服务端：改一个脚本参数 / 按一个参数按钮（{@code press}）。对象是 NPC（{@code npcId >= 0}）或建筑。 */
    public record ParamPayload(int npcId, UUID building, String key, double value, boolean press) implements CustomPacketPayload {
        public static final Type<ParamPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "script_param"));
        public static final StreamCodec<io.netty.buffer.ByteBuf, ParamPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, ParamPayload::npcId,
                net.minecraft.core.UUIDUtil.STREAM_CODEC, ParamPayload::building,
                ByteBufCodecs.stringUtf8(256), ParamPayload::key,
                ByteBufCodecs.DOUBLE, ParamPayload::value,
                ByteBufCodecs.BOOL, ParamPayload::press,
                ParamPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void onParam(ParamPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        var level = player.serverLevel();
        ScriptHost host = null;
        if (payload.npcId() >= 0) {
            if (level.getEntity(payload.npcId()) instanceof GdynNpc npc && NpcCommands.canCommand(player, npc)) {
                host = ScriptRuntime.hostOf(npc);
            }
        } else {
            BuildingInstance b = BuildingManager.get(level).get(payload.building());
            if (b != null) {
                var factions = com.gaodynasty.gdynworld.internal.faction.Factions.get(player.server);
                String key = b.ownerKey(factions);
                if (player.hasPermissions(2) || key == null || key.isEmpty() || key.equals(factions.ownerKey(player.getUUID()))) {
                    host = ScriptRuntime.buildingHost(level, b.id());
                }
            }
        }
        if (host == null) {
            return;
        }
        if (payload.press()) {
            ScriptParams.press(host, payload.key());
        } else {
            ScriptParams.set(host, payload.key(), payload.value(), player);
        }
        LAST_SENT.remove(player.getUUID()); // 马上把新状态发回去（按钮可能让别的控件变灰 / 消失）
    }

    public static void onCast(CastPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        var level = player.serverLevel();
        TargetType type = TargetType.values()[Math.floorMod(payload.target(), TargetType.values().length)];
        // 先把目标解析出来。
        BuildingInstance building = payload.building().equals(CastPayload.NONE) ? null : BuildingManager.get(level).get(payload.building());
        net.minecraft.world.entity.LivingEntity entity = payload.entity() >= 0
                && level.getEntity(payload.entity()) instanceof net.minecraft.world.entity.LivingEntity le && le.isAlive() ? le : null;
        net.minecraft.world.phys.Vec3 pos = payload.pos();
        if (pos.distanceToSqr(player.position()) > NpcCommands.COMMAND_RANGE * NpcCommands.COMMAND_RANGE) {
            return;
        }
        // 显式写了选择树的技能只能走完整提交（{@link #onSubmit}），单目标瞄准绕不过树上的距离、种类、数量规则
        Object[] owner = firstOwner(player, payload.key(), payload.npcIds(), payload.buildings());
        if (owner != null && !((ScriptHost.SkillEntry) owner[1]).spec.nodes().isEmpty()) {
            com.gaodynasty.gdynworld.internal.network.FailPayload.toPlayer(player, "fail.gdynworld.select.needs_tree");
            return;
        }
        SkillTarget target;
        switch (type) {
            case UNIT -> {
                if (entity == null) {
                    com.gaodynasty.gdynworld.internal.network.FailPayload.toPlayer(player, "fail.gdynworld.need_unit");
                    return;
                }
                target = new SkillTarget(type, entity.position(), entity, null, null);
            }
            case BUILDING -> {
                if (building == null) {
                    com.gaodynasty.gdynworld.internal.network.FailPayload.toPlayer(player, "fail.gdynworld.need_building");
                    return;
                }
                target = new SkillTarget(type, door(level, building), null, building, null);
            }
            case POINT -> target = new SkillTarget(type, pos, null, null, null); // 选位置：建筑不管，点哪就是哪
            case BUILDING_OR_POINT -> target = building != null
                    ? new SkillTarget(type, door(level, building), null, building, null) // 点在建筑上：取入口
                    : new SkillTarget(type, pos, null, null, null);
            case CHUNK -> {
                var chunk = new net.minecraft.world.level.ChunkPos(net.minecraft.core.BlockPos.containing(pos));
                target = new SkillTarget(type, new net.minecraft.world.phys.Vec3(chunk.getMiddleBlockX() + 0.5, pos.y, chunk.getMiddleBlockZ() + 0.5),
                        null, null, chunk);
            }
            default -> target = null;
        }
        dispatch(player, payload.key(), payload.npcIds(), payload.buildings(), target, payload.mode());
    }

    /** 目标定好以后放技能（单目标瞄准和选择树提交共用）：根节点筛发动者，再整批调一次技能的 cast（见 {@link SkillBatch}）。 */
    static void dispatch(ServerPlayer player, String key, List<Integer> npcIds, List<UUID> buildingIds, @Nullable SkillTarget target,
                         String chosenMode) {
        SkillBatch.run(player, key, npcIds, buildingIds, target, chosenMode);
        LAST_SENT.remove(player.getUUID()); // 立即刷新技能按钮。
    }

    // ---- 选择树：提交、逐个问服务端 ----

    /** 客户端选完了：技能、发动者、选好的参数（见 SelectionRules 的格式）。 */
    public record SubmitPayload(String key, List<Integer> npcIds, List<UUID> buildings, net.minecraft.nbt.CompoundTag args)
            implements CustomPacketPayload {
        public SubmitPayload {
            npcIds = capped(npcIds);
            buildings = capped(buildings);
        }

        public static final Type<SubmitPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "skill_submit"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SubmitPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(256), SubmitPayload::key,
                ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(MAX_PARTICIPANTS)), SubmitPayload::npcIds,
                net.minecraft.core.UUIDUtil.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_PARTICIPANTS)), SubmitPayload::buildings,
                ByteBufCodecs.COMPOUND_TAG, SubmitPayload::args,
                SubmitPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 选择树：找一个能放这个技能的发动者（用它的规则判断）。返回 [宿主, 技能, 发动者位置]。 */
    @Nullable
    private static Object[] firstOwner(ServerPlayer player, String key, List<Integer> npcIds, List<UUID> buildings) {
        var level = player.serverLevel();
        for (GdynNpc npc : NpcCommands.inRange(player, npcIds)) {
            ScriptHost host = ScriptRuntime.hostOf(npc);
            ScriptHost.SkillEntry e = host != null ? entry(host, key) : null;
            if (e != null && !e.skill.spec().interact()) {   // 谁能放由根节点定（提交时整批交给它）；交互不是自己放的
                return new Object[] {host, e, npc.position()};
            }
        }
        for (UUID id : buildings) {
            BuildingInstance b = BuildingManager.get(level).get(id);
            ScriptHost host = b != null ? ScriptRuntime.buildingHost(level, id) : null;
            ScriptHost.SkillEntry e = host != null ? entry(host, key) : null;
            if (e != null && e.skill.spec().interact()) {
                continue;
            }
            if (e != null) {
                return new Object[] {host, e, net.minecraft.world.phys.Vec3.atCenterOf(b.bounds().getCenter())};
            }
        }
        return null;
    }

    /** 交互菜单选的选项（客户端发来时的键；服务端按技能选项节点的名字放进参数）。 */
    public static final String OPTION_ARG = "lordera:option";
    /** 交互的提供者是 NPC 时它的实体 ID（建筑提供的放在 buildings 里）。 */
    public static final String PROVIDER_ARG = "lordera:provider";

    /** 客户端 → 服务端：这个 NPC 提供哪些交互（长按它时）。 */
    public record InteractionsRequest(int npcId) implements CustomPacketPayload {
        public static final Type<InteractionsRequest> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "npc_interactions"));
        public static final StreamCodec<RegistryFriendlyByteBuf, InteractionsRequest> STREAM_CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_INT, InteractionsRequest::npcId, InteractionsRequest::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(InteractionsRequest r, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)
                        || !(player.serverLevel().getEntity(r.npcId()) instanceof GdynNpc npc)
                        || npc.distanceToSqr(player) > NpcCommands.COMMAND_RANGE * NpcCommands.COMMAND_RANGE) {
                    return;
                }
                Relation viewer = viewerRelation(player, npc.ownerKey());
                List<com.gaodynasty.gdynworld.internal.building.InteractionInfo> out = new ArrayList<>();
                for (var info : ScriptRuntime.npcInteractions(npc)) {
                    if ((info.relations() & viewer.bit()) != 0) {   // 根节点的 viewers：这个玩家看不看得到
                        out.add(info);
                    }
                }
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, new InteractionsReply(r.npcId(), out));
            });
        }
    }

    /** 服务端 → 客户端：这个 NPC 提供的交互。 */
    public record InteractionsReply(int npcId, List<com.gaodynasty.gdynworld.internal.building.InteractionInfo> infos)
            implements CustomPacketPayload {
        public static final Type<InteractionsReply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "npc_interactions_reply"));
        public static final StreamCodec<RegistryFriendlyByteBuf, InteractionsReply> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, InteractionsReply::npcId,
                com.gaodynasty.gdynworld.internal.building.InteractionInfo.CODEC.apply(ByteBufCodecs.list(64)), InteractionsReply::infos,
                InteractionsReply::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(InteractionsReply r, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.control.ControlModeScreen.npcInteractions(r.npcId(), r.infos()));
        }
    }

    public static void onSubmit(SubmitPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        if (SkillBatch.interaction(player, payload)) {
            return;   // 建筑提供的交互：选中的 NPC 是发动者
        }
        Object[] owner = firstOwner(player, payload.key(), payload.npcIds(), payload.buildings());
        if (owner == null) {
            return;
        }
        ScriptHost host = (ScriptHost) owner[0];
        ScriptHost.SkillEntry e = (ScriptHost.SkillEntry) owner[1];
        // 服务端权威复核：数量、规则、目标还在
        SelectionRules.Resolved r = SelectionRules.resolveStructure(e.spec, payload.args(), player, host.owner, e,
                (net.minecraft.world.phys.Vec3) owner[2]);
        if (r.reason() != null) {
            com.gaodynasty.gdynworld.internal.network.FailPayload.toPlayer(player, r.reason());
            return;
        }
        dispatch(player, payload.key(), payload.npcIds(), payload.buildings(), r.target(), r.target().mode());
    }

    /** 选的过程中问服务端：这一个候选过不过节点的规则（自定义 where 只能服务端判断）。带会话和步序，过期的回答客户端丢掉。 */
    public record PickPayload(int session, int step, String key, List<Integer> npcIds, List<UUID> buildings, String node,
                              net.minecraft.nbt.CompoundTag candidate) implements CustomPacketPayload {
        public PickPayload {
            npcIds = capped(npcIds);
            buildings = capped(buildings);
        }

        public static final Type<PickPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "skill_pick"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PickPayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.session);
                    buf.writeVarInt(p.step);
                    buf.writeUtf(p.key, 256);
                    buf.writeVarInt(p.npcIds.size());
                    p.npcIds.forEach(buf::writeVarInt);
                    buf.writeVarInt(p.buildings.size());
                    p.buildings.forEach(buf::writeUUID);
                    buf.writeUtf(p.node, 64);
                    buf.writeNbt(p.candidate);
                },
                buf -> {
                    int session = buf.readVarInt(), step = buf.readVarInt();
                    String key = buf.readUtf(256);
                    List<Integer> ids = new ArrayList<>();
                    for (int i = Math.min(buf.readVarInt(), MAX_PARTICIPANTS); i > 0; i--) ids.add(buf.readVarInt());
                    List<UUID> bs = new ArrayList<>();
                    for (int i = Math.min(buf.readVarInt(), MAX_PARTICIPANTS); i > 0; i--) bs.add(buf.readUUID());
                    String node = buf.readUtf(64);
                    var c = buf.readNbt();
                    return new PickPayload(session, step, key, ids, bs, node, c != null ? c : new net.minecraft.nbt.CompoundTag());
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record VerdictPayload(int session, int step, String reason) implements CustomPacketPayload {
        public static final Type<VerdictPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "skill_verdict"));
        public static final StreamCodec<RegistryFriendlyByteBuf, VerdictPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, VerdictPayload::session, ByteBufCodecs.VAR_INT, VerdictPayload::step,
                ByteBufCodecs.stringUtf8(256), VerdictPayload::reason, VerdictPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void onPick(PickPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        if (payload.key().startsWith(Asks.KEY_PREFIX)) {   // 行为树的询问：按请求复核
            String why = Asks.verify(player, payload.key(), payload.node(), payload.candidate());
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, new VerdictPayload(payload.session(), payload.step(), why == null ? "" : why));
            return;
        }
        Object[] owner = firstOwner(player, payload.key(), payload.npcIds(), payload.buildings());
        String reason = "gui.gdynworld.skill.bad_target";
        if (owner != null) {
            ScriptHost host = (ScriptHost) owner[0];
            ScriptHost.SkillEntry e = (ScriptHost.SkillEntry) owner[1];
            var node = findNode(e.spec.nodes(), payload.node());
            Object v = SelectionRules.decode(player.serverLevel(), payload.candidate());
            if (node != null && v != null) {
                String why = SelectionRules.check(node, v, player, host.owner, e, List.of(), (net.minecraft.world.phys.Vec3) owner[2]);
                reason = why != null ? why : "";
            }
        }
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, new VerdictPayload(payload.session(), payload.step(), reason));
    }

    @Nullable
    private static com.gaodynasty.gdynworld.api.script.Select findNode(List<com.gaodynasty.gdynworld.api.script.Select> nodes, String id) {
        for (var n : nodes) {
            if (n.id().equals(id)) {
                return n;
            }
            for (var b : n.branches().values()) {
                var found = findNode(b, id);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** 客户端收到判定（交给当前的选择会话）。 */
    public static void onVerdict(VerdictPayload payload, IPayloadContext context) {
        com.gaodynasty.gdynworld.internal.client.control.SelectionSession.onVerdict(payload.session(), payload.step(), payload.reason());
    }

    /** 填上玩家选的模式（不是这个技能的模式就用它的第一个，没有模式就是空）。 */
    static SkillTarget withMode(SkillTarget t, ScriptHost.SkillEntry e, String mode) {
        String[] modes = e.skill.spec().modes();
        if (modes.length == 0) {
            return t.withMode("");
        }
        for (String m : modes) {
            if (m.equals(mode)) {
                return t.withMode(m);
            }
        }
        return t.withMode(modes[0]);
    }

    /** 这个宿主里能用的那一份技能（重复挂载时取第一个没坏、准备好的，没有就取第一个）。 */
    @Nullable
    static ScriptHost.SkillEntry entry(ScriptHost host, String key) {
        ScriptHost.SkillEntry first = null;
        for (ScriptHost.SkillEntry e : host.skills) {
            if (e.key.equals(key) && !e.broken && (!e.skill.spec().passive() || e.manual)) {
                if (first == null) {
                    first = e;
                }
                if (e.skill.isReady()) {
                    return e;
                }
            }
        }
        return first;
    }

    private static net.minecraft.world.phys.Vec3 door(net.minecraft.server.level.ServerLevel level, BuildingInstance b) {
        return net.minecraft.world.phys.Vec3.atBottomCenterOf(com.gaodynasty.gdynworld.internal.building.Housing.exitSpot(level, b));
    }

    // ---- 脚本法杖编辑器 ----

    /** 编辑器中显示的脚本条目。编译成功时 {@code error} 为空字符串。 */
    /**
     * 编辑器里的一个脚本：{@code builtin} 是随模组发布的（{@code group} = 提供它的模组），否则是脚本包里的
     * （{@code group} = 「包 ID/文件夹」，根目录的文件夹是空的；编辑器先按包、再按文件夹分两级）。
     */
    public record CatalogEntry(String name, boolean building, List<String> effects, String error, boolean builtin, String group) {
        static final StreamCodec<RegistryFriendlyByteBuf, CatalogEntry> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(256), CatalogEntry::name,
                ByteBufCodecs.BOOL, CatalogEntry::building,
                ByteBufCodecs.stringUtf8(256).apply(ByteBufCodecs.list(64)), CatalogEntry::effects,
                ByteBufCodecs.stringUtf8(4096), CatalogEntry::error,
                ByteBufCodecs.BOOL, CatalogEntry::builtin,
                ByteBufCodecs.stringUtf8(256), CatalogEntry::group,
                CatalogEntry::new);

        static CatalogEntry of(ScriptType type) {
            boolean builtin = !ScriptLibrary.external(type.origin);
            String group = builtin ? type.origin : type.origin + "/" + folder(type.name);
            return new CatalogEntry(type.name, type.kind == ScriptType.Kind.BUILDING,
                    type.effects.stream().map(ScriptType.EffectDef::id).toList(), "", builtin, group);
        }
    }

    /** 脚本 ID（{@code 包:路径/类名}）里的文件夹部分，根目录是空串。 */
    static String folder(String id) {
        String path = id.substring(id.indexOf(':') + 1);
        int slash = path.lastIndexOf('/');
        return slash < 0 ? "" : path.substring(0, slash);
    }

    /** 服务端发给客户端：为 NPC（{@code npcId} ≥ 0）或一个建筑类型打开编辑器。 */
    public record EditorRow(String name, long instance) {
        static final StreamCodec<RegistryFriendlyByteBuf, EditorRow> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(256), EditorRow::name,
                ByteBufCodecs.VAR_LONG, EditorRow::instance, EditorRow::new);

        /** Zero denotes a newly selected script. Existing rows carry their saved attachment ID. */
        public EditorRow(String name) { this(name, 0); }
    }

    static List<EditorRow> editorRows(AttachmentList list) {
        List<EditorRow> rows = new ArrayList<>();
        for (var rec : list.recs()) {
            var type = ScriptRuntime.type(rec.script);
            if (type == null || !isHidden(type))
                rows.add(new EditorRow(type == null ? rec.script : type.name, rec.id));
        }
        return rows;
    }

    public record OpenEditorPayload(int npcId, String buildingType, String targetName, List<CatalogEntry> catalog,
                                    List<EditorRow> current) implements CustomPacketPayload {
        public static final Type<OpenEditorPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "script_editor"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenEditorPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, OpenEditorPayload::npcId,
                ByteBufCodecs.stringUtf8(256), OpenEditorPayload::buildingType,
                ByteBufCodecs.stringUtf8(256), OpenEditorPayload::targetName,
                CatalogEntry.CODEC.apply(ByteBufCodecs.list(1024)), OpenEditorPayload::catalog,
                EditorRow.CODEC.apply(ByteBufCodecs.list(256)), OpenEditorPayload::current,
                OpenEditorPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 客户端缓存服务端请求打开的编辑器，在下一次客户端更新时处理。 */
    @Nullable
    public static volatile OpenEditorPayload pendingEditor;

    public static void onOpenEditor(OpenEditorPayload payload, IPayloadContext context) {
        pendingEditor = payload;
    }

    /** 在服务端为某个 NPC 或某种建筑打开脚本编辑器。 */
    /** 世界（规则）脚本的编辑目标（放在 buildingType 字段里）。 */
    public static final String RULE_TARGET = "@rule";

    static boolean isHidden(ScriptType type) {
        if (type.definition != null) return type.definition.hidden();
        if (type.kind.content() || type.effectTarget != null) {
            return true;
        }
        // 纯客户端脚本外壳（服务端无任何钩子、技能、定时更新、改写或参数）：自动不出现在服务端挂载列表
        if (type.hooks == 0 && type.effects.isEmpty() && type.updates.isEmpty()
                && type.hookDefs.isEmpty() && type.patchDefs.isEmpty() && type.params.isEmpty()) {
            return true;
        }
        var ann = type.type.getAnnotation(com.gaodynasty.gdynworld.api.script.Script.class);
        return ann != null && ann.hidden();
    }

    /** OP：打开世界（规则）脚本的挂载编辑。列表里只有规则脚本。 */
    public static void openRuleEditor(ServerPlayer player) {
        if (!player.hasPermissions(2)) {
            return;
        }
        List<CatalogEntry> catalog = new ArrayList<>();
        for (ScriptType type : ScriptRuntime.types().values()) {
            if (type.kind == ScriptType.Kind.RULE && !isHidden(type)) {
                catalog.add(CatalogEntry.of(type));
            }
        }
        PacketDistributor.sendToPlayer(player, new OpenEditorPayload(-1, RULE_TARGET, "", catalog,
                editorRows(ScriptState.get(player.server).rule)));
    }

    /** 玩家脚本的编辑目标：{@code @player:<UUID>}。 */
    public static final String PLAYER_TARGET = "@player:";

    /** OP：打开一个玩家的脚本挂载编辑（控制模式选中玩家 Q+J）。列表里是玩家脚本和通用的 LivingScript。 */
    public static void openPlayerEditor(ServerPlayer op, ServerPlayer target) {
        if (!op.hasPermissions(2)) {
            return;
        }
        List<CatalogEntry> catalog = new ArrayList<>();
        for (ScriptType type : ScriptRuntime.types().values()) {
            if (ScriptType.Kind.PLAYER.accepts(type.kind) && !isHidden(type)) {   // 玩家脚本和通用（LivingScript）的
                catalog.add(CatalogEntry.of(type));
            }
        }
        PacketDistributor.sendToPlayer(op, new OpenEditorPayload(-1, PLAYER_TARGET + target.getUUID(), target.getGameProfile().getName(),
                catalog, editorRows(ScriptRuntime.listOf(target))));
    }

    /** 区块脚本的编辑目标（放在 buildingType 字段里）：{@code @chunk:<区块 long>}，维度是玩家所在的。 */
    public static final String CHUNK_TARGET = "@chunk:";

    /** OP：打开一个区块的区块脚本挂载编辑（区块视图里 Q+J）。列表里只有区块脚本。 */
    public static void openChunkEditor(ServerPlayer player, long chunk) {
        if (!player.hasPermissions(2)) {
            return;
        }
        List<CatalogEntry> catalog = new ArrayList<>();
        for (ScriptType type : ScriptRuntime.types().values()) {
            if (type.kind == ScriptType.Kind.CHUNK && !isHidden(type)) {
                catalog.add(CatalogEntry.of(type));
            }
        }
        var pos = new net.minecraft.world.level.ChunkPos(chunk);
        PacketDistributor.sendToPlayer(player, new OpenEditorPayload(-1, CHUNK_TARGET + chunk,
                pos.x + ", " + pos.z, catalog,
                ScriptRuntime.chunkScriptNames(player.serverLevel(), chunk).stream().map(EditorRow::new).toList()));
    }

    public static void openEditor(ServerPlayer player, @Nullable net.minecraft.world.entity.LivingEntity npc, @Nullable BuildingInstance building) {
        List<CatalogEntry> catalog = new ArrayList<>();
        ScriptType.Kind want = npc != null ? ScriptRuntime.layerOf(npc) : ScriptType.Kind.BUILDING;
        for (ScriptType type : ScriptRuntime.types().values()) {
            if (!want.accepts(type.kind) || isHidden(type)) {
                continue; // 规则 / 维度 / 效果 / 隐藏脚本不进单位挂载列表
            }
            catalog.add(CatalogEntry.of(type));   // 内置的也列出来（默认挂着，可以关掉）
        }
        ScriptRuntime.errors().forEach((file, msgs) -> {
            String name = file.getFileName().toString().replace(".java", "");
            catalog.add(new CatalogEntry(name, false, List.of(), String.join("\n", msgs.subList(0, Math.min(6, msgs.size()))), false, ""));
        });
        if (npc != null) {
            PacketDistributor.sendToPlayer(player, new OpenEditorPayload(npc.getId(), "", npc.getName().getString(), catalog, editorRows(ScriptRuntime.listOf(npc))));
        } else if (building != null) {
            PacketDistributor.sendToPlayer(player, new OpenEditorPayload(-1, building.typeId().toString(), "",
                    catalog, ScriptAssignments.get(player.server).scripts(building.typeId()).stream().map(EditorRow::new).toList()));
        }
    }

    /** 客户端发给服务端：保存该 NPC 或建筑类型的新脚本列表。 */
    public record SetScriptsPayload(int npcId, String buildingType, List<EditorRow> scripts) implements CustomPacketPayload {
        public static final Type<SetScriptsPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "set_scripts"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SetScriptsPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, SetScriptsPayload::npcId,
                ByteBufCodecs.stringUtf8(256), SetScriptsPayload::buildingType,
                EditorRow.CODEC.apply(ByteBufCodecs.list(256)), SetScriptsPayload::scripts,
                SetScriptsPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void onSetScripts(SetScriptsPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || !player.hasPermissions(2)) {
            return;
        }
        if (payload.npcId() >= 0) {
            if (player.serverLevel().getEntity(payload.npcId()) instanceof net.minecraft.world.entity.LivingEntity npc) {
                // 按实例增删：不重建这个 NPC 的脚本宿主，没动的脚本对象、冷却和进行中的任务都留着
                ScriptRuntime.applyEditor(player, npc, payload.scripts());
            }
        } else if (payload.buildingType().startsWith(PLAYER_TARGET)) {
            try {
                ServerPlayer target = player.server.getPlayerList().getPlayer(UUID.fromString(payload.buildingType().substring(PLAYER_TARGET.length())));
                if (target != null) {
                    ScriptRuntime.applyEditor(player, target, payload.scripts());
                }
            } catch (IllegalArgumentException ignored) {
                // 坏目标：不管
            }
        } else if (payload.buildingType().startsWith(CHUNK_TARGET)) {
            try {
                long chunk = Long.parseLong(payload.buildingType().substring(CHUNK_TARGET.length()));
                ScriptRuntime.setChunkScripts(player.serverLevel(), chunk, payload.scripts().stream().map(EditorRow::name).map(ScriptRuntime::idOf).toList());
            } catch (NumberFormatException ignored) {
                // 坏目标：不管
            }
        } else if (RULE_TARGET.equals(payload.buildingType())) {
            // 世界（规则）脚本：改挂载列表后重载（只重建绑定，没改的脚本不重编）
            ScriptState state = ScriptState.get(player.server);
            ScriptRuntime.applyEditor(player, null, payload.scripts());
            state.setDirty();
            var server = player.server;
            ScriptImports.prepare(server, java.util.List.of(), () -> ScriptRuntime.reload(server));
        } else {
            ResourceLocation type = ResourceLocation.tryParse(payload.buildingType());
            if (type != null) {
                ScriptAssignments.get(player.server).set(type, payload.scripts().stream().map(EditorRow::name).toList());
            }
        }
    }

    /** 供脚本法杖查询指定位置的建筑。 */
    @Nullable
    public static BuildingInstance buildingAt(ServerPlayer player, net.minecraft.core.BlockPos pos) {
        return BuildingManager.get(player.serverLevel()).at(pos);
    }
}

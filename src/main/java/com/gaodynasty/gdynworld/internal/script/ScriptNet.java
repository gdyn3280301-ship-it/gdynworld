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

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Networking of the script system: script translations to players, skill states of the units a
 * player has selected (for the skill buttons), casting orders, and the script wand's editor.
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class ScriptNet {
    private static final int STATE_INTERVAL = 4;
    public static final int MAX_WATCH = 64;

    private ScriptNet() {}

    // ---- translations ----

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

    // ---- skill states for selected units ----

    /** One skill of one NPC as the client sees it. {@code reason} is a lang key or "". */
    public record SkillState(String key, boolean passive, int cooldownLeft, int cooldownTotal, boolean usable, String reason, int mana) {
        static final StreamCodec<RegistryFriendlyByteBuf, SkillState> CODEC = StreamCodec.of(
                (buf, s) -> {
                    buf.writeUtf(s.key, 256);
                    buf.writeBoolean(s.passive);
                    buf.writeVarInt(s.cooldownLeft);
                    buf.writeVarInt(s.cooldownTotal);
                    buf.writeBoolean(s.usable);
                    buf.writeUtf(s.reason, 256);
                    buf.writeVarInt(s.mana);
                },
                buf -> new SkillState(buf.readUtf(256), buf.readBoolean(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean(),
                        buf.readUtf(256), buf.readVarInt()));

        public boolean ready() {
            return cooldownLeft == 0;
        }
    }

    public record NpcSkills(int npcId, List<SkillState> skills) {
        static final StreamCodec<RegistryFriendlyByteBuf, NpcSkills> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, NpcSkills::npcId,
                SkillState.CODEC.apply(ByteBufCodecs.list(256)), NpcSkills::skills,
                NpcSkills::new);
    }

    public record StatesPayload(List<NpcSkills> npcs) implements CustomPacketPayload {
        public static final Type<StatesPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "skill_states"));
        public static final StreamCodec<RegistryFriendlyByteBuf, StatesPayload> STREAM_CODEC =
                NpcSkills.CODEC.apply(ByteBufCodecs.list(MAX_WATCH)).map(StatesPayload::new, StatesPayload::npcs);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client: latest skill states per NPC id. */
    private static volatile Map<Integer, List<SkillState>> clientStates = Map.of();

    public static Map<Integer, List<SkillState>> clientStates() {
        return clientStates;
    }

    public static void onStates(StatesPayload payload, IPayloadContext context) {
        Map<Integer, List<SkillState>> map = new HashMap<>();
        payload.npcs().forEach(n -> map.put(n.npcId(), n.skills()));
        clientStates = map;
    }

    /** Client → server: the units whose skills this player wants to see (its selection). */
    public record WatchPayload(List<Integer> npcIds) implements CustomPacketPayload {
        public static final Type<WatchPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "skill_watch"));
        public static final StreamCodec<io.netty.buffer.ByteBuf, WatchPayload> STREAM_CODEC =
                ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(MAX_WATCH)).map(WatchPayload::new, WatchPayload::npcIds);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static final Map<UUID, List<Integer>> WATCHING = new HashMap<>();
    private static final Map<UUID, StatesPayload> LAST_SENT = new HashMap<>();

    public static void onWatch(WatchPayload payload, IPayloadContext context) {
        if (context.player() instanceof ServerPlayer player) {
            if (payload.npcIds().isEmpty()) {
                WATCHING.remove(player.getUUID());
            } else {
                WATCHING.put(player.getUUID(), List.copyOf(payload.npcIds()));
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
            for (int id : e.getValue()) {
                if (player.serverLevel().getEntity(id) instanceof GdynNpc npc) {
                    ScriptHost host = ScriptRuntime.hostOf(npc);
                    if (host != null && !host.skills.isEmpty()) {
                        list.add(new NpcSkills(id, states(host)));
                    }
                }
            }
            StatesPayload payload = new StatesPayload(list);
            if (!payload.equals(LAST_SENT.get(e.getKey()))) {
                LAST_SENT.put(e.getKey(), payload);
                PacketDistributor.sendToPlayer(player, payload);
            }
        }
    }

    private static List<SkillState> states(ScriptHost host) {
        List<SkillState> out = new ArrayList<>();
        for (ScriptHost.SkillEntry e : host.skills) {
            if (e.broken) {
                continue;
            }
            String reason = ScriptRuntime.reason(host, e);
            out.add(new SkillState(e.key, e.skill.isPassive(), e.skill.cooldownLeft(), e.skill.cooldownTicks(),
                    ScriptRuntime.usable(host, e), reason != null ? reason : "", e.skill.manaCost()));
        }
        return out;
    }

    // ---- casting ----

    /**
     * Client → server: cast skill {@code key} with these units. StarCraft 2 style for skills without
     * a target: every selected unit that can use it right now does; the others are skipped.
     */
    public record CastPayload(String key, List<Integer> npcIds) implements CustomPacketPayload {
        public static final Type<CastPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "skill_cast"));
        public static final StreamCodec<RegistryFriendlyByteBuf, CastPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(256), CastPayload::key,
                ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(MAX_WATCH)), CastPayload::npcIds,
                CastPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void onCast(CastPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        for (GdynNpc npc : NpcCommands.commandable(player, payload.npcIds())) {
            ScriptHost host = ScriptRuntime.hostOf(npc);
            if (host == null) {
                continue;
            }
            for (ScriptHost.SkillEntry e : host.skills) {
                if (e.key.equals(payload.key()) && !e.skill.isPassive() && ScriptRuntime.use(host, e)) {
                    break; // one use per unit (repeated attachments: the first ready one)
                }
            }
        }
        LAST_SENT.remove(player.getUUID()); // refresh buttons right away
    }

    // ---- script wand editor ----

    /** A script as the editor lists it. {@code error} is "" when it compiled fine. */
    public record CatalogEntry(String name, boolean building, List<String> effects, String error) {
        static final StreamCodec<RegistryFriendlyByteBuf, CatalogEntry> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(256), CatalogEntry::name,
                ByteBufCodecs.BOOL, CatalogEntry::building,
                ByteBufCodecs.stringUtf8(256).apply(ByteBufCodecs.list(64)), CatalogEntry::effects,
                ByteBufCodecs.stringUtf8(4096), CatalogEntry::error,
                CatalogEntry::new);
    }

    /** Server → client: open the editor for an NPC ({@code npcId} ≥ 0) or a building type. */
    public record OpenEditorPayload(int npcId, String buildingType, String targetName, List<CatalogEntry> catalog,
                                    List<String> current) implements CustomPacketPayload {
        public static final Type<OpenEditorPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "script_editor"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenEditorPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, OpenEditorPayload::npcId,
                ByteBufCodecs.stringUtf8(256), OpenEditorPayload::buildingType,
                ByteBufCodecs.stringUtf8(256), OpenEditorPayload::targetName,
                CatalogEntry.CODEC.apply(ByteBufCodecs.list(1024)), OpenEditorPayload::catalog,
                ByteBufCodecs.stringUtf8(256).apply(ByteBufCodecs.list(256)), OpenEditorPayload::current,
                OpenEditorPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client: an editor the server asked to open (picked up by the client tick). */
    @Nullable
    public static volatile OpenEditorPayload pendingEditor;

    public static void onOpenEditor(OpenEditorPayload payload, IPayloadContext context) {
        pendingEditor = payload;
    }

    /** Server side: opens the editor for an NPC or for the type of a building. */
    public static void openEditor(ServerPlayer player, @Nullable GdynNpc npc, @Nullable BuildingInstance building) {
        List<CatalogEntry> catalog = new ArrayList<>();
        Path root = ScriptFiles.root();
        for (ScriptType type : ScriptRuntime.types().values()) {
            catalog.add(new CatalogEntry(type.name, type.kind == ScriptType.Kind.BUILDING,
                    type.effects.stream().map(ScriptType.EffectDef::id).toList(), ""));
        }
        ScriptRuntime.errors().forEach((file, msgs) -> {
            String name = file.getFileName().toString().replace(".java", "");
            catalog.add(new CatalogEntry(name, false, List.of(), String.join("\n", msgs.subList(0, Math.min(6, msgs.size())))));
        });
        if (npc != null) {
            PacketDistributor.sendToPlayer(player, new OpenEditorPayload(npc.getId(), "", npc.getName().getString(), catalog, npc.scripts()));
        } else if (building != null) {
            PacketDistributor.sendToPlayer(player, new OpenEditorPayload(-1, building.typeId().toString(), "",
                    catalog, ScriptAssignments.get(player.server).scripts(building.typeId())));
        }
    }

    /** Client → server: the new script list of the edited NPC / building type. */
    public record SetScriptsPayload(int npcId, String buildingType, List<String> scripts) implements CustomPacketPayload {
        public static final Type<SetScriptsPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "set_scripts"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SetScriptsPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, SetScriptsPayload::npcId,
                ByteBufCodecs.stringUtf8(256), SetScriptsPayload::buildingType,
                ByteBufCodecs.stringUtf8(256).apply(ByteBufCodecs.list(256)), SetScriptsPayload::scripts,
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
            if (player.serverLevel().getEntity(payload.npcId()) instanceof GdynNpc npc) {
                npc.setScripts(payload.scripts());
                ScriptRuntime.detachNpc(npc); // rebuilt with the new list on its next tick
            }
        } else {
            ResourceLocation type = ResourceLocation.tryParse(payload.buildingType());
            if (type != null) {
                ScriptAssignments.get(player.server).set(type, payload.scripts());
            }
        }
    }

    /** Helper for the wand: the building at a position, if any. */
    @Nullable
    public static BuildingInstance buildingAt(ServerPlayer player, net.minecraft.core.BlockPos pos) {
        return BuildingManager.get(player.serverLevel()).at(pos);
    }
}

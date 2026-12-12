package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Casters;
import com.gaodynasty.gdynworld.api.script.Command;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.TargetType;
import com.gaodynasty.gdynworld.api.script.Usable;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.network.FailPayload;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.exec.Group;
import com.gaodynasty.gdynworld.internal.exec.Groups;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * 玩家技能：玩家脚本里的 {@code @Effect}。服务端每半秒把这个玩家的技能（名字、冷却、能不能放）发给他自己（变了才发）；
 * 客户端不在控制模式时按技能键放，带上准星指着的实体或方块。服务端按技能声明的目标类型取目标、查射程和冷却消耗，
 * 再调一次 {@code cast}（参与者就是这个玩家）。玩家不能执行要做一会儿的任务：技能返回了任务就提示并跳过。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class PlayerSkills {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<UUID, List<Entry>> LAST = new HashMap<>();

    private PlayerSkills() {}

    /** 一个技能的状态：键、名字（语言键）、颜色、冷却还差多少 / 一轮多少、是不是计时冷却、不能放的原因（能放是空的）。 */
    public record Entry(String key, String label, int color, int left, int total, boolean timed, String reason) {}

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 10 != 3) {
            return;
        }
        for (ServerPlayer p : event.getServer().getPlayerList().getPlayers()) {
            sync(p);
        }
    }

    /** 技能栏状态变了就发给这个玩家（没变不发）。 */
    static void sync(ServerPlayer p) {
        List<Entry> now = new ArrayList<>();
        ScriptHost host = ScriptRuntime.playerHost(p);
        if (host != null) {
            for (ScriptHost.SkillEntry e : ScriptRuntime.playerSkills(p)) {
                Usable u = ScriptRuntime.admission(host, e, false);
                if (u.isReady() && e.inFlight > 0) {
                    u = Usable.disabled("gui.gdynworld.skill.in_progress");
                }
                if (u.isHidden()) {
                    continue;
                }
                now.add(new Entry(e.key, "effect." + e.key, e.skill.spec().color(), e.skill.cooldownLeft(), e.skill.cooldownTotal(),
                        e.skill.timedCooldown(), u.isReady() ? "" : u.reason().isEmpty() ? "gui.gdynworld.skill.unavailable" : u.reason()));
            }
        }
        List<Entry> last = LAST.get(p.getUUID());
        if (!now.equals(last) && !(last == null && now.isEmpty())) {
            LAST.put(p.getUUID(), now);
            PacketDistributor.sendToPlayer(p, new SkillsPayload(now));
        }
    }

    @SubscribeEvent
    static void onLogout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        LAST.remove(event.getEntity().getUUID());
    }

    // ---- 放技能 ----

    private static void cast(ServerPlayer player, CastPayload p) {
        ScriptHost host = ScriptRuntime.playerHost(player);
        List<ScriptHost.SkillEntry> skills = ScriptRuntime.playerSkills(player);
        if (host == null || p.index() < 0 || p.index() >= skills.size()) {
            return;
        }
        ScriptHost.SkillEntry entry = skills.get(p.index());
        Usable u = entry.inFlight > 0 ? Usable.disabled("gui.gdynworld.skill.in_progress") : ScriptRuntime.admission(host, entry, false);
        if (!u.isReady()) {
            FailPayload.toPlayer(player, u.reason().isEmpty() ? "gui.gdynworld.skill.unavailable" : u.reason());
            return;
        }
        ServerLevel level = player.serverLevel();
        LivingEntity entity = p.entity() >= 0 && level.getEntity(p.entity()) instanceof LivingEntity e && e.isAlive() ? e : null;
        Vec3 hit = p.hit();
        if (hit.distanceToSqr(player.position()) > 128 * 128) {
            return;
        }
        TargetType type = entry.skill.spec().target();
        SkillTarget target = switch (type) {
            case NONE -> SkillTarget.none(player.position());
            case UNIT -> entity != null ? new SkillTarget(TargetType.UNIT, entity.position(), entity, null, null) : null;
            case BUILDING -> {
                var b = BuildingManager.get(level).at(BlockPos.containing(hit));
                yield b != null ? new SkillTarget(TargetType.BUILDING, hit, null, b, null) : null;
            }
            case CHUNK -> new SkillTarget(TargetType.CHUNK, hit, null, null, new net.minecraft.world.level.ChunkPos(BlockPos.containing(hit)));
            default -> {
                var b = BuildingManager.get(level).at(BlockPos.containing(hit));
                yield new SkillTarget(b != null && type == TargetType.BUILDING_OR_POINT ? TargetType.BUILDING : TargetType.POINT,
                        hit, null, b != null && type == TargetType.BUILDING_OR_POINT ? b : null, null);
            }
        };
        if (target == null) {
            FailPayload.toPlayer(player, "fail.gdynworld.player_skill.need_target");
            return;
        }
        double range = entry.skill.spec().range();
        if (type != TargetType.NONE && range > 0 && target.currentPos().distanceTo(player.position()) > range) {
            FailPayload.toPlayer(player, "fail.gdynworld.out_of_range");
            return;
        }
        PlayerCasters casters = new PlayerCasters(player, host, entry, target);
        try {
            entry.skill.cast(target.withParticipants(casters));
        } catch (Throwable t) {
            LOGGER.error("Player skill {} failed in cast and is now off", entry.key, t);
            entry.broken = true;
        }
    }

    /**
     * 放一个玩家技能：调 {@code task}，马上生效的（返回 null）当场扣消耗、进冷却；返回了行为树的交给玩家自己的执行器，
     * 成功结束才扣（和 NPC 一样）。
     */
    static void begin(ServerPlayer player, ScriptHost host, ScriptHost.SkillEntry entry, SkillTarget target, Command.Enqueue enqueue) {
        @SuppressWarnings("unchecked")
        var tree = (com.gaodynasty.gdynworld.internal.exec.Behavior<ServerPlayer>) ScriptRuntime.beginAny(host, entry, player, target, true);
        if (tree != null) {
            var branch = com.gaodynasty.gdynworld.internal.exec.Branch.of(tree).origin(Command.player(player.getUUID(), enqueue, java.util.Set.of(), 0));
            if (tree instanceof Committing<?> c) {
                branch.onEnd(c::release);   // 还没开始就被顶掉、撤掉也释放（stop 只在开始过的分支上调）
            }
            if (!com.gaodynasty.gdynworld.internal.player.PlayerExec.of(player).submit(branch) && tree instanceof Committing<?> c) {
                c.release();
            }
        }
        sync(player);   // 在途、冷却马上告诉客户端（不等下一次半秒的同步）
    }

    /** 玩家技能的参与者：就是这个玩家自己，放出来的行为树交给玩家自己的执行器。 */
    static final class PlayerCasters extends Casters<ServerPlayer> {
        private final ServerPlayer player;
        private final ScriptHost host;
        private final ScriptHost.SkillEntry entry;

        PlayerCasters(ServerPlayer player, ScriptHost host, ScriptHost.SkillEntry entry, SkillTarget target) {
            super(ServerPlayer.class, List.of(player), target, Command.player(player.getUUID(), Command.Enqueue.REPLACE, java.util.Set.of(), 0));
            this.player = player;
            this.host = host;
            this.entry = entry;
        }

        @Override
        public boolean hasSkill(ServerPlayer actor) {
            return actor == player;
        }

        @Override
        public Vec3 position(ServerPlayer actor) {
            return actor.position();
        }

        @Override
        public void together(List<ServerPlayer> group, SkillTarget t) {
            if (!group.contains(player)) {
                return;
            }
            begin(player, host, entry, t.withParticipants(null), Command.Enqueue.APPEND);
        }

        @Override
        @Nullable
        public UUID findGroup(String kind, Object identity) {
            Group t = Groups.get(player.serverLevel()).find(kind, identity);
            return t != null ? t.id : null;
        }

        @Override
        public UUID newGroup(String kind, Object identity, Function<GdynNpc, Node> behaviour) {
            return Groups.get(player.serverLevel()).create(Groups.simple(kind, identity, behaviour)).id;
        }

        @Override
        public void join(UUID groupId, List<ServerPlayer> group) {
            FailPayload.toPlayer(player, "fail.gdynworld.player_skill.task");   // 分组的行为是 NPC 节点，玩家不加入
        }

        @Override
        @Nullable
        public Group group(UUID id) {
            return Groups.get(player.serverLevel()).byId(id);
        }

        @Override
        public <T extends Group> List<T> groups(Class<T> type, java.util.function.Predicate<T> filter) {
            return Groups.get(player.serverLevel()).query(type, filter);
        }

        @Override
        public <T extends Group> T create(Function<ServerLevel, T> factory) {
            return Groups.get(player.serverLevel()).create(factory);
        }

        @Override
        public <T extends Group> T add(T task) {
            return Groups.get(player.serverLevel()).add(task);
        }

        @Override
        public ServerLevel level() {
            return player.serverLevel();
        }

        @Override
        public ServerPlayer player() {
            return player;
        }
    }

    // ---- 网络 ----

    /** 服务端 → 客户端：这个玩家自己的技能。 */
    public record SkillsPayload(List<Entry> skills) implements CustomPacketPayload {
        public static final Type<SkillsPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "player_skills"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SkillsPayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.skills.size());
                    for (Entry e : p.skills) {
                        buf.writeUtf(e.key(), 256);
                        buf.writeUtf(e.label(), 256);
                        buf.writeInt(e.color());
                        buf.writeVarInt(e.left());
                        buf.writeVarInt(e.total());
                        buf.writeBoolean(e.timed());
                        buf.writeUtf(e.reason(), 256);
                    }
                },
                buf -> {
                    List<Entry> out = new ArrayList<>();
                    for (int i = Math.min(buf.readVarInt(), 16); i > 0; i--) {
                        out.add(new Entry(buf.readUtf(256), buf.readUtf(256), buf.readInt(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean(),
                                buf.readUtf(256)));
                    }
                    return new SkillsPayload(out);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(SkillsPayload p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.api.script.client.ClientPlayerSkills.receive(p.skills()));
        }
    }

    /** 客户端 → 服务端：放第几个技能，准星指着的实体（没有是 -1）和点。 */
    public record CastPayload(int index, int entity, Vec3 hit) implements CustomPacketPayload {
        public static final Type<CastPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "player_cast"));
        public static final StreamCodec<RegistryFriendlyByteBuf, CastPayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.index);
                    buf.writeVarInt(p.entity + 1);
                    buf.writeDouble(p.hit.x);
                    buf.writeDouble(p.hit.y);
                    buf.writeDouble(p.hit.z);
                },
                buf -> new CastPayload(buf.readVarInt(), buf.readVarInt() - 1, new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble())));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(CastPayload p, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player && !player.isSpectator()) {
                    cast(player, p);
                }
            });
        }
    }
}

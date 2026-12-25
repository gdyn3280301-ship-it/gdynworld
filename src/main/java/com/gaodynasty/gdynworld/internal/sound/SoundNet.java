package com.gaodynasty.gdynworld.internal.sound;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 音效的网络部分：外置音效和循环音效走自己的包（内置一次性的走原版放音包，不到这里）。
 * 循环音效按实体登记，玩家开始追踪这个实体时补发；实体离开世界、到时间、{@code stop} 时撤掉。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class SoundNet {
    private static long next = 1;
    /** 循环中的：句柄 → 那一次。 */
    private static final Map<Long, Loop> LOOPS = new HashMap<>();
    /** 实体 ID → 它身上的循环句柄。 */
    private static final Map<Integer, List<Long>> BY_ENTITY = new HashMap<>();

    private static final class Loop {
        final ServerLevel level;
        /** 两个里有一个。 */
        final Entity entity;
        final RigidBody body;
        final Play play;
        float volume, pitch, sentVolume, sentPitch;
        final Map<String, Float> params, sentParams = new HashMap<>();
        long sent;

        Loop(ServerLevel level, Entity entity, RigidBody body, Play play) {
            this.level = level;
            this.entity = entity;
            this.body = body;
            this.play = play;
            params = new HashMap<>(play.params);
            sentParams.putAll(params);
            volume = sentVolume = play.volume;
            pitch = sentPitch = play.pitch;
        }

        Play now() {
            return new Play(play.handle, play.id, body == null ? play.pos : body.position(), play.entity, play.source, volume, pitch, true, play.body, play.event, Map.copyOf(params));
        }

        void tell(net.minecraft.network.protocol.common.custom.CustomPacketPayload p) {
            if (body == null) PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity, p);
            else PacketDistributor.sendToPlayersInDimension(level, p);
        }
    }

    private SoundNet() {}

    public static void play(ServerLevel level, Play p, Vec3 pos, float volume) {
        play(level, p, pos, 16.0 * Math.max(1.0F, volume));
    }

    public static void play(ServerLevel level, Play p, Vec3 pos, double range) {
        PacketDistributor.sendToPlayersNear(level, null, pos.x, pos.y, pos.z, range, p);
    }

    public static void to(ServerPlayer player, Play p) {
        PacketDistributor.sendToPlayer(player, p);
    }

    public static long loop(ServerLevel level, Entity e, String id, SoundSource source, float volume, float pitch, double seconds, boolean event) {
        long h = next++;
        Play p = new Play(h, id, e.position(), e.getId(), source, volume, pitch, true, -1, event, Map.of());
        long until = seconds > 0 ? level.getGameTime() + Math.round(seconds * 20) : 0;
        LOOPS.put(h, new Loop(level, e, null, p));
        BY_ENTITY.computeIfAbsent(e.getId(), k -> new ArrayList<>()).add(h);
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(e, p);
        if (until > 0) {
            com.gaodynasty.gdynworld.api.script.Gdyn.later(level, (int) Math.round(seconds * 20), () -> stop(level, h));
        }
        return h;
    }

    public static long loop(RigidBody body, String id, SoundSource source, float volume, float pitch, boolean event) {
        long h = next++;
        Loop l = new Loop(body.level(), null, body, new Play(h, id, body.position(), -1, source, volume, pitch, true, body.syncId(), event, Map.of()));
        LOOPS.put(h, l);
        l.tell(l.play);
        return h;
    }

    public static void tune(long handle, float volume, float pitch) {
        Loop l = LOOPS.get(handle);
        if (l == null) return;
        l.volume = Math.max(0, volume);
        l.pitch = pitch;
        tell(l);
    }

    public static void param(long handle, String name, float value) {
        Loop l = LOOPS.get(handle);
        if (l == null) return;
        l.params.put(name, value);
        tell(l);
    }

    /** 还在不在响。 */
    public static boolean on(long handle) {
        return LOOPS.containsKey(handle);
    }

    public static void stop(long handle) {
        Loop l = LOOPS.get(handle);
        if (l != null) stop(l.level, handle);
    }

    /** 压住、放开一条总线。 */
    public static void bus(ServerPlayer player, Bus b) {
        PacketDistributor.sendToPlayer(player, b);
    }

    /** 参数变了多少，按各自的大小算。 */
    private static float drift(Loop l) {
        float most = 0;
        for (var e : l.params.entrySet()) {
            float had = l.sentParams.getOrDefault(e.getKey(), Float.MAX_VALUE), v = e.getValue();
            if (had == v) continue;
            most = Math.max(most, had == Float.MAX_VALUE ? 1 : Math.abs(v - had) / Math.max(1e-3F, Math.max(Math.abs(v), Math.abs(had))));
        }
        return most;
    }

    /** 变得够多才发，最多两刻一次；一点点的零头过一秒补上。 */
    private static void tell(Loop l) {
        float dv = Math.abs(l.volume - l.sentVolume), dp = Math.abs(l.pitch - l.sentPitch), dq = drift(l);
        if (dv + dp + dq < 1e-4F) return;
        long now = l.level.getGameTime(), gap = now - l.sent;
        if (gap >= 0 && gap < (dv > 0.04F || dp > 0.02F || dq > 0.03F || l.volume == 0 ? 2 : 20)) return;
        l.sent = now;
        l.sentVolume = l.volume;
        l.sentPitch = l.pitch;
        l.sentParams.putAll(l.params);
        l.tell(new Tune(l.play.handle, l.volume, l.pitch, Map.copyOf(l.params)));
    }

    @SubscribeEvent
    static void onTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
        com.gaodynasty.gdynworld.api.script.Sounds.Emit.flush();
        if (LOOPS.isEmpty()) return;
        LOOPS.values().removeIf(l -> {
            if (l.body == null) return false;
            if (l.body.active()) {
                tell(l);
                return false;
            }
            l.tell(new Stop(l.play.handle));
            return true;
        });
    }

    /** 进服、换维度：那边刚体上正响着的都告诉他。 */
    private static void welcome(net.minecraft.world.entity.player.Player who) {
        if (!(who instanceof ServerPlayer p)) return;
        for (Loop l : LOOPS.values()) if (l.body != null && l.level == p.level()) PacketDistributor.sendToPlayer(p, l.now());
    }

    @SubscribeEvent
    static void onJoin(PlayerEvent.PlayerLoggedInEvent event) {
        welcome(event.getEntity());
    }

    @SubscribeEvent
    static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        welcome(event.getEntity());
    }

    @SubscribeEvent
    static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        welcome(event.getEntity());
    }

    @SubscribeEvent
    static void onStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        LOOPS.clear();
        BY_ENTITY.clear();
    }

    public static void stop(ServerLevel level, long handle) {
        Loop l = LOOPS.remove(handle);
        if (l == null) {
            return;
        }
        List<Long> list = l.entity == null ? null : BY_ENTITY.get(l.entity.getId());
        if (list != null) {
            list.remove(handle);
            if (list.isEmpty()) {
                BY_ENTITY.remove(l.entity.getId());
            }
        }
        l.tell(new Stop(handle));
    }

    @SubscribeEvent
    static void onTrack(PlayerEvent.StartTracking event) {
        List<Long> list = BY_ENTITY.get(event.getTarget().getId());
        if (list != null && event.getEntity() instanceof ServerPlayer player) {
            for (long h : list) {
                Loop l = LOOPS.get(h);
                if (l != null) {
                    PacketDistributor.sendToPlayer(player, l.now());
                }
            }
        }
    }

    @SubscribeEvent
    static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        List<Long> list = BY_ENTITY.remove(event.getEntity().getId());
        if (list != null) {
            for (long h : list) {
                LOOPS.remove(h);   // 客户端那边实体没了自己停
            }
        }
    }

    private static void write(RegistryFriendlyByteBuf b, Map<String, Float> params) {
        b.writeVarInt(params.size());
        params.forEach((k, v) -> {
            b.writeUtf(k, 64);
            b.writeFloat(v);
        });
    }

    private static Map<String, Float> read(RegistryFriendlyByteBuf b) {
        int n = b.readVarInt();
        if (n < 0 || n > 64) throw new io.netty.handler.codec.DecoderException("too many sound params");
        Map<String, Float> out = new HashMap<>();
        for (int i = 0; i < n; i++) out.put(b.readUtf(64), b.readFloat());
        return Map.copyOf(out);
    }

    /** 服务端 → 客户端：压住一条总线；{@code seconds} 小于 0 是放开这个 {@code key} 的。 */
    public record Bus(String key, String bus, float to, float high, float attack, float release, float seconds) implements CustomPacketPayload {
        public static final Type<Bus> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "sound_bus"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Bus> STREAM_CODEC = StreamCodec.of((b, p) -> {
            b.writeUtf(p.key, 128);
            b.writeUtf(p.bus, 32);
            b.writeFloat(p.to);
            b.writeFloat(p.high);
            b.writeFloat(p.attack);
            b.writeFloat(p.release);
            b.writeFloat(p.seconds);
        }, b -> new Bus(b.readUtf(128), b.readUtf(32), b.readFloat(), b.readFloat(), b.readFloat(), b.readFloat(), b.readFloat()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Bus p, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (p.seconds < 0) com.gaodynasty.gdynworld.internal.client.sound.Mixer.release(p.key);
                else com.gaodynasty.gdynworld.internal.client.sound.Mixer.hold(p.key, p.bus, p.to, p.high, p.attack, p.release, p.seconds);
            });
        }
    }

    /** 服务端 → 客户端：放一个（{@code handle} 非 0 = 循环，{@code entity} ≥ 0 = 跟着实体，{@code body} ≥ 0 = 跟着刚体）。 */
    public record Play(long handle, String id, Vec3 pos, int entity, SoundSource source, float volume, float pitch, boolean loop, int body, boolean event, Map<String, Float> params)
            implements CustomPacketPayload {
        public static final Type<Play> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "sound_play"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Play> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarLong(p.handle);
                    buf.writeUtf(p.id, 256);
                    buf.writeDouble(p.pos.x);
                    buf.writeDouble(p.pos.y);
                    buf.writeDouble(p.pos.z);
                    buf.writeVarInt(p.entity + 1);
                    buf.writeEnum(p.source);
                    buf.writeFloat(p.volume);
                    buf.writeFloat(p.pitch);
                    buf.writeBoolean(p.loop);
                    buf.writeVarInt(p.body + 1);
                    buf.writeBoolean(p.event);
                    write(buf, p.params);
                },
                buf -> new Play(buf.readVarLong(), buf.readUtf(256), new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                        buf.readVarInt() - 1, buf.readEnum(SoundSource.class), buf.readFloat(), buf.readFloat(), buf.readBoolean(), buf.readVarInt() - 1, buf.readBoolean(), read(buf)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Play p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.sound.ClientSounds.play(p));
        }
    }

    /** 服务端 → 客户端：循环的音量和音调变了。 */
    public record Tune(long handle, float volume, float pitch, Map<String, Float> params) implements CustomPacketPayload {
        public static final Type<Tune> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "sound_tune"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Tune> STREAM_CODEC = StreamCodec.of((buf, p) -> {
            buf.writeVarLong(p.handle);
            buf.writeFloat(p.volume);
            buf.writeFloat(p.pitch);
            write(buf, p.params);
        }, buf -> new Tune(buf.readVarLong(), buf.readFloat(), buf.readFloat(), read(buf)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Tune p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.sound.ClientSounds.tune(p));
        }
    }

    /** 服务端 → 客户端：停一个循环。 */
    public record Stop(long handle) implements CustomPacketPayload {
        public static final Type<Stop> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "sound_stop"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Stop> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> buf.writeVarLong(p.handle), buf -> new Stop(buf.readVarLong()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Stop p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.sound.ClientSounds.stop(p.handle()));
        }
    }
}

package com.gaodynasty.gdynworld.internal.sound;

import com.gaodynasty.gdynworld.GdynWorld;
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

    private record Loop(ServerLevel level, Entity entity, Play play, long until) {}

    private SoundNet() {}

    public static void play(ServerLevel level, Play p, Vec3 pos, float volume) {
        double range = 16.0 * Math.max(1.0F, volume);
        PacketDistributor.sendToPlayersNear(level, null, pos.x, pos.y, pos.z, range, p);
    }

    public static void to(ServerPlayer player, Play p) {
        PacketDistributor.sendToPlayer(player, p);
    }

    public static long loop(ServerLevel level, Entity e, String id, SoundSource source, float volume, float pitch, double seconds) {
        long h = next++;
        Play p = new Play(h, id, e.position(), e.getId(), source, volume, pitch, true, 0);
        long until = seconds > 0 ? level.getGameTime() + Math.round(seconds * 20) : 0;
        LOOPS.put(h, new Loop(level, e, p, until));
        BY_ENTITY.computeIfAbsent(e.getId(), k -> new ArrayList<>()).add(h);
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(e, p);
        if (until > 0) {
            com.gaodynasty.gdynworld.api.script.Gdyn.later(level, (int) Math.round(seconds * 20), () -> stop(level, h));
        }
        return h;
    }

    public static void stop(ServerLevel level, long handle) {
        Loop l = LOOPS.remove(handle);
        if (l == null) {
            return;
        }
        List<Long> list = BY_ENTITY.get(l.entity.getId());
        if (list != null) {
            list.remove(handle);
            if (list.isEmpty()) {
                BY_ENTITY.remove(l.entity.getId());
            }
        }
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(l.entity, new Stop(handle));
    }

    @SubscribeEvent
    static void onTrack(PlayerEvent.StartTracking event) {
        List<Long> list = BY_ENTITY.get(event.getTarget().getId());
        if (list != null && event.getEntity() instanceof ServerPlayer player) {
            for (long h : list) {
                Loop l = LOOPS.get(h);
                if (l != null) {
                    PacketDistributor.sendToPlayer(player, l.play);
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

    /** 服务端 → 客户端：放一个（{@code handle} 非 0 = 循环，{@code entity} ≥ 0 = 跟着实体）。 */
    public record Play(long handle, String id, Vec3 pos, int entity, SoundSource source, float volume, float pitch, boolean loop, int unused)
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
                },
                buf -> new Play(buf.readVarLong(), buf.readUtf(256), new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                        buf.readVarInt() - 1, buf.readEnum(SoundSource.class), buf.readFloat(), buf.readFloat(), buf.readBoolean(), 0));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Play p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.sound.ClientSounds.play(p));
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

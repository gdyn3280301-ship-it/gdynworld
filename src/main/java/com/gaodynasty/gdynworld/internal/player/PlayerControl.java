package com.gaodynasty.gdynworld.internal.player;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.api.script.Command;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 服务端 → 本人：行为树占着哪些部位、腿上有没有要走的路线。变了才发。客户端据此断掉键盘输入、按路线自动走
 * （{@code internal.client.player.PlayerControlClient}）。
 */
public final class PlayerControl {
    private static final class State {
        boolean legs, hands;
        List<Vec3> path = List.of();
        float speed = 1;
        boolean dirty;
    }

    private static final Map<UUID, State> STATES = new HashMap<>();

    private PlayerControl() {}

    private static State state(ServerPlayer p) {
        return STATES.computeIfAbsent(p.getUUID(), k -> new State());
    }

    /** 每刻由执行器调：现在占着的部位，变了才发。 */
    static void lock(ServerPlayer p, long held) {
        boolean legs = (held & BodyParts.LEGS.bit()) != 0, hands = (held & BodyParts.HANDS.bit()) != 0;
        State s = STATES.get(p.getUUID());
        if (s == null && !legs && !hands) {
            return;
        }
        s = state(p);
        if (s.legs != legs || s.hands != hands) {
            s.legs = legs;
            s.hands = hands;
            s.dirty = true;
        }
        if (!legs && !s.path.isEmpty()) {
            s.path = List.of();
            s.dirty = true;
        }
        if (s.dirty) {
            s.dirty = false;
            PacketDistributor.sendToPlayer(p, new Payload(s.legs, s.hands, s.path, s.speed));
            if (!s.legs && !s.hands) {
                STATES.remove(p.getUUID());
            }
        }
    }

    /** 设要走的路线（null / 空 = 停下），{@code speed} 1 是走、大于 1 是跑。到这一刻结束时发。 */
    public static void path(ServerPlayer p, @Nullable List<Vec3> path, float speed) {
        State s = state(p);
        List<Vec3> next = path == null ? List.of() : List.copyOf(path);
        if (!next.equals(s.path) || s.speed != speed) {
            s.path = next;
            s.speed = speed;
            s.dirty = true;
        }
    }

    static void reset(ServerPlayer p) {
        if (STATES.remove(p.getUUID()) != null) {
            PacketDistributor.sendToPlayer(p, new Payload(false, false, List.of(), 1));
        }
    }

    static void forget(UUID id) {
        STATES.remove(id);
    }

    public record Payload(boolean legs, boolean hands, List<Vec3> path, float speed) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "player_control"));
        public static final StreamCodec<ByteBuf, Payload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeBoolean(p.legs);
                    buf.writeBoolean(p.hands);
                    buf.writeFloat(p.speed);
                    int n = Math.min(512, p.path.size());
                    net.minecraft.network.VarInt.write(buf, n);
                    for (int i = 0; i < n; i++) {
                        Vec3 v = p.path.get(i);
                        buf.writeDouble(v.x);
                        buf.writeDouble(v.y);
                        buf.writeDouble(v.z);
                    }
                },
                buf -> {
                    boolean legs = buf.readBoolean(), hands = buf.readBoolean();
                    float speed = buf.readFloat();
                    int n = Math.min(512, net.minecraft.network.VarInt.read(buf));
                    List<Vec3> path = new ArrayList<>(n);
                    for (int i = 0; i < n; i++) {
                        path.add(new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()));
                    }
                    return new Payload(legs, hands, path, speed);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Payload p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.player.PlayerControlClient.receive(p));
        }
    }

    /** 客户端 → 服务端：按了「中止动作」键，撤掉玩家命令区里的分支。 */
    public record CancelPayload() implements CustomPacketPayload {
        public static final Type<CancelPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "player_cancel"));
        public static final StreamCodec<ByteBuf, CancelPayload> STREAM_CODEC = StreamCodec.unit(new CancelPayload());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(CancelPayload p, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer sp) {
                    var e = PlayerExec.ifAny(sp);
                    if (e != null) {
                        e.stop(Command.player(sp.getUUID(), Command.Enqueue.REPLACE, java.util.Set.of(), 0));
                    }
                }
            });
        }
    }
}

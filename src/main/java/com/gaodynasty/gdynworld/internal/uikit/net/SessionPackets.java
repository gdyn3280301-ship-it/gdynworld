package com.gaodynasty.gdynworld.internal.uikit.net;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.ui.UiSession.Reason;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 界面会话的四种包。客户端那边的类只在处理时才碰，专用服务器不会加载。 */
public final class SessionPackets {
    private SessionPackets() {}

    public static void register(PayloadRegistrar r) {
        r.playToClient(Open.TYPE, Open.CODEC, (p, c) -> com.gaodynasty.gdynworld.internal.client.uikit.ClientSessions.open(p));
        r.playToClient(Delta.TYPE, Delta.CODEC, (p, c) -> com.gaodynasty.gdynworld.internal.client.uikit.ClientSessions.delta(p));
        r.playToServer(Action.TYPE, Action.CODEC, (p, c) -> UiSessions.action((ServerPlayer) c.player(), p));
        r.playBidirectional(Close.TYPE, Close.CODEC, SessionPackets::closed);
    }

    private static void closed(Close p, IPayloadContext c) {
        if (c.player() instanceof ServerPlayer who) UiSessions.closed(who, p);
        else com.gaodynasty.gdynworld.internal.client.uikit.ClientSessions.closed(p);
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String name) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "ui_session_" + name));
    }

    public record Open(int id, String view, Map<String, Object> fields) implements CustomPacketPayload {
        public static final Type<Open> TYPE = SessionPackets.type("open");
        public static final StreamCodec<FriendlyByteBuf, Open> CODEC = StreamCodec.of((b, p) -> {
            b.writeVarInt(p.id);
            SessionValues.text(b, p.view);
            SessionValues.write(b, p.fields);
        }, b -> new Open(b.readVarInt(), SessionValues.text(b, SessionValues.VIEW_BYTES), SessionValues.fields(b)));

        @Override public Type<Open> type() { return TYPE; }
    }

    /** {@code ack}：客户端发来的动作处理到第几号。 */
    public record Delta(int id, int ack, Map<String, Object> fields) implements CustomPacketPayload {
        public static final Type<Delta> TYPE = SessionPackets.type("delta");
        public static final StreamCodec<FriendlyByteBuf, Delta> CODEC = StreamCodec.of((b, p) -> {
            b.writeVarInt(p.id);
            b.writeVarInt(p.ack);
            SessionValues.write(b, p.fields);
        }, b -> new Delta(b.readVarInt(), b.readVarInt(), SessionValues.fields(b)));

        @Override public Type<Delta> type() { return TYPE; }
    }

    public record Action(int id, int seq, String name, List<Object> args) implements CustomPacketPayload {
        public static final Type<Action> TYPE = SessionPackets.type("action");
        public static final StreamCodec<FriendlyByteBuf, Action> CODEC = StreamCodec.of((b, p) -> {
            b.writeVarInt(p.id);
            b.writeVarInt(p.seq);
            SessionValues.text(b, p.name);
            b.writeVarInt(p.args.size());
            p.args.forEach(a -> SessionValues.write(b, a));
        }, b -> {
            SessionValues.limit(b, SessionValues.ACTION_BYTES);
            int id = b.readVarInt(), seq = b.readVarInt();
            String name = SessionValues.text(b, SessionValues.NAME_BYTES);
            int n = SessionValues.count(b, SessionValues.ARGS);
            List<Object> args = new ArrayList<>(n);
            for (int i = 0; i < n; i++) args.add(SessionValues.read(b));
            return new Action(id, seq, name, args);
        });

        @Override public Type<Action> type() { return TYPE; }
    }

    public record Close(int id, Reason reason) implements CustomPacketPayload {
        public static final Type<Close> TYPE = SessionPackets.type("close");
        public static final StreamCodec<FriendlyByteBuf, Close> CODEC = StreamCodec.of((b, p) -> {
            b.writeVarInt(p.id);
            b.writeByte(p.reason.ordinal());
        }, b -> {
            int id = b.readVarInt(), r = b.readByte();
            if (r < 0 || r >= Reason.values().length) throw new DecoderException("Unknown close reason " + r);
            return new Close(id, Reason.values()[r]);
        });

        @Override public Type<Close> type() { return TYPE; }
    }
}

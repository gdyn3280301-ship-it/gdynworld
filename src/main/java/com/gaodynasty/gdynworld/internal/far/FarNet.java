package com.gaodynasty.gdynworld.internal.far;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 客户端按块要远景，服务端一块一块回；{@code mask} 是 4×4 个区块里要哪几个。 */
public final class FarNet {
    private FarNet() {}

    public static final int WANTED = 0, CHANGED = 1, REFUSED = 2;

    public record Ask(ResourceLocation dimension, int level, int x, int z, int mask) implements CustomPacketPayload {
        public static final Type<Ask> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "far_ask"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Ask> CODEC = StreamCodec.of((b, p) -> {
            b.writeResourceLocation(p.dimension);
            b.writeByte(p.level);
            b.writeVarInt(p.x);
            b.writeVarInt(p.z);
            b.writeShort(p.mask);
        }, b -> new Ask(b.readResourceLocation(), b.readByte(), b.readVarInt(), b.readVarInt(), b.readUnsignedShort()));

        @Override public Type<Ask> type() { return TYPE; }

        public static void handle(Ask p, IPayloadContext c) {
            if (c.player() instanceof ServerPlayer player) FarServer.ask(player, p);
        }
    }

    public record Reply(ResourceLocation dimension, int level, int x, int z, int kind, byte[] data) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "far_reply"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Reply> CODEC = StreamCodec.of((b, p) -> {
            b.writeResourceLocation(p.dimension);
            b.writeByte(p.level);
            b.writeVarInt(p.x);
            b.writeVarInt(p.z);
            b.writeByte(p.kind);
            b.writeByteArray(p.data);
        }, b -> new Reply(b.readResourceLocation(), b.readByte(), b.readVarInt(), b.readVarInt(), b.readByte(), b.readByteArray(1 << 20)));

        @Override public Type<Reply> type() { return TYPE; }

        public static void handle(Reply p, IPayloadContext c) {
            com.gaodynasty.gdynworld.internal.client.far.FarTerrain.reply(p);
        }
    }
}

package com.gaodynasty.gdynworld.internal.physics.heat;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 哪些格子多热（高八位，六度一档）、烧焦几成（低四位）。0 是凉了。 */
public record HeatPayload(long[] at, short[] much) implements CustomPacketPayload {
    public static final Type<HeatPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "block_heat"));
    public static final StreamCodec<RegistryFriendlyByteBuf, HeatPayload> CODEC = StreamCodec.of((b, p) -> {
        b.writeLongArray(p.at);
        for (short v : p.much) b.writeShort(v);
    }, b -> {
        long[] at = b.readLongArray();
        short[] much = new short[at.length];
        for (int i = 0; i < much.length; i++) much[i] = b.readShort();
        return new HeatPayload(at, much);
    });

    public static void handle(HeatPayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.physics.ClientHeat.receive(p));
    }

    @Override public Type<HeatPayload> type() {
        return TYPE;
    }
}

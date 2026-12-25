package com.gaodynasty.gdynworld.internal.physics.damage;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 哪些格子坏了几成（0～200，0 是好了）。船上的是隐藏世界的坐标，和原版挖方块的包一样。 */
public record WearPayload(long[] at, byte[] much) implements CustomPacketPayload {
    public static final Type<WearPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "block_wear"));
    public static final StreamCodec<RegistryFriendlyByteBuf, WearPayload> CODEC = StreamCodec.of((b, p) -> {
        b.writeLongArray(p.at);
        b.writeByteArray(p.much);
    }, b -> new WearPayload(b.readLongArray(), b.readByteArray()));

    public static WearPayload of(Wear w, long[] cells, BlockPos base) {
        long[] at = new long[cells.length];
        byte[] much = new byte[cells.length];
        for (int i = 0; i < at.length; i++) {
            at[i] = base.offset(BlockPos.of(cells[i])).asLong();
            much[i] = (byte) (int) Math.ceil(w.get(cells[i]) * 200);
        }
        return new WearPayload(at, much);
    }

    public static void handle(WearPayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.physics.ClientWear.receive(p));
    }

    @Override public Type<WearPayload> type() {
        return TYPE;
    }
}

package com.gaodynasty.gdynworld.internal.network;

import com.gaodynasty.gdynworld.GdynWorld;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 服务端 → 客户端：每秒发一次服务端一刻用多久（最近 20 刻的平均和最慢的一刻，毫秒）和压力在哪一档，见 {@link com.gaodynasty.gdynworld.api.script.ServerLoad}。
 * 控制界面左上角挨着 FPS 显示。
 */
public record TickTimePayload(float averageMs, float worstMs, byte level) implements CustomPacketPayload {
    public static final Type<TickTimePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "tick_time"));
    public static final StreamCodec<ByteBuf, TickTimePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.FLOAT, TickTimePayload::averageMs, ByteBufCodecs.FLOAT, TickTimePayload::worstMs, ByteBufCodecs.BYTE, TickTimePayload::level, TickTimePayload::new);

    /** 客户端收到的最新值（没收到过是负数）。 */
    public static volatile float clientAverage = -1, clientWorst = -1;

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(TickTimePayload p, IPayloadContext context) {
        clientAverage = p.averageMs;
        clientWorst = p.worstMs;
        com.gaodynasty.gdynworld.internal.concurrent.LoadMeter.received(p);
    }
}

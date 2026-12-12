package com.gaodynasty.gdynworld.internal.network;

import com.gaodynasty.gdynworld.GdynWorld;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 服务端 → 客户端：每秒发一次服务端一刻用多久（原版统计的最近 100 刻平均，和最近 20 刻里最慢的一刻，毫秒）。
 * 控制界面左上角挨着 FPS 显示。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public record TickTimePayload(float averageMs, float worstMs) implements CustomPacketPayload {
    public static final Type<TickTimePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "tick_time"));
    public static final StreamCodec<ByteBuf, TickTimePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.FLOAT, TickTimePayload::averageMs, ByteBufCodecs.FLOAT, TickTimePayload::worstMs, TickTimePayload::new);

    /** 客户端收到的最新值（没收到过是负数）。 */
    public static volatile float clientAverage = -1, clientWorst = -1;

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(TickTimePayload p, IPayloadContext context) {
        clientAverage = p.averageMs;
        clientWorst = p.worstMs;
    }

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        var server = event.getServer();
        int tick = server.getTickCount();
        if (tick % 20 != 0 || server.getPlayerCount() == 0) {
            return;
        }
        long[] times = server.getTickTimesNanos();
        long worst = 0;
        for (int i = 0; i < 20 && i < times.length; i++) {
            worst = Math.max(worst, times[Math.floorMod(tick - 1 - i, times.length)]);
        }
        PacketDistributor.sendToAllPlayers(new TickTimePayload(server.getAverageTickTimeNanos() / 1e6F, worst / 1e6F));
    }
}

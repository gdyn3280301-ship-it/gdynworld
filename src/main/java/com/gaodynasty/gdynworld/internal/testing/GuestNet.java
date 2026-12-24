package com.gaodynasty.gdynworld.internal.testing;

import com.gaodynasty.gdynworld.GdynWorld;
import com.google.gson.Gson;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** 测试服和远程测试客户端之间的话，走游戏自己的连接，和真的包排在一条队里。只有测试进程才登记。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class GuestNet {
    public static final Gson JSON = new Gson();

    /** 看着、点着的地方：{@code body} 是 -1 就是世界坐标，不然是那个刚体自己的坐标。 */
    public record Aim(int body, double x, double y, double z) {}

    /** 吩咐客户端做的一件事，没写的是 null。 */
    public record Order(@Nullable List<String> keys, @Nullable Aim look, @Nullable Integer button, int ticks,
                        @Nullable Integer lag, int jitter, @Nullable String shot) {}

    /**
     * 客户端每刻报一次：它自己算出来的位置、画面上每个刚体和别的玩家在哪、被服务端拉回了几次。
    
     */
    public record Seen(int clock, double[] self, double[] speed, boolean ground, boolean ready, int corrected, String vehicle,
                       Map<Integer, double[]> bodies, Map<String, double[]> players, Map<String, Float> strides, String clicked, int fps, int shots, @Nullable String screen) {}

    public record Ask(String text) implements CustomPacketPayload {
        public static final Type<Ask> TYPE = new Type<>(ResourceLocation.parse("gdynworld:test_ask"));
        static final StreamCodec<ByteBuf, Ask> CODEC = ByteBufCodecs.stringUtf8(1 << 18).map(Ask::new, Ask::text);

        @Override public Type<Ask> type() {
            return TYPE;
        }
    }

    public record Tell(String text) implements CustomPacketPayload {
        public static final Type<Tell> TYPE = new Type<>(ResourceLocation.parse("gdynworld:test_tell"));
        static final StreamCodec<ByteBuf, Tell> CODEC = ByteBufCodecs.stringUtf8(1 << 18).map(Tell::new, Tell::text);

        @Override public Type<Tell> type() {
            return TYPE;
        }
    }

    /** 客户端那边登记的。 */
    public static Consumer<Order> orders = o -> {};

    private GuestNet() {}

    @SubscribeEvent
    static void register(RegisterPayloadHandlersEvent event) {
        if (!TestMode.ON && TestMode.GUEST == null) return;
        event.registrar("test").optional()
                .playToClient(Ask.TYPE, Ask.CODEC, (p, c) -> c.enqueueWork(() -> orders.accept(JSON.fromJson(p.text, Order.class))))
                .playToServer(Tell.TYPE, Tell.CODEC, (p, c) -> c.enqueueWork(() -> Guests.told(c.player(), JSON.fromJson(p.text, Seen.class))));
    }
}

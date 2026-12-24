package com.gaodynasty.gdynworld.internal.physics;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyEvents;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 玩家 → 服务端：这一刻正顶着刚体往哪边走。只在顶着的时候发，力气多大由服务端按体重算。 */
public record ShovePayload(byte angle) implements CustomPacketPayload {
    public static final Type<ShovePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "shove"));
    public static final StreamCodec<ByteBuf, ShovePayload> CODEC = ByteBufCodecs.BYTE.map(ShovePayload::new, ShovePayload::angle);

    @Override public Type<ShovePayload> type() {
        return TYPE;
    }

    public static void send(double x, double z) {
        PacketDistributor.sendToServer(new ShovePayload((byte) Math.round(Math.atan2(z, x) / Math.PI * 128)));
    }

    private static final java.util.Map<net.minecraft.world.entity.player.Player, Integer> LAST = new java.util.WeakHashMap<>();

    public static void handle(ShovePayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            var player = ctx.player();
            // 网络挤成一团时一刻可能来好几个，也只推一下
            Integer was = LAST.put(player, player.tickCount);
            if (was != null && was == player.tickCount) return;
            double a = p.angle * Math.PI / 128;
            BodyEvents.shove(player, new Vec3(Math.cos(a), 0, Math.sin(a)));
        });
    }
}

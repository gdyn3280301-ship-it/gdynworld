package com.gaodynasty.gdynworld.internal.physics.air;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** 玩家身边的风，隔 {@link #STEP} 格取一个点，客户端画气流、吹粒子用。没有风的时候什么都不发。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public record WindPayload(BlockPos origin, float[] wind) implements CustomPacketPayload {
    public static final int WIDE = 5, HIGH = 3, STEP = 12;
    public static final Type<WindPayload> TYPE = new Type<>(ResourceLocation.parse("gdynworld:wind"));
    public static final StreamCodec<RegistryFriendlyByteBuf, WindPayload> CODEC = StreamCodec.of((b, p) -> {
        b.writeBlockPos(p.origin);
        b.writeBoolean(p.wind.length > 0);
        for (float f : p.wind) b.writeFloat(f);
    }, b -> {
        var at = b.readBlockPos();
        float[] w = new float[b.readBoolean() ? WIDE * WIDE * HIGH * 3 : 0];
        for (int i = 0; i < w.length; i++) w[i] = b.readFloat();
        return new WindPayload(at, w);
    });

    private static final Set<ServerPlayer> WINDY = Collections.newSetFromMap(new WeakHashMap<>());

    @Override public Type<WindPayload> type() {
        return TYPE;
    }

    @SubscribeEvent
    static void tick(LevelTickEvent.Post e) {
        if (!(e.getLevel() instanceof ServerLevel level) || level.getGameTime() % 10 != 0) return;
        boolean any = Aero.windy(level);
        if (!any && WINDY.isEmpty()) return;
        for (ServerPlayer p : level.players()) {
            var at = p.blockPosition().offset(-STEP * (WIDE / 2), -STEP * (HIGH / 2), -STEP * (WIDE / 2));
            float[] w = new float[any ? WIDE * WIDE * HIGH * 3 : 0];
            boolean blows = false;
            for (int i = 0; i < w.length / 3; i++) {
                Vec3 v = Aero.wind(level, new Vec3(at.getX() + i % WIDE * STEP, at.getY() + i / (WIDE * WIDE) * STEP, at.getZ() + i / WIDE % WIDE * STEP));
                blows |= v.lengthSqr() > 0.01;
                w[i * 3] = (float) v.x;
                w[i * 3 + 1] = (float) v.y;
                w[i * 3 + 2] = (float) v.z;
            }
            if (!blows && !WINDY.remove(p)) continue;
            if (blows) WINDY.add(p);
            PacketDistributor.sendToPlayer(p, new WindPayload(at, blows ? w : new float[0]));
        }
    }

    public static void handle(WindPayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.physics.ClientFlow.wind(p));
    }
}

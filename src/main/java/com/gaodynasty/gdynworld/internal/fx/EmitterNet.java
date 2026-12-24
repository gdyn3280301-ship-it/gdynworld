package com.gaodynasty.gdynworld.internal.fx;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/** 发射层的网络包。每个只发一次，带种子和开始的时刻，之后各台电脑自己算，画出来一样。一直喷的那些，后来走近的人补发。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class EmitterNet {
    private EmitterNet() {}

    private static final double NEAR = 96, LEFT = 144;
    private static final AtomicLong NEXT = new AtomicLong(1);

    private record Loop(Play play, ServerLevel level, @Nullable Entity entity, Set<UUID> seen) {
        Vec3 where() { return entity != null ? entity.position() : play.pos; }
    }

    private static final List<Loop> LOOPS = new ArrayList<>();

    /**
     * @param seconds 喷几秒，小于 0 一直喷
     * @param entity 跟着的实体，-1 是不跟；{@code y} 是比它脚下高多少
     * @param end 线的另一头（{@code endEntity} 不是 -1 时跟着那个实体）
     */
    public static long play(ServerLevel level, EmitterSpec spec, double seconds, Vec3 pos, Vector3f direction, @Nullable Entity entity, float y, Vec3 end, @Nullable Entity endEntity) {
        long handle = NEXT.getAndIncrement();
        var play = new Play(handle, spec, level.random.nextLong(), level.getGameTime(), (float) seconds, pos, direction, entity == null ? -1 : entity.getId(), y, end, endEntity == null ? -1 : endEntity.getId());
        var loop = new Loop(play, level, entity, new HashSet<>());
        tell(loop);
        LOOPS.add(loop);
        return handle;
    }

    public static void stop(long handle) {
        LOOPS.removeIf(l -> {
            if (l.play.handle != handle) return false;
            for (ServerPlayer p : l.level.players()) if (l.seen.contains(p.getUUID())) PacketDistributor.sendToPlayer(p, new Stop(handle));
            return true;
        });
    }

    private static void tell(Loop l) {
        Vec3 at = l.where();
        for (ServerPlayer p : l.level.players()) {
            double d = p.position().distanceToSqr(at);
            if (d < NEAR * NEAR && l.seen.add(p.getUUID())) PacketDistributor.sendToPlayer(p, l.play);
            else if (d > LEFT * LEFT) l.seen.remove(p.getUUID());
        }
    }

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        if (LOOPS.isEmpty() || event.getServer().getTickCount() % 20 != 3) return;
        LOOPS.removeIf(l -> l.entity != null && l.entity.isRemoved() || l.play.seconds >= 0 && l.level.getGameTime() - l.play.start > l.play.seconds * 20);
        for (Loop l : LOOPS) {
            l.seen.removeIf(id -> l.level.getPlayerByUUID(id) == null);   // 换过维度、重新进来的要再发
            tell(l);
        }
    }

    @SubscribeEvent
    static void onStopped(ServerStoppedEvent event) { LOOPS.clear(); }

    public static void register(PayloadRegistrar r) {
        r.playToClient(Play.TYPE, Play.CODEC, (p, c) -> c.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.fx.emitter.EmitterFx.play(p)));
        r.playToClient(Stop.TYPE, Stop.CODEC, (p, c) -> c.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.fx.emitter.EmitterFx.stop(p.handle)));
    }

    public record Play(long handle, EmitterSpec spec, long seed, long start, float seconds, Vec3 pos, Vector3f direction, int entity, float y, Vec3 end, int endEntity) implements CustomPacketPayload {
        public static final Type<Play> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "emitter_play"));
        static final StreamCodec<RegistryFriendlyByteBuf, Play> CODEC = StreamCodec.of((b, p) -> {
            b.writeVarLong(p.handle);
            p.spec.write(b);
            b.writeLong(p.seed);
            b.writeVarLong(p.start);
            b.writeFloat(p.seconds);
            b.writeVec3(p.pos);
            b.writeVector3f(p.direction);
            b.writeInt(p.entity);
            b.writeFloat(p.y);
            b.writeVec3(p.end);
            b.writeInt(p.endEntity);
        }, b -> new Play(b.readVarLong(), EmitterSpec.read(b), b.readLong(), b.readVarLong(), b.readFloat(), b.readVec3(), b.readVector3f(), b.readInt(), b.readFloat(), b.readVec3(), b.readInt()));

        @Override
        public Type<Play> type() { return TYPE; }
    }

    public record Stop(long handle) implements CustomPacketPayload {
        public static final Type<Stop> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "emitter_stop"));
        static final StreamCodec<RegistryFriendlyByteBuf, Stop> CODEC = StreamCodec.of((b, p) -> b.writeVarLong(p.handle), b -> new Stop(b.readVarLong()));

        @Override
        public Type<Stop> type() { return TYPE; }
    }
}

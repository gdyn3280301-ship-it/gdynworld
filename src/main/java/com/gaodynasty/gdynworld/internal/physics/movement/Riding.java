package com.gaodynasty.gdynworld.internal.physics.movement;

import com.gaodynasty.gdynworld.GdynWorld;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * 站在刚体上的，位置都按「哪个刚体、它身上哪一点」传，两边各自按自己看到的刚体换算成世界坐标。
 * 客户端看到的刚体总比服务端晚几刻，只传世界坐标的话，开着的船上服务端会以为人落在后面，别人看他也在往后漂。
 *
 * <p>玩家自己的客户端说了算（{@link Mine}），服务端每刻带着他走，收到的位置包换算过再交给原版。
 * 生物和别的玩家由服务端告诉看得见的人（{@link Theirs}）。</p>
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class Riding {
    /** 离开刚体边缘多远就不算在它上面了：跳得再高也够。 */
    private static final double LEAVE = 16;

    private Riding() {}

    /** 服务端记着的一个玩家。 */
    static final class Aboard {
        final Platform platform;
        Vec3 local;

        Aboard(Platform platform, Vec3 local) {
            this.platform = platform;
            this.local = local;
        }
    }

    private record Told(int body, Vec3 local) {}

    /** 客户端 → 服务端：我踩着（或者刚从上面跳起来）哪个刚体，站在它身上哪一点。{@code body} 是 -1 就是下来了。 */
    public record Mine(int body, float x, float y, float z) implements CustomPacketPayload {
        public static final Type<Mine> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "riding"));
        public static final StreamCodec<ByteBuf, Mine> CODEC = StreamCodec.of((b, m) -> {
            net.minecraft.network.VarInt.write(b, m.body + 1);
            if (m.body >= 0) b.writeFloat(m.x).writeFloat(m.y).writeFloat(m.z);
        }, b -> {
            int id = net.minecraft.network.VarInt.read(b) - 1;
            return id < 0 ? new Mine(-1, 0, 0, 0) : new Mine(id, b.readFloat(), b.readFloat(), b.readFloat());
        });

        @Override public Type<Mine> type() {
            return TYPE;
        }

        public static void handle(Mine m, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer p) told(p, m);
            });
        }
    }

    /** 服务端 → 看得见它的客户端。{@code body} 是 -1 就是下来了。 */
    public record Theirs(int entity, int body, float x, float y, float z) implements CustomPacketPayload {
        public static final Type<Theirs> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "riders"));
        public static final StreamCodec<ByteBuf, Theirs> CODEC = StreamCodec.of((b, m) -> {
            net.minecraft.network.VarInt.write(b, m.entity);
            net.minecraft.network.VarInt.write(b, m.body + 1);
            if (m.body >= 0) b.writeFloat(m.x).writeFloat(m.y).writeFloat(m.z);
        }, b -> {
            int e = net.minecraft.network.VarInt.read(b), id = net.minecraft.network.VarInt.read(b) - 1;
            return id < 0 ? new Theirs(e, -1, 0, 0, 0) : new Theirs(e, id, b.readFloat(), b.readFloat(), b.readFloat());
        });

        @Override public Type<Theirs> type() {
            return TYPE;
        }

        public static void handle(Theirs m, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.physics.ClientRiders.told(m));
        }
    }

    /** 脚下是哪个刚体，按这一端现在的位置看；没踩着是 -1。 */
    public static int under(Entity e) {
        var world = Platforms.WORLDS.get(e.level());
        Platform p = world == null ? null : Movement.underfoot(world, e);
        return p == null ? -1 : p.net;
    }

    public static boolean any(net.minecraft.world.level.Level level) {
        var world = Platforms.WORLDS.get(level);
        return world != null && !world.bodies.isEmpty();
    }

    // ---- 服务端 ----

    private static void told(ServerPlayer p, Mine m) {
        var world = Platforms.WORLDS.get(p.level());
        if (world == null) return;
        var was = world.aboard.get(p);
        if (m.body < 0) {
            if (was != null) leave(world, p);
            return;
        }
        // 刚被传送走，路上的包还是老地方的
        if (p.isPassenger() || p.isSpectator() || ((CarryHistory.Listener) p.connection).gdynworld$waiting()) return;
        var platform = world.bodies.get(m.body);
        var local = new Vec3(m.x, m.y, m.z);
        if (platform == null || !(local.length() < platform.radius + LEAVE + 4)) return;
        if (was != null && was.platform == platform) {
            was.local = local;
            return;
        }
        if (platform.pose.world(local).distanceToSqr(p.position()) > 40 * 40 || buried(p, platform.pose.world(local))) return;
        world.aboard.put(p, new Aboard(platform, local));
        settle(p, platform.pose.world(local));
    }

    private static void leave(Platforms world, ServerPlayer p) {
        world.aboard.remove(p);
        world.landed.add(p);
    }

    /** 换算过去陷在真方块里：两端的姿态对不上了，这时候只信玩家自己报的位置。 */
    private static boolean buried(ServerPlayer p, Vec3 to) {
        var box = p.getBoundingBox().move(to.subtract(p.position())).deflate(0.15);
        return !p.level().noBlockCollision(p, box) && p.level().noBlockCollision(p, p.getBoundingBox().deflate(0.15));
    }

    /** 换了参照的那一下：直接放过去，不当成走过去的，不然会蹭着路上的东西、被原版当成穿墙拉回来。 */
    private static void settle(ServerPlayer p, Vec3 to) {
        Vec3 by = to.subtract(p.position());
        if (by.lengthSqr() < 1e-12) return;
        p.setPos(to);
        ((CarryHistory.Listener) p.connection).gdynworld$shiftBaseline(by);
    }

    /** 刚体这一刻都挪好了：上面的玩家跟过去。 */
    public static void carry(ServerLevel level) {
        var world = Platforms.WORLDS.get(level);
        if (world == null) return;
        if (!world.aboard.isEmpty()) for (var it = world.aboard.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            ServerPlayer p = e.getKey();
            var a = e.getValue();
            if (p.level() != level || p.isRemoved() || a.platform.closed || p.isPassenger() || p.isSpectator() || ((CarryHistory.Listener) p.connection).gdynworld$waiting()) {
                it.remove();
                continue;
            }
            Vec3 to = a.platform.pose.world(a.local);
            if (buried(p, to)) {
                it.remove();
                world.landed.add(p);
                continue;
            }
            settle(p, to);
        }
        tell(world, level);
    }

    /** 原版处理位置包之前：换算到刚体现在的位置。没踩着刚体的返回 null。 */
    static @Nullable Vec3 place(ServerPlayer p, ServerboundMovePlayerPacket packet) {
        var world = Platforms.WORLDS.get(p.level());
        if (world == null || !packet.hasPosition()) return null;
        var a = world.aboard.get(p);
        if (a != null && !p.isPassenger()) {
            Vec3 to = a.platform.pose.world(a.local);
            if (!buried(p, to)) return to;
            leave(world, p);
        }
        if (world.landed.remove(p)) {
            Vec3 to = new Vec3(packet.getX(0), packet.getY(0), packet.getZ(0));
            if (to.distanceToSqr(p.position()) < 40 * 40) settle(p, to);
        }
        return null;
    }

    private static void tell(Platforms world, ServerLevel level) {
        if (world.rides.isEmpty() && world.aboard.isEmpty() && world.told.isEmpty()) return;
        long now = level.getGameTime();
        for (var e : world.rides.entrySet()) {
            var r = e.getValue();
            Entity who = e.getKey();
            if (r.platform == null || r.platform.closed || r.platform.net < 0 || who.isRemoved() || !r.air && now - r.tick > 1) continue;
            tell(world, who, r.platform, r.platform.pose.local(who.position()));
        }
        for (var e : world.aboard.entrySet()) tell(world, e.getKey(), e.getValue().platform, e.getValue().local);
        for (var it = world.told.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            Entity who = e.getKey();
            boolean on = false;
            if (!who.isRemoved() && who.level() == level) {
                var a = who instanceof ServerPlayer p ? world.aboard.get(p) : null;
                var r = world.rides.get(who);
                on = a != null || r != null && r.platform != null && !r.platform.closed && r.platform.net >= 0;
            }
            if (on) continue;
            it.remove();
            if (!who.isRemoved()) PacketDistributor.sendToPlayersTrackingEntity(who, new Theirs(who.getId(), -1, 0, 0, 0));
        }
    }

    private static void tell(Platforms world, Entity who, Platform on, Vec3 local) {
        var was = world.told.get(who);
        // 站着不动的不发，慢慢挪的攒到一厘米
        if (was != null && was instanceof Told t && t.body == on.net && t.local.distanceToSqr(local) < 1e-4) return;
        world.told.put(who, new Told(on.net, local));
        PacketDistributor.sendToPlayersTrackingEntity(who, new Theirs(who.getId(), on.net, (float) local.x, (float) local.y, (float) local.z));
    }

    @SubscribeEvent
    static void seen(PlayerEvent.StartTracking event) {
        var world = Platforms.WORLDS.get(event.getTarget().level());
        if (world != null && event.getEntity() instanceof ServerPlayer p && world.told.get(event.getTarget()) instanceof Told t)
            PacketDistributor.sendToPlayer(p, new Theirs(event.getTarget().getId(), t.body, (float) t.local.x, (float) t.local.y, (float) t.local.z));
    }

    // ---- 客户端 ----

    /** 本地玩家踩着哪个刚体，跳在空中的还算原来那个。 */
    public static final class Local {
        private @Nullable Platform on;
        private int sent = -1, quiet;
        private Vec3 last = Vec3.ZERO;
        private com.gaodynasty.gdynworld.api.physics.Colliders.Pose was;

        /** 两端的姿态差两三刻，按它转得多快估会差多远。翻着跟头的小东西换算过去可能在地底下。 */
        private boolean tumbling(Player p) {
            var now = on.pose;
            double turn = was == null ? 0 : 2 * Math.acos(Math.min(1, Math.abs(was.rotation().dot(now.rotation()))));
            was = now;
            return turn * 3 * p.position().distanceTo(now.position()) > (p.onGround() ? 0.6 : 0.25);
        }

        /** 踩着的那个的编号，没踩着是 -1。 */
        public int body() {
            return on == null ? -1 : sent;
        }

        /** 走完这一步、原版发位置之前。返回要先发的，不用发是 null。 */
        public @Nullable Mine step(Player p) {
            var world = Platforms.WORLDS.get(p.level());
            Platform next = world == null || p.isSpectator() || p.isPassenger() || p.getAbilities().flying || p.isInWater() || p.isFallFlying() ? null : on;
            if (next != null && (next.closed || !next.bounds.inflate(LEAVE).contains(p.position()))) next = null;
            if (world != null && p.onGround() && !p.isPassenger()) next = Movement.underfoot(world, p);
            if (on != next) was = null;
            on = next;
            if (on != null && tumbling(p)) on = null;
            if (on == null) {
                if (sent < 0) return null;
                sent = -1;
                return p.isPassenger() ? null : new Mine(-1, 0, 0, 0);
            }
            Vec3 local = on.pose.local(p.position());
            if (sent == on.net && local.distanceToSqr(last) < 1e-8 && ++quiet < 20) return null;
            sent = on.net;
            last = local;
            quiet = 0;
            return new Mine(sent, (float) local.x, (float) local.y, (float) local.z);
        }
    }
}

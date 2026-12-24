package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.physics.movement.Riding;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 站在刚体上的生物和别的玩家：按画面上的刚体摆，和甲板严丝合缝。
 * 他们自己那一刻里 {@code xo} 是「没被带着走时的上一处」，腿走几步、身体朝哪转都由原版按自己走的那点路算，算完再换回真的。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ClientRiders {
    private static final class Rider {
        int body;
        Vec3 target, now, last;
        int steps;
        /** 真的上一处，这一刻末尾放回 xo；和这一刻该在的地方。 */
        Vec3 from, at;
    }

    private static final Int2ObjectOpenHashMap<Rider> RIDERS = new Int2ObjectOpenHashMap<>();
    private static ClientLevel level;
    private static Riding.Local local = new Riding.Local();

    private ClientRiders() {}

    private static void use(ClientLevel next) {
        if (level == next) return;
        level = next;
        RIDERS.clear();
        local = new Riding.Local();
    }

    public static void told(Riding.Theirs m) {
        use(Minecraft.getInstance().level);
        if (m.body() < 0) {
            RIDERS.remove(m.entity());
            return;
        }
        Vec3 at = new Vec3(m.x(), m.y(), m.z());
        Rider r = RIDERS.get(m.entity());
        if (r == null || r.body != m.body()) {
            var old = r;
            RIDERS.put(m.entity(), r = new Rider());
            r.body = m.body();
            // 上来的那一下从画面上现在的位置滑过去
            var e = level == null ? null : level.getEntity(m.entity());
            var pose = ClientBodies.shown(m.body(), 1);
            r.now = e == null || pose == null || e.tickCount < 2 && old == null || e.position().distanceToSqr(pose.world(at)) > 64 ? at : pose.local(e.position());
            r.last = r.now;
        }
        r.target = at;
        r.steps = 3;
    }

    /** 服务端说它踩着哪个刚体，没有是 -1。 */
    public static int riding(net.minecraft.world.entity.Entity e) {
        Rider r = RIDERS.isEmpty() || e.level() != level ? null : RIDERS.get(e.getId());
        return r == null ? -1 : r.body;
    }

    /** 自己踩着或者坐着哪个刚体，没有是 -1。 */
    public static int on(LocalPlayer p) {
        return p.getVehicle() instanceof com.gaodynasty.gdynworld.internal.physics.seat.SeatEntity s ? s.net() : underfoot(p);
    }

    /** 自己踩着哪个刚体，没有是 -1。 */
    static int underfoot(LocalPlayer p) {
        return p.level() == level ? local.body() : -1;
    }

    /** 位置包发出去之前。 */
    public static void send(LocalPlayer p) {
        use((ClientLevel) p.level());
        var m = local.step(p);
        if (m != null) PacketDistributor.sendToServer(m);
    }

    @SubscribeEvent
    static void before(EntityTickEvent.Pre event) {
        if (RIDERS.isEmpty() || event.getEntity().level() != level) return;
        var e = event.getEntity();
        Rider r = RIDERS.get(e.getId());
        if (r == null) return;
        if (e.isPassenger() || !e.isAlive() || e.isControlledByLocalInstance()) {
            r.from = null;
            return;
        }
        ClientBodies.step();
        var now = ClientBodies.shown(r.body, 1);
        if (now == null) return;
        r.last = r.now;
        r.now = r.steps > 0 ? r.now.lerp(r.target, 1.0 / r.steps--) : r.target;
        Vec3 at = now.world(r.now), own = now.rotate(r.now.subtract(r.last));
        r.from = ClientBodies.shown(r.body, 0).world(r.last);
        e.setPos(at);
        e.xo = at.x - own.x;
        e.yo = at.y - own.y;
        e.zo = at.z - own.z;
        // 原版往服务端说的世界坐标挪的那一步变成原地不动，转头、转身照旧
        if (e instanceof LivingEntity l) {
            l.lerpX = at.x;
            l.lerpY = at.y;
            l.lerpZ = at.z;
        }
        r.at = at;
    }

    @SubscribeEvent
    static void after(EntityTickEvent.Post event) {
        if (RIDERS.isEmpty()) return;
        Rider r = RIDERS.get(event.getEntity().getId());
        if (r == null || r.from == null || event.getEntity().level() != level) return;
        var e = event.getEntity();
        // 掉落物、船这些客户端自己会往下掉、往旧位置挪，放回来
        if (!(e instanceof LivingEntity)) {
            e.setPos(r.at);
            e.setOnGround(true);
        }
        e.xo = e.xOld = r.from.x;
        e.yo = e.yOld = r.from.y;
        e.zo = e.zOld = r.from.z;
        r.from = null;
    }

    @SubscribeEvent
    static void left(net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event) {
        if (event.getLevel() == level) RIDERS.remove(event.getEntity().getId());
    }
}

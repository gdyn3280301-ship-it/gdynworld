package com.gaodynasty.gdynworld.internal.client.portal;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.portal.Door;
import com.gaodynasty.gdynworld.internal.portal.DoorNet;
import com.gaodynasty.gdynworld.internal.portal.Doors;
import com.gaodynasty.gdynworld.internal.portal.Way;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** 客户端知道的门，只有现在这个维度的。门在动的话，走路按这一刻的样子，画面在两刻之间过渡。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ClientDoors {
    /** 收到的；这一刻的；上一刻的。没动的门三份是同一个。 */
    private static List<Door> incoming = List.of(), doors = List.of(), last = List.of(), drawn = List.of();
    private static float drawnAt = -1;
    private static net.minecraft.resources.@Nullable ResourceLocation dimension;

    static {
        com.gaodynasty.gdynworld.internal.portal.Holes.client = ClientDoors::all;
    }

    private ClientDoors() {}

    public static void receive(DoorNet.All m) {
        incoming = doors = last = m.doors();
        dimension = m.dimension();
        drawnAt = -1;
        ClientReach.reset();
    }

    public static void moved(DoorNet.Moved m) {
        if (!m.dimension().equals(dimension)) return;
        var next = new ArrayList<>(incoming);
        next.replaceAll(d -> {
            Door to = find(m.doors(), d.id());
            return to == null ? d : to;
        });
        incoming = next;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void tick(ClientTickEvent.Pre event) {
        if (Minecraft.getInstance().isPaused() || last == doors && doors == incoming) return;
        last = doors;
        doors = incoming;
        drawnAt = -1;
    }

    private static boolean here() {
        var level = Minecraft.getInstance().level;
        return level != null && level.dimension().location().equals(dimension);
    }

    public static List<Door> all() {
        return doors.isEmpty() || !here() ? List.of() : doors;
    }

    /** 这一帧画在哪。 */
    public static List<Door> shown() {
        if (doors.isEmpty() || !here()) return List.of();
        if (last == doors) return doors;
        float t = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
        if (t != drawnAt) {
            var out = new ArrayList<Door>();
            for (Door d : doors) out.add(Door.between(was(d), d, t));
            drawn = out;
            drawnAt = t;
        }
        return drawn;
    }

    private static Door was(Door d) {
        if (last == doors) return d;
        Door old = find(last, d.id());
        return old == null ? d : old;
    }

    private static @Nullable Door find(List<Door> in, int id) {
        for (Door d : in) if (d.id() == id) return d;
        return null;
    }

    public static @Nullable Door get(int id) {
        return find(all(), id);
    }

    /** {@code in} 里这扇门通往的那扇。 */
    public static @Nullable Door exit(List<Door> in, Door d) {
        return d.to() == 0 ? null : find(in, d.to());
    }

    // ---- 自己穿门 ----

    /** 镜头和身子差多少：身子挪了一点、扶正了，镜头从原来的样子慢慢跟过来。 */
    private static Vec3 slide = Vec3.ZERO;
    private static float roll;
    private static long since;

    /** 还剩多少，1 到 0：过门的那一刻先不动，之后三分之一秒收完。 */
    private static double rest() {
        if (since == 0) return 0;
        double t = (Util.getMillis() - since - 50) / 330.0;
        if (t >= 1) {
            since = 0;
            return 0;
        }
        t = Math.max(0, t);
        return 1 - t * t * (3 - 2 * t);
    }

    public static Vec3 slide() { return since == 0 ? Vec3.ZERO : slide.scale(rest()); }

    public static float roll() { return since == 0 ? 0 : (float) (roll * rest()); }

    /** 自己这一刻走完、位置还没报给服务端：穿过了门就先换过去。 */
    public static void step(LocalPlayer p) {
        var mc = Minecraft.getInstance();
        if (all().isEmpty() || p.isPassenger() || mc.getCameraEntity() != p) return;
        // 上一刻眼睛在哪：中间蹲下、趴下了，拿现在的眼睛高度去算会跳过门面
        Vec3 from = eyeAt != null && feet.distanceToSqr(p.xo, p.yo, p.zo) < 1e-8 ? eyeAt : new Vec3(p.xo, p.yo + p.getEyeHeight(), p.zo);
        try {
            walk(p, from);
        } finally {
            eyeAt = p.getEyePosition();
            feet = p.position();
        }
    }

    private static @Nullable Vec3 eyeAt;
    private static Vec3 feet = Vec3.ZERO;

    private static void walk(LocalPlayer p, Vec3 from) {
        var mc = Minecraft.getInstance();
        for (int i = 0; i < Doors.CHAIN; i++) {
            Vec3 now = p.getEyePosition();
            Door in = Door.first(all(), ClientDoors::was, from, now), out = in == null ? null : exit(all(), in);
            if (out == null) return;
            var way = new Way(in, out);
            if (!way.fits(p)) return;
            from = way.point(in.hit(was(in), from, now));
            PacketDistributor.sendToServer(new DoorNet.Through(in.id()));
            float yaw = p.getYRot(), pitch = p.getXRot(), tilt = way.look(yaw, pitch, roll())[2];
            double tall = p.getEyeHeight();
            Vec3 left = way.rotate(slide()), ideal = Doors.move(p, way, true);
            Vec3 shift = p.getEyePosition().subtract(ideal);
            from = from.add(shift);
            slide = left.subtract(shift);
            roll = tilt;
            since = slide.lengthSqr() > 1e-6 || Math.abs(roll) > 0.1 ? Util.getMillis() : 0;
            yaw = p.getYRot() - yaw;
            pitch = p.getXRot() - pitch;
            p.yBob += yaw;
            p.yBobO += yaw;
            p.xBob += pitch;
            p.xBobO += pitch;
            Camera camera = mc.gameRenderer.getMainCamera();
            float grown = (float) (p.getEyeHeight() / tall);
            camera.eyeHeight *= grown;
            camera.eyeHeightOld *= grown;
        }
    }

    public static void crossed(DoorNet.Crossed m) {
        var level = Minecraft.getInstance().level;
        Door in = get(m.door()), out = in == null ? null : exit(all(), in);
        Entity e = level == null ? null : level.getEntity(m.entity());
        if (e == null || out == null || e.isControlledByLocalInstance()) return;
        var way = new Way(in, out);
        boolean eyes = e instanceof net.minecraft.world.entity.player.Player;
        Vec3 goal = way.point(new Vec3(e.lerpTargetX(), e.lerpTargetY() + Doors.height(e, eyes), e.lerpTargetZ()));
        float[] look = way.look(e.lerpTargetYRot(), eyes ? e.lerpTargetXRot() : 0, 0);
        float pitch = eyes ? look[1] : e.lerpTargetXRot();
        Vec3 ideal = Doors.move(e, way, eyes), to = goal.add(e.position()).subtract(ideal);
        if (e instanceof LivingEntity) e.lerpTo(to.x, to.y, to.z, look[0], pitch, 3);
    }

    public static void body(DoorNet.Body m) {
        Door in = get(m.door()), out = in == null ? null : exit(all(), in);
        if (out != null) com.gaodynasty.gdynworld.internal.client.physics.ClientBodies.crossed(m.body(), new Way(in, out));
    }

    /**
     * 眼睛已经在门那边、镜头还落在门后面（两刻之间的过渡，或者第三人称的镜头）：镜头其实应该还在原来那边。
     * 返回镜头该从哪扇门退回去，不用退是 null。
     */
    public static @Nullable Door behind(Vec3 eye, Vec3 camera) {
        return Door.first(shown(), d -> d, eye, camera);
    }
}

package com.gaodynasty.gdynworld.internal.portal;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.physics.space.Aboard;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;
import java.util.function.Supplier;

/**
 * 隔着门动手，两端都用。准星的射线穿过门接着走；真要点、挖、打的那一下，把玩家临时挪到门那边对应的位置
 * （就好像门那边的地方一直连着他站的这里），原版的判断和动作照跑，做完挪回来。
 */
public final class Reach {
    private static final int[] NONE = {};

    /** 一步怎么走。 */
    private record Step(Way way, boolean rigid) {
        Vec3 point(Vec3 p) { return rigid ? way.rigid(p) : way.point(p); }
    }

    /** 玩家的客户端说他现在是隔着哪几扇门在指。 */
    private static final Map<ServerPlayer, int[]> AIM = new WeakHashMap<>(), DIG = new WeakHashMap<>();

    private record Open(AbstractContainerMenu menu, int[] path) {}

    private static final Map<ServerPlayer, Open> MENUS = new WeakHashMap<>();
    private static boolean acting;

    private Reach() {}

    // ---- 射线 ----

    /** 过了几扇门的那一段。 */
    private static final class Leg extends ClipContext {
        final int depth;
        final Vec3 from, to;

        Leg(Vec3 from, Vec3 to, ClipContext like, int depth) {
            super(from, to, like.block, like.fluid, like.collisionContext);
            this.from = from;
            this.to = to;
            this.depth = depth;
        }
    }

    /** 玩家看过去的射线：先碰到门就从那边接着走。别的射线（怪的视线、箭）不管。 */
    public static BlockHitResult clip(Level level, ClipContext ray, BlockHitResult hit) {
        if (ray.block != ClipContext.Block.OUTLINE || !(ray.collisionContext instanceof EntityCollisionContext c) || !(c.getEntity() instanceof Player)) return hit;
        int depth = ray instanceof Leg l ? l.depth : 0;
        List<Door> doors = level instanceof ServerLevel s ? Doors.all(s) : Holes.client == null ? List.of() : Holes.client.get();
        if (doors.isEmpty() || depth >= Doors.CHAIN) return hit;
        Vec3 from = ray.getFrom(), to = hit.getType() == BlockHitResult.Type.MISS ? ray.getTo() : hit instanceof DoorHit d ? d.legs.getFirst().to() : hit.getLocation();
        Door in = Door.first(doors, d -> d, from, to), out = in == null ? null : find(doors, in.to());
        if (out == null) return hit;
        Vec3 at = in.hit(in, from, to), dir = to.subtract(from).normalize();
        var way = new Way(in, out);
        Vec3 start = way.point(at), turn = way.point(at.add(dir)).subtract(start);
        double scale = turn.length(), left = ray.getTo().distanceTo(from) - at.distanceTo(from) * scale;   // 服务端量的是换算过去的眼睛到方块
        turn = turn.scale(1 / scale);
        start = start.add(turn.scale(1e-4));
        return DoorHit.through(from, at, in.id(), start, level.clip(new Leg(start, start.add(turn.scale(Math.max(1e-3, left))), ray, depth + 1)));
    }

    private static @Nullable Door find(List<Door> in, int id) {
        for (Door d : in) if (d.id() == id) return d;
        return null;
    }

    // ---- 动手 ----

    private static @Nullable List<Step> steps(int[] path, IntFunction<@Nullable Door> doors) {
        var out = new ArrayList<Step>(path.length);
        for (int id : path) {
            Door a = doors.apply(Math.abs(id)), b = a == null || a.to() == 0 ? null : doors.apply(a.to());
            if (b == null) return null;
            out.add(id > 0 ? new Step(new Way(a, b), false) : new Step(new Way(b, a), true));
        }
        return out;
    }

    /** 把 {@code p} 挪过去做一件事再挪回来。门没了、够不着就在原地做。 */
    public static <T> T on(Player p, int[] path, IntFunction<@Nullable Door> doors, Supplier<T> action) {
        var steps = path.length == 0 || path.length > Doors.CHAIN + 1 ? null : steps(path, doors);
        if (steps == null) return action.get();
        var real = Aboard.Stance.of(p);
        Vec3 eye = p.getEyePosition();
        float yaw = p.getYRot(), pitch = p.getXRot(), roll = 0;
        for (var s : steps) {
            Door d = s.way.in;
            if (eye.distanceTo(d.at()) > Math.hypot(d.width(), d.height()) / 2 + Math.max(p.blockInteractionRange(), p.entityInteractionRange()) + 2) return action.get();
            eye = s.point(eye);
            float[] look = s.way.look(yaw, pitch, roll);
            yaw = look[0];
            pitch = look[1];
            roll = look[2];
        }
        Vec3 feet = eye.subtract(0, p.getEyeHeight(), 0);
        p.bb = p.bb.move(feet.subtract(p.position));
        p.position = feet;
        p.blockPosition = net.minecraft.core.BlockPos.containing(feet);
        p.chunkPosition = new ChunkPos(p.blockPosition);
        p.setYRot(yaw);
        p.setYHeadRot(yaw);
        p.setXRot(pitch);
        try {
            return action.get();
        } finally {
            if (p.position == feet) real.put(p);   // 这一下把人传送走了、骑上去了，就留在新地方
        }
    }

    /** 站在这边的人，隔着门听那边的一点在哪。 */
    public static Vec3 heard(int[] path, IntFunction<@Nullable Door> doors, Vec3 at) {
        var steps = steps(path, doors);
        if (steps == null) return at;
        for (int i = steps.size() - 1; i >= 0; i--) {
            var s = steps.get(i);
            var back = new Way(s.way.out, s.way.in);
            at = s.rigid ? back.rigid(at) : back.point(at);
        }
        return at;
    }

    // ---- 服务端 ----

    static void aim(ServerPlayer p, int[] path) {
        if (path.length == 0) AIM.remove(p);
        else AIM.put(p, path);
    }

    private static <T> T server(ServerPlayer p, int[] path, Supplier<T> action) {
        if (path.length == 0 || acting || !GdynServerConfig.portals()) return action.get();
        var before = p.containerMenu;
        var all = Doors.of(p.serverLevel());
        acting = true;
        try {
            return on(p, path, all::get, action);
        } finally {
            acting = false;
            if (p.containerMenu != before && p.containerMenu != p.inventoryMenu) MENUS.put(p, new Open(p.containerMenu, path));
        }
    }

    /** 原版收到「点了、打了」的包：在主线程上就按准星的走法来。 */
    public static void act(ServerPlayer p, Runnable vanilla) {
        int[] path = AIM.isEmpty() || !p.server.isSameThread() ? NONE : AIM.getOrDefault(p, NONE);
        server(p, path, () -> {
            vanilla.run();
            return null;
        });
    }

    /** 挖：松手时准星可能已经挪开了，照开始挖的时候算。 */
    public static void dig(ServerPlayer p, boolean start, boolean abort, Runnable vanilla) {
        if (!p.server.isSameThread() || AIM.isEmpty() && DIG.isEmpty()) {
            vanilla.run();
            return;
        }
        int[] path = abort ? DIG.getOrDefault(p, NONE) : AIM.getOrDefault(p, NONE);
        if (start) {
            if (path.length == 0) DIG.remove(p);
            else DIG.put(p, path);
        }
        server(p, path, () -> {
            vanilla.run();
            return null;
        });
    }

    /** 隔着门打开的箱子：在原地够不着，就换过去再问一遍。 */
    public static boolean valid(AbstractContainerMenu menu, Player who, BooleanSupplier vanilla) {
        if (vanilla.getAsBoolean()) return true;
        Open o = MENUS.isEmpty() || acting || !(who instanceof ServerPlayer p) ? null : MENUS.get(p);
        if (o == null) return false;
        if (o.menu == menu) return server((ServerPlayer) who, o.path, vanilla::getAsBoolean);
        if (who.containerMenu != o.menu) MENUS.remove(who);
        return false;
    }

    /** 开着界面走过门、换了维度都不用管：路走不通就照原地算。 */
    static void forget(Entity e) {
        if (!(e instanceof ServerPlayer p)) return;
        AIM.remove(p);
        DIG.remove(p);
        MENUS.remove(p);
    }
}

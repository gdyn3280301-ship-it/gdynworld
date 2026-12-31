package com.gaodynasty.gdynworld.internal.portal;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.physics.movement.CarryHistory;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.entity.PartEntity;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 服务端的门。玩家穿门由他自己的客户端先走、再告诉这边（{@link #crossed}），不然会卡一下；别的东西都在这边判断：
 * 每刻看它这一刻走的那一段有没有从正面穿过门洞，穿过了就换到另一扇门前，速度和朝向跟着转。
 * 内置引擎的刚体能一半在这边一半在那边，由 {@code builtin.Halves} 管。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class Doors {
    private static final Map<ServerLevel, Doors> ALL = PerLevel.map();
    /** 一刻里最多走这么远的都赶得上判断。 */
    private static final double REACH = 6;
    /** 一刻里最多连着穿几扇。 */
    public static final int CHAIN = 4;
    private static final ResourceLocation GROWN = ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "portal");
    private static int serial;
    /** 有没有哪个维度开着门：没有的话，每次碰撞都不用多问。 */
    public static volatile boolean some;

    /** 正在变的门：从哪变到哪，走了几刻。最后换成 {@code end}：中途的轮廓点数可能比它多。 */
    private static final class Change {
        final Door from, to, end;
        final int ticks;
        int at;

        Change(Door from, Door to, Door end, int ticks) {
            this.from = from;
            this.to = to;
            this.end = end;
            this.ticks = ticks;
        }
    }

    private final ServerLevel level;
    // Dimension-local door ids must never be sent to the same-level mirror solver.
    public record Exit(ServerLevel level, Door door) {}
    private record Link(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,int id) {}
    private final Map<Integer,Link> across = new LinkedHashMap<>();
    private CrossingIndex crossings, localCrossings;

    public static @Nullable Doors crossings(ServerLevel level) {
        Doors set = ALL.get(level);
        return set == null || set.across.isEmpty() || !GdynServerConfig.portals() ? null : set;
    }

    private @Nullable Doors remote(Link link) {
        var target = level.getServer().getLevel(link.dimension());
        return target == null ? null : ALL.get(target);
    }

    public boolean interdimensional(int id) { return across.containsKey(id); }

    public @Nullable Exit exit(int id) {
        Link link = across.get(id);
        Doors set = link == null ? null : remote(link);
        if (set == null) return null;
        Link back = set.across.get(link.id());
        Door out = set.get(link.id());
        return back == null || back.id()!=id || !back.dimension().equals(level.dimension()) || out==null
                ? null : new Exit(set.level,out);
    }

    public void linkBodies(int id, ServerLevel target, int other) {
        if (!level.getServer().isSameThread() || level==target || level.getServer()!=target.getServer())
            throw new IllegalArgumentException("Expected two levels on the same server thread");
        Doors set = ALL.get(target);
        Door a = get(id), b = set==null ? null : set.get(other);
        if (a==null || b==null) throw new IllegalStateException("Portal is closed");
        unlink(a);
        set.unlink(b);
        crossings=set.crossings=null;
        across.put(id,new Link(target.dimension(),other));
        set.across.put(other,new Link(level.dimension(),id));
        prepare(level,a);
        prepare(target,b);
        tell();
        set.tell();
    }

    private static void prepare(ServerLevel level, Door door) {
        var at=net.minecraft.core.BlockPos.containing(door.at());
        if (level.isInWorldBounds(at) && level.getWorldBorder().isWithinBounds(at))
            level.getChunkSource().addRegionTicket(net.minecraft.server.level.TicketType.PORTAL,
                    new net.minecraft.world.level.ChunkPos(at),3,at);
    }

    /** Sweep the actual center segment, even if neither endpoint is near the aperture. */
    public void crossing(RigidBody b, Vec3 from, List<Runnable> events) {
        Vec3 to = b.center();
        Door first = null;
        double best = Double.POSITIVE_INFINITY;
        if (crossings==null) crossings=new CrossingIndex(across.keySet(),doors,was.keySet());
        var candidates=crossings.query(from,to);
        for (int slot=candidates.nextSetBit(0);slot>=0;slot=candidates.nextSetBit(slot+1)) {
            Door d = get(crossings.ids[slot]);
            if (d == null || d.front(to) >= 0) continue;
            Vec3 hit = d.hit(was(d),from,to);
            if (hit == null || hit.distanceToSqr(from) >= best) continue;
            first = d;
            best = hit.distanceToSqr(from);
        }
        if (first == null) return;
        Door in = first;
        Exit dest = exit(in.id());
        if (dest == null) return;
        events.add(() -> {
            if (!b.active() || !b.center().equals(to) || get(in.id()) != in || !dest.equals(exit(in.id()))) return;
            var way = new Way(in,dest.door());
            try {
                com.gaodynasty.gdynworld.internal.physics.builtin.BuiltinBackend.transfer(
                        b,dest.level(),way.rigid(b.position()),way);
            } catch (RuntimeException e) {
                com.gaodynasty.gdynworld.internal.physics.builtin.BuiltinBackend.rejected(b,from,in);
                com.mojang.logging.LogUtils.getLogger().warn("Body {} could not cross door {} into {}",
                        b.id(),in.id(),dest.level().dimension().location(),e);
            }
        });
    }

    private final Map<Integer, Door> doors = new LinkedHashMap<>();
    /** 这一刻动过的门，上一刻的样子。 */
    private final Map<Integer, Door> was = new HashMap<>();
    private final Map<Integer, Change> changes = new HashMap<>();
    private List<Door> list = List.of();
    private Map<RigidBody, Vec3> bodies = new IdentityHashMap<>();

    private Doors(ServerLevel level) {
        this.level = level;
    }

    public static Doors of(ServerLevel level) {
        return ALL.computeIfAbsent(level, Doors::new);
    }

    /** 这个维度的门，没有开过的不会因为问一下就建一份。 */
    public static List<Door> all(ServerLevel level) {
        var d = ALL.get(level);
        return d == null ? List.of() : d.list;
    }

    public @Nullable Door get(int id) {
        return doors.get(id);
    }

    /** 变完以后的样子，没在变就是现在的。 */
    public @Nullable Door goal(int id) {
        Change c = changes.get(id);
        return c == null ? doors.get(id) : c.end;
    }

    public List<Door> list() {
        return list;
    }

    /** 服务端关了，或者这个维度已经开满了，就是 null。 */
    public @Nullable Door open(Vec3 at, Quaterniondc turn, double width, double height) {
        if (!GdynServerConfig.portals() || doors.size() >= GdynServerConfig.portalsMost()) return null;
        var d = new Door(++serial, at, turn, width, height, null, 0, false);
        doors.put(d.id(), d);
        tell();
        return d;
    }

    public void link(int a, int b) {
        Door x = doors.get(a), y = doors.get(b);
        if (x == null || y == null) throw new IllegalStateException("Portal is closed");
        unlink(x);
        unlink(y);
        to(a, b);
        to(b, a);
        tell();
    }

    public void resize(int id, boolean on) {
        Door d = doors.get(id);
        if (d == null || d.resize() == on) return;
        doors.put(id, d.linked(d.to(), on));
        tell();
    }

    public void close(int id) {
        Door d = doors.get(id);
        if (d == null) return;
        unlink(d);
        doors.remove(id);
        changes.remove(id);
        tell();
    }

    /** 几刻里慢慢变成这个样子，0 是马上。 */
    public void change(int id, Vec3 at, Quaterniondc turn, double width, double height, float @Nullable [] shape, int ticks) {
        Door d = doors.get(id);
        if (d == null) return;
        Door end = d.placed(at, turn, width, height, shape), from = d, to = end;
        if (ticks <= 0) {
            changes.remove(id);
            set(end);
            return;
        }
        if (d.shape().length != end.shape().length || !d.rect() != !end.rect()) {   // 点数不一样：两边都改成一样多的点，才能一点一点对着变
            int n = Math.max(48, Math.max(d.shape().length, end.shape().length) / 2);
            from = d.placed(d.at(), d.turn(), d.width(), d.height(), spread(d.shape(), n));
            to = end.placed(at, turn, width, height, spread(end.shape(), n));
        }
        changes.put(id, new Change(from, to, end, ticks));
    }

    /** 沿着轮廓均匀取 n 个点，从左下角那个方向开始。 */
    private static float[] spread(float[] s, int n) {
        int m = s.length / 2, first = 0;
        double best = -9;
        for (int i = 0; i < m; i++) {
            double l = Math.hypot(s[i * 2], s[i * 2 + 1]), v = l < 1e-6 ? -9 : -(s[i * 2] + s[i * 2 + 1]) / l;
            if (v > best + 1e-6) {
                best = v;
                first = i;
            }
        }
        double[] at = new double[m + 1];
        for (int i = 0; i < m; i++) {
            int a = (first + i) % m, b = (first + i + 1) % m;
            at[i + 1] = at[i] + Math.hypot(s[b * 2] - s[a * 2], s[b * 2 + 1] - s[a * 2 + 1]);
        }
        float[] out = new float[n * 2];
        for (int k = 0, i = 0; k < n; k++) {
            double want = at[m] * k / n;
            while (i < m - 1 && at[i + 1] < want) i++;
            int a = (first + i) % m, b = (first + i + 1) % m;
            double t = (want - at[i]) / Math.max(1e-9, at[i + 1] - at[i]);
            out[k * 2] = (float) Mth.lerp(t, s[a * 2], s[b * 2]);
            out[k * 2 + 1] = (float) Mth.lerp(t, s[a * 2 + 1], s[b * 2 + 1]);
        }
        return out;
    }

    /** 换个样子，通往哪不变。 */
    private void set(Door d) {
        Door old = doors.get(d.id());
        if (old == null) return;
        d = d.linked(old.to(), old.resize());
        if (d.same(old)) return;
        if (across.containsKey(d.id())) crossings=null;
        was.putIfAbsent(d.id(), old);
        doors.put(d.id(), d);
        localCrossings = null;
        list = List.copyOf(doors.values());
    }

    private void unlink(Door d) {
        Link link = across.remove(d.id());
        if (link != null) {
            Doors set = remote(link);
            crossings=null;
            if (set != null) {
                set.across.remove(link.id(),new Link(level.dimension(),d.id()));
                set.crossings=null;
            }
        }
        if (d.to() != 0) to(d.to(), 0);
        to(d.id(), 0);
    }

    private void to(int id, int to) {
        doors.computeIfPresent(id, (k, d) -> d.linked(to, d.resize()));
    }

    private void tell() {
        localCrossings = null;
        list = List.copyOf(doors.values());
        some = ALL.values().stream().anyMatch(d -> !d.list.isEmpty());
        PacketDistributor.sendToPlayersInDimension(level, new DoorNet.All(level.dimension().location(), list));
    }

    // ---- 穿门 ----

    /** 玩家自己的客户端说他穿过去了，紧跟着的位置包已经是那边的坐标。对不上就把他拉回来。 */
    static void crossed(ServerPlayer p, int id) {
        var all = ALL.get(p.serverLevel());
        Door in = all == null ? null : all.doors.get(id), out = in == null ? null : all.doors.get(in.to());
        if (((CarryHistory.Listener) p.connection).gdynworld$waiting()) return;   // 刚被传送走，路上的包还是老地方的
        double room = in == null ? 0 : Math.hypot(in.width(), in.height()) / 2 + 2 + p.getDeltaMovement().length() * 2 + p.getKnownMovement().length() * 2;
        Way crossing = out == null ? null : new Way(in, out);
        if (crossing == null || !crossing.fits(p) || p.isPassenger() || p.getEyePosition().distanceTo(in.at()) > Math.min(room, 24)) {
            p.connection.teleport(p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot());
            return;
        }
        move(p, crossing, true);
        p.connection.resetPosition();
        p.serverLevel().getChunkSource().move(p);
        PacketDistributor.sendToPlayersTrackingEntity(p, new DoorNet.Crossed(p.getId(), in.id()));
    }

    /**
     * 两端都用：位置、速度、朝向一起换过去。算过没过门看的是身上的一点：玩家是眼睛，别的是正中间。
     * 返回这一点本来该在哪；门歪着、躺着的时候身子放不下会挪一点，和实际差的那点由镜头慢慢补。
     */
    public static Vec3 move(Entity e, Way way, boolean eyes) {
        double up = height(e, eyes);
        Vec3 lift = new Vec3(0, up, 0), ideal = way.point(e.position().add(lift)), last = way.point(new Vec3(e.xo, e.yo, e.zo).add(lift)), old = way.point(new Vec3(e.xOld, e.yOld, e.zOld).add(lift));
        Vec3 speed = way.rotate(e.getDeltaMovement());
        speed = resize(e,way,speed);
        lift = new Vec3(0, height(e, eyes), 0);
        Vec3 now = room(e, ideal.subtract(lift), way.out), shift = now.add(lift).subtract(ideal);
        last = last.add(shift).subtract(lift);
        old = old.add(shift).subtract(lift);
        e.setPos(now);
        e.xo = last.x;
        e.yo = last.y;
        e.zo = last.z;
        e.xOld = old.x;
        e.yOld = old.y;
        e.zOld = old.z;
        e.setDeltaMovement(speed);
        boolean pitch = e instanceof Player;
        float[] a = way.look(e.getYRot(), pitch ? e.getXRot() : 0, 0), b = way.look(e.yRotO, pitch ? e.xRotO : 0, 0);
        float turn = a[0] - e.getYRot();
        e.setYRot(a[0]);
        e.yRotO = a[0] + Mth.wrapDegrees(b[0] - a[0]);
        if (pitch) {
            e.setXRot(a[1]);
            e.xRotO = b[1];
        }
        if (e instanceof LivingEntity l) {
            l.yHeadRot += turn;
            l.yHeadRotO += turn;
            l.yBodyRot += turn;
            l.yBodyRotO += turn;
        }
        return ideal;
    }

    static Vec3 resize(Entity e, Way way, Vec3 speed) {
        if (way.in.resize() && e instanceof LivingEntity l && Math.abs(way.scale() - 1) > 0.01) {
            var a = l.getAttribute(Attributes.SCALE);
            if (a != null) {
                var had = a.getModifier(GROWN);
                double k = Mth.clamp((had == null ? 1 : had.amount() + 1) * way.scale(), 1 / 16.0, 16);
                a.removeModifier(GROWN);
                if (Math.abs(k - 1) > 0.01) a.addPermanentModifier(new AttributeModifier(GROWN, k - 1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
                l.refreshDimensions();
                speed = speed.scale(way.scale());
            }
        }
        return speed;
    }

    public static boolean resetScale(LivingEntity entity) {
        var scale = entity.getAttribute(Attributes.SCALE);
        if (scale == null || scale.getModifier(GROWN) == null) return false;
        scale.removeModifier(GROWN);
        entity.refreshDimensions();
        return true;
    }

    public static double height(Entity e, boolean eyes) {
        return eyes ? e.getEyeHeight() : e.getBbHeight() / 2;
    }

    /** 站直了会卡进地里、墙里的，就近挪开：先往上，再往门外。 */
    private static Vec3 room(Entity e, Vec3 at, Door out) {
        if (e.noPhysics) return at;
        var box = e.getBoundingBox().move(at.subtract(e.position())).deflate(1e-4);
        Vec3 n = out.normal();
        for (int i = 0; i <= 24; i++) for (int k = 0; k <= i; k++) {
            Vec3 by = new Vec3(0, (i - k) * 0.1, 0).add(n.scale(k * 0.1));
            e.setPos(at.add(by));   // 门洞那一块挡不挡，看的是它现在在门的哪边
            if (e.level().noCollision(e, box.move(by))) return at.add(by);
        }
        return at;
    }

    private static boolean able(Entity e) {
        return e.isAlive() && !(e instanceof Player) && !e.isPassenger() && !e.isVehicle() && !(e instanceof Display) && !(e instanceof HangingEntity) && !(e instanceof PartEntity<?>);
    }

    private void tick() {
        if (!GdynServerConfig.portals()) {
            for (Door d : list) unlink(d);
            across.clear();
            crossings=null;
            doors.clear();
            changes.clear();
            bodies.clear();
            tell();
            return;
        }
        changes.values().removeIf(c -> {
            if (++c.at >= c.ticks) {
                set(c.end);
                return true;
            }
            double t = (double) c.at / c.ticks;
            set(Door.between(c.from, c.to, t * t * (3 - 2 * t)));
            return false;
        });
        if (!was.isEmpty()) {
            var moved = new ArrayList<Door>();
            for (int id : was.keySet()) if (doors.containsKey(id)) moved.add(doors.get(id));
            PacketDistributor.sendToPlayersInDimension(level, new DoorNet.Moved(level.dimension().location(), moved));
        }
        Set<Entity> done = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Door in : list) {
            if (!doors.containsKey(in.to())) continue;
            for (Entity e : level.getEntities((Entity) null, in.bounds().inflate(REACH), Doors::able)) if (done.add(e)) walk(e);
        }
        var seen = new IdentityHashMap<RigidBody, Vec3>();
        for (Door in : list) {
            Door out = doors.get(in.to());
            if (out == null) continue;
            for (RigidBody b : Bodies.near(level, in.at(), Math.max(in.width(), in.height()) + REACH)) {
                if (seen.containsKey(b)) continue;
                Vec3 from = bodies.get(b), c = b.center();
                boolean own = b instanceof com.gaodynasty.gdynworld.internal.physics.backend.BodyBase x && x.halves();   // 后端自己一半一半地送
                if (!own && from != null && in.hit(was(in), from, c) != null && Joints.of(b).isEmpty() && riderless(b)) {
                    var way = new Way(in, out);
                    c = way.rigid(c);
                    send(b, way);
                }
                seen.put(b, c);
            }
        }
        bodies = seen;
        if (!was.isEmpty() && crossings!=null && crossings.moving) crossings=null;
        if (localCrossings != null && localCrossings.moving) localCrossings = null;
        was.clear();
    }

    private Door was(Door d) {
        return was.getOrDefault(d.id(), d);
    }

    /** Keep the caller's tick snapshot if a callback relinked the doors during iteration. */
    public List<Door> nearby(List<Door> snapshot, Vec3 center, double radius, List<Door> scratch) {
        if (snapshot != list || list.size() < 8 || !(radius >= 0 && radius <= 256)) return snapshot;
        if (localCrossings == null) localCrossings = new CrossingIndex(doors.keySet(), doors, was.keySet());
        var hits = localCrossings.query(center.x-radius, center.z-radius, center.x+radius, center.z+radius);
        scratch.clear();
        for (int i=hits.nextSetBit(0); i>=0; i=hits.nextSetBit(i+1)) scratch.add(list.get(i));
        return scratch;
    }

    private @Nullable Door firstLocal(Vec3 from, Vec3 to) {
        if (list.size() < 8) return Door.first(list, this::was, from, to);
        if (localCrossings == null) localCrossings = new CrossingIndex(doors.keySet(), doors, was.keySet());
        var hits = localCrossings.query(from, to);
        Door first = null;
        double near = Double.MAX_VALUE;
        for (int i = hits.nextSetBit(0); i >= 0; i = hits.nextSetBit(i+1)) {
            Door d = list.get(i);
            if (d.to() == 0) continue;
            Vec3 point = d.hit(was(d), from, to);
            if (point == null) continue;
            double distance = point.distanceToSqr(from);
            if (distance >= near) continue;
            first = d;
            near = distance;
        }
        return first;
    }

    private void walk(Entity e) {
        Vec3 from = new Vec3(e.xOld, e.yOld + height(e, false), e.zOld);
        for (int i = 0; i < CHAIN; i++) {
            Vec3 now = e.position().add(0, height(e, false), 0);
            Door in = firstLocal(from, now), out = in == null ? null : doors.get(in.to());
            if (out == null) return;
            var way = new Way(in, out);
            if (!way.fits(e)) return;
            Vec3 ideal = move(e, way, false);
            PortalRoute.crossed(e, in);
            from = way.point(in.hit(was(in), from, now)).add(e.position().add(0, height(e, false), 0).subtract(ideal));
            e.hasImpulse = true;
            if (e instanceof Mob m) m.getNavigation().stop();   // 原来那条路在门的另一边
            PacketDistributor.sendToPlayersTrackingEntity(e, new DoorNet.Crossed(e.getId(), in.id()));
        }
    }

    private boolean riderless(RigidBody b) {
        for (var p : level.players()) if (com.gaodynasty.gdynworld.api.physics.Seats.of(p) == b) return false;
        return true;
    }

    private static void send(RigidBody b, Way way) {
        Colliders.Pose pose = b.pose();
        Vec3 speed = way.rotate(b.velocity()), spin = way.rotate(b.spin());
        b.teleport(way.rigid(pose.position()), new Quaterniond(way.turn).mul(pose.rotation()));
        b.velocity(speed, spin);
    }

    @SubscribeEvent
    static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.tickRateManager().runsNormally()) return;
        var all = ALL.get(level);
        if (all != null && !all.doors.isEmpty()) all.tick();
        PortalRoute.finish(level);
    }

    private static void hello(Player player) {
        if (!(player instanceof ServerPlayer p)) return;
        PacketDistributor.sendToPlayer(p, new DoorNet.All(p.serverLevel().dimension().location(), all(p.serverLevel())));
    }

    @SubscribeEvent
    static void login(PlayerEvent.PlayerLoggedInEvent event) { hello(event.getEntity()); }

    @SubscribeEvent
    static void moved(PlayerEvent.PlayerChangedDimensionEvent event) { hello(event.getEntity()); }

    @SubscribeEvent
    static void respawned(PlayerEvent.PlayerRespawnEvent event) { hello(event.getEntity()); }
}

package com.gaodynasty.gdynworld.internal.physics.field;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Magnets;
import com.gaodynasty.gdynworld.api.physics.Physics;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.internal.physics.PhysicsEngine;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import com.gaodynasty.gdynworld.internal.physics.heat.HeatStore;
import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * {@link Magnets} 的实现。磁铁是一根有两极的小棒（偶极子），力和力矩都从同一个能量推出来，来回一趟不会凭空多出能量。
 * 铁先看自己这里的磁场有多大，被磁化成一根顺着磁场的小棒，再按磁铁和磁铁算，所以永远是吸。
 */
public final class MagnetFields {
    public static final String IRON = "lordera_iron";
    public static final TagKey<Block> BLOCKS = TagKey.create(Registries.BLOCK, id());
    public static final TagKey<Item> ITEMS = TagKey.create(Registries.ITEM, id());
    public static final TagKey<EntityType<?>> ENTITIES = TagKey.create(Registries.ENTITY_TYPE, id());

    /** 距离的平方加上它，贴在一起也不会无穷大。 */
    private static final double SOFT = 0.45 * 0.45;
    /** 一块铁最多磁化到多强。 */
    private static final double FULL = 12;
    /** 铁和磁铁七百七十度没了磁性。 */
    private static final double CURIE = 770;
    /** 墙上、地上的铁只找这么远，再远已经没什么力了。 */
    private static final int WORLD = 4;

    private record Spec(Vec3 moment, double reach) {}

    /** 一小堆铁：在哪（物体坐标）、几块、代表它的那一格（看多热）。 */
    private record Lump(Vec3 at, double amount, BlockPos cell) {}

    private record Lumps(int version, List<Lump> all) {}

    /** 船上的磁铁旁边地图上的铁。 */
    private record Around(BlockPos at, long until, long[] cells) {}

    private static final Emitters<Spec> ALL = new Emitters<>();
    private static final Map<Piece, Lumps> PIECES = new WeakHashMap<>();
    private static final Map<Emitters.Source<Spec>, Around> AROUND = new WeakHashMap<>();

    /** 这一刻的一个磁铁。 */
    private static final class Pole {
        final @Nullable BodyBase body;
        final Vec3 at, m, v;
        final double reach;
        final Emitters.Source<Spec> from;
        int index;
        /** 这一刻所有磁场拧它的劲。 */
        double twist;

        Pole(Emitters.Source<Spec> s) {
            from = s;
            body = s.body == null || s.body.still() ? null : s.body;
            at = s.pose.position();
            m = s.pose.rotate(s.what.moment);
            v = body == null ? Vec3.ZERO : body.velocityAt(at);
            reach = s.what.reach;
        }

        /** {@code b}：对方在这里的磁场。 */
        void push(Vec3 f, Vec3 b) {
            if (body == null) return;
            body.forceAt(at, f);
            Vec3 turn = m.cross(b);
            body.force(0, 0, 0, turn.x, turn.y, turn.z);
            twist += m.length() * b.length();
        }

        /** 力晚一刻才生效，像指南针那样来回摆的会越摆越大，拖住一点。 */
        void settle() {
            if (body == null || twist == 0) return;
            double[] i = body.inertia();
            Vec3 w = body.spin().scale(-Math.min(twist * 0.1, Math.min(i[0], Math.min(i[1], i[2])) * 0.3 / Physics.DT));
            body.force(0, 0, 0, w.x, w.y, w.z);
        }
    }

    private MagnetFields() {}

    private static ResourceLocation id() {
        return ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "magnetic");
    }

    private static Spec spec(Vec3 moment, double reach) {
        if (!(moment.lengthSqr() <= 1e6) || !(reach > 0 && reach <= 16)) throw new IllegalArgumentException("Invalid magnet");
        return new Spec(moment, reach);
    }

    public static Magnets.Magnet add(ScriptBase owner, ServerLevel level, @Nullable RigidBody on, Vec3 at, Vec3 moment, double reach) {
        return ALL.add(owner, level, on, at, spec(moment, reach), (s, remove) -> new Magnets.Magnet() {
            private boolean on = true;

            @Override public void moment(Vec3 m) { s.what = spec(m, reach); }

            @Override public void at(Vec3 to) {
                Emitters.finite(to);
                s.at = to;
            }

            @Override public void close() {
                if (!on) return;
                on = false;
                remove.run();
                owner.disown(this);
            }

            @Override public boolean active() {
                return on && (s.on == null || s.on.active());
            }
        });
    }

    public static void hold(ServerLevel level, BlockPos pos, Vec3 moment, double reach, int ticks) {
        ALL.hold(level, pos, spec(moment, reach), ticks);
    }

    public static void clear() {
        ALL.clear();
        PIECES.clear();
        AROUND.clear();
    }

    public static Vec3 at(ServerLevel level, Vec3 point) {
        Vec3 b = Vec3.ZERO;
        if (PhysicsRule.MAGNETS.on()) for (var s : ALL.live(level)) b = b.add(field(new Pole(s), point));
        return b;
    }

    // ---- 公式 ----

    private static double fade(double r, double reach) {
        double k = r / reach;
        k = 1 - k * k;
        return k <= 0 ? 0 : Math.min(1, k * 2);
    }

    private static Vec3 field(Pole p, Vec3 at) {
        Vec3 r = at.subtract(p.at);
        double w = fade(r.length(), p.reach);
        return w == 0 ? Vec3.ZERO : field(p.m, r).scale(w);
    }

    /** 小棒 {@code m} 在离它 {@code r} 的地方的磁场。 */
    private static Vec3 field(Vec3 m, Vec3 r) {
        double q = 1 / (r.lengthSqr() + SOFT), q3 = q * Math.sqrt(q);
        return r.scale(3 * m.dot(r) * q3 * q).subtract(m.scale(q3));
    }

    /** 小棒 a 推小棒 b 的力，{@code r} 从 a 到 b。 */
    private static Vec3 push(Vec3 a, Vec3 b, Vec3 r) {
        double q = 1 / (r.lengthSqr() + SOFT), q5 = q * q * Math.sqrt(q), ar = a.dot(r), br = b.dot(r);
        return r.scale(3 * a.dot(b) * q5 - 15 * ar * br * q5 * q).add(a.scale(3 * br * q5)).add(b.scale(3 * ar * q5));
    }

    /** 两样东西一起动时等于多重，钉死的当无穷重。 */
    private static double together(double a, double b) {
        return a == Double.POSITIVE_INFINITY ? b : b == Double.POSITIVE_INFINITY ? a : a * b / (a + b);
    }

    /** 一刻里别拽过头；快贴上时像被拖住一样，不会来回抖。{@code v} 是 b 相对 a 的速度。 */
    private static Vec3 tame(Vec3 f, double r, Vec3 v, double mass) {
        double size = f.length();
        if (size > mass * 150) f = f.scale(mass * 150 / size);
        return r < 1.6 ? f.subtract(v.scale(Math.min(size * 0.5, mass * 0.2 / Physics.DT))) : f;
    }

    private static double mass(@Nullable BodyBase b) {
        return b == null ? Double.POSITIVE_INFINITY : b.mass();
    }

    // ---- 每刻 ----

    public static void tick(ServerLevel level, Collection<? extends BodyBase> bodies) {
        if (ALL.empty(level)) return;
        if (!PhysicsRule.MAGNETS.on()) return;
        List<Pole> poles = new ArrayList<>();
        for (var s : ALL.live(level)) if (s.what.moment.lengthSqr() > 1e-6) poles.add(new Pole(s));
        if (poles.isEmpty()) return;
        // 16 格一箱，只和旁边的箱子算
        Map<BlockPos, List<Pole>> boxes = new HashMap<>();
        for (Pole p : poles) boxes.computeIfAbsent(box(p.at), k -> new ArrayList<>()).add(p);
        for (int i = 0; i < poles.size(); i++) poles.get(i).index = i;
        Nearby nearby = new Nearby(boxes, poles);
        if (poles.size() < 512) {
            for (Pole a : poles) for (Pole b : nearby.at(a.at))
                if (b.index > a.index && a.body != b.body) pair(a, b);
        } else batchPairs(poles, nearby);
        for (BodyBase b : bodies) if (b.simulated()) iron(b, nearby);
        Set<Entity> seen = new LinkedHashSet<>();
        for (var e : boxes.entrySet()) {
            AABB area = null;
            for (Pole p : e.getValue()) {
                AABB one = AABB.ofSize(p.at, p.reach * 2, p.reach * 2, p.reach * 2);
                area = area == null ? one : area.minmax(one);
            }
            seen.addAll(level.getEntities((Entity) null, area, x -> PhysicsEngine.DEFAULT_FILTER.test(x) && !x.isPassenger() && amount(x) > 0));
        }
        for (Entity e : seen) {
            Vec3 at = e.getBoundingBox().getCenter();
            Vec3 f = pull(nearby.at(at), null, at, Physics.velocity(e), amount(e), PhysicsEngine.mass(e));
            if (f.lengthSqr() > 1e-4) PhysicsEngine.impulse(e, f.scale(Physics.DT), true);
        }
        ground(level, poles, nearby);
        for (Pole p : poles) p.settle();
    }

    private static BlockPos box(Vec3 at) {
        return new BlockPos((int) Math.floor(at.x / 16), (int) Math.floor(at.y / 16), (int) Math.floor(at.z / 16));
    }

    /** Scratch is local to one simulation step. Never expose it to a later query. */
    private static final class Nearby {
        final Map<BlockPos,List<Pole>> boxes;
        final List<Pole> poles;
        final BlockPos.MutableBlockPos key = new BlockPos.MutableBlockPos();
        final List<Pole> candidates = new ArrayList<>();
        final List<Pole> filtered = new ArrayList<>();

        Nearby(Map<BlockPos,List<Pole>> boxes,List<Pole> poles) {
            this.boxes=boxes;
            this.poles=poles;
        }

        List<Pole> at(Vec3 point) {
            int x=cell(point.x), y=cell(point.y), z=cell(point.z);
            return range(x-1,y-1,z-1,x+1,y+1,z+1);
        }

        List<Pole> around(AABB area) {
            // Max pole reach is one 16-block cell. Include the entire body, even across cells.
            return range(cell(area.minX)-1,cell(area.minY)-1,cell(area.minZ)-1,
                    cell(area.maxX)+1,cell(area.maxY)+1,cell(area.maxZ)+1);
        }

        private static int cell(double position) { return (int)Math.floor(position/16); }

        private List<Pole> range(int x0,int y0,int z0,int x1,int y1,int z1) {
            if (boxes.size()==1 || (double)(x1-x0+1)*(y1-y0+1)*(z1-z0+1)>=poles.size()) return poles;
            candidates.clear();
            for (int x=x0;x<=x1;x++) for (int y=y0;y<=y1;y++) for (int z=z0;z<=z1;z++) {
                var bucket=boxes.get(key.set(x,y,z));
                if (bucket!=null) for (int i=0;i<bucket.size();i++) candidates.add(bucket.get(i));
            }
            return candidates;
        }
    }

    private record Sample(Vec3 at, Vec3 m, Vec3 v, double reach, double mass) {}
    private static final int PAIR_LIMIT = 8192, PARALLEL_PAIRS = 1024;

    /** Bounded scratch, no world or body references. Each slot has one writer. */
    private static final class Pairs {
        final int[] left = new int[PAIR_LIMIT], right = new int[PAIR_LIMIT];
        final Vec3[] force = new Vec3[PAIR_LIMIT], fieldA = new Vec3[PAIR_LIMIT], fieldB = new Vec3[PAIR_LIMIT];
        Sample[] samples = new Sample[0];

        void capture(List<Pole> poles) {
            if (samples.length < poles.size()) samples = new Sample[poles.size()];
            for (Pole p : poles) samples[p.index] = new Sample(p.at, p.m, p.v, p.reach, mass(p.body));
        }

        void compute(int i) {
            Sample a = samples[left[i]], b = samples[right[i]];
            Vec3 r = b.at.subtract(a.at);
            double far = r.length(), w = fade(far, Math.max(a.reach, b.reach));
            if (w == 0) {
                force[i] = null;
                return;
            }
            force[i] = tame(push(a.m, b.m, r).scale(w), far, b.v.subtract(a.v), together(a.mass, b.mass));
            fieldB[i] = field(a.m, r).scale(w);
            fieldA[i] = field(b.m, r.scale(-1)).scale(w);
        }

        void flush(int count, List<Pole> poles) {
            if (count < PARALLEL_PAIRS) {
                for (int i = 0; i < count; i++) pair(poles.get(left[i]), poles.get(right[i]));
                return;
            }
            com.gaodynasty.gdynworld.internal.concurrent.Workers.parallelFor(count, 256, this::compute);
            // Preserve the original accumulation order, including equal/opposite force and torque.
            for (int i = 0; i < count; i++) {
                Vec3 f = force[i];
                if (f == null) continue;
                poles.get(right[i]).push(f, fieldB[i]);
                poles.get(left[i]).push(f.scale(-1), fieldA[i]);
            }
        }
    }

    // Per calling thread; contents are immutable vectors/scalars only, never levels or bodies.
    private static final ThreadLocal<Pairs> SCRATCH = ThreadLocal.withInitial(Pairs::new);

    private static void batchPairs(List<Pole> poles, Nearby nearby) {
        Pairs pairs = null;
        boolean captured = false;
        int count = 0;
        for (Pole a : poles) for (Pole b : nearby.at(a.at)) {
            if (b.index <= a.index || a.body == b.body) continue;
            double reach = Math.max(a.reach, b.reach);
            if (a.at.distanceToSqr(b.at) >= reach * reach) continue;
            if (pairs == null) pairs = SCRATCH.get();
            if (count + 1 == PARALLEL_PAIRS && !captured) {
                pairs.capture(poles);
                captured = true;
            }
            pairs.left[count] = a.index;
            pairs.right[count++] = b.index;
            if (count == PAIR_LIMIT) {
                pairs.flush(count, poles);
                count = 0;
            }
        }
        if (count != 0) pairs.flush(count, poles);
        if (captured) java.util.Arrays.fill(pairs.samples, 0, poles.size(), null);
    }

    private static void pair(Pole a, Pole b) {
        Vec3 r = b.at.subtract(a.at);
        double far = r.length(), w = fade(far, Math.max(a.reach, b.reach));
        if (w == 0) return;
        Vec3 f = tame(push(a.m, b.m, r).scale(w), far, b.v.subtract(a.v), together(mass(a.body), mass(b.body)));
        b.push(f, field(a.m, r).scale(w));
        a.push(f.scale(-1), field(b.m, r.scale(-1)).scale(w));
    }

    /** 磁铁们拉一块铁，返回铁受的力，反作用力当场还给磁铁。 */
    private static Vec3 pull(List<Pole> poles, @Nullable BodyBase self, Vec3 at, Vec3 v, double amount, double mass) {
        Vec3 b = Vec3.ZERO;
        for (Pole p : poles) if (self == null || p.body != self) b = b.add(field(p, at));
        double size = b.length();
        if (size < 0.02) return Vec3.ZERO;
        Vec3 m = b.scale(amount / Math.sqrt(1 + size * size / (FULL * FULL)));   // 磁化有上限
        Vec3 all = Vec3.ZERO;
        for (Pole p : poles) {
            if (self != null && p.body == self) continue;
            Vec3 r = at.subtract(p.at);
            double far = r.length(), w = fade(far, p.reach);
            if (w == 0) continue;
            Vec3 f = tame(push(p.m, m, r).scale(w), far, v.subtract(p.v), together(mass, mass(p.body)));
            all = all.add(f);
            p.push(f.scale(-1), field(m, r.scale(-1)).scale(w));
        }
        return all;
    }

    // ---- 哪些是铁 ----

    private static double amount(Entity e) {
        if (e instanceof ItemEntity i) return i.getItem().is(ITEMS) ? 1 : 0;
        if (e.getType().is(ENTITIES)) return 1;
        if (!(e instanceof LivingEntity living)) return 0;
        double n = 0;
        for (ItemStack s : living.getArmorSlots()) if (s.is(ITEMS)) n += 0.15;
        return n;
    }

    private static boolean cold(ServerLevel level, BlockPos pos) {
        return !PhysicsRule.HEAT.on() || HeatStore.get(level, pos) < CURIE;
    }

    /** 一艘船上的铁，多了就两格一堆合起来算。 */
    private static List<Lump> lumps(Piece p) {
        var old = PIECES.get(p);
        if (old != null && old.version == p.shape.version) return old.all;
        List<Lump> all = new ArrayList<>();
        p.each((c, s) -> {
            if (s.is(BLOCKS)) all.add(new Lump(Vec3.atCenterOf(c), solid(p.level(), p.at(c), s), c.immutable()));
        });
        List<Lump> out = all;
        if (all.size() > 64) {
            Map<BlockPos, Lump> big = new HashMap<>();
            for (Lump l : all) big.merge(new BlockPos(l.cell.getX() >> 1, l.cell.getY() >> 1, l.cell.getZ() >> 1), l,
                    (a, b) -> new Lump(a.at.scale(a.amount).add(b.at.scale(b.amount)).scale(1 / (a.amount + b.amount)), a.amount + b.amount, a.cell));
            out = List.copyOf(big.values());
        }
        PIECES.put(p, new Lumps(p.shape.version, out));
        return out;
    }

    private static double solid(ServerLevel level, BlockPos pos, BlockState s) {
        return s.isCollisionShapeFullBlock(level, pos) ? 1 : 0.35;
    }

    private static void iron(BodyBase b, Nearby nearby) {
        AABB area = b.bounds();
        List<Pole> close = nearby.filtered;
        close.clear();
        for (Pole p : nearby.around(area)) if (p.body != b && !(b.still() && p.body == null) && area.distanceToSqr(p.at) < p.reach * p.reach) {
            close.add(p);
        }
        if (close.isEmpty()) return;
        for (Piece p : b.pieces()) {
            var lumps = lumps(p);
            if (lumps.isEmpty()) continue;
            Colliders.Pose pose = p.pose();
            for (Lump l : lumps) if (cold(p.level(), p.at(l.cell))) one(b, close, pose.world(l.at), l.amount);
        }
        var data = b.dataOrNull();
        if (data != null && data.contains(IRON)) one(b, close, b.center(), data.getDouble(IRON));
        else if (b.block() != null && b.block().is(BLOCKS)) for (var x : b.shape().boxes()) {
            Vec3 h = x.size();
            one(b, close, b.pose().world(x.local().position()), Math.min(64, h.x * h.y * h.z));
        }
    }

    private static void one(BodyBase b, List<Pole> poles, Vec3 at, double amount) {
        if (amount <= 0) return;
        Vec3 f = pull(poles, b, at, b.velocityAt(at), amount, b.still() ? Double.POSITIVE_INFINITY : b.mass());
        if (f.lengthSqr() > 1e-6) b.forceAt(at, f);
    }

    /** 地图上的铁自己不动，船上的磁铁会被它吸过去。 */
    private static void ground(ServerLevel level, List<Pole> poles, Nearby nearby) {
        long now = level.getGameTime();
        var cells = new it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet();
        for (Pole p : poles) {
            if (p.body == null) continue;
            BlockPos at = BlockPos.containing(p.at);
            var a = AROUND.get(p.from);
            if (a == null || !a.at.equals(at) || a.until < now) {
                var found = new it.unimi.dsi.fastutil.longs.LongArrayList();
                for (BlockPos c : BlockPos.betweenClosed(at.offset(-WORLD, -WORLD, -WORLD), at.offset(WORLD, WORLD, WORLD)))
                    if (level.isLoaded(c) && level.getBlockState(c).is(BLOCKS)) found.add(c.asLong());
                AROUND.put(p.from, a = new Around(at, now + 20, found.toLongArray()));
            }
            for (long c : a.cells) cells.add(c);
        }
        for (long c : cells) {
            BlockPos pos = BlockPos.of(c);
            BlockState s = level.getBlockState(pos);
            if (!s.is(BLOCKS) || !cold(level, pos)) continue;
            Vec3 at = Vec3.atCenterOf(pos);
            List<Pole> moving = nearby.filtered;
            moving.clear();
            for (Pole p : nearby.at(at)) if (p.body != null) moving.add(p);
            pull(moving, null, at, Vec3.ZERO, solid(level, pos, s), Double.POSITIVE_INFINITY);
        }
    }
}

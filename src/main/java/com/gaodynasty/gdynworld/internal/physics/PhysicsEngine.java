package com.gaodynasty.gdynworld.internal.physics;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Body;
import com.gaodynasty.gdynworld.api.physics.ForceSource;
import com.gaodynasty.gdynworld.api.physics.Forces;
import com.gaodynasty.gdynworld.api.physics.Handle;
import com.gaodynasty.gdynworld.api.physics.Physics;
import com.gaodynasty.gdynworld.api.physics.Region;
import com.gaodynasty.gdynworld.internal.registry.GdynAttributes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;

/**
 * {@link Physics} 的实现。每个维度一份状态：挂在实体上的来源、区域来源、待消费的冲量。
 * 每刻在维度推进实体之前（{@link LevelTickEvent.Pre}）走一步：收集受影响的物体 → 每个物体拍一次快照、
 * 按登记先后问所有来源 → 合成速度增量 → 写回（原版增量模式：之后原版的 travel 照常算重力、摩擦和碰撞）。
 * 没有登记时这一步直接返回。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class PhysicsEngine {
    public static final Predicate<Entity> DEFAULT_FILTER = e -> !e.isSpectator() && !e.noPhysics && e.isAlive();

    private static final Map<ResourceKey<Level>, LevelState> LEVELS = new HashMap<>();
    private static final Map<Entity, Double> MASSES = new WeakHashMap<>();
    private static long seq;
    private static long rejected;
    private static String lastError = "";
    private static int lastBodies, lastSamples;
    private static long lastNanos;

    private PhysicsEngine() {}

    // ---- 登记 ----

    public static Handle attach(Entity entity, ForceSource source) {
        if (!(entity.level() instanceof ServerLevel level)) throw new IllegalStateException("Physics.attach is server-side only");
        var entry = new Entry(level.dimension(), source, null, ++seq);
        entry.target = entity;
        state(level).attached.computeIfAbsent(entity, e -> new ArrayList<>(2)).add(entry);
        return entry;
    }

    public static Region region(ServerLevel level, AABB bounds, Predicate<Entity> filter, ForceSource source) {
        var entry = new Entry(level.dimension(), source, filter, ++seq);
        entry.move(bounds);
        state(level).regions.add(entry);
        return entry;
    }

    public static void impulse(Entity entity, Vec3 v, boolean divideByMass) {
        if (!(entity.level() instanceof ServerLevel level)) return;
        if (!Double.isFinite(v.x) || !Double.isFinite(v.y) || !Double.isFinite(v.z)) {
            reject("impulse", "non-finite");
            return;
        }
        double[] acc = state(level).impulses.computeIfAbsent(entity, e -> new double[6]);
        int o = divideByMass ? 0 : 3;
        acc[o] += v.x;
        acc[o + 1] += v.y;
        acc[o + 2] += v.z;
    }

    public static double mass(Entity entity) {
        if (entity instanceof LivingEntity living) {
            var attr = living.getAttribute(GdynAttributes.MASS);
            if (attr != null) return attr.getValue();
        }
        Double m = MASSES.get(entity);
        return m == null ? 1.0 : m;
    }

    public static void setMass(Entity entity, double mass) {
        if (!Double.isFinite(mass) || mass <= 0) throw new IllegalArgumentException("mass must be positive and finite: " + mass);
        MASSES.put(entity, mass);
    }

    public static Physics.Stats stats() {
        int attached = 0, regions = 0;
        for (var s : LEVELS.values()) {
            for (var list : s.attached.values()) attached += list.size();
            regions += s.regions.size();
        }
        return new Physics.Stats(lastBodies, lastSamples, attached, regions, rejected, lastNanos, lastError);
    }

    /** 脚本重载：撤掉被换掉的脚本类（lambda 按所在类算）登记的来源。 */
    public static void purge(Predicate<Class<?>> stale) {
        SableBodies.purge(stale);
        com.gaodynasty.gdynworld.internal.physics.movement.Platforms.purge(stale);
        for (var s : LEVELS.values()) {
            s.regions.removeIf(e -> {
                if (stale.test(e.source.getClass())) { e.alive = false; return true; }
                return false;
            });
            s.attached.values().forEach(list -> list.removeIf(e -> {
                if (stale.test(e.source.getClass())) { e.alive = false; return true; }
                return false;
            }));
            s.attached.values().removeIf(List::isEmpty);
        }
    }

    private static LevelState state(ServerLevel level) {
        return LEVELS.computeIfAbsent(level.dimension(), k -> new LevelState());
    }

    private static void reject(String who, String why) {
        rejected++;
        lastError = who + ": " + why;
    }

    // ---- 每一步 ----

    @SubscribeEvent
    static void onLevelTick(LevelTickEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        LevelState s = LEVELS.get(level.dimension());
        if (level.dimension() == Level.OVERWORLD) {   // 每刻开头清一次统计（主世界先推进）
            lastBodies = 0;
            lastSamples = 0;
            lastNanos = 0;
        }
        if (s == null || s.empty()) return;
        long start = System.nanoTime();
        s.step(level);
        lastNanos += System.nanoTime() - start;
    }

    @SubscribeEvent
    static void onLeave(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        LevelState s = LEVELS.get(level.dimension());
        if (s == null) return;
        var list = s.attached.remove(event.getEntity());
        if (list != null) list.forEach(e -> e.alive = false);
        s.impulses.remove(event.getEntity());
    }

    @SubscribeEvent
    static void onStopped(ServerStoppedEvent event) {
        for (var s : LEVELS.values()) {
            s.regions.forEach(e -> e.alive = false);
            s.attached.values().forEach(l -> l.forEach(e -> e.alive = false));
        }
        LEVELS.clear();
        MASSES.clear();
        rejected = 0;
        lastError = "";
    }

    private static final class LevelState {
        final Map<Entity, List<Entry>> attached = new IdentityHashMap<>();
        final List<Entry> regions = new ArrayList<>();
        final Map<Entity, double[]> impulses = new IdentityHashMap<>();
        /** 这一步受影响的物体 → 它的来源（复用）。 */
        private final Map<Entity, List<Entry>> bodies = new LinkedHashMap<>();
        private final List<List<Entry>> spare = new ArrayList<>();
        private final State snapshot = new State();
        private final Sum sum = new Sum();

        boolean empty() {
            return attached.isEmpty() && regions.isEmpty() && impulses.isEmpty();
        }

        void step(ServerLevel level) {
            // 区域：按登记先后，问范围里的实体（成本只跟附近的实体数有关）
            for (Entry r : regions) {
                for (Entity e : level.getEntities((Entity) null, r.bounds, r.filter)) {
                    sourcesOf(e).add(r);
                }
            }
            attached.forEach((e, list) -> {
                if (!e.isRemoved()) {
                    var to = sourcesOf(e);
                    to.addAll(list);
                }
            });
            for (Entity e : impulses.keySet()) {
                if (!e.isRemoved()) sourcesOf(e);
            }

            double dt = Physics.DT;
            double time = level.getGameTime() * dt;
            for (var it : bodies.entrySet()) {
                Entity e = it.getKey();
                List<Entry> sources = it.getValue();
                if (sources.size() > 1) sources.sort((a, b) -> Long.compare(a.seq, b.seq));
                double m = mass(e);
                snapshot.set(e, m, time, dt);
                double ax = 0, ay = 0, az = 0;
                for (Entry src : sources) {
                    sum.reset();
                    try {
                        src.source.apply(snapshot, sum);
                    } catch (Throwable t) {
                        reject(src.source.getClass().getName(), t.toString());
                        continue;
                    }
                    lastSamples++;
                    if (!sum.finite()) {
                        reject(src.source.getClass().getName(), "non-finite contribution");
                        continue;
                    }
                    ax += sum.ax + sum.fx / m;
                    ay += sum.ay + sum.fy / m;
                    az += sum.az + sum.fz / m;
                }
                double dvx = ax * dt, dvy = ay * dt, dvz = az * dt;
                double[] j = impulses.get(e);
                if (j != null) {
                    dvx += j[0] / m + j[3];
                    dvy += j[1] / m + j[4];
                    dvz += j[2] / m + j[5];
                }
                if (dvx != 0 || dvy != 0 || dvz != 0) apply(e, dvx * dt, dvy * dt, dvz * dt);
                lastBodies++;
            }
            impulses.clear();
            for (var list : bodies.values()) {
                list.clear();
                spare.add(list);
            }
            bodies.clear();
        }

        private List<Entry> sourcesOf(Entity e) {
            var list = bodies.get(e);
            if (list == null) {
                list = spare.isEmpty() ? new ArrayList<>(4) : spare.remove(spare.size() - 1);
                bodies.put(e, list);
            }
            return list;
        }

        /**
         * 写回：增量单位已经换成格/刻。谁算这个实体的移动就交给谁：
         * <ul>
         * <li>坐在载具上的：位置跟载具走，不写（这一步的增量作废）。</li>
         * <li>玩家自己、玩家驾驶的载具（船、马、猪……）：移动由那名玩家的客户端算，发给他加上。</li>
         * <li>其余（生物、NPC、掉落物、矿车、投射物、无人的船）：服务端直接加到速度上。</li>
         * </ul>
         */
        private static void apply(Entity e, double x, double y, double z) {
            if (e.isPassenger()) return;
            ServerPlayer driver = e instanceof ServerPlayer p ? p
                    : e.getControllingPassenger() instanceof ServerPlayer p ? p : null;
            if (driver != null) {
                if (e == driver && (driver.getAbilities().flying || driver.isSpectator())) return;
                PhysicsPayload.send(driver, e == driver ? -1 : e.getId(), x, y, z);
                return;
            }
            e.setDeltaMovement(e.getDeltaMovement().add(x, y, z));
            e.hasImpulse = true;
        }
    }

    private static final class Entry implements Region {
        final ResourceKey<Level> dimension;
        final ForceSource source;
        final Predicate<Entity> filter;
        final long seq;
        Entity target;
        AABB bounds;
        boolean alive = true;

        Entry(ResourceKey<Level> dimension, ForceSource source, Predicate<Entity> filter, long seq) {
            this.dimension = dimension;
            this.source = source;
            this.filter = filter;
            this.seq = seq;
        }

        @Override
        public void close() {
            if (!alive) return;
            alive = false;
            LevelState s = LEVELS.get(dimension);
            if (s == null) return;
            if (target != null) {
                var list = s.attached.get(target);
                if (list != null) {
                    list.remove(this);
                    if (list.isEmpty()) s.attached.remove(target);
                }
            } else {
                s.regions.remove(this);
            }
        }

        @Override
        public boolean active() {
            return alive;
        }

        @Override
        public AABB bounds() {
            return bounds;
        }

        @Override
        public void move(AABB box) {
            if (target != null) throw new IllegalStateException("attached source has no bounds");
            double max = Physics.MAX_REGION;
            Vec3 c = box.getCenter();
            double hx = Math.min(box.getXsize(), max) / 2, hy = Math.min(box.getYsize(), max) / 2, hz = Math.min(box.getZsize(), max) / 2;
            bounds = new AABB(c.x - hx, c.y - hy, c.z - hz, c.x + hx, c.y + hy, c.z + hz);
        }
    }

    /** 复用的快照。 */
    private static final class State implements Body {
        Entity entity;
        Vec3 pos, vel;
        double mass, time, dt;

        void set(Entity e, double m, double t, double step) {
            entity = e;
            pos = e.position();
            vel = e.getDeltaMovement().scale(1 / step);
            mass = m;
            time = t;
            dt = step;
        }

        @Override public Entity entity() { return entity; }
        @Override public Vec3 position() { return pos; }
        @Override public Vec3 velocity() { return vel; }
        @Override public double mass() { return mass; }
        @Override public double time() { return time; }
        @Override public double dt() { return dt; }
        @Override public boolean onGround() { return entity.onGround(); }
        @Override public boolean inFluid() { return entity.isInWater() || entity.isInLava() || entity.isInFluidType(); }
        @Override public double gravity() { return entity.getGravity() / (dt * dt); }
        @Override public double submerged() {
            double h = entity.getFluidTypeHeight(entity.getMaxHeightFluidType());
            double bb = entity.getBbHeight();
            return bb <= 0 ? 0 : Math.max(0, Math.min(1, h / bb));
        }
        @Override public boolean eyesInFluid() { return !entity.getEyeInFluidType().isAir(); }
    }

    /** 一个来源的贡献（复用）。 */
    private static final class Sum implements Forces {
        double fx, fy, fz, ax, ay, az;

        void reset() {
            fx = fy = fz = ax = ay = az = 0;
        }

        boolean finite() {
            return Double.isFinite(fx) && Double.isFinite(fy) && Double.isFinite(fz)
                    && Double.isFinite(ax) && Double.isFinite(ay) && Double.isFinite(az);
        }

        @Override
        public void force(double x, double y, double z) {
            fx += x; fy += y; fz += z;
        }

        @Override
        public void accel(double x, double y, double z) {
            ax += x; ay += y; az += z;
        }
    }
}

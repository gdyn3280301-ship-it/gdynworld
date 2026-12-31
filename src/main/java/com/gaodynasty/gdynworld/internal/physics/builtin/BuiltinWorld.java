package com.gaodynasty.gdynworld.internal.physics.builtin;

import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import com.gaodynasty.gdynworld.internal.physics.solver.Crew;
import com.gaodynasty.gdynworld.internal.physics.solver.World;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import net.minecraft.core.BlockPos;
import com.gaodynasty.gdynworld.internal.physics.damage.DamageStore;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

/**
 * 一个维度的内置物理。求解在计算线程上，和游戏刻错开一刻：
 * <pre>
 * begin  等上一步算完（没算完主线程一起算）→ 做排队的改动 → 抄出姿态 → 撞击、断裂、区块冻结
 * end    备地形、生物替身、力 → 交出下一步（3 步 × 1/60 秒）
 * </pre>
 * begin 到 end 之间求解器是闲的，改动直接做；其余时候排队。
 */
final class BuiltinWorld {
    static final int STEPS = 3;
    /** 一刻里物理最多算多久（毫秒）。超了就少走几步：动作变慢，服务器不等它。 */
    private static final double BUDGET = 30;
    static final float DT = 1 / 60F;
    /** 醒着的不到这么多就一个线程算，叫人来帮的开销比省下的多。 */
    private static final int CROWD = 48;

    final ServerLevel level;
    final World solver = new World();
    final Terrain terrain;
    final Followers followers;
    final BodyGrid grid = new BodyGrid();
    final Set<BuiltinBody> bodies = new LinkedHashSet<>();
    /** 只是看的部件（车轮）。 */
    final Set<com.gaodynasty.gdynworld.internal.physics.backend.Prop> props = new LinkedHashSet<>();
    final List<BuiltinSoft> softs = new ArrayList<>();
    int joints;
    /** 破了的房间，下一刻开头说。 */
    final List<RigidBody.Hit> waterHits = new ArrayList<>(0);
    final List<com.gaodynasty.gdynworld.api.physics.Bodies.Leak> leaks = new ArrayList<>(0);
    private double airMs;
    final BodySaves saves;
    boolean transferring;
    void restored(java.util.Collection<BuiltinBody> incoming) {
        ticking.clear();
        for (var b:incoming) if (bodies.add(b)) grid.add(b);
        stale=true;
        changed();
        later(() -> {
            for (var b : incoming) if (!b.active() || !b.frozen || !ticking(b)) return;
            activate(incoming);
        });
    }
    private List<BuiltinBody> view = List.of();
    private boolean stale;
    /** 有物体身上的方块变了。 */
    private boolean changed;
    private BuiltinBody[] slots = new BuiltinBody[64];
    private final List<Runnable> queue = new ArrayList<>();
    private boolean idle = true, dead;
    private Job job;
    private int tick;
    private final Long2BooleanOpenHashMap ticking = new Long2BooleanOpenHashMap();
    final double[] p3 = new double[3];
    private final float[] f6 = new float[6];
    // 统计：最近一刻的后台耗时、主线程等了多久，指数平滑（毫秒）
    private double stepMs, waitMs;
    private double perStep;

    BuiltinWorld(ServerLevel level) {
        this.level = level;
        terrain = new Terrain(solver, level);
        followers = new Followers(this);
        saves = level.getDataStorage().computeIfAbsent(BodySaves.factory(), BodySaves.NAME);
        saves.world = this;
        saves.restore();
        for (var b:bodies) if (b.spatial==null) grid.add(b);
        stale = true;
    }

    final Halves halves = new Halves(this);
    final ExitTerrain exits = new ExitTerrain(this);

    /** 上面坐着人。 */
    boolean ridden(BuiltinBody b) {
        for (var p : level.players()) if (com.gaodynasty.gdynworld.api.physics.Seats.of(p) == b) return true;
        return false;
    }

    void thread() {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("Rigid bodies require the server thread");
    }

    boolean alive() {
        return !dead;
    }

    void later(Runnable r) {
        if (idle) r.run();
        else queue.add(r);
    }

    void at(int index, BuiltinBody b) {
        if (index >= slots.length) slots = Arrays.copyOf(slots, Math.max(index + 1, slots.length * 2));
        slots[index] = b;
    }

    BuiltinBody at(int index) {
        return index > 0 && index < slots.length ? slots[index] : null;
    }

    private final java.util.Map<String, Integer> names = new java.util.HashMap<>(java.util.Map.of(com.gaodynasty.gdynworld.api.physics.Bodies.WORLD, World.TERRAIN, com.gaodynasty.gdynworld.api.physics.Bodies.LIVING, World.LIVING));

    int bits(java.util.Collection<String> groups) {
        int out = 0;
        for (String g : groups) {
            Integer bit = names.get(g);
            if (bit == null) {
                if (names.size() == 31) throw new IllegalArgumentException("At most 29 collision groups per level: " + names.keySet());
                names.put(g, bit = 1 << names.size());
            }
            out |= bit;
        }
        return out;
    }

    private int skins = com.gaodynasty.gdynworld.internal.physics.backend.Surfaces.version();

    void changed() {
        changed = true;
        saves.setDirty();
    }

    /** 不会边遍历边变。 */
    List<BuiltinBody> all() {
        if (stale) {
            view = List.copyOf(bodies);
            stale = false;
        }
        return view;
    }

    void add(BuiltinBody b) {
        if (bodies.add(b)) grid.add(b);
        stale = true;
        if (!b.tag().isEmpty()) saves.setDirty();
        later(() -> {
            if (!b.active()) return;
            if (ticking(b)) b.insert();
            else {
                b.frozen = true;
                for (var p : b.pieces()) p.sleep();
            }
        });
    }

    void removed(BuiltinBody b) {
        if (bodies.remove(b)) grid.remove(b);
        stale = true;
        if (!b.tag().isEmpty()) saves.setDirty();
        later(() -> {
            if (b.index != 0) b.extract();
        });
    }

    void removed(BuiltinSoft s) {
        softs.remove(s);
        changed();
        later(() -> solver.remove(s.solver));
    }

    // ==================== 刻 ====================

    void begin() {
        tick++;
        ticking.clear();
        List<Runnable> events = new ArrayList<>(0);
        for (var l : leaks) events.add(() -> {
            if (l.body().active()) com.gaodynasty.gdynworld.api.physics.Bodies.ROOM_OPENED.emit(l);
        });
        leaks.clear();
        for (var hit : waterHits) events.add(() -> {
            if (hit.body().active()) ((BuiltinBody)hit.body()).report(hit);
        });
        waterHits.clear();
        if (job != null) {
            finish();
            if(job.error==null) publishContacts(events);
            for (Impact i : job.impacts) {
                BuiltinBody mine = at(i.body), hit = at(i.other), b = mine != null ? mine : halves.owner(i.body), o = hit != null ? hit : halves.owner(i.other);
                if (b != null) events.add(() -> {
                    if (b.active()) b.report(new RigidBody.Hit(b, o != null && o.active() ? o : null, new Vec3(i.x, i.y, i.z), new Vec3(i.nx, i.ny, i.nz), i.impulse));
                });
            }
            if (PhysicsRule.IMPACT.on()) crash(events);
            WearBatch wear = job.wear;
            if (wear != null && job.error == null && wear.gather(this)) events.add(() -> {
                if (!dead && wear.apply(level) && idle) terrain.apply();
            });
            boolean warm = com.gaodynasty.gdynworld.api.physics.PhysicsRule.HEAT.on(), told = com.gaodynasty.gdynworld.api.physics.Bodies.RUB.listened();
            for (Hot h : job.rubs) {
                BuiltinBody a = at(h.a), b = at(h.b);
                if (told && (a != null || b != null)) events.add(() -> com.gaodynasty.gdynworld.api.physics.Bodies.RUB.emit(new com.gaodynasty.gdynworld.api.physics.Bodies.Rub(level, a, b, new Vec3(h.x, h.y, h.z), new Vec3(h.nx, h.ny, h.nz), h.energy * 20)));
                if (!warm || wear != null) continue;
                if ((h.a == 0 || a != null) && (h.b == 0 || b != null)) events.add(() -> com.gaodynasty.gdynworld.internal.physics.heat.HeatStore.rub(level, a, b, new Vec3(h.x, h.y, h.z), new Vec3(h.nx, h.ny, h.nz), h.energy));
            }
            if (job.error != null) fail(job.error);
            job = null;
        }
        idle = true;
        if (dead) return;
        for (BuiltinBody b : all()) for (BuiltinJoint j : b.joints) {
            if (j.a != b || j.joint == null) continue;
            j.load();
            if (j.joint.broken) events.add(() -> {
                boolean left = j.joint instanceof com.gaodynasty.gdynworld.internal.physics.solver.Track t && t.left != 0;
                if (left || !com.gaodynasty.gdynworld.api.physics.Bodies.denied(new com.gaodynasty.gdynworld.api.physics.Breaking(com.gaodynasty.gdynworld.api.physics.Breaking.Kind.JOINT, j.a, "", j, j.at()))) j.broke();
                else {   // 求解器里已经拿掉了，重新装上
                    j.joint = null;
                    j.insert();
                }
            });
            else j.sample(solver);
        }
        for (Runnable r : queue) r.run();
        queue.clear();
        for (BuiltinBody b : all()) if (b.strain != null) {
            if (b.probing > 0) {
                b.probing--;
                double[] seen = b.strain.seen;
                List<RigidBody.Load> now = new ArrayList<>(0);
                var pose = b.pose();
                if (b.probing == 0) b.seen = List.of();
                else if (seen != null) {   // 睡着了没有新的，留着最后那份
                for (int i = 0; i < seen.length; i += 6)
                    now.add(new RigidBody.Load(pose.world(new Vec3(seen[i], seen[i + 1], seen[i + 2])), pose.rotate(new Vec3(seen[i + 3], seen[i + 4], seen[i + 5]))));
                b.seen = now;
                }
            }
            if (!b.strain.bends.isEmpty()) {
                boolean any = false;
                for (var e : b.strain.bends.entrySet()) {
                    any |= (e.getKey().dents.length==0) != (e.getValue().dents().length==0);
                    e.getKey().dents = e.getValue().dents();
                    any |= e.getKey().bend(e.getValue().bend(), e.getValue().shape());
                }
                b.strain.bends.clear();
                if (any) b.measure();
            }
            if (!b.strain.rig.snapped.isEmpty()) {
                var gone = List.copyOf(b.strain.rig.snapped);
                b.strain.rig.snapped.clear();
                events.add(() -> b.loosen(gone));
            }
            var br = b.strain.broken;
            b.strain.broken = null;
            var w = b.strain.wound;
            b.strain.wound = null;
            if (w != null && !w.piece().closed() && w.piece().shape.version == w.version()) for (long c : w.cells()) {
                BlockPos at = w.piece().at(BlockPos.of(c));
                // 断开以后断口还留着大半的伤，不会接着自己碎
                if (br != null) com.gaodynasty.gdynworld.internal.physics.damage.DamageStore.set(w.piece().level(), at, 0.6);
                else com.gaodynasty.gdynworld.internal.physics.damage.DamageStore.add(w.piece().level(), at, w.much(), 0.98, false);
            }
            if (br != null) events.add(() -> b.snap(br));
            else if (b.strain.straining() && b.index != 0) solver.wake(b.index);
        }

        followers.release();
        int floor = level.getMinBuildHeight() - 64;
        for (BuiltinSoft s : List.copyOf(softs)) {
            if (!s.copy()) s.bad();
            else if (s.center().y < floor) s.close();
        }
        boolean dirty = false;
        var gates = com.gaodynasty.gdynworld.internal.portal.Doors.crossings(level);
        for (BuiltinBody b : all()) {
            if (b.index == 0 && !(b.still() && !b.frozen)) continue;
            if (b.still()) {
                if ((tick + b.net) % 20 == 0 && !ticking(b)) freeze(b);
                continue;
            }
            Vec3 from = gates == null || b.half != null ? null : b.center();
            if (!b.copy(p3, f6)) {
                LogUtils.getLogger().error("Rigid body {} at {} got a non-finite state, removing it", b.id(), b.position());
                b.close();
                continue;
            }
            if (from != null) gates.crossing(b,from,events);
            com.gaodynasty.gdynworld.internal.physics.seat.SeatEntity.driving(b,true);
            if (b.sleeping && (tick + b.net) % 20 != 0) continue;
            dirty |= !b.tag().isEmpty();
            if (b.position().y < floor) {
                b.close();
                continue;
            }
            if (!ticking(b)) freeze(b);
            else for (var j : b.joints) if (j.b != null && (j.a.frozen || j.b.frozen)) {
                freeze(b);
                break;
            }
        }
        halves.settle();
        for (BuiltinBody b : all()) for (int i = 0; i < b.wheels.size(); i++) b.wheels.get(i).sample();
        // 熔炉、漏斗里的东西变了不会另外说，有方块的就当变了，真写盘只在自动存档时
        if (dirty || tick % 20 == 0 && softs.stream().anyMatch(s -> !s.tag().isEmpty() && s.busy()) || tick % 20 == 0 && all().stream().anyMatch(b -> !b.frozen && !b.pieces().isEmpty())) saves.setDirty();
        if (tick % 10 == 0) thaw();
        for (Runnable r : events) r.run();
    }

    /** 同一对东西这一刻撞的合成一次，两边都报了的只算一边。 */
    private static final class Crush {
        final BlockState state;
        double amount, target;
        Crush(BlockState state) { this.state = state; }
    }

    private boolean valid(BlockPos pos, Crush crush) {
        return level.hasChunkAt(pos) && level.getBlockState(pos) == crush.state
                && PhysicsRule.TERRAIN.on() && PhysicsRule.IMPACT.on() && DamageStore.fair(level, pos);
    }

    private int plumeBudget;
    private void plume(BlockPos pos, BlockState state) {
        if (plumeBudget <= 0) return;
        boolean snow = com.gaodynasty.gdynworld.internal.physics.backend.Materials.snow(state);
        boolean sand = com.gaodynasty.gdynworld.internal.physics.backend.Materials.granular(state);
        if (!snow && !sand && !state.is(net.minecraft.tags.BlockTags.LEAVES)) return;
        double x = pos.getX()+.5, y = pos.getY()+.8, z = pos.getZ()+.5;
        if (level.getNearestPlayer(x,y,z,40,false) == null) return;
        plumeBudget--;
        var chips = new net.minecraft.core.particles.BlockParticleOption(net.minecraft.core.particles.ParticleTypes.BLOCK,state);
        level.sendParticles(chips,x,y,z,20,.48,.32,.48,.21);
        if (sand || snow) level.sendParticles(snow ? net.minecraft.core.particles.ParticleTypes.SNOWFLAKE
                : new net.minecraft.core.particles.BlockParticleOption(net.minecraft.core.particles.ParticleTypes.FALLING_DUST,state),
                x,y+.4,z,14,.55,.54,.55,.12);
    }

    private void crash(List<Runnable> events) {
        plumeBudget = 5;
        var localLoads = job.local;
        if (localLoads != null) events.add(() -> localLoads.forEach((hit, damage) -> {
            var piece = hit.piece();
            if (piece.closed() || piece.shape.version != hit.version()) return;
            var at = piece.at(hit.cell());
            var space = piece.level();
            if (space.getBlockState(at) == hit.state() && DamageStore.fair(space,at))
                DamageStore.add(space,at,damage,1,true);
        }));
        var loads = job.loads;
        // Existing impact damage and overload describe the same contact. Take the larger
        // damage delta, never sum them or refund the missing support impulse.
        if (loads != null) events.add(() -> loads.forEach((pos, crush) -> {
            if (valid(pos, crush)) {
                crush.target = Math.min(1, DamageStore.get(level, pos) + crush.amount);
                if (crush.target >= 1) plume(pos,crush.state);
            }
        }));
        var once = new java.util.LinkedHashMap<Long, Impact>();
        for (Impact i : job.impacts) {
            // Pressure already settles this contact by voxel. Do not combine its
            // speed with a different, rigid terrain impact from the same tick.
            if (i.limited) continue;
            BuiltinBody o = at(i.other);
            boolean pair = o != null;
            long key = pair && i.other < i.body ? (long) i.other << 32 | i.body : (long) i.body << 32 | (pair ? i.other : 0);
            Impact was = once.get(key);
            if (was != null && was.body != i.body) continue;
            once.put(key, was == null ? i : new Impact(i.body, i.other, was.x, was.y, was.z, was.nx, was.ny, was.nz, was.impulse + i.impulse, pair ? Math.max(was.closing, i.closing) : was.closing, false));
        }
        for (Impact i : once.values()) {
            BuiltinBody b = at(i.body), o = at(i.other);
            if (b != null) events.add(() -> {
                // A yielding contact has already spent its actual support impulse. Do not
                // replay the full incident kinetic energy as a second rigid-wall collision.
                if (o == null && loads != null && loads.containsKey(BlockPos.containing(
                        i.x-i.nx*.1, i.y-i.ny*.1, i.z-i.nz*.1))) return;
                if (b.active() && (o == null || o.active())) com.gaodynasty.gdynworld.internal.physics.damage.Crash.hit(b, o, new Vec3(i.x, i.y, i.z), new Vec3(i.nx, i.ny, i.nz), i.impulse, i.closing);
            });
        }
        // 在本轮撞击全部写完后合并刷新，避免下一次求解仍撞上旧地形。
        if (loads != null) events.add(() -> {
            if (dead) return;
            loads.forEach((pos, crush) -> {
                if (crush.target <= 0 || !valid(pos, crush)) return;
                double delta = crush.target - DamageStore.get(level, pos);
                if (delta > 0 && DamageStore.add(level, pos, delta, 1, false) >= 1) {
                    terrain.blockChanged(pos);
                    if (crush.amount > 1 && level.getBlockState(pos) != crush.state)
                        spreadFracture(pos,crush);
                }
            });
        });
        if (loads != null || !once.isEmpty()) events.add(() -> { if (idle && !dead) terrain.apply(); });
    }

    // Only the excess beyond the first fracture can reach adjacent unsupported panes.
    // One ring, no recursion, and no propagation onto a solid backing or a protected build.
    private void spreadFracture(BlockPos pos, Crush crush) {
        var material = com.gaodynasty.gdynworld.internal.physics.backend.Materials.bearing(crush.state);
        if (material == null || !material.brittle() || !unsupported(pos)) return;
        double share = Math.min(1, (crush.amount-1) * .25);
        for (var face : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            BlockPos near = pos.relative(face);
            if (!valid(near,crush) || !unsupported(near)) continue;
            if (DamageStore.add(level, near, share, 1, false) >= 1) terrain.blockChanged(near);
        }
    }

    private boolean unsupported(BlockPos pos) {
        BlockState below = level.getBlockState(pos.below());
        return below.isAir() || below.is(net.minecraft.world.level.block.Blocks.WATER);
    }

    final SplitMotion splitMotion = new SplitMotion();
    private boolean pairYield;

    void end() {
        if (dead) return;
        boolean pairs = PhysicsRule.IMPACT.on() && com.gaodynasty.gdynworld.internal.config.GdynServerConfig.pairYield();
        if (pairs != pairYield || skins != com.gaodynasty.gdynworld.internal.physics.backend.Surfaces.version()) {
            pairYield = pairs;
            skins = com.gaodynasty.gdynworld.internal.physics.backend.Surfaces.version();
            for (BuiltinBody b : all()) for (var p : b.pieces()) p.reskin();
        }
        if (changed) {
            changed = false;
            for (BuiltinBody b : all()) if (b.reshape && b.active()) b.settle(false);
        }
        splitMotion.finish();
        for (BuiltinBody b : all()) {
            if (b.index == 0 || b.still() || b.sleeping && tick % 100 != 0) continue;
            Vec3 c = b.center();
            Vec3 v = b.velocity();
            // 预取未来三刻扫过的区段。保留一刻的各向余量，避免高速时按速度立方扩张。
            double r = b.radius + 1.5 + Math.min(2, v.length() * .05);
            double lead = Math.min(.15, 48 / Math.max(1, v.length()));
            double x0 = c.x - r + Math.min(0, v.x*lead), x1 = c.x + r + Math.max(0, v.x*lead);
            double y0 = c.y - r + Math.min(0, v.y*lead), y1 = c.y + r + Math.max(0, v.y*lead);
            double z0 = c.z - r + Math.min(0, v.z*lead), z1 = c.z + r + Math.max(0, v.z*lead);
            long key = 17;
            key = key * 1000003 + Terrain.floor(x0);
            key = key * 1000003 + Terrain.floor(y0);
            key = key * 1000003 + Terrain.floor(z0);
            key = key * 1000003 + Terrain.floor(x1);
            key = key * 1000003 + Terrain.floor(y1);
            key = key * 1000003 + Terrain.floor(z1);
            if (key == b.ground && tick % 100 != 0) continue;
            b.ground = terrain.need(x0,y0,z0,x1,y1,z1) ? key : Long.MIN_VALUE;
        }
        halves.update();
        exits.update();
        for (BuiltinSoft s : softs) {
            if (!s.busy() && tick % 100 != 0) continue;
            var b = s.solver.bounds;
            terrain.need(b[0] - 1.5, b[1] - 1.5, b[2] - 1.5, b[3] + 1.5, b[4] + 1.5, b[5] + 1.5);
        }
        if (tick % 100 == 0) terrain.sweep();
        terrain.apply();
        followers.update();
        for (BuiltinSoft s : softs) s.apply();

        long drift = System.nanoTime();
        for (BuiltinBody b : all()) if (b.index != 0 && !b.still()) b.drift(tick);
        airMs += ((System.nanoTime() - drift) / 1e6 - airMs) * 0.05;
        solver.adaptive = com.gaodynasty.gdynworld.internal.config.GdynServerConfig.adaptiveSolver();
        Job next = new Job();
        next.steps = com.gaodynasty.gdynworld.internal.testing.TestMode.ON ? STEPS : Math.clamp((int) (BUDGET / Math.max(0.01, perStep)), 1, STEPS);
        for (BuiltinBody b : all()) {
            if (b.index != 0 && !b.still()) {
                com.gaodynasty.gdynworld.internal.physics.seat.SeatEntity.driving(b,false);
                watch(b, next);
                next.take(b);
            }
            if (!b.presses.isEmpty()) b.presses.clear();
            b.knocked = false;
            b.fx = b.fy = b.fz = b.tx = b.ty = b.tz = 0;
        }
        if (solver.awakeCount() == 0 && !solver.wobbling()) {
            stepMs *= 0.9;
            return;
        }
        idle = false;
        job = next;
        Workers.compute().execute(next::lead);
        if (solver.awakeCount() >= CROWD) for (int i = Math.min(3, Workers.threads() - 1); i > 0; i--) Workers.compute().execute(next.crew::help);
    }

    /** 身上有方块、醒着、会断的，记下它受的力。 */
    private void watch(BuiltinBody b, Job next) {
        boolean on = (!b.sleeping || b.knocked) && b.strength() > 0 && (!b.pieces().isEmpty() || !b.holds.isEmpty()) && com.gaodynasty.gdynworld.api.physics.PhysicsRule.STRESS.on();
        if (b.half != null) {   // 门那边受的力记不全，过门的时候不算
            if (b.strain != null && b.strain.watching) solver.watch(b.index, null);
            if (b.strain != null) b.strain.watching = false;
            return;
        }
        boolean only = !on && b.probing > 0 && !b.sleeping;
        on |= only;
        if (on && b.strain == null) b.strain = new Strain();
        if (!on && !b.sleeping && b.strain != null && b.strain.watching) {   // 中途关掉了：直回去
            b.pieces().forEach(p -> p.bend(com.gaodynasty.gdynworld.internal.physics.solver.Stress.Bend.NONE, null));
            b.measure();
            b.strain.clearPeak();
        }
        if (b.strain != null && on != b.strain.watching) solver.watch(b.index, (b.strain.watching = on) ? b.strain.loads : null);
        if (!on) return;
        b.strain.take(b, next.steps);
        b.strain.only = only;
        b.strain.struck = b.knocked;
        for (Vec3[] p : b.presses) b.strain.loads.add(p[0].x, p[0].y, p[0].z, p[1].x, p[1].y, p[1].z, 0, 0, 0);
        next.strained.add(b.strain);
        next.strainedIndex.add(b.index);
    }

    private void finish() {
        long t = System.nanoTime();
        job.lead();   // 还没轮到它就自己来
        job.crew.help();
        try {
            job.done.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
        waitMs += ((System.nanoTime() - t) / 1e6 - waitMs) * 0.05;
        stepMs += (job.nanos / 1e6 - stepMs) * 0.05;
        for (int i = 0; i < phaseMs.length; i++) phaseMs[i] += (job.phase[i] / 1e6 - phaseMs[i]) * 0.05;
        if (job.nanos > worst) {
            worst = job.nanos;
            worstPhase = job.phase;
        }
        double one = job.stepped / 1e6 / job.steps;
        perStep = one > perStep ? one : perStep + (one - perStep) * 0.1;   // 变慢马上让步，变快慢慢加回来
    }

    private void fail(Throwable t) {
        LogUtils.getLogger().error("Physics step failed in {}, rigid bodies are disabled here until the world restarts", level.dimension().location(), t);
        dead = true;
        idle = true;
        queue.clear();
        for (BuiltinBody b : all()) {
            b.index = 0;
            b.half = null;
            b.spatialChanged();
            b.frozen = true;   // 存档的留着，重启还在
            for (var j : b.joints) j.joint = null;
            for (var w : b.wheels) w.lost();
        }
        for (BuiltinBody b : all()) if (b.tag().isEmpty()) b.close();
        for (BuiltinSoft s : List.copyOf(softs)) if (s.tag().isEmpty()) s.close();
    }

    // ==================== 区块 ====================

    private boolean ticking(BuiltinBody b) {
        Vec3 c = b.position();
        int x = (int) Math.floor(c.x) >> 4, z = (int) Math.floor(c.z) >> 4;
        long k = ChunkPos.asLong(x, z);
        if (ticking.containsKey(k)) return ticking.get(k);
        boolean on = level.isPositionEntityTicking(new BlockPos(x << 4, level.getMinBuildHeight(), z << 4));
        ticking.put(k, on);
        return on;
    }

    /** 连在一起的一起停、一起动，不会断在区块边上。 */
    static Set<BuiltinBody> group(BuiltinBody from) {
        if (from.joints.isEmpty()) return Set.of(from);
        Set<BuiltinBody> out = new LinkedHashSet<>();
        var todo = new ArrayDeque<BuiltinBody>();
        out.add(from);
        todo.add(from);
        while (!todo.isEmpty()) for (var j : todo.poll().joints) {
            if (out.add(j.a)) todo.add(j.a);
            if (j.b != null && out.add(j.b)) todo.add(j.b);
        }
        return out;
    }

    private void freeze(BuiltinBody from) {
        for (BuiltinBody b : group(from)) {
            if (b.frozen) continue;
            for (var j : b.joints) j.extract();
            if (b.index != 0) b.extract();
            b.frozen = true;
            for (var p : b.pieces()) p.sleep();
        }
    }

    private void thaw() {
        Set<BuiltinBody> seen = null;
        for (BuiltinBody b : all()) {
            if (!b.frozen || !b.active() || seen != null && seen.contains(b)) continue;
            if (!ticking(b)) {   // 有人看见、有人问过里面的方块，会临时醒来
                for (var p : b.pieces()) p.sleep();
                continue;
            }
            var g = group(b);
            if (g.size() > 1) {
                if (seen == null) seen = new LinkedHashSet<>();
                seen.addAll(g);
            }
            boolean all = true;
            for (BuiltinBody m : g) all &= ticking(m);
            if (!all) continue;
            activate(g);
        }
    }

    private void activate(java.util.Collection<BuiltinBody> group) {
        for (BuiltinBody m : group) if (m.frozen) {
            m.frozen = false;
            for (var p : m.pieces()) p.wake();
            m.insert();
        }
        for (BuiltinBody m : group) for (var j : m.joints) if (j.a == m) j.insert();
    }

    // ==================== 收尾 ====================

    void purge(Predicate<Class<?>> gone) {
        for (BuiltinBody b : all()) {
            for (var j : b.joints.toArray(BuiltinJoint[]::new)) j.purge(gone);
            if (b.purge(gone)) b.close();
        }
    }

    /** 维度卸载。存档在这之前已经写过了。 */
    void shutdown() {
        if (job != null) finish();
        job = null;
        idle = true;
        dead = true;
        queue.clear();
        saves.detach();
        for (BuiltinBody b : all()) com.gaodynasty.gdynworld.internal.script.ScriptRuntime.bodyGone(b);   // 刚体还在的时候摘，组件不会以为主体没了
        for (BuiltinBody b : all()) b.close();
    }

    String stats() {
        int frozen = 0;
        for (BuiltinBody b : bodies) if (b.frozen) frozen++;
        return String.format(Locale.ROOT, "bodies=%d awake=%d frozen=%d joints=%d contacts=%d sections=%d speed=%d/3 step=%.2fms/tick wait=%.2fms air=%.3fms simd=%s phases(broad,narrow,setup,solve,finish,stress)=%s worst=%s",
                bodies.size(), Math.max(0, solver.awakeCount()), frozen, joints, solver.contacts(), terrain.sections(), job == null ? STEPS : job.steps, stepMs, waitMs, airMs,
                com.gaodynasty.gdynworld.internal.physics.solver.World.simd(), phases(), slowest());
    }

    /** 平均每刻各阶段多少毫秒。 */
    private final double[] phaseMs = new double[6];
    /** 上次看过以后最慢的一刻，和那一刻各阶段。 */
    private long worst;
    private long[] worstPhase = new long[6];

    private String slowest() {
        var out = new StringBuilder(String.format(Locale.ROOT, "%.1fms(", worst / 1e6));
        for (int i = 0; i < worstPhase.length; i++) out.append(i == 0 ? "" : ",").append(String.format(Locale.ROOT, "%.1f", worstPhase[i] / 1e6));
        worst = 0;
        return out.append(')').toString();
    }

    private String phases() {
        var out = new StringBuilder();
        for (double p : phaseMs) out.append(out.isEmpty() ? "" : ",").append(String.format(Locale.ROOT, "%.2f", p));
        return out.toString();
    }

    private record Pair(BuiltinBody a,BuiltinBody b) {}
    private java.util.Map<Pair,Bodies.Contact> loadedPairs=java.util.Map.of();

    private static final class Load {
        double x,y,z,nx,ny,nz,sum,peak,ax,ay,az,bx,by,bz;
        void add(double x,double y,double z,double nx,double ny,double nz,double impulse,
                 double ax,double ay,double az,double bx,double by,double bz) {
            sum+=impulse;
            if(impulse<=peak) return;
            peak=impulse;
            this.ax=ax; this.ay=ay; this.az=az; this.bx=bx; this.by=by; this.bz=bz;
            this.x=x; this.y=y; this.z=z; this.nx=nx; this.ny=ny; this.nz=nz;
        }
    }

    /** Worker-side buffer. No Minecraft entities or script callbacks on the solver thread. */
    private static final class ContactBatch implements World.ContactSink {
        final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<Load> loads=new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
        public void sample(int a,int b,double x,double y,double z,float nx,float ny,float nz,double impulse,
                           double ax,double ay,double az,double bx,double by,double bz) {
            boolean flip=a>b;
            long key=((long)Math.min(a,b)<<32)|(Math.max(a,b)&0xffffffffL);
            var load=loads.get(key);
            if(load==null) loads.put(key,load=new Load());
            load.add(x,y,z,flip?-nx:nx,flip?-ny:ny,flip?-nz:nz,impulse,
                    flip?bx:ax,flip?by:ay,flip?bz:az,flip?ax:bx,flip?ay:by,flip?az:bz);
        }
    }

    private void publishContacts(List<Runnable> events) {
        if(job.contacts==null || !Bodies.CONTACT.listened()) { loadedPairs=java.util.Map.of(); return; }
        var pairs=new java.util.LinkedHashMap<Pair,Load>();
        for(var entry:job.contacts.loads.long2ObjectEntrySet()) {
            long key=entry.getLongKey();
            var a=at((int)(key>>>32));
            var b=at((int)key);
            if(a==b) continue;
            var load=entry.getValue();
            boolean flip=a==null || b!=null && a.id().compareTo(b.id())>0;
            var pair=flip?new Pair(b,a):new Pair(a,b);
            var merged=pairs.computeIfAbsent(pair,k->new Load());
            merged.add(load.x,load.y,load.z,flip?-load.nx:load.nx,flip?-load.ny:load.ny,flip?-load.nz:load.nz,load.sum,
                    flip?load.bx:load.ax,flip?load.by:load.ay,flip?load.bz:load.az,
                    flip?load.ax:load.bx,flip?load.ay:load.by,flip?load.az:load.bz);
        }
        var next=new java.util.LinkedHashMap<Pair,Bodies.Contact>();
        pairs.forEach((pair,load)->{
            Vec3 point=new Vec3(load.x,load.y,load.z);
            var phase=loadedPairs.containsKey(pair)?Bodies.Phase.STAY:Bodies.Phase.BEGIN;
            var contact=new Bodies.Contact(phase,pair.a,pair.b,point,
                    new Vec3(load.ax+pair.a.cx,load.ay+pair.a.cy,load.az+pair.a.cz),
                    pair.b==null?null:new Vec3(load.bx+pair.b.cx,load.by+pair.b.cy,load.bz+pair.b.cz),new Vec3(load.nx,load.ny,load.nz),load.sum);
            next.put(pair,contact);
            events.add(()->Bodies.CONTACT.emit(contact));
        });
        loadedPairs.forEach((pair,old)->{
            if(!next.containsKey(pair)) events.add(()->Bodies.CONTACT.emit(new Bodies.Contact(
                    Bodies.Phase.END,pair.a,pair.b,old.point(),old.localPoint(),old.otherLocalPoint(),old.normal(),0)));
        });
        loadedPairs=next;
    }

    private record Impact(int body, int other, double x, double y, double z, double nx, double ny, double nz, double impulse, double closing, boolean limited) {}

    private record Hot(int a, int b, double x, double y, double z, float nx, float ny, float nz, double energy) {}

    /** 一刻的活。谁先抢到谁带头：正常是计算线程，来不及就是主线程。 */
    private final class Job {
        final Crew crew = new Crew();
        int steps = STEPS;
        final CountDownLatch done = new CountDownLatch(1);
        private final AtomicBoolean claimed = new AtomicBoolean();
        private record Local(com.gaodynasty.gdynworld.internal.physics.space.Piece piece, int version, BlockPos cell, BlockState state) {}
        private java.util.Map<Local,Double> local;
        private void crushCell(Object owner,int x,int y,int z,Object token,double damage) {
            if (local == null) local = new java.util.LinkedHashMap<>();
            var piece = (com.gaodynasty.gdynworld.internal.physics.space.Piece)owner;
            local.merge(new Local(piece,piece.shape.version,new BlockPos(x,y,z),(BlockState)token),damage,Double::sum);
        }
        java.util.Map<BlockPos, Crush> loads;

        private void overload(int x, int y, int z, Object token, double amount) {
            if (loads == null) loads = new java.util.LinkedHashMap<>();
            Crush crush = loads.computeIfAbsent(new BlockPos(x, y, z), key -> new Crush((BlockState) token));
            crush.amount = Math.min(5, crush.amount + amount);
        }

        final ContactBatch contacts=Bodies.CONTACT.listened()?new ContactBatch():null;
        final List<Impact> impacts = new ArrayList<>(0);
        final List<Hot> rubs = new ArrayList<>(0);
        final WearBatch wear = PhysicsRule.WEAR.on() ? new WearBatch() : null;
        final boolean heat = (wear == null && PhysicsRule.HEAT.on()) || com.gaodynasty.gdynworld.api.physics.Bodies.RUB.listened();
        final List<Strain> strained = new ArrayList<>(0);
        final it.unimi.dsi.fastutil.ints.IntArrayList strainedIndex = new it.unimi.dsi.fastutil.ints.IntArrayList(0);
        Throwable error;
        /** 总共花了多久，其中解步花了多久。 */
        long nanos, stepped;
        /** 各阶段用了多久，最后一项是结构受力。 */
        final long[] phase = new long[6];
        // 受力的：编号，力 3，力矩 3
        private int[] pushed = new int[8];
        private double[] force = new double[8 * 6];
        private int pushes;
        // 有人听撞击的：编号，质量、门槛、无接触时这一步该有的速度变化 3
        private int[] heard = new int[8];
        private double[] info = new double[8 * 5];
        private int hears;
        private final boolean globalImpact = com.gaodynasty.gdynworld.api.physics.Bodies.IMPACT.listened() || PhysicsRule.IMPACT.on();
        private final double[] impactPosition = new double[3];

        void take(BuiltinBody b) {
            boolean any = b.fx != 0 || b.fy != 0 || b.fz != 0 || b.tx != 0 || b.ty != 0 || b.tz != 0;
            // 睡着的受着一样的力就接着睡，力变了才醒
            double dx = b.fx - b.lx, dy = b.fy - b.ly, dz = b.fz - b.lz, size = b.fx * b.fx + b.fy * b.fy + b.fz * b.fz;
            double ax = b.tx - b.ltx, ay = b.ty - b.lty, az = b.tz - b.ltz;
            boolean same = dx * dx + dy * dy + dz * dz <= 1e-4 * size && ax * ax + ay * ay + az * az <= 1e-3 * size;   // 力矩差在三厘米的力臂以内
            if (!any && b.sleeping && b.lx * b.lx + b.ly * b.ly + b.lz * b.lz > 1e-6) solver.wake(b.index);
            boolean rest = any && b.sleeping && solver.asleep(b.index) && same;
            if (any && !rest) {
                if (pushes == pushed.length) {
                    pushed = Arrays.copyOf(pushed, pushes * 2);
                    force = Arrays.copyOf(force, pushes * 12);
                }
                pushed[pushes] = b.index;
                int o = pushes++ * 6;
                force[o] = b.fx; force[o+1] = b.fy; force[o+2] = b.fz;
                force[o+3] = b.tx; force[o+4] = b.ty; force[o+5] = b.tz;
                if (solver.asleep(b.index)) solver.wake(b.index);
            }
            if (any && !rest || !b.sleeping) {
                b.lx = b.fx;
                b.ly = b.fy;
                b.lz = b.fz;
                b.ltx = b.tx;
                b.lty = b.ty;
                b.ltz = b.tz;
            }
            double listen = b.listen;
            if (globalImpact) {
                double all = b.mass() * com.gaodynasty.gdynworld.api.physics.Bodies.IMPACT_SPEED;
                listen = listen > 0 ? Math.min(listen, all) : all;
            }
            if (listen > 0) {
                if (hears == heard.length) {
                    heard = Arrays.copyOf(heard, hears * 2);
                    info = Arrays.copyOf(info, hears * 10);
                }
                heard[hears] = b.index;
                int o = hears++ * 5;
                double mass = b.mass();
                info[o] = mass; info[o+1] = listen;
                info[o+2] = b.fx / mass * DT;
                info[o+3] = (b.fy / mass - b.gravity()) * DT;
                info[o+4] = b.fz / mass * DT;
            }
        }

        /** 撞之前接触点沿法线走多快。 */
        private double toward(int body, int slot, float[] before, double[] c) {
            if (slot < 0) return 0;
            double[] p = impactPosition;
            solver.position(body, p);
            double x = c[0] - p[0], y = c[1] - p[1], z = c[2] - p[2];
            int o = slot * 6;
            return (before[o] + before[o + 4] * z - before[o + 5] * y) * c[3] + (before[o + 1] + before[o + 5] * x - before[o + 3] * z) * c[4] + (before[o + 2] + before[o + 3] * y - before[o + 4] * x) * c[5];
        }

        void lead() {
            if (!claimed.compareAndSet(false, true)) return;
            long t = System.nanoTime();
            try {
                solver.wear = wear;
                solver.contactSink=contacts;
                if (solver.yielding && pairYield) solver.pairOverload = this::crushCell;
                if (solver.yielding) solver.overload = this::overload;
                float[] v = new float[6], before = new float[hears * 6];
                var slot = new it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap(hears);
                slot.defaultReturnValue(-1);
                for (int i = 0; i < hears; i++) slot.put(heard[i], i);
                double[] c = new double[6];
                for (int s = 0; s < steps; s++) {
                    for (int i = 0; i < pushes; i++) {
                        if (solver.asleep(pushed[i])) continue;
                        int o = i * 6;
                        solver.force(pushed[i], force[o], force[o + 1], force[o + 2], force[o + 3], force[o + 4], force[o + 5]);
                    }
                    for (int i = 0; i < hears; i++) {
                        solver.velocity(heard[i], v);
                        System.arraycopy(v, 0, before, i * 6, 6);
                    }
                    solver.step(DT, crew);
                    for (int k = 0; k < 5; k++) phase[k] += solver.nanos[k];
                    for (int i = 0; i < hears; i++) {
                        if (solver.asleep(heard[i])) continue;
                        solver.velocity(heard[i], v);
                        int o = i * 5;
                        double x = v[0] - before[i * 6] - info[o + 2], y = v[1] - before[i * 6 + 1] - info[o + 3], z = v[2] - before[i * 6 + 2] - info[o + 4];
                        double j = Math.sqrt(x * x + y * y + z * z) * info[o];
                        if (j < info[o + 1]) continue;
                        int other = solver.strongest(heard[i], c);
                        if (other >= 0) {
                            double closing = toward(other, slot.get(other), before, c) - toward(heard[i], i, before, c);
                            if (other == 0) {
                                int k = i*6;
                                double incoming = -(before[k]*c[3]+before[k+1]*c[4]+before[k+2]*c[5]);
                                closing = Math.min(closing, Math.max(0,incoming));
                            }
                            double applied = solver.limitedImpulse(heard[i]);
                            if (applied >= 0) {
                                // Delta-v can include other contacts, wheel suspension and joints.
                                // Use the actual summed normal impulses for this contact alone.
                                j = applied;
                                if (j < info[o + 1]) continue;
                                closing = Math.min(closing, j / info[o]);
                            }
                            impacts.add(new Impact(heard[i], other, c[0], c[1], c[2], c[3], c[4], c[5], j, closing, applied >= 0));
                        }
                    }
                }
                stepped = System.nanoTime() - t;
                if (heat) solver.rubbing(2, DT, (a, b, x, y, z, nx, ny, nz, power) -> rubs.add(new Hot(a, b, x, y, z, nx, ny, nz, power * 0.05)));
                for (int i = 0; i < strained.size(); i++) strained.get(i).solve(solver, strainedIndex.getInt(i));
                phase[5] = System.nanoTime() - t - stepped;
            } catch (Throwable e) {
                error = e;
            } finally {
                solver.restoreTerrain();
                solver.contactSink=null;
                solver.wear = null;
                solver.pairOverload = null;
                solver.overload = null;
                nanos = System.nanoTime() - t;
                crew.close();
                done.countDown();
            }
        }
    }
}

package com.gaodynasty.gdynworld.internal.physics.heat;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.internal.physics.air.Aero;
import com.gaodynasty.gdynworld.internal.physics.air.Climate;
import com.gaodynasty.gdynworld.internal.physics.space.SpaceLod;
import com.gaodynasty.gdynworld.internal.physics.backend.Backends;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import com.gaodynasty.gdynworld.internal.physics.backend.Materials;
import com.gaodynasty.gdynworld.internal.physics.damage.DamageStore;
import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** {@link Heat} 的数据和每四分之一秒一步的计算。每个维度、每个维度的隐藏世界各一张表，只有热着的格子在里面。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class HeatStore {
    private static final int EVERY = 5, MOST = 8000;
    private static final double MAX = 1400, FAINT = 2;
    private static final Direction[] SIDES = Direction.values();

    private static final class Cell {
        /** 比周围热多少，和周围多热。 */
        double t;
        final double around;
        double charred, flow;
        boolean fire;
        int told;

        Cell(double around) {
            this.around = around;
        }

        double now() {
            return around + t;
        }
    }

    private static final class Table {
        final Long2ObjectOpenHashMap<Cell> cells = new Long2ObjectOpenHashMap<>();
        /** 没什么变化就歇几步。 */
        int rest;
        @Nullable AABB hot;
        /** 没了、玩家那边还画着的。 */
        final it.unimi.dsi.fastutil.longs.LongArrayList gone = new it.unimi.dsi.fastutil.longs.LongArrayList(0);

        void remove(long at) {
            Cell c = cells.remove(at);
            if (c != null && c.told != 0) gone.add(at);
        }
    }

    private static final Map<ServerLevel, Table> TABLES = new IdentityHashMap<>();
    private static int tick;

    private HeatStore() {}

    private static @Nullable Cell cell(ServerLevel level, BlockPos pos) {
        Table t = TABLES.isEmpty() ? null : TABLES.get(level);
        return t == null ? null : t.cells.get(pos.asLong());
    }

    /** 这个维度地图上的全部凉下来，火也灭，烧黑的也不算了。 */
    public static int clear(ServerLevel level) {
        Table t = TABLES.get(level);
        if (t == null) return 0;
        long[] all = t.cells.keySet().toLongArray();
        for (long at : all) t.remove(at);
        t.hot = null;
        return all.length;
    }

    private static @Nullable Piece piece(ServerLevel level, BlockPos pos) {
        return level instanceof SpaceLevel s ? s.piece(pos) : null;
    }

    /** 没人加热时多少度。 */
    public static double around(ServerLevel level, BlockPos pos) {
        ServerLevel real = level;
        if (level instanceof SpaceLevel s) {
            real = s.owner();
            Piece p = s.piece(pos);
            if (p != null) pos = BlockPos.containing(p.body().position());
        }
        return 20 + (Math.clamp(real.getBiome(pos).value().getBaseTemperature(), -0.5, 2) - 0.8) * 25;
    }

    public static double get(ServerLevel level, BlockPos pos) {
        Cell c = cell(level, pos);
        return c == null ? around(level, pos) : c.now();
    }

    public static double charred(ServerLevel level, BlockPos pos) {
        Cell c = cell(level, pos);
        return c == null ? 0 : c.charred;
    }

    /** 还剩几成强度，凉的是 1。 */
    public static float strength(ServerLevel level, BlockPos pos, BlockState s) {
        Cell c = cell(level, pos);
        return c == null ? 1 : Thermal.strength(s, c.now(), c.charred);
    }

    /** 胀了多少，石头每度 1。 */
    public static float swell(ServerLevel level, BlockPos pos, BlockState s) {
        Cell c = cell(level, pos);
        return c == null ? 0 : (float) (c.t * Thermal.expand(s));
    }

    public static boolean any(ServerLevel level) {
        Table t = TABLES.isEmpty() ? null : TABLES.get(level);
        return t != null && !t.cells.isEmpty();
    }

    public static @Nullable AABB hot(ServerLevel level) {
        Table t = TABLES.get(level);
        return t == null ? null : t.hot;
    }

    private static @Nullable Cell make(ServerLevel level, BlockPos pos) {
        Table t = TABLES.computeIfAbsent(level, l -> new Table());
        Cell c = t.cells.get(pos.asLong());
        if (c == null) {
            if (t.cells.size() >= MOST) return null;
            t.cells.put(pos.asLong(), c = new Cell(around(level, pos)));
        }
        t.rest = 0;
        return c;
    }

    public static boolean add(ServerLevel level, BlockPos pos, double energy) {
        if (!PhysicsRule.HEAT.on() || !Double.isFinite(energy)) return false;
        BlockState s = level.getBlockState(pos);
        if (s.isAir()) return false;
        double up = energy / Thermal.capacity(s);
        if (Math.abs(up) < 0.05 && cell(level, pos) == null) return true;
        Cell c = make(level, pos);
        if (c == null) return false;
        c.t = Math.clamp(c.t + up, -200 - c.around, MAX - c.around);
        return true;
    }

    public static boolean set(ServerLevel level, BlockPos pos, double celsius) {
        if (!PhysicsRule.HEAT.on() || !Double.isFinite(celsius) || level.getBlockState(pos).isAir()) return false;
        Cell c = make(level, pos);
        if (c == null) return false;
        c.t = Math.clamp(celsius, -200, MAX) - c.around;
        return true;
    }

    /** 这一格换了东西：原来的热没了；放的是火源，或者放在火源旁边，就开始烤。 */
    public static void replaced(ServerLevel level, BlockPos pos, BlockState now) {
        Table t = TABLES.isEmpty() ? null : TABLES.get(level);
        if (t != null) t.remove(pos.asLong());
        if (now.isAir() || !PhysicsRule.HEAT.on()) return;
        if (Thermal.source(now) > 0) {
            for (Direction d : SIDES) warm(level, pos.relative(d));
            return;
        }
        for (Direction d : SIDES) {
            BlockPos p = pos.relative(d);
            if (level.isLoaded(p) && Thermal.source(level.getBlockState(p)) > 0) {
                warm(level, pos);
                return;
            }
        }
    }

    private static void warm(ServerLevel level, BlockPos pos) {
        if (cell(level, pos) != null || !level.isLoaded(pos)) return;
        BlockState s = level.getBlockState(pos);
        if (s.isAir() || !s.getFluidState().isEmpty() || Thermal.source(s) > 0) return;
        Cell c = make(level, pos);
        if (c != null) c.t = FAINT * 2;
    }

    /** 从一处搬到另一处：船断成两截。 */
    public static void moved(ServerLevel level, BlockPos from, BlockPos to) {
        Table t = TABLES.isEmpty() ? null : TABLES.get(level);
        Cell c = t == null ? null : t.cells.get(from.asLong());
        if (c != null) t.cells.put(to.asLong(), c);
    }

    /** 摩擦：两边各分一半。 */
    public static void rub(ServerLevel level, @Nullable BodyBase a, @Nullable BodyBase b, Vec3 at, Vec3 normal, double energy) {
        half(level, a, at.subtract(normal.scale(0.15)), energy / 2);
        half(level, b, at.add(normal.scale(0.15)), energy / 2);
    }

    private static void half(ServerLevel level, @Nullable BodyBase body, Vec3 at, double energy) {
        if (body == null) {
            add(level, BlockPos.containing(at), energy);
            return;
        }
        for (Piece p : body.pieces()) {
            BlockPos c = BlockPos.containing(p.pose().local(at));
            if (p.get(c).isAir()) continue;
            add(p.level(), p.at(c), energy);
            return;
        }
    }

    // ---- 每一步 ----

    @SubscribeEvent
    static void tick(ServerTickEvent.Post event) {
        if (++tick % EVERY != 0) return;
        boolean on = PhysicsRule.HEAT.on(), rooms = Climate.on();
        if (!on && !TABLES.isEmpty()) {
            for (var e : TABLES.entrySet()) tell(e.getKey(), e.getValue(), true);
            TABLES.clear();
        }
        if (on || rooms) for (ServerLevel level : event.getServer().getAllLevels()) if (!(level instanceof SpaceLevel)) bodies(level, on, rooms);
        for (var e : List.copyOf(TABLES.entrySet())) {
            Table t = e.getValue();
            if (t.cells.isEmpty()) {
                t.hot = null;
                tell(e.getKey(), t, false);
                if (tick % 200 == 0) TABLES.remove(e.getKey());
                continue;
            }
            if (t.rest > 0) t.rest--;
            else step(e.getKey(), t);
            tell(e.getKey(), t, false);
        }
    }

    @SubscribeEvent
    static void unloaded(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) TABLES.remove(level);
    }

    /** 开进火里、岩浆里的船：每步随便抽几格看看外面是什么。 */
    private static void bodies(ServerLevel level, boolean on, boolean rooms) {
        boolean lod=com.gaodynasty.gdynworld.internal.config.GdynServerConfig.idleSpaceLod();
        int period=SpaceLod.period();
        for (BodyBase b : Backends.of(level).all(level)) {
            if (b.pieces().isEmpty()) continue;
            boolean distant=lod && SpaceLod.remote(level,b);
            for (Piece p : b.pieces()) {
                boolean defer=distant && !p.air.busy && ((tick/EVERY+p.net)&(period-1))!=0;
                if (rooms) Climate.step(p,defer);
                if (defer) continue;
                int n = p.shape.strong.size();
                if (!on || n == 0) continue;
                var random = level.random;
                for (int i = 0; i < 4; i++) {
                    BlockPos c = p.sample(random);
                    if (c == null) break;
                    BlockPos out = BlockPos.containing(p.world(c));
                    if (level.isLoaded(out) && Thermal.source(level.getBlockState(out)) > 0) warm(p.level(), p.at(c));
                }
            }
        }
    }

    private static void step(ServerLevel level, Table table) {
        boolean fires = PhysicsRule.FIRE.on() && level.getGameRules().getBoolean(GameRules.RULE_DOFIRETICK), rooms = Climate.on();
        double most = 0;
        long[] keys = table.cells.keySet().toLongArray();
        List<Runnable> after = new ArrayList<>(0);
        double x0 = 1e9, y0 = 1e9, z0 = 1e9, x1 = -1e9, y1 = -1e9, z1 = -1e9;
        for (long key : keys) {
            Cell c = table.cells.get(key);
            if (c == null) continue;
            BlockPos pos = BlockPos.of(key);
            BlockState s = level.isLoaded(pos) ? level.getBlockState(pos) : null;
            if (s == null || s.isAir() || !s.getFluidState().isEmpty() && s.getCollisionShape(level, pos).isEmpty()) {
                table.remove(key);
                continue;
            }
            double now = c.now(), k = Thermal.conduct(s), cap = Thermal.capacity(s);
            Piece ship = piece(level, pos);
            boolean wet = false, air = false, exposed = false;
            Climate.Air room = null;
            for (Direction d : SIDES) {
                BlockPos p = pos.relative(d);
                if (!level.isLoaded(p)) continue;
                BlockState o = level.getBlockState(p);
                ServerLevel there = level;
                if (ship != null && o.isAir()) {   // 船外面那一格其实在世界里
                    BlockPos cell = ship.cell(p);
                    Climate.Air in = rooms ? Climate.at(ship, cell) : null;
                    if (in != null) {
                        air = true;
                        room = in;
                        in.touch(now);
                        c.flow += (in.temperature() - now) * 0.004;
                        continue;
                    }
                    there = ((SpaceLevel) level).owner();
                    p = BlockPos.containing(ship.world(cell));
                    if (!there.isLoaded(p)) continue;
                    o = there.getBlockState(p);
                    exposed = true;
                }
                double hot = Thermal.source(o);
                if (hot > 0) {
                    // 火往上烤得最厉害
                    double pull = o.getFluidState().is(FluidTags.LAVA) ? 0.02 : d == Direction.DOWN ? 0.02 : 0.008;
                    if (hot > now) c.flow += (hot - now) * pull * 25 / Math.max(12, cap);
                    if (!o.getFluidState().is(FluidTags.LAVA)) air = true;
                } else if (o.getFluidState().is(FluidTags.WATER)) wet = true;
                else if (o.isAir() || o.getCollisionShape(there, p).isEmpty()) {
                    air = true;
                    c.flow -= c.t * (0.003 + now * now * 2e-8);
                } else if (there == level) {
                    Cell n = table.cells.get(p.asLong());
                    double kn = Thermal.conduct(o);
                    if (k <= 0 || kn <= 0) continue;
                    double conduct = 2 * k * kn / (k + kn);
                    if (n == null) {
                        if (Math.abs((now - c.around) * conduct) < 0.25) continue;
                        n = make(level, p);
                        if (n == null) continue;
                    }
                    double delta = now - n.now();
                    if (delta <= 0) continue;
                    // Transfer one energy quantity, not two independently clipped temperatures.
                    // Each face contributes at most 0.15 of the temperature gap on either side.
                    double otherCap = Thermal.capacity(o);
                    double energy = delta * conduct * Math.min(cap, otherCap);
                    c.flow -= energy / cap;
                    n.flow += energy / otherCap;
                }
            }
            if (wet && c.t > 5) {
                double crack = quench(level, pos, s, now);
                c.flow -= c.t * 0.6;
                c.fire = false;
                if (now > 120) after.add(() -> {
                    if (Heat.QUENCHED.listened()) Heat.QUENCHED.emit(new Heat.Quenched(level, pos, s, now, crack));
                    if (crack > 0) DamageStore.add(level, pos, crack, 1, false);
                });
            } else if (exposed || ship == null) {
                if (level.isRainingAt(pos.above())) c.flow -= c.t * 0.05;
            }
            if (fires && !wet && Thermal.flammable(s)) burn(level, pos, s, c, now, air, room, after);
            else c.fire = false;
            if (now > 90 && ship == null) {
                x0 = Math.min(x0, pos.getX()); y0 = Math.min(y0, pos.getY()); z0 = Math.min(z0, pos.getZ());
                x1 = Math.max(x1, pos.getX() + 1); y1 = Math.max(y1, pos.getY() + 1); z1 = Math.max(z1, pos.getZ() + 1);
            }
        }
        for (var it = table.cells.values().iterator(); it.hasNext(); ) {
            Cell c = it.next();
            most = Math.max(most, Math.abs(c.flow));
            c.t = Math.clamp(c.t + c.flow, -200 - c.around, MAX - c.around);
            c.flow = 0;
            if (Math.abs(c.t) < FAINT && c.charred == 0 && !c.fire) {
                c.t = 0;
                if (c.told == 0) it.remove();
            }
        }
        table.hot = x0 > x1 ? null : new AABB(x0, y0, z0, x1, y1, z1);
        table.rest = most < 0.05 ? 7 : 0;
        after.forEach(Runnable::run);
        if (level instanceof SpaceLevel && PhysicsRule.STRESS.on() && most > 0.5) for (long key : keys) {
            Piece p = piece(level, BlockPos.of(key));
            if (p != null) p.body().stir();
        }
    }

    /** 裂几成：脆的、烫的裂得多，金属不裂。 */
    private static double quench(ServerLevel level, BlockPos pos, BlockState s, double now) {
        if (now < 250 || Materials.give(s) > 0 || Thermal.flammable(s)) return 0;
        return (now - 250) / 500 / Math.max(0.3, Math.pow(Materials.tough(s), 2));
    }

    private static void burn(ServerLevel level, BlockPos pos, BlockState s, Cell c, double now, boolean air, Climate.@Nullable Air room, List<Runnable> after) {
        if (now < Heat.IGNITE) {
            if (now < Heat.IGNITE - 60) c.fire = false;
            if (!c.fire) return;
        }
        double oxygen = room == null ? 1 : room.oxygen();
        if (!air && c.charred == 0) return;   // 包在里面的烤着，不着
        if (room != null) room.burn(oxygen > 0.3);
        boolean flames = oxygen > 0.3 && air;
        c.fire = true;
        if (flames) c.flow += Math.max(0, 720 - now) * 0.08;
        double step = 1 / (40 * Math.max(0.4, Materials.tough(s)));
        // 闷着只会慢慢焦，不会凭空烧没
        c.charred = flames ? c.charred + step : Math.max(c.charred, Math.min(0.9, c.charred + step * 0.1));
        var random = level.random;
        if (flames && random.nextInt(6) == 0) {
            BlockPos p = pos.relative(random.nextInt(3) == 0 ? Direction.UP : SIDES[random.nextInt(6)]);
            Vec3 wind = Aero.wind(level, Vec3.atCenterOf(pos));
            if (wind.lengthSqr() > 4 && random.nextBoolean()) p = pos.relative(Direction.getNearest(wind.x, wind.y, wind.z)).relative(SIDES[random.nextInt(6)]);   // 顺风烧得远
            BlockPos at = p;
            if (level.isLoaded(at) && level.getBlockState(at).isAir() && !level.isRainingAt(at)) {
                BlockState f = BaseFireBlock.getState(level, at);
                if (f.canSurvive(level, at)) after.add(() -> level.setBlock(at, f, 3));
            }
        }
        if (c.charred < 1) return;
        after.add(() -> {
            if (level.getBlockState(pos) != s) return;
            s.onCaughtFire(level, pos, Direction.UP, null);
            level.removeBlock(pos, false);
            if (Heat.BURNT.listened()) Heat.BURNT.emit(new Heat.Burnt(level, pos, s));
        });
    }

    // ---- 给客户端 ----

    /** 一百五十度往上才看得出来，六度一档；烧焦的程度十六档。 */
    private static int shown(Cell c) {
        int t = c.now() < 150 ? 0 : (int) Math.min(255, c.now() / 6), k = (int) Math.min(15, Math.ceil(c.charred * 15));
        return t << 8 | k;
    }

    private static void tell(ServerLevel level, Table table, boolean clear) {
        ServerLevel real = level instanceof SpaceLevel s ? s.owner() : level;
        List<ServerPlayer> players = real.players();
        if (players.isEmpty()) table.gone.clear();
        if (players.isEmpty() || table.cells.isEmpty() && table.gone.isEmpty()) return;
        boolean all = tick % 100 == 0;
        var at = new it.unimi.dsi.fastutil.longs.LongArrayList();
        var much = new it.unimi.dsi.fastutil.shorts.ShortArrayList();
        for (var e : table.cells.long2ObjectEntrySet()) {
            Cell c = e.getValue();
            int now = clear ? 0 : shown(c);
            boolean differs = Math.abs((now >> 8) - (c.told >> 8)) > 3 || (now & 255) != (c.told & 255) || now == 0 != (c.told == 0);
            if (!differs && !(all && now != 0)) continue;
            c.told = now;
            at.add(e.getLongKey());
            much.add((short) now);
        }
        for (long g : table.gone) if (!table.cells.containsKey(g)) {
            at.add(g);
            much.add((short) 0);
        }
        table.gone.clear();
        if (at.isEmpty()) return;
        for (ServerPlayer p : players) {
            var a = new it.unimi.dsi.fastutil.longs.LongArrayList();
            var m = new it.unimi.dsi.fastutil.shorts.ShortArrayList();
            for (int i = 0; i < at.size(); i++) {
                BlockPos b = BlockPos.of(at.getLong(i));
                Piece ship = piece(level, b);
                Vec3 v = ship == null ? Vec3.atCenterOf(b) : ship.body().position();
                if (v.distanceToSqr(p.position()) > 128 * 128) continue;
                a.add(at.getLong(i));
                m.add(much.getShort(i));
            }
            if (!a.isEmpty()) PacketDistributor.sendToPlayer(p, new HeatPayload(a.toLongArray(), m.toShortArray()));
        }
    }
}

package com.gaodynasty.gdynworld.internal.physics.air;

import com.gaodynasty.gdynworld.api.physics.AirRoom;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.api.physics.Gas;
import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import com.gaodynasty.gdynworld.internal.physics.space.PieceSync;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** 一片方块里的房间现在各有多少水、多少气。只在主线程用，找房间在后台。 */
public final class PieceAir implements AirView {
    static final double G = 19.62, DT = 0.05;

    final Piece piece;
    @Nullable AirMap map;
    /** 各间的水、水面、气。 */
    double[] water = {}, level = {}, amount = {};
    Gas[] gas = {};
    /** 开了气室规则才算的（{@link Climate}）：多少度、几格常压的空气、氧气几成、攒了多少可燃的烟。 */
    double[] warm = {}, air = {}, oxygen = {}, fuel = {};
    /** 正在进水、漏气，睡着也要接着算。 */
    public boolean busy;
    boolean calmClimate;
    int deferredClimate;
    private boolean wet;

    private int version = -1, up = 2;
    private long wait;
    private @Nullable CompletableFuture<AirMap> making;
    private int makingVersion;
    /** 存档里读出来、还没找到房间的。 */
    private @Nullable ListTag saved;

    public PieceAir(Piece piece) {
        this.piece = piece;
    }

    @Override public Pose pose() { return piece.pose(); }
    @Override public Vec3 middle() { return piece.body().position(); }
    @Override public double radius() { return piece.body().radius(); }
    @Override public @Nullable AirMap map() { return map; }
    @Override public double surface(int room) { return level[room]; }

    void wet(boolean on) {
        if (on == wet) return;
        wet = on;
        AirView.wet(piece.body().level(), this, on);
    }

    public void close() {
        wet(false);
    }

    /** 方块变了、翻了个面就重找；改得再勤也隔几刻才找一次。找好了换上。返回换了没有。 */
    public boolean refresh(long now, Consumer<Bodies.Leak> opened) {
        if (making != null) {
            if (!making.isDone() && !com.gaodynasty.gdynworld.internal.testing.TestMode.ON) return false;   // 测试里时间跑得快，等它算完结果才稳
            AirMap next = making.join();
            making = null;
            version = makingVersion;
            swap(next, opened);
            return true;
        }
        int want = side();
        if (version == piece.shape.version && want == up || now < wait || piece.shape.empty()) return false;
        wait = now + 5;
        up = want;
        makingVersion = piece.shape.version;
        var source = AirMap.Source.of(piece.shape, up, map);
        making = Workers.async(() -> AirMap.build(source));
        return false;
    }

    /** 哪根轴最朝上。差得多了才换，不会在两个之间来回跳。 */
    // A stationary hull can still leak, change shape or receive a completed room build.
    // Only memoize the six-axis test, including the hysteresis input.
    private Pose lastPose;
    private int lastUp, lastSide;
    private int side() {
        Pose p = pose();
        if (lastPose == p && lastUp == up) return lastSide;
        double best = 0;
        int out = up;
        for (int d = 0; d < 6; d++) {
            double s = (d & 1) == 0 ? 1 : -1, y = p.rotate(new Vec3(d / 2 == 0 ? s : 0, d / 2 == 1 ? s : 0, d / 2 == 2 ? s : 0)).y + (d == up ? 0.1 : 0);
            if (y <= best) continue;
            best = y;
            out = d;
        }
        lastPose = p;
        lastUp = up;
        lastSide = out;
        return out;
    }

    /** 水和气按格子分到新房间里；没围住的就流掉了。 */
    private void swap(AirMap next, Consumer<Bodies.Leak> opened) {
        calmClimate=false;
        deferredClimate=0;
        AirMap old = map;
        int n = next.rooms.size();
        double[] w = new double[n], a = new double[n], l = new double[n];
        Gas[] g = new Gas[n];
        double[] warm = new double[n], air = new double[n], oxygen = new double[n], fuel = new double[n], share = new double[n];
        double around = com.gaodynasty.gdynworld.internal.physics.heat.HeatStore.around(piece.level(), piece.at(BlockPos.ZERO)), out = Aero.thin(piece.body().level(), piece.body().position().y);
        boolean rules = Climate.on();
        java.util.Arrays.fill(l, Double.NEGATIVE_INFINITY);
        if (old != null) for (int r = 0; r < old.rooms.size(); r++) {
            var room = old.rooms.get(r);
            int cells = room.cells.length / 3, open = 0;
            boolean full = water[r] > 0 || amount[r] > 0, sealed = room.mouths.isEmpty();
            if (!full && !sealed && !rules) continue;
            Vec3 at = null;
            for (int i = 0; i < cells; i++) {
                int x = room.cells[i * 3], y = room.cells[i * 3 + 1], z = room.cells[i * 3 + 2], to = next.at(x, y, z);
                if (to < 0 || !next.rooms.get(to).mouths.isEmpty()) open++;
                if (to < 0) {
                    if (at == null) at = new Vec3(x + 0.5, y + 0.5, z + 0.5);
                    continue;
                }
                w[to] += water[r] / cells;
                double each = room.volume / cells;
                share[to] += each;
                warm[to] += this.warm[r] * each;
                air[to] += this.air[r] / cells;
                oxygen[to] += this.oxygen[r] * each;
                fuel[to] += this.fuel[r] * each;
                if (amount[r] > 0 && (g[to] == null || g[to].equals(gas[r]))) {
                    g[to] = gas[r];
                    a[to] += amount[r] / cells;
                }
            }
            // 口子在哪：格子没了的地方，或者新房间往外通的那几格中间
            if (at == null && sealed && open > 0) {
                double sum = 0;
                Vec3 mid = Vec3.ZERO;
                for (int i = 0; i < cells && sum == 0; i++) {
                    int to = next.at(room.cells[i * 3], room.cells[i * 3 + 1], room.cells[i * 3 + 2]);
                    if (to >= 0) for (var m : next.rooms.get(to).mouths) {
                        mid = mid.add(new Vec3(m.x(), m.y(), m.z()).scale(m.area()));
                        sum += m.area();
                    }
                }
                if (sum > 0) at = mid.scale(1 / sum);
            }
            if (sealed && open * 2 > cells) opened.accept(new Bodies.Leak(piece.body(), pose().world(at != null ? at : room.center), room.volume, gas[r], amount[r],
                    rules ? this.warm[r] : around, rules ? Climate.pressure(this, r) - out : 0, this.oxygen[r], this.fuel[r]));
        }
        if (saved != null) for (Tag tag : saved) {
            var t = (CompoundTag) tag;
            BlockPos c = BlockPos.of(t.getLong("at"));
            int r = next.at(c.getX(), c.getY(), c.getZ());
            if (r < 0) continue;
            w[r] += t.getDouble("water");
            if (t.contains("air")) {
                double v = share[r] = next.rooms.get(r).volume;
                warm[r] = t.getDouble("warm") * v;
                air[r] = t.getDouble("air");
                oxygen[r] = t.getDouble("oxygen") * v;
                fuel[r] = t.getDouble("fuel") * v;
            }
            if (!t.contains("gas")) continue;
            g[r] = new Gas(t.getString("gas"), t.getDouble("lift"), t.getDouble("leak"));
            a[r] += t.getDouble("amount");
        }
        saved = null;
        for (int r = 0; r < n; r++) {
            w[r] = Math.min(w[r], next.rooms.get(r).volume);
            a[r] = Math.min(a[r], next.rooms.get(r).capacity);
            if (a[r] <= 0) g[r] = null;
            // 新围进来的那部分是外面的空气
            double v = next.rooms.get(r).volume;
            // 一直关着的房间里拆掉、烧掉一块东西，不会多出外面的新鲜空气
            if (share[r] > 0 && next.rooms.get(r).mouths.isEmpty()) {
                air[r] *= Math.max(1, v / share[r]);
                warm[r] /= share[r];
                oxygen[r] /= share[r];
                fuel[r] /= share[r];
                continue;
            }
            double more = Math.max(0, v - share[r]), all = share[r] + more;
            warm[r] = (warm[r] + around * more) / all;
            air[r] += out * more * 293 / (around + 273);
            oxygen[r] = (oxygen[r] + more) / all;
            fuel[r] /= all;
        }
        this.warm = warm;
        this.air = air;
        this.oxygen = oxygen;
        this.fuel = fuel;
        map = next;
        water = w;
        level = l;
        amount = a;
        gas = g;
        busy = true;
        changed = true;
        piece.airChanged();
    }

    public void save(CompoundTag out) {
        if (map == null) {
            if (saved != null) out.put("air", saved.copy());
            return;
        }
        var list = new ListTag();
        for (int r = 0; r < water.length; r++) {
            boolean kept = Climate.on() && map.rooms.get(r).mouths.isEmpty();
            if (water[r] < 0.01 && amount[r] < 0.01 && !kept) continue;
            int[] c = map.rooms.get(r).cells;
            var t = new CompoundTag();
            t.putLong("at", BlockPos.asLong(c[0], c[1], c[2]));
            t.putDouble("water", water[r]);
            if (kept) {
                t.putDouble("warm", warm[r]);
                t.putDouble("air", air[r]);
                t.putDouble("oxygen", oxygen[r]);
                t.putDouble("fuel", fuel[r]);
            }
            if (gas[r] != null) {
                t.putString("gas", gas[r].id());
                t.putDouble("lift", gas[r].lift());
                t.putDouble("leak", gas[r].leak());
                t.putDouble("amount", amount[r]);
            }
            list.add(t);
        }
        if (!list.isEmpty()) out.put("air", list);
    }

    public void load(CompoundTag t) {
        if (t.contains("air")) saved = t.getList("air", Tag.TAG_COMPOUND);
    }

    // ---- 给客户端 ----

    private boolean changed;
    private boolean waterDirty = true;
    void waterChanged() { waterDirty = true; piece.airChanged(); }
    private double[] told = {};

    /** 房间里的水变了，没变是 null。 */
    public @Nullable PieceSync.Air delta() {
        if (map == null || map.rooms.isEmpty() && told.length == 0) return null;
        if (!changed && !waterDirty && com.gaodynasty.gdynworld.internal.config.GdynServerConfig.reactiveOptimization()) return null;
        waterDirty = false;
        boolean any = changed || told.length != water.length;
        for (int r = 0; !any && r < told.length; r++) any = Math.abs(told[r] - water[r]) > 0.004 * map.rooms.get(r).volume + 0.02 || told[r] > 0 != water[r] > 0;
        if (!any) return null;
        changed = false;
        return now();
    }

    public @Nullable PieceSync.Air now() {
        if (map == null || map.rooms.isEmpty() && told.length == 0) return null;
        told = water.clone();
        long[] at = new long[water.length];
        float[] w = new float[water.length];
        for (int r = 0; r < at.length; r++) {
            int[] c = map.rooms.get(r).cells;
            at[r] = BlockPos.asLong(c[0], c[1], c[2]);
            w[r] = (float) water[r];
        }
        return new PieceSync.Air(piece.net, map.up, at, w);
    }

    // ---- 接口 ----

    public void rooms(List<AirRoom> out) {
        if (map != null) for (int r = 0; r < water.length; r++) out.add(new View(map, r));
    }

    private final class View implements AirRoom {
        final AirMap of;
        final int r;
        final AirMap.Room room;

        View(AirMap of, int r) {
            this.of = of;
            this.r = r;
            room = of.rooms.get(r);
        }

        private boolean live() {
            return map == of && !piece.closed();
        }

        @Override public double volume() { return room.volume; }
        @Override public Vec3 center() { return pose().world(room.center); }
        @Override public boolean sealed() { return room.mouths.isEmpty(); }
        @Override public double water() { return live() ? water[r] : 0; }
        @Override public double capacity() { return room.capacity; }
        @Override public double amount() { return live() ? amount[r] : 0; }
        @Override public @Nullable Gas gas() { return live() ? gas[r] : null; }

        private boolean rules() {
            return live() && Climate.on();
        }

        @Override public double temperature() {
            return rules() ? warm[r] : com.gaodynasty.gdynworld.internal.physics.heat.HeatStore.around(piece.level(), piece.at(BlockPos.ZERO));
        }

        @Override public double pressure() {
            return rules() ? Climate.pressure(PieceAir.this, r) : Aero.thin(piece.body().level(), center().y);
        }

        @Override public double oxygen() { return rules() ? oxygen[r] : 1; }
        @Override public double fuel() { return rules() ? fuel[r] : 0; }

        @Override public void heat(double degrees) {
            calmClimate=false;
            if (rules() && Double.isFinite(degrees)) warm[r] = Math.clamp(warm[r] + degrees, -200, 1400);
        }

        @Override public double pumpAir(double cells) {
            calmClimate=false;
            if (!rules() || !Double.isFinite(cells)) return 0;
            double was = air[r];
            air[r] = Math.max(0, was + cells);
            if (cells > 0) oxygen[r] = (oxygen[r] * was + cells) / Math.max(1e-6, air[r]);
            return air[r] - was;
        }

        @Override public boolean contains(Vec3 world) {
            Vec3 l = pose().local(world);
            return of.at(l.x, l.y, l.z) == r;
        }

        @Override public double pump(double cells) {
            if (!live() || !Double.isFinite(cells)) return 0;
            double was = water[r];
            water[r] = Math.clamp(was + cells, 0, room.volume);
            if (was != water[r]) waterChanged();
            busy = true;
            return water[r] - was;
        }

        @Override public double fill(Gas g, double cells) {
            if (!live() || !(cells > 0) || gas[r] != null && !gas[r].equals(g)) return 0;
            double add = Math.min(cells, room.capacity - amount[r]);
            if (add <= 0) return 0;
            gas[r] = g;
            amount[r] += add;
            busy = true;
            return add;
        }

        @Override public double vent(double cells) {
            if (!live() || !(cells > 0)) return 0;
            double out = Math.min(cells, amount[r]);
            amount[r] -= out;
            if (amount[r] <= 1e-6) gas[r] = null;
            busy = true;
            return out;
        }
    }
}

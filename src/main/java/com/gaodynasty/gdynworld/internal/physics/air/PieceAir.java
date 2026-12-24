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
    /** 正在进水、漏气，睡着也要接着算。 */
    public boolean busy;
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
            if (!making.isDone()) return false;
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
    private int side() {
        Pose p = pose();
        double best = 0;
        int out = up;
        for (int d = 0; d < 6; d++) {
            double s = (d & 1) == 0 ? 1 : -1, y = p.rotate(new Vec3(d / 2 == 0 ? s : 0, d / 2 == 1 ? s : 0, d / 2 == 2 ? s : 0)).y + (d == up ? 0.1 : 0);
            if (y <= best) continue;
            best = y;
            out = d;
        }
        return out;
    }

    /** 水和气按格子分到新房间里；没围住的就流掉了。 */
    private void swap(AirMap next, Consumer<Bodies.Leak> opened) {
        AirMap old = map;
        int n = next.rooms.size();
        double[] w = new double[n], a = new double[n], l = new double[n];
        Gas[] g = new Gas[n];
        java.util.Arrays.fill(l, Double.NEGATIVE_INFINITY);
        if (old != null) for (int r = 0; r < old.rooms.size(); r++) {
            var room = old.rooms.get(r);
            int cells = room.cells.length / 3, open = 0;
            boolean full = water[r] > 0 || amount[r] > 0, sealed = room.mouths.isEmpty();
            if (!full && !sealed) continue;
            Vec3 at = null;
            for (int i = 0; i < cells; i++) {
                int x = room.cells[i * 3], y = room.cells[i * 3 + 1], z = room.cells[i * 3 + 2], to = next.at(x, y, z);
                if (to < 0 || !next.rooms.get(to).mouths.isEmpty()) open++;
                if (to < 0) {
                    if (at == null) at = new Vec3(x + 0.5, y + 0.5, z + 0.5);
                    continue;
                }
                w[to] += water[r] / cells;
                if (amount[r] > 0 && (g[to] == null || g[to].equals(gas[r]))) {
                    g[to] = gas[r];
                    a[to] += amount[r] / cells;
                }
            }
            if (sealed && open * 2 > cells) opened.accept(new Bodies.Leak(piece.body(), pose().world(at != null ? at : room.center), room.volume, gas[r], amount[r]));
        }
        if (saved != null) for (Tag tag : saved) {
            var t = (CompoundTag) tag;
            BlockPos c = BlockPos.of(t.getLong("at"));
            int r = next.at(c.getX(), c.getY(), c.getZ());
            if (r < 0) continue;
            w[r] += t.getDouble("water");
            if (!t.contains("gas")) continue;
            g[r] = new Gas(t.getString("gas"), t.getDouble("lift"), t.getDouble("leak"));
            a[r] += t.getDouble("amount");
        }
        saved = null;
        for (int r = 0; r < n; r++) {
            w[r] = Math.min(w[r], next.rooms.get(r).volume);
            a[r] = Math.min(a[r], next.rooms.get(r).capacity);
            if (a[r] <= 0) g[r] = null;
        }
        map = next;
        water = w;
        level = l;
        amount = a;
        gas = g;
        busy = true;
        changed = true;
    }

    public void save(CompoundTag out) {
        if (map == null) {
            if (saved != null) out.put("air", saved.copy());
            return;
        }
        var list = new ListTag();
        for (int r = 0; r < water.length; r++) {
            if (water[r] < 0.01 && amount[r] < 0.01) continue;
            int[] c = map.rooms.get(r).cells;
            var t = new CompoundTag();
            t.putLong("at", BlockPos.asLong(c[0], c[1], c[2]));
            t.putDouble("water", water[r]);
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
    private double[] told = {};

    /** 房间里的水变了，没变是 null。 */
    public @Nullable PieceSync.Air delta() {
        if (map == null || map.rooms.isEmpty() && told.length == 0) return null;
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

        @Override public boolean contains(Vec3 world) {
            Vec3 l = pose().local(world);
            return of.at(l.x, l.y, l.z) == r;
        }

        @Override public double pump(double cells) {
            if (!live() || !Double.isFinite(cells)) return 0;
            double was = water[r];
            water[r] = Math.clamp(was + cells, 0, room.volume);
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

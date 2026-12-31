package com.gaodynasty.gdynworld.internal.physics.air;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 一个物体受的水和空气的力：排开的水、灌进来的水、气囊的提升、划水的阻力。每刻一次，花的时间只和归好的堆数有关。
 * 房间一律先当成排水，灌进来的水再把重量加回去，所以灌满了自然抵消。
 */
public final class Buoyancy {
    /** 在哪受了多大的力，算结构撑不撑得住。 */
    public interface Press {
        void at(Vec3 world, Vec3 force);
    }

    private final BodyBase body;
    private @Nullable Waters waters;
    private List<Colliders.Box> boxes = List.of();
    private List<AirMap.Lump> model = List.of();
    /** 上次算出来的合力、合力矩，和灌进来的水多重。 */
    public double fx, fy, fz, tx, ty, tz, ballast;
    private double cx, cy, cz, vx, vy, vz, wx, wy, wz, g;

    private final Aero aero;
    private boolean immersed, touching;
    private double slam, tension, area, entry, px, py, pz;
    public double waterImpulse;
    public Vec3 waterPoint = Vec3.ZERO;

    /** 一份力算完了还没加上去，外面可以改。{@code which} 0 是水，1 是空气；{@code v} 是合力和合力矩。 */
    public interface Edit {
        void edit(int which, double[] v);
    }

    public @Nullable Edit edit;

    public Buoyancy(BodyBase body) {
        this.body = body;
        aero = new Aero(body);
    }

    public boolean busy() {
        for (Piece p : body.pieces()) if (p.air.busy) return true;
        return false;
    }

    /** 模型零件没有房间，按盒子排水。 */
    private void model() {
        var now = body.shape().boxes();
        if (now == boxes) return;
        boxes = now;
        List<AirMap.Lump> out = new ArrayList<>();
        for (var b : now) {
            Vec3 s = b.size();
            int nx = parts(s.x), ny = parts(s.y), nz = parts(s.z), n = nx * ny * nz;
            double half = Math.max(0.1, Math.min(s.x / nx, Math.min(s.y / ny, s.z / nz)) / 2);
            for (int i = 0; i < nx; i++) for (int j = 0; j < ny; j++) for (int k = 0; k < nz; k++) {
                Vec3 p = b.local().world(new Vec3(((i + 0.5) / nx - 0.5) * s.x, ((j + 0.5) / ny - 0.5) * s.y, ((k + 0.5) / nz - 0.5) * s.z));
                out.add(new AirMap.Lump(p.x, p.y, p.z, b.volume() / n, half, null));
            }
        }
        model = List.copyOf(out);
    }

    private static int parts(double s) {
        return Math.clamp((int) Math.ceil(s / 1.5), 1, 6);
    }

    /** {@code press} 是 null 就不管结构。返回有没有力。 */
    public boolean compute(@Nullable Press press) {
        fx = fy = fz = tx = ty = tz = ballast = 0;
        double weight = GdynServerConfig.waterWeight();
        g = body.gravity();
        waters = weight > 0 ? Waters.of(body.level(), body.bounds()) : null;
        waterImpulse = area = entry = px = py = pz = 0;
        touching = false;
        slam = waters == null ? 0 : GdynServerConfig.waterSlam();
        tension = waters == null ? 0 : GdynServerConfig.surfaceTension();
        boolean calm = waters == null;
        if (calm) immersed = false;
        if (calm && !busy() && !hasHeldAir()) {
            for (Piece p : body.pieces()) p.air.wet(false);
            return aero(press);
        }
        double rho = weight * (waters == null ? 1 : waters.density);
        Vec3 c = body.center(), v = body.velocity(), w = body.spin();
        cx = c.x; cy = c.y; cz = c.z;
        vx = v.x; vy = v.y; vz = v.z;
        wx = w.x; wy = w.y; wz = w.z;
        if (waters != null) {
            model();
            if (!model.isEmpty()) lumps(model, body.pose(), rho, null);
        }
        for (Piece p : body.pieces()) {
            var a = p.air;
            a.busy = false;
            if (a.map == null) continue;
            var pose = p.pose();
            boolean wet = false;
            if (waters != null) {
                wet = lumps(a.map.hull, pose, rho, press);
                for (var r : a.map.rooms) wet |= lumps(r.lumps, pose, rho, press);
            }
            for (int r = 0; r < a.water.length; r++) room(a, r, pose, rho, press);
            a.wet(wet && !a.map.rooms.isEmpty());
        }
        if (area > 0) {
            double down = -vy;
            double surface = tension * 4 * Math.sqrt(area) * Math.clamp(1 - Math.abs(vy)/4,0,1);
            surface = Math.min(surface, body.mass() * (g + Math.max(0, down)*20));
            if (!immersed && down > 10 && entry > 0) {
                // A shallow impact can redirect part of the horizontal momentum.
                double shallow = Math.clamp(Math.hypot(vx,vz) / down - 2,0,3) / 3;
                double cap = body.mass() * down * (.9 + .35 * shallow);
                waterImpulse = Math.max(0, Math.min(cap - Math.max(0,fy)*.05, entry * .05));
            }
            if (surface > 0 || waterImpulse > 0) {
                waterPoint = new Vec3(px/area,py/area,pz/area);
                double force = surface + waterImpulse*20;
                add(waterPoint.x,waterPoint.y,waterPoint.z,0,force,0);
                if (press != null) press.at(waterPoint, new Vec3(0,force,0));
            }
        }
        immersed = touching;
        if (edit != null && (fx != 0 || fy != 0 || fz != 0)) {
            double[] f = {fx, fy, fz, tx, ty, tz};
            edit.edit(0, f);
            fx = f[0]; fy = f[1]; fz = f[2]; tx = f[3]; ty = f[4]; tz = f[5];
        }
        return aero(press) || ballast != 0;
    }

    private boolean aero(@Nullable Press press) {
        aero.compute(waters, press);
        if (edit == null) {
            fx += aero.fx; fy += aero.fy; fz += aero.fz;
            tx += aero.tx; ty += aero.ty; tz += aero.tz;
            return fx != 0 || fy != 0 || fz != 0 || tx != 0 || ty != 0 || tz != 0;
        }
        double[] f = {aero.fx, aero.fy, aero.fz, aero.tx, aero.ty, aero.tz};
        if (edit != null && (f[0] != 0 || f[1] != 0 || f[2] != 0 || f[3] != 0 || f[4] != 0 || f[5] != 0)) edit.edit(1, f);
        fx += f[0];
        fy += f[1];
        fz += f[2];
        tx += f[3];
        ty += f[4];
        tz += f[5];
        return fx != 0 || fy != 0 || fz != 0 || tx != 0 || ty != 0 || tz != 0;
    }

    private boolean hasHeldAir() {
        var pieces = body.pieces();
        for (int i = 0; i < pieces.size(); i++) {
            PieceAir air = pieces.get(i).air;
            if (air.map != null && holds(air)) return true;
        }
        return false;
    }

    private static boolean holds(PieceAir a) {
        for (double w : a.water) if (w > 0) return true;
        for (double w : a.amount) if (w > 0) return true;
        return false;
    }

    private void add(double x, double y, double z, double a, double b, double c) {
        fx += a;
        fy += b;
        fz += c;
        double rx = x - cx, ry = y - cy, rz = z - cz;
        tx += ry * c - rz * b;
        ty += rz * a - rx * c;
        tz += rx * b - ry * a;
    }

    private boolean lumps(List<AirMap.Lump> list, Colliders.Pose pose, double rho, @Nullable Press press) {
        Vec3 o = pose.position(), ex = pose.rotate(new Vec3(1, 0, 0)), ey = pose.rotate(new Vec3(0, 1, 0)), ez = pose.rotate(new Vec3(0, 0, 1));
        boolean any = false;
        for (int i = 0; i < list.size(); i++) {
            var l = list.get(i);
            double x = o.x + ex.x * l.x() + ey.x * l.y() + ez.x * l.z(), z = o.z + ex.z * l.x() + ey.z * l.y() + ez.z * l.z(), h = waters.at(x, z);
            if (Double.isNaN(h)) continue;
            double y = o.y + ex.y * l.x() + ey.y * l.y() + ez.y * l.z(), in = (h - y + l.half()) / (2 * l.half());
            if (in <= 0) continue;
            any = true;
            double m = rho * l.volume() * Math.min(1, in);
            double ax = vx + wy * (z - cz) - wz * (y - cy), ay = vy + wz * (x - cx) - wx * (z - cz), az = vz + wx * (y - cy) - wy * (x - cx);
            if ((slam > 0 || tension > 0) && waters.water(x,z)) {
                touching = true;
                double thickness = 2*l.half(), depth = in*thickness;
                if (in < 1 || !immersed && depth <= Math.max(0,-ay)*.05 + .05) {
                    double patch = l.volume()/thickness;
                    area += patch;
                    px += x*patch; py += h*patch; pz += z*patch;
                    if (ay < -10) entry += .5 * slam * rho * patch * ay * ay;
                }
            }
            double fast = Math.min(6, 0.12 * Math.sqrt(ax * ax + ay * ay + az * az));
            double a = -m * (0.25 + fast) * ax, b = m * (g - (2.5 + fast) * ay), c = -m * (0.25 + fast) * az;
            add(x, y, z, a, b, c);
            double spin = m * l.half() * l.half();   // 转着搅水
            tx -= spin * wx;
            ty -= spin * wy;
            tz -= spin * wz;
            if (press != null && l.anchor() != null) press.at(pose.world(l.anchor()), new Vec3(a, b, c));
        }
        return any;
    }

    private static final int BINS = 128;
    private final double[] bin = new double[BINS], bx = new double[BINS], bz = new double[BINS];

    private void room(PieceAir air, int r, Colliders.Pose pose, double rho, @Nullable Press press) {
        AirMap.Room room = air.map.rooms.get(r);
        double level = Double.NEGATIVE_INFINITY, area = Math.max(1, room.volume / 3), wx = 0, wy = 0, wz = 0;
        if (air.water[r] > 1e-3) {
            // 按世界的上下把格子分层，从最低的灌起
            double low = Double.MAX_VALUE, high = -Double.MAX_VALUE;
            Vec3 o = pose.position(), ex = pose.rotate(new Vec3(1, 0, 0)), ey = pose.rotate(new Vec3(0, 1, 0)), ez = pose.rotate(new Vec3(0, 0, 1));
            int n = room.cells.length / 3, skip = Math.max(1, n / 1500);
            for (int i = 0; i < n; i += skip) {
                double y = o.y + ex.y * (room.cells[i * 3] + 0.5) + ey.y * (room.cells[i * 3 + 1] + 0.5) + ez.y * (room.cells[i * 3 + 2] + 0.5);
                low = Math.min(low, y);
                high = Math.max(high, y);
            }
            low -= 0.5;
            high += 0.5;
            double size = Math.max(0.05, (high - low) / BINS);
            java.util.Arrays.fill(bin, 0);
            java.util.Arrays.fill(bx, 0);
            java.util.Arrays.fill(bz, 0);
            int parts = Math.max(1, (int) Math.ceil(1 / size));
            double each = room.volume / ((n + skip - 1) / skip) / parts;
            for (int i = 0; i < n; i += skip) {
                double a = room.cells[i * 3] + 0.5, b = room.cells[i * 3 + 1] + 0.5, c = room.cells[i * 3 + 2] + 0.5;
                double y = o.y + ex.y * a + ey.y * b + ez.y * c, x = o.x + ex.x * a + ey.x * b + ez.x * c, z = o.z + ex.z * a + ey.z * b + ez.z * c;
                int from = Math.max(0, (int) ((y - 0.5 - low) / size));
                for (int k = 0; k < parts; k++) {
                    int at = Math.min(BINS - 1, from + k);
                    bin[at] += each;
                    bx[at] += each * x;
                    bz[at] += each * z;
                }
            }
            double left = air.water[r];
            level = high;
            for (int k = 0; k < BINS; k++) {
                double take = Math.min(left, bin[k]), f = bin[k] > 0 ? take / bin[k] : 0;
                wx += bx[k] * f;
                wy += take * (low + (k + 0.5) * size);
                wz += bz[k] * f;
                left -= take;
                if (left > 1e-9) continue;
                level = low + (k + f) * size;
                area = Math.max(1, bin[k] / size);
                break;
            }
            double in = air.water[r], m = rho * in;
            wx /= in;
            wy /= in;
            wz /= in;
            ballast += m;
            // 重量由质量变大带来，这里只补偏心
            tx += (wz - cz) * m * g;
            tz -= (wx - cx) * m * g;
            if (press != null) press.at(pose.world(room.floor), new Vec3(0, -m * g, 0));
        }
        air.level[r] = level;
        flow(air, r, room, pose, level, area);
        if (air.amount[r] > 0) lift(air, r, room, pose, press);
    }

    /** 从口子进出水：两边水位差多少，流多快。 */
    private void flow(PieceAir air, int r, AirMap.Room room, Colliders.Pose pose, double level, double area) {
        if (room.mouths.isEmpty() || waters == null && !(air.water[r] > 0)) return;
        double in = 0, most = 0;
        boolean vent = false;
        for (var m : room.mouths) {
            Vec3 p = pose.world(new Vec3(m.x(), m.y(), m.z()));
            double h = waters == null ? Double.NaN : waters.at(p.x, p.z), out = Double.isNaN(h) ? 0 : Math.max(0, h - p.y), own = Math.max(0, level - p.y);
            vent |= out <= 0;
            double d = out - own;
            if (Math.abs(d) < 0.01) continue;
            most = Math.max(most, Math.abs(d));
            in += Math.signum(d) * m.area() * Math.sqrt(2 * PieceAir.G * Math.abs(d)) * PieceAir.DT;
        }
        if (in > 0 && !vent) in *= 0.25;   // 气没处走，咕嘟咕嘟地换
        in = Math.clamp(in, -most * area * 0.5, most * area * 0.5);
        double was = air.water[r];
        air.water[r] = Math.clamp(was + in, 0, room.volume);
        if (air.water[r] != was) air.waterChanged();
        if (Math.abs(air.water[r] - was) > 1e-4) air.busy = true;
        if (air.amount[r] > room.volume - air.water[r]) air.amount[r] = Math.max(0, room.volume - air.water[r]);
    }

    private void lift(PieceAir air, int r, AirMap.Room room, Colliders.Pose pose, @Nullable Press press) {
        var gas = air.gas[r];
        double left = air.amount[r], x = 0, y = 0, z = 0;
        for (int k = 0; k < room.layers.length && left > 0; k++) {
            double take = Math.min(left, room.layers[k]);
            x += take * room.layerCenters[k].x;
            y += take * room.layerCenters[k].y;
            z += take * room.layerCenters[k].z;
            left -= take;
        }
        double n = air.amount[r];
        Vec3 at = pose.world(new Vec3(x / n, y / n, z / n));
        double thin = Aero.thin(body.level(), at.y), up = n * gas.lift() * thin * g;
        // 气囊不会一直晃；升得快时的阻力在 Aero 里
        Vec3 wind = Aero.wind(body.level(), at);
        double ax = vx - wind.x + wy * (at.z - cz) - wz * (at.y - cy), ay = vy - wind.y + wz * (at.x - cx) - wx * (at.z - cz), az = vz - wind.z + wx * (at.y - cy) - wy * (at.x - cx);
        double drag = room.capacity * 0.05 * thin;
        add(at.x, at.y, at.z, -drag * ax, up - drag * ay, -drag * az);
        if (press != null) press.at(pose.world(room.roof), new Vec3(-drag * ax, up - drag * ay, -drag * az));
        air.amount[r] -= n * gas.leak() * PieceAir.DT;
        if (air.amount[r] < 1e-3) {
            air.amount[r] = 0;
            air.gas[r] = null;
        }
        if (gas.leak() > 0) air.busy = true;
    }
}

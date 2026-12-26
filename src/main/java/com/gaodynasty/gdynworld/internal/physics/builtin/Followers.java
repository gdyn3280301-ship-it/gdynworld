package com.gaodynasty.gdynworld.internal.physics.builtin;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Physics;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyRay;
import com.gaodynasty.gdynworld.internal.physics.solver.Shape;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 刚体附近的生物在求解器里的替身：一个不转的盒子，每刻追到生物的位置，路上推开东西（推得动多重看 {@code gdynworld:mass}），
 * 站着的把体重压在脚下。生物自己怎么被挡、被带、被推开归 {@code movement}，这里只管生物对刚体的作用。
 */
final class Followers {
    /** 比真身宽一圈：真身贴着刚体就停了，靠这一圈才推得动。 */
    private static final double SKIN = 0.06;
    /** 脚下抬高一点，站着时不和脚下的东西较劲。 */
    private static final double FOOT = 0.12;
    private static final double MAX_SPEED = 12;

    private static final class Ghost {
        int index;
        double width, height, mass, feet, rise, fall;
        /** 玩家现在的竖直速度（格/刻）：位置晚两三刻才报来，托着的这段时间自己推算。 */
        double speed;
        int tracked, at;
        final double[] past = new double[3];
        boolean seen;
        /** 还能当踩着的刻数：板子往下沉时原版会有一两刻说没着地。 */
        int standing;
    }

    private final BuiltinWorld world;
    private final Map<Entity, Ghost> ghosts = new IdentityHashMap<>();
    private final int[][] found = {new int[64], new int[128]};
    private final float[] v = new float[6];

    Followers(BuiltinWorld world) {
        this.world = world;
    }

    /** 上一刻软东西推了谁多少，还给它：站在蹦床上托得住，掉上去弹得起来。 */
    void release() {
        double[] j = new double[3];
        for (var e : ghosts.entrySet()) {
            Ghost g = e.getValue();
            boolean pushed = world.solver.softPush(g.index, j);
            if (g.rise < 0) g.fall = Math.max(g.fall, -g.rise);
            else if (!pushed && g.rise > 0) g.fall = 0;
            if (g.tracked > 0) {
                g.tracked--;
                g.speed = Math.max(g.speed * 0.98 - 0.08, g.rise / 20);
            } else g.speed = g.rise / 20;
            if (!pushed) continue;
            Entity who = e.getKey();
            if (who.isRemoved()) continue;
            double x = j[0] / g.mass / 20, y = j[1] / g.mass / 20, z = j[2] / g.mass / 20;
            boolean held = y > 0.02;
            double now = who instanceof net.minecraft.world.entity.player.Player ? g.speed : who.getDeltaMovement().y;
            if (held) {
                // 推力晚一刻才还到，直接加会越弹越高：弹起来最多是落下时的八成，落得慢的不弹，站稳了就只托住不往上顶
                y = Math.min(y, Math.max(0.08, 0.8 * (g.fall - 3) / 20) - now);
                if (g.rise > -0.5) g.fall *= 0.9;
                g.speed = now + y;
                g.tracked = 5;
            }
            double l = Math.sqrt(x * x + y * y + z * z), k = l > 1 ? 1 / l : 1;
            if (held) who.resetFallDistance();
            com.gaodynasty.gdynworld.internal.physics.PhysicsPayload.soft(who, x * k, y * k, z * k, held, now);
        }
    }

    void update() {
        double x0 = 1e300, y0 = 1e300, z0 = 1e300, x1 = -1e300, y1 = -1e300, z1 = -1e300;
        for (BuiltinBody b : world.all()) {
            if (b.index == 0 || b.still()) continue;
            Vec3 c = b.center();
            double r = b.radius + 1;
            x0 = Math.min(x0, c.x - r); y0 = Math.min(y0, c.y - r); z0 = Math.min(z0, c.z - r);
            x1 = Math.max(x1, c.x + r); y1 = Math.max(y1, c.y + r); z1 = Math.max(z1, c.z + r);
        }
        var beyond = new ArrayList<AABB>(0);
        world.halves.each((b, h) -> beyond.add(Halves.around(b, h)));
        for (AABB a : beyond) {
            x0 = Math.min(x0, a.minX); y0 = Math.min(y0, a.minY); z0 = Math.min(z0, a.minZ);
            x1 = Math.max(x1, a.maxX); y1 = Math.max(y1, a.maxY); z1 = Math.max(z1, a.maxZ);
        }
        for (BuiltinSoft s : world.softs) {
            if (s.solver.held) continue;
            var b = s.solver.bounds;
            x0 = Math.min(x0, b[0] - 1); y0 = Math.min(y0, b[1] - 1); z0 = Math.min(z0, b[2] - 1);
            x1 = Math.max(x1, b[3] + 1); y1 = Math.max(y1, b[4] + 1); z1 = Math.max(z1, b[5] + 1);
        }
        if (x0 < x1) for (Entity e : world.level.getEntitiesOfClass(Entity.class, new AABB(x0, y0, z0, x1, y1, z1),
                e -> solid(e) && e.isAlive() && !e.isSpectator() && !e.noPhysics && !e.isPassenger())) follow(e);
        var it = ghosts.values().iterator();
        while (it.hasNext()) {
            Ghost g = it.next();
            if (!g.seen) {
                world.solver.remove(g.index);
                it.remove();
            }
            g.seen = false;
        }
    }

    /** 脚下踩的是哪：中间和四个角里最高的，和原版一样踩到边也算；一样高取中间。 */
    private static Bodies.RayHit under(List<BuiltinBody> near, AABB box) {
        Bodies.RayHit out = null;
        double x = (box.minX + box.maxX) / 2, z = (box.minZ + box.maxZ) / 2, rx = box.getXsize() / 2 - 0.01, rz = box.getZsize() / 2 - 0.01;
        for (int i = 0; i < 5; i++) {
            Vec3 foot = i == 0 ? new Vec3(x, box.minY, z) : new Vec3(x + (i % 2 == 0 ? rx : -rx), box.minY, z + (i < 3 ? rz : -rz));
            var hit = BodyRay.nearest(near, foot.add(0, 0.2, 0), foot.add(0, -0.25, 0));
            if (hit != null && (out == null || hit.point().y > out.point().y + 0.02)) out = hit;
        }
        return out;
    }

    private static Vec3 sag(List<BuiltinBody> near, Vec3 feet) {
        for (BuiltinBody b : near) for (var p : b.pieces()) {
            if (p.bender() == null) continue;
            var pose = p.pose();
            Vec3 at = pose.local(feet), by = at.subtract(p.bender().back(at));
            if (by.lengthSqr() > 1e-8) return pose.rotate(by);
        }
        return Vec3.ZERO;
    }

    /** 压得动、推得动东西的：生物，和船、矿车、TNT 这么大的。掉落物太轻，不算。 */
    private static boolean solid(Entity e) {
        if (e instanceof net.minecraft.world.entity.item.ItemEntity && e.tickCount < 2) return false;
        return e instanceof net.minecraft.world.entity.LivingEntity || e.getBbWidth() > 0.6 && com.gaodynasty.gdynworld.internal.physics.movement.Movement.falls(e);
    }

    private void follow(Entity e) {
        AABB box = e.getBoundingBox();
        int n = world.solver.query(box.minX - 0.5, box.minY - 0.5, box.minZ - 0.5, box.maxX + 0.5, box.maxY + 0.5, box.maxZ + 0.5, found);
        List<BuiltinBody> near = null;
        for (int i = 0; i < n; i++) {
            BuiltinBody b = world.at(found[0][i]);
            if (b == null) b = world.halves.owner(found[0][i]);
            if (b != null) (near == null ? near = new ArrayList<>() : near).add(b);
        }
        boolean bed = false;   // 碰着软的
        for (BuiltinSoft s : world.softs) {
            var b = s.solver.bounds;
            bed |= box.maxX + 0.5 > b[0] && box.minX - 0.5 < b[3] && box.maxY + 0.5 > b[1] && box.minY - 2.5 < b[4] && box.maxZ + 0.5 > b[2] && box.minZ - 0.5 < b[5];
        }
        if (near == null && !bed) return;
        if (near == null) near = List.of();
        double w = box.getXsize(), h = Math.max(0.1, box.getYsize() - FOOT), m = Math.max(1e-3, Physics.mass(e));
        double x = e.getX(), y = box.minY + FOOT + h / 2, z = e.getZ();
        // 求解器里的船是直的：站在弯了的地方，换算成直着时该在的位置，不然会忽轻忽重
        Vec3 sag = sag(near, new Vec3(x, box.minY, z));
        x -= sag.x;
        y -= sag.y;
        z -= sag.z;
        Ghost g = ghosts.get(e);
        if (g != null && (g.width != w || g.height != h || g.mass != m)) {
            world.solver.remove(g.index);
            g = null;
        }
        if (g == null) {
            g = new Ghost();
            g.width = w;
            g.height = h;
            g.mass = m;
            g.feet = box.minY;
            java.util.Arrays.fill(g.past, box.minY);
            g.index = world.solver.add(Shape.box(w / 2 + SKIN, h / 2, w / 2 + SKIN, m), x, y, z);
            world.solver.ghost(g.index);
            world.solver.material(g.index, 0.3F, 0);
            ghosts.put(e, g);
        }
        g.seen = true;
        // 玩家的位置是两三刻前的，等看见他碰着布再推就来不及了
        if (bed && e instanceof net.minecraft.world.entity.player.Player && g.speed < 0) y += g.speed * 3;
        world.solver.position(g.index, world.p3);
        double dx = x - world.p3[0], dy = y - world.p3[1], dz = z - world.p3[2], d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (d > (bed ? 6 : 3)) {
            world.solver.setPose(g.index, x, y, z, 0, 0, 0, 1);
            world.solver.setVelocity(g.index, 0, 0, 0, 0, 0, 0);
        } else {
            world.solver.velocity(g.index, v);
            boolean still = d < 1e-3 && v[0] * v[0] + v[1] * v[1] + v[2] * v[2] < 1e-4;
            // 一直没动就别去碰它，脚下那堆才睡得着
            if (!still) {
                double k = Math.min(1 / 0.05, (bed ? 60 : MAX_SPEED) / Math.max(1e-9, d));
                world.solver.setVelocity(g.index, dx * k, dy * k, dz * k, 0, 0, 0);
            }
        }
        double rise = (box.minY - g.feet) * 20;
        g.feet = box.minY;
        // 玩家的位置包有时一刻没有、有时一刻两个，看三刻的平均
        g.rise = e instanceof net.minecraft.world.entity.player.Player ? (box.minY - g.past[g.at]) * 20 / 3 : rise;
        g.past[g.at] = box.minY;
        g.at = (g.at + 1) % 3;
        if (e.onGround()) g.standing = 5;
        else if (g.standing > 0) g.standing--;
        // 玩家着没着地是客户端说的，站着不动时大多数刻都说没有：不飞、脚贴着、没往上跳就算站着
        boolean player = e instanceof net.minecraft.world.entity.player.Player p && !p.getAbilities().flying && !p.isFallFlying();
        if (g.standing == 0 && !player) return;
        Bodies.RayHit under = under(near, box);
        if (under == null) {
            beyond(near, box, m, e);
            return;
        }
        BuiltinBody b = (BuiltinBody) under.body();
        if (player && !e.onGround() && rise - b.velocityAt(under.point()).y > 3) return;
        double weight = -m * (e instanceof net.minecraft.world.entity.LivingEntity ? e.getGravity() * 400 * 0.6 : 19.6);   // 原版重力 32 格/秒² 折成刚体这边的 19.6
        Vec3 arm = under.point().subtract(b.center());
        b.force(0, weight, 0, -arm.z * weight, 0, arm.x * weight);
        b.press(under.point(), new Vec3(0, weight, 0));
    }

    /** 站在从传送门里露出来的那半上：体重换算回本体。 */
    private static void beyond(List<BuiltinBody> near, AABB box, double m, Entity e) {
        for (BuiltinBody b : near) {
            if (b.half == null) continue;
            Vec3 foot = new Vec3((box.minX + box.maxX) / 2, box.minY, (box.minZ + box.maxZ) / 2);
            if (b.half.out.front(foot) < 0) continue;
            var hit = BodyRay.nearest(List.of(b), Halves.back(b.half, foot.add(0, 0.2, 0)), Halves.back(b.half, foot.add(0, -0.25, 0)));
            if (hit == null) continue;
            double weight = -m * (e instanceof net.minecraft.world.entity.LivingEntity ? e.getGravity() * 400 * 0.6 : 19.6);
            Vec3 f = Halves.back(b.half, foot.add(0, weight, 0)).subtract(Halves.back(b.half, foot)), t = hit.point().subtract(b.center()).cross(f);
            b.force(f.x, f.y, f.z, t.x, t.y, t.z);
            return;
        }
    }
}

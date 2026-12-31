package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.internal.physics.movement.Platforms;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;

import java.util.ArrayList;
import java.util.List;

/** 刚体和原版世界的接口，不管是哪个后端：给生物站的表面、爆炸、箭。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class BodyEvents {
    /** 原版爆炸在中心给面积 1、质量 1 的东西的速度（格/秒）。原版生物是 20。 */
    private static final double BLAST = 16;
    /** 弹幕多重：按大小算，箭大约 0.05，恶魂火球 0.4，1 格石头 = 1。 */
    private static double weight(net.minecraft.world.entity.projectile.Projectile p) {
        double w = p.getBbWidth();
        return Math.clamp(w * w * p.getBbHeight() * 0.4, 0.02, 5);
    }

    private BodyEvents() {}

    /** 取回结果以后：表面挪到新位置，带着、推着附近的生物。玩家由自己的客户端做。 */
    public static void surfaces(ServerLevel level, Iterable<? extends BodyBase> bodies) {
        int now = level.getServer().getTickCount();
        if (Bodies.BLOW.listened()) ram(level,bodies,now);
        // A blow callback may have changed the world; sample carry candidates afterwards.
        EntityRegions<net.minecraft.world.entity.Entity> mobs=null;
        for (BodyBase b:bodies) {
            if (!b.simulated() || b.moved!=now || !b.solid() || b.surface()==null) continue;
            if (mobs==null) mobs=new EntityRegions<>(level,net.minecraft.world.entity.Entity.class,
                    e -> (!(e instanceof net.minecraft.world.entity.item.ItemEntity) || e.tickCount>=2) && Platforms.carried(e));
            mobs.add(carryArea(b));
        }
        for (BodyBase b : bodies) {
            b.tellEdits();
            if (!b.simulated() || !b.solid()) {
                if (b.surface() != null) b.surface(null);
                continue;
            }
            if (b.surface() == null) b.surface(Platforms.surface(level, b.net, b.boxes(), b.pose()));
            else if (b.moved == now) {
                AABB area=carryArea(b);
                boolean occupied=mobs==null || mobs.any(area);
                b.surface().move(b.pose(),occupied,at -> b.velocityAt(at).scale(0.05));
                if (occupied && mobs!=null) mobs.invalidate(area.inflate(1));
            }
        }
        com.gaodynasty.gdynworld.internal.physics.movement.Riding.carry(level);
    }

    // 生存和能飞的玩家走两个事件
    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    static void landed(net.neoforged.neoforge.event.entity.living.LivingFallEvent event) {
        land(event.getEntity(), event.getDistance());
    }

    @SubscribeEvent
    static void landed(net.neoforged.neoforge.event.entity.player.PlayerFlyableFallEvent event) {
        land(event.getEntity(), event.getDistance());
    }

    /** 掉在物体上：把落下来的那一下交给它，够狠就能砸断、砸坏。 */
    private static void land(LivingEntity e, float fell) {
        if (fell < 1.5F || !(e.level() instanceof ServerLevel level)) return;
        AABB box = e.getBoundingBox();
        List<BodyBase> near = null;
        Vec3 center = box.getCenter();
        for (BodyBase b : Backends.of(level).candidates(level,box.inflate(2))) {
            double r = b.radius + 2;
            if (b.simulated() && b.solid() && center.distanceToSqr(b.position()) < r * r) (near == null ? near = new ArrayList<>() : near).add(b);
        }
        if (near == null) return;
        Vec3 feet = new Vec3(e.getX(), box.minY, e.getZ());
        var hit = BodyRay.nearest(near, feet.add(0, 0.6, 0), feet.add(0, -0.8, 0));
        if (hit == null) return;
        BodyBase b = (BodyBase) hit.body();
        // 空气会拖住，落得再久也就这么快
        double speed = Math.min(60, Math.sqrt(2 * e.getGravity() * 400 * fell)), mass = com.gaodynasty.gdynworld.api.physics.Physics.mass(e);
        b.knock(hit.point(), new Vec3(0, -speed * mass, 0));
        String part = b.partAt(hit.point());
        if (speed > 10 && b.fragile()) b.damage(new com.gaodynasty.gdynworld.api.physics.RigidBody.Damage(b, part, hit.point(), (speed - 10) * mass * 0.6, e));
    }

    /** 慢慢夹住的，刚体也得有这么快。 */
    private static final double SQUEEZE = 0.4;

    /** 撞人：比 {@link Bodies#IMPACT_SPEED} 慢的，只有夹住了才算。 */
    private static boolean moving(BodyBase b,int now) {
        return b.simulated() && b.solid() && b.moved==now
                && b.velocity().length()+b.spin().length()*b.radius>=SQUEEZE;
    }

    private static void ram(ServerLevel level, Iterable<? extends BodyBase> bodies, int now) {
        EntityRegions<LivingEntity> regions=null;
        for (BodyBase b:bodies) if (moving(b,now)) {
            if (regions==null) regions=new EntityRegions<>(level,LivingEntity.class,
                    e->e.isAlive() && !e.isSpectator() && !e.noPhysics && !e.isPassenger());
            regions.add(impactArea(b.center(),b.radius+1.5));
        }
        if (regions==null) return;
        List<Bodies.Blow> out = null;
        for (BodyBase b : bodies) {
            if (!moving(b,now)) continue;
            Vec3 center=b.center();
            double r = b.radius + 1.5;
            var near=regions.collect(impactArea(center,r));
            for (LivingEntity e : near) {
                AABB m = e.getBoundingBox();
                Vec3 victimCenter=m.getCenter();
                if (victimCenter.distanceToSqr(center) > r * r) continue;
                Colliders.Pose pose = b.pose();
                Vec3 middle = pose.local(victimCenter), feet = pose.local(e.position().add(0, -0.1, 0));
                double wide = m.getXsize() / 2 + 0.15, tall = m.getYsize() / 2 + 0.15, reach = Math.hypot(wide, tall);
                Vec3 best = null;
                double least = Double.MAX_VALUE;
                boolean stands = false;
                var boxes=b.boxes();
                var index=b.impactIndex();
                var contact=m.inflate(.15);
                for (int slot=0;slot<boxes.size();) {
                    if (index!=null && slot%ImpactIndex.GROUP==0 && !index.near(slot,middle,reach)) {
                        slot+=ImpactIndex.GROUP;
                        continue;
                    }
                    var x=boxes.get(slot++);
                    Vec3 h = x.size().scale(0.5);
                    if (x.local().position().distanceTo(middle) > h.length() + reach) continue;
                    Vec3 f = x.local().local(feet);
                    stands |= Math.abs(f.x) < h.x + 0.3 && Math.abs(f.y) < h.y + 0.15 && Math.abs(f.z) < h.z + 0.3 && middle.y > x.local().position().y;
                    Vec3 q = x.local().local(middle);
                    Vec3 p = pose.world(x.local().world(new Vec3(Math.clamp(q.x, -h.x, h.x), Math.clamp(q.y, -h.y, h.y), Math.clamp(q.z, -h.z, h.z))));
                    if (!contact.contains(p)) continue;
                    double d = p.distanceToSqr(victimCenter);
                    if (d < least) {
                        least = d;
                        best = p;
                    }
                }
                if (best == null || stands) continue;
                // 站着被压到也要算，所以高低只看一点点；玩家的速度是客户端报的
                Vec3 own = (e instanceof net.minecraft.server.level.ServerPlayer p ? going(p) : e.position().subtract(e.xOld, e.yOld, e.zOld)).scale(20);
                Vec3 atHit = b.velocityAt(best);
                Vec3 rel = atHit.subtract(own), push = victimCenter.subtract(best);
                push = push.lengthSqr() < 1e-6 ? rel : new Vec3(push.x, push.y * 0.5, push.z);
                if (push.lengthSqr() < 1e-9) continue;
                push = push.normalize();
                double speed = rel.dot(push);
                boolean pinned = atHit.dot(push) > SQUEEZE && !com.gaodynasty.gdynworld.internal.physics.movement.Movement.clear(e, m.deflate(0.02).move(push.scale(0.12)), b.surface());
                if (speed < Bodies.IMPACT_SPEED && !pinned) continue;
                if (out == null) out = new ArrayList<>();
                out.add(new Bodies.Blow(b, e, best, push, Math.max(0, speed), hard(b, best), pinned));
            }
        }
        // 脚本可能在里面拆物体、杀实体，扫完再发
        if (out != null) for (var r : out) if (r.body().active() && r.victim().isAlive()) Bodies.BLOW.emit(r);
    }

    private static AABB impactArea(Vec3 c, double r) {
        return new AABB(c.x-r,c.y-r,c.z-r,c.x+r,c.y+r,c.z+r);
    }

    private static double hard(BodyBase b, Vec3 at) {
        for (var p : b.pieces()) {
            Vec3 l = p.pose().local(at);
            for (var c : net.minecraft.core.BlockPos.betweenClosed(net.minecraft.core.BlockPos.containing(l.subtract(0.1, 0.1, 0.1)), net.minecraft.core.BlockPos.containing(l.add(0.1, 0.1, 0.1)))) {
                var state = p.get(c);
                if (!state.isAir()) return Materials.hard(state);
            }
        }
        return 1;
    }

    /** 一个玩家最近走了多快。 */
    private static final class Going {
        Vec3 told = Vec3.ZERO, at;
        final double[] went = new double[3];
        int next;

        /**
         * 客户端报的速度，最多算到最近几刻真的走过的那么快。踩在物体上的时候原版那个数不更新，
         * 会一直停在上船之前，等它归零就像是撞了墙。
         */
        Vec3 real(Vec3 v) {
            double most = Math.max(went[0], Math.max(went[1], went[2])), l = v.length();
            return l <= most || l < 1e-9 ? v : v.scale(most / l);
        }
    }

    private static final java.util.Map<net.minecraft.server.level.ServerPlayer, Going> GOING = new java.util.WeakHashMap<>();

    private static Vec3 going(net.minecraft.server.level.ServerPlayer p) {
        Going g = GOING.get(p);
        return g == null ? p.getKnownMovement() : g.real(p.getKnownMovement());
    }

    /** 横着飞出去撞停了。玩家的移动在自己的客户端算，这里看报上来的速度是不是一下子没了，又正好贴着东西。 */
    @SubscribeEvent
    static void slammed(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof net.minecraft.server.level.ServerPlayer p) || !Bodies.BLOW.listened()) return;
        Going g = GOING.computeIfAbsent(p, k -> new Going());
        Vec3 now = p.getKnownMovement(), was = g.told, at = p.position();
        g.told = now;
        g.went[g.next = (g.next + 1) % 3] = g.at == null ? 0 : at.distanceTo(g.at);
        g.at = at;
        Vec3 lost = g.real(new Vec3(was.x - now.x, 0, was.z - now.z));
        if (was.horizontalDistanceSqr() < SLAM * SLAM / 400) return;
        slam(p, lost.scale(20));
    }

    /** 比跑跳快得多才算撞。 */
    private static final double SLAM = 9;

    /** lost：一下子没了多少水平速度（格/秒）。 */
    public static void slam(LivingEntity e, Vec3 lost) {
        double speed = lost.horizontalDistance();
        if (speed < SLAM * 0.7 || e.isPassenger() || e.isFallFlying() || e.isSpectator() || !(e.level() instanceof ServerLevel level)) return;
        Vec3 way = new Vec3(lost.x / speed, 0, lost.z / speed);
        AABB box = e.getBoundingBox().deflate(0.02), ahead = box.move(way.scale(0.35));
        if (com.gaodynasty.gdynworld.internal.physics.movement.Movement.clear(e, ahead, null)) return;   // 只是松了脚或者落地
        Vec3 from = box.getCenter(), at = from.add(way.scale(e.getBbWidth() / 2 + 0.1));
        var hit = level.clip(new net.minecraft.world.level.ClipContext(from, from.add(way.scale(1.2)), net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, e));
        double hard = hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS ? 1 : Materials.hard(level.getBlockState(hit.getBlockPos()));
        Bodies.BLOW.emit(new Bodies.Blow(null, e, at, way.scale(-1), speed, hard, false));
    }

    private static AABB carryArea(BodyBase b) {
        double r=b.radius+1;
        return new AABB(b.x-r,b.y-r,b.z-r,b.x+r,b.y+r,b.z+r);
    }

    // ---- 爆炸 ----

    @SubscribeEvent
    static void explode(ExplosionEvent.Detonate event) {
        if (event.getLevel() instanceof ServerLevel level) {
            var e = event.getExplosion();
            if (e instanceof PressureWave) return; // applied once after event filtering
            blast(level, e.center(), e.radius() * 2, BLAST);
            harm(level, e.center(), e.radius(), e.getDirectSourceEntity(), e.interactsWithBlocks());
            if (e.interactsWithBlocks() && com.gaodynasty.gdynworld.api.physics.PhysicsRule.DAMAGE.on()) {
                // 坑边上那一圈也裂了
                var gone = new java.util.HashSet<>(event.getAffectedBlocks());
                var rim = new java.util.HashSet<net.minecraft.core.BlockPos>();
                var directions = net.minecraft.core.Direction.values();
                for (var p : gone) for (var d : directions) {
                    var neighbor = p.relative(d);
                    if (!gone.contains(neighbor)) rim.add(neighbor);
                }
                for (var p : rim) crack(level, p, e.radius() - Math.sqrt(p.distToCenterSqr(e.center())) * 0.75);
            }
        }
    }

    public static void blast(ServerLevel level, Vec3 at, double radius, double strength) {
        if (!(radius > 0)) return;
        var areaBox = impactArea(at,radius);
        for (BodyBase b : new ArrayList<>(Backends.of(level).candidates(level,areaBox))) {
            if (!b.active() || !b.simulated() || b.still()) continue;
            Vec3 c = b.center();
            double d = Math.max(0, c.distanceTo(at) - b.radius * 0.5);
            if (d >= radius) continue;
            Vec3 dir = c.subtract(at);
            dir = dir.lengthSqr() < 1e-6 ? new Vec3(0, 1, 0) : dir.normalize();
            var sight = level.clip(new ClipContext(at, c, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
            // 船自己的方块不算挡着自己
            double seen = sight.getType() == HitResult.Type.MISS || com.gaodynasty.gdynworld.internal.physics.space.FarZone.ship(level, sight.getBlockPos()) instanceof com.gaodynasty.gdynworld.internal.physics.space.Ship own && own.owner() == b.net ? 1 : 0.3;
            // 迎面面积：六个面的平均
            double area = 0;
            Vec3 point = c;
            double near = Double.MAX_VALUE;
            var pose = b.pose();
            Vec3 local = pose.local(at);
            for (var box : b.boxes()) {
                Vec3 s = box.size();
                area += (s.x * s.y + s.y * s.z + s.z * s.x) / 3;
                Colliders.Pose l = box.local();
                Vec3 q = l.local(local), h = s.scale(0.5);
                Vec3 w = pose.world(l.world(new Vec3(Math.clamp(q.x, -h.x, h.x), Math.clamp(q.y, -h.y, h.y), Math.clamp(q.z, -h.z, h.z))));
                double e = w.distanceToSqr(at);
                if (e < near) {
                    near = e;
                    point = w;
                }
            }
            // 稍微往上抬；作用点取最近点和质心的中间，会翻但不会原地狂转
            Vec3 j = dir.add(0, 0.25, 0).normalize().scale(strength * (1 - d / radius) * seen * area);
            b.pushAt(point.lerp(c, 0.5), j);
        }
    }

    /** 炸到了没炸碎。{@code left}：到这里还剩多大威力。 */
    private static void crack(ServerLevel level, net.minecraft.core.BlockPos at, double left) {
        if (left <= 0 || !com.gaodynasty.gdynworld.api.physics.PhysicsRule.DAMAGE.on()) return;
        double need = (level.getBlockState(at).getBlock().getExplosionResistance() + 0.3) * 0.3;
        com.gaodynasty.gdynworld.internal.physics.damage.DamageStore.add(level, at, left / need, 0.95, false);
    }

    /** 爆炸打坏零件和船上的方块。 */
    private static void harm(ServerLevel level, Vec3 at, float power, @org.jetbrains.annotations.Nullable net.minecraft.world.entity.Entity source, boolean blocks) {
        double reach = power * 2;
        for (BodyBase b : new ArrayList<>(Backends.of(level).candidates(level,impactArea(at,reach)))) {
            if (!b.active() || !b.simulated() || b.position().distanceTo(at) > b.radius + reach) continue;
            if (b.fragile()) {
                // 每个零件算一次，按最近的那个盒子
                var near = new java.util.LinkedHashMap<String, Vec3>();
                var pose = b.pose();
                var local = pose.local(at);
                var parts = b.shape().boxes();
                for (int i = 0; i < parts.size(); i++) {
                    var box = parts.get(i);
                    Vec3 q = box.local().local(local), h = box.size().scale(0.5);
                    Vec3 p = pose.world(box.local().world(new Vec3(Math.clamp(q.x, -h.x, h.x), Math.clamp(q.y, -h.y, h.y), Math.clamp(q.z, -h.z, h.z))));
                    near.merge(b.partName(i), p, (x, y) -> x.distanceToSqr(at) <= y.distanceToSqr(at) ? x : y);
                }
                for (var e : near.entrySet()) {
                    double f = 1 - e.getValue().distanceTo(at) / reach;
                    // 和原版炸生物同一条公式
                    if (f > 0) b.damage(new com.gaodynasty.gdynworld.api.physics.RigidBody.Damage(b, e.getKey(), e.getValue(), (f * f + f) / 2 * 7 * reach + 1, source));
                }
            }
            if (!blocks || !b.active()) continue;
            boolean wear = com.gaodynasty.gdynworld.api.physics.PhysicsRule.DAMAGE.on();
            for (var piece : List.copyOf(b.pieces())) piece.each((cell, state) -> {
                if (piece.closed() || !b.active()) return;
                double d = piece.world(cell).distanceTo(at);
                if (d >= reach) return;
                // 原版射线每走 0.3 格掉 0.225，穿过方块再按抗爆掉
                double incident = power - d * 0.75;
                if (!(incident > 0)) return;
                double need = (state.getBlock().getExplosionResistance() + 0.3) * 0.3;
                if (!wear) {
                    if (incident > need) piece.destroy(cell, level.random.nextFloat() < 1 / power);
                    return;
                }
                if (!(need > 0)) return;
                var pos = piece.at(cell);
                if (state.getDestroySpeed(piece.level(),pos) < 0) return;
                double dose = incident / need;
                boolean broken = piece.wear.get(cell.asLong()) + dose >= 1;
                com.gaodynasty.gdynworld.internal.physics.damage.DamageStore.add(piece.level(),pos,
                        dose, broken ? 1 : .99, broken && level.random.nextFloat() < 1 / power);
            });
        }
    }

    // ---- 推 ----

    /** 走路顶着推，最快推到这么快（格/秒）。 */
    private static final double SHOVE = 4;

    /** 上一次推是哪一刻、让它快了多少：推的结果晚一刻才看得到，不减掉就会重复加，推得比人走得还快。 */
    private record Pushed(int tick, int body, double speed) {}

    private static final double[] PUSH_HEIGHTS = {0.6,0.35,0.1,0.9};
    private static final java.util.Map<LivingEntity, Pushed> PUSHED = new java.util.WeakHashMap<>();

    /** 顶着走，用力推一刻。脚底蹬地能给多大力就能推多大力，所以推得动和自己差不多重的东西。 */
    public static void shove(LivingEntity e, Vec3 way) {
        double l = way.horizontalDistance();
        if (!(l > 1e-6) || !(e.level() instanceof ServerLevel level) || e.isPassenger() || e.isSpectator()) return;
        List<BodyBase> near = null;
        var area = impactArea(e.position(),2.5);
        for (BodyBase b : Backends.of(level).candidates(level,area)) {
            double r = b.radius + 2.5;
            if (b.simulated() && b.solid() && e.position().distanceToSqr(b.position()) < r * r) (near == null ? near = new ArrayList<>(2) : near).add(b);
        }
        if (near == null) return;
        way = new Vec3(way.x / l, 0, way.z / l);
        Vec3 probe = way.scale(e.getBbWidth() / 2 + 0.7);
        for (double h : PUSH_HEIGHTS) {
            Vec3 from = e.position().add(0, e.getBbHeight() * h, 0);
            var hit = BodyRay.nearest(near, from, from.add(probe));
            if (hit == null) continue;
            BodyBase b = (BodyBase) hit.body();
            double most = com.gaodynasty.gdynworld.api.physics.Physics.mass(e) * 24, v = b.velocityAt(hit.point()).dot(way);
            int now = level.getServer().getTickCount();
            var was = PUSHED.get(e);
            boolean going = was != null && was.body == b.net && now - was.tick <= 4;
            if (going && now - was.tick <= 1) v += was.speed;
            double lack = SHOVE - v;
            double push = lack <= 0 ? 0 : Math.min(most * 0.05, b.mass() * lack);
            // 撞上来的那一下：两边最后一样快。玩家报的是撞停之前那一刻走了多快，顶住以后自然就没有了
            if (!going && e instanceof net.minecraft.world.entity.player.Player) {
                double m = com.gaodynasty.gdynworld.api.physics.Physics.mass(e), over = Math.min(12, e.getKnownMovement().dot(way) * 20) - v;
                if (over > 0) push = Math.max(push, over * m * b.mass() / (m + b.mass()));
            }
            PUSHED.put(e, new Pushed(now, b.net, push / b.mass()));
            if (push > 0) b.pushAt(hit.point(), way.scale(push));
            return;
        }
    }

    // ---- 箭 ----

    @SubscribeEvent
    static void arrow(ProjectileImpactEvent event) {
        if (!(event.getProjectile().level() instanceof ServerLevel level) || !(event.getRayTraceResult() instanceof Colliders.SurfaceHit hit)) return;
        BodyBase b = Backends.of(level).bySurface(level,hit.collider);
        if (b == null || b.surface() == null || b.surface().id() != hit.collider) return;
        var shot = event.getProjectile();
        b.knock(hit.getLocation(), shot.getDeltaMovement().scale(20 * weight(shot)));
        if (b.fragile() && hit.index < b.shape().boxes().size()) b.damage(new com.gaodynasty.gdynworld.api.physics.RigidBody.Damage(b, b.partName(hit.index), hit.getLocation(),
                shot instanceof net.minecraft.world.entity.projectile.AbstractArrow a ? Math.ceil(a.getBaseDamage() * shot.getDeltaMovement().length()) : 1, shot));
    }

    // ---- 命令 ----

    @SubscribeEvent
    static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("lordera").requires(s -> s.hasPermission(2)).then(Commands.literal("physics")
                .executes(ctx -> {
                    var level = ctx.getSource().getLevel();
                    var backend = Backends.of(level);
                    ctx.getSource().sendSuccess(() -> Component.translatable("message.gdynworld.physics.stats",
                            Component.translatable("config.gdynworld.server.core.physics.backend." + backend.id()), backend.stats(level)), false);
                    return 1;
                })
                .then(Commands.literal("clear").executes(ctx -> {
                    int n = com.gaodynasty.gdynworld.api.physics.Bodies.clear(ctx.getSource().getLevel());
                    ctx.getSource().sendSuccess(() -> Component.translatable("message.gdynworld.physics.cleared", n), true);
                    return n;
                }))));
    }
}

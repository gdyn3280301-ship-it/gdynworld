package com.gaodynasty.gdynworld.internal.physics.movement;

import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.api.physics.Landing;
import com.gaodynasty.gdynworld.api.physics.LivingMotion;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.*;
import org.joml.Quaterniond;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.*;

public final class Movement {
    private Movement() {}
    private static final Vec3 DOWN=new Vec3(0,-.002,0);
    private static final ThreadLocal<Entity> CARRY=new ThreadLocal<>();

    // No thread-local lookup outside the short, potentially nested e.move calls.
    private static final java.util.concurrent.atomic.AtomicInteger ACTIVE_CARRIES = new java.util.concurrent.atomic.AtomicInteger();
    public static boolean carrying(Entity e) { return ACTIVE_CARRIES.get() != 0 && CARRY.get()==e; }

    // Sable 2.0.6 calls vanilla collide inside its redirect, then adds inherited motion at move TAIL.
    private static final class Sable {
        static final MethodHandle TRACKING=bind();
        static MethodHandle bind() {
            try {
                var type=Class.forName("dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.EntityMovementExtension");
                return MethodHandles.publicLookup().unreflect(type.getMethod("sable$getTrackingSubLevel"));
            } catch(ClassNotFoundException absent) { return null; }
            catch(ReflectiveOperationException e) { throw new IllegalStateException(e); }
        }
        static boolean carries(Entity e) {
            try { return TRACKING!=null && TRACKING.invoke(e)!=null; }
            catch(Throwable t) { throw new IllegalStateException(t); }
        }
    }
    // Sable owns the displacement of riders, but their own movement must still
    // collide with a scene shell in world space. Never carry a tracked rider twice.
    /** 自己有客户端、位置由客户端算的玩家，和他正驾驶的坐骑、船。测试的假人没有客户端，和生物一样在服务端算。 */
    static boolean remote(Entity e) {
        return (e instanceof ServerPlayer ? e : e.getControllingPassenger()) instanceof ServerPlayer p && !LOCAL.contains(p);
    }
    public static final java.util.Set<ServerPlayer> LOCAL=java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    /** 刚体的位置客户端晚一点点，服务端不拿自己的位置去否决玩家，免得来回拉。 */
    private static List<Platform> around(Platforms world,Entity e,AABB area) {
        var list=world.near(e,area);
        if(!remote(e) || list.isEmpty()) return list;
        for(var p:list) if(p.body) return list.stream().filter(q->!q.body).toList();
        return list;
    }
    static boolean eligible(Entity e) { return collidable(e) && !Sable.carries(e); }
    private static boolean collidable(Entity e) {
        return falls(e) && e.isAlive() && !e.noPhysics && !e.isSpectator() && !e.isPassenger() &&
                (!e.level().isClientSide || mine(e) || !(e instanceof LivingEntity) && !(e.getControllingPassenger() instanceof Player));
    }
    private static boolean mine(Entity e) { return (e instanceof Player p ? p : e.getControllingPassenger()) instanceof Player p && p.isLocalPlayer(); }
    /** 刚体挪动时由这一端带着走的。客户端只带自己，别的由服务端说（{@link Riding.Theirs}）；掉落物这些自己会往下掉，只要接得住。 */
    private static boolean carriedHere(Entity e) { return eligible(e) && (!e.level().isClientSide || mine(e)); }
    /** 会往下掉的都踩得住：生物、掉落物、船、矿车、TNT、下落的方块，模组的也算。弹幕走自己那套命中。 */
    public static boolean falls(Entity e) {
        return e instanceof LivingEntity || !(e instanceof net.minecraft.world.entity.projectile.Projectile) && e.getGravity()>0;
    }

    private static final class SweepBuffer {
        final Solid.Hit next=new Solid.Hit(0,Vec3.ZERO,0), best=new Solid.Hit(0,Vec3.ZERO,0);
    }
    private static final ThreadLocal<SweepBuffer> SWEEP=ThreadLocal.withInitial(SweepBuffer::new);

    /** 返回值借用到下一次查询为止。调用世界碰撞或再次扫掠前必须取出所需数值。 */
    private static Solid.Hit first(List<Platform> candidates,AABB box,Vec3 motion) {
        SweepBuffer buffer=SWEEP.get();
        var best=buffer.best.set(Double.POSITIVE_INFINITY,Vec3.ZERO,0);
        for(int i=0;i<candidates.size();i++) candidates.get(i).sweepInto(box,motion,buffer.next,best);
        return best.time()==Double.POSITIVE_INFINITY?null:best;
    }
    private static boolean floor(Solid.Hit hit) {
        return hit!=null && hit.normal().y>=Solid.WALK && hit.depth()<.003;
    }
    static boolean supported(Platform p,AABB box) {
        for(var solid:p.solids(box.inflate(.003))) if(floor(solid.sweep(box,DOWN))) return true;
        return false;
    }
    /** 踩着的刚体，没踩着是 null。 */
    static Platform underfoot(Platforms world,Entity e) {
        var box=e.getBoundingBox();
        for(var p:world.near(e,box.inflate(.003))) if(p.body && supported(p,box)) return p;
        return null;
    }
    static boolean underCeiling(Platform p,AABB box) {
        var up=new Vec3(0,.002,0);
        for(var solid:p.solids(box.inflate(.003))) {
            var hit=solid.sweep(box,up);
            if(hit!=null && hit.normal().y<=-Solid.WALK && hit.depth()<.003) return true;
        }
        return false;
    }
    // Vanilla sneak samples the footprint at each prospective horizontal offset.
    // A thin probe keeps headroom and vertical walls out of the support test.
    public static boolean foothold(Player e,double x,double z,float distance) {
        var world=Platforms.WORLDS.get(e.level());
        if(world==null || !eligible(e) || distance<0) return false;
        var b=e.getBoundingBox().move(x,0,z);
        double rise=Math.min(distance,Math.sqrt(x*x+z*z)*1.2)+.002;
        var foot=new AABB(b.minX,b.minY+rise,b.minZ,b.maxX,b.minY+rise+.001,b.maxZ);
        var down=new Vec3(0,-rise-distance-.00001,0);
        var nearby=world.near(e,foot.expandTowards(down));
        return !nearby.isEmpty() && floor(first(nearby,foot,down));
    }
    /** A landing is rare. Include server-side player contacts even when carry is predicted locally. */
    public static Landing.Surface landingSurface(Entity e) {
        var world=Platforms.WORLDS.get(e.level());
        if(world==null || !(e.level() instanceof net.minecraft.server.level.ServerLevel level))
            return Landing.Surface.GROUND;
        var box=e.getBoundingBox();
        var area=box.inflate(.003);
        for(var p:world.near(e,area)) {
            SweepBuffer buffer=SWEEP.get();
            var hit=buffer.best.set(Double.POSITIVE_INFINITY,Vec3.ZERO,0);
            p.sweepInto(box,DOWN,buffer.next,hit);
            if(!floor(hit)) continue;
            Vec3 normal=hit.normal(), point=e.position(), velocity=Vec3.ZERO;
            var body=p.body && !p.half ? com.gaodynasty.gdynworld.internal.physics.backend.Backends.of(level).bySurface(level,p.id()) : null;
            if(body!=null) velocity=body.velocityAt(point);
            else if(world.clock()==p.changedAt)
                velocity=point.subtract(p.previous.world(p.pose.local(point))).scale(20);
            return new Landing.Surface(normal,velocity,true);
        }
        return Landing.Surface.GROUND;
    }

    public static boolean standing(Entity e) {
        var world=Platforms.WORLDS.get(e.level());
        if(world==null || !eligible(e)) return false;
        var box=e.getBoundingBox();
        for(var p:around(world,e,box.inflate(.003))) if(supported(p,box)) return true;
        return false;
    }
    /** 防飞行检查用：站在刚体上的玩家，服务端看到的刚体位置会差一点，放宽到半格。 */
    public static boolean held(Entity e) {
        var world=Platforms.WORLDS.get(e.level());
        if(world==null) return false;
        if(standing(e)) return true;
        for(var p:world.near(e.getBoundingBox().inflate(.5))) if(p.body) return true;
        return false;
    }
    // The packet listener can otherwise restore the raw client Y even after move() clipped
    // a fall against a thin surface. Validate the full path, including a clear endpoint.
    public static boolean crosses(Entity e,AABB start,AABB end) {
        var world=Platforms.WORLDS.get(e.level());
        if(world==null || !collidable(e)) return false;
        var delta=end.getCenter().subtract(start.getCenter());
        if(delta.lengthSqr()<1e-12) return false;
        var candidates=around(world,e,start.minmax(end));
        if(candidates.isEmpty()) return false;
        for(var p:candidates) for(var solid:p.solids(start.minmax(end))) {
            var hit=solid.sweep(start.deflate(1e-5),delta);
            if(hit!=null && hit.depth()==0 && hit.time()<1-Solid.EPS &&
                    delta.dot(hit.normal())< -Solid.EPS) return true;
        }
        return false;
    }
    private static Vec3 clipWorld(Entity e,AABB box,Vec3 d) {
        var hits=e.level().getEntityCollisions(e,box.expandTowards(d));
        return Entity.collideBoundingBox(e,d,box,e.level(),hits);
    }

    // Keep the entity upright and use its real step allowance. A low ceiling limits
    // the probe, not the final step height. Every leg is checked against both worlds.
    private static Vec3 step(Entity e,AABB box,List<Platform> near,Vec3 across,double limit) {
        // Probe with just the feet first: a full-height probe at maxUpStep would hit
        // the lintel of a doorway even when the actual threshold fits comfortably.
        var dest=box.move(across);
        var foot=new AABB(dest.minX,dest.minY+limit+1e-6,dest.minZ,dest.maxX,dest.minY+limit+.001,dest.maxZ);
        var down=new Vec3(0,-limit-.002,0);
        var support=first(near,foot,down);
        if(!floor(support) || support.depth()>0) return null;
        double y=limit+1e-6+down.y*support.time();
        if(y<=1e-6 || y>limit+1e-7) return null;
        var up=new Vec3(0,y+1e-6,0);
        var raised=box.move(up);
        if(first(near,box,up)!=null || clipWorld(e,box,up).distanceToSqr(up)>1e-14 ||
                first(near,raised,across)!=null || clipWorld(e,raised,across).distanceToSqr(across)>1e-14) return null;
        return across.add(0,y,0);
    }

    // 只有本地玩家用：疾跑由客户端决定。
    private static final Scrape SCRAPE=new Scrape();
    private static boolean onlyBody;

    public static Vec3 resolve(Entity e,Vec3 requested,Vec3 vanilla) {
        var result=slide(e,requested,vanilla);
        if(result!=vanilla && !carrying(e)) {   // 顶着刚体走：使劲推它
            double x=vanilla.x-result.x, z=vanilla.z-result.z, lost=x*x+z*z;
            if(lost>1e-4 && lost>.1*vanilla.horizontalDistanceSqr() && against(e,vanilla)) {
                if(!e.level().isClientSide) {
                    if(!remote(e) && e instanceof LivingEntity l) com.gaodynasty.gdynworld.internal.physics.backend.BodyEvents.shove(l,new Vec3(x,0,z));
                } else if(e instanceof Player p && p.isLocalPlayer()) {
                    com.gaodynasty.gdynworld.internal.physics.ShovePayload.send(x,z);
                    com.gaodynasty.gdynworld.internal.client.physics.ClientBodies.shoved(p,new Vec3(x,0,z),vanilla);
                }
            }
        }
        if(!e.level().isClientSide || !(e instanceof Player p) || !p.isLocalPlayer() || carrying(e)) return result;
        onlyBody=false;
        double want=vanilla.horizontalDistanceSqr();
        var world=Platforms.WORLDS.get(e.level());
        if(world==null || want<1e-10) return result;
        for(var q:world.near(e.getBoundingBox().expandTowards(vanilla).inflate(.01))) if(q.body) {
            SCRAPE.note(e.level().getGameTime(),(result.x*vanilla.x+result.z*vanilla.z)/want);
            // 同时撞着真方块的照原版判断
            onlyBody=Math.abs(requested.x-vanilla.x)<1e-5 && Math.abs(requested.z-vanilla.z)<1e-5;
            break;
        }
        return result;
    }
    private static boolean against(Entity e,Vec3 way) {
        var world=Platforms.WORLDS.get(e.level());
        if(world!=null) for(var p:world.near(e.getBoundingBox().expandTowards(way).inflate(.01))) if(p.body) return true;
        return false;
    }
    /** 水平撞上了算不算轻微擦碰（不打断疾跑）。 */
    public static boolean minor(Entity e,boolean vanilla) {
        return vanilla || onlyBody && e.level().isClientSide && e instanceof Player p && p.isLocalPlayer()
                && !carrying(e) && !SCRAPE.blocked();
    }

    /** Start with the vanilla result, and re-check world geometry for any added slide or rise. */
    private static Vec3 slide(Entity e,Vec3 requested,Vec3 vanilla) {
        var world=Platforms.WORLDS.get(e.level());
        if(world==null || !collidable(e) || carrying(e)) return vanilla;
        AABB start=e.getBoundingBox();
        var candidates=around(world,e,start.expandTowards(vanilla).inflate(.001, .65, .001));
        if(candidates.isEmpty()) return vanilla;
        boolean grounded=requested.y<=0 && floor(first(candidates,start,DOWN));
        // A client walking up a lip requests gravity and resolves up then across.
        // Its movement packet contains only the positive net rise. Replaying that
        // diagonal as one sweep hits the riser and rolls the player back. Rebuild
        // both legs only for a supported start and the exact measured landing Y.
        boolean packetStep=e instanceof ServerPlayer && requested.y>0 && requested.y<=e.maxUpStep()+1e-6
                && Math.abs(vanilla.y-requested.y)<1e-6 && (e.onGround() || floor(first(candidates,start,DOWN))
                || clipWorld(e,start,DOWN).y>DOWN.y+1e-7);
        if(vanilla.horizontalDistanceSqr()>1e-12 && (packetStep || vanilla.y<=0 && (grounded || e.onGround()
                || requested.y<0 && vanilla.y>requested.y)) && e.maxUpStep()>0) {
            var across=new Vec3(vanilla.x,0,vanilla.z);
            var side=first(candidates,start,across);
            if(side!=null && Math.abs(side.normal().y)<Solid.WALK) {
                double limit=e.maxUpStep();
                var near=limit<=.64?candidates:around(world,e,start.expandTowards(across.add(0,limit+.002,0)).inflate(.001));
                var stepped=step(e,start,near,across,limit);
                if(stepped!=null && (!packetStep || Math.abs(stepped.y-requested.y)<1e-6)) return stepped;
            }
        }
        // At a convex seam the ramp tangent overshoots the flat top and an edge
        // axis can cancel the rest of XZ. First verify an up/across/down path,
        // limited by the ascent of the actual supporting slope. Never snap a jump.
        if(vanilla.horizontalDistanceSqr()>1e-12 && (grounded || e instanceof ServerPlayer
                && requested.y>0 && floor(first(candidates,start,DOWN)))) {
            var across=new Vec3(vanilla.x,0,vanilla.z);
            var slope=first(candidates,start,across);
            if(floor(slope) && slope.normal().y<1-Solid.EPS) {
                double rise=-slope.normal().dot(across)/slope.normal().y;
                if(rise>0 && rise<=.6 && requested.y<=rise+.0001) {
                    var up=new Vec3(0,rise+.00001,0);
                    var raised=start.move(up);
                    var end=raised.move(across);
                    var down=new Vec3(0,-up.y-.002,0);
                    var landing=first(candidates,end,down);
                    double landingTime=landing==null?0:landing.time();
                    if(floor(landing) && landing.depth()==0 && first(candidates,start,up)==null
                            && first(candidates,raised,across)==null
                            && clipWorld(e,start,up).distanceToSqr(up)<1e-14
                            && clipWorld(e,raised,across).distanceToSqr(across)<1e-14) {
                        var settle=clipWorld(e,end,down.scale(landingTime));
                        return across.add(0,up.y+settle.y,0);
                    }
                }
            }
        }
        // Cross the crest horizontally, then resolve the feet at their new XZ.
        // A second combined vanilla clip would solve Y first against the old ledge,
        // hold the feet up for one tick and then drop them on the next.
        if(grounded && vanilla.y<=0 && vanilla.horizontalDistanceSqr()>1e-12) {
            var across=new Vec3(vanilla.x,0,vanilla.z);
            if(first(candidates,start,across)==null) {
                var end=start.move(across);
                var down=new Vec3(0,-Math.min(.6,across.horizontalDistance()*1.2+.002),0);
                var support=first(candidates,end,down);
                double supportTime=support==null?0:support.time();
                if(floor(support) && clipWorld(e,start,across).distanceToSqr(across)<1e-14) {
                    var drop=down.scale(supportTime);
                    return drop.y==0 ? across : across.add(clipWorld(e,end,drop));
                }
            }
        }
        Vec3 total=Vec3.ZERO, left=vanilla;
        // Limit iterations at corners. A residual never gets applied without a sweep.
        for(int i=0;i<5 && left.lengthSqr()>1e-16;i++) {
            var box=start.move(total);
            var hit=first(candidates,box,left);
            if(hit==null) { total=total.add(left); break; }
            total=total.add(left.scale(hit.time()));
            var n=hit.normal();
            var rest=left.scale(1-hit.time());
            double vn=rest.dot(n);
            if(vn>=0) break;
            if(n.y>=Solid.WALK || n.y<=-Solid.WALK) {
                // Resolve shallow slopes vertically on both sides. Projecting an upward
                // jump onto the underside would inject sideways travel on every tick.
                rest=rest.add(0,-vn/n.y,0);
            } else {
                // 陡的侧面只在水平方向让开，竖直速度不变：歪着的箱子不会吃掉起跳，走着也不会被它往上带。
                double flat=n.x*n.x+n.z*n.z;
                rest=rest.subtract(new Vec3(n.x,0,n.z).scale(vn/flat));
            }
            left=clipWorld(e,start.move(total),rest);
        }
        if(grounded && total.y<=0 && total.horizontalDistanceSqr()>1e-12) {
            var box=start.move(total);
            var down=new Vec3(0,-Math.min(.6,total.horizontalDistance()*1.2+.002),0);
            var hit=first(candidates,box,down);
            if(floor(hit)) total=total.add(clipWorld(e,box,down.scale(hit.time())));
        }
        if(total.equals(vanilla)) return vanilla;
        // Vanilla can step over real blocks. Only clip again if our correction changed the path.
        Vec3 safe=clipWorld(e,start,total);
        if(safe.distanceToSqr(total)>1e-14) {
            var hit=first(candidates,start,safe);
            if(hit!=null) safe=safe.scale(hit.time());
        }
        // 原版拿 y 完全相等判断有没有上下撞着：分段相加差一个末位就会把起跳速度清零
        return safe.y!=vanilla.y && Math.abs(safe.y-vanilla.y)<1e-7 ? new Vec3(safe.x,vanilla.y,safe.z) : safe;
    }

    // A rider stays upright. As a slope turns, the highest foot corner changes even
    // when the local anchor is fixed. Resolve that small difference vertically.
    static Vec3 settle(Solid[] solids,AABB box,Vec3 want,double angle) {
        double margin=Math.min(.125,.002+angle*(box.getXsize()+box.getZsize()));
        var above=box.move(want).move(0,margin,0);
        var down=new Vec3(0,-2*margin,0);
        double time=Double.POSITIVE_INFINITY;
        for(var solid:solids) {
            var hit=solid.sweep(above,down);
            if(floor(hit) && hit.depth()==0) time=Math.min(time,hit.time());
        }
        return Double.isFinite(time)?want.add(0,margin+down.y*time,0):want;
    }

    /**
     * 被带着走、被推开不是自己走的，不能冲掉自己那一步的结果：撞没撞上丢了疾跑会断断续续，
     * 踩没踩着地丢了这一刻就跳不起来。离开边缘的由它自己下一步更正。
     */
    private static void shift(Entity e,Vec3 d) {
        boolean ground=e.onGround(), side=e.horizontalCollision, slight=e.minorHorizontalCollision;
        Entity previous = CARRY.get();
        CARRY.set(e);
        ACTIVE_CARRIES.incrementAndGet();
        try { e.move(MoverType.SELF,d); }
        finally {
            ACTIVE_CARRIES.decrementAndGet();
            if (previous == null) CARRY.remove(); else CARRY.set(previous);
        }
        e.horizontalCollision=side;
        e.minorHorizontalCollision=slight;
        if(ground && d.y<=.05) e.setOnGround(true);
    }

    /** 刚体挡不住也会过来，身体可能陷进去一点。每刻推出来一些，不然会卡住脚。 */
    public static void free(Entity e) {
        var world=Platforms.WORLDS.get(e.level());
        if(world==null || !eligible(e)) return;
        Vec3 total=Vec3.ZERO;
        for(int i=0;i<4;i++) {
            var box=e.getBoundingBox().move(total);
            Solid.Hit worst=null;
            for(var p:world.near(e,box)) if(p.body || p.half) {
                var h=penetration(p.solids(box),box);
                if(h!=null && h.depth()>.001 && (worst==null || h.depth()>worst.depth())) worst=h;
            }
            if(worst==null) break;
            var n=worst.normal();
            double flat=n.horizontalDistance(), depth=worst.depth()+Solid.EPS;
            Vec3 d;
            if(n.y>=Solid.WALK) d=new Vec3(0,depth/n.y,0);
            else if(flat>.1) d=new Vec3(n.x,0,n.z).scale(depth/(flat*flat));   // 踩在地上往下推不动，往旁边让
            else d=n.scale(depth);
            if(d.length()>.2) d=d.normalize().scale(.2);
            d=clipWorld(e,box,d);
            if(d.lengthSqr()<1e-12) break;
            total=total.add(d);
        }
        if(total.lengthSqr()>1e-10) shift(e,total);
    }

    private static final class Shift {
        Entity entity;
        Vec3 delta, anchor, slide;
        boolean riding, jumping;
    }

    /** One record per unique entity; clear references on both success and early return.
     * Nested moves from script hooks must not overwrite the outer collision plan. */
    private static final class CarryPlan {
        Shift[] entries=new Shift[8];
        final it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet<Entity> seen =
                new it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet<>();
        boolean busy;
        int size;

        Shift take(Entity e) {
            if (size==entries.length) entries=java.util.Arrays.copyOf(entries,size*2);
            Shift move=entries[size];
            if (move==null) entries[size]=move=new Shift();
            size++;
            move.entity=e;
            move.delta=Vec3.ZERO;
            move.riding=move.jumping=false;
            return move;
        }

        void release() {
            for (int i=0;i<size;i++) {
                Shift move=entries[i];
                move.entity=null;
                move.delta=move.anchor=move.slide=null;
            }
            size=0;
            seen.clear();
            busy=false;
        }
    }

    private static final ThreadLocal<CarryPlan> PLANS=ThreadLocal.withInitial(CarryPlan::new);

    /** 静摩擦能给的加速度，按原版重力的几成算：普通地面大约 11 格/秒²，比真鞋底稳一点。 */
    private static final double HOLD=.6;

    private static Vec3 flat(Vec3 v) { return new Vec3(v.x,0,v.z); }

    /**
     * 脚底相对甲板该滑多少（格/刻）。甲板的速度变得不比摩擦给得起的快就完全跟着，不漂；
     * 变得更快就只跟上给得起的那部分，剩下的是滑动，追平了重新踩稳。
     */
    private static Vec3 slip(Platform p,Entity e,java.util.function.UnaryOperator<Vec3> flow) {
        double grip=com.gaodynasty.gdynworld.internal.config.GdynServerConfig.footGrip();
        if(flow==null || grip<=0) return null;
        var ride=p.world.rides.get(e);
        long now=p.world.level.getGameTime();
        if(ride!=null && ride.tick==now && ride.platform!=p && !ride.air) return null;   // 同时踩着两个，听先动的
        Vec3 deck=flat(flow.apply(e.position()));
        Vec3 was=ride!=null && now-ride.tick<=2 ? flat(ride.carried) : e.tickCount<20 ? deck : Vec3.ZERO;
        Vec3 need=deck.subtract(was);
        var at=e.getOnPos();
        var state=e.level().getBlockState(at);
        float slick=state.getFriction(e.level(),at,e);
        if(e instanceof LivingEntity living) {
            var f=LivingMotion.of(living);
            slick=LivingMotion.friction(living,slick,f,f.materials()?LivingMotion.surface(living,state.getBlock()):null);
        }
        double rub=com.gaodynasty.gdynworld.internal.physics.backend.Surfaces.rub(slick);
        double most=rub*HOLD*grip*e.getGravity(), much=need.length();
        if(much<=most) return Vec3.ZERO;
        // 滑起来以后和原版松开方向键停步一样快：普通地面每刻剩 0.546，冰上 0.89
        double left=Math.pow(Math.min(.99,slick*.91),grip);
        return need.scale(-left);
    }

    /** 这里站得下人，不和任何物体重叠。 */
    public static boolean clear(Entity e,AABB box) { return clear(e,box,null); }
    /** except 不算。 */
    public static boolean clear(Entity e,AABB box,Platforms.Surface except) {
        var world=Platforms.WORLDS.get(e.level());
        if(!e.level().noCollision(e,box)) return false;
        if(world!=null) for(var p:world.near(e,box)) if((except==null || except.id()!=p.id) && penetration(p.solids(box),box)!=null) return false;
        return true;
    }

    /** 往下多远踩到物体，踩不到是 -1。 */
    public static double drop(Entity e,AABB box,double most) {
        var world=Platforms.WORLDS.get(e.level());
        var down=new Vec3(0,-most,0);
        var hit=world==null?null:first(world.near(e,box.expandTowards(down)),box,down);
        return floor(hit)?hit.time()*most:-1;
    }

    /** 一小步里推开超过这么远，就是卡在缝里了。 */
    private static final double WEDGED=.4;

    // Try the whole platform step before moving anybody. If there is no safe slide, stall the
    // platform instead of forcing an entity into a wall or teleporting it out through the deck.
    static boolean advance(Platform p,Pose target,long revision,java.util.function.UnaryOperator<Vec3> flow) {
        var old=p.pose;
        double angle=old.rotation().difference(target.rotation(),new Quaterniond()).angle();
        angle=Math.min(angle,2*Math.PI-angle);
        double distance=old.position().distanceTo(target.position())+angle*p.radius;
        if(distance>32) return false;
        var region=new AABB(old.position(),target.position()).inflate(p.radius+.01);
        var entities=p.world.level.getEntitiesOfClass(Entity.class,region,p.body?e->!remote(e) && carriedHere(e):Movement::carriedHere);
        if(entities.isEmpty()) {
            p.install(target,p.body?null:p.geometry(target));
            return true;
        }
        CarryPlan plan=PLANS.get();
        if (plan.busy) plan=new CarryPlan();
        plan.busy=true;
        try {
            return solveCarry(p,target,revision,flow,old,angle,distance,entities,plan);
        } finally {
            plan.release();
            if (plan.entries.length>1024 && PLANS.get()==plan) PLANS.remove();
        }
    }

    private static boolean solveCarry(Platform p,Pose target,long revision,
            java.util.function.UnaryOperator<Vec3> flow,Pose old,double angle,double distance,
            List<Entity> entities,CarryPlan plan) {
        AABB sweep=p.bounds.inflate(distance+.01);
        for (int i=0;i<entities.size();i++) {
            Entity e=entities.get(i);
            AABB b=e.getBoundingBox();
            if (!b.intersects(sweep) || Platforms.hidden(e,p) || !plan.seen.add(e)) continue;
            Shift move=plan.take(e);
            if (supported(p,b) && !(e instanceof Player player && player.getAbilities().flying)) {
                if (e.getDeltaMovement().y<=.01) move.riding=true;
                else if (!(e instanceof ServerPlayer)) move.jumping=true;
            }
        }
        if (plan.size==0) {
            p.install(target,p.body?null:p.geometry(target));
            return true;
        }
        int steps=Math.max(1,(int)Math.ceil(distance/.125));
        for (int i=0;i<plan.size;i++) {
            Shift move=plan.entries[i];
            if (!move.riding) continue;
            move.anchor=old.local(move.entity.position());
            move.slide=slip(p,move.entity,flow);
        }
        // 大船只看生物附近的那些盒子
        int[] pick=null;
        if(p.body) {
            AABB all=null;
            for(int i=0;i<plan.size;i++) {
                AABB bounds=plan.entries[i].entity.getBoundingBox();
                all=all==null?bounds:all.minmax(bounds);
            }
            pick=all==null?new int[0]:p.near(old,all.inflate(2*distance+.2));
        }
        var before=p.geometry(old,pick);
        Solid[] next=null;
        for(int i=1;i<=steps;i++) {
            Pose frame=i==steps?target:old.interpolate(target,(double)i/steps);
            next=p.geometry(frame,pick);
            for(int slot=0;slot<plan.size;slot++) {
                Shift entry=plan.entries[slot];
                var e=entry.entity;
                Vec3 pos=e.position(), at=entry.delta;
                AABB current=e.getBoundingBox().move(at);
                boolean riding=entry.riding;
                Vec3 want=riding?frame.world(entry.anchor).subtract(pos.add(at)):Vec3.ZERO;
                Vec3 slide=entry.slide;
                if(slide!=null && slide!=Vec3.ZERO) want=want.add(slide.scale((double)i/steps));
                // Riders already move in the rigid frame. Subtracting only the mesh centre
                // velocity invents a second impact at an off-centre rotating rail. Resolve
                // the upright footprint against the new pose below, every <= 1/8 block.
                for(int j=0;!riding && j<next.length;j++) {
                    Vec3 travel=next[j].pose.position().subtract(before[j].pose.position());
                    Vec3 relative=want.subtract(travel);
                    var hit=before[j].sweep(current,relative);
                    if(hit!=null && hit.depth()==0 && relative.dot(hit.normal())<0) {
                        var n=hit.normal();
                        double push=-relative.dot(n)*(1-hit.time());
                        want=n.y<=-Solid.WALK?want.add(0,push/n.y,0):want.add(n.scale(push));
                    }
                }
                if(riding && angle>1e-9) want=settle(next,current,want,angle/steps);
                Vec3 d=clipWorld(e,current,want);
                for(int k=0;k<4;k++) {
                    var hit=penetration(next,current.move(d));
                    if(hit==null) break;
                    var n=hit.normal();
                    double depth=hit.depth()+Solid.EPS;
                    // A rotating ceiling can penetrate even without translation. Stop
                    // when pinned to the ground instead of repeatedly shoving sideways.
                    var corrected=Math.abs(n.y)>=Solid.WALK?d.add(0,depth/n.y,0):d.add(n.scale(depth));
                    if(riding && Math.abs(n.y)<Solid.WALK) corrected=settle(next,current,corrected,angle/steps);
                    d=clipWorld(e,current,corrected);
                }
                if(p.body && d.distanceToSqr(want)>WEDGED*WEDGED) {
                    // 上下左右都顶着方块（歪着的船上刚点着的 TNT）：推哪边都会挤穿，留在原处跟着走
                    entry.delta=at.add(clipWorld(e,current,want));
                    continue;
                }
                if(penetration(next,current.move(d))!=null) return false;
                var swept=current.expandTowards(d).inflate(1e-6);
                for(var other:p.world.near(swept)) if(other!=p)
                    for(var solid:other.solids(swept)) {
                        var hit=solid.sweep(current,d);
                        if(hit!=null && hit.time()<1-Solid.EPS && hit.normal().dot(d)<0) return false;
                    }
                entry.delta=at.add(d);
            }
            before=next;
        }
        for(int i=0;i<plan.size;i++) {
            var e=plan.entries[i].entity;
            var d=plan.entries[i].delta;
            if(d.lengthSqr()<1e-14) continue;
            if(clipWorld(e,e.getBoundingBox(),d).distanceToSqr(d)>1e-12) return false;
        }
        p.install(target,p.body?null:next);
        // A jump may be queued before LevelTick.Pre. Do not pin the feet in that case,
        // but keep the contact-point velocity until the first airborne tick.
        for(int i=0;i<plan.size;i++) {
            if(!plan.entries[i].jumping) continue;
            var e=plan.entries[i].entity;
            var d=target.world(old.local(e.position())).subtract(e.position());
            var ride=p.world.rides.get(e);
            if(p.body && (ride==null || !ride.air)) shift(e,clipWorld(e,e.getBoundingBox(),flat(d)));
            if(ride==null || !ride.air) p.world.rides.put(e,new Platforms.Ride(p,p.world.level.getGameTime(),d,d));
        }
        for(int i=0;i<plan.size;i++) {
            Shift move=plan.entries[i];
            if(move.delta.lengthSqr()<1e-14) continue;
            if(p.closed) break;
            var e=move.entity;
            var start=e.position();
            shift(e,move.delta);
            if(move.riding && supported(p,e.getBoundingBox())) {
                e.setOnGround(true);
                e.resetFallDistance();
                // The local player integrates its own velocity. Server mobs do so on the server.
                if(!remote(e)) {
                    Vec3 went=e.position().subtract(start), carried=went, slide=move.slide;
                    if(slide!=null) {
                        Vec3 deck=flat(flow.apply(start));
                        // 滑着撞上了栏杆，就只剩真滑动的那么多
                        carried=slide==Vec3.ZERO?deck:deck.add(flat(went.subtract(target.world(move.anchor).subtract(start))));
                    }
                    p.world.rides.put(e,new Platforms.Ride(p,p.world.level.getGameTime(),carried,went));
                }
            }
            if(e instanceof ServerPlayer player && player.connection!=null) {
                CarryHistory.record(p,player,revision,start,move.riding);
            } else if(e.level().isClientSide && !p.body) {
                PlatformPayload.acknowledge(p,revision);
            }
        }
        return true;
    }
    private static Solid.Hit penetration(Solid[] solids,AABB box) {
        Solid.Hit worst=null;
        for(var s:solids) if(s.bounds.intersects(box)) {
            var h=s.sweep(box,Vec3.ZERO);
            if(h!=null && (worst==null || h.depth()>worst.depth())) worst=h;
        }
        return worst;
    }
}

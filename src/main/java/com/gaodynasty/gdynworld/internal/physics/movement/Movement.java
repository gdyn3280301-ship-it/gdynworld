package com.gaodynasty.gdynworld.internal.physics.movement;

import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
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

    public static boolean carrying(Entity e) { return CARRY.get()==e; }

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
    static boolean eligible(Entity e) {
        return e instanceof LivingEntity && e.isAlive() && !e.noPhysics && !e.isSpectator() && !e.isPassenger() &&
                (!e.level().isClientSide || e instanceof Player p && p.isLocalPlayer()) && !Sable.carries(e);
    }

    private static Solid.Hit first(List<Platform> candidates,AABB box,Vec3 motion) {
        Solid.Hit best=null;
        var range=box.expandTowards(motion).inflate(1e-6);
        for(var p:candidates) for(var s:p.solids) {
            if(!range.intersects(s.bounds)) continue;
            var hit=s.sweep(box,motion);
            if(hit==null || (hit.depth()>0 && hit.normal().dot(motion)>=0)) continue;
            if(best==null || hit.time()<best.time() ||
                    hit.time()==best.time() && hit.normal().y>best.normal().y) best=hit;
        }
        return best;
    }
    private static boolean floor(Solid.Hit hit) {
        return hit!=null && hit.normal().y>=Solid.WALK && hit.depth()<.003;
    }
    static boolean supported(Platform p,AABB box) {
        for(var solid:p.solids) if(floor(solid.sweep(box,DOWN))) return true;
        return false;
    }
    static boolean underCeiling(Platform p,AABB box) {
        var up=new Vec3(0,.002,0);
        for(var solid:p.solids) {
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
        var nearby=world.near(foot.expandTowards(down));
        return !nearby.isEmpty() && floor(first(nearby,foot,down));
    }
    public static boolean standing(Entity e) {
        var world=Platforms.WORLDS.get(e.level());
        if(world==null || !eligible(e)) return false;
        var box=e.getBoundingBox();
        for(var p:world.near(box.inflate(.003))) if(supported(p,box)) return true;
        return false;
    }
    // The packet listener can otherwise restore the raw client Y even after move() clipped
    // a fall against a thin surface. Validate the full path, including a clear endpoint.
    public static boolean crosses(Entity e,AABB start,AABB end) {
        var world=Platforms.WORLDS.get(e.level());
        if(world==null || !eligible(e)) return false;
        var delta=end.getCenter().subtract(start.getCenter());
        if(delta.lengthSqr()<1e-12) return false;
        var candidates=world.near(start.minmax(end));
        if(candidates.isEmpty()) return false;
        for(var p:candidates) for(var solid:p.solids) {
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

    /** Start with the vanilla result, and re-check world geometry for any added slide or rise. */
    public static Vec3 resolve(Entity e,Vec3 requested,Vec3 vanilla) {
        var world=Platforms.WORLDS.get(e.level());
        if(world==null || !eligible(e) || CARRY.get()==e) return vanilla;
        AABB start=e.getBoundingBox();
        var candidates=world.near(start.expandTowards(vanilla).inflate(.001, .65, .001));
        if(candidates.isEmpty()) return vanilla;
        boolean grounded=requested.y<=0 && floor(first(candidates,start,DOWN));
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
                    if(floor(landing) && landing.depth()==0 && first(candidates,start,up)==null
                            && first(candidates,raised,across)==null
                            && clipWorld(e,start,up).distanceToSqr(up)<1e-14
                            && clipWorld(e,raised,across).distanceToSqr(across)<1e-14) {
                        var settle=clipWorld(e,end,down.scale(landing.time()));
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
                if(floor(support) && clipWorld(e,start,across).distanceToSqr(across)<1e-14) {
                    var drop=down.scale(support.time());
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
                rest=rest.subtract(n.scale(vn));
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
        return safe;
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

    private record Shift(LivingEntity entity, Vec3 delta, boolean riding) {}

    // Try the whole platform step before moving anybody. If there is no safe slide, stall the
    // platform instead of forcing an entity into a wall or teleporting it out through the deck.
    static boolean advance(Platform p,Pose target,long revision) {
        var old=p.pose;
        double angle=old.rotation().difference(target.rotation(),new Quaterniond()).angle();
        angle=Math.min(angle,2*Math.PI-angle);
        double distance=old.position().distanceTo(target.position())+angle*p.radius;
        if(distance>32) return false;
        var region=new AABB(old.position(),target.position()).inflate(p.radius+.01);
        var entities=p.world.level.getEntitiesOfClass(LivingEntity.class,region,Movement::eligible);
        if(entities.isEmpty()) {
            p.world.unindex(p);
            p.install(target,p.geometry(target));
            return true;
        }
        Map<LivingEntity,Vec3> shifts=new LinkedHashMap<>();
        Set<LivingEntity> riders=new HashSet<>();
        List<LivingEntity> jumping=new ArrayList<>();
        for(var e:entities) {
            var b=e.getBoundingBox();
            if(b.intersects(p.bounds.inflate(distance+.01))) {
                shifts.put(e,Vec3.ZERO);
                if(supported(p,b) && !(e instanceof Player player && player.getAbilities().flying)) {
                    if(e.getDeltaMovement().y<=.01) riders.add(e);
                    else if(!(e instanceof ServerPlayer)) jumping.add(e);
                }
            }
        }
        int steps=shifts.isEmpty()?1:Math.max(1,(int)Math.ceil(distance/.125));
        Map<LivingEntity,Vec3> anchors=new HashMap<>();
        for(var rider:riders) anchors.put(rider,old.local(rider.position()));
        var before=p.solids;
        Solid[] next=null;
        for(int i=1;i<=steps;i++) {
            Pose frame=i==steps?target:old.interpolate(target,(double)i/steps);
            next=p.geometry(frame);
            for(var entry:shifts.entrySet()) {
                var e=entry.getKey();
                Vec3 pos=e.position(), at=entry.getValue();
                AABB current=e.getBoundingBox().move(at);
                boolean riding=riders.contains(e);
                Vec3 want=riding?frame.world(anchors.get(e)).subtract(pos.add(at)):Vec3.ZERO;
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
                if(penetration(next,current.move(d))!=null) return false;
                var swept=current.expandTowards(d).inflate(1e-6);
                for(var other:p.world.near(swept)) if(other!=p)
                    for(var solid:other.solids) {
                        var hit=solid.sweep(current,d);
                        if(hit!=null && hit.time()<1-Solid.EPS && hit.normal().dot(d)<0) return false;
                    }
                entry.setValue(at.add(d));
            }
            before=next;
        }
        List<Shift> moves=new ArrayList<>();
        for(var entry:shifts.entrySet()) {
            var e=entry.getKey();
            var d=entry.getValue();
            if(d.lengthSqr()<1e-14) continue;
            if(clipWorld(e,e.getBoundingBox(),d).distanceToSqr(d)>1e-12) return false;
            moves.add(new Shift(e,d,riders.contains(e)));
        }
        p.world.unindex(p);
        p.install(target,next);
        // A jump may be queued before LevelTick.Pre. Do not pin the feet in that case,
        // but keep the contact-point velocity until the first airborne tick.
        for(var e:jumping) {
            var d=target.world(old.local(e.position())).subtract(e.position());
            p.world.contacts.put(e,new Platforms.Contact(p,p.world.level.getGameTime(),d));
        }
        for(var move:moves) {
            if(p.closed) break;
            var e=move.entity;
            var start=e.position();
            CARRY.set(e);
            try { e.move(MoverType.SELF,move.delta); }
            finally { CARRY.remove(); }
            if(move.riding && supported(p,e.getBoundingBox())) {
                e.setOnGround(true);
                e.resetFallDistance();
                // The local player integrates its own velocity. Server mobs do so on the server.
                if(!(e instanceof ServerPlayer)) p.world.contacts.put(e,new Platforms.Contact(p,
                        p.world.level.getGameTime(),e.position().subtract(start)));
            }
            if(e instanceof ServerPlayer player && player.connection!=null) {
                CarryHistory.record(p,player,revision,start,move.riding);
            } else if(e.level().isClientSide) {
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

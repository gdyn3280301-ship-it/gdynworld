package com.gaodynasty.gdynworld.internal.portal;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.NpcCommands;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.move.GroundMode;
import com.gaodynasty.gdynworld.internal.npc.task.MoveTask;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Single physical aperture. Only explicitly dimensioned orders may cross levels.
 * Transfers run after entity movement, never inside the executing behavior tree. */
public final class PortalRoute implements Node {
    private static final Map<GdynNpc,PortalRoute> ARMED=new WeakHashMap<>();
    private final Way way;
    private final ServerLevel destination;
    private final Vec3 goal;
    private Vec3 before;
    private boolean arrived, failed;
    private int ticks;

    private PortalRoute(Way way, ServerLevel destination, Vec3 goal) {
        this.way=way;
        this.destination=destination;
        this.goal=goal;
    }

    private static Vec3 foot(Door d) { return d.point(0,-.5); }
    public Vec3 entry() { return foot(way.in).add(way.in.normal().scale(1.1)); }

    public static PortalRoute find(GdynNpc npc, ServerLevel destination, Vec3 goal) {
        if (!(npc.level() instanceof ServerLevel level) || !Doors.some || !GdynServerConfig.portals()
                || npc.isPassenger() || npc.isVehicle()) return null;
        boolean remote=destination!=level;
        double best=remote ? Double.POSITIVE_INFINITY : npc.position().distanceTo(goal)-3;
        if (best<=0) return null;
        PortalRoute chosen=null;
        for (Door in:Doors.all(level)) {
            Doors set=Doors.of(level);
            Door out;
            if (remote) {
                var exit=set.exit(in.id());
                if (exit==null || exit.level()!=destination) continue;
                out=exit.door();
            } else out=set.get(in.to());
            if (out==null || in.up().y<.995 || out.up().y<.995) continue;
            double cost=npc.position().distanceTo(foot(in))+goal.distanceTo(foot(out));
            if (cost>=best || !destination.hasChunkAt(BlockPos.containing(out.at()))) continue;
            Way way=new Way(in,out);
            Vec3 center=foot(in).add(0,npc.getBbHeight()*.5,0);
            if (!way.fits(npc) || !in.within(center,0) || !out.within(way.point(center),0)) continue;
            PortalRoute route=new PortalRoute(way,destination,goal);
            if (!level.hasChunkAt(BlockPos.containing(route.entry()))) continue;
            best=cost;
            chosen=route;
        }
        return chosen;
    }

    private boolean valid(GdynNpc npc) {
        if (!npc.isAlive() || npc.isPassenger() || npc.isVehicle() || !GdynServerConfig.portals()
                || !way.fits(npc) || !destination.hasChunkAt(BlockPos.containing(way.out.at()))) return false;
        Doors set=Doors.of((ServerLevel)npc.level());
        if (set.get(way.in.id())!=way.in) return false;
        if (npc.level()==destination) return set.get(way.in.to())==way.out;
        var exit=set.exit(way.in.id());
        return exit!=null && exit.level()==destination && exit.door()==way.out;
    }

    @Override public Status tick(GdynNpc npc) {
        if (arrived) return Status.SUCCESS;
        if (failed || ++ticks>70 || !valid(npc) || npc.position().distanceToSqr(entry())>9)
            return Status.FAILURE;
        before=npc.position().add(0,npc.getBbHeight()*.5,0);
        ARMED.put(npc,this);
        GroundMode.INSTANCE.steer(npc,foot(way.in).subtract(way.in.normal().scale(.9)),1);
        return Status.RUNNING;
    }

    @Override public void stop(GdynNpc npc) {
        ARMED.remove(npc,this);
        npc.getNavigation().stop();
    }

    static void crossed(Entity e,Door in) {
        if (e instanceof GdynNpc npc) {
            var route=ARMED.remove(npc);
            if (route!=null) {
                route.arrived=route.way.in==in && npc.level()==route.destination;
                route.failed=!route.arrived;
            }
        }
    }

    static void finish(ServerLevel level) {
        if (ARMED.isEmpty()) return;
        for (var npc:List.copyOf(ARMED.keySet())) {
            if (npc.level()!=level) continue;
            PortalRoute route=ARMED.remove(npc);
            if (route!=null && route.destination!=level && route.valid(npc)) route.transfer(npc);
        }
    }

    private void transfer(GdynNpc npc) {
        Vec3 now=npc.position().add(0,npc.getBbHeight()*.5,0);
        double front=way.in.front(now);
        if (way.in.hit(way.in,before,now)==null) {
            // Body-only links do not cut holes in terrain. At a flush wall the
            // leading face reaches the aperture but the centre cannot cross it.
            double reach=(Math.abs(way.in.normal().x)+Math.abs(way.in.normal().z))*npc.getBbWidth()*.5;
            if (!npc.horizontalCollision || front<0 || front>reach+.025
                    || way.in.front(before)<front-1e-4 || !way.in.within(now,0)) return;
            now=now.subtract(way.in.normal().scale(front));
        }
        failed=true;
        Vec3 center=way.point(now);
        if (!way.out.within(center,0)) return;
        double scale=way.in.resize() ? way.scale() : 1;
        double half=npc.getBbWidth()*scale*.5, height=npc.getBbHeight()*scale;
        Vec3 at=center.subtract(0,height*.5,0);
        at=at.add(way.out.normal().scale(Math.max(0,half+.1-way.out.front(at))));
        var box=new AABB(at.x-half,at.y,at.z-half,at.x+half,at.y+height,at.z+half).deflate(1e-4);
        if (!destination.getWorldBorder().isWithinBounds(box)
                || !destination.hasChunkAt(BlockPos.containing(box.minX,box.minY,box.minZ))
                || !destination.hasChunkAt(BlockPos.containing(box.maxX,box.minY,box.maxZ))
                || !destination.noCollision(box)
                || !destination.getBlockCollisions(null,new AABB(box.minX,box.minY-.6,box.minZ,
                        box.maxX,box.minY,box.maxZ)).iterator().hasNext()) return;
        var angles=way.look(npc.getYRot(),npc.getXRot(),0);
        Vec3 velocity=way.rotate(npc.getDeltaMovement()).scale(scale);
        var policy=npc.pathPolicy();
        var transition=new DimensionTransition(destination,at,velocity,angles[0],angles[1],
                DimensionTransition.PLACE_PORTAL_TICKET);
        if (npc.changeDimension(transition) instanceof GdynNpc moved && moved.level()==destination) {
            Doors.resize(moved,way,Vec3.ZERO);
            moved.getNavigation().stop();
            if (!NpcCommands.order(null,moved,new MoveTask(goal,policy)))
                com.mojang.logging.LogUtils.getLogger().warn("NPC {} declined continuation after portal {}",moved.getUUID(),way.in.id());
        }
    }
}

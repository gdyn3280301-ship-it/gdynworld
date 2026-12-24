package com.gaodynasty.gdynworld.internal.physics.movement;

import com.gaodynasty.gdynworld.api.physics.BlockMotion.*;
import com.gaodynasty.gdynworld.api.physics.Colliders.*;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockCollisions;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static com.gaodynasty.gdynworld.internal.physics.movement.Solid.EPS;

/** Move the world AABBs in the inverse direction so all existing SAT axes and BVHs stay valid. */
public final class BlockSweep {
    public static boolean overlaps(Pose a,Box first,Pose b,Box second) {
        var frame=new Pose(b.world(second.local().position()),b.rotation().mul(second.local().rotation()));
        var relative=new Pose(frame.local(a.position()),frame.rotation().invert().mul(a.rotation()));
        var h=second.size().scale(.5);
        var hit=new Solid(relative,first).sweep(new AABB(Vec3.ZERO,Vec3.ZERO).inflate(h.x,h.y,h.z),Vec3.ZERO);
        return hit!=null && hit.depth()>EPS;
    }

    private final ServerLevel level;
    private final Solid[] solids;
    private final Options options;
    private final Long2DoubleOpenHashMap responses = new Long2DoubleOpenHashMap();
    private int cells = 262144, boxes = 32768;
    private Status failure;
    private record Obstacle(BlockPos pos, VoxelShape shape) {}

    private BlockSweep(ServerLevel level, Solid[] solids, Options options) {
        this.level=level;
        this.solids=solids;
        this.options=Objects.requireNonNull(options);
        responses.defaultReturnValue(-1);
    }

    public static Result query(ServerLevel level, Shape shape, Pose start, Vec3 delta, Options options, boolean slide) {
        check(level,delta);
        var parts=new Solid[shape.boxes().size()+shape.meshes().size()];
        int i=0;
        for(var box:shape.boxes()) parts[i++]=new Solid(start,box);
        for(var mesh:shape.meshes()) parts[i++]=new Solid(start,MeshIndex.shared(mesh));
        return new BlockSweep(level,parts,options).solve(delta,slide);
    }

    static Result query(Platform platform, Vec3 delta, Options options, boolean slide) {
        if(platform.closed || !(platform.world.level instanceof ServerLevel level))
            throw new IllegalStateException("Expected an active server collider");
        check(level,delta);
        return new BlockSweep(level,platform.solids(),options).solve(delta,slide);
    }

    private static void check(ServerLevel level, Vec3 delta) {
        if(!level.getServer().isSameThread()) throw new IllegalStateException("Use the server thread");
        if(!(delta.lengthSqr()<=32*32)) throw new IllegalArgumentException("Translation must be finite and <=32 blocks");
    }

    // Count the padded volume scanned by vanilla, including speculative step probes.
    // Check the swept region before querying. Vanilla also probes neighbouring cells
    // for overhanging collision shapes (e.g. fences) using getChunkForCollisions.
    private boolean available(AABB area) {
        long cost=(long)(Mth.ceil(area.getXsize())+4)*(Mth.ceil(area.getYsize())+4)*(Mth.ceil(area.getZsize())+4);
        if(cost>cells) { failure=Status.LIMIT; return false; }
        cells-=(int)cost;
        for(int x=Mth.floor(area.minX)>>4;x<=Mth.floor(area.maxX)>>4;x++)
            for(int z=Mth.floor(area.minZ)>>4;z<=Mth.floor(area.maxZ)>>4;z++)
                if(level.getChunkSource().getChunkNow(x,z)==null) {
                    failure=Status.UNLOADED;
                    return false;
                }
        return true;
    }

    private double response(BlockPos pos) {
        long key=pos.asLong();
        double value=responses.get(key);
        if(value<0) {
            value=options.filter().response(pos,level.getBlockState(pos));
            if(!(value>=0 && value<=1)) throw new IllegalArgumentException("Block response outside [0,1]");
            responses.put(key,value);
        }
        return value;
    }

    private Contact cast(Vec3 offset, Vec3 motion, boolean includeSlow) {
        Vec3 inverse=motion.reverse();
        Contact best=null;
        for(int part=0;part<solids.length;part++) {
            var solid=solids[part];
            var area=solid.bounds.move(offset).expandTowards(motion).inflate(2*EPS);
            if(!available(area)) return null;
            var blocks=new BlockCollisions<>(level,null,area,false,(pos,shape)->new Obstacle(pos.immutable(),shape));
            while(blocks.hasNext()) {
                var obstacle=blocks.next();
                double response=response(obstacle.pos);
                if(response==1 || response>0 && !includeSlow) continue;
                for(var box:obstacle.shape.toAabbs()) {
                    if(--boxes<0) { failure=Status.LIMIT; return null; }
                    var hit=solid.sweep(box.move(-offset.x,-offset.y,-offset.z),inverse);
                    if(hit==null) continue;
                    var normal=hit.normal().reverse();
                    if(hit.depth()>EPS && response==0) {
                        failure=Status.OVERLAP;
                        return new Contact(obstacle.pos,normal,0,0,part,offset,box);
                    }
                    if(hit.depth()==0 && motion.dot(normal)>=-EPS) continue;
                    if(best==null || hit.time()<best.fraction()-EPS ||
                            Math.abs(hit.time()-best.fraction())<=EPS &&
                            (response<best.response() || response==best.response() && normal.y>best.normal().y))
                        best=new Contact(obstacle.pos,normal,hit.time(),response,part,offset.add(motion.scale(hit.time())),box);
                }
            }
        }
        return best;
    }

    // Clip the twelve edges of each box against the other. The mean of the
    // surviving segments lies in the convex intersection, including edge hits.
    public static Vec3 boxPoint(Pose start,Box box,Vec3 offset,AABB obstacle) {
        var moving=new Pose(start.world(box.local().position()).add(offset),start.rotation().mul(box.local().rotation()));
        var fixed=new Pose(obstacle.getCenter());
        var a=box.size().scale(.5);
        var b=new Vec3(obstacle.getXsize(),obstacle.getYsize(),obstacle.getZsize()).scale(.5);
        var points=new ArrayList<Vec3>();
        clipEdges(moving,a,fixed,b,points);
        clipEdges(fixed,b,moving,a,points);
        if(points.isEmpty()) return null;
        var sum=Vec3.ZERO;
        for(var point:points) sum=sum.add(point);
        return sum.scale(1.0/points.size());
    }

    private static void clipEdges(Pose from,Vec3 size,Pose to,Vec3 limit,List<Vec3> points) {
        Vec3[] corners=new Vec3[8];
        for(int i=0;i<8;i++) corners[i]=to.local(from.world(new Vec3(
                (i&1)==0?-size.x:size.x,(i&2)==0?-size.y:size.y,(i&4)==0?-size.z:size.z)));
        for(int i=0;i<8;i++) for(int bit=1;bit<=4;bit*=2) {
            if((i&bit)!=0) continue;
            var p=corners[i];
            var d=corners[i|bit].subtract(p);
            double lo=0,hi=1;
            for(var axis:net.minecraft.core.Direction.Axis.values()) {
                double x=p.get(axis),v=d.get(axis),r=limit.get(axis)+EPS;
                if(Math.abs(v)<1e-12) {
                    if(Math.abs(x)>r) { hi=-1; break; }
                } else {
                    double t=-x/v,h=r/Math.abs(v);
                    lo=Math.max(lo,t-h);
                    hi=Math.min(hi,t+h);
                }
            }
            if(lo<=hi) points.add(to.world(p.add(d.scale((lo+hi)*.5))));
        }
    }

    private static final class Route {
        Vec3 at=Vec3.ZERO;
        final List<Vec3> path=new ArrayList<>();
        final List<Contact> hits=new ArrayList<>();
        boolean side, slowed;

        void advance(Vec3 motion, Contact hit) {
            if(hit!=null) hits.add(hit);
            var d=hit==null?motion:motion.scale(hit.fraction());
            if(d.lengthSqr()>1e-20) {
                at=at.add(d);
                path.add(at);
            }
        }
        Result result(boolean stepped) { return new Result(Status.OK,path,hits,stepped); }
    }

    private void travel(Route route, Vec3 motion, boolean slide) {
        for(int i=0;i<6;i++) {
            var hit=cast(route.at,motion,!route.slowed);
            route.advance(motion,hit);
            if(failure!=null || hit==null || !slide) return;
            var rest=motion.scale(1-hit.fraction());
            if(hit.response()>0) {
                route.slowed=true;
                motion=rest.scale(hit.response());
            } else {
                var n=hit.normal();
                route.side|=Math.abs(n.y)<Solid.WALK;
                motion=rest.subtract(n.scale(rest.dot(n)));
            }
            if(motion.lengthSqr()<1e-16) return;
        }
        // Stop at the last verified contact in a corner. Never append unchecked residual motion.
    }

    private Result solve(Vec3 delta, boolean slide) {
        var flat=new Route();
        travel(flat,delta,slide);
        if(failure!=null) return new Result(failure,List.of(),flat.hits,false);
        double rise=options.stepHeight();
        if(!slide || rise==0 || !flat.side || delta.y>0 || delta.horizontalDistanceSqr()<1e-12)
            return flat.result(false);

        // A speculative step may fail or leave loaded terrain. The flat route is already safe.
        var support=cast(Vec3.ZERO,new Vec3(0,-.002,0),false);
        if(failure!=null || support==null || support.normal().y<Solid.WALK) return flat.result(false);
        var step=new Route();
        var up=new Vec3(0,rise,0);
        step.advance(up,cast(Vec3.ZERO,up,false));
        if(failure!=null || step.at.y<EPS) return flat.result(false);
        travel(step,new Vec3(delta.x,0,delta.z),true);
        if(failure!=null || step.at.y>rise+EPS) return flat.result(false);
        var down=new Vec3(0,delta.y-step.at.y-.002,0);
        var landing=cast(step.at,down,false);
        if(failure!=null || landing==null || landing.normal().y<Solid.WALK) return flat.result(false);
        step.advance(down,landing);
        double gain=(step.at.x-flat.at.x)*delta.x+(step.at.z-flat.at.z)*delta.z;
        return gain>EPS && step.at.y>=delta.y-EPS ? step.result(true) : flat.result(false);
    }
}

package com.gaodynasty.gdynworld.internal.physics.movement;

import com.gaodynasty.gdynworld.api.physics.Colliders.SurfaceHit;
import com.gaodynasty.gdynworld.internal.physics.SablePoints;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.*;

/** Clip before vanilla selects the nearest entity, so a nearer mob or block still wins. */
public final class ProjectileSweep {
    private ProjectileSweep() {}

    public static BlockHitResult clip(BlockHitResult vanilla,Entity entity,Vec3 start,Vec3 delta) {
        if(!(entity instanceof Projectile) || entity.noPhysics) return vanilla;
        var world=Platforms.WORLDS.get(entity.level());
        if(world==null || world.all.isEmpty() || !(delta.lengthSqr()>1e-14)) return vanilla;
        var area=new AABB(start,start.add(delta)).inflate(world.sweepRadius()+1e-5);
        var nearby=world.near(area);
        if(nearby.isEmpty()) return vanilla;
        // 船上的方块射线已经打到了，再找它的表面，箭才能插在上面跟着走
        boolean deck=com.gaodynasty.gdynworld.internal.physics.space.FarZone.far(vanilla.getBlockPos());
        double far=deck?vanilla.getLocation().distanceTo(start)/delta.length():0;
        double limit=deck?Math.min(1,far+0.02/delta.length()):vanilla.getType()==HitResult.Type.MISS?1:Math.min(1,
                SablePoints.world(entity.level(),vanilla.getLocation()).distanceTo(start)/delta.length());
        BlockHitResult result=vanilla;
        for(var p:nearby) {
            var b=p.pose;
            var a=p.projectileTick==world.physicsTick()?p.previous:b;
            double angle=a==b?0:2*Math.acos(Math.min(1,Math.abs(a.rotation().dot(b.rotation()))));
            int steps=Math.max(1,(int)Math.ceil(angle/Math.toRadians(2)));
            // Transform each short segment into the latest frame to reuse the existing SAT/BVH.
            Vec3 from=a==b?start:b.world(a.local(start));
            for(int i=0;i<steps && (double)i/steps<limit;i++) {
                double t=(i+1.0)/steps;
                Vec3 to=start.add(delta.scale(t));
                if(i+1<steps) to=b.world(a.interpolate(b,t).local(to));
                Vec3 relative=to.subtract(from);
                var point=new AABB(from,from).inflate(1e-6);
                for(int j:p.near(b,point.expandTowards(relative))) {
                    var hit=p.solid(j).sweep(point,relative);
                    if(hit==null || hit.depth()>0 || relative.dot(hit.normal())>=0) continue;
                    double time=(i+hit.time())/steps;
                    if(time>=limit) continue;
                    limit=time;
                    var frame=a==b?b:a.interpolate(b,time);
                    var location=start.add(delta.scale(time));
                    var cell=deck && Math.abs(time-far)*delta.length()<0.03?vanilla.getBlockPos():net.minecraft.core.BlockPos.containing(location);
                    var normal=frame.rotate(b.local(b.position().add(hit.normal()))).normalize();
                    result=new SurfaceHit(p.id,j,location,frame.local(location),normal,cell,deck?vanilla.getDirection():null);
                }
                from=to;
            }
        }
        return result;
    }
}

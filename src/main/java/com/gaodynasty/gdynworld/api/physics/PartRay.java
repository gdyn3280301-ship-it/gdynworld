package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.internal.physics.SablePoints;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.ArrayList;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/** 一次有限线段查询。各组提交局部盒或命名表面，按世界距离保留最近命中。 */
public final class PartRay {
    /** face 仅用于盒子，surface 仅用于自定义面。表面法线按顶点绕序确定。 */
    public record Hit(UUID scene,String key,Vec3 point,Vec3 localPoint,double distanceSquared,
                      @Nullable Direction face,Vec3 worldNormal,@Nullable String surface,double u,double v) {
        public boolean inside() { return face==null && surface==null; }
    }

    /** Ordered, double-sided triangle or quad. Reuse the same name for a curved patch. */
    public record Surface(String name,List<Vec3> vertices) {
        public Surface(String name,Vec3... points) { this(name,List.of(points)); }
        public Surface {
            if(!name.matches("[a-zA-Z0-9_./-]{1,32}") || vertices.size()<3 || vertices.size()>4)
                throw new IllegalArgumentException("Expected a named triangle or quad");
            vertices=List.copyOf(vertices);
            for(var v:vertices) if(!Double.isFinite(v.lengthSqr())) throw new IllegalArgumentException("Invalid vertex");
        }
    }

    // Precompute the plane and barycentric basis once per shared template.
    private static final class Triangle {
        final String name;
        final Vec3 origin,normal,u,v;
        final int corners;
        Triangle(String name,Vec3 a,Vec3 b,Vec3 c,int corners) {
            this.name=name;
            this.corners=corners;
            origin=a;
            var ab=b.subtract(a);
            var ac=c.subtract(a);
            var cross=ab.cross(ac);
            double area2=cross.lengthSqr();
            if(!Double.isFinite(area2) || area2<1e-24 || area2<ab.lengthSqr()*ac.lengthSqr()*1e-14)
                throw new IllegalArgumentException("Degenerate surface: "+name);
            normal=cross.scale(1/Math.sqrt(area2));
            u=ac.cross(cross).scale(1/area2);
            v=cross.cross(ab).scale(1/area2);
        }
        double intersect(Vec3 start,Vec3 delta,double limit) {
            double denom=normal.dot(delta);
            if(Math.abs(denom)<1e-12) return limit;
            double x=start.x-origin.x,y=start.y-origin.y,z=start.z-origin.z;
            double t=-(normal.x*x+normal.y*y+normal.z*z)/denom;
            if(t<0 || t>=limit) return limit;
            x+=delta.x*t;
            y+=delta.y*t;
            z+=delta.z*t;
            double r=x*u.x+y*u.y+z*u.z;
            double s=x*v.x+y*v.y+z*v.z;
            return r>=-1e-9 && s>=-1e-9 && r+s<=1+1e-9?t:limit;
        }
    }

    /** 与物理碰撞体独立的局部选区。一个部件可提交多个选区。 */
    public static final class Region {
        private final AABB bounds;
        private final List<AABB> shape;
        private final List<Surface> surfaces;
        private final Triangle[] triangles;
        private final double radius;
        public Region(AABB bounds) {
            this.bounds=bounds;
            shape=List.of(bounds);
            surfaces=List.of();
            triangles=new Triangle[0];
            double x=Math.max(Math.abs(bounds.minX),Math.abs(bounds.maxX));
            double y=Math.max(Math.abs(bounds.minY),Math.abs(bounds.maxY));
            double z=Math.max(Math.abs(bounds.minZ),Math.abs(bounds.maxZ));
            radius=Math.sqrt(x*x+y*y+z*z);
            if(!Double.isFinite(radius) || bounds.getXsize()<=0 || bounds.getYsize()<=0 || bounds.getZsize()<=0)
                throw new IllegalArgumentException("Invalid interaction region");
        }
        public AABB bounds() { return bounds; }
        public List<Surface> surfaces() { return surfaces; }
        public static Region surfaces(Surface first,Surface... others) {
            var all=new ArrayList<Surface>();
            all.add(first);
            all.addAll(List.of(others));
            return new Region(all);
        }
        public Region(List<Surface> patches) {
            if(patches.isEmpty() || patches.size()>64) throw new IllegalArgumentException("Expected 1..64 patches");
            surfaces=List.copyOf(patches);
            shape=List.of();
            var mesh=new ArrayList<Triangle>();
            var start=surfaces.getFirst().vertices.getFirst();
            var box=new AABB(start,start);
            double max=0;
            for(var surface:surfaces) {
                var points=surface.vertices;
                for(var p:points) {
                    box=box.minmax(new AABB(p,p));
                    max=Math.max(max,p.lengthSqr());
                }
                for(int i=2;i<points.size();i++)
                    mesh.add(new Triangle(surface.name,points.getFirst(),points.get(i-1),points.get(i),
                            points.size()==3?0:i-1));
            }
            bounds=box.inflate(1e-8);
            triangles=mesh.toArray(Triangle[]::new);
            radius=Math.sqrt(max);
        }
    }

    private final Vec3 start;
    private Vec3 end;
    private double reach;
    private Hit hit;

    public PartRay(Vec3 start,Vec3 end) {
        this.start=start;
        this.end=end;
        reach=start.distanceTo(end);
        if(!Double.isFinite(reach)) throw new IllegalArgumentException("Invalid ray");
    }

    /** 按玩家眼睛、视线和实体交互距离构造。方块与可选实体遮挡在前，服务端操作时须重新查询。 */
    public static PartRay look(Player player,float partial) {
        return look(player,partial,player.entityInteractionRange());
    }

    /** Build actions follow block reach. Keep melee and other entity interactions at their own range. */
    public static PartRay lookBlock(Player player,float partial) {
        return look(player,partial,player.blockInteractionRange());
    }

    private static PartRay look(Player player,float partial,double range) {
        var level=player.level();
        var start=player.getEyePosition(partial);
        if(player.isSpectator() || !(range>0) || !Double.isFinite(range)) return new PartRay(start,start);
        var direction=player.getViewVector(partial);
        var block=player.pick(range,partial,false);
        if(block.getType()!=HitResult.Type.MISS)
            range=Math.min(range,start.distanceTo(SablePoints.world(level,block.getLocation())));
        var end=start.add(direction.scale(range));
        var entity=ProjectileUtil.getEntityHitResult(player,start,end,new AABB(start,end).inflate(1),
                e->!e.isSpectator() && e.isPickable(),range*range);
        if(entity!=null) {
            double distance=start.distanceTo(SablePoints.world(level,entity.getLocation()));
            if(entity.getEntity().getBoundingBox().contains(start)) distance=0;
            end=start.add(direction.scale(Math.min(range,distance)));
        }
        return new PartRay(start,end);
    }

    /** Current clipped world segment for a chunk/section broad phase. */
    public AABB bounds() { return new AABB(start,end).inflate(1e-6); }

    public Hit hit() { return hit; }

    /** 在当前可见线段上与局部工作平面求交。不会占用射线，也不要求还在原选区内。 */
    public @Nullable Vec3 plane(SpatialNode node,Vec3 origin,Vec3 normal) {
        if(reach<=0) return null;
        var eye=node.toLocal(start);
        var delta=node.toLocal(end).subtract(eye);
        double denom=delta.dot(normal);
        if(Math.abs(denom)<1e-9) return null;
        double t=origin.subtract(eye).dot(normal)/denom;
        return t>=0 && t<1?eye.add(delta.scale(t)):null;
    }

    public void test(UUID scene,String key,SpatialNode node,Region region) {
        if(reach==0) return;
        double range=reach+region.radius;
        if(node.worldPosition().distanceToSqr(start)>range*range) return;
        Vec3 local=node.toLocal(start);
        var b=region.bounds;
        var target=node.toLocal(end);
        if(region.triangles.length!=0) {
            if(Math.max(local.x,target.x)<b.minX || Math.min(local.x,target.x)>b.maxX
                    || Math.max(local.y,target.y)<b.minY || Math.min(local.y,target.y)>b.maxY
                    || Math.max(local.z,target.z)<b.minZ || Math.min(local.z,target.z)>b.maxZ) return;
            var delta=target.subtract(local);
            double limit=1;
            Triangle best=null;
            for(var triangle:region.triangles) {
                double t=triangle.intersect(local,delta,limit);
                if(t<limit) { limit=t; best=triangle; }
            }
            if(best==null) return;
            var point=local.add(delta.scale(limit));
            end=start.lerp(end,limit);
            reach=start.distanceTo(end);
            var worldNormal=node.toWorld(best.normal).subtract(node.worldPosition()).normalize();
            // Triangle (0,0),(1,0),(0,1). Quads split along (0,0)..(1,1).
            var relative=point.subtract(best.origin);
            double r=relative.dot(best.u),s=relative.dot(best.v);
            double u=best.corners==1?r+s:r;
            double v=best.corners==2?r+s:s;
            hit=new Hit(scene,key,end,point,reach*reach,null,worldNormal,best.name,
                    Math.clamp(u,0,1),Math.clamp(v,0,1));
            return;
        }
        if(local.x>=b.minX && local.x<=b.maxX && local.y>=b.minY && local.y<=b.maxY
                && local.z>=b.minZ && local.z<=b.maxZ) {
            // Vanilla clip excludes t=0. Only count a boundary start when looking into the box.
            Direction face=null;
            if(local.x==b.minX && target.x>local.x) face=Direction.WEST;
            else if(local.x==b.maxX && target.x<local.x) face=Direction.EAST;
            else if(local.y==b.minY && target.y>local.y) face=Direction.DOWN;
            else if(local.y==b.maxY && target.y<local.y) face=Direction.UP;
            else if(local.z==b.minZ && target.z>local.z) face=Direction.NORTH;
            else if(local.z==b.maxZ && target.z<local.z) face=Direction.SOUTH;
            else if(local.x==b.minX || local.x==b.maxX || local.y==b.minY || local.y==b.maxY
                    || local.z==b.minZ || local.z==b.maxZ) return;
            hit=new Hit(scene,key,start,local,0,face,face==null?Vec3.ZERO:normal(node,face),null,Double.NaN,Double.NaN);
            reach=0;
            return;
        }
        // Use the actual entering plane, including for offset and non-cubic pick boxes.
        var clip=AABB.clip(region.shape,local,target,BlockPos.ZERO);
        if(clip==null) return;
        var contact=clip.getLocation();
        var point=node.toWorld(contact);
        double distance=start.distanceToSqr(point);
        if(distance>=reach*reach) return;
        end=point;
        reach=Math.sqrt(distance);
        var face=clip.getDirection();
        hit=new Hit(scene,key,point,contact,distance,face,normal(node,face),null,Double.NaN,Double.NaN);
    }

    private static Vec3 normal(SpatialNode node,Direction face) {
        return node.toWorld(Vec3.atLowerCornerOf(face.getNormal())).subtract(node.worldPosition()).normalize();
    }
}

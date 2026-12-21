package com.gaodynasty.gdynworld.internal.physics.movement;

import com.gaodynasty.gdynworld.api.physics.Colliders.*;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Precompiled OBB vs translating upright AABB. No discretization of the surface. */
final class Solid {
    static final double EPS=1e-7, WALK=.65;
    private static final Vec3[] BASIS={new Vec3(1,0,0),new Vec3(0,1,0),new Vec3(0,0,1)};
    final Pose pose;
    final Vec3 half;
    final AABB bounds;
    final Axis[] axes;
    private final MeshIndex mesh;
    private final MeshIndex.Projections projections;
    record Axis(Vec3 n,double radius,double center) {
        Axis(Vec3 n,double radius){this(n,radius,0);}
    }
    record Hit(double time,Vec3 normal,double depth) {}

    Solid(Pose root,MeshIndex index) { this(root,index,null); }
    Solid(Pose root,MeshIndex index,Solid previous) {
        pose=root;
        half=Vec3.ZERO;
        mesh=index;
        bounds=index.bounds(root);
        if(previous!=null && previous.mesh==index &&
                previous.pose.x()==root.x() && previous.pose.y()==root.y() &&
                previous.pose.z()==root.z() && previous.pose.w()==root.w()) {
            axes=previous.axes;
            projections=previous.projections;
        } else {
            axes=index.convexAxes(root);
            projections=axes==null?new MeshIndex.Projections():null;
        }
    }

    Solid(Pose root,Box box) {
        mesh=null;
        projections=null;
        pose=new Pose(root.world(box.local().position()),root.rotation().mul(box.local().rotation()));
        half=box.size().scale(.5);
        var u=pose.rotate(BASIS[0]);
        var v=pose.rotate(BASIS[1]);
        var w=pose.rotate(BASIS[2]);
        List<Axis> list=new ArrayList<>(15);
        for (var n:BASIS) add(list,n,u,v,w);
        for (var n:List.of(u,v,w)) {
            add(list,n,u,v,w);
            for(var b:BASIS) add(list,n.cross(b),u,v,w);
        }
        axes=list.toArray(Axis[]::new);
        bounds=new AABB(pose.position(),pose.position()).inflate(axes[0].radius,axes[1].radius,axes[2].radius);
    }

    private void add(List<Axis> list,Vec3 n,Vec3 u,Vec3 v,Vec3 w) {
        double len=n.length();
        if(len<1e-9) return;
        n=n.scale(1/len);
        for(var a:list) if(Math.abs(a.n.dot(n))>1-1e-12) return;
        list.add(new Axis(n,Math.abs(n.dot(u))*half.x+Math.abs(n.dot(v))*half.y+Math.abs(n.dot(w))*half.z));
    }

    // Intersect time intervals on the 3 world axes, 3 box axes and 9 cross products.
    Hit sweep(AABB box,Vec3 delta) {
        if(!bounds.intersects(box.expandTowards(delta).inflate(EPS))) return null;
        if(axes==null) return mesh.sweep(pose,box,delta,projections);
        return sweepAxes(axes,box,box.getCenter().subtract(pose.position()),delta);
    }

    static Hit sweepAxes(Axis[] axes,AABB box,Vec3 c,Vec3 delta) {
        double enter=Double.NEGATIVE_INFINITY, leave=1, depth=Double.POSITIVE_INFINITY;
        Vec3 normal=null, out=null;
        double sign=1, outSign=1;
        for(Axis a:axes) {
            var n=a.n;
            double r=a.radius+.5*(Math.abs(n.x)*box.getXsize()+Math.abs(n.y)*box.getYsize()+Math.abs(n.z)*box.getZsize());
            double p=c.dot(n)-a.center, d=delta.dot(n), overlap=r-Math.abs(p);
            if(overlap<depth) {depth=overlap; out=n; outSign=p<0?-1:1;}
            if(Math.abs(d)<1e-12) {
                if(overlap<=EPS) return null;
                continue;
            }
            double start=(-Math.copySign(r,d)-p)/d;
            if(start>enter+1e-10) {enter=start;normal=n;sign=d>0?-1:1;}
            leave=Math.min(leave,(Math.copySign(r,d)-p)/d);
            if(leave<enter-EPS || leave<=0) return null;
        }
        if(depth>EPS) return new Hit(0,out.scale(outSign),depth);
        if(enter< -EPS || enter>1 || normal==null) {
            if(depth>=-EPS && delta.dot(out)*outSign < -EPS) return new Hit(0,out.scale(outSign),0);
            return null;
        }
        return new Hit(Math.max(0,enter),normal.scale(sign),0);
    }
}

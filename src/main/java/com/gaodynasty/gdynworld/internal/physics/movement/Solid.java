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
    record Axis(Vec3 n,double radius,double center,Vec3 opposite) {
        Axis(Vec3 n,double radius,double center){this(n,radius,center,n.scale(-1));}
        Vec3 signed(double sign){return sign<0?opposite:n;}
        Axis(Vec3 n,double radius){this(n,radius,0);}
    }
    static final class Hit {
        private double time, depth;
        private Vec3 normal;
        Hit(double time,Vec3 normal,double depth){set(time,normal,depth);}
        double time(){return time;}
        double depth(){return depth;}
        Vec3 normal(){return normal;}
        Hit set(double t,Vec3 n,double d){ time=t; normal=n; depth=d; return this; }
    }

    private static Hit result(Hit target,double t,Vec3 n,double depth) {
        return target==null?new Hit(t,n,depth):target.set(t,n,depth);
    }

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

    /** 球、胶囊：芯子的两头（世界坐标，相对中心）和半径。 */
    private Box source;
    private Vec3 core;
    private double round;

    Solid(Pose root,Box box) { this(root,box,null); }
    Solid(Pose root,Box box,Solid previous) {
        mesh=null;
        projections=null;
        pose=new Pose(root.world(box.local().position()),root.rotation().mul(box.local().rotation()));
        source=box;
        if(previous!=null && previous.source==box && previous.pose.x()==pose.x() && previous.pose.y()==pose.y()
                && previous.pose.z()==pose.z() && previous.pose.w()==pose.w()) {
            half=previous.half;
            axes=previous.axes;
            core=previous.core;
            round=previous.round;
            Vec3 old=previous.pose.position(), now=pose.position();
            bounds=previous.bounds.move(now.x-old.x,now.y-old.y,now.z-old.z);
            return;
        }
        half=box.size().scale(.5);
        if(com.gaodynasty.gdynworld.internal.physics.Forms.form(box)!=null) {
            axes=axes(com.gaodynasty.gdynworld.internal.physics.Forms.form(box));
            bounds=new AABB(pose.position(),pose.position()).inflate(axes[0].radius,axes[1].radius,axes[2].radius);
            return;
        }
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

    private Axis[] axes(com.gaodynasty.gdynworld.internal.physics.solver.Form f) {
        List<Axis> list=new ArrayList<>();
        int n=f.v.length/3;
        Vec3[] v=new Vec3[n];
        for(int i=0;i<n;i++) v[i]=pose.rotate(new Vec3(f.v[i*3],f.v[i*3+1],f.v[i*3+2]));
        for(var b:BASIS) project(list,b,v,f.round);
        float[] d=f.directions();
        if(f.faceCount()==0) {
            round=f.round;
            core=v[n-1];   // 中心对称
        }
        for(int i=0;i<f.faceCount();i++) {
            float[] p=f.face(i);
            project(list,pose.rotate(new Vec3(p[0],p[1],p[2])),v,0);
        }
        for(int i=0;i<d.length;i+=3) for(var b:BASIS) project(list,pose.rotate(new Vec3(d[i],d[i+1],d[i+2])).cross(b),v,f.round);
        return list.toArray(Axis[]::new);
    }

    private static void project(List<Axis> list,Vec3 n,Vec3[] v,double round) {
        double len=n.length();
        if(len<1e-9) return;
        n=n.scale(1/len);
        for(var a:list) if(Math.abs(a.n.dot(n))>1-1e-9) return;
        double lo=1e300,hi=-1e300;
        for(var p:v) { double d=n.dot(p); lo=Math.min(lo,d); hi=Math.max(hi,d); }
        list.add(new Axis(n,(hi-lo)*.5+round,(hi+lo)*.5));
    }

    /** 圆的没有固定的面：从盒子最近的那一点看过去的方向就是分离轴，走到哪算哪，几次就准了。 */
    private Hit roundSweep(AABB box,Vec3 c,Vec3 delta) {
        List<Axis> list=new ArrayList<>(axes.length+5);
        for(var a:axes) list.add(a);
        double len=delta.lengthSqr();
        toward(list,box,c.add(delta.scale(len<1e-14?0:Math.clamp(-c.dot(delta)/len,0,1))));
        toward(list,box,c);
        Hit hit=null;
        for(int i=0;i<4;i++) {
            Hit next=sweepAxes(list.toArray(Axis[]::new),box,c,delta);
            if(next==null) return null;
            boolean same=hit!=null && next.time-hit.time<1e-4;
            hit=next;
            if(same || next.depth>0) break;
            toward(list,box,c.add(delta.scale(next.time)));
        }
        return hit;
    }

    /** {@code c}：盒子中心相对这个圆的。 */
    private void toward(List<Axis> list,AABB box,Vec3 c) {
        double x=box.getXsize()/2,y=box.getYsize()/2,z=box.getZsize()/2,lo=-1,hi=1;
        for(int i=0;i<30 && core.lengthSqr()>0;i++) {   // 到盒子的距离沿芯子是凸的
            double a=lo+(hi-lo)/3,b=hi-(hi-lo)/3;
            if(gap(core.scale(a).subtract(c),x,y,z).lengthSqr()<gap(core.scale(b).subtract(c),x,y,z).lengthSqr()) hi=b;
            else lo=a;
        }
        Vec3 n=gap(core.scale((lo+hi)/2).subtract(c),x,y,z);
        double len=n.length();
        if(len<1e-9) return;
        n=n.scale(1/len);
        list.add(new Axis(n,Math.abs(n.dot(core))+round));
    }

    private static Vec3 gap(Vec3 p,double x,double y,double z) {
        return new Vec3(p.x-Math.clamp(p.x,-x,x),p.y-Math.clamp(p.y,-y,y),p.z-Math.clamp(p.z,-z,z));
    }

    // Intersect time intervals on the 3 world axes, 3 box axes and 9 cross products.
    Hit sweep(AABB box,Vec3 delta) { return sweep(box,delta,null); }

    Hit sweep(AABB box,Vec3 delta,Hit target) {
        if(bounds.maxX<=box.minX+Math.min(0,delta.x)-EPS || bounds.minX>=box.maxX+Math.max(0,delta.x)+EPS
                || bounds.maxY<=box.minY+Math.min(0,delta.y)-EPS || bounds.minY>=box.maxY+Math.max(0,delta.y)+EPS
                || bounds.maxZ<=box.minZ+Math.min(0,delta.z)-EPS || bounds.minZ>=box.maxZ+Math.max(0,delta.z)+EPS) return null;
        if(axes==null) return mesh.sweep(pose,box,delta,projections);
        Vec3 at=pose.position();
        double x=(box.minX+box.maxX)*.5-at.x, y=(box.minY+box.maxY)*.5-at.y, z=(box.minZ+box.maxZ)*.5-at.z;
        return round>0?roundSweep(box,new Vec3(x,y,z),delta):sweepAxes(axes,box,x,y,z,delta,target);
    }

    static Hit sweepAxes(Axis[] axes,AABB box,Vec3 c,Vec3 delta) {
        return sweepAxes(axes,box,c.x,c.y,c.z,delta,null);
    }

    private static Hit sweepAxes(Axis[] axes,AABB box,double cx,double cy,double cz,Vec3 delta,Hit target) {
        double enter=Double.NEGATIVE_INFINITY, leave=1, depth=Double.POSITIVE_INFINITY;
        Axis normal=null, out=null;
        double sign=1, outSign=1;
        for(Axis a:axes) {
            var n=a.n;
            double r=a.radius+.5*(Math.abs(n.x)*box.getXsize()+Math.abs(n.y)*box.getYsize()+Math.abs(n.z)*box.getZsize());
            double p=cx*n.x+cy*n.y+cz*n.z-a.center, d=delta.dot(n), overlap=r-Math.abs(p);
            if(overlap<depth) {depth=overlap; out=a; outSign=p<0?-1:1;}
            if(Math.abs(d)<1e-12) {
                if(overlap<=EPS) return null;
                continue;
            }
            double start=(-Math.copySign(r,d)-p)/d;
            if(start>enter+1e-10) {enter=start;normal=a;sign=d>0?-1:1;}
            leave=Math.min(leave,(Math.copySign(r,d)-p)/d);
            if(leave<enter-EPS || leave<=0) return null;
        }
        if(depth>EPS) return result(target,0,out.signed(outSign),depth);
        if(enter< -EPS || enter>1 || normal==null) {
            if(depth>=-EPS && delta.dot(out.n)*outSign < -EPS) return result(target,0,out.signed(outSign),0);
            return null;
        }
        return result(target,Math.max(0,enter),normal.signed(sign),0);
    }
}

package com.gaodynasty.gdynworld.internal.physics.movement;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.*;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Setup only. Keep a known interior point to orient the incremental 3-D hull. */
public final class SurfaceBuilder {
    private SurfaceBuilder() {}
    private record Edge(int a,int b) {}
    private static Vec3 normal(List<Vec3> points,Face f) {
        var a=points.get(f.a());
        Vec3 n=points.get(f.b()).subtract(a).cross(points.get(f.c()).subtract(a));
        double length=n.length();
        if(length<1e-9) throw new IllegalArgumentException("Convex hull requires non-coplanar points");
        return n.scale(1/length);
    }
    private static Face face(List<Vec3> v,Vec3 inside,int a,int b,int c) {
        var f=new Face(a,b,c);
        return inside.subtract(v.get(a)).dot(normal(v,f))>0?new Face(b,a,c):f;
    }
    private static int farthest(List<Vec3> v,java.util.function.ToDoubleFunction<Vec3> metric) {
        int best=0;
        for(int i=1;i<v.size();i++) if(metric.applyAsDouble(v.get(i))>metric.applyAsDouble(v.get(best))) best=i;
        return best;
    }
    private static void toggle(Set<Edge> edges,int a,int b) {
        if(!edges.remove(new Edge(b,a))) edges.add(new Edge(a,b));
    }
    public static List<Face> hull(List<Vec3> v) {
        Vec3 o=v.getFirst();
        int b=farthest(v,o::distanceToSqr);
        Vec3 line=v.get(b).subtract(o);
        int c=farthest(v,p->p.subtract(o).cross(line).lengthSqr());
        Vec3 n=normal(v,new Face(0,b,c));
        int d=farthest(v,p->Math.abs(p.subtract(o).dot(n)));
        if(Math.abs(v.get(d).subtract(o).dot(n))<1e-7)
            throw new IllegalArgumentException("Flat convex hull: use a triangle mesh");
        Vec3 inside=o.add(v.get(b)).add(v.get(c)).add(v.get(d)).scale(.25);
        var faces=new ArrayList<>(List.of(face(v,inside,0,b,c),face(v,inside,0,c,d),
                face(v,inside,0,d,b),face(v,inside,b,d,c)));
        for(int i=1;i<v.size();i++) {
            if(i==b || i==c || i==d) continue;
            var rim=new LinkedHashSet<Edge>();
            for(var it=faces.iterator();it.hasNext();) {
                Face f=it.next();
                if(v.get(i).subtract(v.get(f.a())).dot(normal(v,f))<=1e-8) continue;
                it.remove();
                toggle(rim,f.a(),f.b()); toggle(rim,f.b(),f.c()); toggle(rim,f.c(),f.a());
            }
            for(var edge:rim) faces.add(face(v,inside,edge.a,edge.b,i));
        }
        return List.copyOf(faces);
    }

    // A bilinear patch differs from its diagonal triangles by at most |mixed term| / 4.
    // Use a common subdivision count across patches so boundary edges are shared exactly.
    public static Shape heightfield(Vec3 origin,double spacing,double[][] h) {
        if(!(spacing>0 && Double.isFinite(spacing)) || h.length<2 || h.length>4097 ||
                h[0].length<2 || (long)(h.length-1)*(h[0].length-1)>4096)
            throw new IllegalArgumentException("Invalid heightfield grid");
        int rows=h.length-1, cols=h[0].length-1;
        double mixed=0;
        for(int z=0;z<=rows;z++) {
            if(h[z].length!=cols+1) throw new IllegalArgumentException("Ragged heightfield");
            for(int x=0;x<=cols;x++) {
                if(!Double.isFinite(h[z][x])) throw new IllegalArgumentException("Non-finite height");
                if(z*x!=0) mixed=Math.max(mixed,Math.abs(h[z][x]-h[z-1][x]-h[z][x-1]+h[z-1][x-1]));
            }
        }
        double subdivisions=Math.max(1,Math.ceil(Math.sqrt(mixed*32)));
        if(!(subdivisions*subdivisions*rows*cols<=4096))
            throw new IllegalArgumentException("Heightfield exceeds triangle budget, split into tiles");
        int k=(int)subdivisions, width=cols*k+1;
        var points=new ArrayList<Vec3>();
        var faces=new ArrayList<Face>();
        for(int j=0;j<=rows*k;j++) for(int i=0;i<width;i++) {
            int x=Math.min(cols-1,i/k),z=Math.min(rows-1,j/k);
            double u=(double)i/k-x,v=(double)j/k-z;
            double y=(1-v)*((1-u)*h[z][x]+u*h[z][x+1])+v*((1-u)*h[z+1][x]+u*h[z+1][x+1]);
            int a=points.size();
            points.add(origin.add(i*spacing/k,y,j*spacing/k));
            if(i>0 && j>0) {
                faces.add(new Face(a-width-1,a-1,a));
                faces.add(new Face(a-width-1,a,a-width));
            }
        }
        return Colliders.mesh(points,faces);
    }
}

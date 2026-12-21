package com.gaodynasty.gdynworld.internal.physics.movement;

import com.gaodynasty.gdynworld.api.physics.Colliders.*;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.*;

import static com.gaodynasty.gdynworld.internal.physics.movement.Solid.*;

/** Root-local, reusable BVH. No reference from a cached value back to its weak key. */
final class MeshIndex {
    private static final Map<Mesh,MeshIndex> CACHE=new WeakHashMap<>();
    private static final Vec3[] WORLD={new Vec3(1,0,0),new Vec3(0,1,0),new Vec3(0,0,1)};
    static synchronized MeshIndex shared(Mesh source) { return CACHE.computeIfAbsent(source,MeshIndex::new); }

    private record Node(AABB box,int from,int to,Node left,Node right) {}
    private record Triangle(Vec3 a,Vec3 b,Vec3 c,AABB bounds) {}
    private final List<Vec3> vertices;
    private final Triangle[] triangles;
    private final boolean hull;
    private final Node root;
    final double radius;

    private MeshIndex(Mesh source) {
        vertices=source.points();
        radius=vertices.stream().mapToDouble(Vec3::length).max().orElseThrow();
        hull=source.convex();
        triangles=new Triangle[source.faces().size()];
        int i=0;
        for(var face:source.faces()) {
            var a=vertices.get(face.a());
            var b=vertices.get(face.b());
            var c=vertices.get(face.c());
            triangles[i++]=new Triangle(a,b,c,new AABB(a,b).minmax(new AABB(c,c)));
        }
        root=partition(0,triangles.length);
    }
    private Node partition(int from,int to) {
        var bounds=triangles[from].bounds;
        for(int i=from+1;i<to;i++) bounds=bounds.minmax(triangles[i].bounds);
        if(hull || to-from<=6) return new Node(bounds,from,to,null,null);
        double x=bounds.getXsize(),y=bounds.getYsize(),z=bounds.getZsize();
        Arrays.sort(triangles,from,to,Comparator.comparingDouble(t->{
            var b=t.bounds;
            return x>=y && x>=z?b.minX+b.maxX:y>=z?b.minY+b.maxY:b.minZ+b.maxZ;
        }));
        int mid=(from+to)/2;
        return new Node(bounds,from,to,partition(from,mid),partition(mid,to));
    }

    private static AABB envelope(AABB b,Pose p,boolean inverse) {
        Vec3 center=inverse?p.local(b.getCenter()):p.world(b.getCenter());
        var q=p.rotation();
        if(!inverse) q.conjugate();
        var u=new org.joml.Vector3d();
        double x=extent(b,q.transform(1,0,0,u));
        double y=extent(b,q.transform(0,1,0,u));
        double z=extent(b,q.transform(0,0,1,u));
        return new AABB(center,center).inflate(x+EPS,y+EPS,z+EPS);
    }
    private static double extent(AABB b,org.joml.Vector3d u) {
        return .5*(Math.abs(u.x)*b.getXsize()+Math.abs(u.y)*b.getYsize()+Math.abs(u.z)*b.getZsize());
    }
    AABB bounds(Pose p) { return envelope(root.box,p,false); }

    private static void project(List<Axis> axes,Vec3 n,List<Vec3> v) {
        double len=n.length();
        if(len<1e-10) return;
        n=n.scale(1/len);
        double lo=Double.POSITIVE_INFINITY,hi=Double.NEGATIVE_INFINITY;
        for(int i=0;i<v.size();i++) {
            double d=n.dot(v.get(i));
            lo=Math.min(lo,d); hi=Math.max(hi,d);
        }
        axes.add(new Axis(n,(hi-lo)*.5,(hi+lo)*.5));
    }
    private static void edge(List<Axis> axes,Vec3 edge,List<Vec3> vertices) {
        for(var axis:WORLD) project(axes,edge.cross(axis),vertices);
    }
    Axis[] convexAxes(Pose p) {
        if(!hull) return null;
        var v=vertices.stream().map(p::rotate).toList();
        List<Axis> axes=new ArrayList<>();
        for(var n:WORLD) project(axes,n,v);
        for(var t:triangles) {
            var ab=p.rotate(t.b.subtract(t.a));
            var ac=p.rotate(t.c.subtract(t.a));
            project(axes,ab.cross(ac),v);
            // Closed, consistently wound hull. Each edge appears in both directions.
            if(positive(ab)) edge(axes,ab,v);
            Vec3 bc=ac.subtract(ab);
            if(positive(bc)) edge(axes,bc,v);
            if(!positive(ac)) edge(axes,ac,v);
        }
        return axes.toArray(Axis[]::new);
    }
    private static boolean positive(Vec3 v) {
        return v.x!=0?v.x>0:v.y!=0?v.y>0:v.z>0;
    }

    // Bounded per-orientation cache. Translation changes only the centre in sweepAxes.
    static final class Projections {
        private final Triangle[] keys=new Triangle[64];
        private final Axis[][] values=new Axis[64][];
        Axis[] axes(int i,Triangle t,Pose pose) {
            int slot=i&63;
            if(keys[slot]==t) return values[slot];
            var a=pose.rotate(t.a);
            var b=pose.rotate(t.b);
            var c=pose.rotate(t.c);
            var v=List.of(a,b,c);
            var axes=new ArrayList<Axis>(13);
            // Prefer the surface over its internal diagonal when both enter at the same time.
            project(axes,b.subtract(a).cross(c.subtract(a)),v);
            for(var n:WORLD) project(axes,n,v);
            edge(axes,b.subtract(a),v);
            edge(axes,c.subtract(a),v);
            edge(axes,c.subtract(b),v);
            keys[slot]=t;
            return values[slot]=axes.toArray(Axis[]::new);
        }
    }
    Hit sweep(Pose p,AABB box,Vec3 delta,Projections cache) {
        var query=envelope(box.expandTowards(delta),p,true);
        return visit(root,query,p,box,box.getCenter().subtract(p.position()),delta,null,cache);
    }
    private Hit visit(Node node,AABB query,Pose pose,AABB box,Vec3 center,Vec3 delta,Hit best,Projections cache) {
        if(!query.intersects(node.box)) return best;
        if(node.left!=null) {
            best=visit(node.left,query,pose,box,center,delta,best,cache);
            return visit(node.right,query,pose,box,center,delta,best,cache);
        }
        for(int i=node.from;i<node.to;i++) {
            var t=triangles[i];
            if(!query.intersects(t.bounds)) continue;
            Hit h=sweepAxes(cache.axes(i,t,pose),box,center,delta);
            if(h==null || h.depth()>0 && delta.lengthSqr()>0 && h.normal().dot(delta)>=0) continue;
            if(best==null || h.time()<best.time()-EPS || Math.abs(h.time()-best.time())<=EPS &&
                    (h.depth()>best.depth() || h.depth()==best.depth() && h.normal().y>best.normal().y)) best=h;
        }
        return best;
    }
}

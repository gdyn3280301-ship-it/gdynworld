package demo;

import com.gaodynasty.gdynworld.api.physics.PartRay;
import com.gaodynasty.gdynworld.api.physics.SpatialNode;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

/** Client-only drawing helper. Geometry stays local so highlights follow animated parts. */
public final class SceneOutline {
    private record Edge(Vec3 a,Vec3 b) {}
    private static final int[][] SIDES={{0,4,6,2},{1,3,7,5},{0,1,5,4},{2,6,7,3},{0,2,3,1},{4,5,7,6}};

    /** Cache until the part definition or selected surface changes. */
    public static final class Shape {
        private final PartRay.Region region;
        private final Direction face;
        private final String surface;
        private final List<List<Vec3>> patches=new ArrayList<>();
        private final LinkedHashSet<Edge> edges=new LinkedHashSet<>();
        private final Vec3[] bounds=new Vec3[8];

        public Shape(PartRay.Region region,PartRay.Hit hit) {
            this.region=region;
            face=hit.face();
            surface=hit.surface();
            var b=region.bounds();
            for(int i=0;i<8;i++) bounds[i]=new Vec3((i&1)==0?b.minX:b.maxX,
                    (i&2)==0?b.minY:b.maxY,(i&4)==0?b.minZ:b.maxZ);
            if(surface!=null) {
                for(var patch:region.surfaces()) if(surface.equals(patch.name())) add(patch.vertices());
            } else if(face!=null) {
                int index=switch(face) {
                    case WEST -> 0; case EAST -> 1; case DOWN -> 2;
                    case UP -> 3; case NORTH -> 4; case SOUTH -> 5;
                };
                var side=SIDES[index];
                add(List.of(bounds[side[0]],bounds[side[1]],bounds[side[2]],bounds[side[3]]));
            }
        }
        private void add(List<Vec3> vertices) {
            patches.add(vertices);
            for(int i=0;i<vertices.size();i++) {
                var a=vertices.get(i);
                var b=vertices.get((i+1)%vertices.size());
                var edge=new Edge(a,b);
                if(!edges.remove(new Edge(b,a)) && !edges.remove(edge)) edges.add(edge);
            }
        }
        boolean matches(PartRay.Region r,PartRay.Hit hit) {
            return region==r && face==hit.face() && Objects.equals(surface,hit.surface());
        }
        public int edgeCount() { return edges.size(); }
        public SceneOutline draw(WorldDraw draw,SpatialNode node,PartRay.Hit hit) {
            return new SceneOutline(draw,node,this,hit);
        }
    }

    private final WorldDraw draw;
    private final SpatialNode node;
    private final Shape shape;
    private final PartRay.Hit hit;
    private final Vec3 offset;

    private SceneOutline(WorldDraw draw,SpatialNode node,Shape shape,PartRay.Hit hit) {
        this.draw=draw;
        this.node=node;
        this.shape=shape;
        this.hit=hit;
        var toward=draw.camera().subtract(node.toWorld(hit.localPoint()));
        offset=toward.normalize().scale(Math.min(.0015,toward.length()*.01));
    }
    public PartRay.Hit hit() { return hit; }
    public Vec3 world(Vec3 local) { return node.toWorld(local); }
    private Vec3 at(Vec3 local) { return world(local).add(offset); }

    /** Selected face perimeter only. Shared internal edges are suppressed. */
    public SceneOutline outline(int argb) {
        for(var e:shape.edges) draw.line(at(e.a),at(e.b),argb);
        return this;
    }
    public SceneOutline corners(double fraction,int argb) {
        double f=Math.clamp(fraction,0,.5);
        for(var e:shape.edges) {
            var a=at(e.a); var b=at(e.b);
            draw.line(a,a.lerp(b,f),argb);
            draw.line(b,b.lerp(a,f),argb);
        }
        return this;
    }
    public SceneOutline fill(int argb) {
        for(var p:shape.patches) {
            var c=at(p.get(2));
            draw.quad(at(p.get(0)),at(p.get(1)),c,p.size()==3?c:at(p.get(3)),argb);
        }
        return this;
    }
    /** All twelve edges of the oriented local region, including for a moving platform. */
    public SceneOutline bounds(int argb) {
        for(int i=0;i<8;i++) for(int bit=1;bit<=4;bit<<=1)
            if((i&bit)==0) draw.line(at(shape.bounds[i]),at(shape.bounds[i|bit]),argb);
        return this;
    }
    /** One square on a horizontal plane in the local frame. */
    public SceneOutline cell(double x,double y,double z,int color) {
        var a=at(new Vec3(x-.5,y,z-.5)); var b=at(new Vec3(x-.5,y,z+.5));
        var c=at(new Vec3(x+.5,y,z+.5)); var d=at(new Vec3(x+.5,y,z-.5));
        draw.line(a,b,color); draw.line(b,c,color); draw.line(c,d,color); draw.line(d,a,color);
        return this;
    }
    public SceneOutline marker(double radius,int argb) {
        var p=at(hit.localPoint());
        draw.fillBox(new AABB(p,p).inflate(Math.max(0,radius)),argb);
        return this;
    }
}

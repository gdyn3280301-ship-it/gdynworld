package com.gaodynasty.gdynworld.internal.slot.content;

import com.gaodynasty.gdynworld.internal.physics.solver.Form;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;
import java.util.*;

/** One immutable hull per definition/facing. The voxel mask is only for vanilla boolean shape operations. */
public final class BlockHull {
    private static final double EPS = 1e-7;
    private record Axis(double x, double y, double z, double low, double high) {}
    private final Axis[] axes;
    private final BitSetDiscreteVoxelShape mask = new BitSetDiscreteVoxelShape(16,16,16);
    public final Form form;
    public final com.gaodynasty.gdynworld.internal.physics.solver.Shape terrain;
    public final Vec3 center;
    public final List<Vec3> points;
    public final VoxelShape shape;

    public static BlockHull create(List<Vec3> pixels, Direction facing) {
        if (pixels.size() < 4 || pixels.size() > Form.MAX_POINTS) throw new IllegalArgumentException("Expected 4..64 hull points");
        var points = new ArrayList<Vec3>();
        for (Vec3 v : pixels) {
            double x=v.x/16, y=v.y/16, z=v.z/16;
            if (!(x>=0 && x<=1 && y>=0 && y<=1 && z>=0 && z<=1))
                throw new IllegalArgumentException("Hull coordinates must be finite pixels in [0,16]");
            Vec3 q = switch (facing) {
                case EAST -> new Vec3(1-z,y,x);
                case SOUTH -> new Vec3(1-x,y,1-z);
                case WEST -> new Vec3(z,y,1-x);
                default -> new Vec3(x,y,z);
            };
            if (!points.contains(q)) points.add(q);
        }
        return new BlockHull(List.copyOf(points));
    }

    private BlockHull(List<Vec3> points) {
        this.points = points;
        AABB bounds = new AABB(points.getFirst(), points.getFirst());
        for (Vec3 v : points) bounds = bounds.minmax(new AABB(v,v));
        center = bounds.getCenter();
        double[] xyz = new double[points.size()*3];
        int at=0;
        for (Vec3 v : points) {
            xyz[at++]=v.x-center.x; xyz[at++]=v.y-center.y; xyz[at++]=v.z-center.z;
        }
        form = new Form(xyz,0);
        if (!(form.volume > 1e-9)) throw new IllegalArgumentException("Degenerate block hull");
        List<Axis> out = new ArrayList<>();
        axis(out,1,0,0); axis(out,0,1,0); axis(out,0,0,1);
        float[] planes = form.facePlanes();
        for (int i=0;i<planes.length;i+=4) axis(out,planes[i],planes[i+1],planes[i+2]);
        float[] edges = form.edgeDirections();
        for (int i=0;i<edges.length;i+=3) {
            double x=edges[i], y=edges[i+1], z=edges[i+2];
            axis(out,0,z,-y); axis(out,-z,0,x); axis(out,y,-x,0);
        }
        axes = out.toArray(Axis[]::new);
        for (int y=0;y<16;y++) for (int z=0;z<16;z++) for (int x=0;x<16;x++) {
            boolean inside=true;
            for (Axis n : axes) {
                double d=(n.x*(x+.5)+n.y*(y+.5)+n.z*(z+.5))/16;
                double r=(Math.abs(n.x)+Math.abs(n.y)+Math.abs(n.z))/32;
                if (d+r<=n.low+EPS || d-r>=n.high-EPS) { inside=false; break; }
            }
            if (inside) mask.fill(x,y,z);
        }
        terrain=com.gaodynasty.gdynworld.internal.physics.solver.Shape.compound()
                .add(center.x,center.y,center.z,form,null,1).seal();
        shape = new HullShape(0,0,0);
    }

    private void axis(List<Axis> out, double x, double y, double z) {
        double length=Math.sqrt(x*x+y*y+z*z);
        if (length<1e-8) return;
        x/=length; y/=length; z/=length;
        for (Axis old : out) if (Math.abs(old.x*x+old.y*y+old.z*z)>1-1e-12) return;
        double low=Double.POSITIVE_INFINITY, high=Double.NEGATIVE_INFINITY;
        for (Vec3 p : points) {
            double d=p.x*x+p.y*y+p.z*z;
            low=Math.min(low,d); high=Math.max(high,d);
        }
        out.add(new Axis(x,y,z,low,high));
    }

    private static double[] coords(double shift) {
        double[] values=new double[17];
        for(int i=0;i<=16;i++) values[i]=shift+i/16.0;
        return values;
    }

    private final class HullShape extends ArrayVoxelShape {
        private final double ox,oy,oz;
        HullShape(double x,double y,double z) {
            super(BlockHull.this.mask,coords(x),coords(y),coords(z));
            ox=x; oy=y; oz=z;
        }
        @Override public VoxelShape move(double x,double y,double z) {
            return x==0 && y==0 && z==0 ? this : new HullShape(ox+x,oy+y,oz+z);
        }
        @Override public BlockHitResult clip(Vec3 from, Vec3 to, BlockPos pos) {
            Vec3 dir=to.subtract(from);
            double length=dir.length();
            if (length<EPS) return null;
            dir=dir.scale(1/length);
            Vec3 origin=from.subtract(pos.getX()+ox,pos.getY()+oy,pos.getZ()+oz).subtract(center);
            double[] normal=new double[3];
            double hit=form.ray(origin.x,origin.y,origin.z,dir.x,dir.y,dir.z,length,normal);
            return hit<0 ? null : new BlockHitResult(from.add(dir.scale(hit)),
                    Direction.getNearest(normal[0],normal[1],normal[2]),pos,hit==0);
        }
        @Override public double collide(Direction.Axis axis,AABB box,double delta) {
            if (Math.abs(delta)<EPS) return 0;
            double x=(box.minX+box.maxX)*.5-ox, y=(box.minY+box.maxY)*.5-oy, z=(box.minZ+box.maxZ)*.5-oz;
            double hx=box.getXsize()*.5, hy=box.getYsize()*.5, hz=box.getZsize()*.5;
            double enter=Double.NEGATIVE_INFINITY, exit=Double.POSITIVE_INFINITY;
            for (Axis n : axes) {
                double d=n.x*x+n.y*y+n.z*z;
                double r=Math.abs(n.x)*hx+Math.abs(n.y)*hy+Math.abs(n.z)*hz;
                double lo=n.low-r-d, hi=n.high+r-d;
                double speed=axis.choose(n.x,n.y,n.z)*delta;
                if (Math.abs(speed)<1e-12) {
                    if (lo>=-EPS || hi<=EPS) return delta;
                    continue;
                }
                enter=Math.max(enter,(speed>0?lo:hi)/speed);
                exit=Math.min(exit,(speed>0?hi:lo)/speed);
                if (enter>=exit || enter>=1 || exit<=0) return delta;
            }
            return enter*Math.abs(delta)<-EPS ? delta : delta*Math.max(0,enter);
        }
    }
}

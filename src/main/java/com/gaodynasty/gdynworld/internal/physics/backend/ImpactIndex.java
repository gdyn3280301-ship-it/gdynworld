package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import net.minecraft.world.phys.Vec3;
import java.util.List;

/** Local groups bound the exact centre/radius filter used by ram, including its
 * foot support test. Keep original box order for ties and rebuild only on reshape. */
final class ImpactIndex {
    static final int GROUP=8;
    private final double[] bounds;

    ImpactIndex(List<Colliders.Box> boxes) {
        bounds=new double[((boxes.size()+GROUP-1)/GROUP)*6];
        for (int i=0;i<boxes.size();i++) {
            int k=i/GROUP*6;
            var box=boxes.get(i);
            var c=box.local().position();
            double r=box.size().length()*.5;
            if (i%GROUP==0) {
                bounds[k]=bounds[k+1]=bounds[k+2]=Double.POSITIVE_INFINITY;
                bounds[k+3]=bounds[k+4]=bounds[k+5]=Double.NEGATIVE_INFINITY;
            }
            bounds[k]=Math.min(bounds[k],c.x-r);
            bounds[k+1]=Math.min(bounds[k+1],c.y-r);
            bounds[k+2]=Math.min(bounds[k+2],c.z-r);
            bounds[k+3]=Math.max(bounds[k+3],c.x+r);
            bounds[k+4]=Math.max(bounds[k+4],c.y+r);
            bounds[k+5]=Math.max(bounds[k+5],c.z+r);
        }
    }

    // Conservative segment bounds. An unbounded public ray always uses the exact path.
    boolean overlapsRay(int slot, Vec3 o, Vec3 d, double max) {
        if (!(max >= 0 && max < Double.POSITIVE_INFINITY)) return true;
        int k = slot/GROUP*6;
        double x = o.x+d.x*max, y = o.y+d.y*max, z = o.z+d.z*max;
        double pad = 1e-6;
        return bounds[k] <= Math.max(o.x,x)+pad && bounds[k+3] >= Math.min(o.x,x)-pad
            && bounds[k+1] <= Math.max(o.y,y)+pad && bounds[k+4] >= Math.min(o.y,y)-pad
            && bounds[k+2] <= Math.max(o.z,z)+pad && bounds[k+5] >= Math.min(o.z,z)-pad;
    }

    boolean near(int slot,Vec3 c,double r) {
        int k=slot/GROUP*6;
        return bounds[k]<=c.x+r && bounds[k+1]<=c.y+r && bounds[k+2]<=c.z+r
                && bounds[k+3]>=c.x-r && bounds[k+4]>=c.y-r && bounds[k+5]>=c.z-r;
    }
}

package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.api.physics.Colliders.Box;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.internal.physics.Forms;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Partition the struck box into four disjoint strips and a compacted column.
 * All fragments keep the old frame and face material. The column retains its original mass. */
final class Indentation {
    record Fragment(Box box,double fraction,boolean pressed) {}
    record Cut(int index,List<Fragment> pieces,double travel) {}
    private static final double EPS=.001;

    static Cut plan(List<Box> boxes,String[] names,String part,Pose body,Vec3 point,Vec3 push,
                    double radius,double depth,double minimum) {
        int index=-1;
        double best=Double.POSITIVE_INFINITY;
        Vec3 local=body.local(point);
        for (int i=0;i<names.length;i++) {
            if (!part.equals(names[i])) continue;
            Box box=boxes.get(i);
            if (Forms.form(box)!=null) return null;
            Vec3 q=box.local().local(local);
            double gap=q.distanceToSqr(box.nearestLocal(q));
            if (gap<best) { index=i; best=gap; }
        }
        if (index<0 || best>.04) return null;
        Box box=boxes.get(index);
        Pose frame=body.then(box.local());
        Vec3 q=frame.local(point), n=frame.local(frame.position().add(push));
        double[] hit={q.x,q.y,q.z}, axis={n.x,n.y,n.z};
        double[] half={box.size().x*.5,box.size().y*.5,box.size().z*.5};
        int a=0;
        for (int i=1;i<3;i++) if (Math.abs(axis[i])>Math.abs(axis[a])) a=i;
        int u=(a+1)%3,v=(a+2)%3;
        double travel=Math.min(depth,2*half[a]-minimum);
        if (travel<=0 || Math.abs(hit[a]+Math.copySign(half[a],axis[a]))>Math.min(.25,half[a]+.01)) return null;
        double[] lo={-half[0],-half[1],-half[2]}, hi=half.clone();
        List<Fragment> out=new ArrayList<>(5);
        for (int d : new int[]{u,v}) {
            double start=Math.max(lo[d],hit[d]-radius), end=Math.min(hi[d],hit[d]+radius);
            if (end-start<EPS) return null;
            if (start-lo[d]>=EPS) {
                double[] edge=hi.clone();
                edge[d]=start;
                if (!append(out,box,lo,edge,false)) return null;
                lo[d]=start;
            }
            if (hi[d]-end>=EPS) {
                double[] edge=lo.clone();
                edge[d]=end;
                if (!append(out,box,edge,hi,false)) return null;
                hi[d]=end;
            }
        }
        if (axis[a]>0) lo[a]+=travel;
        else hi[a]-=travel;
        if (!append(out,box,lo,hi,true)) return null;
        return new Cut(index,out,travel);
    }

    private static boolean append(List<Fragment> out,Box source,double[] lo,double[] hi,boolean pressed) {
        Vec3 size=new Vec3(hi[0]-lo[0],hi[1]-lo[1],hi[2]-lo[2]);
        Vec3 offset=new Vec3(lo[0]+hi[0],lo[1]+hi[1],lo[2]+hi[2]).scale(.5);
        Pose at=source.local().then(new Pose(offset));
        if (Math.min(size.x,Math.min(size.y,size.z))<EPS || at.position().length()+size.length()*.5>256) return false;
        Box box=Forms.make(at,size,null,Forms.skin(source));
        out.add(new Fragment(box,box.volume()/source.volume(),pressed));
        return true;
    }
}

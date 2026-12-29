package com.gaodynasty.gdynworld.internal.physics.builtin;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.IdentityHashMap;

/** Main-thread ledger for one rebuild boundary. Only correct isolated, mass-preserving cuts. */
final class SplitMotion {
    private final IdentityHashMap<BuiltinBody,Group> owners=new IdentityHashMap<>();
    private final ArrayList<Group> groups=new ArrayList<>();

    void link(BuiltinBody parent,BuiltinBody child) {
        Group group=owners.get(parent);
        if (group==null) {
            group=new Group(parent);
            groups.add(group);
            owners.put(parent,group);
        }
        group.members.add(child);
        owners.put(child,group);
    }

    void finish() {
        if (groups.isEmpty()) return;
        try {
            for (Group group : groups) group.balance();
        } finally {
            groups.clear();
            owners.clear();
        }
    }

    private static final Vec3 X=new Vec3(1,0,0), Y=new Vec3(0,1,0), Z=new Vec3(0,0,1);

    /** Inertia tensor about the body's own centroid, expressed in world axes. */
    private static Vec3 apply(BuiltinBody b,double[] tensor,Vec3 axis) {
        var q=b.pose().rotation();
        var v=q.conjugate().transform(new org.joml.Vector3d(axis.x,axis.y,axis.z));
        return b.pose().rotate(new Vec3(
                tensor[0]*v.x+tensor[3]*v.y+tensor[4]*v.z,
                tensor[3]*v.x+tensor[1]*v.y+tensor[5]*v.z,
                tensor[4]*v.x+tensor[5]*v.y+tensor[2]*v.z));
    }

    private static Vec3 column(BuiltinBody b,double[] tensor,Vec3 r,Vec3 axis) {
        return apply(b,tensor,axis).add(r.cross(axis.cross(r)).scale(b.mass()));
    }

    private static final class Group {
        final ArrayList<BuiltinBody> members=new ArrayList<>();
        final Vec3 origin,velocity,spin,angular;
        final double mass;

        Group(BuiltinBody parent) {
            members.add(parent);
            mass=parent.mass();
            origin=parent.center();
            velocity=parent.velocity();
            spin=parent.spin();
            angular=apply(parent,parent.inertia(),spin);
        }

        void balance() {
            if (!(mass>0) || spin.lengthSqr()<1e-16) return;
            double total=0;
            Vec3 offset=Vec3.ZERO;
            float[] actual=new float[6];
            for (BuiltinBody b : members) {
                // Missing material, scripted separation impulses and moving joints are external inputs.
                if (!b.active() || b.still() || b.reshape || b.index==0 || b.frozen || !(b.mass()>0)) return;
                Vec3 r=b.center().subtract(origin);
                Vec3 expected=velocity.add(spin.cross(r));
                b.world.solver.velocity(b.index,actual);
                if (b.velocity().distanceToSqr(expected)>1e-10 || b.spin().distanceToSqr(spin)>1e-10
                        || expected.distanceToSqr(new Vec3(actual[0],actual[1],actual[2]))>1e-8*(1+expected.lengthSqr())
                        || spin.distanceToSqr(new Vec3(actual[3],actual[4],actual[5]))>1e-8*(1+spin.lengthSqr())) return;
                total+=b.mass();
                offset=offset.add(r.scale(b.mass()));
            }
            if (Math.abs(total-mass)>1e-6*mass) return;
            Vec3 center=origin.add(offset.scale(1/total));
            // Parallel-axis theorem for every fragment, including its orbital contribution.
            Vec3 a=Vec3.ZERO,b=Vec3.ZERO,c=Vec3.ZERO;
            for (BuiltinBody piece : members) {
                Vec3 r=piece.center().subtract(center);
                double[] inertia=piece.inertia();
                a=a.add(column(piece,inertia,r,X));
                b=b.add(column(piece,inertia,r,Y));
                c=c.add(column(piece,inertia,r,Z));
            }
            double det=a.dot(b.cross(c));
            if (!(det>1e-12*a.length()*b.length()*c.length())) return;
            Vec3 target=angular.add(origin.subtract(center).cross(velocity.scale(mass)));
            Vec3 omega=new Vec3(target.dot(b.cross(c)),target.dot(c.cross(a)),target.dot(a.cross(b))).scale(1/det);
            if (!Double.isFinite(omega.lengthSqr()) || omega.length()>spin.length()*1.2+1e-5) return;
            if (center.distanceToSqr(origin)<1e-18 && spin.distanceToSqr(omega)<1e-18) return;
            Vec3 drift=velocity.scale(mass/total);
            for (BuiltinBody piece : members)
                piece.velocity(drift.add(omega.cross(piece.center().subtract(center))),omega);
        }
    }
}

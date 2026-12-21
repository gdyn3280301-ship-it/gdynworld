package com.gaodynasty.gdynworld.internal.physics;

import com.gaodynasty.gdynworld.api.physics.Handle;
import com.gaodynasty.gdynworld.api.physics.RigidBodies;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;

import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.Predicate;

@EventBusSubscriber(modid="gdynworld")
public final class SableBodies {
    private SableBodies() {}
    private static final IdentityHashMap<ServerLevel,Set<Body>> levels=new IdentityHashMap<>();

    private static void thread(ServerLevel level) {
        if(!level.getServer().isSameThread()) throw new IllegalStateException("Rigid bodies require the server thread");
    }
    private static RuntimeException failure(Throwable t) {
        if(t instanceof Error e) throw e;
        if(t instanceof RuntimeException e) return e;
        return new IllegalStateException("Sable API invocation failed",t);
    }
    private static Object system(ServerLevel level) {
        thread(level);
        var api=SableAccess.INSTANCE;
        if(api==null) return null;
        try {
            Object system=api.system.invoke(level);
            if(system==null) return null;
            Object pipeline=api.pipeline.invoke(system);
            // Sable's static pipeline accepts addObject but returns a null BoxHandle.
            return pipeline!=null && pipeline.getClass().getName().equals(
                    "dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsPipeline") ? system : null;
        } catch(Throwable t) { throw failure(t); }
    }
    public static Object rigidPipeline(ServerLevel level) {
        Object system=system(level);
        if(system==null) throw new IllegalStateException("Sable Rapier unavailable");
        try { return SableAccess.INSTANCE.pipeline.invoke(system); }
        catch(Throwable t) { throw failure(t); }
    }
    public static boolean available(ServerLevel level) { return system(level)!=null; }

    private static Vector3d vector(Vec3 v) {
        if(!(v.lengthSqr()<=Float.MAX_VALUE))
            throw new IllegalArgumentException("Invalid physics vector");
        return new Vector3d(v.x,v.y,v.z);
    }
    public static RigidBodies.Box create(ScriptBase owner,ServerLevel level,Vec3 center,Vec3 half,double mass,Quaterniondc q) {
        java.util.Objects.requireNonNull(owner);
        var pos=vector(center);
        var dimensions=vector(half);
        // Sable enumerates every chunk section touched by the bounding sphere on every tick.
        if(!(half.x>=Float.MIN_NORMAL && half.y>=Float.MIN_NORMAL && half.z>=Float.MIN_NORMAL
                && Math.max(half.x,Math.max(half.y,half.z))<=64
                && mass>=Float.MIN_NORMAL && mass<=Float.MAX_VALUE)
                || !Double.isFinite(q.lengthSquared()) || q.lengthSquared()<1e-20)
            throw new IllegalArgumentException("Invalid box size, mass or orientation");
        Object system=system(level);
        if(system==null) throw new IllegalStateException("Sable Rapier unavailable for this level");
        var api=SableAccess.INSTANCE;
        try {
            Object pose=api.pose.invoke();
            ((Vector3d)api.position.invoke(pose)).set(pos);
            ((Quaterniond)api.orientation.invoke(pose)).set(q).normalize();
            Object box=api.box.invoke(pose,dimensions,mass);
            api.add.invoke(system,box);
            try {
                var body=new Body(owner,level,system,box,api.handle.invoke(level,box),api.readPose.invoke(box));
                levels.computeIfAbsent(level,k->new HashSet<>()).add(body);
                return owner.own(body);
            } catch(Throwable t) {
                api.remove.invoke(system,box);
                throw t;
            }
        } catch(Throwable t) { throw failure(t); }
    }

    private static final class Body implements RigidBodies.Box {
        ScriptBase owner;
        final ServerLevel level;
        final Object system,box,handle;
        final Vector3d pos,vel=new Vector3d();
        final Quaterniond rot;
        final Set<Joint> joints=new HashSet<>();
        boolean closed;

        Body(ScriptBase owner,ServerLevel level,Object system,Object box,Object handle,Object pose) throws Throwable {
            this.owner=owner;
            this.level=level;
            this.system=system;
            this.box=box;
            this.handle=java.util.Objects.requireNonNull(handle);
            var api=SableAccess.INSTANCE;
            pos=(Vector3d)api.position.invoke(pose);
            rot=(Quaterniond)api.orientation.invoke(pose);
        }
        public boolean active() {
            if(closed) return false;
            thread(level);
            try { return (boolean)SableAccess.INSTANCE.active.invoke(box); }
            catch(Throwable t) { throw failure(t); }
        }
        void require() { if(!active()) throw new IllegalStateException("Inactive rigid body"); }
        void sample() {
            try { SableAccess.INSTANCE.update.invoke(box); }
            catch(Throwable t) { throw failure(t); }
        }
        public Vec3 position() { require(); return new Vec3(pos.x,pos.y,pos.z); }
        public Quaterniond orientation(Quaterniond dest) { require(); return dest.set(rot); }
        public Vec3 velocity() {
            require();
            try {
                SableAccess.INSTANCE.velocity.invoke(handle,vel);
                return new Vec3(vel.x,vel.y,vel.z);
            } catch(Throwable t) { throw failure(t); }
        }
        public void impulse(Vec3 impulse) {
            require();
            try { SableAccess.INSTANCE.impulse.invoke(handle,vector(impulse)); }
            catch(Throwable t) { throw failure(t); }
        }
        public void impulseAt(Vec3 offset,Vec3 impulse) {
            require();
            try { SableAccess.INSTANCE.atPoint.invoke(handle,vector(offset),vector(impulse)); }
            catch(Throwable t) { throw failure(t); }
        }
        void release(boolean remove) {
            while(!joints.isEmpty()) joints.iterator().next().close();
            owner.disown(this);
            owner=null;
            closed=true;
            if(remove) try { SableAccess.INSTANCE.remove.invoke(system,box); }
            catch(Throwable t) { throw failure(t); }
        }
        public void close() {
            if(closed) return;
            boolean remove=active();
            var set=levels.get(level);
            set.remove(this);
            if(set.isEmpty()) levels.remove(level);
            release(remove);
        }
    }

    public static Handle fix(ScriptBase owner,RigidBodies.Box first,RigidBodies.Box second) {
        return connect(owner,first,second,null,null);
    }

    public static RigidBodies.Hinge hinge(ScriptBase owner,RigidBodies.Box first,RigidBodies.Box second,
                                          Vec3 pivot,Vec3 axis) {
        var direction=vector(axis);
        if(direction.lengthSquared()<1e-18) throw new IllegalArgumentException("Missing hinge axis");
        return (Hinge)connect(owner,first,second,vector(pivot),direction.normalize());
    }

    private static Joint connect(ScriptBase owner,RigidBodies.Box first,RigidBodies.Box second,
                                 Vector3d pivot,Vector3d axis) {
        java.util.Objects.requireNonNull(owner);
        if(!(first instanceof Body a) || !(second instanceof Body b) || a==b || a.level!=b.level)
            throw new IllegalArgumentException("Expected two distinct bodies in the same level");
        a.require();
        b.require();
        a.sample();
        b.sample();
        var api=SableAccess.INSTANCE;
        try {
            Object pipeline=api.pipeline.invoke(a.system);
            Object config;
            if(axis==null) {
                var offset=a.rot.transformInverse(new Vector3d(b.pos).sub(a.pos));
                var relative=new Quaterniond(a.rot).invert().mul(b.rot);
                config=api.fixed.invoke(offset,new Vector3d(),relative);
            } else {
                var frame=new Quaterniond().rotationTo(1,0,0,axis.x,axis.y,axis.z);
                var left=a.rot.transformInverse(new Vector3d(pivot).sub(a.pos));
                var right=b.rot.transformInverse(new Vector3d(pivot).sub(b.pos));
                config=api.generic.invoke(left,right,new Quaterniond(a.rot).invert().mul(frame),
                        new Quaterniond(b.rot).invert().mul(frame),api.locked);
            }
            Object nativeJoint=api.constrain.invoke(pipeline,a.box,b.box,config);
            java.util.Objects.requireNonNull(nativeJoint);
            Joint joint=axis==null?new Joint(owner,a,b,nativeJoint):new Hinge(owner,a,b,nativeJoint);
            a.joints.add(joint);
            b.joints.add(joint);
            return owner.own(joint);
        } catch(Throwable t) { throw failure(t); }
    }

    private static final class Hinge extends Joint implements RigidBodies.Hinge {
        Hinge(ScriptBase owner,Body a,Body b,Object joint) { super(owner,a,b,joint); }
        private void wake(SableAccess api) throws Throwable {
            api.wake.invoke(a.box);
            api.wake.invoke(b.box);
        }
        public void limits(double min,double max) {
            if(!(min>=-180 && min<=max && max<=180)) throw new IllegalArgumentException("Invalid hinge limits");
            if(!active()) throw new IllegalStateException("Inactive hinge");
            var api=SableAccess.INSTANCE;
            try {
                api.limit.invoke(joint,api.angularX,Math.toRadians(min),Math.toRadians(max));
                wake(api);
            } catch(Throwable t) { throw failure(t); }
        }
        public void servo(double degrees,double stiffness,double damping,double maxTorque) {
            if(!(Math.abs(degrees)<=180 && stiffness>=0 && damping>=0 && maxTorque>0
                    && stiffness+damping+maxTorque<=Float.MAX_VALUE))
                throw new IllegalArgumentException("Invalid hinge servo");
            if(!active()) throw new IllegalStateException("Inactive hinge");
            var api=SableAccess.INSTANCE;
            try {
                api.motor.invoke(joint,api.angularX,Math.toRadians(degrees),stiffness,damping,true,maxTorque);
                wake(api);
            } catch(Throwable t) { throw failure(t); }
        }
    }

    private static class Joint implements Handle {
        ScriptBase owner;
        final Body a,b;
        final Object joint;
        boolean closed;
        Joint(ScriptBase owner,Body a,Body b,Object joint) {
            this.owner=owner;
            this.a=a;
            this.b=b;
            this.joint=joint;
        }
        public boolean active() {
            if(closed || !a.active() || !b.active()) return false;
            try { return (boolean)SableAccess.INSTANCE.valid.invoke(joint); }
            catch(Throwable t) { throw failure(t); }
        }
        public void close() {
            if(closed) return;
            boolean remove=active();
            closed=true;
            a.joints.remove(this);
            b.joints.remove(this);
            owner.disown(this);
            owner=null;
            if(remove) try { SableAccess.INSTANCE.release.invoke(joint); }
            catch(Throwable t) { throw failure(t); }
        }
    }

    // Sable needs fresh positions for its chunk tickets even if no script reads a body's pose.
    @SubscribeEvent
    static void tick(LevelTickEvent.Post event) {
        if(!(event.getLevel() instanceof ServerLevel level)) return;
        var bodies=levels.get(level);
        if(bodies==null) return;
        for(var it=bodies.iterator();it.hasNext();) {
            Body body=it.next();
            if(body.active()) body.sample();
            else { it.remove(); body.release(false); }
        }
        if(bodies.isEmpty()) levels.remove(level);
    }

    static void purge(Predicate<Class<?>> stale) {
        for(var set:java.util.List.copyOf(levels.values())) {
            for(Body body:set.toArray(Body[]::new)) {
                if(stale.test(body.owner.getClass())) body.close();
                else for(Joint j:body.joints.toArray(Joint[]::new)) if(j.a==body && stale.test(j.owner.getClass())) j.close();
            }
        }
    }
    @SubscribeEvent
    static void stop(ServerStoppingEvent event) {
        for(var level:levels.keySet().toArray(ServerLevel[]::new)) clear(level);
    }
    @SubscribeEvent
    static void unload(LevelEvent.Unload event) {
        if(event.getLevel() instanceof ServerLevel level) clear(level);
    }
    private static void clear(ServerLevel level) {
        var set=levels.get(level);
        if(set!=null) for(Body body:set.toArray(Body[]::new)) body.close();
    }
}

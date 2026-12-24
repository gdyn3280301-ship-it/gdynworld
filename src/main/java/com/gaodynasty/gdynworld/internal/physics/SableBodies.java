package com.gaodynasty.gdynworld.internal.physics;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.internal.physics.backend.Backend;
import com.gaodynasty.gdynworld.internal.physics.backend.Backends;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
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

/** Sable 后端：盒体、固定连接、铰链。整个类不碰 Sable 的类型，没装也能加载。 */
@EventBusSubscriber(modid="gdynworld")
public final class SableBodies implements Backend {
    @Override public String id() { return "sable"; }
    @Override public boolean installed() { return SableAccess.INSTANCE!=null; }
    @Override public boolean ready(ServerLevel level) { return available(level); }
    @Override public boolean supports(Bodies.Feature feature) { return false; }
    @Override public java.util.Collection<? extends BodyBase> all(ServerLevel level) { return levels.getOrDefault(level,Set.of()); }
    @Override public void begin(ServerLevel level) {
        for(Body b:levels.getOrDefault(level,Set.of())) if(b.simulated()) b.read();
    }
    @Override public void end(ServerLevel level) {}
    @Override public void purge(Predicate<Class<?>> stale) { drop(stale); }
    @Override public String stats(ServerLevel level) { return "bodies="+all(level).size(); }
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
    @Override public RigidBody create(Bodies.Builder spec) {
        var owner=spec.owner;
        var level=spec.level;
        var part=spec.shape.boxes().getFirst();
        if(part.local().position().lengthSqr()>1e-12 || Math.abs(part.local().w())<1-1e-9)
            throw new UnsupportedOperationException("Sable boxes must be centred on the body origin");
        Vec3 center=spec.position,half=part.size().scale(.5);
        double mass=spec.mass;
        Quaterniondc q=spec.orientation;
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
                var body=new Body(spec,system,box,api.handle.invoke(level,box),api.readPose.invoke(box));
                levels.computeIfAbsent(level,k->new HashSet<>()).add(body);
                if(spec.velocity.lengthSqr()>0) body.push(spec.velocity.scale(mass));
                return owner.own(body);
            } catch(Throwable t) {
                api.remove.invoke(system,box);
                throw t;
            }
        } catch(Throwable t) { throw failure(t); }
    }

    private static final class Body extends BodyBase {
        final Object system,box,handle;
        final Vector3d pos,vel=new Vector3d();
        final Quaterniond rot,last=new Quaterniond();
        final Set<Joint> joints=new HashSet<>();

        Body(Bodies.Builder spec,Object system,Object box,Object handle,Object pose) throws Throwable {
            super(java.util.UUID.randomUUID(),spec.owner,spec.level,spec.shape,spec.mass,"",spec.block,spec.model);
            this.system=system;
            this.box=box;
            this.handle=java.util.Objects.requireNonNull(handle);
            var api=SableAccess.INSTANCE;
            pos=(Vector3d)api.position.invoke(pose);
            rot=(Quaterniond)api.orientation.invoke(pose);
            last.set(rot);
            pose(pos.x,pos.y,pos.z,rot.x,rot.y,rot.z,rot.w);
        }
        @Override public boolean active() {
            if(closed) return false;
            thread();
            try { return (boolean)SableAccess.INSTANCE.active.invoke(box); }
            catch(Throwable t) { throw failure(t); }
        }
        @Override public boolean simulated() { return active(); }
        @Override public boolean asleep() { return linear.lengthSqr()<1e-6 && spin.lengthSqr()<1e-6; }
        void sample() {
            try { SableAccess.INSTANCE.update.invoke(box); }
            catch(Throwable t) { throw failure(t); }
        }
        void read() {
            try { SableAccess.INSTANCE.velocity.invoke(handle,vel); }
            catch(Throwable t) { throw failure(t); }
            linear=new Vec3(vel.x,vel.y,vel.z);
            if(pos.distanceSquared(x,y,z)<1e-10 && Math.abs(rot.dot(last))>1-1e-12) { spin=Vec3.ZERO; return; }
            // Sable 不给角速度，用两刻的姿态差算
            var turn=new Quaterniond(rot).mul(new Quaterniond(last).conjugate());
            double k=(turn.w<0?-2:2)/DT;
            spin=new Vec3(turn.x*k,turn.y*k,turn.z*k);
            last.set(rot);
            pose(pos.x,pos.y,pos.z,rot.x,rot.y,rot.z,rot.w);
        }
        @Override public void push(Vec3 impulse) {
            require();
            var j=rot.transformInverse(vector(impulse));
            try { SableAccess.INSTANCE.impulse.invoke(handle,j); }
            catch(Throwable t) { throw failure(t); }
        }
        @Override public void pushAt(Vec3 point,Vec3 impulse) {
            require();
            var at=rot.transformInverse(vector(point).sub(pos));
            var j=rot.transformInverse(vector(impulse));
            try { SableAccess.INSTANCE.atPoint.invoke(handle,at,j); }
            catch(Throwable t) { throw failure(t); }
        }
        @Override public void force(double fx,double fy,double fz,double tx,double ty,double tz) {
            push(new Vec3(fx,fy,fz).scale(DT));
        }
        @Override public void velocity(Vec3 v,Vec3 w) { throw new UnsupportedOperationException("Sable backend cannot set velocity, use push"); }
        @Override public void teleport(Vec3 p,Quaterniondc q) { throw new UnsupportedOperationException("Sable backend cannot teleport bodies"); }
        void release(boolean remove) {
            while(!joints.isEmpty()) joints.iterator().next().close();
            retire();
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

    @Override public Joints.Joint fix(ScriptBase owner,RigidBody first,RigidBody second) {
        return connect(owner,first,second,null,null);
    }

    @Override public Joints.Hinge hinge(ScriptBase owner,RigidBody first,RigidBody second,Vec3 pivot,Vec3 axis) {
        if(second==null) Backends.require(this,Bodies.Feature.BREAK);
        var direction=vector(axis);
        if(direction.lengthSquared()<1e-18) throw new IllegalArgumentException("Missing hinge axis");
        return (Hinge)connect(owner,first,second,vector(pivot),direction.normalize());
    }

    private static Joint connect(ScriptBase owner,RigidBody first,RigidBody second,
                                 Vector3d pivot,Vector3d axis) {
        java.util.Objects.requireNonNull(owner);
        if(!(first instanceof Body a) || !(second instanceof Body b) || a==b || a.level()!=b.level())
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
            Joint joint=axis==null?new Joint(owner,a,b,nativeJoint):new Hinge(owner,a,b,nativeJoint,axis);
            a.joints.add(joint);
            b.joints.add(joint);
            return owner.own(joint);
        } catch(Throwable t) { throw failure(t); }
    }

    private static final class Hinge extends Joint implements Joints.Hinge {
        private final Vector3d axis;
        private final Quaterniond rest;
        @Override public Joints.Hinge spring(double from,double to,java.util.function.DoubleUnaryOperator torque,double damping) {
            throw new UnsupportedOperationException("Physics backend sable does not support spring curves");
        }
        Hinge(ScriptBase owner,Body a,Body b,Object joint,Vector3d axis) {
            super(owner,a,b,joint);
            this.axis=a.rot.transformInverse(new Vector3d(axis));
            rest=new Quaterniond(a.rot).conjugate().mul(b.rot);
        }
        private void wake(SableAccess api) throws Throwable {
            api.wake.invoke(a.box);
            api.wake.invoke(b.box);
        }
        @Override public Hinge limits(double min,double max) {
            if(!(min>=-180 && min<=max && max<=180)) throw new IllegalArgumentException("Invalid hinge limits");
            if(!active()) throw new IllegalStateException("Inactive hinge");
            var api=SableAccess.INSTANCE;
            try {
                api.limit.invoke(joint,api.angularX,Math.toRadians(min),Math.toRadians(max));
                wake(api);
            } catch(Throwable t) { throw failure(t); }
            return this;
        }
        @Override public Hinge servo(double degrees,double stiffness,double damping,double maxTorque) {
            if(!(Math.abs(degrees)<=180 && stiffness>=0 && damping>=0 && maxTorque>0
                    && stiffness+damping+maxTorque<=Float.MAX_VALUE))
                throw new IllegalArgumentException("Invalid hinge servo");
            if(!active()) throw new IllegalStateException("Inactive hinge");
            var api=SableAccess.INSTANCE;
            try {
                api.motor.invoke(joint,api.angularX,Math.toRadians(degrees),stiffness,damping,true,maxTorque);
                wake(api);
            } catch(Throwable t) { throw failure(t); }
            return this;
        }
        @Override public Hinge motor(double speed,double maxTorque) { throw new UnsupportedOperationException("Sable backend has no motor"); }
        @Override public Hinge release() { return servo(0,0,0,1); }
        @Override public double angle() {
            var turn=new Quaterniond(a.rot).conjugate().mul(b.rot).mul(new Quaterniond(rest).conjugate());
            return Math.toDegrees(2*Math.atan2(turn.x*axis.x+turn.y*axis.y+turn.z*axis.z,turn.w));
        }
    }

    private static class Joint implements Joints.Joint {
        @Override public RigidBody first() { return a; }
        @Override public String kind() { return this instanceof Joints.Hinge ? "hinge" : "custom"; }
        @Override public Vec3 at() { return a.center(); }
        @Override public Vec3 atSecond() { return b.center(); }
        @Override public Vec3 axis() { return new Vec3(1,0,0); }
        private final net.minecraft.nbt.CompoundTag data=new net.minecraft.nbt.CompoundTag();
        @Override public net.minecraft.nbt.CompoundTag data() { return data; }
        @Override public RigidBody second() { return b; }
        @Override public Joint breakAt(double force,double torque) { throw new UnsupportedOperationException("Sable backend has no breakable joints"); }
        @Override public Joint onBreak(Runnable action) { return breakAt(0,0); }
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

    private static void drop(Predicate<Class<?>> stale) {
        for(var set:java.util.List.copyOf(levels.values())) {
            for(Body body:set.toArray(Body[]::new)) {
                if(body.purge(stale)) body.close();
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

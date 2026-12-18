package com.gaodynasty.gdynworld.internal.physics;

import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import org.joml.Quaterniondc;
import org.joml.Vector3dc;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;

/** Link public Sable 2.0.6 API once, without making the optional jars part of script compilation. */
final class SableAccess {
    static final SableAccess INSTANCE=load();
    private static SableAccess load() {
        if (!ModList.get().isLoaded("sable")) return null;
        try { return new SableAccess(); }
        catch (ReflectiveOperationException | LinkageError e) {
            LogUtils.getLogger().error("Sable rigid body API unavailable",e);
            return null;
        }
    }

    final MethodHandle system, pipeline, pose, position, orientation, box, add, remove, active, update,
            readPose, handle, velocity, impulse, atPoint, fixed, constrain, valid, release;
    final MethodHandle generic, limit, motor, wake;
    final Object angularX;
    final java.util.Set<Object> locked;

    private SableAccess() throws ReflectiveOperationException {
        var systems=type("sublevel.system.SubLevelPhysicsSystem");
        var poses=type("companion.math.Pose3d");
        var objects=type("api.physics.object.ArbitraryPhysicsObject");
        var boxes=type("api.physics.object.box.BoxPhysicsObject");
        var bodies=type("api.physics.PhysicsPipelineBody");
        var handles=type("api.physics.handle.RigidBodyHandle");
        var constraints=type("api.physics.constraint.PhysicsConstraintHandle");
        var lookup=MethodHandles.publicLookup();
        system=method(systems,"get",Level.class);
        pipeline=method(systems,"getPipeline");
        pose=lookup.unreflectConstructor(poses.getConstructor());
        position=method(poses,"position");
        orientation=method(poses,"orientation");
        box=lookup.unreflectConstructor(boxes.getConstructor(type("companion.math.Pose3dc"),Vector3dc.class,double.class));
        add=method(systems,"addObject",objects);
        remove=method(systems,"removeObject",objects);
        active=method(boxes,"isActive");
        update=method(boxes,"updatePose");
        readPose=method(boxes,"getPose");
        handle=method(handles,"of",ServerLevel.class,bodies);
        velocity=method(handles,"getLinearVelocity",org.joml.Vector3d.class);
        impulse=method(handles,"applyLinearImpulse",Vector3dc.class);
        atPoint=method(handles,"applyImpulseAtPoint",Vector3dc.class,Vector3dc.class);
        fixed=lookup.unreflectConstructor(type("api.physics.constraint.FixedConstraintConfiguration")
                .getConstructor(Vector3dc.class,Vector3dc.class,Quaterniondc.class));
        constrain=method(type("api.physics.PhysicsPipeline"),"addConstraint",bodies,bodies,
                type("api.physics.constraint.PhysicsConstraintConfiguration"));
        valid=method(constraints,"isValid");
        release=method(constraints,"remove");
        var axis=type("api.physics.constraint.ConstraintJointAxis");
        angularX=axis.getField("ANGULAR_X").get(null);
        var axes=new java.util.HashSet<>(java.util.List.of(axis.getEnumConstants()));
        axes.remove(angularX);
        locked=java.util.Set.copyOf(axes);
        generic=lookup.unreflectConstructor(type("api.physics.constraint.GenericConstraintConfiguration")
                .getConstructor(Vector3dc.class,Vector3dc.class,Quaterniondc.class,Quaterniondc.class,java.util.Set.class));
        limit=method(type("api.physics.constraint.GenericConstraintHandle"),"setLimit",axis,double.class,double.class);
        motor=method(constraints,"setMotor",axis,double.class,double.class,double.class,boolean.class,double.class);
        wake=method(boxes,"wakeUp");
    }

    private static Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName("dev.ryanhcode.sable."+name,false,SableAccess.class.getClassLoader());
    }

    private static MethodHandle method(Class<?> type,String name,Class<?>... parameters) throws ReflectiveOperationException {
        return MethodHandles.publicLookup().unreflect(type.getMethod(name,parameters));
    }
}

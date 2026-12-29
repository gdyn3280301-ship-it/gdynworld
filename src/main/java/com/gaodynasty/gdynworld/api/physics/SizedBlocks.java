package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.api.script.ScriptBase;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

/** Immutable model-only box. Lengths in blocks, density in solver mass per cubic block. */
public record SizedBlocks(BlockState look, double width, double height, double depth, double density) {
    public SizedBlocks {
        double mass = width*height*depth*density;
        if (look.isAir() || look.hasBlockEntity() || !(width>0 && height>0 && depth>0 &&
                (float)mass>0 && Float.isFinite((float)mass))) throw new IllegalArgumentException("Invalid sized block");
        Colliders.box(width,height,depth);
    }

    /** Align local +Y to the face. Twist in radians around local +Y. */
    public Colliders.Pose onFace(Vec3 hit, Vec3 normal, double twist) {
        Vec3 n = normal.normalize();
        if (n.lengthSqr()<.99) throw new IllegalArgumentException("Invalid normal");
        var q = new Quaterniond().rotationTo(0,1,0,n.x,n.y,n.z).rotateY(twist);
        return new Colliders.Pose(hit.add(n.scale(height*.5)),q);
    }

    /**
     * Place a scaled box tangent to a surface. The frame origin is the contact point.
     * Offset (blocks), unit normal and intrinsic XYZ angles (radians) are in the surface frame.
     * Translation is applied after rotation, so rotating a beam does not rotate its offset.
     */
    public static Colliders.Pose aligned(Colliders.Pose frame, Vec3 normal, Vec3 size, Vec3 offset, Vec3 angles) {
        Vec3 n = normal.normalize();
        if (!(n.lengthSqr() > .99 && size.x > 0 && size.y > 0 && size.z > 0))
            throw new IllegalArgumentException("Invalid placement frame");
        var q = new Quaterniond().rotationXYZ(angles.x, angles.y, angles.z);
        var axis = q.transformInverse(new org.joml.Vector3d(n.x,n.y,n.z));
        double extent = .5 * (Math.abs(axis.x)*size.x + Math.abs(axis.y)*size.y + Math.abs(axis.z)*size.z);
        return frame.then(new Colliders.Pose(offset.add(n.scale(extent)), q));
    }

    /** Append to an assembly before spawning. Local center, orientation and real mass stay together. */
    public void append(BodyPlan plan, String name, Colliders.Pose local) {
        plan.part(name).box(local,new Vec3(width,height,depth),width*height*depth*density).look(look);
    }

    /** Attach to an existing body. Uses the actual parent frame, including its rotation. */
    public String mount(RigidBody parent, String name, Colliders.Pose world) {
        var shape = Colliders.box(width,height,depth);
        if (!Bodies.free(parent.level(),shape,world)) return null;
        var frame = parent.pose();
        var local = new Colliders.Pose(frame.local(world.position()),frame.rotation().conjugate().mul(world.rotation()));
        return parent.mount(name,local,plan -> plan.box(Vec3.ZERO,new Vec3(width,height,depth),
                width*height*depth*density).look(look));
    }

    /** Server thread. No terrain extraction or integer grid. Null if placement is obstructed. */
    public Bodies.Builder prepare(ScriptBase owner, ServerLevel level, Colliders.Pose pose) {
        var shape = Colliders.box(width,height,depth);
        if (!Bodies.free(level,shape,pose)) return null;
        return Bodies.create(owner,level,shape).at(pose.position()).rotation(pose.rotation())
                .mass(width*height*depth*density).look(look);
    }
}

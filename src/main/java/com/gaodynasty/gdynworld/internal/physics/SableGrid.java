package com.gaodynasty.gdynworld.internal.physics;

import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.api.physics.MovingSpaces;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;

import java.lang.reflect.Method;
import java.lang.invoke.*;
import java.util.Optional;
import java.util.UUID;

/** A plot created from scratch. Never pass a world block or an existing ship to the allocator. */
public final class SableGrid implements MovingSpaces.Grid {
    private static final class Api {
        private static Class<?> type(String name) throws ClassNotFoundException {
            return Class.forName("dev.ryanhcode.sable."+name);
        }
        final Class<?> container=type("api.sublevel.SubLevelContainer"), space=type("sublevel.SubLevel"),
                plot=type("sublevel.plot.LevelPlot"), pose=type("companion.math.Pose3d"),
                pipeline=type("api.physics.PhysicsPipeline"), body=type("api.physics.PhysicsPipelineBody"),
                reason=type("sublevel.storage.SubLevelRemovalReason");
        // Reflection over all overloads would resolve ClientLevel on dedicated servers.
        final MethodHandles.Lookup lookup=MethodHandles.publicLookup();
        final MethodHandle get=lookup.findStatic(container,"getContainer",MethodType.methodType(
                        type("api.sublevel.ServerSubLevelContainer"),ServerLevel.class)),
                allocate=lookup.findVirtual(container,"allocateNewSubLevel",MethodType.methodType(space,pose)),
                remove=lookup.findVirtual(container,"removeSubLevel",MethodType.methodType(void.class,space,reason));
        final Method getPlot=space.getMethod("getPlot"), id=space.getMethod("getUniqueId"),
                removed=space.getMethod("isRemoved"), logical=space.getMethod("logicalPose"),
                center=plot.getMethod("getCenterBlock"), chunk=plot.getMethod("getCenterChunk"),
                prepare=plot.getMethod("newEmptyChunk",ChunkPos.class),
                pivot=pose.getMethod("rotationPoint"), last=space.getMethod("updateLastPose"),
                reset=pipeline.getMethod("resetVelocity",body),
                teleport=pipeline.getMethod("teleport",body,Vector3dc.class,Quaterniondc.class);
        final Object discard=reason.getField("REMOVED").get(null);
        Api() throws ReflectiveOperationException {}
    }
    private static Api api;
    private ScriptBase owner;
    private final ServerLevel level;
    private final Object space, pipeline;
    private final MovingSpaces.Anchor origin;

    private SableGrid(ScriptBase owner,ServerLevel level,Object pipeline,Object space,MovingSpaces.Anchor origin) {
        this.owner=owner;
        this.level=level;
        this.pipeline=pipeline;
        this.space=space;
        this.origin=origin;
    }

    public static Optional<MovingSpaces.Grid> create(ScriptBase owner,ServerLevel level,Pose bottom,BlockState first) {
        java.util.Objects.requireNonNull(owner);
        if(!SableBodies.available(level)) return Optional.empty();
        if(first.isAir() || !first.getFluidState().isEmpty()) throw new IllegalArgumentException("Expected solid seed");
        var backend=SableAccess.INSTANCE;
        var pipeline=SableBodies.rigidPipeline(level);
        try {
            if(api==null) api=new Api();
            var container=api.get.invoke(level);
            var initial=backend.pose.invoke();
            var center=bottom.world(new Vec3(0,.5,0));
            ((Vector3d)backend.position.invoke(initial)).set(center.x,center.y,center.z);
            ((Quaterniond)backend.orientation.invoke(initial)).set(bottom.rotation());
            var space=api.allocate.invoke(container,initial);
            try {
                var plot=api.getPlot.invoke(space);
                api.prepare.invoke(plot,api.chunk.invoke(plot));
                var pos=(BlockPos)api.center.invoke(plot);
                var anchor=new MovingSpaces.Anchor(level.dimension(),pos,(UUID)api.id.invoke(space));
                var grid=new SableGrid(owner,level,pipeline,space,anchor);
                if(!grid.put(BlockPos.ZERO,first) || !grid.follow(bottom))
                    throw new IllegalStateException("Could not seed fresh plot");
                api.last.invoke(space);
                return Optional.of(owner.own(grid));
            } catch(Throwable failure) {
                if(!(boolean)api.removed.invoke(space)) api.remove.invoke(container,space,api.discard);
                throw failure;
            }
        } catch(Throwable error) { throw new IllegalStateException("Sable grid creation failed",error); }
    }

    @Override public MovingSpaces.Anchor origin() { return origin; }

    @Override public boolean active() {
        if(!level.getServer().isSameThread()) throw new IllegalStateException("Use server thread");
        try { return owner!=null && !(boolean)api.removed.invoke(space); }
        catch(ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }

    @Override public boolean put(BlockPos offset,BlockState state) {
        if(!active() || state.isAir() || offset.distSqr(BlockPos.ZERO)>64*64) return false;
        var pos=origin.block().offset(offset);
        if(!level.hasChunkAt(pos) || !origin.space().equals(MovingSpaces.anchor(level,pos).space())
                || !level.isEmptyBlock(pos)) return false;
        return level.setBlockAndUpdate(pos,state);
    }

    @Override public boolean follow(Pose bottom) {
        if(!active() || !origin.supported(level) || !origin.equals(MovingSpaces.anchor(level,origin.block()))) return false;
        try {
            // Re-evaluate the centre of mass when blocks are added or removed.
            var pivot=(Vector3dc)api.pivot.invoke(api.logical.invoke(space));
            var base=Vec3.atBottomCenterOf(origin.block());
            var center=bottom.world(new Vec3(pivot.x()-base.x,pivot.y()-base.y,pivot.z()-base.z));
            api.reset.invoke(pipeline,space);
            api.teleport.invoke(pipeline,space,new Vector3d(center.x,center.y,center.z),bottom.rotation());
            return true;
        } catch(ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }

    @Override public void close() {
        if(owner!=null) {
            owner.disown(this);
            owner=null;
        }
    }
}

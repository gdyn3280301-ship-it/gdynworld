package com.gaodynasty.gdynworld.internal.physics.movement;

import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.internal.physics.SableBodies;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.joml.Vector3d;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

/** Server-only virtual lattice for Sable's kinematic solver. No plot allocation or world edits. */
final class SableSurface implements BlockGetter, InvocationHandler {
    private static final class Api {
        final Class<?> type=load("api.sublevel.KinematicContraption");
        final Class<?> bounds=load("companion.math.BoundingBox3i");
        final Class<?> boundsView=load("companion.math.BoundingBox3ic");
        final Class<?> mass=load("api.physics.mass.MassTracker");
        final Class<?> pipeline=load("api.physics.PhysicsPipeline");
        final Method set=bounds.getMethod("set",boundsView);
        final Method add=pipeline.getMethod("add",type);
        final Method remove=pipeline.getMethod("remove",type);
        Api() throws ReflectiveOperationException {}
        private static Class<?> load(String path) throws ClassNotFoundException {
            return Class.forName("dev.ryanhcode.sable."+path);
        }
    }
    private static Api api;
    private final ServerLevel level;
    private final Object pipeline,proxy,bounds,mass;
    private final Map<BlockPos,BlockState> grid=new HashMap<>();
    private final Pose local;
    private Pose from,to;
    private boolean closed;
    private int movedAt;

    SableSurface(ServerLevel level,Pose root,Pose local,Map<BlockPos,BlockState> blocks) {
        this.level=level;
        this.local=local;
        from=to=root;
        if(blocks.isEmpty() || blocks.size()>4096) throw new IllegalArgumentException("Expected 1..4096 cells");
        int x=64,y=64,z=64,X=-64,Y=-64,Z=-64;
        for(var entry:blocks.entrySet()) {
            var pos=entry.getKey().immutable();
            var state=entry.getValue();
            if(state.isAir() || state.hasBlockEntity() || local.world(net.minecraft.world.phys.Vec3.atCenterOf(pos)).length()>64
                    || pos.distSqr(BlockPos.ZERO)>64*64)
                throw new IllegalArgumentException("Invalid rigid surface cell "+pos);
            grid.put(pos,state);
            x=Math.min(x,pos.getX()); y=Math.min(y,pos.getY()); z=Math.min(z,pos.getZ());
            X=Math.max(X,pos.getX()); Y=Math.max(Y,pos.getY()); Z=Math.max(Z,pos.getZ());
        }
        if((X-x+1)*(Y-y+1)*(Z-z+1)>16384) throw new IllegalArgumentException("Rigid grid too sparse");
        pipeline=SableBodies.rigidPipeline(level);
        try {
            if(api==null) api=new Api();
            bounds=api.bounds.getConstructor(BlockPos.class,BlockPos.class)
                    .newInstance(new BlockPos(x,y,z),new BlockPos(X,Y,Z));
            mass=api.mass.getMethod("build",BlockGetter.class,api.boundsView).invoke(null,this,bounds);
            if(api.mass.getMethod("getCenterOfMass").invoke(mass)==null)
                throw new IllegalArgumentException("Rigid surface has no solid mass");
            api.mass.getMethod("moveCenterOfMass",Vector3d.class).invoke(mass,new Vector3d());
            proxy=Proxy.newProxyInstance(api.type.getClassLoader(),new Class<?>[]{api.type},this);
            try { api.add.invoke(pipeline,proxy); }
            catch(ReflectiveOperationException error) {
                api.remove.invoke(pipeline,proxy);
                throw error;
            }
        } catch(ReflectiveOperationException e) { throw new IllegalStateException("Sable surface registration failed",e); }
    }

    void move(Pose next) {
        from=to;
        to=next;
        movedAt=level.getServer().getTickCount();
    }

    private Pose sample(Object[] args) {
        if(args==null || movedAt!=level.getServer().getTickCount()) return to;
        // Sable samples t and t-1 to derive velocity, even during substeps.
        return from.interpolate(to,(double)args[0]);
    }

    @Override public Object invoke(Object self,Method method,Object[] args) throws Throwable {
        return switch(method.getName()) {
            case "equals" -> self==args[0];
            case "hashCode" -> System.identityHashCode(self);
            case "toString" -> "MovementSurface["+grid.size()+"]";
            case "sable$getLocalBounds" -> { api.set.invoke(args[0],bounds); yield null; }
            case "sable$getMassTracker" -> mass;
            case "sable$blockGetter" -> this;
            case "sable$getPosition" -> {
                var point=sample(args).world(local.position());
                yield new Vector3d(point.x,point.y,point.z);
            }
            case "sable$getOrientation" -> sample(args).rotation().mul(local.rotation());
            case "sable$isValid","sable$shouldCollide" -> !closed;
            case "sable$liftProviders" -> Map.of();
            default -> {
                if(method.isDefault()) yield InvocationHandler.invokeDefault(self,method,args);
                throw new UnsupportedOperationException(method.toString());
            }
        };
    }

    void close() {
        if(closed) return;
        closed=true;
        try { api.remove.invoke(pipeline,proxy); }
        catch(ReflectiveOperationException e) { throw new IllegalStateException("Sable surface removal failed",e); }
    }

    @Override public int getHeight() { return 129; }
    @Override public int getMinBuildHeight() { return -64; }
    @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
    @Override public BlockState getBlockState(BlockPos pos) { return grid.getOrDefault(pos,Blocks.AIR.defaultBlockState()); }
    @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
}

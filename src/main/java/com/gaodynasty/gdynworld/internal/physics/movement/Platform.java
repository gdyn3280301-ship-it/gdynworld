package com.gaodynasty.gdynworld.internal.physics.movement;

import com.gaodynasty.gdynworld.api.physics.Colliders.*;
import com.gaodynasty.gdynworld.api.physics.BlockMotion;
import net.minecraft.world.phys.Vec3;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import java.util.*;

final class Platform implements Collider {
    final long id;
    final Shape shape;
    final Motion motion;
    final double radius;
    final MeshIndex[] meshes;
    final Set<ServerPlayer> viewers = new HashSet<>();
    final Platforms world;
    ScriptBase owner;
    private final List<SableSurface> surfaces=new ArrayList<>();
    Pose pose,previous,target;
    Solid[] solids;
    AABB bounds;
    long revision, changedAt;
    long projectileTick=Long.MIN_VALUE;
    ArrayDeque<PlatformPayload> incoming;
    boolean blocked, closed, trackingDirty=true;

    Platform(Platforms world, ScriptBase owner,long id,Shape shape,Pose pose,Motion motion) {
        this.world=world;
        this.owner=owner;
        this.id=id;
        this.shape=shape;
        this.motion=motion;
        meshes=shape.meshes().stream().map(MeshIndex::shared).toArray(MeshIndex[]::new);
        double r=shape.boxes().stream().mapToDouble(b->b.local().position().length()+b.size().length()*.5).max().orElse(0);
        for(var mesh:meshes) r=Math.max(r,mesh.radius);
        radius=r;
        previous=this.pose=pose;
        install(pose,geometry(pose));
    }
    Solid[] geometry(Pose p) {
        Solid[] result=new Solid[shape.boxes().size()+meshes.length];
        int i=0;
        for(var box:shape.boxes()) result[i++]=new Solid(p,box);
        for(var mesh:meshes) {
            result[i]=new Solid(p,mesh,solids==null?null:solids[i]);
            i++;
        }
        return result;
    }
    void install(Pose p,Solid[] next) {
        previous=pose;
        pose=p;
        solids=next;
        bounds=next[0].bounds;
        for(int i=1;i<next.length;i++) bounds=bounds.minmax(next[i].bounds);
        changedAt=world.clock();
        world.index(this);
        for(var surface:surfaces) surface.move(p);
    }
    @Override public long id(){ return id; }
    @Override public Pose pose(){ return pose; }
    @Override public boolean active(){ return !closed; }
    @Override public BlockMotion.Result sweep(Vec3 delta,BlockMotion.Options options) {
        return BlockSweep.query(this,delta,options,false);
    }
    @Override public BlockMotion.Result slide(Vec3 delta,BlockMotion.Options options) {
        return BlockSweep.query(this,delta,options,true);
    }
    @Override public boolean addRigidSurface(Pose local, Map<net.minecraft.core.BlockPos,
            net.minecraft.world.level.block.state.BlockState> blocks) {
        world.checkThread();
        if(closed || !(world.level instanceof net.minecraft.server.level.ServerLevel level))
            throw new IllegalStateException("Expected active server collider");
        if(!com.gaodynasty.gdynworld.internal.physics.SableBodies.available(level)) return false;
        if(surfaces.size()>=16) throw new IllegalArgumentException("Too many rigid surfaces");
        surfaces.add(new SableSurface(level,pose,local,blocks));
        return true;
    }
    @Override public boolean blocked(){ return blocked; }
    @Override public void moveTo(Pose p) {
        world.checkThread();
        if(closed || motion!=Motion.KINEMATIC) throw new IllegalStateException("Inactive or static collider");
        target=Objects.requireNonNull(p);
        world.pending.add(this);
    }
    @Override public void close() {
        if(closed) return;
        world.checkThread();
        closed=true;
        world.remove(this);
        for(var surface:surfaces) surface.close();
        surfaces.clear();
        if(owner!=null) {
            owner.disown(this);
            owner=null;
        }
        for(var p:viewers) if(p.level()==world.level && !p.isRemoved()) PlatformPayload.remove(p,this);
        viewers.clear();
    }
}

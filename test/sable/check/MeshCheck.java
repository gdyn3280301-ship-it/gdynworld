package com.gaodynasty.gdynworld.internal.physics.movement;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.*;
import net.minecraft.world.phys.*;
import org.joml.Quaterniond;
import java.nio.file.*;
import java.util.*;

public final class MeshCheck {
    private static Solid solid(Shape shape) {
        return new Solid(new Pose(Vec3.ZERO),MeshIndex.shared(shape.meshes().getFirst()));
    }
    public static void check() {
        byte[] bytes;
        try { bytes=Files.readAllBytes(Path.of("examples/movement/assets/models/deck.glb")); }
        catch(Exception ex){throw new AssertionError(ex);}
        var all=Colliders.fromGlb(bytes);
        assert all.boxes().size()==1 && all.meshes().size()==2;
        var buf=new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),
                net.minecraft.core.RegistryAccess.EMPTY);
        try {
            var dim=net.minecraft.resources.ResourceLocation.parse("minecraft:overworld");
            var packet=new PlatformPayload(dim,1,0,new Pose(Vec3.ZERO),all, Motion.KINEMATIC);
            PlatformPayload.CODEC.encode(buf,packet);
            int full=buf.readableBytes();
            var decoded=PlatformPayload.CODEC.decode(buf);
            assert !buf.isReadable() && decoded.shape().boxes().equals(all.boxes());
            for(int i=0;i<2;i++) {
                var m=decoded.shape().meshes().get(i);
                assert m.points().equals(all.meshes().get(i).points());
                assert m.faces().equals(all.meshes().get(i).faces());
            }
            PlatformPayload.CODEC.encode(buf,new PlatformPayload(dim,1,1,new Pose(new Vec3(1,2,3)),null,null));
            int delta=buf.readableBytes();
            assert delta<100 && delta<full && PlatformPayload.CODEC.decode(buf).shape()==null;
            System.out.println("PASS movement packet full="+full+" delta="+delta);
        } finally { buf.release(); }
        assert all.boxes().getFirst().local().position().equals(new Vec3(4,1.375,0));
        var ramp=solid(Colliders.fromGlb(bytes,"COL_MESH_Deck"));
        var feet=new AABB(-.3,2,-.3,.3,3.8,.3);
        var down=new Vec3(0,-20,0);
        var contact=ramp.sweep(feet,down);
        assert contact!=null && Math.abs(contact.time()-.07)<1e-7 && contact.normal().y>.94 : contact;
        assert ramp.sweep(feet.move(0,-5,0),new Vec3(1,0,0))==null;
        var hull=solid(Colliders.fromGlb(bytes,"COL_CONVEX_End"));
        assert hull.sweep(feet.move(5,-1,0),Vec3.ZERO).depth()>.39;
        assert hull.sweep(feet.move(0,-1,0),new Vec3(20,0,0)).normal().x<-.99;
        double[][] grid=new double[33][33];
        for(int z=0;z<grid.length;z++) for(int x=0;x<grid.length;x++) grid[z][x]=.01*x*z;
        var field=Colliders.heightfield(new Vec3(-16,0,-16),1,grid);
        var surface=solid(field);
        assert surface.sweep(feet.move(0,5,0),down)!=null;
        var pose=new Pose(new Vec3(7,3,-2),new Quaterniond().rotationY(.7));
        var rotated=new Solid(pose,MeshIndex.shared(field.meshes().getFirst()));
        assert rotated.sweep(feet.move(7,8,-2),down)!=null;
        try { Colliders.convex(List.of(Vec3.ZERO, new Vec3(1,0,0),new Vec3(0,0,1),new Vec3(1,0,1)));
            throw new AssertionError("Plane accepted as hull");
        } catch(IllegalArgumentException expected) {}
        try { Colliders.fromGlb(Arrays.copyOf(bytes,bytes.length-1)); throw new AssertionError("Truncated GLB"); }
        catch(IllegalArgumentException expected) {}
        System.out.println("PASS GLB bind hierarchy, double-sided ramp, solid convex, rotated heightfield BVH");
    }
}

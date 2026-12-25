package com.gaodynasty.gdynworld.internal.physics.movement;

import com.gaodynasty.gdynworld.api.physics.Colliders.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.ArrayList;

/** Reliable ordered play channel. Shape is sent only on entering tracking range. */
public record PlatformPayload(ResourceLocation dimension,long id,long revision,Pose pose,Shape shape,Motion motion,boolean half)
        implements CustomPacketPayload {
    public static final Type<PlatformPayload> TYPE=new Type<>(ResourceLocation.parse("gdynworld:movement"));
    public static final StreamCodec<RegistryFriendlyByteBuf,PlatformPayload> CODEC=StreamCodec.of(
            (buf,p)->p.write(buf),PlatformPayload::read);
    @Override public Type<PlatformPayload> type(){return TYPE;}

    private static void put(RegistryFriendlyByteBuf b,Pose p) {
        b.writeVec3(p.position());
        b.writeDouble(p.x()).writeDouble(p.y()).writeDouble(p.z()).writeDouble(p.w());
    }
    private static Pose get(RegistryFriendlyByteBuf b) {
        return new Pose(b.readVec3(),b.readDouble(),b.readDouble(),b.readDouble(),b.readDouble());
    }
    private void write(RegistryFriendlyByteBuf b) {
        b.writeResourceLocation(dimension);
        b.writeVarLong(id);
        b.writeVarLong(revision);
        b.writeByte(pose==null?0:shape==null?1:2);
        if(pose==null) return;
        put(b,pose);
        if(shape==null) return;
        b.writeEnum(motion);
        b.writeBoolean(half);
        b.writeVarInt(shape.boxes().size());
        for(Box box:shape.boxes()){put(b,box.local()); com.gaodynasty.gdynworld.internal.physics.Forms.write(b,box);}
        b.writeVarInt(shape.meshes().size());
        for(var mesh:shape.meshes()) {
            b.writeBoolean(mesh.convex());
            b.writeVarInt(mesh.points().size());
            for(var point:mesh.points()) b.writeVec3(point);
            if(mesh.convex()) continue;
            b.writeVarInt(mesh.faces().size());
            for(var f:mesh.faces()) { b.writeVarInt(f.a()); b.writeVarInt(f.b()); b.writeVarInt(f.c()); }
        }
    }
    private static PlatformPayload read(RegistryFriendlyByteBuf b) {
        var dim=b.readResourceLocation();
        long id=b.readVarLong(), rev=b.readVarLong();
        int op=b.readUnsignedByte();
        Pose pose=op==0?null:get(b);
        if(op<2) return new PlatformPayload(dim,id,rev,pose,null,null,false);
        var motion=b.readEnum(Motion.class);
        boolean half=b.readBoolean();
        int count=b.readVarInt();
        if(op!=2 || count<0 || count>64) throw new IllegalArgumentException("Invalid movement geometry");
        var boxes=new ArrayList<Box>(count);
        for(int i=0;i<count;i++) boxes.add(com.gaodynasty.gdynworld.internal.physics.Forms.read(b,get(b)));
        int parts=b.readVarInt();
        if(parts<0 || parts>64-count) throw new IllegalArgumentException("Invalid mesh count");
        var meshes=new ArrayList<Mesh>();
        int vertices=8192, triangles=8192;
        for(int i=0;i<parts;i++) {
            boolean hull=b.readBoolean();
            int n=b.readVarInt();
            if(n<3 || n>vertices || hull && n>128) throw new IllegalArgumentException("Invalid point count");
            vertices-=n;
            var points=new ArrayList<Vec3>(n);
            for(int j=0;j<n;j++) points.add(b.readVec3());
            if(hull) {
                var mesh=com.gaodynasty.gdynworld.api.physics.Colliders.convex(points).meshes().getFirst();
                triangles-=mesh.faces().size();
                meshes.add(mesh);
            } else {
                int k=b.readVarInt();
                if(k<1 || k>triangles) throw new IllegalArgumentException("Invalid face count");
                triangles-=k;
                var faces=new ArrayList<Face>(k);
                for(int j=0;j<k;j++) faces.add(new Face(b.readVarInt(),b.readVarInt(),b.readVarInt()));
                meshes.add(com.gaodynasty.gdynworld.api.physics.Colliders.mesh(points,faces).meshes().getFirst());
            }
        }
        return new PlatformPayload(dim,id,rev,pose,new Shape(boxes,meshes),motion,half);
    }
    static void send(ServerPlayer player,Platform p,boolean full) {
        PacketDistributor.sendToPlayer(player,new PlatformPayload(player.level().dimension().location(),
                p.id,p.revision,p.pose,full?p.shape:null,p.motion,p.half));
    }
    static void remove(ServerPlayer player,Platform p) {
        PacketDistributor.sendToPlayer(player,new PlatformPayload(player.level().dimension().location(),
                p.id,p.revision,null,null,null,false));
    }
    public static void handle(PlatformPayload packet,IPayloadContext ctx) {
        ctx.enqueueWork(()->packet.apply(ctx.player().level()));
    }
    private void apply(Level level) {
        if(!level.isClientSide || !level.dimension().location().equals(dimension)) return;
        var world=Platforms.WORLDS.get(level);
        var p=world==null?null:world.all.get(id);
        if(p!=null && p.revision>revision) return;
        if(pose==null) {
            if(p!=null) p.close();
        } else if(shape!=null) {
            if(p!=null) p.close();
            world=Platforms.WORLDS.computeIfAbsent(level,Platforms::new);
            p=new Platform(world,null,id,shape,pose,motion);
            p.revision=revision;
            p.half=half;
            world.all.put(id,p);
        } else if(p!=null && revision>p.revision) {
            if(p.incoming==null) p.incoming=new java.util.ArrayDeque<>(3);
            if(!p.incoming.isEmpty() && p.incoming.getLast().revision()>=revision) return;
            if(p.incoming.size()>=10) p.incoming.removeFirst();
            p.incoming.addLast(this);
            world.pending.add(p);
        }
    }

    static void acknowledge(Platform p,long revision) {
        PacketDistributor.sendToServer(new Receipt(p.id,revision));
    }
    public record Receipt(long id,long revision) implements CustomPacketPayload {
        public static final Type<Receipt> TYPE=new Type<>(ResourceLocation.parse("gdynworld:movement_receipt"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Receipt> CODEC=StreamCodec.of(
                (b,p)->{b.writeVarLong(p.id);b.writeVarLong(p.revision);},b->new Receipt(b.readVarLong(),b.readVarLong()));
        @Override public Type<Receipt> type(){return TYPE;}
        public static void handle(Receipt p,IPayloadContext ctx) {
            ctx.enqueueWork(()->CarryHistory.acknowledge((ServerPlayer)ctx.player(),p.id,p.revision));
        }
    }
}

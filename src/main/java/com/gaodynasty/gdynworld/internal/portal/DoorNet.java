package com.gaodynasty.gdynworld.internal.portal;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.List;

/**
 * 收到时已经在主线程上，这里都直接做。不能再 {@code enqueueWork}：那会排到后面去，跟着来的原版位置包反而先处理，人就被换算两次。
 */
public final class DoorNet {
    private DoorNet() {}

    public static void register(PayloadRegistrar to) {
        to.playToClient(All.TYPE, All.CODEC, All::handle)
                .playToClient(Moved.TYPE, Moved.CODEC, Moved::handle)
                .playToClient(Crossed.TYPE, Crossed.CODEC, Crossed::handle)
                .playToClient(Slice.TYPE, Slice.CODEC, Slice::handle)
                .playToClient(Body.TYPE, Body.CODEC, Body::handle)
                .playToServer(Aim.TYPE, Aim.CODEC, Aim::handle)
                .playToServer(Through.TYPE, Through.CODEC, Through::handle);
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String name) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, name));
    }

    private static void write(FriendlyByteBuf b, Door d) {
        b.writeVarInt(d.id());
        b.writeVec3(d.at());
        b.writeQuaternion(new org.joml.Quaternionf(d.turn()));
        b.writeFloat((float) d.width()).writeFloat((float) d.height());
        b.writeVarInt(d.to());
        b.writeBoolean(d.resize());
        b.writeVarInt(d.rect() ? 0 : d.shape().length);
        if (!d.rect()) for (float v : d.shape()) b.writeFloat(v);
    }

    private static Door read(FriendlyByteBuf b) {
        int id = b.readVarInt();
        var at = b.readVec3();
        var turn = new org.joml.Quaterniond(b.readQuaternion());
        float width = b.readFloat(), height = b.readFloat();
        int to = b.readVarInt();
        boolean resize = b.readBoolean();
        float[] shape = null;
        int n = b.readVarInt();
        if (n > 0) {
            shape = new float[Math.min(n, 512)];
            for (int i = 0; i < shape.length; i++) shape[i] = b.readFloat();
        }
        return new Door(id, at, turn, width, height, shape, to, resize);
    }

    /** 这个维度的门全在这里；开、关、连上的时候整份发。 */
    public record All(ResourceLocation dimension, List<Door> doors) implements CustomPacketPayload {
        public static final Type<All> TYPE = DoorNet.type("portals");
        public static final StreamCodec<FriendlyByteBuf, All> CODEC = StreamCodec.of((b, m) -> {
            b.writeResourceLocation(m.dimension);
            b.writeCollection(m.doors, DoorNet::write);
        }, b -> new All(b.readResourceLocation(), b.readList(DoorNet::read)));

        @Override public Type<All> type() { return TYPE; }

        static void handle(All m, IPayloadContext context) {
            com.gaodynasty.gdynworld.internal.client.portal.ClientDoors.receive(m);
        }
    }

    /** 这几扇这一刻动了、变了。 */
    public record Moved(ResourceLocation dimension, List<Door> doors) implements CustomPacketPayload {
        public static final Type<Moved> TYPE = DoorNet.type("portals_moved");
        public static final StreamCodec<FriendlyByteBuf, Moved> CODEC = StreamCodec.of((b, m) -> {
            b.writeResourceLocation(m.dimension);
            b.writeCollection(m.doors, DoorNet::write);
        }, b -> new Moved(b.readResourceLocation(), b.readList(DoorNet::read)));

        @Override public Type<Moved> type() { return TYPE; }

        static void handle(Moved m, IPayloadContext context) {
            com.gaodynasty.gdynworld.internal.client.portal.ClientDoors.moved(m);
        }
    }

    /** 这个刚体的重心刚穿过这扇门：客户端把记着的旧位置也换到那边，接着放。 */
    public record Cell(net.minecraft.core.BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {}
    public record Part(com.gaodynasty.gdynworld.api.physics.Colliders.Pose local,List<Cell> cells) {}

    /** A visual cut only. No remote chunk address, inventory or block entity NBT. Door zero retires it. */
    public record Slice(ResourceLocation dimension,int id,int door,boolean remote,
                        com.gaodynasty.gdynworld.api.physics.Colliders.Pose pose,List<Part> parts) implements CustomPacketPayload {
        public static final Type<Slice> TYPE=DoorNet.type("door_slice");
        public static final int LIMIT=1024;
        public static final StreamCodec<FriendlyByteBuf,Slice> CODEC=StreamCodec.of((b,m)->{
            b.writeResourceLocation(m.dimension);
            b.writeVarInt(m.id);
            b.writeVarInt(m.door);
            b.writeBoolean(m.remote);
            put(b,m.pose);
            b.writeVarInt(m.parts.size());
            for (var part:m.parts) {
                put(b,part.local);
                b.writeVarInt(part.cells.size());
                for (var cell:part.cells) {
                    b.writeBlockPos(cell.pos);
                    b.writeVarInt(net.minecraft.world.level.block.Block.getId(cell.state));
                }
            }
        },Slice::read);

        private static void put(FriendlyByteBuf b,com.gaodynasty.gdynworld.api.physics.Colliders.Pose pose) {
            b.writeVec3(pose.position());
            b.writeQuaternion(new org.joml.Quaternionf(pose.rotation()));
        }

        private static com.gaodynasty.gdynworld.api.physics.Colliders.Pose pose(FriendlyByteBuf b) {
            return new com.gaodynasty.gdynworld.api.physics.Colliders.Pose(b.readVec3(),new org.joml.Quaterniond(b.readQuaternion()));
        }

        private static Slice read(FriendlyByteBuf b) {
            var dimension=b.readResourceLocation();
            int id=b.readVarInt(), door=b.readVarInt();
            boolean remote=b.readBoolean();
            var pose=pose(b);
            int n=b.readVarInt(),left=LIMIT;
            if (n<0 || n>LIMIT) throw new IllegalArgumentException("Invalid slice count");
            var parts=new java.util.ArrayList<Part>(n);
            for (int i=0;i<n;i++) {
                var local=pose(b);
                int count=b.readVarInt();
                if (count<1 || count>left) throw new IllegalArgumentException("Invalid slice size");
                left-=count;
                var cells=new java.util.ArrayList<Cell>(count);
                for (int j=0;j<count;j++) cells.add(new Cell(b.readBlockPos(),net.minecraft.world.level.block.Block.stateById(b.readVarInt())));
                parts.add(new Part(local,cells));
            }
            return new Slice(dimension,id,door,remote,pose,parts);
        }

        @Override public Type<Slice> type() { return TYPE; }
        static void handle(Slice data,IPayloadContext context) {
            com.gaodynasty.gdynworld.internal.client.physics.ClientSlices.receive(data);
        }
    }

    public record Body(int body, int door) implements CustomPacketPayload {
        public static final Type<Body> TYPE = DoorNet.type("portal_body");
        public static final StreamCodec<FriendlyByteBuf, Body> CODEC = StreamCodec.of((b, m) -> b.writeVarInt(m.body).writeVarInt(m.door), b -> new Body(b.readVarInt(), b.readVarInt()));

        @Override public Type<Body> type() { return TYPE; }

        static void handle(Body m, IPayloadContext context) {
            com.gaodynasty.gdynworld.internal.client.portal.ClientDoors.body(m);
        }
    }

    /** 这个实体刚穿过这扇门：客户端直接换过去，不要从这头滑到那头。 */
    public record Crossed(int entity, int door) implements CustomPacketPayload {
        public static final Type<Crossed> TYPE = DoorNet.type("portal_crossed");
        public static final StreamCodec<FriendlyByteBuf, Crossed> CODEC = StreamCodec.of((b, m) -> b.writeVarInt(m.entity).writeVarInt(m.door), b -> new Crossed(b.readVarInt(), b.readVarInt()));

        @Override public Type<Crossed> type() { return TYPE; }

        static void handle(Crossed m, IPayloadContext context) {
            com.gaodynasty.gdynworld.internal.client.portal.ClientDoors.crossed(m);
        }
    }

    /** 客户端 → 服务端：我的准星现在是隔着这几扇门在指（{@link DoorHit#path}），变了才发。 */
    public record Aim(int[] path) implements CustomPacketPayload {
        public static final Type<Aim> TYPE = DoorNet.type("portal_aim");
        public static final StreamCodec<FriendlyByteBuf, Aim> CODEC = StreamCodec.of((b, m) -> b.writeVarIntArray(m.path), b -> new Aim(b.readVarIntArray(Doors.CHAIN + 1)));

        @Override public Type<Aim> type() { return TYPE; }

        static void handle(Aim m, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer p) Reach.aim(p, m.path);
        }
    }

    /** 客户端 → 服务端：我穿过了这扇门。 */
    public record Through(int door) implements CustomPacketPayload {
        public static final Type<Through> TYPE = DoorNet.type("portal_through");
        public static final StreamCodec<FriendlyByteBuf, Through> CODEC = StreamCodec.of((b, m) -> b.writeVarInt(m.door), b -> new Through(b.readVarInt()));

        @Override public Type<Through> type() { return TYPE; }

        static void handle(Through m, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer p) Doors.crossed(p, m.door);
        }
    }
}

package com.gaodynasty.gdynworld.internal.physics.seat;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Seats;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Markers follow vanilla input on the same ordered connection. No client position or forces. */
public final class DriveSync {
    private DriveSync() {}
    public record Marker(int seat,int sequence) implements CustomPacketPayload {
        public static final Type<Marker> TYPE=new Type<>(ResourceLocation.parse("gdynworld:drive_marker"));
        public static final StreamCodec<FriendlyByteBuf,Marker> CODEC=StreamCodec.of((b,m)->{
            b.writeVarInt(m.seat);
            b.writeVarInt(m.sequence);
        },b->new Marker(b.readVarInt(),b.readVarInt()));
        @Override public Type<Marker> type() { return TYPE; }
        public static void handle(Marker data,IPayloadContext ctx) {
            if (ctx.player() instanceof ServerPlayer player && player.getVehicle() instanceof SeatEntity seat
                    && seat.getId()==data.seat && seat.getFirstPassenger()==player) seat.mark(data.sequence);
        }
    }

    public record Ack(int seat,int body,int sequence,int tick,Colliders.Pose pose,Vec3 velocity,Vec3 spin,
                      Seats.Input input) implements CustomPacketPayload {
        public static final Type<Ack> TYPE=new Type<>(ResourceLocation.parse("gdynworld:drive_ack"));
        public static final StreamCodec<FriendlyByteBuf,Ack> CODEC=StreamCodec.of((b,m)->{
            b.writeVarInt(m.seat);
            b.writeVarInt(m.body);
            b.writeVarInt(m.sequence);
            b.writeVarInt(m.tick);
            b.writeVec3(m.pose.position());
            b.writeQuaternion(new org.joml.Quaternionf(m.pose.rotation()));
            b.writeVec3(m.velocity);
            b.writeVec3(m.spin);
            b.writeFloat((float)m.input.forward());
            b.writeFloat((float)m.input.left());
            b.writeBoolean(m.input.jump());
        },b->new Ack(b.readVarInt(),b.readVarInt(),b.readVarInt(),b.readVarInt(),
                new Colliders.Pose(b.readVec3(),new org.joml.Quaterniond(b.readQuaternion())),b.readVec3(),b.readVec3(),
                new Seats.Input(b.readFloat(),b.readFloat(),b.readBoolean())));
        @Override public Type<Ack> type() { return TYPE; }
        public static void handle(Ack ack,IPayloadContext ctx) {
            com.gaodynasty.gdynworld.internal.client.physics.DriveReplay.receive(ack);
        }
    }
}

package com.gaodynasty.gdynworld.internal.physics.backend;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/** Body-local positions in blocks. Only sent to a viewer explicitly selected on the server. */
public record DebugLines(ResourceLocation dimension, int id, List<Line> lines) implements CustomPacketPayload {
    public record Line(Vec3 a, Vec3 b, int rgb) {}
    public static final int LIMIT = 96;
    public static final Type<DebugLines> TYPE = new Type<>(ResourceLocation.parse("gdynworld:body_debug"));
    public static final StreamCodec<RegistryFriendlyByteBuf,DebugLines> CODEC = StreamCodec.of((buf,data) -> {
        buf.writeResourceLocation(data.dimension);
        buf.writeVarInt(data.id);
        buf.writeVarInt(data.lines.size());
        for (Line l : data.lines) {
            buf.writeVec3(l.a);
            buf.writeVec3(l.b);
            buf.writeInt(l.rgb);
        }
    }, buf -> {
        var dimension = buf.readResourceLocation();
        int id = buf.readVarInt(), count = buf.readVarInt();
        if (count < 0 || count > LIMIT) throw new IllegalArgumentException("Invalid line count");
        var list = new ArrayList<Line>(count);
        for (int i=0;i<count;i++) list.add(new Line(buf.readVec3(),buf.readVec3(),buf.readInt()));
        return new DebugLines(dimension,id,List.copyOf(list));
    });

    @Override public Type<DebugLines> type() { return TYPE; }

    public static void handle(DebugLines data, IPayloadContext context) {
        context.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.physics.BodyDebug.receive(data));
    }
}

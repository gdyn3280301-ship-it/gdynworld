package com.gaodynasty.gdynworld.internal.network;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/** Client → server: where the player is "listening" in control mode (the camera focus), or that they stopped. */
public record ControlListenerPayload(boolean active, Vec3 position) implements CustomPacketPayload {
    public static final Type<ControlListenerPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "control_listener"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ControlListenerPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeBoolean(p.active);
                buf.writeDouble(p.position.x);
                buf.writeDouble(p.position.y);
                buf.writeDouble(p.position.z);
            },
            buf -> new ControlListenerPayload(buf.readBoolean(), new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble())));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}

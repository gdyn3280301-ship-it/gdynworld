package com.gaodynasty.gdynworld.internal.network;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Client → server: an order for a group of NPCs (from control mode). */
public record NpcCommandPayload(Kind kind, List<Integer> npcIds, Vec3 target, int entity, boolean queued) implements CustomPacketPayload {
    /** ATTACK uses {@code entity}; MOVE and ATTACK_MOVE use {@code target}. Append only. */
    public enum Kind { MOVE, STOP, ATTACK, ATTACK_MOVE, HOLD, CLEAR_MOVE }

    public NpcCommandPayload(Kind kind, List<Integer> npcIds, Vec3 target) {
        this(kind, npcIds, target, -1, false);
    }

    /** Hard cap so a bad client can't make the server iterate millions of ids. */
    public static final int MAX_NPCS = 512;

    public static final Type<NpcCommandPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "npc_command"));

    public static final StreamCodec<RegistryFriendlyByteBuf, NpcCommandPayload> STREAM_CODEC =
            StreamCodec.ofMember(NpcCommandPayload::write, NpcCommandPayload::read);

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeEnum(kind);
        buf.writeVarInt(npcIds.size());
        for (int id : npcIds) {
            buf.writeVarInt(id);
        }
        buf.writeDouble(target.x);
        buf.writeDouble(target.y);
        buf.writeDouble(target.z);
        buf.writeVarInt(entity);
        buf.writeBoolean(queued);
    }

    private static NpcCommandPayload read(RegistryFriendlyByteBuf buf) {
        Kind kind = buf.readEnum(Kind.class);
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_NPCS) {
            throw new IllegalArgumentException("Too many NPCs in one command: " + count);
        }
        List<Integer> ids = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            ids.add(buf.readVarInt());
        }
        return new NpcCommandPayload(kind, ids, new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()), buf.readVarInt(), buf.readBoolean());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}

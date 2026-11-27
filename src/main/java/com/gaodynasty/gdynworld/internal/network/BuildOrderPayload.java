package com.gaodynasty.gdynworld.internal.network;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.npc.task.QuickBuild;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Client → server: quick-build plain blocks with these NPCs (see {@link QuickBuild}).
 * {@code material} is an item id, or "" to let the server pick the block the NPCs carry most of.
 */
public record BuildOrderPayload(QuickBuild.Shape shape, List<Integer> npcIds, BlockPos from, BlockPos to, int height,
                                String material) implements CustomPacketPayload {
    public static final Type<BuildOrderPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "build_order"));

    public static final StreamCodec<RegistryFriendlyByteBuf, BuildOrderPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeEnum(p.shape);
                buf.writeVarInt(p.npcIds.size());
                p.npcIds.forEach(buf::writeVarInt);
                buf.writeBlockPos(p.from);
                buf.writeBlockPos(p.to);
                buf.writeVarInt(p.height);
                buf.writeUtf(p.material, 128);
            },
            buf -> {
                QuickBuild.Shape shape = buf.readEnum(QuickBuild.Shape.class);
                int count = buf.readVarInt();
                if (count < 0 || count > NpcCommandPayload.MAX_NPCS) {
                    throw new IllegalArgumentException("Too many NPCs: " + count);
                }
                List<Integer> ids = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    ids.add(buf.readVarInt());
                }
                return new BuildOrderPayload(shape, ids, buf.readBlockPos(), buf.readBlockPos(), buf.readVarInt(), buf.readUtf(128));
            });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
